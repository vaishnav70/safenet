package com.vaishnav.safenet.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Offline-first local persistence. Guardians, journey, incidents, zones,
 * evidence notes and the offline queue work without network; Supabase sync
 * happens when a session + connection are available.
 */
class LocalStore(context: Context) {
    private val prefs = context.getSharedPreferences("safenet_local", Context.MODE_PRIVATE)

    // ---- settings ----
    var largeText: Boolean
        get() = safeBoolean("large_text")
        set(v) { prefs.edit().putBoolean("large_text", v).commit() }
    var highContrast: Boolean
        get() = safeBoolean("high_contrast")
        set(v) { prefs.edit().putBoolean("high_contrast", v).commit() }
    var triggerPhrase: String
        get() = safeString("trigger_phrase") ?: "SafeNet madad"
        set(v) { prefs.edit().putString("trigger_phrase", v).commit() }
    var voiceTriggerConsent: Boolean
        get() = safeBoolean("voice_consent")
        set(v) { prefs.edit().putBoolean("voice_consent", v).commit() }
    /** 2.1.0: always wake-listening opt-in (off default; Journey-only). */
    var alwaysListeningEnabled: Boolean
        get() = safeBoolean("always_listening")
        set(v) { prefs.edit().putBoolean("always_listening", v).commit() }
    /** "system" | "light" | "dark" — persisted appearance choice. */
    var themeMode: String
        get() = com.vaishnav.safenet.domain.ThemeModeLogic.normalize(
            safeString("theme_mode") ?: "system")
        set(v) { prefs.edit().putString(
            "theme_mode",
            com.vaishnav.safenet.domain.ThemeModeLogic.normalize(v)
        ).commit() }
    var displayName: String
        get() = safeString("display_name") ?: ""
        set(v) { prefs.edit().putString("display_name", v).commit() }
    /** Accelerometer fall detection consent (off by default). */
    var fallDetectionConsent: Boolean
        get() = safeBoolean("fall_consent")
        set(v) { prefs.edit().putBoolean("fall_consent", v).commit() }
    /**
     * Guardian Mode: the user explicitly turned on hands-free monitoring
     * (fall and/or wake phrase) in the visible foreground service. This is
     * the ONLY flag that lets the boot receiver restart monitoring after a
     * reboot / app update; it is cleared when the user stops monitoring.
     */
    var guardianModeEnabled: Boolean
        get() = safeBoolean("guardian_mode_enabled")
        set(v) { prefs.edit().putBoolean("guardian_mode_enabled", v).commit() }
    /**
     * Direct-SMS consent (off by default). Even with the Android SEND_SMS
     * permission granted, SafeNet sends SMS directly to guardians during a
     * takeover only when this toggle is also on; otherwise it queues a
     * one-tap sms: intent record. See JourneyService.CONSENT_SMS_TEXT for
     * the exact wording the UI must show before turning this on.
     */
    var smsFallbackConsent: Boolean
        get() = safeBoolean("sms_fallback_consent")
        set(v) { prefs.edit().putBoolean("sms_fallback_consent", v).commit() }
    /**
     * Direct-call consent (off by default). With CALL_PHONE permission
     * AND this toggle on, Iris places the call to guardian 1 itself
     * during a takeover; otherwise it only opens the dialer pre-filled.
     */
    var directCallConsent: Boolean
        get() = safeBoolean("direct_call_consent")
        set(v) { prefs.edit().putBoolean("direct_call_consent", v).commit() }
    /** Incident for which Iris already placed/opened the guardian call. */
    /** Discreet/silent mode, ON by default: no loud Iris TTS in danger. */
    var discreetMode: Boolean
        get() = safeBoolean("discreet_mode", true)
        set(v) { prefs.edit().putBoolean("discreet_mode", v).commit() }
    /** Reassurance voice opt-in (off default, warning in UI). */
    var reassuranceVoiceEnabled: Boolean
        get() = safeBoolean("reassurance_voice")
        set(v) { prefs.edit().putBoolean("reassurance_voice", v).commit() }
    /** Owner-voice profile (features+contour, on-device only). */
    var voiceProfileFeatures: String
        get() = safeString("voice_profile_features") ?: ""
        set(v) { prefs.edit().putString("voice_profile_features", v).commit() }
    var voiceProfileContour: String
        get() = safeString("voice_profile_contour") ?: ""
        set(v) { prefs.edit().putString("voice_profile_contour", v).commit() }
    var voiceOwnerOnlyEnabled: Boolean
        get() = safeBoolean("voice_owner_only", true)
        set(v) { prefs.edit().putBoolean("voice_owner_only", v).commit() }
    var lastSpeakerCheck: String
        get() = safeString("last_speaker_check") ?: ""
        set(v) = prefs.edit().putString("last_speaker_check", v).apply()
    /** WhatsApp auto-send consent (off default) + pending alert stamp. */
    var whatsappAutoSendConsent: Boolean
        get() = safeBoolean("whatsapp_auto_send_consent")
        set(v) { prefs.edit().putBoolean("whatsapp_auto_send_consent", v).commit() }
    var whatsappAutoSendPendingAtMs: Long
        get() = safeLong("whatsapp_auto_send_pending_at")
        set(v) = prefs.edit().putLong("whatsapp_auto_send_pending_at", v).apply()
    var whatsappAutoSendIncidentId: String
        get() = safeString("whatsapp_auto_send_incident") ?: ""
        set(v) = prefs.edit().putString("whatsapp_auto_send_incident", v).apply()
    /**
     * 2.4.0: prepare a WhatsApp alert message for EVERY guardian in the
     * escalation chain (on by default). Prepared = pre-filled wa.me chat
     * ready for one tap; WhatsApp has no official API for SafeNet to send
     * it directly to a registered user. Off = guardian 1 only.
     */
    var whatsappPreparedChainEnabled: Boolean
        get() = safeBoolean("whatsapp_prepared_chain", true)
        set(v) { prefs.edit().putBoolean("whatsapp_prepared_chain", v).commit() }
    /**
     * 2.5.0 automatic guardian escalation opt-in (OFF by default).
     * Off = big manual Call next guardian button; SafeNet never blind
     * auto-dials guardian 2/3 and risks interrupting a live call.
     * On = dial next guardian after 30s without acknowledgement.
     */
    var autoEscalationChainEnabled: Boolean
        get() = safeBoolean("auto_escalation_chain", true)
        set(v) { prefs.edit().putBoolean("auto_escalation_chain", v).commit() }
    /** 2.5.0 monitoring heartbeat: service-alive proof for armed health. */
    var monitoringHeartbeatAtMs: Long
        get() = safeLong("monitoring_heartbeat_at")
        set(v) = prefs.edit().putLong("monitoring_heartbeat_at", v).apply()
    var monitoringArmedAtMs: Long
        get() = safeLong("monitoring_armed_at")
        set(v) { prefs.edit().putLong("monitoring_armed_at", v).commit() }
    /** Incident for which auto-reassurance already showed. */
    var reassuranceShownIncidentId: String
        get() = safeString("reassurance_shown_incident") ?: ""
        set(v) = prefs.edit().putString("reassurance_shown_incident", v).apply()
    // ---- custom gestures (2.0.0) ----
    /** Triple-tap floating handle SOS (accessibility service). */
    var gestureTripleTapEnabled: Boolean
        get() = safeBoolean("gesture_triple_tap", true)
        set(v) { prefs.edit().putBoolean("gesture_triple_tap", v).commit() }
    /** Shake SOS while Guardian Mode monitoring runs (off default). */
    var gestureShakeEnabled: Boolean
        get() = safeBoolean("gesture_shake", true)
        set(v) { prefs.edit().putBoolean("gesture_shake", v).commit() }
    /** Volume-down double/long press SOS via accessibility (off default). */
    var gestureVolumeEnabled: Boolean
        get() = safeBoolean("gesture_volume")
        set(v) { prefs.edit().putBoolean("gesture_volume", v).commit() }
    var handleSize: String
        get() = com.vaishnav.safenet.domain.HandleConfigLogic.normalizeSize(safeString("handle_size"))
        set(v) { prefs.edit().putString("handle_size",
            com.vaishnav.safenet.domain.HandleConfigLogic.normalizeSize(v)).commit() }
    var handleSide: String
        get() = com.vaishnav.safenet.domain.HandleConfigLogic.normalizeSide(safeString("handle_side"))
        set(v) { prefs.edit().putString("handle_side",
            com.vaishnav.safenet.domain.HandleConfigLogic.normalizeSide(v)).commit() }
    var handleHeight: String
        get() = com.vaishnav.safenet.domain.HandleConfigLogic.normalizeHeight(safeString("handle_height"))
        set(v) { prefs.edit().putString("handle_height",
            com.vaishnav.safenet.domain.HandleConfigLogic.normalizeHeight(v)).commit() }
    /** Gesture practice window end (epoch ms); practice sends no alert. */
    var gesturePracticeUntilMs: Long
        get() = safeLong("gesture_practice_until")
        set(v) = prefs.edit().putLong("gesture_practice_until", v).apply()
    var lastGestureTest: String
        get() = safeString("last_gesture_test") ?: ""
        set(v) = prefs.edit().putString("last_gesture_test", v).apply()
    val gesturePracticeActive: Boolean
        get() = gesturePracticeUntilMs > System.currentTimeMillis()

