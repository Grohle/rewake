package app.rewake

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** Neutral schema -> converted to JSON Schema (MCP/OpenAI) or Gemini's format. */
sealed class P(val desc: String) {
    class Str(desc: String, val enum: List<String>? = null) : P(desc)
    class Int_(desc: String) : P(desc)
    class Bool(desc: String) : P(desc)
    class StrList(desc: String) : P(desc)
}

class Tool(
    val name: String,
    val description: String,
    val params: Map<String, P> = emptyMap(),
    val required: List<String> = emptyList(),
    val run: (Context, JSONObject) -> Any,
) {
    fun schema(gemini: Boolean): JSONObject {
        fun t(s: String) = if (gemini) s.uppercase() else s
        val props = JSONObject()
        params.forEach { (k, p) ->
            val o = JSONObject().put("description", p.desc)
            when (p) {
                is P.Str -> { o.put("type", t("string")); p.enum?.let { o.put("enum", JSONArray(it)) } }
                is P.Int_ -> o.put("type", t("integer"))
                is P.Bool -> o.put("type", t("boolean"))
                is P.StrList -> o.put("type", t("array")).put("items", JSONObject().put("type", t("string")))
            }
            props.put(k, o)
        }
        return JSONObject().put("type", t("object")).put("properties", props).apply {
            if (required.isNotEmpty()) put("required", JSONArray(required))
        }
    }
}

