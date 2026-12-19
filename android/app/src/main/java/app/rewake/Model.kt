package app.rewake

import org.json.JSONArray
import org.json.JSONObject
import kotlin.random.Random

fun newId(): Long = System.currentTimeMillis() * 10 + Random.nextInt(10)

fun <T> JSONArray?.mapObj(f: (JSONObject) -> T): List<T> {
    if (this == null) return emptyList()
    val out = ArrayList<T>(length())
    for (i in 0 until length()) optJSONObject(i)?.let { runCatching { f(it) }.getOrNull()?.let(out::add) }
    return out
}

fun <T> List<T>.toJsonArray(f: (T) -> Any?): JSONArray = JSONArray().also { a -> forEach { a.put(f(it)) } }

/** days: bitmask Monday=bit0 ... Sunday=bit6. 0 = one time. */
data class Alarm(
    val id: Long,
    val hour: Int,
    val minute: Int,
    val label: String = tr("Alarm", "Alarma"),
    val enabled: Boolean = true,
    val days: Int = 0,
    val snooze: Boolean = true,
    val snoozeMin: Int = 10,
    val sound: String = "builtin:amanecer",
    val volume: Int = 70,
    val ramp: Int = 30,
    val snoozeAt: Long = 0,
    /** yyyy-MM-dd: one-time alarm on that day (days must be 0). */
    val date: String = "",
    /** Manual position in the list (0 = by time). */
    val pos: Int = 0,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("hour", hour).put("minute", minute).put("label", label)
        .put("enabled", enabled).put("days", days).put("snooze", snooze).put("snoozeMin", snoozeMin)
        .put("sound", sound).put("volume", volume).put("ramp", ramp).put("snoozeAt", snoozeAt).put("date", date).put("pos", pos)

    companion object {
        fun from(o: JSONObject, b: Alarm = Alarm(newId(), 7, 0)) = Alarm(
            id = o.optLong("id", b.id).let { if (it == 0L) newId() else it },
            hour = o.optInt("hour", b.hour).coerceIn(0, 23),
            minute = o.optInt("minute", b.minute).coerceIn(0, 59),
            label = o.optString("label", b.label).take(60),
            enabled = o.optBoolean("enabled", b.enabled),
            days = o.optInt("days", b.days) and 0x7F,
            snooze = o.optBoolean("snooze", b.snooze),
            snoozeMin = o.optInt("snoozeMin", b.snoozeMin).coerceIn(1, 60),
            sound = o.optString("sound", b.sound),
            volume = o.optInt("volume", b.volume).coerceIn(5, 100),
            ramp = o.optInt("ramp", b.ramp).coerceIn(0, 600),
            snoozeAt = o.optLong("snoozeAt", b.snoozeAt),
            date = o.optString("date", b.date).take(10),
            pos = o.optInt("pos", b.pos),
        )
    }
}

/** due: "" | "yyyy-MM-dd" | "yyyy-MM-ddTHH:mm" (with a time => chime at that time). */
/**
 * Reminder / to-do.
 * due: "" | "yyyy-MM-dd" | "yyyy-MM-ddTHH:mm" (with a time => alert at that time).
 * sound: chime (true) or silent on-screen alert (false).
 * repeatMin: re-alert every N minutes until marked done (0 = alert once).
 * nextAt: next alert (epoch ms, 0 = none). source/extId: "" (local) or "todoist" + task id.
 */
