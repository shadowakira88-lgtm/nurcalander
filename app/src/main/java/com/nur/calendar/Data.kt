package com.nur.calendar

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.roundToInt

data class DayLog(
    val flow: Int = 0,
    val symptoms: Set<String> = emptySet(),
    val mood: String = "",
    val note: String = ""
) {
    val isEmpty: Boolean get() = flow == 0 && symptoms.isEmpty() && mood.isEmpty() && note.isBlank()
}

/** A Ramadan month. [madeUp] = how many missed fasts have been made up for it. */
data class Ramadan(val start: LocalDate, val end: LocalDate, val madeUp: Int = 0)

data class AppData(
    val periodDays: Set<LocalDate> = emptySet(),
    val logs: Map<LocalDate, DayLog> = emptyMap(),
    val cycleLength: Int = 28,
    val periodLength: Int = 5,
    val mondayFirst: Boolean = false,
    val ramadans: List<Ramadan> = emptyList(),
    /** Hide the "is the prediction right?" card until this date. */
    val snoozeUntil: LocalDate? = null,
    /** Sharing: "" = off, "owner" = this phone shares, "viewer" = this phone views a shared calendar. */
    val syncCode: String = "",
    val syncRole: String = "",
    val syncedAt: String = "",
    /** Online backup: "" = off, otherwise the recovery code. */
    val backupCode: String = ""
)

fun ramadansToJson(list: List<Ramadan>): JSONArray {
    val a = JSONArray()
    list.forEach {
        a.put(JSONObject().put("s", it.start.toString()).put("e", it.end.toString()).put("m", it.madeUp))
    }
    return a
}

fun ramadansFromJson(a: JSONArray?): List<Ramadan> {
    if (a == null) return emptyList()
    val out = mutableListOf<Ramadan>()
    for (i in 0 until a.length()) {
        val o = a.getJSONObject(i)
        out.add(Ramadan(LocalDate.parse(o.getString("s")), LocalDate.parse(o.getString("e")), o.optInt("m", 0)))
    }
    return out
}

fun logsToJson(logs: Map<LocalDate, DayLog>): JSONObject {
    val o = JSONObject()
    for ((date, l) in logs) {
        if (l.isEmpty) continue
        val sym = JSONArray()
        l.symptoms.forEach { sym.put(it) }
        o.put(
            date.toString(),
            JSONObject().put("flow", l.flow).put("sym", sym).put("mood", l.mood).put("note", l.note)
        )
    }
    return o
}

fun logsFromJson(o: JSONObject?): Map<LocalDate, DayLog> {
    if (o == null) return emptyMap()
    val out = mutableMapOf<LocalDate, DayLog>()
    for (key in o.keys()) {
        val l = o.getJSONObject(key)
        val sym = mutableSetOf<String>()
        l.optJSONArray("sym")?.let { a ->
            for (i in 0 until a.length()) sym.add(a.getString(i))
        }
        out[LocalDate.parse(key)] = DayLog(l.optInt("flow", 0), sym, l.optString("mood", ""), l.optString("note", ""))
    }
    return out
}

fun prettyTime(iso: String): String {
    if (iso.isBlank()) return "never"
    return try {
        OffsetDateTime.parse(iso).atZoneSameInstant(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.ENGLISH))
    } catch (e: Exception) {
        iso
    }
}

/** Logged period days that fall inside a Ramadan = fasts to make up. */
fun ramadanOwed(d: AppData, r: Ramadan): Int =
    d.periodDays.count { !it.isBefore(r.start) && !it.isAfter(r.end) }

/** Predicted (not yet logged) period days inside a Ramadan. */
fun ramadanPredicted(fc: Forecast, r: Ramadan): Int =
    fc.predictedDays.count { !it.isBefore(r.start) && !it.isAfter(r.end) && it !in fc.data.periodDays }

class Store(context: Context) {
    private val prefs = context.getSharedPreferences("nur_calendar", Context.MODE_PRIVATE)

