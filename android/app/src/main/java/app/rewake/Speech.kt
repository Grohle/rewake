package app.rewake

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.time.LocalDate
import java.time.format.TextStyle

/**
 * Offline spoken replies: Piper (VITS) voices run by sherpa-onnx, streamed sentence by sentence into an
 * AudioTrack so speech starts before the whole reply is synthesized. The voice is loaded on first use and
 * freed after a few idle minutes, like the speech recognizer and the LLM. Never runs while an alarm rings.
 */
object Speech {
    private const val TAG = "Speech"
    private val main = Handler(Looper.getMainLooper())
    private val lock = Any()
    @Volatile private var tts: OfflineTts? = null
    @Volatile private var ttsId: String? = null
    @Volatile private var stopFlag = false
    @Volatile private var track: AudioTrack? = null
    @Volatile private var restoreVolume: (() -> Unit)? = null
    /** Bumped by every say(): a queued utterance that is no longer the latest is dropped. */
    private val gen = java.util.concurrent.atomic.AtomicInteger()

    private val _speaking = MutableStateFlow(false)
    val speaking: StateFlow<Boolean> get() = _speaking

    private val unload = Runnable { release() }

    fun available(ctx: Context) = Models.ttsFor(ctx) != null

    /** Loads the voice in the background ("always loaded" mode): the first reply starts sooner. */
    fun preload(ctx: Context) {
        val spec = Models.ttsFor(ctx) ?: return
        if (ttsId == spec.id) return
        Thread { runCatching { synchronized(lock) { load(ctx, spec) } }.onFailure { Log.w(TAG, "preload", it) } }.apply { name = "tts-preload"; start() }
    }

    private fun scheduleUnload() {
        main.removeCallbacks(unload)
        if (!LocalLlm.keepLoaded()) main.postDelayed(unload, Store.s.settings.llmIdleMin.coerceAtLeast(1) * 60_000L)
    }

    /** Frees the voice. Never blocks the caller (the engine may be busy speaking): done on a worker thread. */
    fun release() { Thread { synchronized(lock) { releaseLocked() } }.apply { name = "tts-release"; start() } }
    private fun releaseLocked() { runCatching { tts?.release() }; tts = null; ttsId = null }

    fun stopping() = stopFlag

    /** Stops the current utterance immediately (tap while it talks). */
    fun stop() {
        stopFlag = true
        runCatching { track?.pause(); track?.flush() }
    }

    /**
     * Speaks [text] on a background thread. [onDone] runs on the main thread with true if it finished
     * naturally, false if it was interrupted or failed.
     */
    /**
     * [whisper]: Alexa-style quiet answer (at night or when you spoke softly): lower volume, a little slower.
     */
    fun say(ctx: Context, text: String, spanish: Boolean = Models.voiceLang() == "es", whisper: Boolean = false, onDone: ((Boolean) -> Unit)? = null) {
        val clean = I18n.with(spanish) { clean(text) }
        val spec = Models.ttsFor(ctx, spanish)
        if (clean.isBlank() || spec == null || Store.s.ringing != null) { onDone?.let { main.post { it(false) } }; return }
        stop()
        // the UI thread never waits on [lock]: only the worker below takes it
        val my = gen.incrementAndGet()
        Thread {
            var ok = false
            synchronized(lock) {
                if (my != gen.get()) return@synchronized
                stopFlag = false
                _speaking.value = true
                main.removeCallbacks(unload)
                try {
                    val engine = load(ctx, spec)
                    val sr = engine.sampleRate()
                    val at = AudioTrack.Builder()
                        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                        .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(sr)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                        // must be a whole number of frames (4-byte float mono): 0.5 s of audio
                        .setBufferSizeInBytes(maxOf(AudioTrack.getMinBufferSize(sr, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT), sr * 2).let { it - it % 4 })
                        .setTransferMode(AudioTrack.MODE_STREAM).build()
                    track = at
                    // own volume for the voice (the media volume may be anything): set it while speaking, then restore
                    val am = ctx.getSystemService(android.media.AudioManager::class.java)
                    val stream = android.media.AudioManager.STREAM_MUSIC
                    val savedVol = am.getStreamVolume(stream)
                    val max = am.getStreamMaxVolume(stream)
                    val pct = Store.s.settings.voiceVolume.coerceIn(5, 100) * (if (whisper) 0.45f else 1f)
                    runCatching { am.setStreamVolume(stream, (max * pct / 100f).toInt().coerceIn(1, max), 0) }
                    restoreVolume = { runCatching { am.setStreamVolume(stream, savedVol, 0) } }
                    if (whisper) at.setVolume(0.6f)
                    at.play()
                    var written = 0
                    // one call per sentence keeps the first audio fast on Cortex-A53
                    for (sentence in sentences(clean)) {
                        if (stopFlag) break
                        val sink = TtsSink(at)
                        engine.generateWithCallback(sentence, 0, if (whisper) 0.9f else 1.0f, sink)
                        written += sink.written
                    }
                    if (!stopFlag) {
                        // let the buffer drain before reporting "done"
                        val endFrame = written
                        val t0 = System.currentTimeMillis()
                        while (!stopFlag && at.playbackHeadPosition < endFrame && System.currentTimeMillis() - t0 < 4000) Thread.sleep(30)
                        ok = !stopFlag
                    }
                    runCatching { at.stop() }; at.release()
                } catch (e: Throwable) {
                    Log.w(TAG, "say", e)
                } finally {
                    restoreVolume?.invoke(); restoreVolume = null
                    track = null
                    _speaking.value = false
                    scheduleUnload()
                }
            }
            onDone?.let { cb -> main.post { cb(ok) } }
        }.apply { name = "tts"; start() }
    }