    // ---- 2.9.0 Silent Rescue Engine ----
    /** Impact+inactivity / struggle detection while monitoring (on default). */
    var silentRescueEnabled: Boolean
        get() = safeBoolean("silent_rescue", true)
        set(v) { prefs.edit().putBoolean("silent_rescue", v).commit() }
    /** SHA-256 hashes only; plain PINs never stored. */
    var safePinHash: String
        get() = safeString("safe_pin_hash") ?: ""
        set(v) { prefs.edit().putString("safe_pin_hash", v).commit() }
    var duressPinHash: String
        get() = safeString("duress_pin_hash") ?: ""
        set(v) { prefs.edit().putString("duress_pin_hash", v).commit() }
    /**
     * Incident hidden by a duress PIN: screen looks cancelled, alert
     * secretly continues. Cleared when the incident really ends.
     */
    var duressHiddenIncidentId: String
        get() = safeString("duress_hidden_incident") ?: ""
        set(v) { prefs.edit().putString("duress_hidden_incident", v).commit() }
    /** Trigger of the pending silent/fall countdown (process-death resume). */
    var pendingSilentTrigger: String
        get() = safeString("pending_silent_trigger") ?: ""
        set(v) = prefs.edit().putString("pending_silent_trigger", v).apply()
    var journeyLastCheckInMs: Long
        get() = safeLong("journey_last_checkin")
        set(v) { prefs.edit().putLong("journey_last_checkin", v).commit() }
    var journeyCheckInAlertedId: String
        get() = safeString("journey_checkin_alerted") ?: ""
        set(v) { prefs.edit().putString("journey_checkin_alerted", v).commit() }

