package app.rewake

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

object Fmt {
    private val dayShortEs = listOf("lun", "mar", "mié", "jue", "vie", "sáb", "dom")
    private val dayShortEn = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    val dayLetters: List<String> get() = if (I18n.spanish) listOf("L", "M", "X", "J", "V", "S", "D") else listOf("M", "T", "W", "T", "F", "S", "S")

    fun time(h: Int, m: Int, use24h: Boolean): String =
        if (use24h) "%02d:%02d".format(h, m) else "%d:%02d".format(if (h % 12 == 0) 12 else h % 12, m)

    fun ampm(h: Int) = if (I18n.spanish) (if (h < 12) "a. m." else "p. m.") else (if (h < 12) "AM" else "PM")

    fun time(t: LocalTime, use24h: Boolean) = time(t.hour, t.minute, use24h)

    fun time(ms: Long, use24h: Boolean): String {
        val t = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalTime()
        return time(t.hour, t.minute, use24h) + if (use24h) "" else " " + ampm(t.hour)
    }

    fun repeat(days: Int): String = when (days) {
        0 -> ""
        0b1111111 -> tr("every day", "todos los días")
        0b0011111 -> tr("weekdays", "entre semana")
        0b1100000 -> tr("weekends", "fines de semana")
        else -> (0..6).filter { days and (1 shl it) != 0 }
            .joinToString(", ") { if (I18n.spanish) dayShortEs[it] else dayShortEn[it] }
    }

    fun alarmSubtitle(a: Alarm): String {
        val r = repeat(a.days).ifEmpty { if (a.date.isNotBlank()) runCatching { dayLabel(java.time.LocalDate.parse(a.date)) }.getOrDefault(a.date) else "" }
        return if (r.isEmpty()) a.label else "${a.label}, $r"
    }

    fun cap(s: String) = s.replaceFirstChar { it.titlecase(I18n.locale) }

    fun longDate(d: LocalDate): String = cap(d.format(DateTimeFormatter.ofPattern(
        if (I18n.spanish) "EEEE, d 'de' MMMM" else "EEEE, MMMM d", I18n.locale)))

    fun shortDate(d: LocalDate): String = cap(d.format(DateTimeFormatter.ofPattern(
        if (I18n.spanish) "EEE d MMM" else "EEE, MMM d", I18n.locale)).replace(".", ""))

    fun dayLabel(d: LocalDate, today: LocalDate = LocalDate.now()): String = when (ChronoUnit.DAYS.between(today, d)) {
        0L -> tr("Today", "Hoy")
        1L -> tr("Tomorrow", "Mañana")
        -1L -> tr("Yesterday", "Ayer")
        in 2L..6L -> cap(d.format(DateTimeFormatter.ofPattern("EEEE", I18n.locale)))
        else -> shortDate(d)
    }

    fun shortDay(d: LocalDate, today: LocalDate = LocalDate.now()): String =
        if (d == today) tr("Today", "Hoy") else cap(d.format(DateTimeFormatter.ofPattern("EEE", I18n.locale)).replace(".", ""))

    /** "tomorrow at 07:30 · in 8 h 12 min" */
    fun nextAlarm(t: ZonedDateTime, use24h: Boolean, now: ZonedDateTime = ZonedDateTime.now()): String {
        val day = dayLabel(t.toLocalDate(), now.toLocalDate()).let { if (I18n.spanish) it.lowercase(I18n.locale) else it }
        val mins = ChronoUnit.MINUTES.between(now, t) + 1
        val h = mins / 60
        val m = mins % 60
        val inTxt = when {
            h >= 24 -> ""
            h > 0 -> tr(" · in $h h $m min", " · en $h h $m min")
            else -> tr(" · in $m min", " · en $m min")
        }
        val at = time(t.hour, t.minute, use24h) + if (use24h) "" else " " + ampm(t.hour)
        return tr("$day at $at$inTxt", "$day a las $at$inTxt")
    }

