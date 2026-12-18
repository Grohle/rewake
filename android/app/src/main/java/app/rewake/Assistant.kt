package app.rewake

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * AI assistant with access to the clock's tools.
 * Providers: Gemini (Google AI Studio API), OpenAI-compatible (OpenAI, OpenRouter,
 * Ollama, LiteLLM...) or "bridge" (Gemini CLI with your account on your server, via Tailscale).
 */
object Assistant {
    private const val MAX_STEPS = 8

    private fun systemPrompt(): String {
        val st = Store.s
        val now = ZonedDateTime.now()
        val next = AlarmScheduler.nextOverall(st.alarms, now)
        val nowTxt = now.format(DateTimeFormatter.ofPattern(if (I18n.spanish) "EEEE d 'de' MMMM yyyy, HH:mm" else "EEEE, MMMM d yyyy, HH:mm", I18n.locale))
        val lang = if (I18n.spanish) "Spanish" else "English"
        return """
            You are the assistant of Rewake, a bedside smart alarm clock (a repurposed tablet). Reply in $lang
            (or in the language the user writes in), short and clear, like Siri but genuinely useful for planning.
            It is now $nowTxt (time zone ${ZoneId.systemDefault().id}). Primary location: ${st.settings.primary.name}.
            Next alarm: ${next?.let { "${it.first.label} ${Fmt.nextAlarm(it.second, true)}" } ?: "none"}.
            You have tools to read and change the clock's alarms, reminders, agenda, weather and settings.
            Use them when the user asks for something concrete. To plan a day, check agenda, reminders and weather,
            propose a plan and, when asked or obvious, create the reminders/alarms. Confirm what you changed.
            Never invent ids: look them up first. Dates are YYYY-MM-DD and times HH:MM (24 h).
            Your answer is shown next to cards for what you changed and may be read aloud: keep it to one to three
            short sentences, no markdown or emoji, unless the user asks for a plan or a list. Small talk is fine: be warm and brief.
        """.trimIndent()
    }

    /** Tool calls made during the current ask(), turned into chat cards. */
    private val made = ArrayList<Card>()

    private fun callTool(ctx: Context, name: String, args: JSONObject): String {
        val out = Tools.call(ctx, name, args)
        runCatching { Conversation.cardFor(name, args, runCatching { JSONObject(out) }.getOrNull()) }.getOrNull()?.let { synchronized(made) { made += it } }
        return out
    }

    /** [addUser] = false when the caller (Conversation) already added the user's message. */
    @Synchronized
    fun ask(ctx: Context, text: String, audioWav: ByteArray? = null, addUser: Boolean = true): String {
        val s = Store.s.settings
        val history = Store.s.chat.takeLast(17).let { if (!addUser && it.lastOrNull()?.role == "user") it.dropLast(1) else it }.takeLast(16)
        synchronized(made) { made.clear() }
        if (addUser) Store.addChat(ChatMsg("user", text.ifBlank { tr("🎤 (voice message)", "🎤 (mensaje de voz)") }))
        Store.transient { it.copy(thinking = true) }
        val reply = try {
            when (s.aiProvider) {
                "openai" -> openai(ctx, s, history, text)
                "bridge" -> bridge(s, history, text)
                else -> gemini(ctx, s, history, text, audioWav)
            }
        } catch (e: Exception) {
            "⚠️ " + (e.message ?: e.javaClass.simpleName).take(400)
        } finally {
            Store.transient { it.copy(thinking = false) }
        }
        Store.addChat(ChatMsg("assistant", reply, cards = synchronized(made) { made.toList() }))
        return reply
    }

