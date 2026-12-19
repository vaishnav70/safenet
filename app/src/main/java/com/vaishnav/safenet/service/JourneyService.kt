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
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.vaishnav.safenet.MainActivity
import com.vaishnav.safenet.R
import com.vaishnav.safenet.SafeNetApp
import com.vaishnav.safenet.data.ApiResult
import com.vaishnav.safenet.data.IncidentCreator
import com.vaishnav.safenet.data.LocationFix
import com.vaishnav.safenet.domain.FallDetector
import com.vaishnav.safenet.domain.FallEvent
import com.vaishnav.safenet.domain.IncidentLevel
import com.vaishnav.safenet.domain.WakePhrase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.Locale

/**
 * Visible foreground service for Safe Journey / active incident monitoring,
 * plus opt-in fall detection and wake-phrase listening.
 *
 * Started only by the user (or auto-started by an incident the user raised
 * in the app), always shows a notification with a Stop action. Location is
 * recorded locally (last fix + capped trail) and, when signed in, synced to
 * Supabase location_points for the active journey/incident only.
 *
 * Fall detection (accelerometer) and wake-phrase listening
 * (SpeechRecognizer) run ONLY when their consent toggles are on, and the
 * notification says so. Honest Android limits: speech recognition depends
 * on the device's recognition service (often Google, may need network,
 * may beep, and can stop when the screen locks or the OEM kills background
 * mic access) - it is not a guaranteed always-on hotword. Fall detection
 * is a heuristic, not a medical device; every suspected fall gets a
 * 30-second "I am safe" countdown before an incident is created.
 */
class JourneyService : Service(), LocationListener, SensorEventListener {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var locationManager: LocationManager
    private var journeyId: String? = null
    private var incidentId: String? = null
    private var label: String = "Safe Journey active"

    private var sensorManager: SensorManager? = null
    private val fallDetector = FallDetector()
    private var fallCountdownJob: Job? = null

    private var speechRecognizer: SpeechRecognizer? = null
    private var wakeListening = false
    private var lastWakeTriggerAtMs = 0L
    private var lastNotificationUpdateMs = 0L

