package com.vaishnav.safenet.domain

/** 2.8.0 Noise fitness band test support. Closed bands (Noise etc.)
 * expose no public SOS/heart-rate API to third-party apps. SafeNet can:
 * see paired Bluetooth devices, send a phone notification (band mirrors
 * it if notification access is on in NoiseFit), and read heart rate only
 * if the band app syncs it to Health Connect with user permission. */
object BandLogic {
    const val HONEST_LIMIT =
        "Noise band honesty: the band is a closed device - SafeNet cannot " +
        "read its button, motion or heart rate directly. It can show paired " +
        "Bluetooth status, send a test notification your band can mirror " +
        "(turn on app notifications in NoiseFit), and read heart rate only " +
        "if NoiseFit syncs it to Health Connect and you allow it."
    fun isLikelyBand(name: String?): Boolean {
        val n = (name ?: "").lowercase()
        return listOf("noise", "colorfit", "fit", "band", "watch", "pulse")
            .any { n.contains(it) }
    }
    fun statusLine(pairedNames: List<String>, bluetoothOn: Boolean): String {
        if (!bluetoothOn) return "Bluetooth is OFF - turn it on to see your band."
        val bands = pairedNames.filter { isLikelyBand(it) }
        return if (bands.isEmpty())
            "No paired band/watch found (${pairedNames.size} paired devices). Pair it in phone Bluetooth / NoiseFit first."
        else "Paired band/watch: ${bands.joinToString()} ✓"
    }
    fun heartRateLine(bpm: Int?): String =
        if (bpm == null || bpm <= 0)
            "Heart rate: not available via Health Connect yet (open NoiseFit, sync, allow Health Connect)."
        else "Heart rate (Health Connect): $bpm bpm"
}
