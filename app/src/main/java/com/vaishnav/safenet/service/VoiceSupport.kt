package com.vaishnav.safenet.service

import android.content.Context
import android.os.Build
import android.speech.SpeechRecognizer
import com.vaishnav.safenet.domain.VoiceAnswer
import com.vaishnav.safenet.domain.VoiceAnswerLogic
import com.vaishnav.safenet.domain.WakePhrase


/**
 * Recognizer factory (2.0.1): prefer the on-device recognizer
 * (API 31+, no beep, offline, voice stays on phone) when the phone
 * offers it; otherwise the regular recognizer with longer sessions
 * and restart backoff. SafeNet NEVER changes any stream volume —
 * phone notifications must never go silent because of SafeNet.
 */
object RecognizerFactory {
    fun create(context: Context): SpeechRecognizer =
        if (Build.VERSION.SDK_INT >= 31 &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        } else {
            SpeechRecognizer.createSpeechRecognizer(context)
        }

    fun isOnDevice(context: Context): Boolean =
        Build.VERSION.SDK_INT >= 31 &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
}

/**
 * Persisted voice-listening status for the UI.
 *
 * JourneyService / GuardianCallActivity write here on every recognizer
 * state change so the Home/More UI can show honestly whether SafeNet is
 * actually listening, what it last heard, and why listening stopped —
 * instead of a toggle that merely *looks* on. This lives in its own
 * SharedPreferences file ("safenet_voice_status") because the service
 * layer owns it; the UI may read the same file/keys directly or use
 * [read].
 *
 * Keys (all in prefs file [PREFS_NAME]):
 * - "status"      String  human status, e.g. "Listening for 'SafeNet madad'"
 * - "listening"   Boolean recognizer is running right now
 * - "mode"        String  WAKE / FALL_ANSWER / GUARDIAN_CALL / TAKEOVER / OFF
 * - "last_heard"  String  last recognised text (may be empty)
 * - "last_heard_at" Long  epoch ms of last recognised text
 * - "last_error"  String  human reason for the last recognizer error
 * - "last_error_code" Int SpeechRecognizer error code, 0 = none
 * - "updated_at"  Long    epoch ms of the last status write
 */
object VoiceStatusStore {

    const val PREFS_NAME = "safenet_voice_status"

    const val KEY_STATUS = "status"
    const val KEY_LISTENING = "listening"
    const val KEY_MODE = "mode"
    const val KEY_LAST_HEARD = "last_heard"
    const val KEY_LAST_HEARD_AT = "last_heard_at"
    const val KEY_LAST_ERROR = "last_error"
    const val KEY_LAST_ERROR_CODE = "last_error_code"
    const val KEY_UPDATED_AT = "updated_at"

    data class Snapshot(
        val status: String,
        val listening: Boolean,
        val mode: String,
        val lastHeard: String,
        val lastHeardAtMs: Long,
        val lastError: String,
        val lastErrorCode: Int,
        val updatedAtMs: Long
    )

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun read(context: Context): Snapshot = try {
        val p = prefs(context)
        Snapshot(
            status = p.getString(KEY_STATUS, "") ?: "",
            listening = p.getBoolean(KEY_LISTENING, false),
            mode = p.getString(KEY_MODE, "OFF") ?: "OFF",
            lastHeard = p.getString(KEY_LAST_HEARD, "") ?: "",
            lastHeardAtMs = p.getLong(KEY_LAST_HEARD_AT, 0L),
            lastError = p.getString(KEY_LAST_ERROR, "") ?: "",
            lastErrorCode = p.getInt(KEY_LAST_ERROR_CODE, 0),
            updatedAtMs = p.getLong(KEY_UPDATED_AT, 0L)
        )
    } catch (e: Exception) {
        // Corrupted / type-mismatched prefs must never crash startup.
        Snapshot("", false, "OFF", "", 0L, "", 0, 0L)
    }

    fun setStatus(context: Context, status: String, listening: Boolean, mode: String) {
        prefs(context).edit()
            .putString(KEY_STATUS, status)
            .putBoolean(KEY_LISTENING, listening)
            .putString(KEY_MODE, mode)
            .putLong(KEY_UPDATED_AT, System.currentTimeMillis())
            .apply()
    }

    fun setHeard(context: Context, heard: String) {
        if (heard.isBlank()) return
        prefs(context).edit()
            .putString(KEY_LAST_HEARD, heard)
            .putLong(KEY_LAST_HEARD_AT, System.currentTimeMillis())
            .putLong(KEY_UPDATED_AT, System.currentTimeMillis())
            .apply()
    }

    fun setError(context: Context, code: Int, reason: String) {
        prefs(context).edit()
            .putString(KEY_LAST_ERROR, reason)
            .putInt(KEY_LAST_ERROR_CODE, code)
            .putBoolean(KEY_LISTENING, false)
            .putLong(KEY_UPDATED_AT, System.currentTimeMillis())
            .apply()
    }

    fun clearError(context: Context) {
        prefs(context).edit()
            .putString(KEY_LAST_ERROR, "")
            .putInt(KEY_LAST_ERROR_CODE, 0)
            .apply()
    }
}

