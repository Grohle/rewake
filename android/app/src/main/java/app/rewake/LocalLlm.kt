package app.rewake

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Local LLM via llama.cpp's llama-server, run as a separate process:
 *  - by default it stays loaded but dormant (0 % CPU while idle, prompt prefixes kept in the KV cache) so a
 *    request never waits for the model to load; with `llmIdleMin` > 0 it is killed after that idle time;
 *  - two slots: 0 = command → JSON actions (schema → GBNF grammar), 1 = short chat answers;
 *  - a crash can never take down the app or the alarms (different process); a watchdog restarts it.
 */
object LocalLlm {
    private const val TAG = "LocalLlm"
    @Volatile private var port = 0
    private val base get() = "http://127.0.0.1:$port"
    @Volatile private var proc: Process? = null
    @Volatile private var modelId: String? = null
    private val main = Handler(Looper.getMainLooper())
    private val killer = Runnable { stop() }
    @Volatile private var appCtx: Context? = null
    private val watchdog = object : Runnable {
        override fun run() {
            appCtx?.let { c ->
                if (keepLoaded()) {
                    if (available(c) && !running) prepare(c)
                    Voice.preload(c)
                    Speech.preload(c)
                }
            }
            main.postDelayed(this, 5 * 60_000L)
        }
    }

    fun keepLoaded() = Store.s.settings.llmIdleMin <= 0

    /** Called at app start: preloads the model when "always loaded" is on and keeps an eye on it. */
    fun boot(ctx: Context) {
        appCtx = ctx.applicationContext
        main.removeCallbacks(watchdog)
        main.postDelayed(watchdog, 20_000L)
    }

    val running: Boolean get() = proc?.isAlive == true

    private fun binary(ctx: Context) = File(ctx.applicationInfo.nativeLibraryDir, "libllama_server.so")

    fun available(ctx: Context): Boolean = binary(ctx).exists() && Models.llm(ctx) != null

    /** Starts (if needed) and warms the prompt cache in the background. Safe to call repeatedly. */
    fun prepare(ctx: Context) {
        if (!available(ctx)) return
        Thread { runCatching { ensure(ctx); warm() }.onFailure { Log.w(TAG, "prepare", it) } }.start()
    }

    @Synchronized
    private fun ensure(ctx: Context) {
        touch()
        val spec = Models.llm(ctx) ?: throw IllegalStateException("no local model")
        if (running && modelId == spec.id) return
        stop()
        port = java.net.ServerSocket(0).use { it.localPort } // free port: never collide with anything else
        val s = Store.s.settings
        val log = File(ctx.cacheDir, "llama-server.log")
        val pb = ProcessBuilder(
            binary(ctx).absolutePath,
            "-m", Models.path(ctx, spec.id).absolutePath,
            "--host", "127.0.0.1", "--port", port.toString(),
            "-c", "2048", "-np", "2", "-t", s.llmThreads.toString(), "-tb", s.llmThreads.toString(),
            // small RAM footprint for a 3 GB tablet: q8_0 KV cache (needs flash attention), small batches
            "-fa", "on", "-ctk", "q8_0", "-ctv", "q8_0", "-b", "512", "-ub", "128",
            "--jinja", "--no-webui",
        ).redirectErrorStream(true).redirectOutput(log)
        pb.environment()["HOME"] = ctx.filesDir.absolutePath
        proc = pb.start()
        modelId = spec.id
        // wait until healthy (model load ~4-5 s on Cortex-A53)
        val t0 = System.currentTimeMillis()
        while (System.currentTimeMillis() - t0 < 30_000) {
            if (proc?.isAlive != true) throw IllegalStateException("llama-server exited: " + log.readText().takeLast(300))
            if (runCatching { Http.get("$base/health", 1500).contains("ok") }.getOrDefault(false)) return
            Thread.sleep(250)
        }
        throw IllegalStateException("llama-server did not start")
    }

    /** Stops the server. Returns at once (often called from the UI): the process is reaped on a worker thread. */
    fun stop() {
        main.removeCallbacks(killer)
        val p = proc
        proc = null
        modelId = null
        if (p != null) Thread { p.runCatching { destroy(); if (!waitFor(2, java.util.concurrent.TimeUnit.SECONDS)) destroyForcibly() } }.apply { name = "llm-stop"; start() }
    }

    private fun touch() {
        main.removeCallbacks(killer)
        if (!keepLoaded()) main.postDelayed(killer, Store.s.settings.llmIdleMin * 60_000L)
    }

    // ------------------------------------------------------------------ prompt + schema