data class Task(
    val id: Long,
    val title: String,
    val done: Boolean = false,
    val due: String = "",
    val created: Long = System.currentTimeMillis(),
    val doneAt: Long = 0,
    val sound: Boolean = true,
    val repeatMin: Int = 0,
    val volume: Int = -1,
    val ramp: Boolean = true,
    val nextAt: Long = 0,
    val source: String = "",
    val extId: String = "",
    /** Manual position in the list (0 = by due date). */
    val pos: Int = 0,
) {
    val dueDate: String get() = due.take(10)
    val dueTime: String get() = if (due.length >= 16) due.substring(11, 16) else ""

    fun toJson(): JSONObject = JSONObject().put("id", id).put("title", title).put("done", done)
        .put("due", due).put("created", created).put("doneAt", doneAt).put("sound", sound)
        .put("repeatMin", repeatMin).put("volume", volume).put("ramp", ramp).put("nextAt", nextAt).put("source", source).put("extId", extId).put("pos", pos)

    companion object {
        fun from(o: JSONObject, b: Task = Task(newId(), "")) = Task(
            id = o.optLong("id", b.id).let { if (it == 0L) newId() else it },
            title = o.optString("title", b.title).take(200),
            done = o.optBoolean("done", b.done),
            due = o.optString("due", b.due).let { if (it.length >= 16) it.take(16) else it.take(10) },
            created = o.optLong("created", b.created),
            doneAt = o.optLong("doneAt", b.doneAt),
            sound = o.optBoolean("sound", b.sound),
            repeatMin = o.optInt("repeatMin", b.repeatMin).coerceIn(0, 7 * 24 * 60),
            volume = o.optInt("volume", b.volume).coerceIn(-1, 100),
            ramp = o.optBoolean("ramp", b.ramp),
            // v1 compatibility: "notified" meant the single alert already fired
            nextAt = if (o.optBoolean("notified", false)) 0 else o.optLong("nextAt", b.nextAt),
            source = o.optString("source", b.source),
            extId = o.optString("extId", b.extId),
            pos = o.optInt("pos", b.pos),
        )
    }
}

/** Local event. date = yyyy-MM-dd, start/end = HH:mm (empty = all day). */
data class Event(
    val id: Long,
    val title: String,
    val date: String,
    val start: String = "",
    val end: String = "",
    val location: String = "",
) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("title", title).put("date", date)
        .put("start", start).put("end", end).put("location", location)

    companion object {
        fun from(o: JSONObject, b: Event = Event(newId(), "", "")) = Event(
            id = o.optLong("id", b.id).let { if (it == 0L) newId() else it },
            title = o.optString("title", b.title).take(200),
            date = o.optString("date", b.date),
            start = o.optString("start", b.start),
            end = o.optString("end", b.end),
            location = o.optString("location", b.location).take(200),
        )
    }
}

data class Loc(val id: Long, val name: String, val region: String, val lat: Double, val lon: Double, val tz: String = "") {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("region", region)
        .put("lat", lat).put("lon", lon).put("tz", tz)

    companion object {
        val DEFAULT = Loc(1L, "London", "England, United Kingdom", 51.5072, -0.1276, "Europe/London")
        fun from(o: JSONObject) = Loc(
            o.optLong("id", newId()), o.getString("name").take(80), o.optString("region").take(120),
            o.getDouble("lat"), o.getDouble("lon"), o.optString("tz"),
        )
    }
}

