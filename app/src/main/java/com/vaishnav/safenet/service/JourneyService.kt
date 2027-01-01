package com.vaishnav.safenet.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.vaishnav.safenet.MainActivity
import com.vaishnav.safenet.R
import com.vaishnav.safenet.SafeNetApp
import com.vaishnav.safenet.data.ApiResult
import com.vaishnav.safenet.data.DispatchManager
import com.vaishnav.safenet.data.IncidentCreator
import com.vaishnav.safenet.data.LocationFix
import com.vaishnav.safenet.domain.FallCountdownDecision
import com.vaishnav.safenet.domain.FallDetector
import com.vaishnav.safenet.domain.FallEvent
import com.vaishnav.safenet.domain.FallTakeoverLogic
import com.vaishnav.safenet.domain.GuardianContactLogic
import com.vaishnav.safenet.domain.ImpactEvent
import com.vaishnav.safenet.domain.ImpactInactivityDetector
import com.vaishnav.safenet.domain.IncidentLevel
import com.vaishnav.safenet.domain.JourneyCheckInLogic
import com.vaishnav.safenet.domain.StruggleDetector
import com.vaishnav.safenet.domain.IncidentLogic
import com.vaishnav.safenet.domain.RecognizerBackoff
import com.vaishnav.safenet.domain.ShakeDetector
import com.vaishnav.safenet.domain.VoiceAnswer
import com.vaishnav.safenet.domain.VoiceAnswerLogic
import com.vaishnav.safenet.domain.WakeAction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.Locale

/**
 * SafeNet's visible foreground service: Safe Journey, Guardian Mode
 * (hands-free fall detection + wake phrase with voice answers), and the
 * Iris automatic takeover.
 *
 * Guardian Mode ("Siri-like", honest version): with the user's consent
 * toggles on, this service listens for the wake phrase, speaks back with
 * text-to-speech, and accepts voice answers ("I am safe", "madad/help",
 * "stand down", "status"). A help wake phrase (e.g. "SafeNet madad") goes
 * straight to takeover; a neutral phrase first gets a Guardian Call check
 * ("Are you safe?") and silence is treated as need. The notification is
 * always visible and says exactly what is listening, with a Stop action.
 *
 * Fall takeover: a suspected fall starts a 30-second cancel countdown
 * (full-screen intent over the lock screen where Android permits it,
 * otherwise a high-priority heads-up notification; tap or say "I am
 * safe"). On expiry with no safe response, or on "Need help", Iris takes
 * control automatically: L3 incident, continuous location sync from this
 * foreground service, dispatch_requested audit events to ALL guardians in
 * priority sequence, direct SMS with a location link when SEND_SMS
 * permission + in-app SMS consent are both on (otherwise queued one-tap
 * sms intent records), and auto-call records that stay honestly
 * provider_pending. Guardian acknowledgement stops re-contacting;
 * stand-down (tap, voice, or in-app) stops the takeover.
 *
 * Honest Android limits (also in [HONEST_LIMITS_TEXT] for the UI):
 * - Speech recognition depends on the device's recognition service
 *   (often Google, may need network, may beep, and can stop when the
 *   screen locks or the OEM kills background mic access). It is not a
 *   guaranteed always-on hotword like Siri/Google Assistant, which use
 *   privileged system/DSP paths third-party apps do not get.
 * - Full-screen intents on Android 14+ need the user to allow them for
 *   SafeNet in Settings unless the app qualifies as calling/alarm.
 * - OEM battery/autostart policies (Xiaomi, Oppo, Vivo, Samsung, ...)
 *   can kill this service or block boot restart despite Android APIs;
 *   the user may need to allow autostart + no battery restriction.
 * - Fall detection is an accelerometer heuristic, not a medical device.
 * - No telephony provider is connected: no automatic voice call is
 *   placed yet (provider_pending). SMS sent from this phone is not
 *   delivery-confirmed.
 */
class JourneyService : Service(), LocationListener, SensorEventListener {

    private enum class ListenMode { WAKE, FALL_ANSWER, GUARDIAN_CALL, TAKEOVER }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var locationManager: LocationManager
    private var journeyId: String? = null
    private var incidentId: String? = null
    private var label: String = "Safe Journey active"

    private var sensorManager: SensorManager? = null
    private val fallDetector = FallDetector()
    private var fallCountdownJob: Job? = null
    private var guardianCallJob: Job? = null
    private var takeoverJob: Job? = null
    private var heartbeatJob: Job? = null
    private var takeoverCycle = 0
    private var ackAnnounced = false

    private var speechRecognizer: SpeechRecognizer? = null
    private var wakeListening = false
    /** GuardianCallActivity owns the mic while it is on screen. */
    private var voicePausedByActivity = false
    /** True while TTS is speaking; recognizer must not hear Iris itself. */
    private var speaking = false
    private var consecutiveRecognizerErrors = 0
    private var consecutiveSilenceErrors = 0
    private val shakeDetector = ShakeDetector()
    // 2.9.0 Silent Rescue: impact+stillness and struggle patterns.
    private val impactDetector = ImpactInactivityDetector()
    private val struggleDetector = StruggleDetector()
    // 3.0.0 Iris Monitor signal timestamps.
    private var lastImpactAtMs = 0L
    private var lastStruggleAtMs = 0L
    private var lastFallAtMs = 0L
    private var recognizerLanguage = "hi-IN"
    private var listenMode = ListenMode.WAKE
    private var lastWakeTriggerAtMs = 0L
    private var lastTakeoverStartMs = 0L
    private val heardRmsDb = mutableListOf<Float>()
    private var lastNotificationUpdateMs = 0L

    private var foregroundStarted = false
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var wakeLock: PowerManager.WakeLock? = null

    private val voicePauseTimeoutRunnable = Runnable {
        if (voicePausedByActivity) {
            voicePausedByActivity = false
            startWakeListeningIfConsented()
        }
    }

