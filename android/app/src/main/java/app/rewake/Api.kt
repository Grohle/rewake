package app.rewake

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.ZoneId
import java.time.ZonedDateTime

/** JSON API for remote control (web panel, remote app, CLI). */
object Api {
    private fun ok(ctx: Context) = RemoteServer.Res.json(state(ctx))

    fun handle(ctx: Context, method: String, path: String, q: Map<String, String>, b: JSONObject): RemoteServer.Res {
        if (method == "GET") return when (path) {
            "state" -> ok(ctx)
            "geocode" -> RemoteServer.Res.json(JSONArray().also { arr ->
                WeatherApi.geocode(q["q"].orEmpty()).forEach {
                    arr.put(JSONObject().put("name", it.name).put("region", it.region).put("country", it.country)
                        .put("lat", it.lat).put("lon", it.lon).put("tz", it.tz))
                }
            })
            "timezones" -> RemoteServer.Res.json(JSONArray(ZoneId.getAvailableZoneIds().filter { '/' in it && !it.startsWith("Etc") }.sorted()))
            "chats" -> RemoteServer.Res.json(ChatHistory.list.value.toJsonArray { it.toJson() })
            "tools" -> RemoteServer.Res.json(Tools.all.toJsonArray { JSONObject().put("name", it.name).put("description", it.description).put("schema", it.schema(false)) })
            else -> RemoteServer.Res.text(tr("Not found", "No encontrado"), 404)
        }
        if (method != "POST") return RemoteServer.Res.text(tr("Method not allowed", "Método no permitido"), 405)
        when (path) {
            "alarm" -> {
                val base = Store.s.alarms.find { it.id == b.optLong("id") }
                val a = if (base != null) Alarm.from(b, base) else Alarm.from(b, Alarm(0, 7, 0, snoozeMin = Store.s.settings.snoozeMin))
                Store.upsertAlarm(a.copy(snoozeAt = if (b.has("snoozeAt")) a.snoozeAt else 0))
            }
            "alarm/delete" -> Store.deleteAlarm(b.getLong("id"))
            "task" -> {
                val base = Store.s.tasks.find { it.id == b.optLong("id") }
                val t = if (base != null) Task.from(b, base) else Task.from(b)
                if (t.title.isNotBlank()) Store.upsertTask(t)
            }
            "task/delete" -> Store.deleteTask(b.getLong("id"))
            "task/toggle" -> Store.toggleTask(b.getLong("id"))
            "task/clear" -> Store.clearDoneTasks()
            "task/later" -> Reminders.later(ids(b), b.optInt("minutes", 10))
            "task/done" -> Reminders.done(ctx, ids(b))
            "banner/dismiss" -> Store.transient { it.copy(banner = null) }
            "todoist/sync" -> Refresher.kickTodoist()
            "voice/file" -> {
                val (heard, reply) = Voice.transcribeFile(ctx, java.io.File(ctx.filesDir, b.getString("name")))
                return RemoteServer.Res.json(JSONObject().put("heard", heard).put("reply", reply))
            }
            "model/download" -> Models.download(ctx, b.getString("id"))
            "model/delete" -> { LocalLlm.stop(); Models.delete(ctx, b.getString("id")) }
            "timer/start" -> Timers.start(ctx, b.optLong("seconds", 60) * 1000, b.optString("label"))
            "timer/cancel" -> if (b.has("id")) Timers.cancel(ctx, b.getLong("id")) else Timers.cancelAll(ctx)
            "timer/pause" -> Timers.pause(ctx, b.getLong("id"))
            "timer/resume" -> Timers.resume(ctx, b.getLong("id"))
            "stopwatch" -> when (b.optString("action")) { "start" -> Timers.swStart(); "stop" -> Timers.swStop(); "reset" -> Timers.swReset(); "lap" -> Timers.swLap() }
            "voice" -> { val reply = Voice.handleText(ctx, b.optString("text"), b.optString("via", "text")); return RemoteServer.Res.json(state(ctx).put("reply", reply)) }
            "say" -> {
                // diagnostics: synthesize (and optionally play) a sentence with the offline voice
                val f = java.io.File(ctx.cacheDir, "say.wav")
                val (ms, audioMs) = Speech.synthToFile(ctx, b.optString("text"), f)
                if (b.optBoolean("play", true)) Speech.say(ctx, b.optString("text"))
                return RemoteServer.Res.json(JSONObject().put("synth_ms", ms).put("audio_ms", audioMs).put("voice", Models.ttsFor(ctx)?.id))
            }
            "event" -> {
                val base = Store.s.events.find { it.id == b.optLong("id") }
                val e = if (base != null) Event.from(b, base) else Event.from(b)
                if (e.title.isNotBlank() && e.date.isNotBlank()) Store.upsertEvent(e)
            }
            "event/delete" -> Store.deleteEvent(b.getLong("id"))
            "location" -> Store.addLocation(
                Loc(newId(), b.getString("name"), b.optString("region"), b.getDouble("lat"), b.getDouble("lon"), b.optString("tz")),
                b.optBoolean("primary", false),
            ).also { if (b.optBoolean("useTz") && b.optString("tz").isNotBlank()) Store.updateSettings { it.copy(timezone = b.getString("tz")) } }
            "location/delete" -> Store.removeLocation(b.getLong("id"))
            "location/primary" -> Store.makePrimary(b.getLong("id"))
            "settings" -> {
                if (b.has("timezone") && b.getString("timezone").isNotBlank()) ZoneId.of(b.getString("timezone"))
                Store.updateSettings { Settings.from(b, it) }
            }
            "ring" -> AlarmService.start(ctx, b.optLong("id", AlarmService.TEST_ID))
            "stop" -> AlarmService.send(ctx, AlarmService.STOP)
            "snooze" -> AlarmService.send(ctx, AlarmService.SNOOZE, b.optInt("minutes", 0))
            "refresh" -> Refresher.kickAll()
            "wake" -> Store.requestWake()
            "message" -> {
                Store.transient { it.copy(banner = Banner(b.optString("title").ifBlank { tr("Message", "Mensaje") }, b.getString("text"))) }
                Store.requestWake()
            }
            "preview" -> Sounds.preview(ctx, b.optString("sound", "builtin:amanecer"))
            "preview/stop" -> Sounds.stopPreview()
            "assistant" -> {
                val reply = Assistant.ask(ctx, b.optString("text"))
                return RemoteServer.Res.json(state(ctx).put("reply", reply))
            }
            "assistant/clear" -> Store.clearChat()
            "chat/delete" -> ChatHistory.delete(b.getLong("id"))
            else -> return RemoteServer.Res.text(tr("Not found", "No encontrado"), 404)
        }
        return ok(ctx)
    }

