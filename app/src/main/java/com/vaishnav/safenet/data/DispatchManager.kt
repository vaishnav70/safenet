package com.vaishnav.safenet.data

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import com.vaishnav.safenet.SafeNetApp
import com.vaishnav.safenet.domain.DispatchLogic
import com.vaishnav.safenet.domain.DispatchState
import com.vaishnav.safenet.domain.GuardianContact
import com.vaishnav.safenet.domain.GuardianContactLogic
import com.vaishnav.safenet.domain.GuardianEscalationLogic
import com.vaishnav.safenet.domain.IncidentLogic
import com.vaishnav.safenet.domain.CallMode
import com.vaishnav.safenet.domain.SmsMode
import com.vaishnav.safenet.domain.TakeControlLogic
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.util.UUID

/**
 * Iris auto-call dispatch queue + takeover contacting.
 *
 * On incident creation this builds the escalation plan in guardian priority
 * order (Iris auto-call -> fallback dial -> WhatsApp -> SMS -> no-answer ->
 * next guardian), stores it locally, queues it for offline sync, and — when
 * signed in — records each step in Supabase `incident_events` (the audit
 * trail) via [SupabaseClient.insertRow].
 *
 * During an automatic takeover (fall expiry / wake phrase / Guardian Call
 * silence) [requestDispatchToAllGuardians] contacts ALL guardians in
 * priority sequence without waiting for the user: a `dispatch_requested`
 * incident_event per guardian, an auto-call record that stays honestly
 * `provider_pending`, and an SMS step that is either sent directly from
 * this phone (SEND_SMS permission + in-app SMS consent both on) or queued
 * as a one-tap sms: intent record.
 *
 * Honest limits:
 * - No telephony provider is connected yet, so the auto-call step is
 *   PROVIDER_PENDING, never "calling/connected". Until a provider (e.g.
 *   Exotel / MSG91 voice) + DLT registration is live, no automatic voice
 *   call is placed; the working paths are SMS from this phone and the
 *   one-tap dial / WhatsApp fallbacks.
 * - "sms_sent" means the message was handed to Android's SmsManager from
 *   this phone (normal SMS charges apply). Delivery to the guardian's
 *   handset is NOT confirmed.
 * - A queued sms intent record is NOT sent. It waits in the offline queue
 *   (kind "sms_intent") for a one-tap send from the SMS app.
 */
object DispatchManager {

    /** Outcome of one takeover contacting pass, for voice/notification text. */
    data class DispatchOutcome(
        val guardiansContacted: Int,
        val smsSent: Int,
        val smsQueued: Int,
        val smsFailed: Int,
        val autoCallProviderPending: Int,
        val stoppedEarly: Boolean
    )

    fun channelName(channel: com.vaishnav.safenet.domain.DispatchChannel): String = when (channel) {
        com.vaishnav.safenet.domain.DispatchChannel.IRIS_AUTO_CALL -> "iris_auto_call"
        com.vaishnav.safenet.domain.DispatchChannel.DIAL -> "dial"
        com.vaishnav.safenet.domain.DispatchChannel.WHATSAPP -> "whatsapp"
        com.vaishnav.safenet.domain.DispatchChannel.SMS -> "sms"
    }

    fun stateName(state: DispatchState): String = when (state) {
        DispatchState.QUEUED -> "queued"
        DispatchState.PROVIDER_PENDING -> "provider_pending"
        DispatchState.FALLBACK_DIAL -> "fallback_dial"
        DispatchState.WHATSAPP -> "whatsapp"
        DispatchState.SMS -> "sms"
        DispatchState.NO_ANSWER -> "no_answer"
        DispatchState.NEXT -> "next"
        DispatchState.ACKNOWLEDGED -> "acknowledged"
        DispatchState.DONE -> "done"
    }

