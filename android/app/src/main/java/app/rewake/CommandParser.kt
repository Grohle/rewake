package app.rewake

import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters

/**
 * Deterministic voice-command parser (Spanish + English). Resolves the common commands instantly
 * (alarms, timers, stopwatch, reminders, snooze/stop, time, weather) without touching the LLM.
 * Returns null when it isn't sure -> the local LLM (or the cloud assistant) takes over.
 */
object CommandParser {

    /** One tool call, same names/args as [Tools]. */
    data class Action(val tool: String, val args: JSONObject)
    /**
     * ask: a missing piece to ask for ("alarm_time", "timer_duration", "reminder_title"); [actions] then holds
     * the partial action to complete with the answer. widget: a read-only card to show ("weather", "weather_tomorrow").
     */
    data class Result(val actions: List<Action>, val reply: String? = null, val ask: String? = null, val widget: String? = null)

    // ---------------------------------------------------------------- normalisation

    /** The words of [plain] (accent-free) as the user wrote them in [raw] ("el te" -> "té"), if found. */
    private fun accented(raw: String, plain: String): String {
        val i = strip(raw).lastIndexOf(plain)
        return if (i >= 0 && strip(raw).length == raw.length) raw.substring(i, i + plain.length) else plain
    }

    private fun strip(s: String): String =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

    private val esUnits = mapOf(
        "cero" to 0, "un" to 1, "uno" to 1, "una" to 1, "dos" to 2, "tres" to 3, "cuatro" to 4, "cinco" to 5, "seis" to 6,
        "siete" to 7, "ocho" to 8, "nueve" to 9, "diez" to 10, "once" to 11, "doce" to 12, "trece" to 13, "catorce" to 14,
        "quince" to 15, "dieciseis" to 16, "diecisiete" to 17, "dieciocho" to 18, "diecinueve" to 19, "veinte" to 20,
        "veintiun" to 21, "veintiuno" to 21, "veintiuna" to 21, "veintidos" to 22, "veintitres" to 23, "veinticuatro" to 24,
        "veinticinco" to 25, "veintiseis" to 26, "veintisiete" to 27, "veintiocho" to 28, "veintinueve" to 29,
        "treinta" to 30, "cuarenta" to 40, "cincuenta" to 50, "sesenta" to 60, "noventa" to 90, "cien" to 100,
    )
    private val enUnits = mapOf(
        "zero" to 0, "oh" to 0, "a" to 1, "an" to 1, "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6,
        "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10, "eleven" to 11, "twelve" to 12, "thirteen" to 13,
        "fourteen" to 14, "fifteen" to 15, "sixteen" to 16, "seventeen" to 17, "eighteen" to 18, "nineteen" to 19,
        "twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50, "sixty" to 60, "ninety" to 90, "hundred" to 100,
    )

    /** Lowercase, no accents, number words -> digits ("siete y veinte" -> "7 y 20", "twenty five" -> "25"). */
    fun normalize(text: String): String {
        val words = strip(text).replace(Regex("[¿?¡!,.;]"), " ").replace(":", " : ").split(Regex("\\s+")).filter { it.isNotEmpty() }
        val out = ArrayList<String>()
        var i = 0
        while (i < words.size) {
            val w = words[i]
            val es = esUnits[w]
            val en = enUnits[w]
            when {
                // "treinta y cinco"
                es != null && es >= 30 && es % 10 == 0 && i + 2 < words.size && words[i + 1] == "y" && (esUnits[words[i + 2]] ?: 99) in 1..9 -> {
                    out += (es + esUnits[words[i + 2]]!!).toString(); i += 3
                }
                // "twenty five"
                en != null && en >= 20 && en % 10 == 0 && i + 1 < words.size && (enUnits[words[i + 1]] ?: 99) in 1..9 && words[i + 1] !in listOf("a", "an") -> {
                    out += (en + enUnits[words[i + 1]]!!).toString(); i += 2
                }
                // keep the articles "un/una/a/an" as words when not followed by a unit (handled by duration parsing)
                es != null && w !in listOf("un", "una") -> { out += es.toString(); i++ }
                en != null && w !in listOf("a", "an", "oh") -> { out += en.toString(); i++ }
                else -> { out += w; i++ }
            }
        }
        return out.joinToString(" ").replace(Regex("(\\d+) : (\\d+)"), "$1:$2")
    }