    private fun ids(b: JSONObject): List<Long> =
        b.optJSONArray("ids")?.let { a -> (0 until a.length()).map { a.getLong(it) } }
            ?: listOfNotNull(b.optLong("id").takeIf { it != 0L })
            .ifEmpty { Store.s.banner?.taskIds ?: emptyList() }

    /** Name shown in the remote app: the one set in Settings, else the Tailscale name, else "Rewake". */
    fun name(ctx: Context): String = Store.s.settings.deviceName.ifBlank {
        TailscaleInfo.read(ctx).second.substringBefore('.').takeIf { it.isNotBlank() && it != "localhost" }
            ?.replaceFirstChar { it.uppercase() } ?: "Rewake"
    }

    /** Stable id, so the remote app can tell a clock found on the network from one it already has. */
    fun deviceId(ctx: Context): String = runCatching {
        android.provider.Settings.Secure.getString(ctx.contentResolver, android.provider.Settings.Secure.ANDROID_ID)
    }.getOrNull().orEmpty()

    /** GET /api/info: public part (name, version, whether a token is needed) and, when authorised, a short status. */
    fun info(ctx: Context, authed: Boolean): JSONObject {
        val st = Store.s
        val s = st.settings
        val o = JSONObject().put("app", "rewake").put("name", name(ctx)).put("id", deviceId(ctx)).put("version", BuildConfig.VERSION_NAME)
            .put("needsToken", s.token.isNotBlank()).put("auth", authed)
        if (!authed) return o
        val now = ZonedDateTime.now()
        val next = AlarmScheduler.nextOverall(st.alarms, now)
        val w = st.weather[s.primary.id]
        val th = app.rewake.ui.ClockStyle.theme(s.clockTheme)
        return o.put("now", System.currentTimeMillis()).put("tz", ZoneId.systemDefault().id)
            .put("time", Fmt.time(now.toLocalTime(), s.use24h)).put("use24h", s.use24h)
            .put("nextAlarm", next?.let { JSONObject().put("text", Fmt.nextAlarm(it.second, s.use24h, now)).put("label", it.first.label).put("at", it.second.toInstant().toEpochMilli()) })
            .put("alarmsOn", st.alarms.count { it.enabled })
            .put("pending", st.tasks.count { !it.done })
            .put("timers", st.timers.size)
            .put("ringing", st.ringing?.let { JSONObject().put("label", it.label).put("snoozeMin", it.snoozeMin) })
            .put("banner", st.banner?.title)
            .put("battery", Battery.info(ctx))
            .put("weather", w?.let { JSONObject().put("temp", it.temp).put("code", it.code).put("place", s.primary.name) })
            .put("face", JSONObject().put("theme", s.clockTheme).put("body", s.clockBody.ifBlank { th.body }).put("bg", s.clockBg.ifBlank { th.bg }))
            .put("layout", s.layout)
    }