    // The fixed part goes first and the clock last: llama-server reuses the cached prefix, so only the
    // last line and the user's words are evaluated per request.
    private val actionPrompt =
        "You turn voice commands for a bedside alarm clock into JSON actions. " +
            "Times are already written as HH:MM and dates as YYYY-MM-DD: copy them exactly. Output only compact JSON. " +
            "If the text is not a request to set, change or cancel something, output {\"a\":[]}. Never invent tasks.\n" +
            "Examples:\n" +
            "'despiertame a las 07:00 entre semana y pon un temporizador de 5 minutos' -> " +
            "{\"a\":[{\"t\":\"alarm\",\"time\":\"07:00\",\"days\":\"weekdays\"},{\"t\":\"timer\",\"min\":5}]}\n" +
            "'recuerdame el 2026-12-19 a las 10:00 sacar la basura cada 15 minutos' -> " +
            "{\"a\":[{\"t\":\"remind\",\"title\":\"Sacar la basura\",\"date\":\"2026-12-19\",\"time\":\"10:00\",\"every_min\":15}]}\n" +
            "'para el cronometro y quita el temporizador' -> {\"a\":[{\"t\":\"stopwatch\",\"do\":\"stop\"},{\"t\":\"timer_cancel\"}]}\n" +
            "'que tal estas hoy' -> {\"a\":[]}\n"

    private fun system(): String = actionPrompt + "Now: " + LocalDateTime.now().format(DateTimeFormatter.ofPattern("EEEE yyyy-MM-dd HH:mm")) + "."

    private val S = JSONObject().put("type", "string")
    private val I = JSONObject().put("type", "integer")
    private val HM = JSONObject().put("type", "string").put("pattern", "^[0-2][0-9]:[0-5][0-9]$")
    private val DATE = JSONObject().put("type", "string").put("pattern", "^20[0-9][0-9]-[01][0-9]-[0-3][0-9]$")
    private fun en(vararg v: String) = JSONObject().put("type", "string").put("enum", JSONArray(v.toList()))

    private fun obj(t: String, props: Map<String, JSONObject>, req: List<String> = emptyList()): JSONObject {
        val p = JSONObject().put("t", JSONObject().put("const", t))
        props.forEach { (k, v) -> p.put(k, v) }
        return JSONObject().put("type", "object").put("properties", p)
            .put("required", JSONArray(listOf("t") + req)).put("additionalProperties", false)
    }

    private val types = mapOf(
        "alarm" to obj("alarm", mapOf("time" to HM, "days" to en("once", "daily", "weekdays", "weekends"), "label" to S), listOf("time")),
        "alarm_off" to obj("alarm_off", mapOf("time" to HM)),
        "timer" to obj("timer", mapOf("min" to I, "sec" to I, "label" to S)),
        "timer_cancel" to obj("timer_cancel", emptyMap()),
        "stopwatch" to obj("stopwatch", mapOf("do" to en("start", "stop", "reset", "lap")), listOf("do")),
        "remind" to obj("remind", mapOf("title" to S, "date" to DATE, "time" to HM, "every_min" to I), listOf("title")),
        "event" to obj("event", mapOf("title" to S, "date" to DATE, "start" to HM, "end" to HM), listOf("title", "date")),
    )

    /** Schema restricted to the action types the parser detected (more reliable for tiny models). */
    private fun schema(allowed: Collection<String>): JSONObject {
        val any = JSONArray((allowed.ifEmpty { types.keys }).mapNotNull { types[it] })
        return JSONObject().put("type", "object")
            .put("properties", JSONObject().put("a", JSONObject().put("type", "array").put("maxItems", 4).put("items", JSONObject().put("anyOf", any))))
            .put("required", JSONArray(listOf("a"))).put("additionalProperties", false)
    }

    private fun request(user: String, allowed: Collection<String>, maxTokens: Int): JSONObject = JSONObject()
        .put("id_slot", 0)
        .put("messages", JSONArray()
            .put(JSONObject().put("role", "system").put("content", system()))
            .put(JSONObject().put("role", "user").put("content", user)))
        .put("response_format", JSONObject().put("type", "json_schema")
            .put("json_schema", JSONObject().put("name", "actions").put("schema", schema(allowed))))
        .put("chat_template_kwargs", JSONObject().put("enable_thinking", false))
        .put("temperature", 0).put("max_tokens", maxTokens).put("cache_prompt", true)

    /** Pre-fills both slots' KV cache with their system prompts so real requests only add the user text. */
    private fun warm() {
        runCatching { Http.post("$base/v1/chat/completions", request("hola", emptyList(), 1).toString(), timeoutMs = 60_000) }
        runCatching { Http.post("$base/v1/chat/completions", chatRequest("hola", runCatching { Conversation.facts() }.getOrDefault(""), 1).toString(), timeoutMs = 60_000) }
    }

