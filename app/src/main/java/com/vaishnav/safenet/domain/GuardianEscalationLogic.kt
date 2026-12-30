package com.vaishnav.safenet.domain

/**
 * Guardian escalation chain (2.5.0).
 *
 * Why guardian 2 was never called before: the takeover placed exactly one
 * SIM call (guardian 1, idempotent per incident) and then only repeated
 * SMS/audit cycles. This pure logic drives the missing chain:
 * Guardian 1 first. Automatic guardian 2 -> 3 dialling after 30s is
 * OPT-IN, OFF by default: a blind timer can interrupt a guardian who
 * answered. Default is a big manual Call next guardian button.
 *
 * Acknowledgement or stand-down stops the chain immediately. A manual
 * "no answer" outcome moves to the next guardian without waiting.
 * "No acknowledgement" is honest wording: Android cannot reliably tell
 * an ordinary app whether a human answered a SIM call, so the chain is
 * driven by acknowledgement (guardian confirms in app / user marks
 * answered), never by pretending the call state is known.
 */
object GuardianEscalationLogic {
    const val ACK_WAIT_MS = 30_000L

    /** One placed/opened call attempt for a guardian. */
    data class Attempt(
        val guardianId: String,
        val atMs: Long,
        /** call_placed | dial_opened | no_answer | no_ack_30s */
        val state: String
    )

    enum class Action {
        CALL_NEXT, WAIT, AWAIT_MANUAL, CHAIN_COMPLETE, STOPPED_ACK,
        STOPPED_STANDDOWN, NO_GUARDIANS
    }

    data class Decision(
        val action: Action,
        /** 0-based index into the guardian sequence for CALL_NEXT/WAIT. */
        val guardianIndex: Int = -1,
        val waitRemainingMs: Long = 0L
    )

    val attemptStates = setOf("call_placed", "dial_opened", "no_answer", "no_ack_30s")

    fun isAttemptState(state: String): Boolean = state in attemptStates

    /**
     * Decide the next chain step.
     *
     * @param guardianIds priority-ordered, de-duplicated guardian ids
     * @param attempts call attempts already made for this incident
     */
    fun decide(
        guardianIds: List<String>,
        attempts: List<Attempt>,
        acknowledged: Boolean,
        stoodDown: Boolean,
        nowMs: Long,
        autoChainEnabled: Boolean = false
    ): Decision {
        if (stoodDown) return Decision(Action.STOPPED_STANDDOWN)
        if (acknowledged) return Decision(Action.STOPPED_ACK)
        if (guardianIds.isEmpty()) return Decision(Action.NO_GUARDIANS)

        val attemptedIds = attempts.map { it.guardianId }.toSet()
        val nextIndex = guardianIds.indexOfFirst { it !in attemptedIds }
        if (nextIndex == -1) {
            // Everyone called. Reassurance is due once the last guardian
            // also had their full 30s acknowledgement window.
            val lastAt = attempts.maxOfOrNull { it.atMs } ?: 0L
            val remaining = ACK_WAIT_MS - (nowMs - lastAt)
            return if (remaining <= 0L) Decision(Action.CHAIN_COMPLETE)
            else Decision(Action.WAIT, guardianIds.lastIndex, remaining)
        }
        if (attempts.isEmpty()) return Decision(Action.CALL_NEXT, nextIndex)

        val last = attempts.maxByOrNull { it.atMs }!!
        // Explicit no-answer: do not make the user wait out the window.
        if (last.state == "no_answer" || last.state == "no_ack_30s") {
            return Decision(Action.CALL_NEXT, nextIndex)
        }
        val remaining = ACK_WAIT_MS - (nowMs - last.atMs)
        return when {
            remaining > 0L -> Decision(Action.WAIT, nextIndex, remaining)
            autoChainEnabled -> Decision(Action.CALL_NEXT, nextIndex)
            else -> Decision(Action.AWAIT_MANUAL, nextIndex)
        }
    }