    fun load(): AppData {
        val raw = prefs.getString("data", null) ?: return AppData()
        return try {
            val j = JSONObject(raw)
            val period = mutableSetOf<LocalDate>()
            j.optJSONArray("period")?.let { a ->
                for (i in 0 until a.length()) period.add(LocalDate.parse(a.getString(i)))
            }
            val logs = mutableMapOf<LocalDate, DayLog>()
            j.optJSONObject("logs")?.let { o ->
                for (key in o.keys()) {
                    val l = o.getJSONObject(key)
                    val sym = mutableSetOf<String>()
                    l.optJSONArray("sym")?.let { a ->
                        for (i in 0 until a.length()) sym.add(a.getString(i))
                    }
                    logs[LocalDate.parse(key)] = DayLog(
                        flow = l.optInt("flow", 0),
                        symptoms = sym,
                        mood = l.optString("mood", ""),
                        note = l.optString("note", "")
                    )
                }
            }
            AppData(
                periodDays = period,
                logs = logs,
                cycleLength = j.optInt("cycle", 28),
                periodLength = j.optInt("plen", 5),
                mondayFirst = j.optBoolean("mon", false),
                ramadans = ramadansFromJson(j.optJSONArray("ram")),
                snoozeUntil = j.optString("snooze", "").takeIf { it.isNotEmpty() }?.let { LocalDate.parse(it) },
                syncCode = j.optString("code", ""),
                syncRole = j.optString("role", ""),
                syncedAt = j.optString("synced", ""),
                backupCode = j.optString("bcode", "")
            )
        } catch (e: Exception) {
            // Keep a copy of unreadable data instead of silently losing it.
            prefs.edit().putString("data_corrupt", raw).apply()
            AppData()
        }
    }

    fun save(d: AppData) {
        val j = JSONObject()
        val period = JSONArray()
        d.periodDays.sorted().forEach { period.put(it.toString()) }
        j.put("period", period)

        val logs = JSONObject()
        for ((date, l) in d.logs) {
            if (l.isEmpty) continue
            val sym = JSONArray()
            l.symptoms.forEach { sym.put(it) }
            val o = JSONObject()
            o.put("flow", l.flow)
            o.put("sym", sym)
            o.put("mood", l.mood)
            o.put("note", l.note)
            logs.put(date.toString(), o)
        }
        j.put("logs", logs)
        j.put("cycle", d.cycleLength)
        j.put("plen", d.periodLength)
        j.put("mon", d.mondayFirst)
        j.put("ram", ramadansToJson(d.ramadans))
        j.put("snooze", d.snoozeUntil?.toString() ?: "")
        j.put("code", d.syncCode)
        j.put("role", d.syncRole)
        j.put("synced", d.syncedAt)
        j.put("bcode", d.backupCode)
        prefs.edit().putString("data", j.toString()).apply()
    }
}

/** A run of consecutive logged period days. */
data class PeriodRange(val start: LocalDate, val end: LocalDate) {
    val length: Int get() = ChronoUnit.DAYS.between(start, end).toInt() + 1
}

object Cycle {
    fun periods(days: Set<LocalDate>): List<PeriodRange> {
        val sorted = days.sorted()
        val out = mutableListOf<PeriodRange>()
        var start: LocalDate? = null
        var prev: LocalDate? = null
        for (d in sorted) {
            if (start == null) {
                start = d
            } else if (ChronoUnit.DAYS.between(prev, d) > 2) {
                out.add(PeriodRange(start, prev!!))
                start = d
            }
            prev = d
        }
        if (start != null && prev != null) out.add(PeriodRange(start, prev))
        return out
    }

    fun avgCycle(periods: List<PeriodRange>, default: Int): Int {
        val gaps = periods.zipWithNext { a, b -> ChronoUnit.DAYS.between(a.start, b.start).toInt() }
            .takeLast(6)
            .filter { it in 15..60 }
        return if (gaps.isEmpty()) default else gaps.average().roundToInt()
    }