    // ---------------------------------------------------------------- pieces

    private val numRe = "(\\d{1,2})"

    /** Duration in ms from text like "10 minutos", "una hora y media", "1 h 20 min", "half an hour", "90 seconds". */
    fun duration(t: String): Long? {
        var ms = 0L
        var found = false
        Regex("(\\d+|un|una|an?|media|medio|half an?|un cuarto de|a quarter of an?) ?(horas?|hours?|hrs?|h|minutos?|minutes?|mins?|m|segundos?|segs?|seconds?|secs?|s)\\b").findAll(t).forEach { m ->
            val q = when (val n = m.groupValues[1]) {
                "un", "una", "a", "an" -> 1.0
                "media", "medio", "half a", "half an" -> 0.5
                "un cuarto de", "a quarter of a", "a quarter of an" -> 0.25
                else -> n.toDoubleOrNull() ?: return@forEach
            }
            val unit = m.groupValues[2]
            ms += (q * when {
                unit.startsWith("h") -> 3_600_000.0
                unit.startsWith("m") -> 60_000.0
                else -> 1_000.0
            }).toLong()
            found = true
        }
        if (Regex("(hora|hour) y media|and a half").containsMatchIn(t)) { ms += 30 * 60_000L; found = true }
        if (Regex("media hora|half an hour").containsMatchIn(t) && !found) { ms = 30 * 60_000L; found = true }
        return if (found && ms > 0) ms else null
    }

    /** Clock time: "a las 7 y media de la tarde", "7:30", "at half past 7 pm", "mediodia", "noon". */
    fun clockTime(t: String): LocalTime? {
        if (Regex("\\b(mediodia|noon)\\b").containsMatchIn(t)) return LocalTime.NOON
        if (Regex("\\b(medianoche|midnight)\\b").containsMatchIn(t)) return LocalTime.MIDNIGHT
        var h: Int; var m = 0
        // English "half past 7", "quarter past/to 7", "20 past 7", "10 to 8"
        Regex("\\b(half|quarter|\\d{1,2}) (past|to) $numRe\\b").find(t)?.let { r ->
            val base = r.groupValues[3].toInt()
            val mins = when (r.groupValues[1]) { "half" -> 30; "quarter" -> 15; else -> r.groupValues[1].toInt() }
            return adjust(if (r.groupValues[2] == "past") base else (base + 23) % 24, if (r.groupValues[2] == "past") mins else 60 - mins, t)
        }
        val r = Regex("(?:a las|a la|para las|at|for|las|la)? ?\\b$numRe(?::(\\d{2})| y (media|cuarto|\\d{1,2})| menos (cuarto|\\d{1,2})| (\\d{2})\\b)?").find(
            t.substringAfter(" a las ", t.substringAfter(" at ", t)))
            ?: return null
        h = r.groupValues[1].toInt()
        when {
            r.groupValues[2].isNotEmpty() -> m = r.groupValues[2].toInt()
            r.groupValues[3].isNotEmpty() -> m = when (r.groupValues[3]) { "media" -> 30; "cuarto" -> 15; else -> r.groupValues[3].toInt() }
            r.groupValues[4].isNotEmpty() -> { h = (h + 23) % 24; m = 60 - (if (r.groupValues[4] == "cuarto") 15 else r.groupValues[4].toInt()) }
            r.groupValues[5].isNotEmpty() -> m = r.groupValues[5].toInt()
        }
        if (h > 23 || m > 59) return null
        return adjust(h, m, t)
    }

    private fun adjust(h0: Int, m: Int, t: String): LocalTime {
        var h = h0
        val pm = Regex("\\b(de la tarde|de la noche|por la tarde|por la noche|esta tarde|esta noche|pm|p m|in the evening|in the afternoon|tonight)\\b").containsMatchIn(t)
        val am = Regex("\\b(de la manana|de la madrugada|am|a m|in the morning)\\b").containsMatchIn(t)
        if (pm && h in 1..11) h += 12
        if (am && h == 12) h = 0
        return LocalTime.of(h % 24, m % 60)
    }