    fun eventWhen(e: CalEvent, use24h: Boolean): String =
        if (e.allDay) tr("All day", "Todo el día")
        else if (e.end > e.start) "${time(e.start, use24h)} – ${time(e.end, use24h)}"
        else time(e.start, use24h)

    fun localDate(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()

    fun deg(v: Double) = "${Math.round(v)}°"

    /** 1:05:09 / 5:09 style countdown. */
    fun clock(ms: Long): String {
        val s = (ms + 999) / 1000
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
    }

    /** Stopwatch 03:07,42 */
    fun stopwatch(ms: Long): String {
        val cs = ms / 10
        val s = cs / 100
        val sep = if (I18n.spanish) "," else "."
        return if (s >= 3600) "%d:%02d:%02d%s%02d".format(s / 3600, s / 60 % 60, s % 60, sep, cs % 100)
        else "%02d:%02d%s%02d".format(s / 60, s % 60, sep, cs % 100)
    }

    /** "10 min", "1 h 20 min", "45 s" */
    fun duration(ms: Long): String {
        val s = ms / 1000
        val h = s / 3600; val m = s / 60 % 60; val sec = s % 60
        return listOfNotNull(if (h > 0) "$h h" else null, if (m > 0) "$m min" else null, if (sec > 0 && h == 0L) "$sec s" else null)
            .joinToString(" ").ifEmpty { "0 s" }
    }
}

object Night {
    private fun parse(s: String): LocalTime = runCatching { LocalTime.parse(if (s.length == 4) "0$s" else s) }.getOrDefault(LocalTime.MIDNIGHT)

    fun isNight(t: LocalTime, s: Settings): Boolean {
        val a = parse(s.nightStart)
        val b = parse(s.nightEnd)
        if (a == b) return false
        return if (a < b) t >= a && t < b else t >= a || t < b
    }
}

/** WMO weather codes from Open-Meteo. */
object Wmo {
    enum class Kind { CLEAR, PARTLY, CLOUDY, FOG, DRIZZLE, RAIN, SNOW, STORM }

    fun kind(code: Int): Kind = when (code) {
        0 -> Kind.CLEAR
        1, 2 -> Kind.PARTLY
        3 -> Kind.CLOUDY
        45, 48 -> Kind.FOG
        in 51..57 -> Kind.DRIZZLE
        in 61..67, in 80..82 -> Kind.RAIN
        in 71..77, 85, 86 -> Kind.SNOW
        in 95..99 -> Kind.STORM
        else -> Kind.CLOUDY
    }

    fun text(code: Int): String = when (code) {
        0 -> tr("Clear", "Despejado")
        1 -> tr("Mostly clear", "Mayormente despejado")
        2 -> tr("Partly cloudy", "Parcialmente nublado")
        3 -> tr("Cloudy", "Nublado")
        45, 48 -> tr("Fog", "Niebla")
        51, 53, 55 -> tr("Drizzle", "Llovizna")
        56, 57 -> tr("Freezing drizzle", "Llovizna helada")
        61 -> tr("Light rain", "Lluvia débil")
        63 -> tr("Rain", "Lluvia")
        65 -> tr("Heavy rain", "Lluvia intensa")
        66, 67 -> tr("Freezing rain", "Lluvia helada")
        71 -> tr("Light snow", "Nieve débil")
        73 -> tr("Snow", "Nieve")
        75 -> tr("Heavy snow", "Nevada intensa")
        77 -> tr("Snow grains", "Granizo fino")
        80 -> tr("Showers", "Chubascos")
        81 -> tr("Heavy showers", "Chubascos fuertes")
        82 -> tr("Violent showers", "Chubascos torrenciales")
        85, 86 -> tr("Snow showers", "Chubascos de nieve")
        95 -> tr("Thunderstorm", "Tormenta")
        96, 99 -> tr("Thunderstorm with hail", "Tormenta con granizo")
        else -> "—"
    }
}
