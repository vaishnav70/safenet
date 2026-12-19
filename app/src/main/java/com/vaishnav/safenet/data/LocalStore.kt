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
        get() = prefs.getBoolean("large_text", false)
        set(v) = prefs.edit().putBoolean("large_text", v).apply()
    var highContrast: Boolean
        get() = prefs.getBoolean("high_contrast", false)
        set(v) = prefs.edit().putBoolean("high_contrast", v).apply()
    var triggerPhrase: String
        get() = prefs.getString("trigger_phrase", "SafeNet madad") ?: "SafeNet madad"
        set(v) = prefs.edit().putString("trigger_phrase", v).apply()
    var voiceTriggerConsent: Boolean
        get() = prefs.getBoolean("voice_consent", false)
        set(v) = prefs.edit().putBoolean("voice_consent", v).apply()
    var displayName: String
        get() = prefs.getString("display_name", "") ?: ""
        set(v) = prefs.edit().putString("display_name", v).apply()

    // ---- guardians ----
    fun guardians(): List<Guardian> = readArray("guardians").map {
        Guardian(it.getString("id"), it.getString("name"), it.getString("phone"),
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
        val s = prefs.getString("journey", null) ?: return null
        val o = JSONObject(s)
        val j = Journey(o.getString("id"), o.getString("dest"), o.getInt("mins"),
            o.getLong("started"), o.optString("status", "active"))
        return if (j.status == "active" || j.status == "overdue") j else null
    }

    fun saveJourney(j: Journey?) {
        if (j == null) { prefs.edit().remove("journey").apply(); return }
        prefs.edit().putString("journey", JSONObject()
            .put("id", j.id).put("dest", j.destination).put("mins", j.expectedMinutes)
            .put("started", j.startedAtMs).put("status", j.status).toString()).apply()
    }

    // ---- incidents + timeline ----
    fun incidents(): List<Incident> = readArray("incidents").map {
        Incident(it.getString("id"), it.getInt("level"), it.getString("status"),
            it.optString("trigger", "manual"), it.getLong("started"),
            if (it.isNull("reason")) null else it.optString("reason"))
    }.sortedByDescending { it.startedAtMs }

    fun saveIncident(i: Incident) {
        val list = (incidents().filter { it.id != i.id } + i).take(50)
        writeArray("incidents", list.map {
            JSONObject().put("id", it.id).put("level", it.level).put("status", it.status)
                .put("trigger", it.triggerType).put("started", it.startedAtMs)
                .put("reason", it.standDownReason ?: JSONObject.NULL)
        })
    }

    fun timeline(incidentId: String): List<TimelineEvent> = readArray("timeline")
        .filter { it.getString("incident") == incidentId }
        .map { TimelineEvent(it.getString("id"), incidentId, it.getString("msg"), it.getLong("at")) }
        .sortedBy { it.atMs }

    fun addTimeline(incidentId: String, message: String) {
        val all = readArray("timeline").toMutableList()
        all += JSONObject().put("id", UUID.randomUUID().toString()).put("incident", incidentId)
            .put("msg", message).put("at", System.currentTimeMillis())
        writeArray("timeline", all.takeLast(300))
    }

    // ---- zones / evidence ----
    fun zones(): List<SafetyZone> = readArray("zones").map {
        SafetyZone(it.getString("id"), it.getString("name"), it.getDouble("lat"),
            it.getDouble("lng"), it.optInt("radius", 200))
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
        EvidenceNote(it.getString("id"), it.getString("text"), it.getLong("at"))
    }.sortedByDescending { it.atMs }

    fun addEvidenceNote(text: String) {
        val list = evidenceNotes() + EvidenceNote(UUID.randomUUID().toString(), text, System.currentTimeMillis())
        writeArray("evidence", list.map {
            JSONObject().put("id", it.id).put("text", it.text).put("at", it.atMs)
        })
    }

    // ---- offline queue ----
    fun queue(): List<QueuedAction> = readArray("queue").map {
        QueuedAction(it.getString("id"), it.getString("kind"), it.getString("payload"),
            it.getLong("at"), it.optInt("attempts", 0))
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
        val s = prefs.getString("last_fix", null) ?: return null
        val p = s.split(","); if (p.size != 4) return null
        return LocationFix(p[0].toDouble(), p[1].toDouble(), p[2].toFloat(), p[3].toLong())
    }

    private fun readArray(key: String): List<JSONObject> {
        val s = prefs.getString(key, null) ?: return emptyList()
        val arr = JSONArray(s)
        return (0 until arr.length()).map { arr.getJSONObject(it) }
    }

    private fun writeArray(key: String, items: List<JSONObject>) {
        val arr = JSONArray(); items.forEach { arr.put(it) }
        prefs.edit().putString(key, arr.toString()).apply()
    }
}