    /** Synthesizes to a WAV file (diagnostics / benchmarks). Returns (ms to synthesize, audio ms). */
    fun synthToFile(ctx: Context, text: String, out: File): Pair<Long, Long> = synchronized(lock) {
        val spec = Models.ttsFor(ctx) ?: throw IllegalStateException("no voice installed")
        val engine = load(ctx, spec)
        val t0 = System.currentTimeMillis()
        val audio = engine.generate(I18n.with(Models.voiceLang() == "es") { clean(text) }, 0, 1.0f)
        val ms = System.currentTimeMillis() - t0
        audio.save(out.absolutePath)
        scheduleUnload()
        ms to (audio.samples.size * 1000L / audio.sampleRate)
    }

    private fun load(ctx: Context, spec: Models.Spec): OfflineTts {
        tts?.takeIf { ttsId == spec.id }?.let { return it }
        releaseLocked()
        val dir = Models.path(ctx, spec.id)
        val onnx = dir.listFiles()?.firstOrNull { it.name.endsWith(".onnx") } ?: throw IllegalStateException("voice model missing")
        val cfg = OfflineTtsConfig(
            model = OfflineTtsModelConfig(
                vits = OfflineTtsVitsModelConfig(model = onnx.absolutePath, tokens = File(dir, "tokens.txt").absolutePath,
                    dataDir = File(dir, "espeak-ng-data").absolutePath),
                numThreads = Store.s.settings.llmThreads.coerceIn(1, 4), debug = false, provider = "cpu",
            ),
            maxNumSentences = 1,
        )
        val t = OfflineTts(config = cfg)
        tts = t; ttsId = spec.id
        return t
    }

    private fun sentences(t: String): List<String> =
        t.split(Regex("(?<=[.!?…;])\\s+|\\n+")).map { it.trim() }.filter { it.isNotEmpty() }

    // ------------------------------------------------------------- text → something natural to hear

    private val months = listOf("enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto", "septiembre", "octubre", "noviembre", "diciembre")

