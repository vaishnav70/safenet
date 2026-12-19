package com.vaishnav.safenet.data

import com.vaishnav.safenet.SupabaseConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

sealed interface ApiResult<out T> {
    data class Ok<T>(val value: T) : ApiResult<T>
    data class Err(val message: String, val httpCode: Int = 0) : ApiResult<Nothing>
}

/**
 * Supabase Auth + PostgREST client (publishable key + user JWT, RLS enforced).
 * Google login uses the OAuth browser flow returning to
 * com.vaishnav.safenet://login-callback (implicit flow tokens in fragment).
 */
class SupabaseClient(private val sessionStore: SessionStore) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()
    private val json = "application/json".toMediaType()

    fun googleAuthUrl(): String {
        val redirect = URLEncoder.encode(SupabaseConfig.AUTH_REDIRECT, "UTF-8")
        return "${SupabaseConfig.URL}/auth/v1/authorize?provider=google&redirect_to=$redirect"
    }

    /** Parse tokens from the deep-link fragment/query after Google login. */
    fun sessionFromRedirect(fragment: String?, query: String?): Session? {
        val params = mutableMapOf<String, String>()
        listOfNotNull(fragment, query).forEach { part ->
            part.split("&").forEach { kv ->
                val i = kv.indexOf('=')
                if (i > 0) params[kv.substring(0, i)] =
                    java.net.URLDecoder.decode(kv.substring(i + 1), "UTF-8")
            }
        }
        val access = params["access_token"] ?: return null
        val refresh = params["refresh_token"] ?: ""
        val expiresIn = params["expires_in"]?.toLongOrNull() ?: 3600L
        val claims = jwtClaims(access)
        val session = Session(access, refresh, claims.optString("sub"),
            claims.optString("email").ifBlank { null },
            claims.optString("phone").ifBlank { null },
            System.currentTimeMillis() / 1000 + expiresIn)
        sessionStore.save(session)
        return session
    }

    suspend fun signInEmail(email: String, password: String): ApiResult<Session> =
        authPost("/auth/v1/token?grant_type=password",
            JSONObject().put("email", email).put("password", password))

    suspend fun signUpEmail(email: String, password: String): ApiResult<Session?> {
        val r = rawPost("/auth/v1/signup",
            JSONObject().put("email", email).put("password", password), null)
        return when (r) {
            is ApiResult.Err -> r
            is ApiResult.Ok -> {
                val s = parseSession(r.value)
                if (s != null) sessionStore.save(s)
                ApiResult.Ok(s) // null session => confirm-email is on; check inbox
            }
        }
    }

    /** Phone OTP: needs the Phone provider + SMS provider enabled in Supabase. */
    suspend fun sendPhoneOtp(phoneE164: String): ApiResult<Unit> {
        val r = rawPost("/auth/v1/otp", JSONObject().put("phone", phoneE164), null)
        return when (r) {
            is ApiResult.Ok -> ApiResult.Ok(Unit)
            is ApiResult.Err -> ApiResult.Err(friendlyPhoneError(r), r.httpCode)
        }
    }

    suspend fun verifyPhoneOtp(phoneE164: String, code: String): ApiResult<Session> =
        authPost("/auth/v1/verify",
            JSONObject().put("type", "sms").put("phone", phoneE164).put("token", code))

    suspend fun refreshIfNeeded(): Session? {
        val s = sessionStore.load() ?: return null
        if (!s.isExpired) return s
        if (s.refreshToken.isBlank()) return null
        val r = authPost("/auth/v1/token?grant_type=refresh_token",
            JSONObject().put("refresh_token", s.refreshToken))
        return (r as? ApiResult.Ok)?.value
    }

    suspend fun signOut() {
        val s = sessionStore.load()
        if (s != null) rawPost("/auth/v1/logout", JSONObject(), s.accessToken)
        sessionStore.clear()
    }

    // ---- PostgREST helpers ----
    suspend fun fetchProfile(): ApiResult<Profile?> {
        val s = refreshIfNeeded() ?: return ApiResult.Err("Not signed in")
        val r = rawGet("/rest/v1/profiles?id=eq.${s.userId}&select=*", s.accessToken)
        return when (r) {
            is ApiResult.Err -> r
            is ApiResult.Ok -> {
                val arr = JSONArray(r.value)
                if (arr.length() == 0) ApiResult.Ok(null) else {
                    val o = arr.getJSONObject(0)
                    ApiResult.Ok(Profile(o.getString("id"), o.optString("full_name"),
                        if (o.isNull("phone")) null else o.optString("phone"),
                        o.optString("language", "en")))
                }
            }
        }
    }

    /** Profile row is auto-created by DB trigger; upsert keeps name/phone current. */
    suspend fun upsertProfile(fullName: String, phone: String?): ApiResult<Unit> {
        val s = refreshIfNeeded() ?: return ApiResult.Err("Not signed in")
        val body = JSONObject().put("id", s.userId).put("full_name", fullName)
        if (!phone.isNullOrBlank()) body.put("phone", phone)
        val r = rawPost("/rest/v1/profiles", body, s.accessToken,
            extraHeaders = mapOf("Prefer" to "resolution=merge-duplicates,return=minimal"))
        return when (r) { is ApiResult.Ok -> ApiResult.Ok(Unit); is ApiResult.Err -> r }
    }

    suspend fun insertRow(table: String, body: JSONObject): ApiResult<Unit> {
        val s = refreshIfNeeded() ?: return ApiResult.Err("Not signed in")
        val r = rawPost("/rest/v1/$table", body, s.accessToken,
            extraHeaders = mapOf("Prefer" to "return=minimal"))
        return when (r) { is ApiResult.Ok -> ApiResult.Ok(Unit); is ApiResult.Err -> r }
    }

    suspend fun fetchGuardians(): ApiResult<List<Guardian>> {
        val s = refreshIfNeeded() ?: return ApiResult.Err("Not signed in")
        val r = rawGet("/rest/v1/guardian_links?user_id=eq.${s.userId}&select=*&order=priority.asc", s.accessToken)
        return when (r) {
            is ApiResult.Err -> r
            is ApiResult.Ok -> {
                val arr = JSONArray(r.value)
                ApiResult.Ok((0 until arr.length()).map {
                    val o = arr.getJSONObject(it)
                    Guardian(o.getString("id"), o.getString("guardian_name"),
                        o.getString("guardian_phone"), o.optString("relation", "Guardian"),
                        o.optInt("priority", 1), o.optString("status", "invited"),
                        o.optBoolean("can_view_location", true))
                })
            }
        }
    }

    // ---- plumbing ----
    private suspend fun authPost(path: String, body: JSONObject): ApiResult<Session> {
        val r = rawPost(path, body, null)
        return when (r) {
            is ApiResult.Err -> r
            is ApiResult.Ok -> {
                val s = parseSession(r.value)
                if (s == null) ApiResult.Err("Login response had no session")
                else { sessionStore.save(s); ApiResult.Ok(s) }
            }
        }
    }

    private fun parseSession(body: String): Session? {
        val o = JSONObject(body)
        val access = o.optString("access_token"); if (access.isBlank()) return null
        val user = o.optJSONObject("user")
        val claims = jwtClaims(access)
        return Session(access, o.optString("refresh_token"),
            user?.optString("id")?.ifBlank { claims.optString("sub") } ?: claims.optString("sub"),
            user?.optString("email")?.ifBlank { null },
            user?.optString("phone")?.ifBlank { null },
            System.currentTimeMillis() / 1000 + o.optLong("expires_in", 3600))
    }

    private fun jwtClaims(jwt: String): JSONObject = try {
        val payload = jwt.split(".")[1]
        val decoded = android.util.Base64.decode(
            payload.replace('-', '+').replace('_', '/'), android.util.Base64.DEFAULT)
        JSONObject(String(decoded, Charsets.UTF_8))
    } catch (e: Exception) { JSONObject() }

    private fun friendlyPhoneError(e: ApiResult.Err): String =
        if (e.message.contains("provider", true) || e.httpCode == 422 || e.httpCode == 400)
            "Phone OTP is not live yet: the SMS provider (MSG91/DLT) still has to be enabled in Supabase. Use Google or email testing login for now."
        else e.message

    private suspend fun rawPost(path: String, body: JSONObject, bearer: String?,
                                extraHeaders: Map<String, String> = emptyMap()): ApiResult<String> =
        withContext(Dispatchers.IO) {
            try {
                val req = Request.Builder().url(SupabaseConfig.URL + path)
                    .header("apikey", SupabaseConfig.PUBLISHABLE_KEY)
                    .header("Authorization", "Bearer ${bearer ?: SupabaseConfig.PUBLISHABLE_KEY}")
                    .header("Content-Type", "application/json")
                    .apply { extraHeaders.forEach { (k, v) -> header(k, v) } }
                    .post(body.toString().toRequestBody(json)).build()
                http.newCall(req).execute().use { resp ->
                    val text = resp.body?.string() ?: ""
                    if (resp.isSuccessful) ApiResult.Ok(text)
                    else ApiResult.Err(errorMessage(text, resp.code), resp.code)
                }
            } catch (e: Exception) { ApiResult.Err("Network error: ${e.message}") }
        }

    private suspend fun rawGet(path: String, bearer: String): ApiResult<String> =
        withContext(Dispatchers.IO) {
            try {
                val req = Request.Builder().url(SupabaseConfig.URL + path)
                    .header("apikey", SupabaseConfig.PUBLISHABLE_KEY)
                    .header("Authorization", "Bearer $bearer").get().build()
                http.newCall(req).execute().use { resp ->
                    val text = resp.body?.string() ?: ""
                    if (resp.isSuccessful) ApiResult.Ok(text)
                    else ApiResult.Err(errorMessage(text, resp.code), resp.code)
                }
            } catch (e: Exception) { ApiResult.Err("Network error: ${e.message}") }
        }

    private fun errorMessage(body: String, code: Int): String = try {
        val o = JSONObject(body)
        o.optString("msg").ifBlank { o.optString("message") }
            .ifBlank { o.optString("error_description") }
            .ifBlank { o.optString("error") }.ifBlank { "Request failed ($code)" }
    } catch (e: Exception) { "Request failed ($code)" }
}