    private val app: SafeNetApp get() = application as SafeNetApp

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopMonitoring()
                return START_NOT_STICKY
            }
            ACTION_FALL_SAFE -> {
                cancelFallCountdown("You tapped 'I am safe'. No incident created.")
                return START_STICKY
            }
            ACTION_FALL_HELP -> {
                fallCountdownJob?.cancel()
                app.localStore.pendingFallDeadlineMs = 0L
                createAutoIncident(
                    IncidentLevel.L3, "fall",
                    "Fall suspected and user tapped 'Need help now'."
                )
                return START_STICKY
            }
        }
        journeyId = intent?.getStringExtra(EXTRA_JOURNEY_ID) ?: journeyId
        incidentId = intent?.getStringExtra(EXTRA_INCIDENT_ID) ?: incidentId
        label = intent?.getStringExtra(EXTRA_LABEL) ?: label
        createChannels()
        if (!startForegroundSafely()) {
            stopSelf()
            return START_NOT_STICKY
        }
        startLocationUpdates()
        startFallDetectionIfConsented()
        startWakeListeningIfConsented()
        return START_STICKY
    }

    /**
     * Foreground types must match granted permissions or Android 14+ throws:
     * location type needs a location permission, microphone type needs
     * RECORD_AUDIO and a user-visible start. Fall back stepwise.
     */
    private fun startForegroundSafely(): Boolean {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT < 29) {
            startForeground(NOTIF_ID, notification)
            return true
        }
        var types = 0
        if (hasPermission(Manifest.permission.ACCESS_FINE_LOCATION) ||
            hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
        ) {
            types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        }
        if (Build.VERSION.SDK_INT >= 30 &&
            app.localStore.voiceTriggerConsent &&
            hasPermission(Manifest.permission.RECORD_AUDIO)
        ) {
            types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        }
        val attempts = listOf(types, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION, 0).distinct()
        for (t in attempts) {
            try {
                if (t == 0) startForeground(NOTIF_ID, notification)
                else startForeground(NOTIF_ID, notification, t)
                return true
            } catch (e: Exception) {
                // try the next, less privileged type
            }
        }
        app.localStore.lastAutoTrigger =
            "Monitoring could not start: grant location (and mic for wake phrase) permission, then try again."
        return false
    }

    private fun hasPermission(p: String): Boolean =
        ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    // ------------------------------------------------------------ location
    private fun startLocationUpdates() {
        if (!hasPermission(Manifest.permission.ACCESS_FINE_LOCATION) &&
            !hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
        ) return
        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        try {
            locationManager.removeUpdates(this)
        } catch (e: Exception) { /* not registered yet */ }
        // Tighter sync during an incident, gentler during a journey.
        val minTimeMs = if (incidentId != null) 10_000L else 15_000L
        val minDistanceM = if (incidentId != null) 5f else 10f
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
        app.localStore.saveLastFix(fix)
        if (journeyId != null || incidentId != null) app.localStore.appendTrail(fix)
        maybeRefreshNotification()
        val jid = journeyId
        val iid = incidentId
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
            if (r is ApiResult.Err) app.localStore.enqueue("location_point", body)
        }
    }

    private fun isUuid(s: String): Boolean =
        try { java.util.UUID.fromString(s); true } catch (e: Exception) { false }

    private fun maybeRefreshNotification() {
        val now = System.currentTimeMillis()
        if (now - lastNotificationUpdateMs < 60_000) return
        lastNotificationUpdateMs = now
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIF_ID, buildNotification())
    }

    // -------------------------------------------------------- fall detection
    private fun startFallDetectionIfConsented() {
        if (!app.localStore.fallDetectionConsent) return
        val sm = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val accelerometer = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        sensorManager = sm
        sm.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_GAME)
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
        if (!app.localStore.fallDetectionConsent) {
            sensorManager?.unregisterListener(this)
            return
        }
        val result = fallDetector.onSample(
            event.values[0], event.values[1], event.values[2], System.currentTimeMillis()
        )
        if (result == FallEvent.FALL_SUSPECTED) onFallSuspected()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) { /* not used */ }

    private fun onFallSuspected() {
        if (fallCountdownJob?.isActive == true) return
        val deadline = System.currentTimeMillis() + FALL_COUNTDOWN_MS
        app.localStore.pendingFallDeadlineMs = deadline
        app.localStore.lastAutoTrigger =
            "Possible fall detected. Tap 'I am safe' within 30 seconds or SafeNet alerts your circle."
        sendBroadcast(Intent(ACTION_FALL_SUSPECTED).setPackage(packageName))
        try {
            getSystemService(Vibrator::class.java)?.vibrate(
                VibrationEffect.createWaveform(longArrayOf(0, 400, 200, 400), -1)
            )
        } catch (e: Exception) { /* vibrator unavailable */ }
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(ALERT_NOTIF_ID, buildFallNotification())
        nm.notify(NOTIF_ID, buildNotification())
        fallCountdownJob = scope.launch {
            delay(FALL_COUNTDOWN_MS)
            if (app.localStore.pendingFallDeadlineMs in 1..System.currentTimeMillis()) {
                app.localStore.pendingFallDeadlineMs = 0L
                mainHandler.post {
                    createAutoIncident(
                        IncidentLevel.L3, "fall",
                        "Possible fall detected; no 'I am safe' response in 30 seconds."
                    )
                }
            }
        }
    }

    private fun cancelFallCountdown(message: String) {
        fallCountdownJob?.cancel()
        app.localStore.pendingFallDeadlineMs = 0L
        app.localStore.lastAutoTrigger = message
        fallDetector.reset()
        val nm = getSystemService(NotificationManager::class.java)
        nm.cancel(ALERT_NOTIF_ID)
        nm.notify(NOTIF_ID, buildNotification())
    }

    // --------------------------------------------------------- wake phrase
    private fun startWakeListeningIfConsented() {
        if (!app.localStore.voiceTriggerConsent) return
        if (!hasPermission(Manifest.permission.RECORD_AUDIO)) {
            app.localStore.lastAutoTrigger =
                "Wake phrase is on but microphone permission is missing. Grant it on the Home tab."
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            app.localStore.lastAutoTrigger =
                "Wake phrase unavailable: this phone has no speech recognition service."
            return
        }
        mainHandler.post { startRecognizer() }
    }

    private fun startRecognizer() {
        if (!app.localStore.voiceTriggerConsent || wakeListening) return
        try {
            if (speechRecognizer == null) {
                speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this)
                speechRecognizer?.setRecognitionListener(recognitionListener)
            }
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.forLanguageTag("hi-IN").toLanguageTag())
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
            }
            wakeListening = true
            speechRecognizer?.startListening(intent)
        } catch (e: Exception) {
            wakeListening = false
            scheduleRecognizerRestart(3_000)
        }
    }

    private fun scheduleRecognizerRestart(delayMs: Long) {
        mainHandler.postDelayed({
            if (app.localStore.voiceTriggerConsent) startRecognizer()
        }, delayMs)
    }

    private val recognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}

        override fun onError(error: Int) {
            wakeListening = false
            // No-match / timeout / busy are normal in a listening loop.
            // Back off so we do not spin (or beep) constantly.
            val backoff = when (error) {
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    app.localStore.lastAutoTrigger =
                        "Wake phrase stopped: microphone permission was revoked."
                    return
                }
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 3_000L
                SpeechRecognizer.ERROR_NETWORK,
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> 5_000L
                else -> 1_200L
            }
            scheduleRecognizerRestart(backoff)
        }

        override fun onResults(results: Bundle?) {
            wakeListening = false
            if (checkWakeResults(results)) return
            scheduleRecognizerRestart(600)
        }

        override fun onPartialResults(partialResults: Bundle?) {
            checkWakeResults(partialResults)
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    /** Returns true when the wake phrase fired (listening pauses). */
    private fun checkWakeResults(results: Bundle?): Boolean {
        val heard = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            ?: return false
        val phrase = app.localStore.triggerPhrase
        if (heard.none { WakePhrase.matches(it, phrase) }) return false
        val now = System.currentTimeMillis()
        if (now - lastWakeTriggerAtMs < 60_000) return true
        lastWakeTriggerAtMs = now
        wakeListening = false
        try { speechRecognizer?.cancel() } catch (e: Exception) { /* already stopped */ }
        app.localStore.lastAutoTrigger =
            "Wake phrase heard. Incident created and Iris dispatch queued."
        sendBroadcast(Intent(ACTION_WAKE_DETECTED).setPackage(packageName))
        createAutoIncident(
            IncidentLevel.L3, "voice",
            "Wake phrase heard by SafeNet listening (consent on)."
        )
        // Resume listening after a pause so stand-down speech is not re-heard.
        scheduleRecognizerRestart(30_000)
        return true
    }

    // ------------------------------------------------------------- incidents
    private fun createAutoIncident(level: IncidentLevel, trigger: String, note: String) {
        val existing = app.localStore.incidents().firstOrNull {
            it.status != "stood_down" && it.status != "closed"
        }
        if (existing != null) {
            incidentId = existing.id
            app.localStore.addTimeline(existing.id, note)
            label = "Incident active - ${IncidentLevel.fromValue(existing.level).label}"
        } else {
            val (incident, dispatch) = IncidentCreator.createLocal(app, level, trigger, note)
            incidentId = incident.id
            label = "Incident ${level.label} active"
            scope.launch { IncidentCreator.sync(app, incident, dispatch, note) }
        }
        app.localStore.lastAutoTrigger = note
        createChannels()
        startForegroundSafely()
        startLocationUpdates() // tighten to incident cadence
        val nm = getSystemService(NotificationManager::class.java)
        nm.cancel(ALERT_NOTIF_ID)
        nm.notify(NOTIF_ID, buildNotification())
    }

    // -------------------------------------------------------------- lifecycle
    private fun stopMonitoring() {
        fallCountdownJob?.cancel()
        app.localStore.pendingFallDeadlineMs = 0L
        try { locationManager.removeUpdates(this) } catch (e: Exception) { /* not started */ }
        try { sensorManager?.unregisterListener(this) } catch (e: Exception) { /* ignore */ }
        mainHandler.post {
            try { speechRecognizer?.cancel() } catch (e: Exception) { /* ignore */ }
            try { speechRecognizer?.destroy() } catch (e: Exception) { /* ignore */ }
            speechRecognizer = null
            wakeListening = false
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        fallCountdownJob?.cancel()
        try { locationManager.removeUpdates(this) } catch (e: Exception) { /* ignore */ }
        try { sensorManager?.unregisterListener(this) } catch (e: Exception) { /* ignore */ }
        try { speechRecognizer?.destroy() } catch (e: Exception) { /* ignore */ }
        speechRecognizer = null
        super.onDestroy()
    }

    // ----------------------------------------------------------- notifications
    private fun createChannels() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL, "Safe Journey monitoring", NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description =
                        "Shown while SafeNet is monitoring a journey, incident, fall or wake phrase you enabled."
                }
            )
        }
        if (nm.getNotificationChannel(ALERT_CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(
                    ALERT_CHANNEL, "SafeNet safety alerts", NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Possible fall and automatic incident alerts."
                }
            )
        }
    }

    private fun monitoringDetail(): String {
        val parts = mutableListOf(label)
        if (app.localStore.fallDetectionConsent) parts += "fall detection on"
        if (app.localStore.voiceTriggerConsent) {
            parts += "listening for your wake phrase"
        }
        app.localStore.lastFix()?.let {
            val mins = (System.currentTimeMillis() - it.atMs) / 60_000
            parts += if (mins <= 0) "location just updated" else "location ${mins} min ago"
        }
        return parts.joinToString(" - ")
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this, 1, Intent(this, JourneyService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val builder = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("SafeNet is watching over you")
            .setContentText(monitoringDetail())
            .setStyle(NotificationCompat.BigTextStyle().bigText(monitoringDetail()))
            .setOngoing(true)
            .setContentIntent(openIntent)
        if (app.localStore.pendingFallDeadlineMs > System.currentTimeMillis()) {
            builder.addAction(0, "I am safe", fallSafeIntent())
            builder.addAction(0, "Need help now", fallHelpIntent())
        }
        builder.addAction(0, "Stop monitoring", stopIntent)
        return builder.build()
    }

    private fun buildFallNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 2, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, ALERT_CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Possible fall detected")
            .setContentText(
                "Tap 'I am safe' within 30 seconds, or SafeNet alerts your guardian circle."
            )
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "SafeNet felt a fall-like impact and then stillness. " +
                        "Tap 'I am safe' within 30 seconds, or an L3 incident is created " +
                        "and Iris dispatch is queued for your guardians."
                )
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(false)
            .setContentIntent(openIntent)
            .addAction(0, "I am safe", fallSafeIntent())
            .addAction(0, "Need help now", fallHelpIntent())
            .build()
    }

    private fun fallSafeIntent(): PendingIntent = PendingIntent.getService(
        this, 3, Intent(this, JourneyService::class.java).setAction(ACTION_FALL_SAFE),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun fallHelpIntent(): PendingIntent = PendingIntent.getService(
        this, 4, Intent(this, JourneyService::class.java).setAction(ACTION_FALL_HELP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    companion object {
        private const val CHANNEL = "safenet_journey"
        private const val ALERT_CHANNEL = "safenet_alerts"
        private const val NOTIF_ID = 4201
        private const val ALERT_NOTIF_ID = 4202
        const val FALL_COUNTDOWN_MS = 30_000L
        const val ACTION_STOP = "com.vaishnav.safenet.STOP_MONITORING"
        const val ACTION_FALL_SAFE = "com.vaishnav.safenet.FALL_SAFE"
        const val ACTION_FALL_HELP = "com.vaishnav.safenet.FALL_HELP"
        const val ACTION_FALL_SUSPECTED = "com.vaishnav.safenet.FALL_SUSPECTED"
        const val ACTION_WAKE_DETECTED = "com.vaishnav.safenet.WAKE_DETECTED"
        const val EXTRA_JOURNEY_ID = "journey_id"
        const val EXTRA_INCIDENT_ID = "incident_id"
        const val EXTRA_LABEL = "label"

        fun start(context: Context, journeyId: String?, incidentId: String?, label: String) {
            val intent = Intent(context, JourneyService::class.java)
                .putExtra(EXTRA_JOURNEY_ID, journeyId)
                .putExtra(EXTRA_INCIDENT_ID, incidentId)
                .putExtra(EXTRA_LABEL, label)
            ContextCompat.startForegroundService(context, intent)
        }

        /** Fall / wake-phrase monitoring without a journey (consent-gated). */
        fun startMonitoring(context: Context) {
            start(context, null, null, "Fall & wake-phrase monitoring")
        }

        fun stop(context: Context) {
            context.startService(Intent(context, JourneyService::class.java).setAction(ACTION_STOP))
        }
    }
}