object Battery {
    fun info(ctx: Context): JSONObject {
        val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val status = i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val plugged = (i?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        val temp = (i?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10.0
        val pct = if (level >= 0) level * 100 / scale else -1
        val lim = Store.s.settings.chargeLimit
        val state = when {
            status == BatteryManager.BATTERY_STATUS_CHARGING -> tr("charging", "cargando")
            status == BatteryManager.BATTERY_STATUS_FULL -> tr("full", "completa")
            plugged && lim < 100 && pct >= lim - 3 -> tr("paused (limit $lim%)", "en pausa (límite $lim%)")
            plugged -> tr("plugged in, not charging", "enchufada sin cargar")
            else -> tr("on battery", "con batería")
        }
        return JSONObject().put("level", pct).put("plugged", plugged).put("state", state)
            .put("limit", lim).put("temperature", temp)
    }
}

object Tools {
    private val dayKeys = listOf(
        listOf("l", "lu", "lun", "lunes", "mo", "mon", "monday"),
        listOf("m", "ma", "mar", "martes", "tu", "tue", "tues", "tuesday"),
        listOf("x", "mi", "mie", "mié", "miercoles", "miércoles", "we", "wed", "wednesday"),
        listOf("j", "ju", "jue", "jueves", "th", "thu", "thur", "thurs", "thursday"),
        listOf("v", "vi", "vie", "viernes", "fr", "fri", "friday"),
        listOf("s", "sa", "sab", "sáb", "sabado", "sábado", "sat", "saturday"),
        listOf("d", "do", "dom", "domingo", "su", "sun", "sunday"),
    )

    /** Accepts ["Mon","Tue"], "monday,friday", "weekdays", "weekends", "daily", or Spanish equivalents. */
    fun parseDays(v: Any?): Int {
        val raw = when (v) {
            null -> return 0
            is JSONArray -> (0 until v.length()).joinToString(",") { v.optString(it) }
            else -> v.toString()
        }.lowercase()
        var mask = 0
        if (Regex("weekday|laborable|entre semana|work ?days").containsMatchIn(raw)) mask = mask or 0b0011111
        if (Regex("weekend|fin de semana|finde").containsMatchIn(raw)) mask = mask or 0b1100000
        if (Regex("daily|every ?day|diario|todos los d").containsMatchIn(raw)) mask = 0b1111111
        raw.split(',', ';', ' ', '/').map { it.trim() }.filter { it.isNotEmpty() }.forEach { item ->
            dayKeys.indexOfFirst { item in it }.let { i -> if (i >= 0) mask = mask or (1 shl i) }
        }
        return mask
    }

    private fun hhmm(s: String): Pair<Int, Int> {
        val t = LocalTime.parse(if (s.length == 4) "0$s" else s.take(5))
        return t.hour to t.minute
    }

    private fun alarmJson(a: Alarm) = JSONObject().put("id", a.id).put("time", "%02d:%02d".format(a.hour, a.minute))
        .put("label", a.label).put("enabled", a.enabled).put("repeat", Fmt.repeat(a.days).ifEmpty { tr("once", "una vez") })
        .put("snooze_minutes", a.snoozeMin)
        .put("next", AlarmScheduler.next(a)?.let { Fmt.nextAlarm(it, true) })

    private fun taskJson(t: Task) = JSONObject().put("id", t.id).put("title", t.title).put("done", t.done)
        .put("date", t.dueDate).put("time", t.dueTime).put("sound", t.sound).put("repeat_minutes", t.repeatMin)
        .put("source", t.source.ifEmpty { "local" })

    private fun weatherJson(l: Loc, w: Weather?): JSONObject {
        val o = JSONObject().put("location", l.name)
        if (w == null) return o.put("error", "no data yet")
        o.put("now", JSONObject().put("temp_c", Math.round(w.temp)).put("feels_like_c", Math.round(w.feels))
            .put("condition", Wmo.text(w.code)).put("humidity", w.humidity).put("wind_kmh", Math.round(w.wind)))
        o.put("days", w.daily.take(7).toJsonArray { d ->
            JSONObject().put("date", d.date).put("condition", Wmo.text(d.code)).put("max_c", Math.round(d.max))
                .put("min_c", Math.round(d.min)).put("rain_pct", d.pop)
        })
        o.put("hours", w.hourly.take(12).toJsonArray { h ->
            JSONObject().put("time", h.time.takeLast(5)).put("temp_c", Math.round(h.temp)).put("condition", Wmo.text(h.code)).put("rain_pct", h.pop)
        })
        return o
    }

    val all: List<Tool> = listOf(
        Tool("get_status", "Clock summary: date/time, time zone, next alarm, battery, current weather and pending items.") { ctx, _ ->
            val st = Store.s
            val next = AlarmScheduler.nextOverall(st.alarms)
            JSONObject()
                .put("now", ZonedDateTime.now().toString().take(16)).put("time_zone", ZoneId.systemDefault().id)
                .put("next_alarm", next?.let { "${it.first.label}: ${Fmt.nextAlarm(it.second, true)}" } ?: "none")
                .put("battery", Battery.info(ctx))
                .put("weather", weatherJson(st.settings.primary, st.primaryWeather).optJSONObject("now"))
                .put("pending_reminders", st.tasks.count { !it.done })
                .put("events_today", Agenda.items(st, System.currentTimeMillis(), 1).size)
        },
        Tool("list_alarms", "List all alarms with their ids.") { _, _ -> Store.s.alarms.sortedBy { it.hour * 60 + it.minute }.toJsonArray(::alarmJson) },
        Tool(
            "create_alarm", "Create a new (enabled) alarm.",
            mapOf(
                "time" to P.Str("Time HH:MM, 24-hour"), "label" to P.Str("Alarm name"),
                "days" to P.StrList("Repeat days: Mon..Sun, or 'weekdays', 'weekends', 'daily'. Empty = one time"),
                "snooze_minutes" to P.Int_("Snooze length in minutes (default 10)"),
                "ramp_seconds" to P.Int_("Gradual volume increase in seconds (0 = full volume at once, default 30, max 600)"),
                "date" to P.Str("YYYY-MM-DD for a one-time alarm on a specific day (optional)"),
            ), listOf("time"),
        ) { _, a ->
            val (h, m) = hhmm(a.getString("time"))
            val al = Alarm(newId(), h, m, a.optString("label").ifBlank { tr("Alarm", "Alarma") }, true, parseDays(a.opt("days")),
                snoozeMin = a.optInt("snooze_minutes", Store.s.settings.snoozeMin), ramp = a.optInt("ramp_seconds", 30).coerceIn(0, 600), date = a.optString("date").take(10).takeIf { it.length == 10 && parseDays(a.opt("days")) == 0 } ?: "")
            Store.upsertAlarm(al); alarmJson(al)
        },
        Tool(
            "update_alarm", "Modify an existing alarm by id.",
            mapOf(
                "id" to P.Int_("alarm id"), "time" to P.Str("HH:MM"), "label" to P.Str("name"),
                "days" to P.StrList("repeat days (see create_alarm)"), "enabled" to P.Bool("enable or disable"),
                "snooze_minutes" to P.Int_("snooze length in minutes"),
                "ramp_seconds" to P.Int_("gradual volume increase in seconds (0 = off, max 600)"),
            ), listOf("id"),
        ) { _, a ->
            val cur = Store.s.alarms.find { it.id == a.getLong("id") } ?: throw IllegalArgumentException("alarm not found")
            var n = cur
            if (a.has("time")) hhmm(a.getString("time")).let { (h, m) -> n = n.copy(hour = h, minute = m, snoozeAt = 0) }
            if (a.has("label")) n = n.copy(label = a.getString("label"))
            if (a.has("days")) n = n.copy(days = parseDays(a.opt("days")))
            if (a.has("enabled")) n = n.copy(enabled = a.getBoolean("enabled"), snoozeAt = 0)
            if (a.has("snooze_minutes")) n = n.copy(snoozeMin = a.getInt("snooze_minutes").coerceIn(1, 60))
            if (a.has("ramp_seconds")) n = n.copy(ramp = a.getInt("ramp_seconds").coerceIn(0, 600))
            Store.upsertAlarm(n); alarmJson(n)
        },
        Tool("delete_alarm", "Delete an alarm by id.", mapOf("id" to P.Int_("id")), listOf("id")) { _, a ->
            Store.deleteAlarm(a.getLong("id")); JSONObject().put("ok", true)
        },
        Tool(
            "start_timer", "Start a countdown timer.",
            mapOf("minutes" to P.Int_("minutes"), "seconds" to P.Int_("extra seconds"), "hours" to P.Int_("hours"), "label" to P.Str("optional name")),
        ) { ctx, a ->
            val ms = (a.optLong("hours") * 3600 + a.optLong("minutes") * 60 + a.optLong("seconds")) * 1000
            if (ms <= 0) throw IllegalArgumentException("duration required")
            val t = Timers.start(ctx, ms, a.optString("label"))
            JSONObject().put("id", t.id).put("label", t.label).put("ends", Fmt.time(t.endAt, true))
        },
        Tool("list_timers", "List timers with remaining time.") { _, _ ->
            Store.s.timers.toJsonArray { t ->
                JSONObject().put("id", t.id).put("label", t.label).put("remaining", Fmt.clock(t.left())).put("running", t.running)
            }
        },
        Tool("cancel_timer", "Cancel a timer by id, or all timers if no id.", mapOf("id" to P.Int_("timer id (optional)"))) { ctx, a ->
            if (a.has("id")) Timers.cancel(ctx, a.getLong("id")) else Timers.cancelAll(ctx)
            JSONObject().put("ok", true)
        },
        Tool("pause_timer", "Pause or resume a timer.", mapOf("id" to P.Int_("timer id"), "resume" to P.Bool("true to resume")), listOf("id")) { ctx, a ->
            if (a.optBoolean("resume")) Timers.resume(ctx, a.getLong("id")) else Timers.pause(ctx, a.getLong("id"))
            JSONObject().put("ok", true)
        },
        Tool("stopwatch", "Control the stopwatch.", mapOf("action" to P.Str("start | stop | reset | lap | status", listOf("start", "stop", "reset", "lap", "status"))), listOf("action")) { _, a ->
            when (a.getString("action")) {
                "start" -> Timers.swStart(); "stop" -> Timers.swStop(); "reset" -> Timers.swReset(); "lap" -> Timers.swLap()
            }
            val sw = Store.s.stopwatch
            JSONObject().put("running", sw.running).put("elapsed", Fmt.stopwatch(sw.elapsed())).put("laps", sw.laps.size)
        },
        Tool("list_reminders", "List reminders / to-dos.") { _, _ -> Store.s.tasks.toJsonArray(::taskJson) },
        Tool(
            "create_reminder",
            "Create a reminder. With a time, the clock shows it on screen at that time (with a chime unless sound=false). " +
                "With repeat_minutes it keeps alerting every N minutes until marked done.",
            mapOf(
                "title" to P.Str("text"), "date" to P.Str("YYYY-MM-DD (optional, default today if a time is given)"),
                "time" to P.Str("HH:MM (optional)"), "sound" to P.Bool("play a chime (default true)"),
                "repeat_minutes" to P.Int_("re-alert every N minutes until done (0 = once)"),
            ),
            listOf("title"),
        ) { _, a ->
            val date = a.optString("date").take(10)
            val time = a.optString("time").take(5)
            val due = if (date.isNotBlank() && time.isNotBlank()) "${date}T$time" else if (time.isNotBlank()) "${LocalDate.now()}T$time" else date
            val t = Task(newId(), a.getString("title"), due = due, sound = a.optBoolean("sound", true),
                repeatMin = a.optInt("repeat_minutes", 0).coerceIn(0, 10080))
            Store.upsertTask(t); taskJson(Store.s.tasks.find { it.id == t.id } ?: t)
        },
        Tool(
            "update_reminder", "Change a reminder by id (title, date, time, sound, repeat_minutes).",
            mapOf(
                "id" to P.Int_("id"), "title" to P.Str("text"), "date" to P.Str("YYYY-MM-DD"), "time" to P.Str("HH:MM ('' to remove)"),
                "sound" to P.Bool("chime"), "repeat_minutes" to P.Int_("0 = once"),
            ), listOf("id"),
        ) { _, a ->
            val cur = Store.s.tasks.find { it.id == a.getLong("id") } ?: throw IllegalArgumentException("reminder not found")
            val date = if (a.has("date")) a.getString("date").take(10) else cur.dueDate
            val time = if (a.has("time")) a.getString("time").take(5) else cur.dueTime
            val due = if (time.isNotBlank()) "${date.ifBlank { LocalDate.now().toString() }}T$time" else date
            val n = cur.copy(title = a.optString("title", cur.title), due = due, sound = a.optBoolean("sound", cur.sound),
                repeatMin = a.optInt("repeat_minutes", cur.repeatMin).coerceIn(0, 10080))
            Store.upsertTask(n); taskJson(Store.s.tasks.find { it.id == n.id } ?: n)
        },
        Tool("complete_reminder", "Toggle a reminder as done / not done.", mapOf("id" to P.Int_("id")), listOf("id")) { _, a ->
            Store.toggleTask(a.getLong("id")); JSONObject().put("ok", true)
        },
        Tool("delete_reminder", "Delete a reminder.", mapOf("id" to P.Int_("id")), listOf("id")) { _, a ->
            Store.deleteTask(a.getLong("id")); JSONObject().put("ok", true)
        },
        Tool("get_agenda", "Calendar events (ICS feeds and local events) for the coming days.", mapOf("days" to P.Int_("number of days (1-14)"))) { _, a ->
            val st = Store.s
            val zone = ZoneId.systemDefault()
            Agenda.items(st, LocalDate.now().atStartOfDay(zone).toInstant().toEpochMilli(), a.optInt("days", 7).coerceIn(1, 14))
                .toJsonArray { e ->
                    JSONObject().put("title", e.title).put("day", Fmt.localDate(e.start).toString())
                        .put("when", Fmt.eventWhen(e, true)).put("location", e.location).put("local", e.local)
                }
        },
        Tool("list_local_events", "Events created on the clock itself (with ids, deletable).") { _, _ ->
            Store.s.events.toJsonArray { it.toJson() }
        },
        Tool(
            "create_event", "Add an event to the clock's local agenda.",
            mapOf(
                "title" to P.Str("title"), "date" to P.Str("YYYY-MM-DD"), "start" to P.Str("HH:MM (empty = all day)"),
                "end" to P.Str("HH:MM"), "location" to P.Str("location"),
            ), listOf("title", "date"),
        ) { _, a ->
            val e = Event(newId(), a.getString("title"), a.getString("date").take(10), a.optString("start").take(5),
                a.optString("end").take(5), a.optString("location"))
            LocalDate.parse(e.date)
            Store.upsertEvent(e); e.toJson()
        },
        Tool("delete_event", "Delete a local event by id.", mapOf("id" to P.Int_("id")), listOf("id")) { _, a ->
            Store.deleteEvent(a.getLong("id")); JSONObject().put("ok", true)
        },
        Tool("get_weather", "Weather forecast (now, hourly and 7 days).", mapOf("location" to P.Str("name of a saved location (optional)"))) { _, a ->
            val st = Store.s
            val q = a.optString("location").lowercase()
            val l = st.settings.locations.firstOrNull { q.isNotBlank() && it.name.lowercase().contains(q) } ?: st.settings.primary
            weatherJson(l, st.weather[l.id])
        },
        Tool("show_message", "Show a message on the clock's screen (e.g. a plan for the day).",
            mapOf("title" to P.Str("short title"), "text" to P.Str("content")), listOf("text")) { _, a ->
            Store.transient { it.copy(banner = Banner(a.optString("title").ifBlank { tr("Assistant", "Asistente") }, a.getString("text"))) }
            Store.requestWake(); JSONObject().put("ok", true)
        },
        Tool("snooze_alarm", "Snooze the alarm that is currently ringing.", mapOf("minutes" to P.Int_("minutes (default: the alarm's own)"))) { ctx, a ->
            AlarmService.send(ctx, AlarmService.SNOOZE, a.optInt("minutes", 0)); JSONObject().put("ok", Store.s.ringing != null)
        },
        Tool("stop_alarm", "Stop the alarm that is currently ringing.") { ctx, _ ->
            AlarmService.send(ctx, AlarmService.STOP); JSONObject().put("ok", true)
        },
        Tool(
            "configure", "Change clock settings.",
            mapOf(
                "charge_limit" to P.Int_("battery charge limit: 50, 60, 70, 80, 90 or 100"),
                "time_zone" to P.Str("IANA time zone, e.g. Europe/London"),
                "snooze_minutes" to P.Int_("default snooze minutes"),
                "sunrise_minutes" to P.Int_("minutes of gradual sunrise light before alarms (0 = off)"),
                "always_on_display" to P.Bool("AOD: show the time at minimum brightness when idle"),
                "language" to P.Str("UI language", listOf("auto", "en", "es")),
            ),
        ) { _, a ->
            if (a.has("time_zone")) ZoneId.of(a.getString("time_zone"))
            Store.updateSettings { s ->
                var n = s
                if (a.has("charge_limit")) n = Settings.from(JSONObject().put("chargeLimit", a.getInt("charge_limit")), n)
                if (a.has("time_zone")) n = n.copy(timezone = a.getString("time_zone"))
                if (a.has("snooze_minutes")) n = n.copy(snoozeMin = a.getInt("snooze_minutes").coerceIn(1, 60))
                if (a.has("sunrise_minutes")) n = n.copy(preAlarmMin = a.getInt("sunrise_minutes").coerceIn(0, 60))
                if (a.has("always_on_display")) n = n.copy(aod = a.getBoolean("always_on_display"))
                if (a.has("language")) n = Settings.from(JSONObject().put("language", a.getString("language")), n)
                n
            }
            JSONObject().put("ok", true).put("settings", Store.s.settings.toJson(false))
        },
    )

    fun find(name: String) = all.firstOrNull { it.name == name }

    /** Runs a tool and returns JSON text (or {"error": ...}). */
    fun call(ctx: Context, name: String, args: JSONObject): String = try {
        val t = find(name) ?: throw IllegalArgumentException("unknown tool: $name")
        t.run(ctx, args).toString()
    } catch (e: Exception) {
        JSONObject().put("error", e.message ?: e.javaClass.simpleName).toString()
    }
}
