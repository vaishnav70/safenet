package com.vaishnav.safenet.service

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper

/**
 * Suppresses the SpeechRecognizer start/stop "beep" (very noticeable on
 * HyperOS/MIUI when Guardian Mode restarts listening with screen off).
 *
 * There is no official API to disable the beep: the recognition service
 * (usually Google's) plays it itself, and which stream it uses varies by
 * OEM/Android version (notification/system historically, media on newer
 * Google services). Workaround: save those stream volumes, set them to 0
 * only for the brief start/restart moment, then restore the exact saved
 * values. Music/notifications are therefore ducked for <1 s per restart,
 * and restarts themselves are now far less frequent (longer sessions +
 * backoff in JourneyService/GuardianCallActivity).
 *
 * Safety: never touches STREAM_RING / STREAM_ALARM / STREAM_VOICE_CALL,
 * so incoming calls and alarms are unaffected. Every call is best-effort:
 * some OEMs/DND policies refuse volume changes, and that must never
 * block listening. If the user changed a volume during the mute window
 * we still restore the saved value (window is under a second).
 *
 * Evaluated alternative (2.0.0): Vosk offline recognizer has no beep and
 * needs no network, but its small English model alone is ~40 MB plus
 * ~10 MB native lib and ~300 MB RAM at runtime, on top of the current
 * ~58 MB MapLibre APK — too heavy for the one-week core freeze and for
 * low-end phones. Revisit post-deadline as an optional model download.
 */
object BeepSuppressor {
    private val handler = Handler(Looper.getMainLooper())
    private var saved: Map<Int, Int>? = null
    private var restoreRunnable: Runnable? = null

    private val streams = intArrayOf(
        AudioManager.STREAM_NOTIFICATION,
        AudioManager.STREAM_SYSTEM,
        AudioManager.STREAM_MUSIC
    )

    /**
     * Mute beep streams now; restore after [muteMs]. Call immediately
     * before SpeechRecognizer.startListening(). Repeated calls extend
     * the window without losing the originally saved volumes.
     */
    fun muteBriefly(context: Context, muteMs: Long = 700L) {
        val am = context.getSystemService(Context.AUDIO_SERVICE)
            as? AudioManager ?: return
        if (saved == null) {
            val map = mutableMapOf<Int, Int>()
            for (stream in streams) {
                try {
                    val volume = am.getStreamVolume(stream)
                    if (volume > 0) {
                        am.setStreamVolume(
                            stream, 0,
                            AudioManager.FLAG_REMOVE_SOUND_AND_VIBRATE
                        )
                        map[stream] = volume
                    }
                } catch (e: Exception) {
                    // DND policy / OEM refusal: skip this stream, keep listening.
                }
            }
            saved = map
        }
        restoreRunnable?.let { handler.removeCallbacks(it) }
        val restore = Runnable { restoreNow(context) }
        restoreRunnable = restore
        handler.postDelayed(restore, muteMs)
    }

    /** Restore saved volumes immediately (service/activity stopping). */
    fun restoreNow(context: Context) {
        restoreRunnable?.let { handler.removeCallbacks(it) }
        restoreRunnable = null
        val map = saved ?: return
        saved = null
        val am = context.getSystemService(Context.AUDIO_SERVICE)
            as? AudioManager ?: return
        for ((stream, volume) in map) {
            try {
                am.setStreamVolume(
                    stream, volume,
                    AudioManager.FLAG_REMOVE_SOUND_AND_VIBRATE
                )
            } catch (e: Exception) {
                // Best effort only.
            }
        }
    }
}