data class Settings(
    val language: String = "auto",
    /** Name shown in the remote app's list of clocks; "" = the Tailscale name or "Rewake". */
    val deviceName: String = "",
    val locations: List<Loc> = listOf(Loc.DEFAULT),
    val timezone: String = "",
    val use24h: Boolean = true,
    val showSeconds: Boolean = false,
    val ics: String = "",
    // Display
    val nightStart: String = "22:30",
    val nightEnd: String = "07:00",
    val nightRed: Boolean = true,
    val brightAuto: Boolean = true,
    val brightOffset: Float = 0f,
    val brightManual: Float = 0.5f,
    val nightCap: Float = 0.10f,
    val idleLevel: Float = 0f,
    val aod: Boolean = true,
    /** Clock face on the home screen (and AOD): "ios", "flip", "cream", "donut". */
    val clockTheme: String = "ios",
    /** Main (body) colour and screen background as #RRGGBB; "" = the theme's default. */
    val clockBody: String = "",
    val clockBg: String = "",
    /** Use the themed face on the always-on display too. */
    val clockAod: Boolean = true,
    /** Home widgets: rows separated by "|", widgets in a row by "," (they share the width). */
    val homeWidgets: String = "calendar|reminders,weather",
    /** View shown when the app opens: "home" (clock + widgets), "clock" (clock only) or "last". */
    val startView: String = "home",
    /** The last of the two the user left ("home" / "clock"); idle wake-ups return to it. */
    val lastView: String = "home",
    /** Order of the pages after Home; "!" = hidden. */
    val pages: String = Page.DEFAULT,
    /** Show the clock-only page (swipe right on Home). */
    val clockPage: Boolean = true,
    /** "full" (normal) or "split": a physical bar of the case divides the screen into clock (2/3) and side (1/3) panes. */
    val layout: String = "full",
    /** Split calibration, in screen pixels: bar centre offset from 2/3 of the width, and bar width. */
    val splitOffset: Int = 0,
    val splitWidth: Int = 60,
    /** Draw the hidden band, to align it with the printed bar. */
    val splitGuide: Boolean = false,
    val idleSec: Int = 30,
    val burnIn: Boolean = true,
    val dt2w: Boolean = true,
    // Alarms
    val preAlarmMin: Int = 10,
    val postAlarmMin: Int = 20,
    val sunriseMax: Float = 0.6f,
    val snoozeMin: Int = 10,
    val ringMax: Int = 15,
    // Battery
    val chargeLimit: Int = 80,
    // Remote
    val token: String = "",
    val allowLan: Boolean = false,
    val port: Int = 8080,
    // Assistant
    val aiProvider: String = "gemini",
    val aiKey: String = "",
    val aiModel: String = "gemini-2.5-flash",
    val aiBase: String = "",
    val aiBridge: String = "",
    // Feedback / reminders
    val haptics: Boolean = true,
    val remindVolume: Int = 60,
    val remindRamp: Boolean = true,
    // Offline voice + local LLM
    val voiceModel: String = "",
    val llmModel: String = "",
    /** Minutes before the local models are unloaded; 0 = always loaded (dormant, instant answers). */
    val llmIdleMin: Int = 0,
    val llmThreads: Int = 4,
    /** Spoken replies: "voice" = when you talked to it, "always", "off". */
    val speak: String = "voice",
    /** Volume of the spoken replies (0-100 % of the media stream, set only while it speaks). */
    val voiceVolume: Int = 60,
    /** Whisper (quieter, slower) during the night hours or when you spoke softly. */
    val whisper: Boolean = true,
    /** Language you speak to it: "auto" (= app language), "es" or "en". Picks the speech model and the voice. */
    val voiceLang: String = "auto",
    val ttsVoice: String = "",
    /** Ask before acting: "auto" = when the local LLM guessed or it deletes things, "always", "never". */
    val confirm: String = "auto",
    /** Past assistant conversations are kept this many days (15 or 30), then deleted. */
    val chatKeepDays: Int = 30,
    /** Keep listening for a follow-up after a spoken reply (Gemini Live style). */
    val followUp: Boolean = true,
    // Todoist sync
    val todoistToken: String = "",
    val todoistPush: Boolean = true,
) {
    val primary: Loc get() = locations.firstOrNull() ?: Loc.DEFAULT

    fun toJson(secrets: Boolean = true): JSONObject = JSONObject()
        .put("language", language).put("deviceName", deviceName).put("locations", locations.toJsonArray { it.toJson() }).put("timezone", timezone)
        .put("use24h", use24h).put("showSeconds", showSeconds).put("ics", ics)
        .put("nightStart", nightStart).put("nightEnd", nightEnd).put("nightRed", nightRed)
        .put("brightAuto", brightAuto).put("brightOffset", brightOffset.toDouble()).put("brightManual", brightManual.toDouble())
        .put("nightCap", nightCap.toDouble()).put("idleLevel", idleLevel.toDouble()).put("aod", aod)
        .put("clockTheme", clockTheme).put("clockBody", clockBody).put("clockBg", clockBg).put("clockAod", clockAod).put("homeWidgets", homeWidgets).put("startView", startView).put("lastView", lastView).put("pages", pages).put("clockPage", clockPage)
        .put("layout", layout).put("splitOffset", splitOffset).put("splitWidth", splitWidth).put("splitGuide", splitGuide)
        .put("idleSec", idleSec).put("burnIn", burnIn).put("dt2w", dt2w)
        .put("preAlarmMin", preAlarmMin).put("postAlarmMin", postAlarmMin).put("sunriseMax", sunriseMax.toDouble())
        .put("snoozeMin", snoozeMin).put("ringMax", ringMax).put("chargeLimit", chargeLimit)
        .put("allowLan", allowLan).put("port", port)
        .put("aiProvider", aiProvider).put("aiModel", aiModel).put("aiBase", aiBase).put("aiBridge", aiBridge)
        .put("todoistPush", todoistPush)
        .put("haptics", haptics).put("remindVolume", remindVolume).put("remindRamp", remindRamp)
        .put("voiceModel", voiceModel).put("llmModel", llmModel).put("llmIdleMin", llmIdleMin).put("llmThreads", llmThreads)
        .put("speak", speak).put("voiceVolume", voiceVolume).put("whisper", whisper).put("voiceLang", voiceLang).put("ttsVoice", ttsVoice).put("confirm", confirm).put("chatKeepDays", chatKeepDays).put("followUp", followUp)
        .apply {
            if (secrets) put("token", token).put("aiKey", aiKey).put("todoistToken", todoistToken)
            else put("hasToken", token.isNotBlank()).put("hasAiKey", aiKey.isNotBlank()).put("hasTodoist", todoistToken.isNotBlank())
        }

    companion object {
        private val hhmm = Regex("^([01]?\\d|2[0-3]):[0-5]\\d$")
        private fun JSONObject.f(k: String, d: Float) = optDouble(k, d.toDouble()).toFloat().takeIf { !it.isNaN() } ?: d

        fun from(o: JSONObject, b: Settings = DEFAULT): Settings {
            // Migration from v1 (city/lat/lon)
            val locs = when {
                o.has("locations") -> o.optJSONArray("locations").mapObj(Loc::from).ifEmpty { b.locations }
                o.has("city") && !o.has("locations") && b === DEFAULT -> listOf(
                    Loc(1L, o.optString("city", "London"), "", o.optDouble("lat", 51.5072), o.optDouble("lon", -0.1276)), // v1 migration
                )
                else -> b.locations
            }
            return Settings(
                language = o.optString("language", b.language).takeIf { it in listOf("auto", "en", "es") } ?: b.language,
                deviceName = o.optString("deviceName", b.deviceName).trim().take(40),
                locations = locs.take(12),
                timezone = o.optString("timezone", b.timezone).trim(),
                use24h = o.optBoolean("use24h", b.use24h),
                showSeconds = o.optBoolean("showSeconds", b.showSeconds),
                ics = o.optString("ics", b.ics),
                nightStart = o.optString("nightStart", b.nightStart).takeIf { hhmm.matches(it) } ?: b.nightStart,
                nightEnd = o.optString("nightEnd", b.nightEnd).takeIf { hhmm.matches(it) } ?: b.nightEnd,
                nightRed = o.optBoolean("nightRed", b.nightRed),
                brightAuto = o.optBoolean("brightAuto", b.brightAuto),
                brightOffset = o.f("brightOffset", b.brightOffset).coerceIn(-1f, 1f),
                brightManual = o.f("brightManual", b.brightManual).coerceIn(0f, 1f),
                nightCap = o.f("nightCap", b.nightCap).coerceIn(0f, 1f),
                idleLevel = o.f("idleLevel", b.idleLevel).coerceIn(0f, 0.2f),
                aod = o.optBoolean("aod", b.aod),
                clockTheme = o.optString("clockTheme", b.clockTheme).takeIf { it in listOf("ios", "flip", "flipnoir", "flipbare", "cream", "donut") } ?: b.clockTheme,
                clockBody = o.optString("clockBody", b.clockBody).takeIf { it.isEmpty() || Regex("^#[0-9A-Fa-f]{6}$").matches(it) } ?: b.clockBody,
                clockBg = o.optString("clockBg", b.clockBg).takeIf { it.isEmpty() || Regex("^#[0-9A-Fa-f]{6}$").matches(it) } ?: b.clockBg,
                clockAod = o.optBoolean("clockAod", b.clockAod),
                startView = o.optString("startView", b.startView).takeIf { it in listOf("home", "clock", "last") } ?: b.startView,
                lastView = o.optString("lastView", b.lastView).takeIf { it in listOf("home", "clock") } ?: b.lastView,
                pages = Page.format(Page.entries(o.optString("pages", b.pages))),
                clockPage = o.optBoolean("clockPage", b.clockPage),
                layout = o.optString("layout", b.layout).takeIf { it == "full" || it == "split" } ?: b.layout,
                splitOffset = o.optInt("splitOffset", b.splitOffset).coerceIn(-80, 80),
                splitWidth = o.optInt("splitWidth", b.splitWidth).coerceIn(20, 140),
                splitGuide = o.optBoolean("splitGuide", b.splitGuide),
                homeWidgets = o.optString("homeWidgets", b.homeWidgets).takeIf { v -> v.isNotBlank() && v.split('|', ',').all { it in HomeWidget.ids } } ?: b.homeWidgets,
                idleSec = o.optInt("idleSec", b.idleSec).coerceIn(5, 3600),
                burnIn = o.optBoolean("burnIn", b.burnIn),
                dt2w = o.optBoolean("dt2w", b.dt2w),
                preAlarmMin = o.optInt("preAlarmMin", b.preAlarmMin).coerceIn(0, 60),
                postAlarmMin = o.optInt("postAlarmMin", b.postAlarmMin).coerceIn(0, 120),
                sunriseMax = o.f("sunriseMax", b.sunriseMax).coerceIn(0.02f, 1f),
                snoozeMin = o.optInt("snoozeMin", b.snoozeMin).coerceIn(1, 60),
                ringMax = o.optInt("ringMax", b.ringMax).coerceIn(1, 60),
                chargeLimit = o.optInt("chargeLimit", b.chargeLimit).let { v -> listOf(50, 60, 70, 80, 90, 100).minBy { kotlin.math.abs(it - v) } },
                token = o.optString("token", b.token).trim(),
                allowLan = o.optBoolean("allowLan", b.allowLan),
                port = o.optInt("port", b.port).coerceIn(1024, 65535),
                aiProvider = o.optString("aiProvider", b.aiProvider).takeIf { it in listOf("gemini", "openai", "bridge") } ?: b.aiProvider,
                aiKey = o.optString("aiKey", b.aiKey).trim(),
                aiModel = o.optString("aiModel", b.aiModel).trim().ifBlank { b.aiModel },
                aiBase = o.optString("aiBase", b.aiBase).trim(),
                aiBridge = o.optString("aiBridge", b.aiBridge).trim(),
                todoistToken = o.optString("todoistToken", b.todoistToken).trim(),
                todoistPush = o.optBoolean("todoistPush", b.todoistPush),
                haptics = o.optBoolean("haptics", b.haptics),
                remindVolume = o.optInt("remindVolume", b.remindVolume).coerceIn(5, 100),
                remindRamp = o.optBoolean("remindRamp", b.remindRamp),
                voiceModel = o.optString("voiceModel", b.voiceModel),
                llmModel = o.optString("llmModel", b.llmModel),
                llmIdleMin = o.optInt("llmIdleMin", b.llmIdleMin).coerceIn(0, 60),
                llmThreads = o.optInt("llmThreads", b.llmThreads).coerceIn(1, 8),
                speak = o.optString("speak", b.speak).takeIf { it in listOf("voice", "always", "off") } ?: b.speak,
                ttsVoice = o.optString("ttsVoice", b.ttsVoice),
                voiceVolume = o.optInt("voiceVolume", b.voiceVolume).coerceIn(5, 100),
                whisper = o.optBoolean("whisper", b.whisper),
                voiceLang = o.optString("voiceLang", b.voiceLang).takeIf { it in listOf("auto", "es", "en") } ?: b.voiceLang,
                confirm = o.optString("confirm", b.confirm).takeIf { it in listOf("auto", "always", "never") } ?: b.confirm,
                chatKeepDays = o.optInt("chatKeepDays", b.chatKeepDays).takeIf { it == 15 || it == 30 } ?: b.chatKeepDays,
                followUp = o.optBoolean("followUp", b.followUp),
            )
        }

        val DEFAULT = Settings()
    }
}