    fun stateLabel(state: String): String = when (state) {
        // Takeover SMS states (not part of the DispatchState plan enum).
        "sms_sent" -> "SMS handed to phone network — delivery not confirmed"
        "sms_intent_queued" -> "SMS ready - one tap to send (not sent yet)"
        "sms_failed" -> "SMS failed to send from this phone"
        "sms_invalid_number" -> "SMS not sent - guardian number looks invalid"
        "call_placed" -> "Call placed — answered/acknowledged not confirmed"
        "dial_opened" -> "Dialer opened pre-filled — call not placed yet, tap call"
        "whatsapp_ready" -> "WhatsApp message prepared — not sent, one tap in WhatsApp"
        "whatsapp_sent" -> "WhatsApp Send tapped (auto-send consent) — delivery/read not confirmed"
        "whatsapp_auto_pending" -> "WhatsApp opening - Iris will tap Send (consent on)"
        "no_ack_30s" -> "No acknowledgement in 30s - Iris moved to next guardian"
        "whatsapp_prepared" -> "WhatsApp message prepared - one tap to send (not sent yet)"
        "whatsapp_opened" -> "WhatsApp chat opened — prepared message not sent yet"
        "whatsapp_skipped" -> "WhatsApp prepared only for guardian 1 (chain option off)"
        else -> DispatchState.entries.firstOrNull { stateName(it) == state }?.label ?: state
    }

    /** Create + persist the dispatch plan. Returns the records (may be empty). */
    fun createPlan(app: SafeNetApp, incident: Incident): List<DispatchRecord> {
        val guardians = app.localStore.guardians().sortedBy { it.priority }
        val now = System.currentTimeMillis()
        val records = DispatchLogic.buildPlan(
            guardians.map { Triple(it.id, it.name, it.phone) }
        ).mapIndexed { i, step ->
            DispatchRecord(
                id = UUID.randomUUID().toString(),
                incidentId = incident.id,
                guardianId = step.guardianId,
                guardianName = step.guardianName,
                guardianPhone = step.guardianPhone,
                priority = step.priority,
                channel = channelName(step.channel),
                state = stateName(step.state),
                // stagger timestamps so priority/channel order survives sorting
                atMs = now + i,
                updatedAtMs = now + i
            )
        }
        if (records.isNotEmpty()) app.localStore.saveDispatchRecords(records)
        app.localStore.addTimeline(
            incident.id,
            if (records.isEmpty())
                "Iris dispatch: no guardians in circle — add guardians so Iris can escalate."
            else
                "Iris dispatch queued for ${guardians.size} guardian(s) in priority order. " +
                    "Auto-call provider pending; dial/WhatsApp/SMS fallbacks ready."
        )
        return records
    }

    /**
     * Record the plan in Supabase `incident_events` (audit trail). Each event
     * that fails (offline / no session) goes to the local offline queue as
     * kind "dispatch_event", which the More-tab sync sends to the same table.
     */
    suspend fun syncPlan(app: SafeNetApp, incident: Incident, records: List<DispatchRecord>) {
        for (r in records) {
            auditEvent(
                app, incident.id, "iris_dispatch_${r.state}",
                "Iris dispatch #${r.priority} ${r.guardianName}: ${r.channel} -> ${r.state}" +
                    if (r.state == "provider_pending")
                        " (telephony provider not connected yet; no call placed)"
                    else ""
            )
        }
    }

    /** Persist a state change locally and audit it (best-effort). */
    suspend fun recordStateChange(app: SafeNetApp, record: DispatchRecord, newState: String) {
        app.localStore.updateDispatchState(record.id, newState)
        app.localStore.addTimeline(
            record.incidentId,
            "Iris dispatch #${record.priority} ${record.guardianName}: " +
                "${record.channel} -> ${stateLabel(newState)}"
        )
        auditEvent(
            app, record.incidentId, "iris_dispatch_$newState",
            "Iris dispatch #${record.priority} ${record.guardianName}: " +
                "${record.channel} -> $newState"
        )
    }

    /**
     * One incident_events audit row: inserted now when signed in, otherwise
     * queued offline as kind "dispatch_event" for the existing sync path.
     */
    suspend fun auditEvent(app: SafeNetApp, incidentId: String, eventType: String, message: String) {
        val session = app.sessionStore.load()
        val event = JSONObject()
            .put("incident_id", incidentId)
            .put("event_type", eventType)
            .put("message", message)
        if (session != null) event.put("actor_user_id", session.userId)
        if (session == null) {
            app.localStore.enqueue("dispatch_event", event)
        } else {
            val result = app.supabase.insertRow("incident_events", event)
            if (result is ApiResult.Err) app.localStore.enqueue("dispatch_event", event)
        }
    }

