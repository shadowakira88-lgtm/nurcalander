package com.nur.calendar

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class AuthException(message: String) : Exception(message)

data class Session(
    val email: String,
    val userId: String,
    val access: String,
    val refresh: String,
    /** Epoch seconds when [access] expires. */
    val expiresAt: Long
)

/** Minimal HTTP helper for the Supabase REST and Auth APIs. */
object Net {
    class Response(val code: Int, val text: String)

    fun request(
        method: String,
        path: String,
        body: String? = null,
        bearer: String? = null,
        headers: Map<String, String> = emptyMap()
    ): Response {
        val c = URL(SyncConfig.BASE_URL.trimEnd('/') + path).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 15000
        c.readTimeout = 15000
        c.setRequestProperty("apikey", SyncConfig.ANON_KEY)
        val token = bearer ?: if (SyncConfig.ANON_KEY.startsWith("eyJ")) SyncConfig.ANON_KEY else null
        if (token != null) c.setRequestProperty("Authorization", "Bearer $token")
        c.setRequestProperty("Content-Type", "application/json")
        for ((k, v) in headers) c.setRequestProperty(k, v)
        if (body != null) {
            c.doOutput = true
            c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        }
        val code = c.responseCode
        val stream = if (code in 200..299) c.inputStream else c.errorStream
        return Response(code, stream?.bufferedReader()?.use { it.readText() } ?: "")
    }
}

/** Email + password accounts (Supabase Auth). */
object AuthApi {
    private fun errorMessage(text: String, code: Int): String {
        return try {
            val o = JSONObject(text)
            val m = o.optString("msg")
                .ifEmpty { o.optString("error_description") }
                .ifEmpty { o.optString("message") }
                .ifEmpty { o.optString("error") }
            m.ifEmpty { "Error $code" }
        } catch (e: Exception) {
            "Error $code"
        }
    }

    private fun parseSession(o: JSONObject): Session? {
        val access = o.optString("access_token")
        if (access.isEmpty()) return null
        val user = o.getJSONObject("user")
        val exp = if (o.has("expires_at")) o.getLong("expires_at")
        else System.currentTimeMillis() / 1000 + o.optLong("expires_in", 3600)
        return Session(user.optString("email"), user.getString("id"), access, o.getString("refresh_token"), exp)
    }

    /** Returns null when the account was created but the email must be confirmed first. */
    fun signUp(email: String, password: String): Session? {
        val body = JSONObject().put("email", email).put("password", password).toString()
        val r = Net.request("POST", "/auth/v1/signup", body)
        if (r.code !in 200..299) throw AuthException(errorMessage(r.text, r.code))
        return parseSession(JSONObject(r.text))
    }

    fun signIn(email: String, password: String): Session {
        val body = JSONObject().put("email", email).put("password", password).toString()
        val r = Net.request("POST", "/auth/v1/token?grant_type=password", body)
        if (r.code !in 200..299) throw AuthException(errorMessage(r.text, r.code))
        return parseSession(JSONObject(r.text)) ?: throw AuthException("Couldn't sign in.")
    }

    fun refresh(s: Session): Session {
        val body = JSONObject().put("refresh_token", s.refresh).toString()
        val r = Net.request("POST", "/auth/v1/token?grant_type=refresh_token", body)
        if (r.code !in 200..299) throw AuthException(errorMessage(r.text, r.code))
        return parseSession(JSONObject(r.text)) ?: throw AuthException("Session expired.")
    }
}

class SessionStore(context: Context) {
    private val prefs = context.getSharedPreferences("nur_auth", Context.MODE_PRIVATE)

    fun load(): Session? {
        val email = prefs.getString("email", null) ?: return null
        return Session(
            email = email,
            userId = prefs.getString("uid", "") ?: "",
            access = prefs.getString("access", "") ?: "",
            refresh = prefs.getString("refresh", "") ?: "",
            expiresAt = prefs.getLong("exp", 0L)
        )
    }

    fun save(s: Session?) {
        if (s == null) {
            prefs.edit().clear().apply()
        } else {
            prefs.edit()
                .putString("email", s.email)
                .putString("uid", s.userId)
                .putString("access", s.access)
                .putString("refresh", s.refresh)
                .putLong("exp", s.expiresAt)
                .apply()
        }
    }
}