data class Hour(val time: String, val temp: Double, val code: Int, val pop: Int, val isDay: Boolean) {
    fun toJson(): JSONObject = JSONObject().put("time", time).put("temp", temp).put("code", code).put("pop", pop).put("isDay", isDay)
    companion object {
        fun from(o: JSONObject) = Hour(o.getString("time"), o.getDouble("temp"), o.getInt("code"), o.optInt("pop"), o.optBoolean("isDay", true))
    }
}

data class Day(val date: String, val code: Int, val max: Double, val min: Double, val pop: Int, val sunrise: String, val sunset: String) {
    fun toJson(): JSONObject = JSONObject().put("date", date).put("code", code).put("max", max).put("min", min)
        .put("pop", pop).put("sunrise", sunrise).put("sunset", sunset)
    companion object {
        fun from(o: JSONObject) = Day(o.getString("date"), o.getInt("code"), o.getDouble("max"), o.getDouble("min"),
            o.optInt("pop"), o.optString("sunrise"), o.optString("sunset"))
    }
}

data class Weather(
    val fetched: Long,
    val temp: Double,
    val feels: Double,
    val code: Int,
    val isDay: Boolean,
    val humidity: Int,
    val wind: Double,
    val hourly: List<Hour>,
    val daily: List<Day>,
    val tz: String = "",
) {
    fun toJson(): JSONObject = JSONObject().put("fetched", fetched).put("temp", temp).put("feels", feels)
        .put("code", code).put("isDay", isDay).put("humidity", humidity).put("wind", wind).put("tz", tz)
        .put("hourly", hourly.toJsonArray { it.toJson() }).put("daily", daily.toJsonArray { it.toJson() })

    companion object {
        fun from(o: JSONObject) = Weather(
            o.getLong("fetched"), o.getDouble("temp"), o.getDouble("feels"), o.getInt("code"),
            o.optBoolean("isDay", true), o.optInt("humidity"), o.optDouble("wind"),
            o.optJSONArray("hourly").mapObj(Hour::from), o.optJSONArray("daily").mapObj(Day::from), o.optString("tz"),
        )
    }
}