    private val app: SafeNetApp get() = application as SafeNetApp
    private val store get() = app.localStore
    private val takeoverActive: Boolean get() = store.takeoverIncidentId.isNotBlank()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        initTts()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                // Legacy stop (MainActivity stand-down / journey end / stop
                // monitoring all use this). During a takeover it means
                // stand down and return to Guardian Mode if the user had
                // enabled it; otherwise it is a full stop.
                if (takeoverActive) {
                    standDownTakeover("Stood down from the app.")
                } else {
                    store.guardianModeEnabled = false
                    stopMonitoring()
                }
                return START_NOT_STICKY
            }
            ACTION_DISABLE_GUARDIAN_MODE -> {
                store.guardianModeEnabled = false
                if (takeoverActive) {
                    standDownTakeover("Monitoring stopped by user.", stopServiceAfter = true)
                } else {
                    stopMonitoring()
                }
                return START_NOT_STICKY
            }
            ACTION_FALL_SAFE -> {
                cancelFallCountdown("You said/tapped 'I am safe'. No incident created.")
                speak("Glad you are safe. Fall alert cancelled.")
                if (!foregroundStarted && !store.guardianModeEnabled) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                return START_STICKY
            }
            ACTION_FALL_HELP -> {
                val trigger = intent.getStringExtra(EXTRA_TRIGGER) ?: "fall"
                fallCountdownJob?.cancel()
                guardianCallJob?.cancel()
                store.pendingFallDeadlineMs = 0L
                // May arrive cold via startForegroundService (accessibility
                // three-tap): go foreground first, then take over.
                ensureForeground()
                startTakeover(
                    IncidentLevel.fromValue(
                        intent.getIntExtra(EXTRA_LEVEL, IncidentLevel.L3.value)),
                    trigger,
                    intent.getStringExtra(EXTRA_NOTE)
                        ?: "Help requested by tap/voice. Iris is taking over."
                )
                return START_STICKY
            }
            ACTION_START_GUARDIAN_CALL -> {
                ensureForeground()
                startFallDetectionIfConsented()
                if (takeoverActive) {
                    launchGuardianCallActivity(CALL_MODE_TAKEOVER)
                } else if (store.pendingFallDeadlineMs > System.currentTimeMillis()) {
                    listenMode = ListenMode.FALL_ANSWER
                    launchGuardianCallActivity(CALL_MODE_FALL)
                    startWakeListeningIfConsented()
                } else {
                    startGuardianCallCheck()
                }
                return START_STICKY
            }
            ACTION_GUARDIAN_SAFE -> {
                answerGuardianCallSafe()
                if (!foregroundStarted && !store.guardianModeEnabled) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                return START_STICKY
            }
            ACTION_VOICE_PAUSE -> {
                voicePausedByActivity = true
                // Heartbeat: GuardianCallActivity re-sends this while it is
                // alive. If it dies without onDestroy, listening resumes
                // instead of staying muted forever.
                mainHandler.removeCallbacks(voicePauseTimeoutRunnable)
                mainHandler.postDelayed(voicePauseTimeoutRunnable, VOICE_PAUSE_TIMEOUT_MS)
                wakeListening = false
                mainHandler.post {
                    try { speechRecognizer?.cancel() } catch (e: Exception) { /* ignore */ }
                }
                VoiceStatusStore.setStatus(
                    this, "Guardian Call screen is listening for your answer.",
                    listening = true, mode = listenMode.name
                )
                return START_STICKY
            }
            ACTION_VOICE_RESUME -> {
                voicePausedByActivity = false
                mainHandler.removeCallbacks(voicePauseTimeoutRunnable)
                if (!speaking) startWakeListeningIfConsented()
                return START_STICKY
            }
            ACTION_STAND_DOWN -> {
                val reason = intent.getStringExtra(EXTRA_REASON) ?: "User said they are safe."
                if (takeoverActive) {
                    standDownTakeover(reason)
                } else {
                    cancelFallCountdown("Stood down. No incident created.")
                    if (!foregroundStarted && !store.guardianModeEnabled) {
                        stopSelf()
                        return START_NOT_STICKY
                    }
                }
                return START_STICKY
            }
            ACTION_GUARDIAN_ACK -> {
                val name = intent.getStringExtra(EXTRA_GUARDIAN_NAME) ?: ""
                val iid = store.takeoverIncidentId.ifBlank { incidentId ?: "" }
                if (iid.isNotBlank()) {
                    scope.launch { DispatchManager.recordAcknowledgement(app, iid, name) }
                    speak("${name.ifBlank { "A guardian" }} acknowledged. " +
                        "Iris stopped re-contacting. Location is still sending.")
                }
                return START_STICKY
            }
        }

        // Normal start / Guardian Mode start / boot resume. This path is
        // always entered via startForegroundService, so go foreground now.
        journeyId = intent?.getStringExtra(EXTRA_JOURNEY_ID) ?: journeyId
        incidentId = intent?.getStringExtra(EXTRA_INCIDENT_ID) ?: incidentId
        label = intent?.getStringExtra(EXTRA_LABEL) ?: label
        if (intent?.getBooleanExtra(EXTRA_GUARDIAN_MODE, false) == true) {
            store.guardianModeEnabled = true
            if (journeyId == null && !takeoverActive) label = "Guardian Mode on"
        }
        createChannels()
        if (!startForegroundSafely()) {
            stopSelf()
            return START_NOT_STICKY
        }
        startHeartbeat()
        startLocationUpdates()
        startFallDetectionIfConsented()
        resumeTakeoverIfNeeded()
        resumePendingFallIfNeeded()
        if (!takeoverActive && store.pendingFallDeadlineMs <= System.currentTimeMillis()) {
            listenMode = ListenMode.WAKE
            startWakeListeningIfConsented()
        }
        refreshNotification()
        return START_STICKY
    }

    /**
     * Foreground types must match granted permissions or Android 14+ throws:
     * location type needs a location permission, microphone type needs
     * RECORD_AUDIO and a user-visible start. Fall back stepwise. Note: a
     * boot-started service may be refused the microphone type on some
     * Android/OEM builds; the fallback keeps location/fall running and the
     * notification says listening is off.
     */
    private fun startForegroundSafely(): Boolean {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT < 29) {
            startForeground(NOTIF_ID, notification)
            foregroundStarted = true
            return true
        }
        var types = 0
        if (hasPermission(Manifest.permission.ACCESS_FINE_LOCATION) ||
            hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
        ) {
            types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        }
        if (Build.VERSION.SDK_INT >= 30 &&
            store.voiceTriggerConsent &&
            (store.alwaysListeningEnabled || store.activeJourney() != null || takeoverActive) &&
            hasPermission(Manifest.permission.RECORD_AUDIO)
        ) {
            types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        }
        val attempts = listOf(types, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION, 0).distinct()
        for (t in attempts) {
            try {
                if (t == 0) startForeground(NOTIF_ID, notification)
                else startForeground(NOTIF_ID, notification, t)
                foregroundStarted = true
                return true
            } catch (e: Exception) {
                // try the next, less privileged type
            }
        }
        store.lastAutoTrigger =
            "Monitoring could not start: grant location (and mic for wake phrase) permission, then try again."
        return false
    }

    private fun hasPermission(p: String): Boolean =
        ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    /**
     * Go foreground for actions that may cold-start the service via
     * startForegroundService (three-tap SOS, Guardian Call). Safe to call
     * when already foreground. Even if the foreground type is refused,
     * takeover dispatch (SMS/audit) still proceeds.
     */
    private fun ensureForeground() {
        createChannels()
        if (startForegroundSafely()) startHeartbeat()
        startLocationUpdates()
    }

    // ------------------------------------------------------------ location
    private fun startLocationUpdates() {
        if (!hasPermission(Manifest.permission.ACCESS_FINE_LOCATION) &&
            !hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
        ) return
        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        try {
            locationManager.removeUpdates(this)
        } catch (e: Exception) { /* not registered yet */ }
        // Continuous sync during takeover, tighter during an incident,
        // gentler during a journey / Guardian Mode.
        val minTimeMs = when {
            takeoverActive -> 5_000L
            incidentId != null -> 10_000L
            else -> 15_000L
        }
        val minDistanceM = when {
            takeoverActive -> 0f
            incidentId != null -> 5f
            else -> 10f
        }
        try {
            if (hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)) {
                locationManager.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER, minTimeMs, minDistanceM, this
                )
            }
            locationManager.requestLocationUpdates(
                LocationManager.NETWORK_PROVIDER, minTimeMs + 5_000L, minDistanceM * 2, this
            )
        } catch (e: SecurityException) { /* permission revoked mid-run */ }
    }

    override fun onLocationChanged(location: Location) {
        val fix = LocationFix(
            location.latitude, location.longitude,
            location.accuracy, System.currentTimeMillis()
        )
        store.saveLastFix(fix)
        if (journeyId != null || incidentId != null || takeoverActive) store.appendTrail(fix)
        maybeRefreshNotification()
        val jid = journeyId
        val iid = store.takeoverIncidentId.ifBlank { incidentId ?: "" }.ifBlank { null }
        if (jid == null && iid == null) return
        scope.launch {
            val session = app.sessionStore.load() ?: return@launch
            val body = JSONObject()
                .put("user_id", session.userId)
                .put("latitude", fix.lat).put("longitude", fix.lng)
                .put("accuracy_meters", fix.accuracyMeters.toDouble())
            if (jid != null && isUuid(jid)) body.put("journey_id", jid)
            if (iid != null && isUuid(iid)) body.put("incident_id", iid)
            if (!body.has("journey_id") && !body.has("incident_id")) return@launch
            val r = app.supabase.insertRow("location_points", body)
            if (r is ApiResult.Err) store.enqueue("location_point", body)
        }
    }

    private fun isUuid(s: String): Boolean =
        try { java.util.UUID.fromString(s); true } catch (e: Exception) { false }

    /** Freshest fix we have: system last-known may beat the stored one. */
    private fun freshestFix(): LocationFix? {
        var best = store.lastFix()
        try {
            if (hasPermission(Manifest.permission.ACCESS_FINE_LOCATION) ||
                hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
            ) {
                val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
                for (provider in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
                    val loc = try { lm.getLastKnownLocation(provider) } catch (e: Exception) { null }
                    if (loc != null && (best == null || loc.time > best.atMs)) {
                        best = LocationFix(loc.latitude, loc.longitude, loc.accuracy, loc.time)
                    }
                }
            }
        } catch (e: Exception) { /* keep stored fix */ }
        if (best != null) store.saveLastFix(best)
        return best
    }

    private fun maybeRefreshNotification() {
        val now = System.currentTimeMillis()
        if (now - lastNotificationUpdateMs < 60_000) return
        lastNotificationUpdateMs = now
        refreshNotification()
    }

    private fun refreshNotification() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIF_ID, buildNotification())
    }

    /** 2.5.0 armed-health heartbeat: UI never claims armed when dead. */
    private fun startHeartbeat() {
        val now = System.currentTimeMillis()
        if (store.monitoringArmedAtMs <= 0L ||
            now - store.monitoringHeartbeatAtMs >
                com.vaishnav.safenet.domain.ReliabilityLogic.HEARTBEAT_STALE_MS
        ) store.monitoringArmedAtMs = now
        store.monitoringHeartbeatAtMs = now
        if (heartbeatJob?.isActive == true) return
        heartbeatJob = scope.launch {
            while (true) {
                delay(com.vaishnav.safenet.domain.ReliabilityLogic
                    .HEARTBEAT_INTERVAL_MS)
                if (!foregroundStarted) break
                store.monitoringHeartbeatAtMs = System.currentTimeMillis()
                mainHandler.post { checkJourneyCheckInMiss(); evaluateIrisMonitor() }
            }
        }
    }

    // -------------------------------------------------------- fall detection
    private fun startFallDetectionIfConsented() {
        // Accelerometer serves fall, shake SOS, Silent Rescue (2.9.0).
        if (!store.fallDetectionConsent && !store.gestureShakeEnabled &&
            !store.silentRescueEnabled) return
        val sm = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val accelerometer = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        sensorManager = sm
        sm.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_GAME)
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
        if (!store.fallDetectionConsent && !store.gestureShakeEnabled &&
            !store.silentRescueEnabled) {
            sensorManager?.unregisterListener(this)
            return
        }
        val now = System.currentTimeMillis()
        if (store.silentRescueEnabled && !takeoverActive) {
            when (impactDetector.onSample(
                event.values[0], event.values[1], event.values[2], now)) {
                ImpactEvent.IMPACT_PENDING -> { lastImpactAtMs = now; onSilentImpact() }
                ImpactEvent.CLEARED_BY_MOVEMENT -> {
                    if (store.pendingSilentTrigger == "silent_impact") {
                        cancelFallCountdown(
                            "Movement after impact — silent alert cancelled, no incident.")
                    }
                }
                ImpactEvent.NONE -> { /* stillness is proven by absence */ }
            }
            if (struggleDetector.onSample(
                    event.values[0], event.values[1], event.values[2], now)) {
                onStrugglePattern()
                return
            }
        }
        if (store.gestureShakeEnabled && !takeoverActive &&
            shakeDetector.onSample(event.values[0], event.values[1], event.values[2], now)
        ) {
            onShakeGesture()
            return
        }
        if (!store.fallDetectionConsent) return
        val result = fallDetector.onSample(
            event.values[0], event.values[1], event.values[2], now
        )
        if (result == FallEvent.FALL_SUSPECTED) { lastFallAtMs = now; onFallSuspected() }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) { /* not used */ }

    private fun onFallSuspected() {
        if (fallCountdownJob?.isActive == true || takeoverActive) return
        store.pendingSilentTrigger = ""
        val deadline = System.currentTimeMillis() + FALL_COUNTDOWN_MS
        store.pendingFallDeadlineMs = deadline
        var message = "Possible fall detected. Tap or say 'I am safe' within " +
            "30 seconds or Iris alerts your circle."
        if (!canUseFullScreenIntent(this)) {
            message += " Full-screen alert is not permitted for SafeNet yet: " +
                "allow it in Settings > Apps > SafeNet > Full-screen notifications."
        }
        store.lastAutoTrigger = message
        sendBroadcast(Intent(ACTION_FALL_SUSPECTED).setPackage(packageName))
        try {
            getSystemService(Vibrator::class.java)?.vibrate(
                VibrationEffect.createWaveform(longArrayOf(0, 400, 200, 400), -1)
            )
        } catch (e: Exception) { /* vibrator unavailable */ }
        acquireWakeLock(FALL_COUNTDOWN_MS + 60_000L)
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(ALERT_NOTIF_ID, buildFallNotification(deadline))
        refreshNotification()
        launchGuardianCallActivity(CALL_MODE_FALL)
        listenMode = ListenMode.FALL_ANSWER
        speak(
            "Possible fall detected. Say I am safe, or tap I am safe, " +
                "within 30 seconds. Otherwise Iris will alert your guardians."
        )
        scheduleFallExpiry(deadline)
    }

    /**
     * 2.9.0 Silent Rescue impact: hard hit (>3g) then stillness. 20s
     * discreet countdown (vibration + neutral screen, no loud voice by
     * default); no cancel and no movement -> automatic SOS chain via the
     * same takeover coordinator as every other trigger.
     */
    private fun onSilentImpact() {
        if (fallCountdownJob?.isActive == true || takeoverActive) return
        if (store.gesturePracticeActive) {
            store.lastGestureTest = "Impact detected ✓ (practice - no alert sent)"
            store.lastAutoTrigger = store.lastGestureTest
            return
        }
        val deadline = System.currentTimeMillis() + SILENT_IMPACT_COUNTDOWN_MS
        store.pendingFallDeadlineMs = deadline
        store.pendingSilentTrigger = "silent_impact"
        store.lastAutoTrigger = "Hard impact detected. If you are safe, tap " +
            "'I am safe' within 20 seconds. No response + no movement " +
            "alerts your guardians automatically."
        sendBroadcast(Intent(ACTION_FALL_SUSPECTED).setPackage(packageName))
        runCatching {
            getSystemService(Vibrator::class.java)?.vibrate(
                VibrationEffect.createWaveform(longArrayOf(0, 300, 150, 300), -1))
        }
        acquireWakeLock(SILENT_IMPACT_COUNTDOWN_MS + 60_000L)
        getSystemService(NotificationManager::class.java)
            .notify(ALERT_NOTIF_ID, buildFallNotification(deadline))
        refreshNotification()
        launchGuardianCallActivity(CALL_MODE_FALL)
        listenMode = ListenMode.FALL_ANSWER
        // Discreet by default: speak() is gated by discreet mode.
        speak("Impact detected. Tap I am safe if you are okay.")
        scheduleFallExpiry(deadline)
    }

    /**
     * 2.9.0 struggle pattern: sustained erratic jerks. Guardian Call check
     * first — if the user cannot answer (mouth covered), silence escalates
     * to takeover through the existing Guardian Call path.
     */
    private fun onStrugglePattern() {
        if (takeoverActive || fallCountdownJob?.isActive == true) return
        if (store.gesturePracticeActive) {
            store.lastGestureTest = "Struggle pattern detected ✓ (practice - no alert)"
            store.lastAutoTrigger = store.lastGestureTest
            return
        }
        lastStruggleAtMs = System.currentTimeMillis()
        store.lastAutoTrigger = "Struggle-like movement detected. Iris is checking on you."
        startGuardianCallCheck()
    }

    /**
     * 2.9.0 journey check-in miss: expected arrival + 5 min grace with no
     * check-in -> L2 SOS chain, once per journey. Works even if the phone
     * never showed impact/struggle (taken, switched silent, left behind).
     */
    /**
     * 3.0.0 Iris Monitor: fuse signals into risk band, pre-fill packet,
     * Watch Me expiry escalates. Orange/red parallel alert happens via
     * takeover dispatch to ALL guardians (not chain-waiting).
     */
    private fun evaluateIrisMonitor() {
        val now = System.currentTimeMillis()
        val j = store.activeJourney()
        val fix = store.lastFix()
        val battery = runCatching {
            val bm = getSystemService(android.os.BatteryManager::class.java)
            bm.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)
        }.getOrDefault(-1)
        val overdueMin = if (j != null) j.minutesOverdue(now).coerceAtLeast(0) else 0L
        val signals = com.vaishnav.safenet.domain.IrisSignals(
            impactPending = now - lastImpactAtMs < 60_000 && lastImpactAtMs > 0,
            fallSuspected = now - lastFallAtMs < 60_000 && lastFallAtMs > 0,
            inactivitySec = if (lastImpactAtMs > 0 && store.pendingFallDeadlineMs > 0)
                ((now - lastImpactAtMs) / 1000).coerceAtLeast(0) else 0,
            struggle = now - lastStruggleAtMs < 60_000 && lastStruggleAtMs > 0,
            routeDeviation = j != null && overdueMin > 0,
            unexpectedStopMin = if (j != null && fix != null)
                ((now - fix.atMs) / 60_000L).coerceAtLeast(0) else 0,
            checkInOverdueMin = overdueMin,
            batteryPct = battery,
            watchMeActive = com.vaishnav.safenet.domain.WatchMeLogic
                .active(store.watchMeUntilMs, now),
            takeoverActive = takeoverActive,
            heartRateBpm = if (now - store.watchHeartRateAtMs < 300_000 &&
                store.watchHeartRateAtMs > 0) store.watchHeartRateBpm else 0,
            heartRateSpike = com.vaishnav.safenet.domain.UniversalWatchLogic
                .isSpike(com.vaishnav.safenet.domain.UniversalWatchLogic
                    .decodeHistory(store.watchBpmHistoryCsv)
                    .dropLast(1), store.watchHeartRateBpm) &&
                now - store.watchHeartRateAtMs < 300_000,
            childMode = store.childModeEnabled
        )
        val risk = com.vaishnav.safenet.domain.IrisMonitorLogic.evaluate(signals)
        store.irisRiskLine = com.vaishnav.safenet.domain.IrisMonitorLogic
            .bandLine(risk) + " " + risk.action
        // Packet always pre-filled so sending is instant.
        store.incidentPacket = com.vaishnav.safenet.domain.IrisMonitorLogic
            .incidentPacket(
                trigger = store.lastAutoTrigger.ifBlank { "Iris Monitor" },
                band = risk.band, score = risk.score,
                lat = fix?.lat, lng = fix?.lng,
                fixAgeMin = fix?.let { ((now - it.atMs) / 60_000L).coerceAtLeast(0) },
                batteryPct = battery,
                guardianNames = store.guardians().sortedBy { it.priority }.map { it.name },
                timeText = java.text.SimpleDateFormat("dd MMM, hh:mm a",
                    java.util.Locale.ENGLISH).format(java.util.Date(now)),
                heartRateBpm = if (now - store.watchHeartRateAtMs < 300_000)
                    store.watchHeartRateBpm else 0)
        // Watch Me expiry with no check-in = escalate (once per window).
        if (!takeoverActive &&
            com.vaishnav.safenet.domain.WatchMeLogic.expired(store.watchMeUntilMs, now) &&
            store.watchMeAlertedUntilMs != store.watchMeUntilMs) {
            store.watchMeAlertedUntilMs = store.watchMeUntilMs
            store.lastAutoTrigger =
                "Watch Me time over, no check-in — Iris is alerting your guardians."
            startTakeover(IncidentLevel.L2, "watch_me_expired",
                "Watch Me window ended with no 'I am safe' check-in. " +
                    "Iris is taking over and alerting all guardians in parallel.")
        }
    }

    private fun checkJourneyCheckInMiss() {
        if (takeoverActive) return
        val j = store.activeJourney() ?: return
        if (store.journeyCheckInAlertedId == j.id) return
        if (!JourneyCheckInLogic.missedCheckIn(
                j.startedAtMs, j.expectedArrivalMs,
                store.journeyLastCheckInMs, System.currentTimeMillis())) return
        store.journeyCheckInAlertedId = j.id
        store.lastAutoTrigger =
            "Journey check-in missed — alerting your guardians."
        startTakeover(
            IncidentLevel.L2, "journey_checkin_missed",
            "Safe Journey to ${j.destination}: expected arrival passed, " +
                "no check-in within 5 minutes. Iris is taking over.")
    }

    /** Shake SOS: Guardian Call check first (false shakes stay safe). */
    private fun onShakeGesture() {
        if (store.gesturePracticeActive) {
            store.lastGestureTest = "Shake detected ✓ (practice - no alert sent)"
            store.lastAutoTrigger = store.lastGestureTest
            runCatching {
                getSystemService(Vibrator::class.java)?.vibrate(
                    VibrationEffect.createOneShot(200, VibrationEffect.DEFAULT_AMPLITUDE))
            }
            refreshNotification()
            return
        }
        store.lastAutoTrigger = "Shake SOS: Iris is checking on you."
        startGuardianCallCheck()
    }

    private fun scheduleFallExpiry(deadlineMs: Long) {
        fallCountdownJob?.cancel()
        fallCountdownJob = scope.launch {
            val waitMs = deadlineMs - System.currentTimeMillis()
            if (waitMs > 0) delay(waitMs)
            val decision = FallTakeoverLogic.decide(
                nowMs = System.currentTimeMillis(),
                deadlineMs = store.pendingFallDeadlineMs,
                safeResponse = false,
                helpRequested = false
            )
            if (decision == FallCountdownDecision.TAKEOVER) {
                store.pendingFallDeadlineMs = 0L
                val silent = store.pendingSilentTrigger == "silent_impact"
                store.pendingSilentTrigger = ""
                mainHandler.post {
                    if (silent) {
                        startTakeover(
                            IncidentLevel.L3, "silent_impact",
                            "Hard impact detected, then 20 seconds of inactivity " +
                                "with no cancel. User may be unable to speak. " +
                                "Iris is taking over.")
                    } else {
                        startTakeover(
                            IncidentLevel.L3, "fall",
                            "Possible fall detected; no 'I am safe' response in 30 seconds. " +
                                "Iris is taking over."
                        )
                    }
                }
            }
        }
    }

    /** Re-arm a countdown that was running when the process died. */
    private fun resumePendingFallIfNeeded() {
        val deadline = store.pendingFallDeadlineMs
        if (deadline <= 0L || takeoverActive) return
        when (FallTakeoverLogic.missedCountdownAction(System.currentTimeMillis(), deadline)) {
            FallCountdownDecision.WAIT -> {
                if (deadline > System.currentTimeMillis()) {
                    val nm = getSystemService(NotificationManager::class.java)
                    nm.notify(ALERT_NOTIF_ID, buildFallNotification(deadline))
                    listenMode = ListenMode.FALL_ANSWER
                    scheduleFallExpiry(deadline)
                    startWakeListeningIfConsented()
                }
            }
            FallCountdownDecision.TAKEOVER -> {
                store.pendingFallDeadlineMs = 0L
                val silent = store.pendingSilentTrigger == "silent_impact"
                store.pendingSilentTrigger = ""
                startTakeover(
                    IncidentLevel.L3,
                    if (silent) "silent_impact" else "fall",
                    if (silent) "Impact countdown expired: inactivity, no cancel. Iris is taking over."
                    else "Possible fall countdown expired with no safe response. Iris is taking over."
                )
            }
            else -> {
                // Too stale to fire safely; clear instead of alerting late.
                store.pendingFallDeadlineMs = 0L
                store.lastAutoTrigger =
                    "A fall countdown from earlier was cleared without alerting (too old)."
            }
        }
    }

    private fun cancelFallCountdown(message: String) {
        fallCountdownJob?.cancel()
        store.pendingFallDeadlineMs = 0L
        store.pendingSilentTrigger = ""
        impactDetector.reset()
        store.lastAutoTrigger = message
        fallDetector.reset()
        if (!takeoverActive) releaseWakeLock()
        val nm = getSystemService(NotificationManager::class.java)
        nm.cancel(ALERT_NOTIF_ID)
        if (listenMode == ListenMode.FALL_ANSWER) listenMode = ListenMode.WAKE
        refreshNotification()
        startWakeListeningIfConsented()
    }

    // ------------------------------------------------------------- takeover
    /**
     * Iris takes control: L3 (or L2 for Guardian Call silence) incident,
     * continuous location sync, dispatch to ALL guardians in priority
     * sequence. Idempotent while a takeover is already running.
     */
    private fun startTakeover(level: IncidentLevel, trigger: String, note: String) {
        // Duplicate-trigger protection (2.2.0): tile/widget/gesture/voice
        // repeats inside the window never create a second incident.
        if (!com.vaishnav.safenet.domain.TriggerLogic.shouldStart(
                takeoverActive, lastTakeoverStartMs,
                System.currentTimeMillis())) {
            store.lastAutoTrigger =
                com.vaishnav.safenet.domain.TriggerLogic.statusLine(
                    takeoverActive, acknowledged = false)
            return
        }
        if (takeoverActive) {
            val iid = store.takeoverIncidentId
            store.addTimeline(iid, note)
            store.lastAutoTrigger = note
            refreshNotification()
            return
        }
        val takeover = IncidentCreator.createOrEscalateTakeover(app, level, trigger, note)
        incidentId = takeover.incident.id
        store.takeoverIncidentId = takeover.incident.id
        store.takeoverStartedAtMs = System.currentTimeMillis()
        DispatchManager.persistEscalationSnapshot(
            app, takeover.incident.id, nextGuardianIndex = 0)
        lastTakeoverStartMs = store.takeoverStartedAtMs
        store.pendingFallDeadlineMs = 0L
        takeoverCycle = 1
        ackAnnounced = false
        label = "Iris is handling - ${IncidentLevel.fromValue(takeover.incident.level).label}"
        store.lastAutoTrigger =
            "Iris is handling: location sending, contacting your guardians in priority order."
        sendBroadcast(
            Intent(ACTION_TAKEOVER_STARTED).setPackage(packageName)
                .putExtra(EXTRA_INCIDENT_ID, takeover.incident.id)
        )
        createChannels()
        startForegroundSafely()
        startLocationUpdates() // continuous takeover cadence
        acquireWakeLock(TAKEOVER_WAKE_LOCK_MS)
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(ALERT_NOTIF_ID, buildTakeoverNotification())
        refreshNotification()
        launchGuardianCallActivity(CALL_MODE_TAKEOVER)
        listenMode = ListenMode.TAKEOVER
        speak(
            "Iris is handling this. Your location is sending. " +
                "Contacting your guardians in priority order. " +
                "Say I am safe to stand down."
        )
        val fix = freshestFix()
        scope.launch {
            IncidentCreator.syncTakeover(app, takeover, note)
            val outcome = DispatchManager.requestDispatchToAllGuardians(
                app, takeover.incident, trigger, fix, cycle = 1
            )
            mainHandler.post {
                if (takeoverActive) {
                    store.lastAutoTrigger = takeoverStatusText(outcome)
                    refreshNotification()
                    startWakeListeningIfConsented()
                }
            }
        }
        startTakeoverLoop(takeover.incident.id)
    }

    /** Resume an in-progress takeover after process death / reboot. */
    private fun resumeTakeoverIfNeeded() {
        val iid = store.takeoverIncidentId
        if (iid.isBlank()) return
        val incident = store.incidentById(iid)
        if (incident == null || incident.status == "stood_down" || incident.status == "closed") {
            store.takeoverIncidentId = ""
            return
        }
        incidentId = iid
        label = "Iris is handling - ${IncidentLevel.fromValue(incident.level).label}"
        listenMode = ListenMode.TAKEOVER
        acquireWakeLock(TAKEOVER_WAKE_LOCK_MS)
        startLocationUpdates()
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(ALERT_NOTIF_ID, buildTakeoverNotification())
        val snapshot = store.escalationSnapshot()?.takeIf { it.incidentId == iid }
        store.addTimeline(iid, "Iris takeover resumed; location sending, guardians already contacted." +
            if (snapshot != null) " " + com.vaishnav.safenet.domain
                .ReliabilityLogic.snapshotResumeLine(
                    snapshot, store.guardians().size)
            else " Escalation state rebuilt from saved dispatch records.")
        // SMS/dispatch are idempotent, so a resume pass only re-audits
        // dispatch_requested; it does not re-SMS guardians.
        scope.launch {
            DispatchManager.requestDispatchToAllGuardians(
                app, incident, incident.triggerType, freshestFix(), cycle = 2
            )
        }
        takeoverCycle = 2
        startTakeoverLoop(iid)
        startWakeListeningIfConsented()
    }

    /**
     * While Iris is handling: watch for ack / stand-down (including from
     * the app UI), escalate unacknowledged incidents, repeat the
     * dispatch_requested audit a few times, and keep the timeline honest
     * about location. Acknowledgement stops re-contacting; stand-down
     * stops everything.
     */
    private fun startTakeoverLoop(incidentId: String) {
        takeoverJob?.cancel()
        takeoverJob = scope.launch {
            var lastLocationTimelineMs = System.currentTimeMillis()
            var lastRedispatchMs = System.currentTimeMillis()
            while (true) {
                delay(TAKEOVER_POLL_MS)
                if (store.takeoverIncidentId != incidentId) break
                val incident = store.incidentById(incidentId) ?: break
                if (incident.status == "stood_down" || incident.status == "closed") {
                    mainHandler.post { finishTakeoverFromStore("Incident stood down.") }
                    break
                }
                acquireWakeLock(TAKEOVER_WAKE_LOCK_MS) // refresh timeout

                val records = store.dispatchRecords(incidentId)
                val acknowledged = records.any { it.state == "acknowledged" }
                if (acknowledged && !ackAnnounced) {
                    ackAnnounced = true
                    val who = records.firstOrNull { it.state == "acknowledged" }
                        ?.guardianName ?: "A guardian"
                    store.addTimeline(
                        incidentId,
                        com.vaishnav.safenet.domain.SosCoordinatorLogic.ackWording(who)
                    )
                    store.lastAutoTrigger =
                        com.vaishnav.safenet.domain.SosCoordinatorLogic.ackWording(who)
                    mainHandler.post {
                        speak("$who acknowledged. Location is still sending. " +
                            "Say I am safe to stand down.")
                        refreshNotification()
                    }
                }

                // Guardian escalation chain (2.4.0): guardian 1 call ->
                // no acknowledgement in 30s -> auto call guardian 2 ->
                // guardian 3 ... Ack/stand-down stops it. Reassurance
                // only after the whole chain had its chance.
                val sequence = GuardianContactLogic.buildSequence(
                    store.guardians().map {
                        com.vaishnav.safenet.domain.GuardianContact(
                            it.id, it.name, it.phone, it.priority)
                    })
                val attempts = store.dispatchRecords(incidentId)
                    .filter {
                        it.channel == "dial" &&
                            com.vaishnav.safenet.domain.GuardianEscalationLogic
                                .isAttemptState(it.state)
                    }
                    .map {
                        com.vaishnav.safenet.domain.GuardianEscalationLogic
                            .Attempt(it.guardianId, it.updatedAtMs, it.state)
                    }
                val autoChain = store.autoEscalationChainEnabled
                val chain = com.vaishnav.safenet.domain.GuardianEscalationLogic.decide(
                    sequence.map { it.guardianId }, attempts,
                    acknowledged, stoodDown = false,
                    nowMs = System.currentTimeMillis(),
                    autoChainEnabled = autoChain)
                // Persist escalation state every poll (only on change in
                // practice: snapshot carries next index + deadline).
                val nextIdx = when (chain.action) {
                    com.vaishnav.safenet.domain.GuardianEscalationLogic
                        .Action.CALL_NEXT,
                    com.vaishnav.safenet.domain.GuardianEscalationLogic
                        .Action.AWAIT_MANUAL,
                    com.vaishnav.safenet.domain.GuardianEscalationLogic
                        .Action.WAIT -> chain.guardianIndex
                    else -> sequence.size
                }
                val lastAttempt = attempts.maxByOrNull { it.atMs }
                val existing = store.escalationSnapshot()
                if (existing == null || existing.incidentId != incidentId ||
                    existing.nextGuardianIndex != nextIdx ||
                    existing.acknowledged != acknowledged ||
                    existing.lastAttemptState != (lastAttempt?.state ?: "")
                ) {
                    DispatchManager.persistEscalationSnapshot(
                        app, incidentId, nextIdx,
                        lastGuardianId = lastAttempt?.guardianId ?: "",
                        lastAttemptState = lastAttempt?.state ?: "",
                        acknowledged = acknowledged)
                }
                if (chain.action ==
                    com.vaishnav.safenet.domain.GuardianEscalationLogic.Action.CALL_NEXT &&
                    chain.guardianIndex in sequence.indices
                ) {
                    val nextGuardian = sequence[chain.guardianIndex]
                    if (chain.guardianIndex > 0) {
                        val prev = sequence[chain.guardianIndex - 1]
                        DispatchManager.markGuardianNoAck(app, incidentId, prev.guardianId)
                        store.addTimeline(incidentId,
                            com.vaishnav.safenet.domain.GuardianEscalationLogic
                                .timelineNoAck(chain.guardianIndex - 1, prev.name,
                                    chain.guardianIndex, nextGuardian.name))
                        scope.launch {
                            DispatchManager.auditEvent(app, incidentId,
                                "guardian_chain_next",
                                "Guardian ${chain.guardianIndex} (${prev.name}) " +
                                    "no acknowledgement in 30s; calling guardian " +
                                    "${chain.guardianIndex + 1} (${nextGuardian.name}).")
                        }
                    }
                    // Ack race re-check immediately before dialling.
                    val ackNow = store.dispatchRecords(incidentId)
                        .any { it.state == "acknowledged" }
                    val stoodNow = store.incidentById(incidentId)?.status
                        .let { it == "stood_down" || it == "closed" }
                    val line = if (!com.vaishnav.safenet.domain
                            .SosCoordinatorLogic.mayContactNextGuardian(ackNow, stoodNow)) {
                        store.addTimeline(incidentId, com.vaishnav.safenet.domain
                            .SosCoordinatorLogic.stopReason(ackNow, stoodNow))
                        null
                    } else DispatchManager.placeGuardianCallAt(
                        app, incidentId, chain.guardianIndex)
                    store.lastAutoTrigger = line ?:
                        com.vaishnav.safenet.domain.GuardianEscalationLogic.statusLine(
                            sequence.map { it.name }, attempts,
                            acknowledged, false, System.currentTimeMillis(),
                            autoChain)
                    mainHandler.post { refreshNotification() }
                } else if (!acknowledged && sequence.isNotEmpty()) {
                    store.lastAutoTrigger =
                        com.vaishnav.safenet.domain.GuardianEscalationLogic.statusLine(
                            sequence.map { it.name }, attempts,
                            acknowledged, false, System.currentTimeMillis(),
                            autoChain)
                }

                if (com.vaishnav.safenet.domain.GuardianEscalationLogic.reassuranceDue(
                        sequence.map { it.guardianId }, attempts,
                        acknowledged, stoodDown = false,
                        alreadyShown = store.reassuranceShownIncidentId == incidentId,
                        nowMs = System.currentTimeMillis(),
                        takeoverStartedAtMs = store.takeoverStartedAtMs,
                        autoChainEnabled = autoChain)) {
                    store.reassuranceShownIncidentId = incidentId
                    store.addTimeline(incidentId,
                        "Guardian chain complete: every guardian was called " +
                            "and none acknowledged. Iris auto-started " +
                            "reassurance call (silent/discreet). Call 112 if you can.")
                    scope.launch {
                        DispatchManager.auditEvent(app, incidentId,
                            "guardian_chain_complete",
                            "All guardians called, none acknowledged; " +
                                "reassurance started.")
                    }
                    mainHandler.post {
                        try {
                            startActivity(
                                Intent(this@JourneyService,
                                    GuardianCallActivity::class.java)
                                    .putExtra(EXTRA_CALL_MODE, CALL_MODE_TAKEOVER)
                                    .putExtra(EXTRA_AUTO_REASSURANCE, true)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or
                                        Intent.FLAG_ACTIVITY_CLEAR_TOP))
                        } catch (e: Exception) {
                            getSystemService(NotificationManager::class.java)
                                ?.notify(ALERT_NOTIF_ID, buildTakeoverNotification())
                        }
                    }
                }

                // Escalate unacknowledged incidents (L2 silence -> L3 -> L4).
                val minutes = (System.currentTimeMillis() - incident.startedAtMs) / 60_000L
                val escalated = IncidentLogic.escalateIfUnacknowledged(
                    IncidentLevel.fromValue(incident.level), minutes, acknowledged
                )
                if (escalated.value > incident.level) {
                    store.saveIncident(
                        incident.copy(level = escalated.value, status = escalated.status)
                    )
                    store.addTimeline(
                        incidentId,
                        "No acknowledgement yet. Iris escalated to ${escalated.label}."
                    )
                    scope.launch {
                        DispatchManager.auditEvent(
                            app, incidentId, "takeover_escalated",
                            "Escalated to ${escalated.label}: no acknowledgement."
                        )
                    }
                    label = "Iris is handling - ${escalated.label}"
                    mainHandler.post { refreshNotification() }
                }

                val now = System.currentTimeMillis()
                if (now - lastLocationTimelineMs >= LOCATION_TIMELINE_INTERVAL_MS) {
                    lastLocationTimelineMs = now
                    val fix = store.lastFix()
                    val ageSec = fix?.let { (now - it.atMs) / 1_000L }
                    store.addTimeline(
                        incidentId,
                        GuardianContactLogic.timelineLocationSending(fix != null, ageSec)
                    )
                }

                if (!acknowledged &&
                    now - lastRedispatchMs >= REDISPATCH_INTERVAL_MS &&
                    takeoverCycle < MAX_DISPATCH_CYCLES
                ) {
                    lastRedispatchMs = now
                    takeoverCycle++
                    store.addTimeline(
                        incidentId,
                        "Still no acknowledgement. Iris is contacting guardians again " +
                            "(cycle $takeoverCycle)."
                    )
                    DispatchManager.requestDispatchToAllGuardians(
                        app, incident, incident.triggerType, freshestFix(),
                        cycle = takeoverCycle
                    )
                    mainHandler.post { refreshNotification() }
                }
            }
        }
    }

    private fun takeoverStatusText(outcome: DispatchManager.DispatchOutcome): String = when {
        outcome.guardiansContacted == 0 ->
            "Iris is handling: location sending. No guardians in your circle to contact."
        outcome.smsSent > 0 ->
            "Iris is handling: location sending, SMS handed to network for ${outcome.smsSent} guardian(s) (delivery not confirmed), " +
                "auto-call provider pending."
        outcome.smsQueued > 0 ->
            "Iris is handling: location sending, contacting ${outcome.guardiansContacted} " +
                "guardian(s). SMS is queued for one-tap send (direct SMS not consented)."
        else ->
            "Iris is handling: location sending, contacting ${outcome.guardiansContacted} guardian(s)."
    }

    /** User/guardian stand-down: stop takeover, keep Guardian Mode if on. */
    private fun standDownTakeover(reason: String, stopServiceAfter: Boolean = false) {
        val iid = store.takeoverIncidentId.ifBlank { incidentId ?: "" }
        takeoverJob?.cancel()
        guardianCallJob?.cancel()
        fallCountdownJob?.cancel()
        store.pendingFallDeadlineMs = 0L
        store.takeoverIncidentId = ""
        store.takeoverStartedAtMs = 0L
        ackAnnounced = false
        releaseWakeLock()
        if (iid.isNotBlank()) {
            store.incidentById(iid)?.let { incident ->
                if (incident.status != "stood_down" && incident.status != "closed") {
                    store.saveIncident(
                        incident.copy(status = "stood_down", standDownReason = reason)
                    )
                }
            }
            store.addTimeline(iid, "Stood down: $reason")
        }
        store.lastAutoTrigger = "Stood down. Glad you are safe. Iris stopped the takeover."
        sendBroadcast(Intent(ACTION_TAKEOVER_STOOD_DOWN).setPackage(packageName))
        val nm = getSystemService(NotificationManager::class.java)
        nm.cancel(ALERT_NOTIF_ID)
        speak("Stood down. Glad you are safe.")
        scope.launch {
            if (iid.isNotBlank()) DispatchManager.standDownDispatch(app, iid, reason)
            mainHandler.post {
                incidentId = null
                val keepGuardianMode = !stopServiceAfter &&
                    store.guardianModeEnabled &&
                    (store.fallDetectionConsent || store.voiceTriggerConsent)
                when {
                    keepGuardianMode -> {
                        label = "Guardian Mode on"
                        listenMode = ListenMode.WAKE
                        startForegroundSafely()
                        startLocationUpdates()
                        startFallDetectionIfConsented()
                        startWakeListeningIfConsented()
                        refreshNotification()
                    }
                    journeyId != null && !stopServiceAfter -> {
                        label = "Safe Journey active"
                        listenMode = ListenMode.WAKE
                        startLocationUpdates()
                        refreshNotification()
                    }
                    else -> stopMonitoring()
                }
            }
        }
    }

    /** Takeover ended in the store (e.g. UI stand-down); tidy service state. */
    private fun finishTakeoverFromStore(reason: String) {
        if (!takeoverActive && takeoverJob?.isActive != true) return
        standDownTakeover(reason)
    }

    // ---------------------------------------------------------- guardian call
    /**
     * Neutral wake phrase: ask first. Safe answer = no incident. Help =
     * L3 takeover. Silence for the whole window = L2 takeover (silence is
     * treated as need), which escalates if nobody acknowledges.
     */
    private fun startGuardianCallCheck() {
        guardianCallJob?.cancel()
        listenMode = ListenMode.GUARDIAN_CALL
        store.lastAutoTrigger =
            "Guardian Call: Iris asked if you are safe. Say 'I am safe' or 'madad'."
        createChannels()
        getSystemService(NotificationManager::class.java)
            ?.notify(ALERT_NOTIF_ID, buildGuardianCallNotification())
        launchGuardianCallActivity(CALL_MODE_GUARDIAN_CALL)
        refreshNotification()
        speak("Iris here. Are you safe? Say I am safe, or say madad for help.")
        guardianCallJob = scope.launch {
            delay(GUARDIAN_CALL_WINDOW_MS)
            if (listenMode == ListenMode.GUARDIAN_CALL && !takeoverActive) {
                mainHandler.post {
                    startTakeover(
                        IncidentLevel.L2, "voice",
                        "Guardian Call: no safe answer heard. Iris is taking over."
                    )
                }
            }
        }
        startWakeListeningIfConsented()
    }

    private fun answerGuardianCallSafe() {
        guardianCallJob?.cancel()
        getSystemService(NotificationManager::class.java)?.cancel(ALERT_NOTIF_ID)
        listenMode = ListenMode.WAKE
        store.lastAutoTrigger = "Guardian Call: you said you are safe. No incident created."
        speak("Glad you are safe. Guardian Mode is still on.")
        refreshNotification()
        startWakeListeningIfConsented()
    }

    // ------------------------------------------------- wake phrase + answers
    private fun journeyActiveNow(): Boolean =
        journeyId != null || store.activeJourney() != null

    private fun wakeAllowedNow(): Boolean =
        com.vaishnav.safenet.domain.WakeListeningLogic.wakeListeningAllowed(
            store.voiceTriggerConsent, journeyActiveNow(), store.alwaysListeningEnabled)

    private fun startWakeListeningIfConsented() {
        if (voicePausedByActivity || speaking) return
        if (listenMode == ListenMode.WAKE && !wakeAllowedNow()) {
            wakeListening = false
            try { speechRecognizer?.cancel() } catch (e: Exception) { /* ignore */ }
            VoiceStatusStore.setStatus(this,
                "Wake listening starts with Safe Journey.",
                listening = false, mode = listenMode.name)
            return
        }
        if (!store.voiceTriggerConsent) {
            // Fall/takeover answers can still be tapped; say so honestly.
            if (listenMode != ListenMode.WAKE) {
                VoiceStatusStore.setStatus(
                    this,
                    "Voice answers are off (no voice consent). Tap 'I am safe' or 'Need help'.",
                    listening = false, mode = listenMode.name
                )
            }
            return
        }
        if (!hasPermission(Manifest.permission.RECORD_AUDIO)) {
            store.lastAutoTrigger =
                "Wake phrase is on but microphone permission is missing. Grant it on the Home tab."
            VoiceStatusStore.setStatus(
                this,
                "Not listening: microphone permission is missing. Grant it on the Home tab.",
                listening = false, mode = listenMode.name
            )
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            store.lastAutoTrigger =
                "Wake phrase unavailable: this phone has no speech recognition service."
            VoiceStatusStore.setStatus(
                this,
                "Not listening: this phone has no speech recognition service.",
                listening = false, mode = listenMode.name
            )
            return
        }
        mainHandler.post { startRecognizer() }
    }

    private fun listeningStatusText(): String = when (listenMode) {
        ListenMode.WAKE -> "Listening for '${store.triggerPhrase}'"
        ListenMode.FALL_ANSWER -> "Listening for 'I am safe' or 'madad' (fall countdown)"
        ListenMode.GUARDIAN_CALL -> "Guardian Call: listening for 'I am safe' or 'madad'"
        ListenMode.TAKEOVER -> "Iris is handling: listening for 'I am safe' to stand down"
    }

    private fun shouldListenNow(): Boolean {
        if (voicePausedByActivity || speaking) return false
        if (!store.voiceTriggerConsent) return false
        if (!hasPermission(Manifest.permission.RECORD_AUDIO)) return false
        return when (listenMode) {
            ListenMode.WAKE -> wakeAllowedNow()
            ListenMode.FALL_ANSWER -> store.pendingFallDeadlineMs > System.currentTimeMillis()
            ListenMode.GUARDIAN_CALL -> guardianCallJob?.isActive == true
            ListenMode.TAKEOVER -> takeoverActive
        }
    }

    private fun startRecognizer() {
        if (!shouldListenNow() || wakeListening) return
        try {
            if (speechRecognizer == null) {
                speechRecognizer = RecognizerFactory.create(this)
                speechRecognizer?.setRecognitionListener(recognitionListener)
            }
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, recognizerLanguage)
                putExtra(
                    "android.speech.extra.EXTRA_ADDITIONAL_LANGUAGES", // no public constant
                    arrayOf("en-IN", "hi-IN")
                )
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                // Longer sessions (2.0.0): fewer restarts = fewer beeps.
                // Wake mode waits through long silences; answer modes
                // stay responsive.
                val silenceMs = if (listenMode == ListenMode.WAKE) 10_000L else 3_500L
                putExtra(
                    RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,
                    silenceMs
                )
                putExtra(
                    RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS,
                    silenceMs
                )
                putExtra(
                    RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS,
                    if (listenMode == ListenMode.WAKE) 8_000L else 2_000L
                )
                // Prefer on-device recognition where the phone offers it:
                // no network, usually no beep, voice stays on phone.
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
            }
            heardRmsDb.clear()
            // 2.0.1: never mute any volume; on-device recognizer preferred.
            wakeListening = true
            VoiceStatusStore.setStatus(
                this, listeningStatusText(), listening = true, mode = listenMode.name
            )
            speechRecognizer?.startListening(intent)
        } catch (e: Exception) {
            wakeListening = false
            VoiceStatusStore.setError(
                this, SpeechRecognizer.ERROR_CLIENT,
                "Speech recognizer failed to start; retrying."
            )
            scheduleRecognizerRestart(3_000)
        }
    }

    private fun scheduleRecognizerRestart(delayMs: Long) {
        recognizerLanguage = if (recognizerLanguage == "hi-IN") "en-IN" else "hi-IN"
        mainHandler.postDelayed({
            if (shouldListenNow()) startRecognizer()
        }, delayMs)
    }

    private val recognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) { heardRmsDb.add(rmsdB) }
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}

        override fun onError(error: Int) {
            wakeListening = false
            consecutiveRecognizerErrors++
            val reason = recognizerErrorReason(error)
            VoiceStatusStore.setError(this@JourneyService, error, reason)
            // No-match / timeout / busy are normal in a listening loop.
            // Back off so we do not spin (or beep) constantly.
            val isSilence = error == SpeechRecognizer.ERROR_NO_MATCH ||
                error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
            if (isSilence) consecutiveSilenceErrors++
            val backoff = when (error) {
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    store.lastAutoTrigger =
                        "Wake phrase stopped: microphone permission was revoked."
                    VoiceStatusStore.setStatus(
                        this@JourneyService,
                        "Not listening: microphone permission was revoked.",
                        listening = false, mode = listenMode.name
                    )
                    return
                }
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY ->
                    RecognizerBackoff.errorDelayMs(consecutiveRecognizerErrors)
                SpeechRecognizer.ERROR_NETWORK,
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                    RecognizerBackoff.errorDelayMs(consecutiveRecognizerErrors + 1)
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                    RecognizerBackoff.silenceDelayMs(consecutiveSilenceErrors)
                else -> RecognizerBackoff.errorDelayMs(consecutiveRecognizerErrors)
            }
            // A wedged recognizer (repeated busy/client errors) often
            // needs a fresh instance before it will listen again.
            if (consecutiveRecognizerErrors >= 4) {
                consecutiveRecognizerErrors = 0
                try { speechRecognizer?.destroy() } catch (e: Exception) { /* ignore */ }
                speechRecognizer = null
            }
            if (shouldListenNow()) {
                VoiceStatusStore.setStatus(
                    this@JourneyService,
                    "${listeningStatusText()} (retrying: $reason)",
                    listening = false, mode = listenMode.name
                )
            }
            scheduleRecognizerRestart(backoff)
        }

        override fun onResults(results: Bundle?) {
            wakeListening = false
            consecutiveRecognizerErrors = 0
            consecutiveSilenceErrors = 0
            VoiceStatusStore.clearError(this@JourneyService)
            results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()?.let { VoiceStatusStore.setHeard(this@JourneyService, it) }
            if (handleSpeechResults(results, isPartial = false)) return
            // Other speech in wake mode is ignored; restart calmly.
            scheduleRecognizerRestart(if (listenMode == ListenMode.WAKE) 2_500 else 800)
        }

        override fun onPartialResults(partialResults: Bundle?) {
            // Partial results may fire HELP early, never a safe stand-down.
            handleSpeechResults(partialResults, isPartial = true)
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    /** Returns true when speech was acted on (listening state changed). */
    private fun handleSpeechResults(results: Bundle?, isPartial: Boolean): Boolean {
        val heard = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            ?: return false
        return when (listenMode) {
            ListenMode.WAKE -> checkWakeResults(heard)
            ListenMode.FALL_ANSWER -> handleVoiceAnswer(heard, isPartial) { answer ->
                when (answer) {
                    VoiceAnswer.SAFE, VoiceAnswer.STAND_DOWN -> {
                        cancelFallCountdown("You said you are safe. No incident created.")
                        speak("Glad you are safe. Fall alert cancelled.")
                        true
                    }
                    VoiceAnswer.HELP -> {
                        fallCountdownJob?.cancel()
                        store.pendingFallDeadlineMs = 0L
                        startTakeover(
                            IncidentLevel.L3, "fall",
                            "Possible fall and user asked for help by voice. Iris is taking over."
                        )
                        true
                    }
                    VoiceAnswer.STATUS -> {
                        val secs = FallTakeoverLogic.remainingSeconds(
                            System.currentTimeMillis(), store.pendingFallDeadlineMs
                        )
                        speak("Possible fall. $secs seconds left. Say I am safe to cancel.")
                        true
                    }
                    VoiceAnswer.UNKNOWN -> false
                }
            }
            ListenMode.GUARDIAN_CALL -> handleVoiceAnswer(heard, isPartial) { answer ->
                when (answer) {
                    VoiceAnswer.SAFE, VoiceAnswer.STAND_DOWN -> {
                        answerGuardianCallSafe(); true
                    }
                    VoiceAnswer.HELP -> {
                        guardianCallJob?.cancel()
                        startTakeover(
                            IncidentLevel.L3, "voice",
                            "Guardian Call: user asked for help by voice. Iris is taking over."
                        )
                        true
                    }
                    VoiceAnswer.STATUS -> {
                        speak("Are you safe? Say I am safe, or say madad for help.")
                        true
                    }
                    VoiceAnswer.UNKNOWN -> false
                }
            }
            ListenMode.TAKEOVER -> handleVoiceAnswer(heard, isPartial) { answer ->
                when (answer) {
                    VoiceAnswer.SAFE, VoiceAnswer.STAND_DOWN -> {
                        standDownTakeover("User said they are safe by voice.")
                        true
                    }
                    VoiceAnswer.HELP -> {
                        val iid = store.takeoverIncidentId
                        if (iid.isNotBlank()) {
                            store.addTimeline(iid, "User asked for help again by voice.")
                            speak("Help is on the way. Iris is contacting your guardians again.")
                            scope.launch {
                                store.incidentById(iid)?.let { incident ->
                                    DispatchManager.requestDispatchToAllGuardians(
                                        app, incident, incident.triggerType, freshestFix(),
                                        cycle = ++takeoverCycle
                                    )
                                }
                            }
                        }
                        true
                    }
                    VoiceAnswer.STATUS -> {
                        speak(takeoverVoiceStatus())
                        true
                    }
                    VoiceAnswer.UNKNOWN -> false
                }
            }
        }
    }

    private fun handleVoiceAnswer(
        heard: List<String>,
        isPartial: Boolean,
        action: (VoiceAnswer) -> Boolean
    ): Boolean {
        val answers = heard.map { VoiceFuzzy.classify(it) }
        if (answers.any { it != VoiceAnswer.UNKNOWN } && !isPartial &&
            !speakerGateAllows()) return false
        // Help wins over everything, and may fire on partial results.
        if (answers.any { it == VoiceAnswer.HELP }) {
            wakeListening = false
            try { speechRecognizer?.cancel() } catch (e: Exception) { /* already stopped */ }
            return action(VoiceAnswer.HELP)
        }
        if (isPartial) return false
        val answer = answers.firstOrNull { it != VoiceAnswer.UNKNOWN } ?: return false
        wakeListening = false
        try { speechRecognizer?.cancel() } catch (e: Exception) { /* already stopped */ }
        val acted = action(answer)
        if (acted) scheduleRecognizerRestart(1_500)
        return acted
    }

    private fun takeoverVoiceStatus(): String {
        val iid = store.takeoverIncidentId
        val records = if (iid.isNotBlank()) store.dispatchRecords(iid) else emptyList()
        val acked = records.firstOrNull { it.state == "acknowledged" }?.guardianName
        val smsSent = records.count { it.state == "sms_sent" }
        val fix = store.lastFix()
        val fixText = when {
            fix == null -> "GPS fix is still being acquired."
            else -> {
                val mins = (System.currentTimeMillis() - fix.atMs) / 60_000L
                if (mins <= 0) "Location just updated." else "Location updated $mins minutes ago."
            }
        }
        return when {
            acked != null -> "$acked acknowledged. $fixText Say I am safe to stand down."
            smsSent > 0 -> "Iris is handling. SMS sent to $smsSent guardian(s). $fixText"
            else -> "Iris is handling. Contacting your guardians. $fixText"
        }
    }

    /** Owner-voice confidence check: records match, never blocks SOS. */
    private fun speakerGateAllows(): Boolean {
        if (!store.voiceOwnerOnlyEnabled ||
            store.voiceProfileContour.isBlank()) return true
        val (decision, sim) = com.vaishnav.safenet.domain.VoiceOwnerLogic.decide(
            com.vaishnav.safenet.domain.VoiceOwnerLogic.decode(
                store.voiceProfileContour),
            heardRmsDb.map { it.toDouble() })
        val pct = (sim * 100).toInt()
        store.lastSpeakerCheck = when (decision) {
            com.vaishnav.safenet.domain.VoiceOwnerLogic.SpeakerDecision.OWNER ->
                "Owner voice matched ($pct%)"
            com.vaishnav.safenet.domain.VoiceOwnerLogic.SpeakerDecision.OTHER_VOICE ->
                "Voice differs from owner ($pct%) - still checking, tap/PIN always work"
            com.vaishnav.safenet.domain.VoiceOwnerLogic.SpeakerDecision.UNCERTAIN ->
                "Voice check uncertain - still checking, tap/PIN always work"
            else -> ""
        }
        VoiceStatusStore.setStatus(this, store.lastSpeakerCheck,
            listening = true, mode = listenMode.name)
        // 2.2.0: owner voice is confidence only, never an SOS lockout.
        // Emergency voice (shouting/whisper/noise) may not match; the
        // phrase still opens a check and tap/PIN always work.
        return com.vaishnav.safenet.domain.TriggerLogic.voiceMayProceed(decision)
    }

    /** Returns true when the wake phrase fired (listening state changed). */
    private fun checkWakeResults(heard: List<String>): Boolean {
        val phrase = store.triggerPhrase
        if (heard.none { VoiceFuzzy.wakeMatches(it, phrase) }) return false
        if (!speakerGateAllows()) return false
        val now = System.currentTimeMillis()
        if (now - lastWakeTriggerAtMs < 60_000) return true
        lastWakeTriggerAtMs = now
        wakeListening = false
        try { speechRecognizer?.cancel() } catch (e: Exception) { /* already stopped */ }
        sendBroadcast(Intent(ACTION_WAKE_DETECTED).setPackage(packageName))
        when (VoiceAnswerLogic.wakeAction(phrase)) {
            WakeAction.IMMEDIATE_TAKEOVER -> {
                store.lastAutoTrigger =
                    "Wake phrase heard. Iris is taking over and contacting your guardians."
                startTakeover(
                    IncidentLevel.L3, "voice",
                    "Wake phrase heard by SafeNet listening (consent on). Iris is taking over."
                )
            }
            WakeAction.GUARDIAN_CALL_CHECK -> startGuardianCallCheck()
        }
        return true
    }

    // ------------------------------------------------------------------ TTS
    private fun initTts() {
        try {
            tts = TextToSpeech(this) { status ->
                ttsReady = status == TextToSpeech.SUCCESS
                if (ttsReady) {
                    val hindi = Locale.forLanguageTag("hi-IN")
                    val result = tts?.setLanguage(hindi)
                    if (result == TextToSpeech.LANG_MISSING_DATA ||
                        result == TextToSpeech.LANG_NOT_SUPPORTED
                    ) {
                        tts?.setLanguage(Locale.forLanguageTag("en-IN"))
                    }
                    tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {}
                        override fun onDone(utteranceId: String?) {
                            // Resume listening only after speaking finishes
                            // so Iris does not hear its own voice as an answer.
                            speaking = false
                            scheduleRecognizerRestart(400)
                        }
                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            speaking = false
                            scheduleRecognizerRestart(400)
                        }
                    })
                }
            }
        } catch (e: Exception) {
            ttsReady = false // voice answers still work; Iris just cannot speak
        }
    }

    /** Speak a short status/prompt. Pauses listening while speaking. */
    private fun speak(text: String) {
        // SAFETY: discreet mode default ON - never loud-command in danger.
        if (!com.vaishnav.safenet.domain.DiscreetLogic.shouldSpeakAloud(
                store.discreetMode, store.reassuranceVoiceEnabled)) {
            speaking = false
            runCatching {
                getSystemService(Vibrator::class.java)?.vibrate(
                    android.os.VibrationEffect.createWaveform(
                        longArrayOf(0, 120, 80, 120), -1))
            }
            scheduleRecognizerRestart(600)
            return
        }
        if (!ttsReady) {
            speaking = false
            scheduleRecognizerRestart(600)
            return
        }
        try {
            wakeListening = false
            speechRecognizer?.cancel()
        } catch (e: Exception) { /* recognizer not running */ }
        try {
            speaking = true
            val result = tts?.speak(
                text, TextToSpeech.QUEUE_FLUSH, null,
                "safenet-${System.currentTimeMillis()}"
            )
            if (result == TextToSpeech.ERROR) {
                speaking = false
                scheduleRecognizerRestart(600)
            }
            // Otherwise UtteranceProgressListener.onDone clears `speaking`
            // and restarts listening; this safety timer covers a lost callback.
            mainHandler.postDelayed({
                if (speaking && tts?.isSpeaking != true) {
                    speaking = false
                    scheduleRecognizerRestart(400)
                }
            }, 15_000)
        } catch (e: Exception) {
            speaking = false
            scheduleRecognizerRestart(600)
        }
    }

    // -------------------------------------------------------------- wake lock
    private fun acquireWakeLock(timeoutMs: Long) {
        try {
            if (wakeLock == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                wakeLock = pm.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK, "SafeNet:IrisTakeover"
                ).apply { setReferenceCounted(false) }
            }
            wakeLock?.acquire(timeoutMs)
        } catch (e: Exception) { /* wake lock unavailable; timers may slip */ }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (e: Exception) { /* already released */ }
    }

    // -------------------------------------------------------------- lifecycle
    private fun stopMonitoring() {
        heartbeatJob?.cancel()
        store.monitoringArmedAtMs = 0L
        fallCountdownJob?.cancel()
        guardianCallJob?.cancel()
        takeoverJob?.cancel()
        store.pendingFallDeadlineMs = 0L
        releaseWakeLock()
        try { locationManager.removeUpdates(this) } catch (e: Exception) { /* not started */ }
        try { sensorManager?.unregisterListener(this) } catch (e: Exception) { /* ignore */ }
        mainHandler.post {
            try { speechRecognizer?.cancel() } catch (e: Exception) { /* ignore */ }
            try { speechRecognizer?.destroy() } catch (e: Exception) { /* ignore */ }
            speechRecognizer = null
            wakeListening = false
        }
        VoiceStatusStore.setStatus(
            this, "Monitoring stopped. Not listening.",
            listening = false, mode = "OFF"
        )
        foregroundStarted = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        heartbeatJob?.cancel()
        fallCountdownJob?.cancel()
        guardianCallJob?.cancel()
        takeoverJob?.cancel()
        releaseWakeLock()
        try { locationManager.removeUpdates(this) } catch (e: Exception) { /* ignore */ }
        try { sensorManager?.unregisterListener(this) } catch (e: Exception) { /* ignore */ }
        try { speechRecognizer?.destroy() } catch (e: Exception) { /* ignore */ }
        speechRecognizer = null
        try { tts?.stop(); tts?.shutdown() } catch (e: Exception) { /* ignore */ }
        tts = null
        scope.cancel()
        super.onDestroy()
    }

    // ----------------------------------------------------------- notifications
    private fun createChannels() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_MONITORING, "SafeNet",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "SafeNet monitoring status. Tap notification to manage or stop."
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ALERTS, "SafeNet alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "SafeNet safety alerts. Lock screen stays private."
                enableVibration(true)
            }
        )
    }

    private fun serviceActionIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, JourneyService::class.java).setAction(action)
        return PendingIntent.getService(
            this, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun guardianCallPendingIntent(mode: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, GuardianCallActivity::class.java)
            .putExtra(EXTRA_CALL_MODE, mode)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            this, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun monitoringStatusText(): String =
        com.vaishnav.safenet.domain.WakeListeningLogic.notificationText(
            journeyActive = journeyActiveNow(),
            listening = wakeListening,
            takeoverActive = takeoverActive,
            fallCheckActive = store.pendingFallDeadlineMs >
                System.currentTimeMillis()
        )


    /** 2.3.0: neutral lock-screen public version — reveals nothing. */
    private fun neutralPublicVersion(channel: String): Notification =
        NotificationCompat.Builder(this, channel)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(
                com.vaishnav.safenet.domain.SafetyPolicyLogic.PUBLIC_NOTIFICATION_TITLE)
            .setContentText(
                com.vaishnav.safenet.domain.SafetyPolicyLogic.PUBLIC_NOTIFICATION_TEXT)
            .build()

    /** Ongoing foreground notification: always visible, honest, stoppable. */
    private fun buildNotification(): Notification {
        val openApp = PendingIntent.getActivity(
            this, 10,
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_MONITORING)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(com.vaishnav.safenet.domain.WakeListeningLogic.notificationTitle(journeyActiveNow()))
            .setContentText(monitoringStatusText())
            .setStyle(NotificationCompat.BigTextStyle().bigText(monitoringStatusText()))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setPublicVersion(neutralPublicVersion(CHANNEL_MONITORING))
            .setContentIntent(openApp)
        when {
            takeoverActive -> {
                builder.addAction(
                    0, "I am safe — stand down",
                    serviceActionIntent(ACTION_STAND_DOWN, 11)
                )
                builder.addAction(
                    0, "Open SafeNet",
                    guardianCallPendingIntent(CALL_MODE_TAKEOVER, 12)
                )
            }
            store.pendingFallDeadlineMs > System.currentTimeMillis() -> {
                builder.addAction(
                    0, "I am safe",
                    serviceActionIntent(ACTION_FALL_SAFE, 13)
                )
                builder.addAction(
                    0, "Need help",
                    serviceActionIntent(ACTION_FALL_HELP, 14)
                )
            }
            else -> builder.addAction(
                0, "Stop",
                serviceActionIntent(ACTION_DISABLE_GUARDIAN_MODE, 15)
            )
        }
        return builder.build()
    }

    /**
     * Fall countdown alert. Full-screen intent (lock-screen Guardian Call
     * screen) where Android permits it; otherwise a high-priority heads-up
     * with the same tap actions. The countdown chronometer counts down to
     * the deadline.
     */
    private fun buildFallNotification(deadlineMs: Long): Notification {
        val builder = NotificationCompat.Builder(this, CHANNEL_ALERTS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("SafeNet")
            .setContentText("Safe check active — tap to respond.")
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setPublicVersion(neutralPublicVersion(CHANNEL_ALERTS))
            .setOngoing(true)
            .setAutoCancel(false)
            .setWhen(deadlineMs)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setContentIntent(guardianCallPendingIntent(CALL_MODE_FALL, 20))
            .addAction(0, "I am safe", serviceActionIntent(ACTION_FALL_SAFE, 21))
            .addAction(0, "Need help now", serviceActionIntent(ACTION_FALL_HELP, 22))
        // Always attach: Android downgrades to heads-up if not allowed.
        builder.setFullScreenIntent(guardianCallPendingIntent(CALL_MODE_FALL, 23), true)
        return builder.build()
    }

    /** Guardian Call check: full-screen over lock screen where allowed. */
    private fun buildGuardianCallNotification(): Notification =
        NotificationCompat.Builder(this, CHANNEL_ALERTS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("SafeNet")
            .setContentText("Guardian check — tap to respond.")
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setPublicVersion(neutralPublicVersion(CHANNEL_ALERTS))
            .setOngoing(true).setAutoCancel(false)
            .setContentIntent(guardianCallPendingIntent(CALL_MODE_GUARDIAN_CALL, 40))
            .setFullScreenIntent(guardianCallPendingIntent(CALL_MODE_GUARDIAN_CALL, 41), true)
            .addAction(0, "I am safe", serviceActionIntent(ACTION_GUARDIAN_SAFE, 42))
            .addAction(0, "Need help", serviceActionIntent(ACTION_FALL_HELP, 43))
            .build()

    /** Takeover alert: Iris is handling; stand-down + 112 always reachable. */
    private fun buildTakeoverNotification(): Notification {
        val dial112 = PendingIntent.getActivity(
            this, 30,
            Intent(Intent.ACTION_DIAL, Uri.parse("tel:112"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ALERTS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("SafeNet")
            .setContentText("SafeNet active — contacting guardians. Tap to manage.")
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setPublicVersion(neutralPublicVersion(CHANNEL_ALERTS))
            .setOngoing(true)
            .setContentIntent(guardianCallPendingIntent(CALL_MODE_TAKEOVER, 31))
            .addAction(
                0, "I am safe — stand down",
                serviceActionIntent(ACTION_STAND_DOWN, 32)
            )
            .addAction(0, "Call 112", dial112)
        builder.setFullScreenIntent(guardianCallPendingIntent(CALL_MODE_TAKEOVER, 33), true)
        return builder.build()
    }

    /**
     * Best-effort direct launch of the lock-screen screen. Android 10+
     * blocks most background activity starts, so the full-screen-intent
     * notification is the reliable path; this attempt covers the cases
     * where the app is already foreground/exempt. Failure is silent and
     * never blocks the countdown/takeover.
     */
    private fun launchGuardianCallActivity(mode: String) {
        try {
            startActivity(
                Intent(this, GuardianCallActivity::class.java)
                    .putExtra(EXTRA_CALL_MODE, mode)
                    .addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP
                    )
            )
        } catch (e: Exception) {
            // Full-screen notification remains the way in.
        }
    }

    companion object {
        const val ACTION_STOP = "com.vaishnav.safenet.action.STOP"
        const val ACTION_DISABLE_GUARDIAN_MODE =
            "com.vaishnav.safenet.action.DISABLE_GUARDIAN_MODE"
        const val ACTION_FALL_SAFE = "com.vaishnav.safenet.action.FALL_SAFE"
        const val ACTION_FALL_HELP = "com.vaishnav.safenet.action.FALL_HELP"
        const val ACTION_STAND_DOWN = "com.vaishnav.safenet.action.STAND_DOWN"
        const val ACTION_GUARDIAN_ACK = "com.vaishnav.safenet.action.GUARDIAN_ACK"
        const val ACTION_START_GUARDIAN_CALL =
            "com.vaishnav.safenet.action.START_GUARDIAN_CALL"
        const val ACTION_GUARDIAN_SAFE = "com.vaishnav.safenet.action.GUARDIAN_SAFE"
        const val ACTION_VOICE_PAUSE = "com.vaishnav.safenet.action.VOICE_PAUSE"
        const val ACTION_VOICE_RESUME = "com.vaishnav.safenet.action.VOICE_RESUME"

        const val ACTION_FALL_SUSPECTED = "com.vaishnav.safenet.action.FALL_SUSPECTED"
        const val ACTION_WAKE_DETECTED = "com.vaishnav.safenet.action.WAKE_DETECTED"
        const val ACTION_TAKEOVER_STARTED =
            "com.vaishnav.safenet.action.TAKEOVER_STARTED"
        const val ACTION_TAKEOVER_STOOD_DOWN =
            "com.vaishnav.safenet.action.TAKEOVER_STOOD_DOWN"

        const val EXTRA_JOURNEY_ID = "journey_id"
        const val EXTRA_INCIDENT_ID = "incident_id"
        const val EXTRA_LABEL = "label"
        const val EXTRA_GUARDIAN_MODE = "guardian_mode"
        const val EXTRA_TRIGGER = "trigger"
        const val EXTRA_REASON = "reason"
        const val EXTRA_GUARDIAN_NAME = "guardian_name"
        const val EXTRA_CALL_MODE = "call_mode"
        const val EXTRA_AUTO_REASSURANCE = "auto_reassurance"
        const val EXTRA_LEVEL = "level"
        const val EXTRA_NOTE = "note"

        /** THE one SOS coordinator entry (2.7.0): triple-tap, Guardian
         *  Call madad/silence, tile, widget, voice, fall all land here
         *  -> startTakeover -> dispatch + escalation. Returns false on
         *  honest failure so tile/widget can say no alert was sent. */
        fun startSos(context: Context, trigger: String,
                     level: IncidentLevel = IncidentLevel.L3,
                     note: String = "Help requested. Iris is taking over."): Boolean {
            val intent = Intent(context, JourneyService::class.java).apply {
                action = ACTION_FALL_HELP
                putExtra(EXTRA_TRIGGER, trigger)
                putExtra(EXTRA_LEVEL, level.value)
                putExtra(EXTRA_NOTE, note)
            }
            return try {
                ContextCompat.startForegroundService(context, intent); true
            } catch (e: Exception) { false }
        }

        const val CALL_MODE_FALL = "fall"
        const val CALL_MODE_GUARDIAN_CALL = "guardian_call"
        const val CALL_MODE_TAKEOVER = "takeover"

        const val FALL_COUNTDOWN_MS = 30_000L
        const val SILENT_IMPACT_COUNTDOWN_MS = 20_000L
        const val GUARDIAN_CALL_WINDOW_MS = 45_000L

        private const val NOTIF_ID = 1001
        private const val ALERT_NOTIF_ID = 1002
        private const val CHANNEL_MONITORING = "safenet_monitoring"
        private const val CHANNEL_ALERTS = "safenet_alerts"
        private const val TAKEOVER_POLL_MS = 5_000L
        private const val LOCATION_TIMELINE_INTERVAL_MS = 60_000L
        private const val REDISPATCH_INTERVAL_MS = 120_000L
        private const val MAX_DISPATCH_CYCLES = 5
        private const val TAKEOVER_WAKE_LOCK_MS = 10 * 60_000L
        private const val VOICE_PAUSE_TIMEOUT_MS = 75_000L

        /** Start journey/incident location sharing (visible foreground service). */
        fun start(context: Context, journeyId: String?, incidentId: String?, label: String) {
            val intent = Intent(context, JourneyService::class.java).apply {
                putExtra(EXTRA_JOURNEY_ID, journeyId)
                putExtra(EXTRA_INCIDENT_ID, incidentId)
                putExtra(EXTRA_LABEL, label)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        /**
         * Start Guardian Mode monitoring (fall detection and/or wake
         * phrase, per the user's consent toggles). The caller must have
         * location permission; the service shows a visible notification
         * saying exactly what is on, with a Stop action.
         */
        fun startMonitoring(context: Context) {
            val intent = Intent(context, JourneyService::class.java).apply {
                putExtra(EXTRA_GUARDIAN_MODE, true)
                putExtra(EXTRA_LABEL, "Guardian Mode on")
            }
            ContextCompat.startForegroundService(context, intent)
        }

        /** Stop monitoring / stand down a takeover (service decides which). */
        fun stop(context: Context) {
            try {
                context.startService(
                    Intent(context, JourneyService::class.java).setAction(ACTION_STOP)
                )
            } catch (e: Exception) {
                // Service not running: nothing to stop. Background-start
                // restrictions can also throw here; monitoring state in
                // LocalStore is what the UI shows.
            }
        }

        /** Start a Guardian Call check ("Are you safe?") hands-free. */
        fun startGuardianCall(context: Context) {
            val intent = Intent(context, JourneyService::class.java)
                .setAction(ACTION_START_GUARDIAN_CALL)
            ContextCompat.startForegroundService(context, intent)
        }

        /**
         * Android 14+ only auto-grants full-screen intents to calling /
         * alarm apps. Everyone else must allow it per-app in Settings;
         * without it the fall/Guardian Call alert is a heads-up
         * notification instead of a lock-screen screen.
         */
        fun canUseFullScreenIntent(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < 34) return true
            val nm = context.getSystemService(NotificationManager::class.java)
            return nm?.canUseFullScreenIntent() == true
        }

        /** Settings screen where the user allows full-screen alerts. */
        fun fullScreenIntentSettingsIntent(context: Context): Intent =
            if (Build.VERSION.SDK_INT >= 34) {
                Intent(
                    Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                    Uri.parse("package:${context.packageName}")
                )
            } else {
                Intent(
                    Settings.ACTION_APP_NOTIFICATION_SETTINGS
                ).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            }

        /** True when SafeNet is exempt from battery optimization. */
        fun isBatteryUnrestricted(context: Context): Boolean {
            val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            return pm.isIgnoringBatteryOptimizations(context.packageName)
        }

        /** Request battery exemption; only from an explicit user tap. */
        fun batteryExemptionIntent(context: Context): Intent =
            Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:${context.packageName}")
            )

        /** Human reason for a SpeechRecognizer error, for UI/voice status. */
        fun recognizerErrorReason(error: Int): String = when (error) {
            SpeechRecognizer.ERROR_AUDIO -> "microphone audio error"
            SpeechRecognizer.ERROR_CLIENT -> "recognizer client error"
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                "microphone permission missing"
            SpeechRecognizer.ERROR_NETWORK -> "network error (recognition may need internet)"
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "recognition network timed out"
            SpeechRecognizer.ERROR_NO_MATCH -> "no speech matched"
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "recognizer busy"
            SpeechRecognizer.ERROR_SERVER -> "recognition server error"
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "no speech heard"
            SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> "too many recognition requests"
            else -> "recognition error $error"
        }

        /**
         * Consent wording the UI must show before turning on direct SMS
         * fallback (LocalStore.smsFallbackConsent). Direct SMS also needs
         * the Android SEND_SMS permission; without both, SafeNet only
         * queues a one-tap sms: intent record.
         */
        const val CONSENT_SMS_TEXT =
            "During an automatic Iris takeover (fall with no 'I am safe', " +
                "wake phrase, or Guardian Call silence), SafeNet will send " +
                "an SMS with your location link directly from this phone to " +
                "each guardian, in priority order. Normal SMS charges apply. " +
                "Delivery is not confirmed. If this is off, SafeNet only " +
                "prepares a one-tap SMS for you to send yourself. You can " +
                "turn this off anytime."

        /** Consent wording for wake-phrase / voice-answer listening. */
        const val CONSENT_VOICE_TEXT =
            "SafeNet will listen for your wake phrase and for answers like " +
                "'I am safe' / 'madad' while Guardian Mode is on. A visible " +
                "notification always shows that listening is on, with a " +
                "Stop action. Speech is processed by your phone's speech " +
                "recognition service (often Google; may need internet) and " +
                "SafeNet only stores the last heard phrase and listening " +
                "status on this phone. This is not a guaranteed always-on " +
                "hotword like Siri/Google Assistant: Android and your phone " +
                "maker can stop background listening. Turn it off anytime."

        /** Honest limits text for the hands-free setup UI. */
        const val HONEST_LIMITS_TEXT =
            "Hands-free limits, honestly:\n" +
                "• Wake phrase uses your phone's speech recognition (often " +
                "Google, may need internet, may beep). It is not Siri/Google " +
                "Assistant: Android does not give SafeNet a privileged " +
                "always-on hotword, and some phones stop background " +
                "listening when the screen locks.\n" +
                "• For the fall/Guardian Call screen to appear over the " +
                "lock screen on Android 14+, allow full-screen notifications " +
                "for SafeNet in Settings. Otherwise you get a high-priority " +
                "notification with the same buttons.\n" +
                "• Set SafeNet battery use to Unrestricted and allow " +
                "autostart (Xiaomi/Oppo/Vivo/Samsung etc.), or the phone " +
                "may kill Guardian Mode / block restart after reboot.\n" +
                "• Fall detection is an accelerometer heuristic, not a " +
                "medical device.\n" +
                "• Iris auto-call is provider pending: no automatic voice " +
                "call is placed yet. Working paths today: SMS from this " +
                "phone (with your SMS consent), one-tap SMS/dial/WhatsApp, " +
                "and Call 112.\n" +
                "• Three-tap works on SafeNet's floating handle if you " +
                "enable the optional accessibility shortcut; Android does " +
                "not let SafeNet detect taps anywhere on the screen."
    }
}
