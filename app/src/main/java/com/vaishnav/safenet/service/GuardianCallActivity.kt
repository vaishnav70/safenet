package com.vaishnav.safenet.service

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.vaishnav.safenet.SafeNetApp
import com.vaishnav.safenet.data.DispatchManager
import com.vaishnav.safenet.domain.TakeControlLogic
import com.vaishnav.safenet.domain.VoiceAnswer
import java.util.Locale

/**
 * Lock-screen Guardian Call / fall-countdown / takeover screen.
 *
 * Launched by JourneyService's full-screen intent (where Android permits
 * it) or directly. Shows over the lock screen (showWhenLocked +
 * turnScreenOn in the manifest and in code); it never dismisses a secure
 * keyguard and shows no private data beyond the safety prompt.
 *
 * Flow: Iris speaks the prompt with TTS, waits for the utterance to
 * finish (so it does not hear itself), then listens with
 * SpeechRecognizer in Hindi (hi-IN, en-IN as additional language).
 * "madad / help / bachao / मदद / बचाओ" = need help; "main theek hoon /
 * I am safe / मैं ठीक हूँ" = safe (fuzzy, see [VoiceFuzzy]). Big tap
 * buttons always work, including with no mic permission / no recognizer.
 *
 * Answers go to JourneyService as intent actions; the countdown and the
 * mode are re-read from LocalStore every half second, so if the service
 * escalates (countdown expiry -> takeover) or stands down, this screen
 * follows. While this screen is up it pauses the service's recognizer
 * (ACTION_VOICE_PAUSE) so only one recognizer runs at a time.
 */
class GuardianCallActivity : Activity() {

    private enum class Mode { FALL, GUARDIAN_CALL, TAKEOVER }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var titleView: TextView
    private lateinit var promptView: TextView
    private lateinit var countdownView: TextView
    private lateinit var heardView: TextView
    private lateinit var safeButton: Button
    private lateinit var helpButton: Button
    private lateinit var callGuardianButton: Button

    private var mode: Mode = Mode.GUARDIAN_CALL
    private var guardianDeadlineMs: Long = 0L
    private var answered = false
    private var lastPauseHeartbeatMs = 0L
    private var destroyed = false

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var promptSpoken = false
    private var recognizer: SpeechRecognizer? = null
    private var listening = false
    private var consecutiveErrors = 0
    private var sessionLanguage = "hi-IN"
    private var listeningSinceMs = 0L