/** Resolved agenda entry (from ICS or local). */
data class CalEvent(
    val title: String,
    val start: Long,
    val end: Long,
    val allDay: Boolean,
    val location: String = "",
    val local: Boolean = false,
    /** Id of the local [Event] it comes from (0 = calendar feed). */
    val id: Long = 0,
) {
    fun toJson(): JSONObject = JSONObject().put("title", title).put("start", start).put("end", end)
        .put("allDay", allDay).put("location", location).put("local", local)
    companion object {
        fun from(o: JSONObject) = CalEvent(o.getString("title"), o.getLong("start"), o.getLong("end"),
            o.optBoolean("allDay"), o.optString("location"), o.optBoolean("local"))
    }
}

/**
 * A widget attached to an assistant message (Gemini-style result cards).
 * kind: alarm | reminder | event | timer | stopwatch | weather | info.
 * status: done | pending (waiting for "confirm") | cancelled | failed.
 * tool/args: the call to run on confirm; undoTool/undoArgs: how to revert a done card.
 */
data class Card(
    val id: Long, val kind: String, val title: String, val sub: String = "", val status: String = "done", val ref: Long = 0,
    val tool: String = "", val args: String = "", val undoTool: String = "", val undoArgs: String = "",
) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("kind", kind).put("title", title).put("sub", sub).put("status", status).put("ref", ref)
        .put("tool", tool).put("args", args).put("undoTool", undoTool).put("undoArgs", undoArgs)
    companion object {
        fun from(o: JSONObject) = Card(o.optLong("id"), o.optString("kind"), o.optString("title"), o.optString("sub"), o.optString("status", "done"),
            o.optLong("ref"), o.optString("tool"), o.optString("args"), o.optString("undoTool"), o.optString("undoArgs"))
    }
}

