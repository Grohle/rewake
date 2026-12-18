package app.rewake

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer

/**
 * Offline voice pipeline:
 *   tap -> Vosk streaming STT (stops itself on silence) -> deterministic parser (instant)
 *       -> local LLM (llama-server, constrained JSON) for what the parser can't resolve
 *       -> cloud assistant (if configured) for open-ended requests -> execute tools -> short reply.
 * Nothing runs until the user taps: the microphone, Vosk and the LLM are all idle/unloaded otherwise.
 */
object Voice {
    enum class Phase { IDLE, LISTENING, THINKING, SPEAKING, DONE, ERROR }

    /** since = when this voice/chat session started: the overlay shows the chat messages after it. */
    data class State(
        val phase: Phase = Phase.IDLE, val partial: String = "", val heard: String = "", val reply: String = "",
        val level: Float = 0f, val since: Long = 0, val via: String = "voice", val follow: Boolean = false,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> get() = _state

    private const val SR = 16000
    /** Mean peak level of speech below which it counts as whispering / speaking softly. */
    private const val SOFT_LEVEL = 0.10f
    @Volatile private var lastSoft = false

    /** Alexa-style whisper: at night (Settings → Night mode hours) or when the user spoke softly. */
    private fun whisperNow(): Boolean {
        val s = Store.s.settings
        return s.whisper && (lastSoft || Night.isNight(java.time.LocalTime.now(), s))
    }
    private const val TAG = "Voice"
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var listening = false
    @Volatile private var model: Model? = null
    @Volatile private var modelId: String? = null
    private val unloadModel = Runnable { runCatching { model?.close() }; model = null; modelId = null }
    private var idleToken = 0L

    fun canListen(ctx: Context) = Models.sttFor(ctx) != null

    /** Keeps the speech model in RAM ("always loaded" mode) so the first words are recognised at once. */
    fun preload(ctx: Context) {
        val spec = Models.sttFor(ctx) ?: return
        if (modelId == spec.id || listening) return
        Thread {
            runCatching {
                LibVosk.setLogLevel(LogLevel.WARNINGS)
                val m = Model(Models.path(ctx, spec.id).absolutePath)
                if (modelId != spec.id && !listening) { runCatching { model?.close() }; model = m; modelId = spec.id } else m.close()
            }.onFailure { Log.w(TAG, "preload", it) }
        }.apply { name = "vosk-preload"; start() }
    }

    private fun scheduleUnload() {
        main.removeCallbacks(unloadModel)
        if (!LocalLlm.keepLoaded()) main.postDelayed(unloadModel, Store.s.settings.llmIdleMin * 60_000L)
    }

    private fun sessionStart() = _state.value.since.takeIf { _state.value.phase != Phase.IDLE && it > 0 } ?: System.currentTimeMillis()

    /** Closes the overlay: stops the mic and any speech. */
    fun dismiss() { listening = false; Speech.stop(); idleToken++; _state.value = State() }

    /** Tap anywhere while it listens: stop recording now and answer what was said. */
    fun stopListening() { listening = false }

    /** Tap while it talks: cut the spoken reply (and don't re-open the mic). */
    fun stopSpeaking() {
        Speech.stop()
        if (_state.value.phase == Phase.SPEAKING) done(_state.value.reply, true, "")
    }

    /** Starts listening (tap on the voice button / mic). [follow] = automatic follow-up after a spoken question. */
    fun start(ctx: Context, follow: Boolean = false) {
        if (listening) { listening = false; return } // second tap = stop now
        Speech.stop()
        val spec = Models.sttFor(ctx) ?: run {
            _state.value = State(Phase.ERROR, reply = tr("Download a voice model in Settings → Voice & AI.", "Descarga un modelo de voz en Ajustes → Voz e IA."), since = sessionStart())
            scheduleIdle(6000)
            return
        }
        Haptics.click()
        LocalLlm.prepare(ctx) // loads + warms the LLM in parallel while the user speaks
        listening = true
        idleToken++
        _state.value = State(Phase.LISTENING, since = sessionStart(), via = "voice", follow = follow)
        Thread { listen(ctx, spec, follow) }.apply { name = "voice"; start() }
    }

    /** Typed message or chip tap (runs in the background). */
    fun submit(ctx: Context, text: String, via: String = "text") {
        if (text.isBlank()) return
        if (via != "voice") lastSoft = false
        listening = false
        Speech.stop()
        Thread { respond(ctx, text, via) }.apply { name = "assistant"; start() }
    }

    @SuppressLint("MissingPermission")
    private fun listen(ctx: Context, spec: Models.Spec, follow: Boolean) {
        var rec: AudioRecord? = null
        var recognizer: Recognizer? = null
        try {
            main.removeCallbacks(unloadModel)
            // 1) Start recording immediately so the first words are never lost…
            val min = AudioRecord.getMinBufferSize(SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, SR))
            if (rec.state != AudioRecord.STATE_INITIALIZED) throw IllegalStateException("mic")
            rec.startRecording()
            // 2) …while the Vosk model loads in parallel (first use after idle ~ several seconds).
            val loaded = java.util.concurrent.atomic.AtomicReference<Model?>(if (modelId == spec.id) model else null)
            if (loaded.get() == null) Thread {
                LibVosk.setLogLevel(LogLevel.WARNINGS)
                runCatching { model?.close() }
                val m = Model(Models.path(ctx, spec.id).absolutePath)
                model = m; modelId = spec.id; loaded.set(m)
            }.start()
            val pending = ArrayList<ByteArray>()
            val buf = ByteArray(3200) // 100 ms
            val t0 = System.currentTimeMillis()
            var text = ""
            var lastPartial = ""
            var lastChange = t0
            var tListen = t0
            // loudness of the speech itself (frames clearly above the noise floor) -> "spoke softly?"
            var speechSum = 0f; var speechN = 0; var floor = 1f
            while (listening) {
                val n = rec.read(buf, 0, buf.size)
                if (n <= 0) continue
                if (recognizer == null) {
                    val m = loaded.get()
                    if (m == null) { pending += buf.copyOf(n); if (System.currentTimeMillis() - t0 > 30_000) break; continue }
                    val rz = Recognizer(m, SR.toFloat())
                    pending.forEach { rz.acceptWaveForm(it, it.size) }
                    pending.clear()
                    recognizer = rz
                    tListen = System.currentTimeMillis(); lastChange = tListen
                }
                val rz = recognizer!!
                // mic level for the UI glow
                var peak = 0
                var i = 0
                while (i < n - 1) { val v = (buf[i].toInt() and 0xff) or (buf[i + 1].toInt() shl 8); if (kotlin.math.abs(v.toShort().toInt()) > peak) peak = kotlin.math.abs(v.toShort().toInt()); i += 2 }
                val level = (peak / 12000f).coerceIn(0f, 1f)
                floor = minOf(floor, level + 0.002f)
                if (level > floor * 3f && level > 0.02f) { speechSum += level; speechN++ }
                if (rz.acceptWaveForm(buf, n)) {
                    text = JSONObject(rz.result).optString("text")
                    if (text.isNotBlank()) break
                } else {
                    val p = JSONObject(rz.partialResult).optString("partial")
                    if (p != lastPartial) { lastPartial = p; lastChange = System.currentTimeMillis() }
                    _state.value = _state.value.copy(partial = p, level = level)
                }
                val now = System.currentTimeMillis()
                if (now - tListen > 15_000) break                                 // hard limit
                if (lastPartial.isBlank() && now - tListen > (if (follow) 5_000 else 6_000)) break // nothing said
                if (lastPartial.isNotBlank() && now - lastChange > 1_800) break   // pause after speech
            }
            if (text.isBlank()) text = recognizer?.let { JSONObject(it.finalResult).optString("text") }.orEmpty().ifBlank { lastPartial }
            rec.stop()
            listening = false
            if (text.isBlank()) {
                if (follow) { done(_state.value.reply.ifBlank { "" }, true, ""); return } // no follow-up: just close quietly
                _state.value = _state.value.copy(phase = Phase.ERROR, partial = "", reply = tr("I didn't catch that.", "No te he oído."))
                Haptics.double(); scheduleIdle(5000); return
            }
            val loud = if (speechN > 3) speechSum / speechN else 1f
            Log.i(TAG, "speech level %.3f (floor %.3f, %d frames)".format(loud, floor, speechN))
            lastSoft = loud < SOFT_LEVEL
            respond(ctx, text, "voice")
        } catch (e: Exception) {
            Log.w(TAG, "listen", e)
            listening = false
            _state.value = _state.value.copy(phase = Phase.ERROR, reply = tr("Microphone error: ", "Error de micrófono: ") + (e.message ?: ""))
            Haptics.double(); scheduleIdle(6000)
        } finally {
            runCatching { rec?.release() }
            runCatching { recognizer?.close() }
            scheduleUnload()
        }
    }