    private val store get() = (application as SafeNetApp).localStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // 2.3.0: lock-screen check/reassurance cannot be captured.
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)

        mode = modeFromIntent(intent)
        if (mode == Mode.GUARDIAN_CALL) {
            guardianDeadlineMs = System.currentTimeMillis() + JourneyService.GUARDIAN_CALL_WINDOW_MS
        }
        buildUi()
        applyModeUi()

        // One recognizer at a time: this screen owns the mic while visible.
        sendServiceAction(JourneyService.ACTION_VOICE_PAUSE)
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            heardView.text = "Allow microphone so Iris can hear madad / help…"
            try {
                requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 41)
            } catch (e: Exception) { /* tap buttons still work */ }
        }
        if (mode == Mode.TAKEOVER) maybePlaceGuardianCall()
        if (intent?.getBooleanExtra(JourneyService.EXTRA_AUTO_REASSURANCE, false) == true)
            handler.post { showReassuranceCall() }
        initTts()
        handler.post(tickRunnable)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val newMode = modeFromIntent(intent)
        if (newMode != mode) {
            mode = newMode
            if (mode == Mode.GUARDIAN_CALL) {
                guardianDeadlineMs =
                    System.currentTimeMillis() + JourneyService.GUARDIAN_CALL_WINDOW_MS
            }
            promptSpoken = false
            applyModeUi()
            if (intent.getBooleanExtra(JourneyService.EXTRA_AUTO_REASSURANCE, false))
                showReassuranceCall() else speakPromptThenListen()
        }
    }

    override fun onDestroy() {
        destroyed = true
        handler.removeCallbacksAndMessages(null)
        try { recognizer?.cancel() } catch (e: Exception) { /* ignore */ }
        try { recognizer?.destroy() } catch (e: Exception) { /* ignore */ }
        recognizer = null
        try { tts?.stop(); tts?.shutdown() } catch (e: Exception) { /* ignore */ }
        tts = null
        // Hand the mic back to the service (it re-checks consent + mode).
        sendServiceAction(JourneyService.ACTION_VOICE_RESUME)
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 41 &&
            grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
        ) {
            promptSpoken = false
            speakPromptThenListen()
        } else if (requestCode == 41) {
            heardView.text = "Microphone permission is off — please tap a button."
        }
    }

    /** Iris take-control: call guardian 1 (direct with consent, else dialer). */
    private fun maybePlaceGuardianCall() {
        val iid = store.takeoverIncidentId
        if (iid.isBlank()) return
        val line = DispatchManager.placeGuardianCall(
            application as SafeNetApp, iid
        )
        if (line != null) heardView.text = line
    }

    /**
     * WhatsApp prepared message: WhatsApp gives SafeNet no official API
     * to send directly to a registered user, so each tap opens the next
     * guardian in the chain with the alert + location pre-filled; one
     * tap on Send inside WhatsApp sends it.
     */
    private fun openWhatsAppGuardian() {
        val guardians = store.guardians().sortedBy { it.priority }
        if (guardians.isEmpty()) {
            heardView.text = "No guardian in your circle yet."
            return
        }
        val iid = store.takeoverIncidentId
        val opened = if (iid.isBlank()) emptySet() else store.dispatchRecords(iid)
            .filter { it.channel == "whatsapp" && it.state == "whatsapp_opened" }
            .map { it.guardianId }.toSet()
        val index = guardians.indexOfFirst { it.id !in opened }
            .let { if (it >= 0) it else 0 }
        val guardian = guardians[index]
        val fix = store.lastFix()
        val loc = if (fix != null)
            "My location: https://maps.google.com/?q=${fix.lat},${fix.lng}"
        else "Location unavailable right now."
        val url = TakeControlLogic.whatsAppUrl(
            guardian.phone,
            "SafeNet alert: I need help. $loc Please call me and come if you can."
        )
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            if (iid.isNotBlank()) {
                store.dispatchRecords(iid)
                    .firstOrNull { it.guardianId == guardian.id && it.channel == "whatsapp" }
                    ?.let { store.updateDispatchState(it.id, "whatsapp_opened") }
                store.addTimeline(iid,
                    "WhatsApp prepared message opened for guardian " +
                        "${index + 1}/${guardians.size} (${guardian.name}) - " +
                        "tap Send in WhatsApp to send it.")
            }
            heardView.text = "WhatsApp opened for ${guardian.name} " +
                "(${index + 1}/${guardians.size}) - tap Send there. " +
                "Tap again here for the next guardian."
        } catch (e: Exception) {
            heardView.text = "WhatsApp could not be opened on this phone."
        }
    }

    private fun modeFromIntent(intent: Intent?): Mode =
        when (intent?.getStringExtra(JourneyService.EXTRA_CALL_MODE)) {
            JourneyService.CALL_MODE_FALL -> Mode.FALL
            JourneyService.CALL_MODE_TAKEOVER -> Mode.TAKEOVER
            else -> when {
                store.takeoverIncidentId.isNotBlank() -> Mode.TAKEOVER
                store.pendingFallDeadlineMs > System.currentTimeMillis() -> Mode.FALL
                else -> Mode.GUARDIAN_CALL
            }
        }

    // ------------------------------------------------------------------ UI
    private fun buildUi() {
        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(32), dp(24), dp(24))
            setBackgroundColor(Color.parseColor("#F7FAFA"))
        }
        titleView = TextView(this).apply {
            textSize = 30f
            setTextColor(Color.parseColor("#12312F"))
            gravity = Gravity.CENTER
        }
        promptView = TextView(this).apply {
            textSize = 19f
            setTextColor(Color.parseColor("#12312F"))
            gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, 0)
        }
        countdownView = TextView(this).apply {
            textSize = 44f
            setTextColor(Color.parseColor("#B3261E"))
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, 0)
        }
        heardView = TextView(this).apply {
            textSize = 15f
            setTextColor(Color.parseColor("#4A5D5B"))
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(8))
        }
        safeButton = Button(this).apply {
            text = "I am safe · मैं ठीक हूँ"
            textSize = 20f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#0E7C7B"))
            minHeight = dp(72)
            setOnClickListener { answerSafe() }
        }
        helpButton = Button(this).apply {
            text = "Need help · मदद"
            textSize = 20f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#B3261E"))
            minHeight = dp(72)
            setOnClickListener { answerHelp() }
        }
        val call112Button = Button(this).apply {
            text = "Call 112"
            textSize = 18f
            minHeight = dp(60)
            setOnClickListener {
                try {
                    startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:112")))
                } catch (e: Exception) { /* no dialer; buttons above still work */ }
            }
        }
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(14) }

        root.addView(titleView)
        root.addView(promptView)
        root.addView(countdownView)
        root.addView(heardView)
        root.addView(safeButton, lp)
        root.addView(helpButton, LinearLayout.LayoutParams(lp).apply { topMargin = dp(14) })
        root.addView(call112Button, LinearLayout.LayoutParams(lp).apply { topMargin = dp(14) })
        val whatsappButton = Button(this).apply {
            text = "WhatsApp next guardian (prepared message)"
            textSize = 17f
            minHeight = dp(60)
            setOnClickListener { openWhatsAppGuardian() }
        }
        root.addView(whatsappButton, LinearLayout.LayoutParams(lp).apply { topMargin = dp(14) })
        callGuardianButton = Button(this).apply {
            // 2.5.0 default path: big manual next-guardian button.
            text = "Call next guardian"
            textSize = 21f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#B3261E"))
            minHeight = dp(84)
            setOnClickListener {
                val iid = store.takeoverIncidentId
                if (iid.isNotBlank()) {
                    val line = DispatchManager.placeNextGuardianCall(
                        application as SafeNetApp, iid)
                    if (line != null) heardView.text = line
                }
            }
        }
        root.addView(callGuardianButton, LinearLayout.LayoutParams(lp).apply { topMargin = dp(14) })
        val reassuranceButton = Button(this).apply {
            text = "Iris reassurance call (if guardian does not pick up)"
            textSize = 16f; minHeight = dp(60)
            setOnClickListener { showReassuranceCall() }
        }
        root.addView(reassuranceButton, LinearLayout.LayoutParams(lp).apply { topMargin = dp(14) })
        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun applyModeUi() {
        when (mode) {
            Mode.FALL -> {
                titleView.text = "Possible fall detected"
                promptView.text =
                    "Say \"I am safe\" / \"मैं ठीक हूँ\", or tap below.\n" +
                        "No answer = Iris alerts your guardians."
                safeButton.text = "I am safe · मैं ठीक हूँ"
                helpButton.text = "Need help now · मदद"
            }
            Mode.GUARDIAN_CALL -> {
                titleView.text = "Guardian Call"
                promptView.text =
                    "Iris here. Are you safe?\n" +
                        "Say \"I am safe\" or \"madad\", or tap below.\n" +
                        "No answer = Iris alerts your guardians."
                safeButton.text = "I am safe · मैं ठीक हूँ"
                helpButton.text = "Need help · मदद"
            }
            Mode.TAKEOVER -> {
                titleView.text = "Iris is handling"
                promptView.text =
                    "Your location is sending. Guardian 1 was called first. " +
                        if (store.autoEscalationChainEnabled)
                            "Automatic escalation is ON: next guardian in 30s " +
                                "without acknowledgement.\n"
                        else
                            "Tap the big Call next guardian button if they " +
                                "do not answer. SafeNet will not auto-dial " +
                                "and interrupt a live call.\n" +
                        "Say \"I am safe\" to stand down."
                safeButton.text = "I am safe — stand down"
                helpButton.text = "Need help — contact again"
            }
        }
    }

    /** Simulated incoming reassurance call: guardian name, answer/end.
     * Voice only if reassurance opt-in + discreet off; else silent text. */
    private fun showReassuranceCall() {
        val guardian = store.guardians().sortedBy { it.priority }.firstOrNull()
        val name = guardian?.name?.ifBlank { "Guardian" } ?: "Guardian"
        titleView.text = "Incoming call"
        val incidentId = store.takeoverIncidentId
        val dispatch = if (incidentId.isBlank()) emptyList()
            else store.dispatchRecords(incidentId)
        val factual = com.vaishnav.safenet.domain.SafetyPolicyLogic
            .reassuranceStatus(
                acknowledgedCount = dispatch.count { it.state == "acknowledged" },
                dispatchStepCount = dispatch.size,
                guardianCallPlaced = dispatch.any {
                    it.state == "call_placed" || it.state == "dial_opened"
                })
        promptView.text = "$name\n\n" +
            com.vaishnav.safenet.domain.DiscreetLogic.REASSURANCE_TEXT +
            "\n\n$factual"
        heardView.text = if (store.reassuranceVoiceEnabled && !store.discreetMode)
            "Reassurance voice on." else "Silent reassurance (no loud voice)."
        safeButton.text = "Answer · I am safe"
        helpButton.text = "End · Need help"
        if (com.vaishnav.safenet.domain.DiscreetLogic.shouldSpeakAloud(
                store.discreetMode, store.reassuranceVoiceEnabled) && ttsReady) {
            runCatching { tts?.speak(
                com.vaishnav.safenet.domain.DiscreetLogic.REASSURANCE_TEXT,
                TextToSpeech.QUEUE_FLUSH, null, "reassurance") }
        }
    }

    /** Big-button label names the next uncalled guardian. */
    private fun updateCallNextLabel() {
        if (!::callGuardianButton.isInitialized) return
        if (mode != Mode.TAKEOVER) {
            callGuardianButton.text = "Call next guardian"
            return
        }
        val guardians = store.guardians().sortedBy { it.priority }
        val iid = store.takeoverIncidentId
        val attempted = if (iid.isBlank()) emptySet() else store
            .dispatchRecords(iid)
            .filter { it.channel == "dial" &&
                com.vaishnav.safenet.domain.GuardianEscalationLogic
                    .isAttemptState(it.state) }
            .map { it.guardianId }.toSet()
        val next = guardians.firstOrNull { it.id !in attempted }
        callGuardianButton.text = if (next != null)
            "Call next guardian: ${next.name}"
        else "Call guardian again"
    }

    // ------------------------------------------------- countdown / syncing
    private val tickRunnable = object : Runnable {
        override fun run() {
            if (destroyed) return
            if (!answered) {
                syncModeFromStore()
                updateCountdown()
                updateCallNextLabel()
                // Keep the service recognizer paused while this screen
                // owns the mic (service auto-resumes if heartbeats stop).
                val now = System.currentTimeMillis()
                if (listening && listeningSinceMs > 0 && now - listeningSinceMs > 12_000) {
                    // Wedged session: cancel and restart in the other language.
                    listening = false
                    try { recognizer?.cancel() } catch (e: Exception) { /* ignore */ }
                    scheduleRestart(400)
                }
                if (now - lastPauseHeartbeatMs > 20_000) {
                    lastPauseHeartbeatMs = now
                    sendServiceAction(JourneyService.ACTION_VOICE_PAUSE)
                }
            }
            handler.postDelayed(this, 500)
        }
    }

    /** Follow the service: takeover started, or everything stood down. */
    private fun syncModeFromStore() {
        val takeover = store.takeoverIncidentId.isNotBlank()
        when {
            takeover && mode != Mode.TAKEOVER -> {
                mode = Mode.TAKEOVER
                promptSpoken = false
                applyModeUi()
                maybePlaceGuardianCall()
                speakPromptThenListen()
            }
            !takeover && mode == Mode.TAKEOVER -> {
                // Stood down elsewhere (voice in service, app, guardian).
                answered = true
                finish()
            }
            mode == Mode.FALL &&
                store.pendingFallDeadlineMs <= 0L && !takeover -> {
                // Countdown cancelled elsewhere.
                answered = true
                finish()
            }
        }
    }

    private fun updateCountdown() {
        val now = System.currentTimeMillis()
        countdownView.text = when (mode) {
            Mode.FALL -> {
                val secs = ((store.pendingFallDeadlineMs - now).coerceAtLeast(0) + 999) / 1000
                if (store.pendingFallDeadlineMs > 0) "$secs" else ""
            }
            Mode.GUARDIAN_CALL -> {
                val secs = ((guardianDeadlineMs - now).coerceAtLeast(0) + 999) / 1000
                if (guardianDeadlineMs > now) "$secs" else "…"
            }
            Mode.TAKEOVER -> ""
        }
    }

    // ----------------------------------------------------------------- TTS
    private fun initTts() {
        try {
            tts = TextToSpeech(this) { status ->
                ttsReady = status == TextToSpeech.SUCCESS
                if (ttsReady) {
                    val result = tts?.setLanguage(Locale.forLanguageTag("hi-IN"))
                    if (result == TextToSpeech.LANG_MISSING_DATA ||
                        result == TextToSpeech.LANG_NOT_SUPPORTED
                    ) {
                        tts?.setLanguage(Locale.forLanguageTag("en-IN"))
                    }
                    tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {}
                        override fun onDone(utteranceId: String?) {
                            // Prompt finished: now it is safe to listen.
                            handler.post { startListening() }
                        }
                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            handler.post { startListening() }
                        }
                    })
                }
                handler.post { speakPromptThenListen() }
            }
        } catch (e: Exception) {
            ttsReady = false
            speakPromptThenListen()
        }
        // If TTS init hangs, do not block listening forever.
        handler.postDelayed({
            if (!promptSpoken && !answered && !destroyed) {
                promptSpoken = true
                startListening()
            }
        }, 4_000)
    }

    private fun speakPromptThenListen() {
        if (answered || destroyed) return
        promptSpoken = true
        if (!com.vaishnav.safenet.domain.DiscreetLogic.shouldSpeakAloud(
                store.discreetMode, store.reassuranceVoiceEnabled)) {
            // Silent: text prompt already on screen, vibrate, listen now.
            heardView.text = "Silent mode: Iris is listening. Say madad/help, or tap."
            runCatching {
                getSystemService(android.os.Vibrator::class.java)?.vibrate(
                    android.os.VibrationEffect.createWaveform(
                        longArrayOf(0, 120, 80, 120), -1))
            }
            startListening(); return
        }
        val prompt = when (mode) {
            Mode.FALL ->
                "Possible fall detected. Say I am safe, or tap I am safe. " +
                    "Otherwise Iris will alert your guardians."
            Mode.GUARDIAN_CALL ->
                "Iris here. Are you safe? Say I am safe, or say madad for help."
            Mode.TAKEOVER ->
                "Iris is handling this. Your location is sending. " +
                    "Say I am safe to stand down."
        }
        if (!ttsReady) {
            startListening()
            return
        }
        try { recognizer?.cancel() } catch (e: Exception) { /* not running */ }
        listening = false
        heardView.text = "Iris is speaking…"
        try {
            val result = tts?.speak(
                prompt, TextToSpeech.QUEUE_FLUSH, null,
                "guardian-call-${System.currentTimeMillis()}"
            )
            if (result == TextToSpeech.ERROR) startListening()
        } catch (e: Exception) {
            startListening()
        }
    }

    // ------------------------------------------------------------ listening
    private fun startListening() {
        if (answered || destroyed || listening) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            heardView.text = "Microphone permission is off — please tap a button."
            VoiceStatusStore.setStatus(
                this, "Guardian Call: mic permission missing, tap only.",
                listening = false, mode = mode.name
            )
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            heardView.text = "Voice recognition is not available on this phone — please tap."
            VoiceStatusStore.setStatus(
                this, "Guardian Call: no speech recognition service, tap only.",
                listening = false, mode = mode.name
            )
            return
        }
        try {
            if (recognizer == null) {
                recognizer = RecognizerFactory.create(this)
                recognizer?.setRecognitionListener(recognitionListener)
            }
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, sessionLanguage)
                putExtra(
                    "android.speech.extra.EXTRA_ADDITIONAL_LANGUAGES", // no public constant
                    arrayOf("en-IN", "hi-IN")
                )
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(
                    RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 3500L
                )
                putExtra(
                    RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS,
                    3500L
                )
                putExtra(
                    RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 3000L
                )
                // Prefer on-device recognition: no network, usually no beep.
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 10)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
            }
            listening = true
            listeningSinceMs = System.currentTimeMillis()
            heardView.text = "Listening ($sessionLanguage)… say \"I am safe\" or \"madad\""
            VoiceStatusStore.setStatus(
                this, "Guardian Call listening for your answer.",
                listening = true, mode = mode.name
            )
            recognizer?.startListening(intent)
        } catch (e: Exception) {
            listening = false
            scheduleRestart(1_500)
        }
    }

    private fun scheduleRestart(delayMs: Long) {
        // Alternate Hindi/English sessions: "help" is often missed by a
        // hi-IN-only session and "madad" by an en-IN-only one.
        sessionLanguage = if (sessionLanguage == "hi-IN") "en-IN" else "hi-IN"
        handler.postDelayed({ startListening() }, delayMs)
    }

    private val recognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            heardView.text = "Listening ($sessionLanguage)… say \"I am safe\" or \"madad\""
        }
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}

        override fun onError(error: Int) {
            listening = false
            consecutiveErrors++
            val reason = JourneyService.recognizerErrorReason(error)
            VoiceStatusStore.setError(this@GuardianCallActivity, error, reason)
            heardView.text = "Listening… ($reason)"
            if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                heardView.text = "Microphone permission is off — please tap a button."
                return
            }
            // A wedged recognizer (busy/client errors) often needs a fresh
            // instance; recreate after a few consecutive failures.
            if (consecutiveErrors >= 3) {
                consecutiveErrors = 0
                try { recognizer?.destroy() } catch (e: Exception) { /* ignore */ }
                recognizer = null
            }
            scheduleRestart(
                com.vaishnav.safenet.domain.RecognizerBackoff
                    .errorDelayMs(consecutiveErrors.coerceAtLeast(1)))
        }

        override fun onResults(results: Bundle?) {
            listening = false
            consecutiveErrors = 0
            VoiceStatusStore.clearError(this@GuardianCallActivity)
            val heard = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                .orEmpty()
            if (heard.isNotEmpty()) {
                VoiceStatusStore.setHeard(this@GuardianCallActivity, heard.first())
                heardView.text = "Heard: \"${heard.first()}\""
            }
            if (!handleAnswer(VoiceFuzzy.classifyAll(heard))) scheduleRestart(1_800)
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val heard = partialResults
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                .orEmpty()
            if (heard.isNotEmpty()) heardView.text = "Heard: \"${heard.first()}\"…"
            // Help may fire early on a partial; a safe answer never does.
            if (VoiceFuzzy.classifyAll(heard) == VoiceAnswer.HELP) {
                handleAnswer(VoiceAnswer.HELP)
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    /** Returns true when the answer was acted on. */
    private fun handleAnswer(answer: VoiceAnswer): Boolean = when (answer) {
        VoiceAnswer.HELP -> { answerHelp(); true }
        VoiceAnswer.SAFE, VoiceAnswer.STAND_DOWN -> { answerSafe(); true }
        VoiceAnswer.STATUS -> {
            promptSpoken = false
            speakPromptThenListen()
            true
        }
        VoiceAnswer.UNKNOWN -> false
    }

    // -------------------------------------------------------------- answers
    private fun answerSafe() {
        if (answered) return
        answered = true
        when (mode) {
            Mode.FALL -> sendServiceAction(JourneyService.ACTION_FALL_SAFE)
            Mode.GUARDIAN_CALL -> sendServiceAction(JourneyService.ACTION_GUARDIAN_SAFE)
            Mode.TAKEOVER -> sendServiceAction(
                JourneyService.ACTION_STAND_DOWN,
                JourneyService.EXTRA_REASON to "User tapped/said 'I am safe' on Guardian Call screen."
            )
        }
        finish()
    }

    private fun answerHelp() {
        if (answered) return
        answered = true
        val trigger = when (mode) {
            Mode.FALL -> "fall"
            Mode.GUARDIAN_CALL, Mode.TAKEOVER -> "voice"
        }
        sendServiceAction(
            JourneyService.ACTION_FALL_HELP,
            JourneyService.EXTRA_TRIGGER to trigger
        )
        // Stay open as the takeover screen so the user sees Iris handling.
        mode = Mode.TAKEOVER
        answered = false
        applyModeUi()
        heardView.text = "Iris is taking over…"
        handler.postDelayed({ if (!destroyed) maybePlaceGuardianCall() }, 900)
        handler.postDelayed({ if (!destroyed) speakPromptThenListen() }, 1_200)
    }

    private fun sendServiceAction(action: String, vararg extras: Pair<String, String>) {
        try {
            val intent = Intent(this, JourneyService::class.java).setAction(action)
            extras.forEach { (k, v) -> intent.putExtra(k, v) }
            startService(intent)
        } catch (e: Exception) {
            // Service may not be running (e.g. cold Guardian Call screen);
            // fall back to a foreground start for help/safe-critical actions.
            try {
                val intent = Intent(this, JourneyService::class.java).setAction(action)
                extras.forEach { (k, v) -> intent.putExtra(k, v) }
                ContextCompat.startForegroundService(this, intent)
            } catch (e2: Exception) { /* store state still drives the service on next start */ }
        }
    }
}
