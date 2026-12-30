package com.vaishnav.safenet.domain

/** 2.7.0 P0 audit: every real SOS trigger goes through ONE takeover/
 *  dispatch coordinator (JourneyService.startTakeover). No trigger may
 *  create a local-only incident that never contacts guardians. */
object SosCoordinatorLogic {
    val realTriggers = setOf(
        "triple_tap", "voice", "quick_settings_tile", "home_widget",
        "fall", "shake", "gesture", "manual", "journey_overdue"
    )
    fun isRealSosTrigger(trigger: String): Boolean = trigger in realTriggers

    /** Ack race: re-check immediately before contacting each guardian.
     *  An acknowledgement (or stand-down) that landed while the previous
     *  guardian was being contacted must stop the next contact. */
    fun mayContactNextGuardian(acknowledged: Boolean, stoodDown: Boolean): Boolean =
        !acknowledged && !stoodDown

    fun stopReason(acknowledged: Boolean, stoodDown: Boolean): String = when {
        stoodDown -> "Iris stopped contacting guardians: incident stood down."
        acknowledged -> "Iris stopped contacting guardians: an acknowledgement " +
            "was recorded on this phone. SafeNet cannot confirm the guardian " +
            "saw the alert unless they told you directly."
        else -> ""
    }

    /** Honest local ack wording: ack is recorded on this phone (user
     *  marked answered / guardian confirmed to user), not proof of
     *  delivery. Never claim guardian received/seen from local state. */
    fun ackWording(who: String): String =
        "$who marked acknowledged on this phone. Iris stopped re-contacting; " +
            "location still sending until you stand down. This does not by " +
            "itself confirm the guardian received or saw the alert."

    fun tileFailureLine(): String =
        "SOS tile could not start SafeNet. Open SafeNet and tap SOS, " +
            "or call 112. No alert was sent by the tile."
    fun widgetFailureLine(): String =
        "SOS widget could not start SafeNet. Open SafeNet and tap SOS, " +
            "or call 112. No alert was sent by the widget."
    fun triggerStartedLine(trigger: String): String =
        "SOS started ($trigger). Iris is contacting your guardians " +
            "in priority order; acknowledgement is not confirmed yet."
}
