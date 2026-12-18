package app.rewake

import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/** Minimal ICS parser (VEVENT + basic RRULE) for the agenda. */
object Ics {
    private class Prop(val params: Map<String, String>, val value: String)
    private class Raw(val props: Map<String, Prop>, val exdates: List<Prop>)

    private val dtFmt = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")

    private fun unfold(txt: String): List<String> {
        val out = ArrayList<String>()
        for (line in txt.replace("\r\n", "\n").replace('\r', '\n').split('\n')) {
            if ((line.startsWith(" ") || line.startsWith("\t")) && out.isNotEmpty()) {
                out[out.size - 1] = out.last() + line.substring(1)
            } else out += line
        }
        return out
    }

    private fun unescape(s: String) = s.replace("\\n", "\n").replace("\\N", "\n")
        .replace("\\,", ",").replace("\\;", ";").replace("\\\\", "\\")

    private fun parseLine(l: String): Pair<String, Prop>? {
        var inQ = false
        var colon = -1
        for (i in l.indices) {
            val ch = l[i]
            if (ch == '"') inQ = !inQ
            else if (ch == ':' && !inQ) { colon = i; break }
        }
        if (colon < 0) return null
        val head = l.substring(0, colon).split(';')
        val params = head.drop(1).mapNotNull {
            val eq = it.indexOf('=')
            if (eq > 0) it.substring(0, eq).uppercase() to it.substring(eq + 1).trim('"') else null
        }.toMap()
        return head[0].uppercase() to Prop(params, l.substring(colon + 1))
    }

    /** Returns (start, isAllDay). */
    private fun parseDt(p: Prop, zone: ZoneId): Pair<ZonedDateTime, Boolean>? = runCatching {
        val v = p.value.trim()
        if (p.params["VALUE"] == "DATE" || v.length == 8) {
            LocalDate.parse(v.take(8), DateTimeFormatter.BASIC_ISO_DATE).atStartOfDay(zone) to true
        } else {
            val ldt = LocalDateTime.parse(v.removeSuffix("Z").take(15), dtFmt)
            val z = when {
                v.endsWith("Z") -> ZoneOffset.UTC
                p.params["TZID"] != null -> runCatching { ZoneId.of(p.params["TZID"]) }.getOrDefault(zone)
                else -> zone
            }
            ldt.atZone(z).withZoneSameInstant(zone) to false
        }
    }.getOrNull()

    fun parse(txt: String, winStart: Long, winEnd: Long, zone: ZoneId = ZoneId.systemDefault()): List<CalEvent> {
        val raws = ArrayList<Raw>()
        var depth = 0
        var cur: MutableMap<String, Prop>? = null
        var ex: MutableList<Prop>? = null
        for (l in unfold(txt)) {
            when {
                l == "BEGIN:VEVENT" -> { cur = HashMap(); ex = ArrayList(); depth = 0 }
                l == "END:VEVENT" -> { cur?.let { raws += Raw(it, ex!!) }; cur = null }
                cur == null -> {}
                l.startsWith("BEGIN:") -> depth++
                l.startsWith("END:") -> depth--
                depth > 0 -> {}
                else -> parseLine(l)?.let { (k, p) ->
                    if (k == "EXDATE") ex!!.add(p) else if (!cur!!.containsKey(k)) cur!![k] = p
                }
            }
        }

        // modified instances (RECURRENCE-ID) -> excluded from the series
        val overrides = HashSet<String>()
        for (r in raws) {
            val rid = r.props["RECURRENCE-ID"] ?: continue
            val uid = r.props["UID"]?.value ?: continue
            parseDt(rid, zone)?.let { overrides += uid + "@" + it.first.toInstant().toEpochMilli() }
        }

        val out = ArrayList<CalEvent>()
        for (r in raws) {
            val p = r.props
            if (p["STATUS"]?.value?.uppercase() == "CANCELLED") continue
            val (start, allDay) = p["DTSTART"]?.let { parseDt(it, zone) } ?: continue
            val endExplicit = p["DTEND"]?.let { parseDt(it, zone)?.first }
            val dur: Duration = when {
                endExplicit != null -> Duration.between(start, endExplicit)
                p["DURATION"] != null -> runCatching { Duration.parse(p["DURATION"]!!.value.replace("W", "D")) }.getOrDefault(Duration.ofHours(1))
                allDay -> Duration.ofDays(1)
                else -> Duration.ZERO
            }
            val title = unescape(p["SUMMARY"]?.value ?: tr("(Untitled)", "(Sin título)"))
            val loc = unescape(p["LOCATION"]?.value ?: "")
            val uid = p["UID"]?.value ?: ""
            val exSet = r.exdates.flatMap { e -> e.value.split(',').mapNotNull { v -> parseDt(Prop(e.params, v), zone)?.first?.toInstant()?.toEpochMilli() } }.toHashSet()
            val rrule = p["RRULE"]?.value
            val starts = if (rrule == null || p["RECURRENCE-ID"] != null) listOf(start) else expand(rrule, start, winEnd, zone)
            for (s in starts) {
                val sMs = s.toInstant().toEpochMilli()
                if (rrule != null && p["RECURRENCE-ID"] == null && (sMs in exSet || (uid + "@" + sMs) in overrides)) continue
                val eMs = s.plus(dur).toInstant().toEpochMilli()
                if (eMs < winStart || sMs > winEnd) continue
                out += CalEvent(title, sMs, maxOf(eMs, sMs), allDay, loc, false)
            }
        }
        return out.sortedBy { it.start }
    }

