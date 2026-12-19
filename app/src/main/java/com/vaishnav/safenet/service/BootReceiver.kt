package com.vaishnav.safenet.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.vaishnav.safenet.SafeNetApp
import com.vaishnav.safenet.domain.GuardianModeLogic

/**
 * Restarts Guardian Mode / an in-progress Iris takeover after reboot or
 * app update — ONLY when the user had explicitly enabled Guardian Mode
 * with fall/voice consent still on, a takeover was in progress, or a fall
 * countdown was still pending (see [GuardianModeLogic.shouldRestartOnBoot]).
 *
 * Honest limits: some OEMs (Xiaomi/Oppo/Vivo/...) block boot autostart
 * unless the user also allows autostart for SafeNet in system settings,
 * and Android may refuse the microphone foreground-service type for a
 * boot-started service; JourneyService falls back stepwise and its
 * notification + voice status say what is actually running.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_QUICKBOOT_POWERON &&
            action != "android.intent.action.QUICKBOOT_POWERON" &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }
        val app = context.applicationContext as? SafeNetApp ?: return
        val store = app.localStore
        val takeoverInProgress = store.takeoverIncidentId.isNotBlank()
        val fallCountdownPending = store.pendingFallDeadlineMs > 0L
        val shouldRestart = GuardianModeLogic.shouldRestartOnBoot(
            guardianModeEnabled = store.guardianModeEnabled,
            fallDetectionConsent = store.fallDetectionConsent,
            voiceTriggerConsent = store.voiceTriggerConsent,
            takeoverInProgress = takeoverInProgress
        ) || fallCountdownPending
        if (!shouldRestart) return

        val serviceIntent = Intent(context, JourneyService::class.java).apply {
            if (store.guardianModeEnabled) {
                putExtra(JourneyService.EXTRA_GUARDIAN_MODE, true)
            }
            putExtra(
                JourneyService.EXTRA_LABEL,
                when {
                    takeoverInProgress -> "Iris is handling"
                    store.guardianModeEnabled -> "Guardian Mode on"
                    else -> "SafeNet monitoring"
                }
            )
        }
        try {
            ContextCompat.startForegroundService(context, serviceIntent)
            store.lastAutoTrigger = when {
                takeoverInProgress ->
                    "Phone restarted. Iris resumed the takeover: location sending, " +
                        "guardians already contacted."
                else ->
                    "Phone restarted. Guardian Mode resumed because you had it on."
            }
        } catch (e: Exception) {
            // ForegroundServiceStartNotAllowedException / SecurityException:
            // tell the user honestly instead of pretending monitoring is on.
            val message =
                "Phone restarted but Android/OEM settings blocked SafeNet from " +
                    "resuming monitoring. Open SafeNet and start Guardian Mode, " +
                    "and allow autostart for SafeNet in system settings."
            store.lastAutoTrigger = message
            VoiceStatusStore.setStatus(
                context, message, listening = false, mode = "OFF"
            )
        }
    }
}