    // ---- 3.0.0 Iris Monitor ----
    var watchMeUntilMs: Long
        get() = safeLong("watch_me_until")
        set(v) { prefs.edit().putLong("watch_me_until", v).commit() }
    var watchMeAlertedUntilMs: Long
        get() = safeLong("watch_me_alerted_until")
        set(v) { prefs.edit().putLong("watch_me_alerted_until", v).commit() }
    var irisRiskLine: String
        get() = safeString("iris_risk_line") ?: ""
        set(v) = prefs.edit().putString("iris_risk_line", v).apply()
    var incidentPacket: String
        get() = safeString("incident_packet") ?: ""
        set(v) = prefs.edit().putString("incident_packet", v).apply()

    // ---- 3.1.0 Universal Watch + Child Mode ----
    var childModeEnabled: Boolean
        get() = safeBoolean("child_mode")
        set(v) { prefs.edit().putBoolean("child_mode", v).commit() }
    var watchHeartRateBpm: Int
        get() = safeLong("watch_bpm").toInt()
        set(v) = prefs.edit().putLong("watch_bpm", v.toLong()).apply()
    var watchHeartRateAtMs: Long
        get() = safeLong("watch_bpm_at")
        set(v) = prefs.edit().putLong("watch_bpm_at", v).apply()
    var watchHeartRateSource: String
        get() = safeString("watch_bpm_source") ?: ""
        set(v) = prefs.edit().putString("watch_bpm_source", v).apply()
    var watchDeviceName: String
        get() = safeString("watch_device_name") ?: ""
        set(v) = prefs.edit().putString("watch_device_name", v).apply()
    var watchBpmHistoryCsv: String
        get() = safeString("watch_bpm_history") ?: ""
        set(v) = prefs.edit().putString("watch_bpm_history", v).apply()
    // ---- 3.2.0 Watch Center ----
    var watchBpSystolic: Int
        get() = safeLong("watch_bp_sys").toInt()
        set(v) = prefs.edit().putLong("watch_bp_sys", v.toLong()).apply()
    var watchBpDiastolic: Int
        get() = safeLong("watch_bp_dia").toInt()
        set(v) = prefs.edit().putLong("watch_bp_dia", v.toLong()).apply()
    var watchBpAtMs: Long
        get() = safeLong("watch_bp_at")
        set(v) = prefs.edit().putLong("watch_bp_at", v).apply()
    var watchSpo2Percent: Int
        get() = safeLong("watch_spo2").toInt()
        set(v) = prefs.edit().putLong("watch_spo2", v.toLong()).apply()
    var watchSpo2AtMs: Long
        get() = safeLong("watch_spo2_at")
        set(v) = prefs.edit().putLong("watch_spo2_at", v).apply()
    var watchLiveServicesCsv: String
        get() = safeString("watch_live_services") ?: ""
        set(v) = prefs.edit().putString("watch_live_services", v).apply()
    var watchQrRaw: String
        get() = safeString("watch_qr_raw") ?: ""
        set(v) = prefs.edit().putString("watch_qr_raw", v).apply()
    // ---- 3.3.0 Safety Status ----
    /** Watch battery % from BLE Battery Service; -1 = not exposed. */
    var watchBatteryPercent: Int
        get() = safeLong("watch_battery_pct", -1L).toInt()
        set(v) = prefs.edit().putLong("watch_battery_pct", v.toLong()).apply()
    var watchBatteryAtMs: Long
        get() = safeLong("watch_battery_at")
        set(v) = prefs.edit().putLong("watch_battery_at", v).apply()
    var watchDisconnectAlertEnabled: Boolean
        get() = safeBoolean("watch_disconnect_alert", true)
        set(v) { prefs.edit().putBoolean("watch_disconnect_alert", v).commit() }
    var watchLastConnectedAtMs: Long
        get() = safeLong("watch_last_connected_at")
        set(v) = prefs.edit().putLong("watch_last_connected_at", v).apply()
    var watchLastDisconnectedAtMs: Long
        get() = safeLong("watch_last_disconnected_at")
        set(v) = prefs.edit().putLong("watch_last_disconnected_at", v).apply()
    var watchDisconnectAlertAtMs: Long
        get() = safeLong("watch_disconnect_alert_at")
        set(v) = prefs.edit().putLong("watch_disconnect_alert_at", v).apply()
    /** One-tap silent Stop sharing (Safety Status). */
    var statusSharingStopped: Boolean
        get() = safeBoolean("status_sharing_stopped")
        set(v) { prefs.edit().putBoolean("status_sharing_stopped", v).commit() }