    // ---------------- Gemini
    private fun gemini(ctx: Context, s: Settings, history: List<ChatMsg>, text: String, audio: ByteArray?): String {
        if (s.aiKey.isBlank()) throw IllegalStateException(tr("Missing Gemini API key (Settings → AI assistant). Get one for free at aistudio.google.com with your account.", "Falta la clave de API de Gemini (Ajustes → Asistente IA). Se obtiene gratis en aistudio.google.com con tu cuenta."))
        val url = "https://generativelanguage.googleapis.com/v1beta/models/${s.aiModel}:generateContent"
        val contents = JSONArray()
        history.forEach { m ->
            contents.put(JSONObject().put("role", if (m.role == "user") "user" else "model")
                .put("parts", JSONArray().put(JSONObject().put("text", m.text))))
        }
        val parts = JSONArray()
        if (text.isNotBlank()) parts.put(JSONObject().put("text", text))
        if (audio != null) {
            parts.put(JSONObject().put("inline_data", JSONObject().put("mime_type", "audio/wav")
                .put("data", Base64.encodeToString(audio, Base64.NO_WRAP))))
            if (text.isBlank()) parts.put(JSONObject().put("text", "(The user spoke; answer what the audio says.)"))
        }
        contents.put(JSONObject().put("role", "user").put("parts", parts))
        val tools = JSONArray().put(JSONObject().put("functionDeclarations", Tools.all.toJsonArray {
            JSONObject().put("name", it.name).put("description", it.description).apply {
                if (it.params.isNotEmpty()) put("parameters", it.schema(gemini = true))
            }
        }))
        repeat(MAX_STEPS) {
            val req = JSONObject()
                .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt()))))
                .put("contents", contents).put("tools", tools)
            val res = JSONObject(Http.post(url, req.toString(), mapOf("x-goog-api-key" to s.aiKey)))
            val cand = res.optJSONArray("candidates")?.optJSONObject(0)
                ?: throw RuntimeException(res.optJSONObject("promptFeedback")?.toString() ?: "empty response")
            val content = cand.optJSONObject("content") ?: return "(no answer: ${cand.optString("finishReason")})"
            val ps = content.optJSONArray("parts") ?: JSONArray()
            val calls = (0 until ps.length()).mapNotNull { ps.optJSONObject(it)?.optJSONObject("functionCall") }
            if (calls.isEmpty()) {
                return (0 until ps.length()).mapNotNull { ps.optJSONObject(it)?.optString("text")?.takeIf { t -> t.isNotBlank() } }
                    .joinToString("\n").trim().ifBlank { "(no text)" }
            }
            contents.put(content)
            val resp = JSONArray()
            calls.forEach { c ->
                val out = callTool(ctx, c.getString("name"), c.optJSONObject("args") ?: JSONObject())
                resp.put(JSONObject().put("functionResponse", JSONObject().put("name", c.getString("name"))
                    .put("response", JSONObject().put("resultado", runCatching { JSONObject(out) as Any }.getOrElse { runCatching { JSONArray(out) as Any }.getOrDefault(out) }))))
            }
            contents.put(JSONObject().put("role", "user").put("parts", resp))
        }
        return tr("I did several steps; please review the changes.", "He hecho varios pasos; revisa los cambios.")
    }

    // ---------------- OpenAI-compatible
    private fun openai(ctx: Context, s: Settings, history: List<ChatMsg>, text: String): String {
        val base = s.aiBase.ifBlank { "https://api.openai.com/v1" }.trimEnd('/')
        val msgs = JSONArray().put(JSONObject().put("role", "system").put("content", systemPrompt()))
        history.forEach { msgs.put(JSONObject().put("role", if (m(it)) "user" else "assistant").put("content", it.text)) }
        if (text.isBlank()) throw IllegalStateException(tr("Voice is only available with Gemini; please type your message.", "La voz solo está disponible con Gemini; escribe el mensaje."))
        msgs.put(JSONObject().put("role", "user").put("content", text))
        val tools = Tools.all.toJsonArray {
            JSONObject().put("type", "function").put("function", JSONObject().put("name", it.name)
                .put("description", it.description).put("parameters", it.schema(gemini = false)))
        }
        val headers = if (s.aiKey.isNotBlank()) mapOf("Authorization" to "Bearer ${s.aiKey}") else emptyMap()
        repeat(MAX_STEPS) {
            val req = JSONObject().put("model", s.aiModel).put("messages", msgs).put("tools", tools)
            val res = JSONObject(Http.post("$base/chat/completions", req.toString(), headers))
            val msg = res.getJSONArray("choices").getJSONObject(0).getJSONObject("message")
            val calls = msg.optJSONArray("tool_calls")
            if (calls == null || calls.length() == 0) return msg.optString("content").trim().ifBlank { "(no text)" }
            msgs.put(msg)
            for (i in 0 until calls.length()) {
                val c = calls.getJSONObject(i)
                val f = c.getJSONObject("function")
                val args = runCatching { JSONObject(f.optString("arguments", "{}")) }.getOrDefault(JSONObject())
                msgs.put(JSONObject().put("role", "tool").put("tool_call_id", c.optString("id"))
                    .put("content", callTool(ctx, f.getString("name"), args)))
            }
        }
        return tr("I did several steps; please review the changes.", "He hecho varios pasos; revisa los cambios.")
    }

    private fun m(c: ChatMsg) = c.role == "user"

    // ---------------- Bridge (Gemini CLI on your server)
    private fun bridge(s: Settings, history: List<ChatMsg>, text: String): String {
        if (s.aiBridge.isBlank()) throw IllegalStateException(tr("Set the bridge URL (Settings → AI assistant).", "Configura la URL del puente (Ajustes → Asistente IA)."))
        if (text.isBlank()) throw IllegalStateException(tr("The bridge only supports text.", "El puente solo admite texto."))
        val req = JSONObject().put("prompt", text).put("system", systemPrompt())
            .put("history", history.toJsonArray { it.toJson() })
        val headers = if (s.aiKey.isNotBlank()) mapOf("Authorization" to "Bearer ${s.aiKey}") else emptyMap()
        return JSONObject(Http.post(s.aiBridge, req.toString(), headers, 300_000)).optString("reply").trim().ifBlank { "(no answer)" }
    }
}