    /** Lists the panel needs to draw the same choices as the tablet's Settings. */
    private fun meta(): JSONObject = JSONObject()
        .put("themes", app.rewake.ui.ClockStyle.themes.toJsonArray { JSONObject().put("id", it.id).put("name", tr(it.en, it.es)).put("body", it.body).put("bg", it.bg) })
        .put("bodies", app.rewake.ui.ClockStyle.bodies.toJsonArray { it })
        .put("backgrounds", app.rewake.ui.ClockStyle.backgrounds.toJsonArray { it })
        .put("widgets", HomeWidget.ids.toJsonArray { JSONObject().put("id", it).put("name", HomeWidget.name(it)) })
        .put("presets", HomeWidget.presets.toJsonArray { it })
        .put("pages", (listOf(Page.CLOCK, Page.HOME) + Page.movable).toJsonArray { JSONObject().put("id", it).put("name", Page.name(it)) })

    fun state(ctx: Context): JSONObject {
        val st = Store.s
        val now = ZonedDateTime.now()
        val next = AlarmScheduler.nextOverall(st.alarms, now)
        val zone = ZoneId.systemDefault()
        return JSONObject()
            .put("now", System.currentTimeMillis())
            .put("tz", zone.id)
            .put("alarms", st.alarms.sortedBy { it.hour * 60 + it.minute }.toJsonArray { a ->
                a.toJson().put("next", AlarmScheduler.next(a, now)?.toInstant()?.toEpochMilli())
            })
            .put("nextAlarm", next?.let {
                JSONObject().put("id", it.first.id).put("at", it.second.toInstant().toEpochMilli())
                    .put("text", Fmt.nextAlarm(it.second, st.settings.use24h, now)).put("label", it.first.label)
            })
            .put("tasks", st.tasks.toJsonArray { it.toJson() })
            .put("events", st.events.sortedWith(compareBy({ it.date }, { it.start })).toJsonArray { it.toJson() })
            .put("agenda", Agenda.items(st, System.currentTimeMillis(), 8).toJsonArray { it.toJson() })
            .put("settings", st.settings.toJson(secrets = false))
            .put("weather", JSONObject().also { o -> st.weather.forEach { (k, v) -> o.put(k.toString(), v.toJson()) } })
            .put("weatherErr", st.weatherErr)
            .put("calErr", st.calErr)
            .put("battery", Battery.info(ctx))
            .put("timers", st.timers.toJsonArray { it.toJson().put("left", it.left()) })
            .put("models", Models.all.toJsonArray { m ->
                JSONObject().put("id", m.id).put("kind", m.kind).put("name", m.name).put("sizeMb", m.sizeMb).put("note", m.note)
                    .put("installed", Models.installed(ctx, m.id)).put("progress", Models.progress.value[m.id] ?: JSONObject.NULL)
                    .put("active", m.kind == "stt" || st.settings.llmModel == m.id)
            })
            .put("voice", Voice.state.value.let { JSONObject().put("phase", it.phase.name).put("heard", it.heard).put("reply", it.reply) })
            .put("llmRunning", LocalLlm.running)
            .put("stopwatch", st.stopwatch.toJson().put("elapsed", st.stopwatch.elapsed()))
            .put("banner", st.banner?.let { JSONObject().put("title", it.title).put("text", it.text).put("taskIds", it.taskIds.toJsonArray { id -> id }) })
            .put("todoist", JSONObject().put("connected", st.settings.todoistToken.isNotBlank()).put("error", st.todoistErr).put("synced", st.todoistSynced))
            .put("tailscale", TailscaleInfo.read(ctx).let { JSONObject().put("ip", it.first).put("name", it.second) })
            .put("repeatOptions", Reminders.repeatOptions.toJsonArray { m -> JSONObject().put("min", m).put("label", Reminders.repeatLabel(m)) })
            .put("chat", st.chat.takeLast(30).toJsonArray { it.toJson() })
            .put("thinking", st.thinking)
            .put("ringing", st.ringing?.let { JSONObject().put("id", it.id).put("label", it.label).put("since", it.since).put("snoozeMin", it.snoozeMin) })
            .put("sounds", Sounds.list(ctx).toJsonArray { JSONArray().put(it.first).put(it.second) })
            .put("ips", RemoteServer.addresses().toJsonArray { it })
            .put("version", BuildConfig.VERSION_NAME)
            .put("name", name(ctx))
            .put("meta", meta())
            .put("chatCount", ChatHistory.list.value.size)
    }
}