    var tutorialSeen: Boolean
        get() = safeBoolean("tutorial_seen")
        set(v) { prefs.edit().putBoolean("tutorial_seen", v).commit() }
    var lastDirectCallIncidentId: String
        get() = safeString("last_direct_call_incident") ?: ""
        set(v) { prefs.edit().putString("last_direct_call_incident", v).commit() }

    // ---- fall / wake trigger flags (set by JourneyService, read by UI) ----
    /** Epoch ms when a suspected-fall countdown ends; 0 = none pending. */
    var pendingFallDeadlineMs: Long
        get() = safeLong("pending_fall_deadline")
        set(v) = prefs.edit().putLong("pending_fall_deadline", v).apply()
    /** Last automatic trigger message for the UI status line. */
    var lastAutoTrigger: String
        get() = safeString("last_auto_trigger") ?: ""
        set(v) = prefs.edit().putString("last_auto_trigger", v).apply()
    /**
     * Incident Iris is currently handling automatically (fall expiry /
     * wake phrase / Guardian Call silence), or "" when no takeover is
     * active. Persisted so a process death or reboot can resume the
     * takeover instead of silently dropping it. Cleared on stand-down.
     */
    var takeoverIncidentId: String
        get() = safeString("takeover_incident_id") ?: ""
        // commit: must survive process death immediately after takeover.
        set(v) { prefs.edit().putString("takeover_incident_id", v).commit() }
    var takeoverStartedAtMs: Long
        get() = safeLong("takeover_started_at")
        set(v) { prefs.edit().putLong("takeover_started_at", v).commit() }