    private val dayWords = listOf(
        DayOfWeek.MONDAY to listOf("lunes", "monday"), DayOfWeek.TUESDAY to listOf("martes", "tuesday"),
        DayOfWeek.WEDNESDAY to listOf("miercoles", "wednesday"), DayOfWeek.THURSDAY to listOf("jueves", "thursday"),
        DayOfWeek.FRIDAY to listOf("viernes", "friday"), DayOfWeek.SATURDAY to listOf("sabado", "saturday", "sabados"),
        DayOfWeek.SUNDAY to listOf("domingo", "sunday", "domingos"),
    )

    /** Repeat mask: "todos los dias", "entre semana", "los lunes y miercoles", "weekdays", "every monday". */
    fun repeatMask(t: String): Int {
        if (Regex("todos los dias|cada dia|every ?day|daily").containsMatchIn(t)) return 0b1111111
        var mask = 0
        if (Regex("entre semana|laborables|de lunes a viernes|weekdays|monday to friday").containsMatchIn(t)) mask = mask or 0b0011111
        if (Regex("fines? de semana|weekends?").containsMatchIn(t)) mask = mask or 0b1100000
        if (Regex("\\b(los|cada|todos los|every|on) (lunes|martes|miercoles|jueves|viernes|sabados?|domingos?|mondays?|tuesdays?|wednesdays?|thursdays?|fridays?|saturdays?|sundays?)").containsMatchIn(t) &&
            Regex("\\b(los|cada|todos los|every)\\b|days\\b|s\\b").containsMatchIn(t)) {
            dayWords.forEach { (d, ws) -> if (ws.any { Regex("\\b${it}s?\\b").containsMatchIn(t) }) mask = mask or (1 shl (d.value - 1)) }
        }
        return mask
    }

    /** Target date for one-off things: hoy / mañana / pasado mañana / el lunes / tomorrow / on friday. */
    fun date(t: String, today: LocalDate = LocalDate.now()): LocalDate? {
        if (Regex("pasado manana|day after tomorrow").containsMatchIn(t)) return today.plusDays(2)
        // "mañana" as a day (not "de la mañana")
        if (Regex("(^|\\s)manana\\b").containsMatchIn(t.replace("de la manana", "")) || Regex("\\btomorrow\\b").containsMatchIn(t)) return today.plusDays(1)
        if (Regex("\\b(hoy|today|tonight|esta noche|esta tarde)\\b").containsMatchIn(t)) return today
        dayWords.forEach { (d, ws) ->
            if (ws.any { Regex("\\b(el|este|on|next|this|el proximo) $it\\b").containsMatchIn(t) }) return today.with(TemporalAdjusters.next(d))
        }
        return null
    }

    // ---------------------------------------------------------------- intents

    private fun a(tool: String, vararg kv: Pair<String, Any?>) =
        Action(tool, JSONObject().apply { kv.forEach { (k, v) -> if (v != null) put(k, v) } })

    private fun hhmm(t: LocalTime) = "%02d:%02d".format(t.hour, t.minute)