    private fun expand(rule: String, start: ZonedDateTime, winEnd: Long, zone: ZoneId): List<ZonedDateTime> {
        val m = rule.split(';').mapNotNull { val eq = it.indexOf('='); if (eq > 0) it.substring(0, eq).uppercase() to it.substring(eq + 1) else null }.toMap()
        val freq = m["FREQ"] ?: return listOf(start)
        val interval = m["INTERVAL"]?.toIntOrNull()?.coerceAtLeast(1) ?: 1
        val count = m["COUNT"]?.toIntOrNull() ?: Int.MAX_VALUE
        val until = m["UNTIL"]?.let { u -> parseDt(Prop(emptyMap(), u), zone)?.first?.toInstant()?.toEpochMilli() } ?: Long.MAX_VALUE
        val limit = minOf(until, winEnd)
        val byDay = m["BYDAY"]?.split(',')?.mapNotNull { d ->
            when (d.takeLast(2).uppercase()) {
                "MO" -> DayOfWeek.MONDAY; "TU" -> DayOfWeek.TUESDAY; "WE" -> DayOfWeek.WEDNESDAY
                "TH" -> DayOfWeek.THURSDAY; "FR" -> DayOfWeek.FRIDAY; "SA" -> DayOfWeek.SATURDAY
                "SU" -> DayOfWeek.SUNDAY; else -> null
            }
        }?.sorted().orEmpty()

        val out = ArrayList<ZonedDateTime>()
        var n = 0
        var guard = 0
        if (freq == "WEEKLY" && byDay.isNotEmpty()) {
            val weekStart = start.minusDays((start.dayOfWeek.value - 1).toLong())
            var w = 0L
            while (guard++ < 5000) {
                val base = weekStart.plusWeeks(w)
                if (base.toInstant().toEpochMilli() > limit) break
                for (d in byDay) {
                    val occ = base.plusDays((d.value - 1).toLong())
                    if (occ.isBefore(start)) continue
                    if (occ.toInstant().toEpochMilli() > limit || n >= count) return out
                    out += occ; n++
                }
                w += interval
            }
        } else {
            var i = 0L
            while (guard++ < 20000 && n < count) {
                val occ = when (freq) {
                    "DAILY" -> start.plusDays(i * interval)
                    "WEEKLY" -> start.plusWeeks(i * interval)
                    "MONTHLY" -> start.plusMonths(i * interval)
                    "YEARLY" -> start.plusYears(i * interval)
                    else -> return listOf(start)
                }
                if (occ.toInstant().toEpochMilli() > limit) break
                out += occ; n++; i++
            }
        }
        return out
    }
}
