package com.vaishnav.safenet.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Session tokens encrypted with an AndroidKeyStore AES-GCM key.
 * Tokens never leave the device except to Supabase over HTTPS.
 */
class SessionStore(context: Context) {
    private val prefs = context.getSharedPreferences("safenet_session", Context.MODE_PRIVATE)

    fun save(session: Session) {
        val json = JSONObject().apply {
            put("access", session.accessToken); put("refresh", session.refreshToken)
            put("uid", session.userId); put("email", session.email ?: JSONObject.NULL)
            put("phone", session.phone ?: JSONObject.NULL); put("exp", session.expiresAtEpochSec)
        }.toString()
        prefs.edit().putString("blob", encrypt(json)).apply()
    }

    fun load(): Session? = try {
        val blob = prefs.getString("blob", null) ?: return null
        val o = JSONObject(decrypt(blob))
        Session(
            o.getString("access"), o.getString("refresh"), o.getString("uid"),
            if (o.isNull("email")) null else o.getString("email"),
            if (o.isNull("phone")) null else o.getString("phone"),
            o.getLong("exp")
        )
    } catch (e: Exception) { null }

    fun clear() { prefs.edit().clear().apply() }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build()
        )
        return gen.generateKey()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(ct, Base64.NO_WRAP)
    }

    private fun decrypt(blob: String): String {
        val (ivB64, ctB64) = blob.split(":", limit = 2)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(ivB64, Base64.NO_WRAP)))
        return String(cipher.doFinal(Base64.decode(ctB64, Base64.NO_WRAP)), Charsets.UTF_8)
    }

    companion object { private const val ALIAS = "safenet_session_key" }
}