    // ------------------------------------------------------------------ chat (no actions)

    // Static part first (instructions + examples, cached in slot 1), then the facts, with the clock last.
    private fun chatSystem(spanish: Boolean) = if (spanish)
        "Eres Rewake, el asistente de voz de un despertador de mesilla. Responde SIEMPRE en español de España, " +
            "con una o dos frases cortas, cálidas y naturales, como si hablaras. Sin listas, sin emojis, sin markdown. " +
            "Usa solo los datos de abajo; si no lo sabes, dilo en pocas palabras. En este modo no puedes cambiar nada: " +
            "si te piden una alarma, temporizador o recordatorio, di que te lo pidan directamente, por ejemplo «pon una alarma a las siete».\n" +
            "Datos:\n"
    else
        "You are Rewake, the voice assistant of a bedside alarm clock. Always answer in English, in one or two short, " +
            "warm, natural spoken sentences. No lists, no emoji, no markdown. Use only the facts below; if you don't know, say so briefly. " +
            "You cannot change anything in this mode: if the user wants an alarm, timer or reminder, tell them to ask for it directly, " +
            "for example 'set an alarm at seven'.\n" +
            "Facts:\n"

    private fun chatRequest(user: String, facts: String, maxTokens: Int): JSONObject = JSONObject()
        .put("id_slot", 1)
        .put("messages", JSONArray()
            .put(JSONObject().put("role", "system").put("content", chatSystem(I18n.spanish) + facts))
            .put(JSONObject().put("role", "user").put("content", user)))
        .put("chat_template_kwargs", JSONObject().put("enable_thinking", false))
        .put("temperature", 0.5).put("top_p", 0.9).put("max_tokens", maxTokens).put("cache_prompt", true)

    /** Short conversational answer grounded on [facts] (clock state). */
    fun chat(ctx: Context, text: String, facts: String): String {
        ensure(ctx)
        touch()
        val res = JSONObject(Http.post("$base/v1/chat/completions", chatRequest(text, facts, 64).toString(), timeoutMs = 90_000))
        touch()
        return res.getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content")
            .replace(Regex("(?s)<think>.*?</think>"), "").replace(Regex("[*#_`]"), "")
            .replace(Regex("^\\s*(Rewake|Asistente|Assistant)\\s*:\\s*", RegexOption.IGNORE_CASE), "").trim()
    }

    /** Runs a (canonicalized) command and returns the parsed actions. */
    fun run(ctx: Context, text: String, allowed: Collection<String>): List<CommandParser.Action> {
        ensure(ctx)
        touch()
        val res = JSONObject(Http.post("$base/v1/chat/completions", request(text, allowed, 120).toString(), timeoutMs = 90_000))
        val content = res.getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content")
        touch()
        val arr = JSONObject(content).optJSONArray("a") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { toAction(arr.getJSONObject(it)) }
    }

    /** Compact JSON -> Tools call. */
    private fun toAction(o: JSONObject): CommandParser.Action? {
        fun a(tool: String, vararg kv: Pair<String, Any?>) =
            CommandParser.Action(tool, JSONObject().apply { kv.forEach { (k, v) -> if (v != null && v != "") put(k, v) } })
        return when (o.optString("t")) {
            "alarm" -> a("create_alarm", "time" to o.optString("time"), "label" to o.optString("label"),
                "days" to when (o.optString("days")) { "daily" -> "daily"; "weekdays" -> "weekdays"; "weekends" -> "weekends"; else -> null })
            "alarm_off" -> {
                val t = o.optString("time")
                val al = Store.s.alarms.firstOrNull { "%02d:%02d".format(it.hour, it.minute) == t } ?: AlarmScheduler.nextOverall(Store.s.alarms)?.first
                al?.let { a("update_alarm", "id" to it.id, "enabled" to false) }
            }
            "timer" -> a("start_timer", "minutes" to o.optInt("min"), "seconds" to o.optInt("sec"), "label" to o.optString("label"))
            "timer_cancel" -> a("cancel_timer")
            "stopwatch" -> a("stopwatch", "action" to o.optString("do", "start"))
            "remind" -> a("create_reminder", "title" to o.optString("title"), "date" to o.optString("date"), "time" to o.optString("time"),
                "repeat_minutes" to o.optInt("every_min").takeIf { it > 0 })
            "event" -> a("create_event", "title" to o.optString("title"), "date" to o.optString("date"),
                "start" to o.optString("start"), "end" to o.optString("end"))
            else -> null
        }
    }
}
