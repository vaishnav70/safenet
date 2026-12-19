package com.vaishnav.safenet.data

import com.vaishnav.safenet.SafeNetApp
import com.vaishnav.safenet.domain.IncidentLevel
import org.json.JSONObject
import java.util.UUID

/**
 * Single incident-creation path shared by the UI, fall detection and the
 * wake phrase: local save + timeline + Iris dispatch plan first (works
 * offline), then Supabase sync / offline queue.
 */
object IncidentCreator {

    fun createLocal(
        app: SafeNetApp,
        level: IncidentLevel,
        trigger: String,
        note: String
    ): Pair<Incident, List<DispatchRecord>> {
        val incident = Incident(
            UUID.randomUUID().toString(), level.value, level.status, trigger,
            System.currentTimeMillis()
        )
        app.localStore.saveIncident(incident)
        app.localStore.addTimeline(incident.id, note)
        val dispatch = DispatchManager.createPlan(app, incident)
        return incident to dispatch
    }

    /** Sync incident + created event + dispatch audit events; queue on failure. */
    suspend fun sync(app: SafeNetApp, incident: Incident, dispatch: List<DispatchRecord>, note: String) {
        val session = app.sessionStore.load()
        val level = IncidentLevel.fromValue(incident.level)
        val body = JSONObject()
            .put("id", incident.id)
            .put("level", incident.level)
            .put("status", level.status)
            .put("trigger_type", incident.triggerType)
        if (session != null) body.put("user_id", session.userId)
        if (session == null) {
            app.localStore.enqueue("incident", body)
        } else {
            val r = app.supabase.insertRow("incidents", body)
            if (r is ApiResult.Err) app.localStore.enqueue("incident", body)
            val event = JSONObject().put("incident_id", incident.id)
                .put("actor_user_id", session.userId)
                .put("event_type", "created").put("message", note)
            val er = app.supabase.insertRow("incident_events", event)
            if (er is ApiResult.Err) app.localStore.enqueue("dispatch_event", event)
        }
        DispatchManager.syncPlan(app, incident, dispatch)
    }
}