/** role: user | model. via: voice | text. ask: a pending question ("confirm" or a missing slot) shown with chips. */
data class ChatMsg(
    val role: String, val text: String, val ts: Long = System.currentTimeMillis(),
    val cards: List<Card> = emptyList(), val via: String = "text", val ask: String = "", val chips: List<String> = emptyList(),
) {
    fun toJson(): JSONObject = JSONObject().put("role", role).put("text", text).put("ts", ts).put("via", via).put("ask", ask)
        .put("cards", JSONArray().apply { cards.forEach { put(it.toJson()) } })
        .put("chips", JSONArray().apply { chips.forEach { put(it) } })
    companion object {
        fun from(o: JSONObject) = ChatMsg(o.getString("role"), o.getString("text"), o.optLong("ts"),
            o.optJSONArray("cards")?.let { a -> (0 until a.length()).map { Card.from(a.getJSONObject(it)) } } ?: emptyList(),
            o.optString("via", "text"), o.optString("ask"),
            o.optJSONArray("chips")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList())
    }
}

/** A finished assistant conversation, kept in chats.json until it is older than Settings.chatKeepDays. */
data class ChatArchive(val id: Long, val start: Long, val end: Long, val title: String, val msgs: List<ChatMsg>) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("start", start).put("end", end).put("title", title)
        .put("msgs", JSONArray().apply { msgs.forEach { put(it.toJson()) } })
    companion object {
        fun from(o: JSONObject) = ChatArchive(o.optLong("id"), o.optLong("start"), o.optLong("end"), o.optString("title"),
            o.optJSONArray("msgs")?.let { a -> (0 until a.length()).map { ChatMsg.from(a.getJSONObject(it)) } } ?: emptyList())
    }
}

