package com.nur.calendar

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.security.SecureRandom
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset

/** Backend used to share the calendar between two phones (Supabase). */
object SyncConfig {
    const val BASE_URL: String = "https://iymtwfportqhexgymvsl.supabase.co"
    const val ANON_KEY: String = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6Iml5bXR3ZnBvcnRxaGV4Z3ltdnNsIiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTU1NTMyMjksImV4cCI6MjExMTEyOTIyOX0.5LOHJ_UJ79Mlz-FXTA7xXLxEDciMFnt_FDNFLyCZ140"
    val enabled: Boolean get() = BASE_URL.isNotBlank() && ANON_KEY.isNotBlank()
}

/**
 * The wife's phone ("owner") uploads her period dates under a random 12-character code.
 * The partner's phone ("viewer") enters the code and downloads them.
 * Only period dates, cycle settings and Ramadan make-up counts are shared.
 * Symptoms, moods and notes never leave the phone.
 */
object Sync {
    data class Remote(
        val periodDays: Set<LocalDate>,
        val cycle: Int,
        val plen: Int,
        val ramadans: List<Ramadan>,
        val updatedAt: String
    )

    private const val CHARS = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"

    fun newCode(): String {
        val r = SecureRandom()
        return (1..12).map { CHARS[r.nextInt(CHARS.length)] }.joinToString("")
    }

    fun normalize(s: String): String = s.uppercase().filter { it.isLetterOrDigit() }

    fun pretty(code: String): String = code.chunked(4).joinToString("-")

    private fun rpc(fn: String, body: JSONObject): String {
        val r = Net.request("POST", "/rest/v1/rpc/$fn", body.toString())
        if (r.code !in 200..299) throw IOException("HTTP ${r.code} ${r.text}")
        return r.text
    }

    fun push(code: String, d: AppData) {
        val period = JSONArray()
        d.periodDays.sorted().forEach { period.put(it.toString()) }
        val payload = JSONObject()
        payload.put("period", period)
        payload.put("cycle", d.cycleLength)
        payload.put("plen", d.periodLength)
        payload.put("ram", ramadansToJson(d.ramadans))
        rpc("put_share", JSONObject().put("p_code", code).put("p_data", payload))
    }

    fun delete(code: String) {
        rpc("delete_share", JSONObject().put("p_code", code))
    }

    // ───────── Account backup (full data, signed-in users only) ─────────

    data class Backup(val data: AppData, val updatedAt: String)

    private fun fullPayload(d: AppData): JSONObject {
        val period = JSONArray()
        d.periodDays.sorted().forEach { period.put(it.toString()) }
        val p = JSONObject()
        p.put("period", period)
        p.put("logs", logsToJson(d.logs))
        p.put("cycle", d.cycleLength)
        p.put("plen", d.periodLength)
        p.put("mon", d.mondayFirst)
        p.put("ram", ramadansToJson(d.ramadans))
        if (d.syncRole == "owner") p.put("scode", d.syncCode)
        return p
    }

    fun pushAccount(s: Session, d: AppData) {
        val body = JSONObject()
            .put("data", fullPayload(d))
            .put("updated_at", OffsetDateTime.now(ZoneOffset.UTC).toString())
        val r = Net.request(
            "POST", "/rest/v1/user_data?on_conflict=user_id", body.toString(), s.access,
            mapOf("Prefer" to "resolution=merge-duplicates,return=minimal")
        )
        if (r.code == 401) throw AuthException("Please sign in again.")
        if (r.code !in 200..299) throw IOException("HTTP ${r.code} ${r.text}")
    }

    fun deleteAccountData(s: Session) {
        val r = Net.request("DELETE", "/rest/v1/user_data?user_id=eq.${s.userId}", null, s.access)
        if (r.code == 401) throw AuthException("Please sign in again.")
        if (r.code !in 200..299) throw IOException("HTTP ${r.code} ${r.text}")
    }

    /** Returns null if this account has no backup yet. */
    fun pullAccount(s: Session): Backup? {
        val r = Net.request("GET", "/rest/v1/user_data?select=data,updated_at&limit=1", null, s.access)
        if (r.code == 401) throw AuthException("Please sign in again.")
        if (r.code !in 200..299) throw IOException("HTTP ${r.code} ${r.text}")
        val arr = JSONArray(r.text)
        if (arr.length() == 0) return null
        val o = arr.getJSONObject(0)
        val data = o.getJSONObject("data")
        val period = mutableSetOf<LocalDate>()
        data.optJSONArray("period")?.let { a ->
            for (i in 0 until a.length()) period.add(LocalDate.parse(a.getString(i)))
        }
        val scode = data.optString("scode", "")
        val d = AppData(
            periodDays = period,
            logs = logsFromJson(data.optJSONObject("logs")),
            cycleLength = data.optInt("cycle", 28),
            periodLength = data.optInt("plen", 5),
            mondayFirst = data.optBoolean("mon", false),
            ramadans = ramadansFromJson(data.optJSONArray("ram")),
            syncCode = scode,
            syncRole = if (scode.isNotEmpty()) "owner" else ""
        )
        return Backup(d, o.optString("updated_at", ""))
    }

    /** Returns null if the code does not exist. */
    fun pull(code: String): Remote? {
        val txt = rpc("get_share", JSONObject().put("p_code", code)).trim()
        if (txt.isEmpty() || txt == "null") return null
        val o = JSONObject(txt)
        val data = o.getJSONObject("data")
        val period = mutableSetOf<LocalDate>()
        data.optJSONArray("period")?.let { a ->
            for (i in 0 until a.length()) period.add(LocalDate.parse(a.getString(i)))
        }
        return Remote(
            periodDays = period,
            cycle = data.optInt("cycle", 28),
            plen = data.optInt("plen", 5),
            ramadans = ramadansFromJson(data.optJSONArray("ram")),
            updatedAt = o.optString("updated_at", "")
        )
    }
}