    fun avgPeriod(periods: List<PeriodRange>, default: Int): Int {
        val lens = periods.takeLast(6).map { it.length }.filter { it in 1..14 }
        return if (lens.isEmpty()) default else lens.average().roundToInt()
    }
}

/** Predictions for the calendar, based on the logged periods. */
class Forecast(val data: AppData, val today: LocalDate) {
    val periods: List<PeriodRange> = Cycle.periods(data.periodDays)
    val cycleLength: Int = Cycle.avgCycle(periods, data.cycleLength)
    val periodLength: Int = Cycle.avgPeriod(periods, data.periodLength)
    val lastPeriod: PeriodRange? = periods.lastOrNull()
    val nextStart: LocalDate? = lastPeriod?.start?.plusDays(cycleLength.toLong())
    val nextEnd: LocalDate? = nextStart?.plusDays((periodLength - 1).toLong())

    /**
     * After two logged periods the app predicts the next one on its own. Once the predicted
     * start date arrives, the user only has to confirm whether the prediction was right.
     */
    val pendingStart: LocalDate? = run {
        val ns = nextStart
        val snooze = data.snoozeUntil
        if (periods.size >= 2 && ns != null && !today.isBefore(ns) &&
            (snooze == null || !today.isBefore(snooze))
        ) ns else null
    }

    val predictedDays = mutableSetOf<LocalDate>()
    val fertileDays = mutableSetOf<LocalDate>()
    val ovulationDays = mutableSetOf<LocalDate>()

    init {
        val last = lastPeriod
        if (last != null) {
            val starts = mutableListOf<LocalDate>()
            periods.forEach { starts.add(it.start) }
            for (k in 1..12) starts.add(last.start.plusDays((cycleLength * k).toLong()))

            for (i in starts.indices) {
                if (i >= periods.size) {
                    for (n in 0 until periodLength) {
                        val d = starts[i].plusDays(n.toLong())
                        if (!d.isBefore(today)) predictedDays.add(d)
                    }
                }
                if (i >= 1) {
                    val ov = starts[i].minusDays(14)
                    ovulationDays.add(ov)
                    for (n in -5..1) fertileDays.add(ov.plusDays(n.toLong()))
                }
            }
        }
    }
}

/** Headline + detail line for the status card. */
fun statusText(fc: Forecast): Pair<String, String> {
    val today = fc.today
    val last = fc.lastPeriod
        ?: return Pair(
            "Welcome 🌸",
            "Tap any day on the calendar and mark it as a period day to start tracking. Predictions get better after a few cycles."
        )

    val dfmt = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
    val current = fc.periods.firstOrNull { !today.isBefore(it.start) && !today.isAfter(it.end) }
    val until = fc.nextStart?.let { ChronoUnit.DAYS.between(today, it) } ?: 0L
    val head: String
    if (current != null) {
        head = "Period day ${ChronoUnit.DAYS.between(current.start, today) + 1}"
    } else {
        head = when {
            until > 1L -> "Next period in $until days"
            until == 1L -> "Next period tomorrow"
            until == 0L -> "Period expected today"
            else -> "Period is ${-until} days late"
        }
    }

    val parts = mutableListOf<String>()
    val cycleDay = ChronoUnit.DAYS.between(last.start, today) + 1
    if (cycleDay >= 1) parts.add("Cycle day $cycleDay")
    if (current != null) {
        val expectedEnd = if (current.end.isAfter(today)) current.end
        else current.start.plusDays((fc.periodLength - 1).toLong())
        if (!expectedEnd.isBefore(today)) parts.add("Expected to end ${expectedEnd.format(dfmt)}")
    } else if (fc.nextStart != null && fc.nextEnd != null && until >= 0L) {
        parts.add("Expected ${fc.nextStart.format(dfmt)} – ${fc.nextEnd.format(dfmt)}")
    }
    parts.add("Avg cycle ${fc.cycleLength} days")
    if (today in fc.ovulationDays) parts.add("Estimated ovulation day")
    else if (today in fc.fertileDays) parts.add("In fertile window")
    return Pair(head, parts.joinToString(" · "))
}