data class Ringing(val id: Long, val label: String, val since: Long, val canSnooze: Boolean, val snoozeMin: Int, val timer: Boolean = false)

/** On-screen card. With taskIds it is a reminder alert (Done / Later buttons). */
data class Banner(
    val title: String,
    val text: String,
    val ts: Long = System.currentTimeMillis(),
    val taskIds: List<Long> = emptyList(),
)

data class AppState(
    val alarms: List<Alarm> = emptyList(),
    val tasks: List<Task> = emptyList(),
    val events: List<Event> = emptyList(),
    val settings: Settings = Settings(),
    val weather: Map<Long, Weather> = emptyMap(),
    val cal: List<CalEvent> = emptyList(),
    val calFetched: Long = 0,
    val weatherErr: String = "",
    val calErr: String = "",
    val todoistErr: String = "",
    val todoistSynced: Long = 0,
    val chat: List<ChatMsg> = emptyList(),
    val timers: List<TimerItem> = emptyList(),
    val stopwatch: Stopwatch = Stopwatch(),
    val ringing: Ringing? = null,
    val banner: Banner? = null,
    val thinking: Boolean = false,
    val lastAlarmEnd: Long = 0,
    val wakeReq: Long = 0,
) {
    val primaryWeather: Weather? get() = weather[settings.primary.id]

    fun toJson(): JSONObject = JSONObject()
        .put("v", 2)
        .put("alarms", alarms.toJsonArray { it.toJson() })
        .put("tasks", tasks.toJsonArray { it.toJson() })
        .put("events", events.toJsonArray { it.toJson() })
        .put("settings", settings.toJson())
        .put("weather", JSONObject().also { o -> weather.forEach { (k, v) -> o.put(k.toString(), v.toJson()) } })
        .put("cal", cal.toJsonArray { it.toJson() })
        .put("calFetched", calFetched)
        .put("chat", chat.takeLast(60).toJsonArray { it.toJson() })
        .put("timers", timers.toJsonArray { it.toJson() })
        .put("stopwatch", stopwatch.toJson())

    companion object {
        fun from(o: JSONObject): AppState {
            val settings = o.optJSONObject("settings")?.let { Settings.from(it) } ?: Settings()
            val w = HashMap<Long, Weather>()
            o.optJSONObject("weather")?.let { wo ->
                if (wo.has("fetched")) {
                    runCatching { w[settings.primary.id] = Weather.from(wo) } // v1
                } else wo.keys().forEach { k -> runCatching { w[k.toLong()] = Weather.from(wo.getJSONObject(k)) } }
            }
            return AppState(
                alarms = o.optJSONArray("alarms").mapObj { Alarm.from(it) },
                tasks = o.optJSONArray("tasks").mapObj { Task.from(it) },
                events = o.optJSONArray("events").mapObj { Event.from(it) },
                settings = settings,
                weather = w,
                cal = o.optJSONArray("cal").mapObj(CalEvent::from),
                calFetched = o.optLong("calFetched"),
                chat = o.optJSONArray("chat").mapObj(ChatMsg::from),
                timers = o.optJSONArray("timers").mapObj(TimerItem::from),
                stopwatch = Stopwatch.from(o.optJSONObject("stopwatch")),
            )
        }
    }
}