    fun parse(raw: String, ringing: Boolean = Store.s.ringing != null): Result? {
        val t = " " + normalize(raw) + " "
        val now = LocalDateTime.now()

        // ---- while an alarm is ringing
        if (ringing) {
            if (Regex("pospon|posponer|5 minutos mas|un rato mas|snooze|later|mas tarde").containsMatchIn(t)) {
                return Result(listOf(a("snooze_alarm", "minutes" to duration(t)?.let { (it / 60_000).toInt() })))
            }
            val words = t.trim().split(' ').size
            if (Regex("\\b(apaga|detente|deten|stop|off|ya estoy despierto|i'?m up)\\b").containsMatchIn(t) ||
                (Regex("\\b(para|parar)\\b").containsMatchIn(t) && (words <= 4 || Regex("alarma|alarm|temporizador|timer").containsMatchIn(t)))) {
                return Result(listOf(a("stop_alarm")))
            }
        } else if (t.trim().split(' ').size <= 4 &&
            Regex("\\b(para|parar|deten|detente|stop)\\b").containsMatchIn(t) && Regex("\\balarma\\b|\\balarm\\b").containsMatchIn(t)) {
            return Result(emptyList(), tr("No alarm is ringing.", "No está sonando ninguna alarma."))
        }

        // ---- stopwatch
        if (Regex("cronometro|stopwatch").containsMatchIn(t)) {
            val act = when {
                Regex("reinici|resetea|pon a cero|reset|clear").containsMatchIn(t) -> "reset"
                Regex("\\b(para|pausa|deten|detener|stop|pause)\\b").containsMatchIn(t) -> "stop"
                Regex("vuelta|lap").containsMatchIn(t) -> "lap"
                else -> "start"
            }
            return Result(listOf(a("stopwatch", "action" to act)))
        }

        // ---- timers
        val timerWord = Regex("temporizador|cuenta atras|timer|countdown").containsMatchIn(t)
        // "para el temporizador" = stop it, but "temporizador de 10 min para la pasta" = start one
        if (timerWord && duration(t) == null && (Regex("\\b(cancela|quita|elimina|borra|cancel|delete|remove)\\b").containsMatchIn(t) ||
                Regex("\\b(para|deten|stop|apaga)\\s+(el |los |the |all |todos los )?(temporizador|timer|cuenta atras)").containsMatchIn(t))) {
            return Result(listOf(a("cancel_timer")))
        }
        if (timerWord || Regex("avisame en|avisame dentro de|alert me in").containsMatchIn(t)) {
            val d = duration(t) ?: return if (Regex("\\b(pon|ponme|crea|inicia|empieza|arranca|activa|set|start|create)\\b").containsMatchIn(t) && timerWord)
                Result(listOf(a("start_timer")), tr("How long should the timer be?", "¿De cuánto tiempo pongo el temporizador?"), ask = "timer_duration") else null
            val label = Regex("(?:para|for) (?:el |la |los |las |the )?([a-z ]{2,30})$").find(t.trim())?.groupValues?.get(1)
                ?.takeIf { duration(it) == null && clockTime(it) == null }
            return Result(listOf(a("start_timer", "seconds" to d / 1000, "label" to label?.trim()?.let { accented(raw, it) }?.replaceFirstChar { it.uppercase() })))
        }

        // ---- reminders
        if (Regex("^(?:recuerdame|recordarme|pon(?:me)? un recordatorio|crea un recordatorio|remind me|set a reminder|create a reminder)(?: algo)?$").matches(t.trim())) {
            return Result(listOf(a("create_reminder")), tr("What should I remind you about?", "¿Qué quieres que te recuerde?"), ask = "reminder_title")
        }
        Regex("(?:recuerdame|recordarme|acordarme|me acuerde|remind me|recordatorio)(?: que| de| to| para)? (.+)").find(t.trim())?.let { m ->
            var body = " " + m.groupValues[1] + " "
            val rel = Regex("\\b(?:en|dentro de|in) (.{1,40}?)(?= |$)").find(body)?.let { duration(it.groupValues[1] + " " + body.substringAfter(it.groupValues[1]).take(20)) }
            // time/date may come before "recuérdame" ("el sábado por la tarde a las 6 recuérdame…")
            val time = clockTime(body) ?: clockTime(t)
            val day = date(body) ?: date(t)
            var due = ""
            when {
                rel != null && Regex("\\b(en|dentro de|in) [0-9a-z ]*(min|hora|hour|seg|sec)").containsMatchIn(body) -> {
                    val at = now.plusSeconds(rel / 1000); due = "%s".format(at.toString().take(16))
                }
                time != null -> due = (day ?: if (time.isBefore(now.toLocalTime())) now.toLocalDate().plusDays(1) else now.toLocalDate()).toString() + "T" + hhmm(time)
                day != null -> due = day.toString()
            }
            // clean the title
            body = body.replace(Regex("\\b(?:en|dentro de|in) [0-9a-z ]*?(?:minutos?|horas?|hours?|minutes?|segundos?|seconds?)\\b"), " ")
                .replace(Regex("\\b(?:a las|a la|at|para las) \\d{1,2}(?::\\d{2})?(?: y (?:media|cuarto|\\d+)| menos (?:cuarto|\\d+))?(?: (?:de|por) la (?:manana|tarde|noche|madrugada))?(?: ?[ap] ?m)?"), " ")
                .replace(Regex("\\b(?:de|por) la (?:manana|tarde|noche|madrugada)\\b|\\b(?:in the )?(?:morning|afternoon|evening)\\b"), " ")
                .replace(Regex("\\b(pasado manana|manana|hoy|tomorrow|today|esta noche|tonight|el (lunes|martes|miercoles|jueves|viernes|sabado|domingo)|on (monday|tuesday|wednesday|thursday|friday|saturday|sunday))\\b"), " ")
                .replace(Regex("\\s+"), " ").trim()
                .replace(Regex("^(?:to|que|de|para|about|that) "), "")
            if (body.isBlank()) return null
            val title = raw.trim().let { orig ->
                // prefer the user's original casing/accents: find the cleaned phrase as whole words
                val plain = strip(orig)
                val idx = Regex("\\b" + Regex.escape(body) + "\\b").find(plain)?.range?.first
                    ?: Regex("\\b" + Regex.escape(body.split(' ').first()) + "\\b").findAll(plain).lastOrNull()?.range?.first ?: -1
                if (idx >= 0) orig.substring(idx).take(body.length + 10).trim().trimEnd('.', '?', '!') else body
            }.let { cleanTitle(it, body) }
            return Result(listOf(a("create_reminder",
                "title" to title.replaceFirstChar { it.uppercase() },
                "date" to due.take(10).ifEmpty { null }, "time" to (if (due.length > 10) due.substring(11, 16) else null))))
        }

        // ---- alarms: turn off / delete
        val alarmWord = Regex("\\balarmas?\\b|\\balarms?\\b|despertador").containsMatchIn(t)
        if (alarmWord && Regex("\\b(quita|quitame|desactiva|apaga|cancela|elimina|borra|turn off|disable|cancel|delete|remove)\\b").containsMatchIn(t)) {
            val time = clockTime(t)
            val del = Regex("elimina|borra|delete|remove").containsMatchIn(t)
            val all = Regex("todas|all").containsMatchIn(t)
            // an alarm named in the request ("delete the gym alarm") wins over "the next one"
            val named = Store.s.alarms.filter { al ->
                strip(al.label).split(' ').any { w -> w.length > 2 && w !in listOf("alarma", "alarm") && Regex("\\b" + Regex.escape(w) + "\\b").containsMatchIn(t) }
            }
            val targets = if (named.isNotEmpty() && !all && time == null) named else Store.s.alarms.filter { al ->
                when {
                    all -> true
                    time != null -> al.hour == time.hour && al.minute == time.minute || (al.hour % 12 == time.hour % 12 && al.minute == time.minute)
                    else -> AlarmScheduler.nextOverall(Store.s.alarms)?.first?.id == al.id
                }
            }
            if (targets.isEmpty()) return Result(emptyList(), tr("I couldn't find that alarm.", "No encuentro esa alarma."))
            return Result(targets.map { if (del) a("delete_alarm", "id" to it.id) else a("update_alarm", "id" to it.id, "enabled" to false) })
        }

        // ---- alarms: set
        if (Regex("despiertame|despierta ?(me|mi)\\b|levantame|levanta ?me\\b|wake me|\\b(pon|ponme|crea|programa|anade|configura|activa|set|create|add)\\b.*\\balarma|alarm (for|at)|\\balarma (a|para) las").containsMatchIn(t)) {
            val rel = if (Regex("\\b(en|dentro de|in) \\d").containsMatchIn(t)) duration(t) else null
            val days = repeatMask(t)
            val time = rel?.let { now.plusSeconds(it / 1000).toLocalTime() } ?: clockTime(t)
                ?: return if (t.trim().split(' ').size <= 6) Result(listOf(a("create_alarm",
                    "date" to (if (days == 0) date(t)?.toString() else null),
                    "days" to if (days != 0) JSONArray((0..6).filter { days and (1 shl it) != 0 }.map { listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")[it] }) else null)),
                    tr("What time should I set it for?", "¿A qué hora la pongo?"), ask = "alarm_time") else null
            val label = Regex("(?:para|llamada|called|named|for) (?:el |la |the )?([a-z]{3,20}(?: [a-z]{3,20})?)\\s*$").find(t.trim())?.groupValues?.get(1)
                ?.takeIf { clockTime(it) == null && repeatMask(it) == 0 && date(it) == null && !Regex("manana|tarde|noche|morning|evening").containsMatchIn(it) }
            val day = if (days == 0 && rel == null) date(t) else null
            return Result(listOf(a("create_alarm", "time" to hhmm(time),
                "label" to label?.replaceFirstChar { it.uppercase() },
                "date" to day?.toString(),
                "days" to if (days != 0) JSONArray((0..6).filter { days and (1 shl it) != 0 }.map { listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")[it] }) else null)))
        }

        // ---- questions answered locally
        if (Regex("que hora es|what time is it|what'?s the time").containsMatchIn(t)) {
            return Result(emptyList(), tr("It's ", "Son las ") + Fmt.time(now.hour, now.minute, Store.s.settings.use24h))
        }
        if (Regex("(proxima|siguiente) alarma|a que hora (suena|me despierto)|next alarm|when.*alarm").containsMatchIn(t)) {
            val n = AlarmScheduler.nextOverall(Store.s.alarms)
            return Result(emptyList(), n?.let { tr("Your next alarm: ", "Tu próxima alarma: ") + Fmt.nextAlarm(it.second, Store.s.settings.use24h) }
                ?: tr("You have no active alarms.", "No tienes alarmas activas."))
        }
        if (Regex("\\b(que tiempo|el tiempo|tiempo (hace|hara|va a hacer)|temperatura|llover|llovera|lluvia|frio|calor|paraguas|weather|temperature|rain|umbrella)\\b").containsMatchIn(t) &&
            !Regex("\\b(pon|ponme|crea|set)\\b").containsMatchIn(t)) {
            val st = Store.s
            val w = st.primaryWeather ?: return Result(emptyList(), tr("No weather data yet.", "Aún no tengo datos del tiempo."))
            val d = if (date(t) == LocalDate.now().plusDays(1)) w.daily.getOrNull(1) else w.daily.firstOrNull()
            val tomorrow = date(t) == LocalDate.now().plusDays(1)
            val txt = if (tomorrow && d != null) tr("Tomorrow in ${st.settings.primary.name}: ${Wmo.text(d.code).lowercase()}, ${Fmt.deg(d.min)} to ${Fmt.deg(d.max)}, ${d.pop}% chance of rain.",
                "Mañana en ${st.settings.primary.name}: ${Wmo.text(d.code).lowercase()}, de ${Fmt.deg(d.min)} a ${Fmt.deg(d.max)}, ${d.pop}% de lluvia.")
            else tr("Now in ${st.settings.primary.name}: ${Fmt.deg(w.temp)}, ${Wmo.text(w.code).lowercase()}." + (d?.let { " High ${Fmt.deg(it.max)}, low ${Fmt.deg(it.min)}." } ?: ""),
                "Ahora en ${st.settings.primary.name}: ${Fmt.deg(w.temp)}, ${Wmo.text(w.code).lowercase()}." + (d?.let { " Máxima ${Fmt.deg(it.max)}, mínima ${Fmt.deg(it.min)}." } ?: ""))
            return Result(emptyList(), txt, widget = if (tomorrow) "weather_tomorrow" else "weather")
        }
        return null
    }

    // ---------------------------------------------------------------- helpers for the hybrid pipeline

    private val connector = Regex("\\s*(?:,|;|\\by luego\\b|\\by despues\\b|\\bluego\\b|\\bdespues\\b|\\band then\\b|\\bthen\\b|\\by\\b|\\band\\b)\\s+(?=(?:pon|ponme|crea|para|parar|inicia|empieza|arranca|activa|desactiva|quita|cancela|apaga|recuerdame|despiertame|un temporizador|una alarma|el cronometro|otra alarma|set|start|stop|cancel|turn|remind|wake|a timer|an alarm|the stopwatch)\\b)")

    /** Splits compound commands ("alarma a las 7 y pon un temporizador de 5 min") into clauses. */
    fun split(raw: String): List<String> = normalize(raw).split(connector).map { it.trim() }.filter { it.isNotEmpty() }

    private val requestCue = Regex("\\b(pon|ponme|ponle|crea|creame|programa|programame|anade|anademe|apunta|apuntame|agenda|agendame|recuerda|recuerdame|recordarme|acordarme|avisa|avisame|despiertame|despierta ?me|despertarme|levantame|levantarme|quita|quitame|cancela|cancelame|borra|borrame|elimina|desactiva|activa|apaga|para|parar|inicia|empieza|arranca|cambia|cambiame|mueve|retrasa|adelanta|necesito|quiero|tengo que|me gustaria|puedes|podrias|haz|hazme|set|create|add|schedule|remind|wake|cancel|delete|remove|turn|start|stop|change|move|need|want|have to|can you|could you|please)\\b")

    /**
     * True when the clause asks to set/change/cancel something (worth asking the action model).
     * Plain conversation ("hola, ¿qué tal?", "no tengo sueño") returns false and gets a chat answer instead,
     * so the model is never forced to invent a task.
     */
    fun isRequest(clause: String): Boolean {
        val t = " " + normalize(clause) + " "
        return classify(clause).isNotEmpty() && requestCue.containsMatchIn(t)
    }

    /** "¿Qué tengo hoy/mañana?", "my agenda" → the day asked about, or null. */
    fun agendaDay(raw: String, today: LocalDate = LocalDate.now()): LocalDate? {
        val t = " " + normalize(raw) + " "
        if (!Regex("que tengo|tengo algo|que hay (en|para)|mi agenda|mis (citas|eventos|planes|recordatorios|tareas)|planes para|what do i have|what'?s on|my (agenda|schedule|day|plans|reminders)|anything (on|for)").containsMatchIn(t)) return null
        return date(t, today) ?: today
    }

    /** Action types a clause can be about (restricts the LLM's output schema). */
    fun classify(clause: String): Set<String> {
        val t = " " + normalize(clause) + " "
        val out = LinkedHashSet<String>()
        if (Regex("recuerd|recordatorio|acordarme|me acuerde|remind").containsMatchIn(t)) out += "remind"
        if (Regex("cronometro|stopwatch").containsMatchIn(t)) out += "stopwatch"
        if (Regex("temporizador|cuenta atras|timer|countdown").containsMatchIn(t)) out += if (Regex("cancel|quita|para|stop|borra").containsMatchIn(t)) "timer_cancel" else "timer"
        if (Regex("alarma|alarm|despiertame|despierta ?me|despertarme|levantame|levantarme|wake me|wake up").containsMatchIn(t)) out += if (Regex("quita|desactiva|apaga|cancel|turn off|disable").containsMatchIn(t)) "alarm_off" else "alarm"
        if (Regex("evento|cita|reunion|event|meeting|appointment").containsMatchIn(t)) out += "event"
        return out
    }

    private val timeExpr = Regex("\\b(?:a las|a la|para las|at) \\d{1,2}(?::\\d{2}| y (?:media|cuarto|\\d{1,2})| menos (?:cuarto|\\d{1,2}))?(?: de la (?:manana|tarde|noche|madrugada)| ?[ap] ?m)?")

    /** Rewrites relative dates and spoken times as ISO dates / HH:MM so a tiny LLM only has to copy them. */
    fun canonicalize(clause: String, today: LocalDate = LocalDate.now()): String {
        var t = " " + normalize(clause) + " "
        t = timeExpr.replace(t) { m -> clockTime(m.value)?.let { " a las " + hhmm(it) } ?: m.value }
        t = t.replace(Regex("\\bpasado manana\\b"), " el ${today.plusDays(2)} ")
            .replace(Regex("(?<!de la )\\bmanana\\b"), " el ${today.plusDays(1)} ")
            .replace(Regex("\\btomorrow\\b"), " on ${today.plusDays(1)} ")
            .replace(Regex("\\b(hoy|today)\\b"), " el $today ")
        dayWords.forEach { (d, ws) -> ws.forEach { w -> t = t.replace(Regex("\\b(el|this|on|next) $w\\b"), " el ${today.with(TemporalAdjusters.next(d))} ") } }
        return t.replace(Regex("\\s+"), " ").trim()
    }

    /**
     * Makes LLM output trustworthy: time, date and repeat always come from the (deterministic)
     * canonical text; the LLM only chooses the action type. Hallucinated titles are replaced.
     */
    fun repair(clause: String, actions: List<Action>, today: LocalDate = LocalDate.now()): List<Action> {
        val t = " " + normalize(clause) + " "
        val canon = canonicalize(clause, today)
        val times = Regex("\\b([0-2]\\d):([0-5]\\d)\\b").findAll(canon).map { it.value }.toList()
        val dates = Regex("\\b20\\d\\d-\\d\\d-\\d\\d\\b").findAll(canon).map { it.value }.toList()
        val mask = repeatMask(t)
        val dur = duration(t)
        val words = t.split(' ').filter { it.length > 2 }.toSet()
        fun plausible(title: String) = strip(title).split(' ').filter { it.length > 2 }.let { w -> w.isNotEmpty() && w.count { it in words } >= (w.size + 1) / 2 }
        return actions.map { a ->
            val g = JSONObject(a.args.toString())
            when (a.tool) {
                "create_alarm" -> {
                    if (times.size == 1) g.put("time", times[0])
                    if (mask != 0) g.put("days", JSONArray((0..6).filter { mask and (1 shl it) != 0 }.map { listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")[it] }))
                    else { g.remove("days"); if (dates.size == 1) g.put("date", dates[0]) }
                    // the model must never invent the time: without one in the text, ask for it
                    if (times.isEmpty() && dur == null) { g.remove("time"); g.put("_ask", "alarm_time") }
                    fun short(l: String) = l.isNotBlank() && l.split(' ').size <= 4 && !Regex("\\d").containsMatchIn(l)
                    if (g.has("label") && (!plausible(g.getString("label")) || !short(g.getString("label")))) g.remove("label")
                    if (!g.has("label")) heuristicTitle(clause).takeIf { short(it) }?.let { g.put("label", it) }
                }
                "create_reminder" -> {
                    if (times.size == 1) g.put("time", times[0])
                    if (dates.size == 1) g.put("date", dates[0])
                    if (!plausible(g.optString("title"))) g.put("title", heuristicTitle(clause).ifBlank { g.optString("title") })
                }
                "start_timer" -> if (dur != null) { g.remove("minutes"); g.remove("hours"); g.put("seconds", dur / 1000) }
            }
            Action(a.tool, g)
        }
    }

    /** Best-effort title: the clause minus command words and time/date expressions. */
    fun heuristicTitle(clause: String): String {
        var t = " " + strip(clause) + " "
        t = t.replace(Regex("\\b(?:a las|a la|at|para las) [0-9a-z ]*?(?:y media|y cuarto|menos cuarto|\\b(?:una|dos|tres|cuatro|cinco|seis|siete|ocho|nueve|diez|once|doce|\\d{1,2}))(?: de la (?:manana|tarde|noche))?(?: ?[ap] ?m)?\\b"), " ")
            .replace(Regex("\\b(?:el |este |on |next )?(?:pasado manana|manana|hoy|tomorrow|today|lunes|martes|miercoles|jueves|viernes|sabado|domingo|monday|tuesday|wednesday|thursday|friday|saturday|sunday)\\b"), " ")
            .replace(Regex("\\b(?:por la|de la) (?:manana|tarde|noche)\\b"), " ")
        val marker = Regex("\\b(?:acordarme de|recordarme|recuerdame|acuerde de|avisame para|para|remind me to|to)\\s+").findAll(t).lastOrNull()
        if (marker != null) t = t.substring(marker.range.last + 1)
        return t.replace(Regex("\\s+"), " ").trim().replaceFirstChar { it.uppercase() }.take(80)
    }

    private fun cleanTitle(candidate: String, normalized: String): String {
        val words = normalized.split(' ').size
        return candidate.split(Regex("\\s+")).take(words).joinToString(" ")
    }
}