    /** Diagnostics: transcribe a 16 kHz mono 16-bit WAV with the on-device Vosk model, then handle it. */
    fun transcribeFile(ctx: Context, file: java.io.File): Pair<String, String> {
        val spec = Models.sttFor(ctx) ?: throw IllegalStateException("no speech model installed")
        main.removeCallbacks(unloadModel)
        if (model == null || modelId != spec.id) { model = Model(Models.path(ctx, spec.id).absolutePath); modelId = spec.id }
        val t0 = System.currentTimeMillis()
        val text = Recognizer(model, SR.toFloat()).use { r ->
            val bytes = file.readBytes()
            var i = 44
            while (i < bytes.size) { val n = minOf(3200, bytes.size - i); r.acceptWaveForm(bytes.copyOfRange(i, i + n), n); i += n }
            JSONObject(r.finalResult).optString("text")
        }
        val sttMs = System.currentTimeMillis() - t0
        scheduleUnload()
        return text to (handleText(ctx, text, "voice") + "  [stt ${sttMs} ms]")
    }

    /** Synchronous entry point (web panel, CLI, diagnostics). Returns the reply text. */
    fun handleText(ctx: Context, text: String, via: String = "text"): String = respond(ctx, text, via)

    private fun respond(ctx: Context, text: String, via: String): String {
        // a spoken turn is answered (and read aloud) in the language you speak
        return if (via == "voice") I18n.with(Models.voiceLang() == "es") { respondIn(ctx, text, via) } else respondIn(ctx, text, via)
    }