/** Home-screen widgets the user can arrange (Settings → Home screen). */
object HomeWidget {
    val ids = listOf("calendar", "reminders", "weather", "upnext", "events")
    fun name(id: String) = when (id) {
        "calendar" -> tr("Calendar", "Calendario"); "reminders" -> tr("Reminders", "Recordatorios"); "weather" -> tr("Weather", "Tiempo")
        "upnext" -> tr("Up next", "A continuación"); else -> tr("Events", "Eventos")
    }
    fun parse(s: String): List<List<String>> = s.split('|').map { r -> r.split(',').filter { it in ids } }.filter { it.isNotEmpty() }
    fun format(rows: List<List<String>>) = rows.filter { it.isNotEmpty() }.joinToString("|") { it.joinToString(",") }
    val presets = listOf(
        "calendar|reminders,weather", "weather|upnext", "calendar,weather|reminders", "weather,reminders|calendar", "upnext|weather", "calendar",
    )
}

/**
 * Pager pages, by id. CLOCK (clock only, optional, always first) and HOME are the same screen: swiping
 * between them zooms the clock. The rest can be hidden and reordered (Settings → Pages); Settings can't be hidden.
 */
object Page {
    const val CLOCK = "clock"; const val HOME = "home"; const val ALARMS = "alarms"; const val CALENDAR = "calendar"
    const val TIMERS = "timers"; const val AGENDA = "agenda"; const val WEATHER = "weather"; const val SETTINGS = "settings"
    val movable = listOf(ALARMS, CALENDAR, TIMERS, AGENDA, WEATHER, SETTINGS)
    const val DEFAULT = "alarms,calendar,timers,agenda,weather,settings"

    fun name(id: String) = when (id) {
        CLOCK -> tr("Clock only", "Solo reloj"); HOME -> tr("Home", "Inicio"); ALARMS -> tr("Alarms", "Alarmas")
        CALENDAR -> tr("Calendar", "Calendario"); TIMERS -> tr("Timers", "Temporizadores"); AGENDA -> tr("Reminders", "Recordatorios")
        WEATHER -> tr("Weather", "Tiempo"); else -> tr("Settings", "Ajustes")
    }

    /** (id, visible) for every movable page, in the user's order ("!" marks a hidden page). */
    fun entries(spec: String): List<Pair<String, Boolean>> {
        val seen = LinkedHashMap<String, Boolean>()
        spec.split(',').map { it.trim() }.forEach { e ->
            val id = e.removePrefix("!")
            if (id in movable && id !in seen) seen[id] = !e.startsWith("!") || id == SETTINGS
        }
        movable.filter { it !in seen }.forEach { seen[it] = true }
        return seen.map { it.key to it.value }
    }

    fun format(e: List<Pair<String, Boolean>>) = e.joinToString(",") { (id, v) -> if (v || id == SETTINGS) id else "!$id" }

    fun list(s: Settings): List<String> =
        (if (s.clockPage) listOf(CLOCK) else emptyList()) + HOME + entries(s.pages).filter { it.second }.map { it.first }

    /** Home view to show (on start = true: the "startView" setting, else the last one used). */
    fun home(s: Settings, start: Boolean): String {
        val v = if (start && s.startView != "last") s.startView else s.lastView
        return if (v == "clock" && s.clockPage) CLOCK else HOME
    }
}

/**
 * Split mode geometry, in pixels: a bar of the case covers the screen at 2/3 of its width (Tab K10 case:
 * centre 1280 px, 7 mm ≈ 60 px wide). Each pane keeps a 15 px safety margin from the bar.
 */
data class SplitGeo(val leftEnd: Int, val rightStart: Int, val barStart: Int, val barEnd: Int)

fun splitGeo(s: Settings, widthPx: Int): SplitGeo {
    val centre = widthPx * 2 / 3 + s.splitOffset
    val half = s.splitWidth / 2
    val margin = 15
    return SplitGeo(centre - half - margin, centre + half + margin, centre - half, centre + half)
}
