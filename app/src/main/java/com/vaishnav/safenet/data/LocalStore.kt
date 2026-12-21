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
        get() = prefs.optString("trigger_phrase", "SafeNet madad") ?: "SafeNet madad"
        set(v) { prefs.edit().putString("trigger_phrase", v).commit() }
    var voiceTriggerConsent: Boolean
        get() = prefs.getBoolean("voice_consent", false)
        set(v) { prefs.edit().putBoolean("voice_consent", v).commit() }
    /** "system" | "light" | "dark" — persisted appearance choice. */
    var themeMode: String
        get() = com.vaishnav.safenet.domain.ThemeModeLogic.normalize(
            prefs.optString("theme_mode", "system"))
        set(v) { prefs.edit().putString(
            "theme_mode",
            com.vaishnav.safenet.domain.ThemeModeLogic.normalize(v)
        ).commit() }
    var displayName: String
        get() = prefs.optString("display_name", "") ?: ""
        set(v) { prefs.edit().putString("display_name", v).commit() }
    /** Accelerometer fall detection consent (off by default). */
    var fallDetectionConsent: Boolean
        get() = prefs.getBoolean("fall_consent", false)
        set(v) { prefs.edit().putBoolean("fall_consent", v).commit() }
    /**
     * Guardian Mode: the user explicitly turned on hands-free monitoring
     * (fall and/or wake phrase) in the visible foreground service. This is
     * the ONLY flag that lets the boot receiver restart monitoring after a
     * reboot / app update; it is cleared when the user stops monitoring.
     */
    var guardianModeEnabled: Boolean
        get() = prefs.getBoolean("guardian_mode_enabled", false)
        set(v) { prefs.edit().putBoolean("guardian_mode_enabled", v).commit() }
    /**
     * Direct-SMS consent (off by default). Even with the Android SEND_SMS
     * permission granted, SafeNet sends SMS directly to guardians during a
     * takeover only when this toggle is also on; otherwise it queues a
     * one-tap sms: intent record. See JourneyService.CONSENT_SMS_TEXT for
     * the exact wording the UI must show before turning this on.
     */
    var smsFallbackConsent: Boolean
        get() = prefs.getBoolean("sms_fallback_consent", false)
        set(v) { prefs.edit().putBoolean("sms_fallback_consent", v).commit() }

    // ---- fall / wake trigger flags (set by JourneyService, read by UI) ----
    /** Epoch ms when a suspected-fall countdown ends; 0 = none pending. */
    var pendingFallDeadlineMs: Long
        get() = prefs.optLong("pending_fall_deadline", 0L)
        set(v) = prefs.edit().putLong("pending_fall_deadline", v).apply()
    /** Last automatic trigger message for the UI status line. */
    var lastAutoTrigger: String
        get() = prefs.optString("last_auto_trigger", "") ?: ""
        set(v) = prefs.edit().putString("last_auto_trigger", v).apply()
    /**
     * Incident Iris is currently handling automatically (fall expiry /
     * wake phrase / Guardian Call silence), or "" when no takeover is
     * active. Persisted so a process death or reboot can resume the
     * takeover instead of silently dropping it. Cleared on stand-down.
     */
    var takeoverIncidentId: String
        get() = prefs.optString("takeover_incident_id", "") ?: ""
        set(v) = prefs.edit().putString("takeover_incident_id", v).apply()
    var takeoverStartedAtMs: Long
        get() = prefs.optLong("takeover_started_at", 0L)
        set(v) = prefs.edit().putLong("takeover_started_at", v).apply()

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
        val s = prefs.optString("journey", null) ?: return null
        val o = JSONObject(s)
        val j = Journey(o.optString("id"), o.optString("dest"), o.optInt("mins"),
            o.optLong("started"), o.optString("status", "active"))
        if (j.status == "active" || j.status == "overdue") j else null
    } catch (e: Exception) { null }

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
        val s = prefs.optString("last_fix", null) ?: return null
        val p = s.split(","); if (p.size != 4) return null
        return try {
            LocationFix(p[0].toDouble(), p[1].toDouble(), p[2].toFloat(), p[3].toLong())
        } catch (e: Exception) { null }
    }

    private fun safeBoolean(key: String): Boolean =
        try { prefs.getBoolean(key, false) } catch (e: Exception) { false }
    private fun safeString(key: String): String? =
        try { prefs.getString(key, null) } catch (e: Exception) { null }

    private fun readArray(key: String): List<JSONObject> {
        val s = prefs.optString(key, null) ?: return emptyList()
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
