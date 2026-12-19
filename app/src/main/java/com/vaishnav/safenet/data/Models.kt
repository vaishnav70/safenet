package com.vaishnav.safenet.data

data class Session(
    val accessToken: String,
    val refreshToken: String,
    val userId: String,
    val email: String?,
    val phone: String?,
    val expiresAtEpochSec: Long
) {
    val isExpired: Boolean get() = System.currentTimeMillis() / 1000 >= expiresAtEpochSec - 60
}

data class Profile(val id: String, val fullName: String, val phone: String?, val language: String)

data class Guardian(
    val id: String,
    val name: String,
    val phone: String,
    val relation: String,
    val priority: Int,
    val status: String, // invited | accepted | revoked
    val canViewLocation: Boolean = true
)

data class Journey(
    val id: String,
    val destination: String,
    val expectedMinutes: Int,
    val startedAtMs: Long,
    val status: String = "active" // active | arrived | overdue | escalated | cancelled
) {
    val expectedArrivalMs: Long get() = startedAtMs + expectedMinutes * 60_000L
    fun minutesOverdue(nowMs: Long): Long = (nowMs - expectedArrivalMs) / 60_000L
}

data class Incident(
    val id: String,
    val level: Int,
    val status: String,
    val triggerType: String,
    val startedAtMs: Long,
    val standDownReason: String? = null
)

data class TimelineEvent(val id: String, val incidentId: String, val message: String, val atMs: Long)

data class SafetyZone(val id: String, val name: String, val lat: Double, val lng: Double, val radiusMeters: Int)

data class EvidenceNote(val id: String, val text: String, val atMs: Long)

data class QueuedAction(val id: String, val kind: String, val payloadJson: String, val atMs: Long, val attempts: Int = 0)

data class LocationFix(val lat: Double, val lng: Double, val accuracyMeters: Float, val atMs: Long)

/** One Iris dispatch attempt for an incident (auto-call queue + fallbacks). */
data class DispatchRecord(
    val id: String,
    val incidentId: String,
    val guardianId: String,
    val guardianName: String,
    val guardianPhone: String,
    val priority: Int,
    val channel: String, // iris_auto_call | dial | whatsapp | sms
    val state: String,   // queued | provider_pending | fallback_dial | whatsapp | sms | no_answer | next | acknowledged | done
    val atMs: Long,
    val updatedAtMs: Long
)