    // ---- 2.5.0 persisted escalation snapshot (process-death recovery) ----
    fun saveEscalationSnapshot(
        snapshot: com.vaishnav.safenet.domain.EscalationSnapshot
    ) {
        prefs.edit().putString(
            "escalation_snapshot",
            com.vaishnav.safenet.domain.ReliabilityLogic.encodeSnapshot(snapshot)
        ).commit()
    }

    fun escalationSnapshot(): com.vaishnav.safenet.domain.EscalationSnapshot? =
        com.vaishnav.safenet.domain.ReliabilityLogic
            .decodeSnapshot(safeString("escalation_snapshot"))

    fun clearEscalationSnapshot() {
        prefs.edit().remove("escalation_snapshot").commit()
    }

    // ---- Iris dispatch records ----
    fun dispatchRecords(incidentId: String): List<DispatchRecord> =
        readArray("dispatch").filter { it.optString("incident") == incidentId }.map {
            DispatchRecord(it.optString("id"), incidentId, it.optString("gid"),
                it.optString("gname"), it.optString("gphone"), it.optInt("priority", 1),
                it.optString("channel"), it.optString("state"),
                it.optLong("at"), it.optLong("updated"))
        }.sortedWith(compareBy({ it.priority }, { it.atMs }))

    fun saveDispatchRecords(records: List<DispatchRecord>) {
        val others = readArray("dispatch")
            .filter { o -> records.none { it.id == o.optString("id") } }
        val merged = others + records.map { r ->
            JSONObject().put("id", r.id).put("incident", r.incidentId)
                .put("gid", r.guardianId).put("gname", r.guardianName)
                .put("gphone", r.guardianPhone).put("priority", r.priority)
                .put("channel", r.channel).put("state", r.state)
                .put("at", r.atMs).put("updated", r.updatedAtMs)
        }
        writeArray("dispatch", merged.takeLast(400))
    }

    fun updateDispatchState(recordId: String, state: String) {
        val all = readArray("dispatch").map { o ->
            if (o.optString("id") == recordId) {
                o.put("state", state).put("updated", System.currentTimeMillis())
            }
            o
        }
        writeArray("dispatch", all)
    }

    // ---- location trail (journey/incident only, capped) ----
    fun appendTrail(fix: LocationFix) {
        val last = trail().lastOrNull()
        // Throttle: keep a point at most every ~15 s unless moved a lot.
        if (last != null && fix.atMs - last.atMs < 15_000) return
        val list = (trail() + fix).takeLast(200)
        writeArray("trail", list.map {
            JSONObject().put("lat", it.lat).put("lng", it.lng)
                .put("acc", it.accuracyMeters.toDouble()).put("at", it.atMs)
        })
    }