    private fun respondIn(ctx: Context, text: String, via: String): String {
        idleToken++
        _state.value = State(Phase.THINKING, heard = text, since = sessionStart(), via = via)
        val r = Conversation.handle(ctx, text, via)
        val s = Store.s.settings
        val speak = (s.speak == "always" || (s.speak == "voice" && via == "voice")) && Speech.available(ctx) && r.text.isNotBlank()
        if (!r.ok) Haptics.double()
        if (speak) {
            _state.value = _state.value.copy(phase = Phase.SPEAKING, reply = r.text, partial = "")
            Speech.say(ctx, r.text, I18n.spanish, whisperNow()) { finished ->
                if (_state.value.phase != Phase.SPEAKING) return@say
                if (finished && r.ask.isNotEmpty() && via == "voice" && s.followUp) start(ctx, follow = true)
                else done(r.text, r.ok, r.ask)
            }
        } else {
            done(r.text, r.ok, r.ask)
            if (r.ask.isNotEmpty() && via == "voice" && s.followUp) main.postDelayed({ if (_state.value.phase == Phase.DONE) start(ctx, follow = true) }, 350)
        }
        return r.text
    }

    private fun done(reply: String, ok: Boolean, ask: String) {
        _state.value = _state.value.copy(phase = if (ok) Phase.DONE else Phase.ERROR, reply = reply, partial = "", level = 0f)
        val hasCards = Store.s.chat.lastOrNull()?.cards?.isNotEmpty() == true
        scheduleIdle(when { ask.isNotEmpty() || Conversation.hasPending() -> 60_000L; hasCards -> 14_000L; else -> 8_000L })
    }

    private fun scheduleIdle(ms: Long) {
        val token = ++idleToken
        main.postDelayed({
            val p = _state.value.phase
            if (token == idleToken && p != Phase.LISTENING && p != Phase.THINKING && p != Phase.SPEAKING) _state.value = State()
        }, ms)
    }

    /** Keeps the overlay open a bit longer (the user is interacting with a card). */
    fun keepAlive() { if (_state.value.phase == Phase.DONE || _state.value.phase == Phase.ERROR) scheduleIdle(20_000) }
}