    /** Reassurance shows only after the whole chain had its chance. */
    fun reassuranceDue(
        guardianIds: List<String>,
        attempts: List<Attempt>,
        acknowledged: Boolean,
        stoodDown: Boolean,
        alreadyShown: Boolean,
        nowMs: Long,
        takeoverStartedAtMs: Long = 0L,
        autoChainEnabled: Boolean = false
    ): Boolean {
        if (alreadyShown || acknowledged || stoodDown) return false
        if (guardianIds.isEmpty()) {
            // Nobody to call: still reassure, 30s into the takeover.
            return takeoverStartedAtMs > 0L &&
                nowMs - takeoverStartedAtMs >= ACK_WAIT_MS
        }
        return decide(guardianIds, attempts, acknowledged, stoodDown, nowMs, autoChainEnabled)
            .action == Action.CHAIN_COMPLETE
    }

    /** Guardians who get a prepared WhatsApp message under the option. */
    fun whatsappPreparedIndices(totalGuardians: Int, chainOptionOn: Boolean): List<Int> =
        when {
            totalGuardians <= 0 -> emptyList()
            chainOptionOn -> (0 until totalGuardians).toList()
            else -> listOf(0)
        }

    fun statusLine(
        guardianNames: List<String>,
        attempts: List<Attempt>,
        acknowledged: Boolean,
        stoodDown: Boolean,
        nowMs: Long,
        autoChainEnabled: Boolean = false
    ): String {
        if (stoodDown) return "Guardian chain stopped: stood down."
        if (acknowledged) return "Guardian chain stopped: a guardian acknowledged."
        if (guardianNames.isEmpty()) return "Guardian chain: no guardians in your circle."
        // Attempt count is the reliable progress signal here.
        val called = attempts.size.coerceAtMost(guardianNames.size)
        return when {
            called == 0 ->
                "Guardian chain: calling guardian 1 of ${guardianNames.size} " +
                    "(${guardianNames[0]}). " + if (autoChainEnabled)
                    "No acknowledgement in 30s = next guardian automatically."
                    else "Tap Call next guardian if they do not answer."
            called < guardianNames.size -> {
                val lastAt = attempts.maxOfOrNull { it.atMs } ?: nowMs
                val waitSec = ((ACK_WAIT_MS - (nowMs - lastAt)).coerceAtLeast(0L) + 999L) / 1_000L
                if (autoChainEnabled)
                    "Guardian chain: $called of ${guardianNames.size} called, " +
                        "no acknowledgement yet. Next: guardian ${called + 1} " +
                        "(${guardianNames[called]}) in ${waitSec}s if still no acknowledgement."
                else
                    "Guardian chain: $called of ${guardianNames.size} called, " +
                        "no acknowledgement confirmed yet. Tap Call next guardian " +
                        "(${guardianNames[called]}) if guardian $called did not answer. " +
                        "SafeNet will not auto-dial and interrupt a live call."
            }
            else ->
                "Guardian chain complete: all ${guardianNames.size} guardian(s) " +
                    "called, none acknowledged yet. Call 112 if you can."
        }
    }

    fun timelineNoAck(previousIndex: Int, previousName: String, nextIndex: Int, nextName: String): String =
        "Guardian ${previousIndex + 1} ($previousName) did not acknowledge in 30s. " +
            "Iris is calling guardian ${nextIndex + 1} ($nextName) now."

    fun timelineCalling(oneBasedIndex: Int, total: Int, name: String): String =
        "Guardian escalation $oneBasedIndex/$total: Iris is calling $name now."

    const val AUTO_CHAIN_WARNING =
        "Optional automatic escalation is OFF by default. If ON, SafeNet " +
            "dials the next guardian after 30s without acknowledgement. " +
            "Warning: Android cannot reliably tell whether a human answered, " +
            "so this can interrupt a guardian who is already speaking. " +
            "Manual Call next guardian is the safer default."
}