/**
 * Fuzzy Hindi/English voice-answer matching on top of the domain
 * [VoiceAnswerLogic].
 *
 * The domain classifier covers romanised phrases ("madad", "bachao",
 * "main theek hoon"). A hi-IN recognizer, however, usually returns
 * Devanagari ("मदद", "बचाओ", "मैं ठीक हूँ"), and an en-IN recognizer
 * mangles Hindi words ("maddad", "bachav", "theek hun"). This layer adds
 * Devanagari phrases and small spelling variants. Help is always checked
 * before safe, and negations ("theek nahi", "ठीक नहीं", "not safe") are
 * help — a safe answer must never be guessed from a distress phrase.
 */
object VoiceFuzzy {

    private val helpPhrases = listOf(
        // Devanagari
        "मदद", "बचाओ", "बचाव", "बचा", "खतरा", "ठीक नहीं", "सुरक्षित नहीं",
        "हेल्प", "इमरजेंसी", "मुझे बचाओ", "कोई है",
        // Roman variants / recognizer manglings
        "maddad", "madat", "bachav", "bachaao", "bachaoo", "khatraa",
        "theek nahi", "thik nahi", "theek nhi", "not safe", "unsafe",
        "help me", "please help", "emergency", "danger", "sos", "save me",
        "madad karo", "bachao mujhe", "koi bachao", "help karo"
    )

    private val standDownPhrases = listOf(
        "बंद करो", "रुक जाओ", "अलर्ट बंद", "stand down", "band karo",
        "ruk jao", "stop alert", "cancel alert", "alert band"
    )

    private val safePhrases = listOf(
        // Devanagari
        "मैं ठीक हूँ", "मैं ठीक हूं", "ठीक हूँ", "ठीक हूं", "सब ठीक",
        "मैं सुरक्षित", "सुरक्षित हूँ", "सुरक्षित हूं",
        // Roman variants
        "main theek hoon", "main theek hun", "me theek hoon",
        "theek hoon", "theek hun", "thik hoon", "thik hun",
        "sab theek", "safe hoon", "safe hun",
        "i am safe", "i m safe", "im safe", "i am okay", "i am ok",
        "i am fine", "main safe"
    )

    private val statusPhrases = listOf(
        "स्थिति", "क्या हो रहा", "status", "kya ho raha",
        "what is happening", "where is help", "help kab"
    )

    /** Classify one recognised string; UNKNOWN when nothing matches. */
    fun classify(recognised: String): VoiceAnswer {
        val domain = VoiceAnswerLogic.classify(recognised)
        if (domain == VoiceAnswer.HELP) return VoiceAnswer.HELP

        // Devanagari must be checked on the raw text: WakePhrase.normalize
        // keeps the Devanagari block, but spacing/punctuation differ.
        val raw = recognised.lowercase()
        val norm = " ${WakePhrase.normalize(recognised)} "
        fun containsAny(phrases: List<String>): Boolean =
            phrases.any { raw.contains(it) || norm.contains(it) }

        if (containsAny(helpPhrases)) return VoiceAnswer.HELP
        if (containsAny(standDownPhrases)) return VoiceAnswer.STAND_DOWN
        if (containsAny(safePhrases)) return VoiceAnswer.SAFE
        if (containsAny(statusPhrases)) return VoiceAnswer.STATUS
        return domain
    }

    /**
     * Classify a recognizer result list. Help anywhere wins; otherwise
     * the first non-UNKNOWN answer in recognizer rank order.
     */
    fun classifyAll(heard: List<String>): VoiceAnswer {
        val answers = heard.map { classify(it) }
        if (answers.any { it == VoiceAnswer.HELP }) return VoiceAnswer.HELP
        return answers.firstOrNull { it != VoiceAnswer.UNKNOWN } ?: VoiceAnswer.UNKNOWN
    }

    /**
     * Wake-phrase match with the same Devanagari tolerance: the configured
     * phrase may be roman ("SafeNet madad") while the recognizer returns
     * Devanagari ("सेफनेट मदद"), or vice versa.
     */
    fun wakeMatches(recognised: String, phrase: String): Boolean {
        if (WakePhrase.matches(recognised, phrase)) return true
        val heard = recognised.lowercase()
        val configured = phrase.lowercase()
        val heardHasSafeNet = heard.contains("safenet") || heard.contains("safe net") ||
            heard.contains("सेफनेट") || heard.contains("सेफ नेट")
        val phraseHasSafeNet = configured.contains("safenet") ||
            configured.contains("safe net") || configured.contains("सेफनेट")
        if (!heardHasSafeNet || !phraseHasSafeNet) return false
        // "SafeNet" + a help word in either script fires a help wake phrase;
        // "SafeNet" alone fires a neutral phrase (Guardian Call check).
        val phraseAsksHelp = classify(phrase) == VoiceAnswer.HELP ||
            helpPhrases.any { configured.contains(it) }
        if (!phraseAsksHelp) return true
        return classify(recognised) == VoiceAnswer.HELP ||
            helpPhrases.any { heard.contains(it) }
    }
}