    fun trail(): List<LocationFix> = readArray("trail").map {
        LocationFix(it.optDouble("lat"), it.optDouble("lng"),
            it.optDouble("acc", 0.0).toFloat(), it.optLong("at"))
    }

    fun clearTrail() = prefs.edit().remove("trail").apply()

    // ---- guardians ----
    fun guardians(): List<Guardian> = readArray("guardians").map {
        Guardian(it.optString("id"), it.optString("name"), it.optString("phone"),
            it.optString("relation", "Guardian"), it.optInt("priority", 1),
            it.optString("status", "invited"), it.optBoolean("canView", true))
    }.sortedBy { it.priority }

    fun saveGuardian(g: Guardian) {
        val list = guardians().filter { it.id != g.id } + g
        writeArray("guardians", list.map {
            JSONObject().put("id", it.id).put("name", it.name).put("phone", it.phone)
                .put("relation", it.relation).put("priority", it.priority)
                .put("status", it.status).put("canView", it.canViewLocation)
        })
    }

    fun removeGuardian(id: String) {
        writeArray("guardians", guardians().filter { it.id != id }.map {
            JSONObject().put("id", it.id).put("name", it.name).put("phone", it.phone)
                .put("relation", it.relation).put("priority", it.priority)
                .put("status", it.status).put("canView", it.canViewLocation)
        })
    }

    // ---- journey ----
    fun activeJourney(): Journey? {
        return try {
            val s = safeString("journey") ?: return null
            val o = JSONObject(s)
            val j = Journey(o.optString("id"), o.optString("dest"), o.optInt("mins"),
                o.optLong("started"), o.optString("status", "active"))
            if (j.status == "active" || j.status == "overdue") j else null
        } catch (e: Exception) { null }
    }

    fun saveJourney(j: Journey?) {
        if (j == null) { prefs.edit().remove("journey").commit(); return }
        prefs.edit().putString("journey", JSONObject()
            .put("id", j.id).put("dest", j.destination).put("mins", j.expectedMinutes)
            .put("started", j.startedAtMs).put("status", j.status).toString()).commit()
    }

    // ---- incidents + timeline ----
    fun incidents(): List<Incident> = readArray("incidents").map {
        Incident(it.optString("id"), it.optInt("level"), it.optString("status"),
            it.optString("trigger", "manual"), it.optLong("started"),
            if (it.isNull("reason")) null else it.optString("reason"))
    }.sortedByDescending { it.startedAtMs }

    fun incidentById(id: String): Incident? = incidents().firstOrNull { it.id == id }

    /** Latest incident that has not been stood down / closed, if any. */
    fun activeIncident(): Incident? = incidents().firstOrNull {
        it.status != "stood_down" && it.status != "closed"
    }

    fun saveIncident(i: Incident) {
        val list = (incidents().filter { it.id != i.id } + i).take(50)
        writeArray("incidents", list.map {
            JSONObject().put("id", it.id).put("level", it.level).put("status", it.status)
                .put("trigger", it.triggerType).put("started", it.startedAtMs)
                .put("reason", it.standDownReason ?: JSONObject.NULL)
        })
    }

    fun timeline(incidentId: String): List<TimelineEvent> = readArray("timeline")
        .filter { it.optString("incident") == incidentId }
        .map { TimelineEvent(it.optString("id"), incidentId, it.optString("msg"), it.optLong("at")) }
        .sortedBy { it.atMs }

    fun addTimeline(incidentId: String, message: String) {
        val all = readArray("timeline").toMutableList()
        all += JSONObject().put("id", UUID.randomUUID().toString()).put("incident", incidentId)
            .put("msg", message).put("at", System.currentTimeMillis())
        writeArray("timeline", all.takeLast(300))
    }

    // ---- zones / evidence ----
    fun zones(): List<SafetyZone> = readArray("zones").map {
        SafetyZone(it.optString("id"), it.optString("name"), it.optDouble("lat"),
            it.optDouble("lng"), it.optInt("radius", 200))
    }

