package com.vaishnav.safenet.domain

/** Discreet/silent safety defaults + tutorial + map-pack helpers (1.7.0).
 * Iris must never loudly command during danger: a kidnapper/attacker
 * hearing "say madad" can put the user at risk. Default = silent. */
object DiscreetLogic {
    const val REASSURANCE_TEXT =
        "Ha behan, main yahan hoon, main aa raha hoon tujhe lene."
    /** Loud TTS only when user explicitly opted in to reassurance voice
     * AND discreet mode is off. Otherwise text + vibration only. */
    fun shouldSpeakAloud(discreetMode: Boolean, reassuranceVoice: Boolean): Boolean =
        !discreetMode && reassuranceVoice
    fun googleMapsUrl(lat: Double, lng: Double): String =
        "https://www.google.com/maps/search/?api=1&query=$lat,$lng"
    fun googleMapsDirectionsUrl(lat: Double, lng: Double): String =
        "https://www.google.com/maps/dir/?api=1&destination=$lat,$lng"
    /** Tile pack entries must be exactly tiles/<z>/<x>/<y>.png (no zip-slip). */
    fun isSafeTilePackEntry(name: String): Boolean =
        Regex("""tiles/\d{1,2}/\d+/\d+\.png""").matches(name)
    val tutorialPages = listOf(
        "Discreet mode (ON by default)" to
            "Iris will NOT speak loudly during Guardian Call or an incident. " +
            "Prompts are text on screen + vibration, so someone nearby does " +
            "not hear Iris giving commands.",
        "Voice trigger" to
            "Say your trigger phrase, madad, help or bachao. Iris listens " +
            "silently and starts contacting guardians. You do not need to " +
            "touch the phone.",
        "Triple tap" to
            "Tap the Home hero card or logo 3 times quickly for a silent SOS. " +
            "No sound, no voice command from Iris.",
        "Guardian Call" to
            "A silent full-screen check asks: are you safe? Say main theek " +
            "hoon or tap I am safe. No answer = Iris alerts guardians.",
        "What Iris will / will not say" to
            "Will: show text, vibrate, call/message guardians, send location. " +
            "Will not: speak commands aloud unless you turn ON reassurance " +
            "voice yourself (warning shown).",
        "Practice mode" to
            "Use Test Center practice checks any time. Practice sends no " +
            "alert, no call and no message."
    )
}
