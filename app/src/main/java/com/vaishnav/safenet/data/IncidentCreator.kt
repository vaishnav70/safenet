package com.vaishnav.safenet.data

import com.vaishnav.safenet.SafeNetApp
import com.vaishnav.safenet.domain.IncidentLevel
import org.json.JSONObject
import java.util.UUID

/**
 * Single incident-creation path shared by the UI, fall detection and the
 * wake phrase: local save + timeline + Iris dispatch plan first (works
 * offline), then Supabase sync / offline queue.
 *
 * [createOrEscalateTakeover] is the automatic-takeover path: fall expiry,
 * a help wake phrase, or Guardian Call silence. It reuses an already
 * active incident (escalating it to at least the takeover level) instead
 * of creating a duplicate, so location sync and dispatch stay on one
 * incident.
 */
object IncidentCreator {

    /** Result of [createOrEscalateTakeover]. */
    data class TakeoverIncident(
        val incident: Incident,
        val dispatch: List<DispatchRecord>,
        /** True when a brand-new incident row was created locally. */
        val isNew: Boolean,
        /** True when a dispatch plan was created by this call. */
        val planCreated: Boolean
    )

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

    /**
     * Start (or escalate into) an Iris takeover incident at [level].
     * Fall expiry and help answers pass L3; Guardian Call silence passes
     * L2 and the takeover loop escalates it if nobody acknowledges.
     */
    fun createOrEscalateTakeover(
        app: SafeNetApp,
        level: IncidentLevel,
        trigger: String,
        note: String
    ): TakeoverIncident {
        val existing = app.localStore.activeIncident()
        if (existing == null) {
            val (incident, dispatch) = createLocal(app, level, trigger, note)
            return TakeoverIncident(incident, dispatch, isNew = true, planCreated = true)
        }
        val escalatedLevel = IncidentLevel.fromValue(maxOf(existing.level, level.value))
        val updated = existing.copy(level = escalatedLevel.value, status = escalatedLevel.status)
        app.localStore.saveIncident(updated)
        app.localStore.addTimeline(updated.id, note)
        if (escalatedLevel.value > existing.level) {
            app.localStore.addTimeline(
                updated.id,
                "Iris escalated this incident to ${escalatedLevel.label} and is taking over."
            )
        }
        val existingRecords = app.localStore.dispatchRecords(updated.id)
        val planCreated = existingRecords.isEmpty()
        val dispatch = if (planCreated) {
            DispatchManager.createPlan(app, updated)
        } else {
            existingRecords
        }
        return TakeoverIncident(updated, dispatch, isNew = false, planCreated = planCreated)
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

    /**
     * Sync a takeover. A new incident uses the full [sync] path. An
     * escalated existing incident only audits a takeover event (re-inserting
     * the incident row would conflict), plus the plan audit if the plan was
     * created by this takeover. Dispatch contacting itself is audited
     * separately by [DispatchManager.requestDispatchToAllGuardians], which
     * the service calls after this so incident rows exist before
     * dispatch_requested events reference them.
     */
    suspend fun syncTakeover(app: SafeNetApp, takeover: TakeoverIncident, note: String) {
        if (takeover.isNew) {
            sync(app, takeover.incident, takeover.dispatch, note)
            return
        }
        DispatchManager.auditEvent(
            app, takeover.incident.id, "takeover_started",
            "Iris takeover on existing incident " +
                "(${IncidentLevel.fromValue(takeover.incident.level).label}): $note"
        )
        if (takeover.planCreated) {
            DispatchManager.syncPlan(app, takeover.incident, takeover.dispatch)
        }
    }
}