    fun saveZone(z: SafetyZone) = writeArray("zones", (zones().filter { it.id != z.id } + z).map {
        JSONObject().put("id", it.id).put("name", it.name).put("lat", it.lat)
            .put("lng", it.lng).put("radius", it.radiusMeters)
    })

    fun removeZone(id: String) = writeArray("zones", zones().filter { it.id != id }.map {
        JSONObject().put("id", it.id).put("name", it.name).put("lat", it.lat)
            .put("lng", it.lng).put("radius", it.radiusMeters)
    })

    fun evidenceNotes(): List<EvidenceNote> = readArray("evidence").map {
        EvidenceNote(it.optString("id"), it.optString("text"), it.optLong("at"))
    }.sortedByDescending { it.atMs }

    fun addEvidenceNote(text: String) {
        val list = evidenceNotes() + EvidenceNote(UUID.randomUUID().toString(), text, System.currentTimeMillis())
        writeArray("evidence", list.map {
            JSONObject().put("id", it.id).put("text", it.text).put("at", it.atMs)
        })
    }

    // ---- offline queue ----
    fun queue(): List<QueuedAction> = readArray("queue").map {
        QueuedAction(it.optString("id"), it.optString("kind"), it.optString("payload"),
            it.optLong("at"), it.optInt("attempts", 0))
    }

    fun enqueue(kind: String, payload: JSONObject) {
        val list = queue() + QueuedAction(UUID.randomUUID().toString(), kind, payload.toString(), System.currentTimeMillis())
        writeQueue(list)
    }

    fun writeQueue(list: List<QueuedAction>) = writeArray("queue", list.map {
        JSONObject().put("id", it.id).put("kind", it.kind).put("payload", it.payloadJson)
            .put("at", it.atMs).put("attempts", it.attempts)
    })

    // ---- last location (only while journey/incident active) ----
    fun saveLastFix(fix: LocationFix) = prefs.edit()
        .putString("last_fix", "${fix.lat},${fix.lng},${fix.accuracyMeters},${fix.atMs}").apply()

    fun lastFix(): LocationFix? {
        val s = safeString("last_fix") ?: return null
        val p = s.split(","); if (p.size != 4) return null
        return try {
            LocationFix(p[0].toDouble(), p[1].toDouble(), p[2].toFloat(), p[3].toLong())
        } catch (e: Exception) { null }
    }

    /**
     * 2.3.0 Delete all data: erase every SafeNet record on this phone
     * (guardians, journey, incidents, dispatch, trail, last fix, zones,
     * evidence notes, queue, voice profile, consents, settings).
     * Returns true only if the wipe committed to disk.
     */
    fun deleteAllData(): Boolean = try {
        prefs.edit().clear().commit()
    } catch (e: Exception) { false }

    private fun safeBoolean(key: String, default: Boolean = false): Boolean =
        try { prefs.getBoolean(key, default) } catch (e: Exception) { default }
    private fun safeString(key: String): String? =
        try { prefs.getString(key, null) } catch (e: Exception) { null }
    private fun safeLong(key: String, default: Long = 0L): Long =
        try { prefs.getLong(key, default) } catch (e: Exception) { default }

    private fun readArray(key: String): List<JSONObject> {
        val s = safeString(key) ?: return emptyList()
        return try {
            val arr = JSONArray(s)
            (0 until arr.length()).mapNotNull {
                try { arr.getJSONObject(it) } catch (e: Exception) { null }
            }
        } catch (e: Exception) { emptyList() }
    }

    private fun writeArray(key: String, items: List<JSONObject>) {
        val arr = JSONArray(); items.forEach { arr.put(it) }
        // commit(), not apply(): guardians/zones/notes/incidents are
        // user saves — they must be on disk before we tell the user
        // "saved", even if the app is force-stopped right after.
        prefs.edit().putString(key, arr.toString()).commit()
    }
}