/** Voice recording to 16 kHz mono WAV (sent to Gemini). */
object VoiceRecorder {
    private const val SR = 16000
    @Volatile private var rec: AudioRecord? = null
    @Volatile private var running = false
    private var data = ByteArrayOutputStream()
    private var thread: Thread? = null

    val isRecording get() = running

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (running) return true
        val min = AudioRecord.getMinBufferSize(SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val r = runCatching {
            AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, min * 4)
        }.getOrNull() ?: return false
        if (r.state != AudioRecord.STATE_INITIALIZED) { r.release(); return false }
        data = ByteArrayOutputStream()
        rec = r
        running = true
        r.startRecording()
        thread = Thread {
            val buf = ByteArray(min)
            while (running && data.size() < SR * 2 * 60) {
                val n = r.read(buf, 0, buf.size)
                if (n > 0) data.write(buf, 0, n)
            }
        }.apply { start() }
        return true
    }

    fun stop(): ByteArray? {
        if (!running) return null
        running = false
        thread?.join(500)
        rec?.runCatching { stop(); release() }
        rec = null
        val pcm = data.toByteArray()
        if (pcm.size < SR) return null // < 0.5 s
        val out = ByteArrayOutputStream()
        fun le32(v: Int) { out.write(v and 255); out.write((v shr 8) and 255); out.write((v shr 16) and 255); out.write((v shr 24) and 255) }
        fun le16(v: Int) { out.write(v and 255); out.write((v shr 8) and 255) }
        out.write("RIFF".toByteArray()); le32(36 + pcm.size); out.write("WAVE".toByteArray())
        out.write("fmt ".toByteArray()); le32(16); le16(1); le16(1); le32(SR); le32(SR * 2); le16(2); le16(16)
        out.write("data".toByteArray()); le32(pcm.size); out.write(pcm)
        return out.toByteArray()
    }

    fun cancel() { running = false; rec?.runCatching { stop(); release() }; rec = null }
}
