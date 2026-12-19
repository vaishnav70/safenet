package com.vaishnav.safenet.data

import com.vaishnav.safenet.SafeNetApp
import com.vaishnav.safenet.domain.DispatchLogic
import com.vaishnav.safenet.domain.DispatchState
import org.json.JSONObject
import java.util.UUID

/**
 * Iris auto-call dispatch queue.
 *
 * On incident creation this builds the escalation plan in guardian priority
 * order (Iris auto-call -> fallback dial -> WhatsApp -> SMS -> no-answer ->
 * next guardian), stores it locally, queues it for offline sync, and — when
 * signed in — records each step in Supabase `incident_events` (the audit
 * trail) via [SupabaseClient.insertRow].
 *
 * Honest limit: no telephony provider is connected yet, so the auto-call
 * step is PROVIDER_PENDING, never "calling/connected". Until a provider
 * (e.g. Exotel / MSG91 voice) + DLT registration is live, the working paths
 * are the one-tap dial / WhatsApp / SMS fallbacks from this phone.
 */
object DispatchManager {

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

    fun stateLabel(state: String): String =
        DispatchState.entries.firstOrNull { stateName(it) == state }?.label ?: state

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
        val session = app.sessionStore.load()
        for (r in records) {
            val event = JSONObject()
                .put("incident_id", incident.id)
                .put("event_type", "iris_dispatch_${r.state}")
                .put(
                    "message",
                    "Iris dispatch #${r.priority} ${r.guardianName}: ${r.channel} -> ${r.state}" +
                        if (r.state == "provider_pending")
                            " (telephony provider not connected yet; no call placed)"
                        else ""
                )
            if (session != null) event.put("actor_user_id", session.userId)
            if (session == null) {
                app.localStore.enqueue("dispatch_event", event)
            } else {
                val result = app.supabase.insertRow("incident_events", event)
                if (result is ApiResult.Err) app.localStore.enqueue("dispatch_event", event)
            }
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
        val session = app.sessionStore.load()
        val event = JSONObject()
            .put("incident_id", record.incidentId)
            .put("event_type", "iris_dispatch_$newState")
            .put("message", "Iris dispatch #${record.priority} ${record.guardianName}: " +
                "${record.channel} -> $newState")
        if (session != null) event.put("actor_user_id", session.userId)
        if (session == null) {
            app.localStore.enqueue("dispatch_event", event)
        } else {
            val result = app.supabase.insertRow("incident_events", event)
            if (result is ApiResult.Err) app.localStore.enqueue("dispatch_event", event)
        }
    }
}