    /**
     * Iris takeover contacting pass: ALL guardians, priority sequence.
     *
     * Per guardian, in order: timeline "Iris is handling: location
     * sending, contacting guardian N", a `dispatch_requested`
     * incident_event (audit via [auditEvent]), the auto-call record kept
     * `provider_pending`, and the SMS step (direct send or queued intent).
     * SMS is idempotent across repeat cycles — a guardian whose SMS was
     * already sent/queued is not re-SMSed; only the dispatch_requested
     * audit repeats. Stops early if the incident is stood down / closed
     * mid-sequence (ack/stand-down stops contacting).
     */
    suspend fun requestDispatchToAllGuardians(
        app: SafeNetApp,
        incident: Incident,
        trigger: String,
        fix: LocationFix?,
        cycle: Int = 1
    ): DispatchOutcome {
        val store = app.localStore
        if (store.dispatchRecords(incident.id).isEmpty()) createPlan(app, incident)

        val fixAgeSeconds = fix?.let { (System.currentTimeMillis() - it.atMs) / 1_000L }
        store.addTimeline(
            incident.id,
            GuardianContactLogic.timelineLocationSending(fix != null, fixAgeSeconds)
        )

        val sequence = GuardianContactLogic.buildSequence(
            store.guardians().map { GuardianContact(it.id, it.name, it.phone, it.priority) }
        )
        if (sequence.isEmpty()) {
            store.addTimeline(
                incident.id,
                "Iris is handling: no guardians in your circle to contact. " +
                    "Location is still sending; call 112 if you can."
            )
            auditEvent(
                app, incident.id, "dispatch_requested",
                "dispatch_requested: no guardians in circle; nobody to contact."
            )
            return DispatchOutcome(0, 0, 0, 0, 0, stoppedEarly = false)
        }

        val smsMode = GuardianContactLogic.smsMode(
            sendSmsPermissionGranted = ContextCompat.checkSelfPermission(
                app, Manifest.permission.SEND_SMS
            ) == PackageManager.PERMISSION_GRANTED,
            smsFallbackConsent = store.smsFallbackConsent
        )
        val message = GuardianContactLogic.smsMessage(
            userName = store.displayName,
            trigger = trigger,
            lat = fix?.lat,
            lng = fix?.lng,
            fixAgeSeconds = fixAgeSeconds,
            incidentId = incident.id
        )

        var contacted = 0
        var smsSent = 0
        var smsQueued = 0
        var smsFailed = 0
        var providerPending = 0
        var stoppedEarly = false

        for ((index, guardian) in sequence.withIndex()) {
            // Ack / stand-down stops contacting further guardians.
            val current = store.incidentById(incident.id)
            val stoodDownNow = current == null ||
                current.status == "stood_down" || current.status == "closed"
            // Ack race: an ack recorded while contacting the previous
            // guardian stops contacting the next one.
            val ackNow = store.dispatchRecords(incident.id)
                .any { it.state == "acknowledged" }
            if (!com.vaishnav.safenet.domain.SosCoordinatorLogic
                    .mayContactNextGuardian(ackNow, stoodDownNow)) {
                stoppedEarly = true
                store.addTimeline(incident.id,
                    com.vaishnav.safenet.domain.SosCoordinatorLogic
                        .stopReason(ackNow, stoodDownNow))
                break
            }
            val n = index + 1
            contacted++
            store.addTimeline(incident.id, GuardianContactLogic.timelineContacting(n, guardian.name))
            auditEvent(
                app, incident.id, "dispatch_requested",
                GuardianContactLogic.dispatchRequestedMessage(n, guardian.name, smsMode, cycle)
            )

            val records = store.dispatchRecords(incident.id)
                .filter { it.guardianId == guardian.guardianId }

            // Auto-call: honestly provider_pending until a telephony
            // provider is connected. Never shown as calling/connected.
            val callRecord = records.firstOrNull { it.channel == "iris_auto_call" }
            if (callRecord != null) {
                if (callRecord.state != "provider_pending" &&
                    callRecord.state != "acknowledged" && callRecord.state != "done"
                ) {
                    store.updateDispatchState(callRecord.id, "provider_pending")
                }
                providerPending++
                if (cycle == 1) {
                    store.addTimeline(
                        incident.id,
                        "Guardian $n (${guardian.name}): Iris auto-call provider pending - " +
                            "no automatic call placed yet."
                    )
                }
            }

            // SMS step (idempotent across cycles).
            val smsRecord = records.firstOrNull { it.channel == "sms" }
            val smsAlreadyHandled = smsRecord != null &&
                (smsRecord.state == "sms_sent" || smsRecord.state == "sms_intent_queued" ||
                    smsRecord.state == "acknowledged" || smsRecord.state == "done")
            if (!smsAlreadyHandled) {
                when {
                    !IncidentLogic.isValidIndianMobile(guardian.phone) -> {
                        smsFailed++
                        if (smsRecord != null) {
                            store.updateDispatchState(smsRecord.id, "sms_invalid_number")
                        }
                        store.addTimeline(
                            incident.id,
                            "Guardian $n (${guardian.name}): SMS not sent - number looks invalid."
                        )
                        auditEvent(
                            app, incident.id, "dispatch_sms_invalid_number",
                            "Guardian $n (${guardian.name}): SMS skipped, invalid number."
                        )
                    }
                    smsMode == SmsMode.DIRECT -> {
                        val sent = sendSmsDirect(app, guardian.phone, message)
                        if (sent) {
                            smsSent++
                            if (smsRecord != null) store.updateDispatchState(smsRecord.id, "sms_sent")
                            store.addTimeline(
                                incident.id,
                                "Guardian $n (${guardian.name}): SMS sent from this phone " +
                                    "with location link (delivery not confirmed)."
                            )
                            auditEvent(
                                app, incident.id, "dispatch_sms_sent",
                                "Guardian $n (${guardian.name}): SMS sent directly from " +
                                    "user's phone with location link."
                            )
                        } else {
                            smsFailed++
                            if (smsRecord != null) store.updateDispatchState(smsRecord.id, "sms_failed")
                            store.addTimeline(
                                incident.id,
                                "Guardian $n (${guardian.name}): SMS failed to send from this phone."
                            )
                            auditEvent(
                                app, incident.id, "dispatch_sms_failed",
                                "Guardian $n (${guardian.name}): direct SMS failed."
                            )
                        }
                    }
                    else -> {
                        // No direct-send permission/consent: queue a one-tap
                        // sms: intent record. It is NOT sent automatically.
                        smsQueued++
                        if (smsRecord != null) {
                            store.updateDispatchState(smsRecord.id, "sms_intent_queued")
                        }
                        val payload = JSONObject()
                            .put("incident_id", incident.id)
                            .put("guardian_id", guardian.guardianId)
                            .put("guardian_name", guardian.name)
                            .put("phone", IncidentLogic.normalizeIndianMobile(guardian.phone))
                            .put("message", message)
                            .put(
                                "sms_uri",
                                "sms:${IncidentLogic.normalizeIndianMobile(guardian.phone)}" +
                                    "?&body=${Uri.encode(message)}"
                            )
                        store.enqueue("sms_intent", payload)
                        store.addTimeline(
                            incident.id,
                            "Guardian $n (${guardian.name}): SMS ready to send with one tap " +
                                "(direct SMS permission/consent not given - not sent yet)."
                        )
                        auditEvent(
                            app, incident.id, "dispatch_sms_intent_queued",
                            "Guardian $n (${guardian.name}): SMS queued as one-tap intent; " +
                                "direct-send permission/consent not given."
                        )
                    }
                }
            }

            // WhatsApp fallback step: no public API can auto-send or
            // auto-call on WhatsApp, so Iris prepares the wa.me chat with
            // the alert + location pre-filled; one tap sends / calls.
            val waRecord = records.firstOrNull { it.channel == "whatsapp" }
            val waInChain = index in GuardianEscalationLogic
                .whatsappPreparedIndices(sequence.size, store.whatsappPreparedChainEnabled)
            if (waRecord != null && waRecord.state == "queued" && !waInChain) {
                store.updateDispatchState(waRecord.id, "whatsapp_skipped")
            }
            if (waRecord != null && waRecord.state == "queued" && waInChain) {
                // WhatsApp auto-send (1.9.0): consent + accessibility on ->
                // open guardian 1 chat prefilled; accessibility taps Send
                // once. Else honest prefilled manual fallback.
                val autoWa = cycle == 1 && index == 0 &&
                    com.vaishnav.safenet.domain.WhatsAppAutoLogic.canAutoSend(
                        store.whatsappAutoSendConsent,
                        com.vaishnav.safenet.service.SafeNetAccessibilityService
                            .isEnabled(app),
                        System.currentTimeMillis(), System.currentTimeMillis())
                if (autoWa) {
                    store.whatsappAutoSendPendingAtMs = System.currentTimeMillis()
                    store.whatsappAutoSendIncidentId = incident.id
                    store.updateDispatchState(waRecord.id, "whatsapp_auto_pending")
                    store.addTimeline(incident.id,
                        "Guardian $n (${guardian.name}): WhatsApp opening, " +
                            "Iris will tap Send (your auto-send consent).")
                    try {
                        app.startActivity(Intent(Intent.ACTION_VIEW,
                            Uri.parse(TakeControlLogic.whatsAppUrl(
                                guardian.phone, message)))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (e: Exception) {
                        store.whatsappAutoSendPendingAtMs = 0L
                        store.updateDispatchState(waRecord.id, "whatsapp_ready")
                    }
                } else {
                    store.updateDispatchState(waRecord.id, "whatsapp_prepared")
                }
                store.enqueue(
                    "whatsapp_intent",
                    JSONObject()
                        .put("incident_id", incident.id)
                        .put("guardian_id", guardian.guardianId)
                        .put("guardian_name", guardian.name)
                        .put("phone", guardian.phone)
                        .put("wa_url", TakeControlLogic.whatsAppUrl(guardian.phone, message))
                )
                if (cycle == 1) store.addTimeline(
                    incident.id,
                    "Guardian $n (${guardian.name}): WhatsApp message prepared " +
                        "with location for every guardian in the chain - " +
                        "WhatsApp does not let SafeNet send it directly, " +
                        "one tap in WhatsApp sends it."
                )
            }

            // Priority sequence pacing: guardians are contacted one after
            // another, not in a single burst.
            if (index < sequence.lastIndex) delay(GUARDIAN_SEQUENCE_DELAY_MS)
        }

        return DispatchOutcome(
            guardiansContacted = contacted,
            smsSent = smsSent,
            smsQueued = smsQueued,
            smsFailed = smsFailed,
            autoCallProviderPending = providerPending,
            stoppedEarly = stoppedEarly
        )
    }

    /**
     * Send one SMS via Android SmsManager. Returns true when handed to the
     * telephony stack; delivery is not confirmed. Caller must already have
     * checked SEND_SMS permission + consent.
     */
    private fun sendSmsDirect(app: SafeNetApp, rawPhone: String, message: String): Boolean {
        return try {
            val destination = IncidentLogic.normalizeIndianMobile(rawPhone)
            val smsManager: SmsManager =
                if (android.os.Build.VERSION.SDK_INT >= 31) {
                    app.getSystemService(SmsManager::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    SmsManager.getDefault()
                } ?: return false
            val parts = smsManager.divideMessage(message)
            smsManager.sendMultipartTextMessage(destination, null, parts, null, null)
            true
        } catch (e: Exception) {
            // SecurityException (permission revoked), no SIM, radio off, etc.
            false
        }
    }

    /**
     * Iris take-control call to guardian 1 (priority order). Kept for the
     * takeover screen; the escalation chain uses [placeGuardianCallAt].
     */
    fun placeGuardianCall(app: SafeNetApp, incidentId: String): String? =
        placeGuardianCallAt(app, incidentId, guardianIndex = 0)

    /** Call the next guardian in the chain who has not been called yet. */
    fun placeNextGuardianCall(app: SafeNetApp, incidentId: String): String? {
        val store = app.localStore
        val sequence = GuardianContactLogic.buildSequence(
            store.guardians().map { GuardianContact(it.id, it.name, it.phone, it.priority) })
        val attempted = store.dispatchRecords(incidentId)
            .filter { it.channel == "dial" && GuardianEscalationLogic.isAttemptState(it.state) }
            .map { it.guardianId }.toSet()
        val next = sequence.indexOfFirst { it.guardianId !in attempted }
        return placeGuardianCallAt(app, incidentId, if (next >= 0) next else 0, force = next < 0)
    }

    /**
     * Place/open the SIM call to the guardian at [guardianIndex] in the
     * priority sequence. With CALL_PHONE permission + direct-call consent
     * Iris places the call itself (ACTION_CALL); otherwise it opens the
     * dialer pre-filled (ACTION_DIAL) and the chain still advances after
     * 30s with no acknowledgement. Idempotent per guardian per incident
     * unless [force] (manual "call now" button).
     */
    fun placeGuardianCallAt(
        app: SafeNetApp,
        incidentId: String,
        guardianIndex: Int,
        force: Boolean = false
    ): String? {
        val store = app.localStore
        val incident = store.incidentById(incidentId)
        if (incident != null && store.dispatchRecords(incidentId).isEmpty()) {
            createPlan(app, incident)
        }
        val sequence = GuardianContactLogic.buildSequence(
            store.guardians().map { GuardianContact(it.id, it.name, it.phone, it.priority) })
        val guardian = sequence.getOrNull(guardianIndex) ?: return null
        // Ack race re-check before every guardian call (manual chain too).
        val ackNow = store.dispatchRecords(incidentId)
            .any { it.state == "acknowledged" }
        val stoodNow = store.incidentById(incidentId)?.status
            .let { it == "stood_down" || it == "closed" }
        if (!com.vaishnav.safenet.domain.SosCoordinatorLogic
                .mayContactNextGuardian(ackNow, stoodNow)) {
            store.addTimeline(incidentId, com.vaishnav.safenet.domain
                .SosCoordinatorLogic.stopReason(ackNow, stoodNow))
            return com.vaishnav.safenet.domain.SosCoordinatorLogic
                .stopReason(ackNow, stoodNow)
        }
        val dialRecord = store.dispatchRecords(incidentId)
            .firstOrNull { it.guardianId == guardian.guardianId && it.channel == "dial" }
        if (!force && dialRecord != null &&
            GuardianEscalationLogic.isAttemptState(dialRecord.state)
        ) return null
        if (!force && guardianIndex == 0 &&
            store.lastDirectCallIncidentId == incidentId && dialRecord == null
        ) return null
        val mode = TakeControlLogic.callMode(
            callPermissionGranted = ContextCompat.checkSelfPermission(
                app, Manifest.permission.CALL_PHONE
            ) == PackageManager.PERMISSION_GRANTED,
            directCallConsent = store.directCallConsent
        )
        val number = IncidentLogic.normalizeIndianMobile(guardian.phone)
        val intent = Intent(
            if (mode == CallMode.DIRECT_CALL) Intent.ACTION_CALL else Intent.ACTION_DIAL,
            Uri.parse("tel:$number")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            app.startActivity(intent)
            store.lastDirectCallIncidentId = incidentId
            val state = if (mode == CallMode.DIRECT_CALL) "call_placed" else "dial_opened"
            dialRecord?.let { store.updateDispatchState(it.id, state) }
            persistEscalationSnapshot(
                app, incidentId, guardianIndex + 1, guardian.guardianId, state)
            val autoChain = store.autoEscalationChainEnabled
            val line = if (mode == CallMode.DIRECT_CALL)
                "Guardian escalation ${guardianIndex + 1}/${sequence.size}: " +
                    "Iris is calling ${guardian.name} now " +
                    "(answered/acknowledged not confirmed). " +
                    if (autoChain) "No acknowledgement in 30s = Iris calls " +
                        "the next guardian automatically (your opt-in)."
                    else "Tap Call next guardian if they do not answer — " +
                        "SafeNet will not auto-dial and interrupt a live call."
            else
                "Guardian escalation ${guardianIndex + 1}/${sequence.size}: " +
                    "dialer opened for ${guardian.name} - call not placed yet, " +
                    "tap call. Turn on direct-call consent in setup for " +
                    "hands-free calling."
            store.addTimeline(incidentId, line)
            line
        } catch (e: Exception) {
            // Background-activity restrictions / no dialer: mark the
            // attempt so the chain still moves to the next guardian.
            dialRecord?.let { store.updateDispatchState(it.id, "no_ack_30s") }
            store.addTimeline(
                incidentId,
                "Could not open the call to ${guardian.name} automatically; " +
                    "Iris will move to the next guardian. Use the call " +
                    "button on the Iris screen."
            )
            null
        }
    }

    /** Persist escalation snapshot so process death can resume honestly. */
    fun persistEscalationSnapshot(
        app: SafeNetApp, incidentId: String, nextGuardianIndex: Int,
        lastGuardianId: String = "", lastAttemptState: String = "",
        acknowledged: Boolean = false, stoodDown: Boolean = false
    ) {
        val store = app.localStore
        val now = System.currentTimeMillis()
        store.saveEscalationSnapshot(
            com.vaishnav.safenet.domain.EscalationSnapshot(
                incidentId = incidentId,
                nextGuardianIndex = nextGuardianIndex,
                nextEscalationAtMs = if (store.autoEscalationChainEnabled &&
                    !acknowledged && !stoodDown && lastAttemptState.isNotBlank())
                    now + GuardianEscalationLogic.ACK_WAIT_MS else 0L,
                lastGuardianId = lastGuardianId,
                lastAttemptAtMs = if (lastAttemptState.isBlank()) 0L else now,
                lastAttemptState = lastAttemptState,
                acknowledged = acknowledged,
                stoodDown = stoodDown,
                updatedAtMs = now
            )
        )
    }

    /** Mark a guardian's call as no-acknowledgement (chain moves on). */
    fun markGuardianNoAck(app: SafeNetApp, incidentId: String, guardianId: String) {
        app.localStore.dispatchRecords(incidentId)
            .firstOrNull { it.guardianId == guardianId && it.channel == "dial" }
            ?.takeIf { it.state == "call_placed" || it.state == "dial_opened" }
            ?.let { app.localStore.updateDispatchState(it.id, "no_ack_30s") }
    }

    /**
     * Guardian acknowledgement: mark that guardian's records acknowledged,
     * timeline + audit. The takeover loop sees the ack and stops
     * re-contacting; location keeps sending until stand-down.
     */
    suspend fun recordAcknowledgement(app: SafeNetApp, incidentId: String, guardianName: String) {
        val records = app.localStore.dispatchRecords(incidentId)
            .filter { guardianName.isBlank() || it.guardianName == guardianName }
        records.forEach { app.localStore.updateDispatchState(it.id, "acknowledged") }
        persistEscalationSnapshot(
            app, incidentId, nextGuardianIndex = -1, acknowledged = true)
        val who = guardianName.ifBlank { "A guardian" }
        app.localStore.addTimeline(incidentId,
            com.vaishnav.safenet.domain.SosCoordinatorLogic.ackWording(who))
        auditEvent(app, incidentId, "dispatch_acknowledged", "$who acknowledged the incident.")
    }

    /**
     * Stand-down: close every non-acknowledged dispatch record, timeline +
     * audit. The service stops the takeover loop and location incident
     * mode when it sees this (or drives it directly).
     */
    suspend fun standDownDispatch(app: SafeNetApp, incidentId: String, reason: String) {
        app.localStore.dispatchRecords(incidentId)
            .filter { it.state != "acknowledged" }
            .forEach { app.localStore.updateDispatchState(it.id, "done") }
        persistEscalationSnapshot(
            app, incidentId, nextGuardianIndex = -1, stoodDown = true)
        app.localStore.addTimeline(incidentId, "Iris takeover stood down: $reason")
        auditEvent(app, incidentId, "dispatch_stood_down", "Iris takeover stood down: $reason")
    }

    private const val GUARDIAN_SEQUENCE_DELAY_MS = 1_500L
}