    /** Removes emoji/markdown and turns HH:MM and YYYY-MM-DD into words the voice reads naturally. */
    fun clean(text: String): String {
        var t = text
        t = t.replace(Regex("```[\\s\\S]*?```"), " ").replace(Regex("[*_#`>]+"), " ")
        t = t.replace(Regex("\\b(\\d{4})-(\\d{2})-(\\d{2})(?:T(\\d{2}:\\d{2}))?\\b")) { m ->
            val d = runCatching { LocalDate.parse("${m.groupValues[1]}-${m.groupValues[2]}-${m.groupValues[3]}") }.getOrNull() ?: return@replace m.value
            spokenDate(d) + (m.groupValues[4].takeIf { it.isNotEmpty() }?.let { " " + spokenTimeWithPrep(it) } ?: "")
        }
        // "a las 07:00" / "at 07:00" -> words; bare "07:00" too
        t = t.replace(Regex("\\b(?:a las|a la|at) (\\d{1,2}):(\\d{2})\\b")) { m -> spokenTimeWithPrep("${m.groupValues[1]}:${m.groupValues[2]}") }
        t = t.replace(Regex("\\b(\\d{1,2}):(\\d{2})\\b")) { m -> spokenTime(m.groupValues[1].toInt(), m.groupValues[2].toInt()) }
        t = t.replace("·", ",").replace("→", ",").replace("–", ",")
        // drop emoji and other pictographs
        t = t.codePoints().toArray().filter { cp ->
            !(cp in 0x1F000..0x1FAFF || cp in 0x2600..0x27BF || cp in 0x2300..0x23FF || cp in 0x2B00..0x2BFF || cp == 0xFE0F || cp == 0x200D)
        }.let { String(it.toIntArray(), 0, it.size) }
        return t.replace(Regex("\\s+"), " ").replace(Regex(" ([,.!?])"), "$1").trim().trim(',').trim()
    }

    private fun spokenDate(d: LocalDate): String {
        val today = LocalDate.now()
        return when (d) {
            today -> tr("today", "hoy")
            today.plusDays(1) -> tr("tomorrow", "mañana")
            else -> if (I18n.spanish) {
                val wd = d.dayOfWeek.getDisplayName(TextStyle.FULL, I18n.locale)
                if (d.isBefore(today.plusDays(7))) "el $wd" else "el $wd ${d.dayOfMonth} de ${months[d.monthValue - 1]}"
            } else {
                val wd = d.dayOfWeek.getDisplayName(TextStyle.FULL, java.util.Locale.ENGLISH)
                if (d.isBefore(today.plusDays(7))) "on $wd" else "on $wd, ${d.month.getDisplayName(TextStyle.FULL, java.util.Locale.ENGLISH)} ${d.dayOfMonth}"
            }
        }
    }

    private fun spokenTimeWithPrep(hhmm: String): String {
        val (h, m) = hhmm.split(":").map { it.toInt() }
        val s = spokenTime(h, m)
        if (!I18n.spanish) return "at $s"
        return when { s.startsWith("las ") -> "a $s"; s.startsWith("una") -> "a la $s"; else -> "a las $s" }
    }

    /** 07:30 -> "siete y media de la mañana" / "seven thirty a.m." */
    fun spokenTime(h: Int, m: Int): String {
        if (!I18n.spanish) {
            val h12 = if (h % 12 == 0) 12 else h % 12
            val mm = when { m == 0 -> "o'clock"; m < 10 -> "oh $m"; else -> "$m" }
            return "$h12 $mm " + if (h < 12) "in the morning" else if (h < 18) "in the afternoon" else "in the evening"
        }
        var hh = h; val word: String
        when {
            m == 0 -> word = ""
            m == 15 -> word = " y cuarto"
            m == 30 -> word = " y media"
            m == 45 -> { word = " menos cuarto"; hh = h + 1 }
            m > 40 -> { word = " menos ${60 - m}"; hh = h + 1 }
            else -> word = " y $m"
        }
        val part = when (hh % 24) { in 0..5 -> "de la madrugada"; in 6..11 -> "de la mañana"; in 12..20 -> "de la tarde"; else -> "de la noche" }
        val h12 = (hh % 12).let { if (it == 0) 12 else it }
        val hw = if (h12 == 1) "una" else "$h12"
        return if (hh % 24 == 0 && m == 0) "las doce de la noche" else "$hw$word $part"
    }
}

/**
 * Receives audio chunks from sherpa-onnx's native code. It must be a real class (not a lambda): the JNI side
 * calls `invoke([F)Ljava/lang/Integer;` by name, so this method is kept out of R8's reach (proguard-rules.pro).
 */
class TtsSink(private val track: AudioTrack) : (FloatArray) -> Int {
    @Volatile var written = 0
    override fun invoke(samples: FloatArray): Int {
        if (Speech.stopping()) return 0
        track.write(samples, 0, samples.size, AudioTrack.WRITE_BLOCKING)
        written += samples.size
        return if (Speech.stopping()) 0 else 1
    }
}
