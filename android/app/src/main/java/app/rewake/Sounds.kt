package app.rewake

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

/** Own synthesized tones (copyright-free) + system alarm tones. */
object Sounds {
    private const val SR = 44100

    val builtins get() = listOf(
        "builtin:amanecer" to tr("Sunrise", "Amanecer"),
        "builtin:campanas" to tr("Bells", "Campanas"),
        "builtin:brisa" to tr("Breeze", "Brisa"),
        "builtin:pulso" to tr("Pulse", "Pulso"),
    )

    fun list(ctx: Context): List<Pair<String, String>> {
        val out = builtins.toMutableList()
        runCatching {
            val rm = RingtoneManager(ctx).apply { setType(RingtoneManager.TYPE_ALARM) }
            val c = rm.cursor
            while (c.moveToNext()) {
                out += "uri:" + rm.getRingtoneUri(c.position).toString() to c.getString(RingtoneManager.TITLE_COLUMN_INDEX)
            }
        }
        return out
    }

    fun name(ctx: Context, key: String): String =
        builtins.firstOrNull { it.first == key }?.second
            ?: list(ctx).firstOrNull { it.first == key }?.second
            ?: tr("Sunrise", "Amanecer")

    fun uri(ctx: Context, key: String): Uri {
        if (key.startsWith("uri:")) return Uri.parse(key.removePrefix("uri:"))
        val name = key.removePrefix("builtin:").takeIf { k -> builtins.any { it.first == "builtin:$k" } } ?: "amanecer"
        val f = File(ctx.filesDir, "tone_v2_$name.wav")
        if (!f.exists()) writeWav(f, synth(name))
        return Uri.fromFile(f)
    }

    val alarmAttrs: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    /** Short chime for reminders (plays once, on the alarm stream). */
    /**
     * Reminder chime at [volumePct] of the alarm stream. With [gradual] it plays three times,
     * rising (35 % → 65 % → 100 %), like a gentle nudge. The stream volume is restored afterwards.
     */
    fun chime(ctx: Context, volumePct: Int = 60, gradual: Boolean = true) {
        if (Store.s.ringing != null) return
        val f = java.io.File(ctx.filesDir, "chime_v1.wav")
        runCatching {
            if (!f.exists()) {
                val b = buf(1.6)
                addNote(b, 0.0, 1046.5, 0.5, bell)
                addNote(b, 0.22, 1318.5, 0.45, bell)
                writeWav(f, normalize(b))
            }
        }
        val am = ctx.getSystemService(android.media.AudioManager::class.java)
        val stream = android.media.AudioManager.STREAM_ALARM
        val saved = am.getStreamVolume(stream)
        val max = am.getStreamMaxVolume(stream)
        runCatching { am.setStreamVolume(stream, (max * volumePct / 100f).toInt().coerceIn(1, max), 0) }
        val steps = if (gradual) listOf(0.35f, 0.65f, 1f) else listOf(1f)
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        fun playStep(i: Int) {
            if (i >= steps.size || Store.s.ringing != null) {
                main.postDelayed({ runCatching { am.setStreamVolume(stream, saved, 0) } }, 300)
                return
            }
            val mp = runCatching {
                MediaPlayer().apply {
                    setAudioAttributes(alarmAttrs)
                    setDataSource(ctx, Uri.fromFile(f))
                    setVolume(steps[i], steps[i])
                    prepare()
                }
            }.getOrNull() ?: return playStep(steps.size)
            mp.setOnCompletionListener { it.release(); main.postDelayed({ playStep(i + 1) }, 250) }
            mp.start()
        }
        main.post { playStep(0) }
    }

    // ---------- Preview
    private var preview: MediaPlayer? = null

    fun preview(ctx: Context, key: String) {
        stopPreview()
        preview = runCatching {
            MediaPlayer().apply {
                setAudioAttributes(alarmAttrs)
                setDataSource(ctx, uri(ctx, key))
                isLooping = false
                prepare()
                start()
            }
        }.getOrNull()
    }

    fun stopPreview() {
        rampHandler.removeCallbacksAndMessages(null)
        preview?.runCatching { stop(); release() }
        preview = null
        rampRestore?.invoke(); rampRestore = null
    }

    /** Ramp choices for alarms, in seconds (0 = full volume at once). */
    val rampOptions = listOf(0, 15, 30, 60, 120, 300, 600)

    fun rampLabel(sec: Int) = when {
        sec <= 0 -> tr("Off", "No")
        sec < 60 -> "$sec s"
        else -> "${sec / 60} min"
    }

    /** Player gain for ramp progress [f] (0..1): linear in dB from -45 dB to 0 dB. */
    fun rampGain(f: Float): Float = if (f >= 1f) 1f else Math.pow(10.0, (-45.0 * (1f - f)) / 20.0).toFloat()

    private val rampHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var rampRestore: (() -> Unit)? = null

    /** Plays the alarm sound looping with the chosen ramp (capped at 30 s) so it can be heard in the editor. */
    fun previewRamp(ctx: Context, key: String, volumePct: Int, rampSec: Int) {
        stopPreview()
        val am = ctx.getSystemService(android.media.AudioManager::class.java)
        val saved = am.getStreamVolume(android.media.AudioManager.STREAM_ALARM)
        val max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_ALARM)
        runCatching { am.setStreamVolume(android.media.AudioManager.STREAM_ALARM, (max * volumePct / 100f).toInt().coerceIn(1, max), 0) }
        rampRestore = { runCatching { am.setStreamVolume(android.media.AudioManager.STREAM_ALARM, saved, 0) } }
        val p = runCatching {
            MediaPlayer().apply {
                setAudioAttributes(alarmAttrs); setDataSource(ctx, uri(ctx, key)); isLooping = true; prepare()
                setVolume(rampGain(0f), rampGain(0f)); start()
            }
        }.getOrNull() ?: return
        preview = p
        val total = (minOf(rampSec, 30) * 1000L).coerceAtLeast(1000L)
        val t0 = android.os.SystemClock.elapsedRealtime()
        rampHandler.post(object : Runnable {
            override fun run() {
                if (preview !== p) return
                val f = ((android.os.SystemClock.elapsedRealtime() - t0).toFloat() / total).coerceIn(0f, 1f)
                runCatching { p.setVolume(rampGain(f), rampGain(f)) }
                if (f < 1f) rampHandler.postDelayed(this, 200) else rampHandler.postDelayed({ if (preview === p) stopPreview() }, 4000)
            }
        })
    }

    // ---------- Synthesis
    private fun synth(name: String): FloatArray = when (name) {
        "campanas" -> campanas()
        "brisa" -> brisa()
        "pulso" -> pulso()
        else -> amanecer()
    }

    private fun buf(seconds: Double) = FloatArray((seconds * SR).toInt())

    private fun addNote(b: FloatArray, at: Double, f: Double, amp: Double, partials: List<Triple<Double, Double, Double>>) {
        // partials: (multiplicador, amplitud relativa, decaimiento en s)
        val start = (at * SR).toInt()
        val len = (partials.maxOf { it.third } * 6 * SR).toInt()
        for (i in 0 until len) {
            val idx = start + i
            if (idx >= b.size) break
            val t = i.toDouble() / SR
            val attack = if (t < 0.006) t / 0.006 else 1.0
            var v = 0.0
            for ((m, a, d) in partials) v += a * exp(-t / d) * sin(2 * PI * f * m * t)
            b[idx] += (v * amp * attack).toFloat()
        }
    }

    private val marimba = listOf(Triple(1.0, 1.0, 0.45), Triple(4.0, 0.22, 0.06), Triple(10.0, 0.05, 0.02))
    private val bell = listOf(
        Triple(1.0, 1.0, 1.4), Triple(2.0, 0.55, 0.9), Triple(2.76, 0.4, 0.6),
        Triple(5.4, 0.2, 0.3), Triple(8.93, 0.1, 0.18),
    )

    private fun amanecer(): FloatArray {
        val b = buf(3.2)
        val notes = listOf(523.25, 659.25, 783.99, 1046.5, 783.99, 659.25)
        notes.forEachIndexed { i, f -> addNote(b, i * 0.17, f, 0.5, marimba) }
        addNote(b, 1.25, 1046.5, 0.35, marimba)
        addNote(b, 1.25, 1318.5, 0.25, marimba)
        return normalize(b)
    }

    private fun campanas(): FloatArray {
        val b = buf(3.6)
        addNote(b, 0.0, 784.0, 0.6, bell)
        addNote(b, 0.45, 587.33, 0.5, bell)
        addNote(b, 0.9, 659.25, 0.5, bell)
        addNote(b, 1.6, 392.0, 0.6, bell)
        return normalize(b)
    }

    private fun brisa(): FloatArray {
        val sec = 4.0
        val b = buf(sec)
        val chord = listOf(392.0, 493.88, 587.33, 783.99)
        for (i in b.indices) {
            val t = i.toDouble() / SR
            val env = sin(PI * t / sec).let { it * it }
            var v = 0.0
            chord.forEachIndexed { k, f -> v += sin(2 * PI * f * t + k) * (0.6 + 0.4 * sin(2 * PI * 0.5 * t + k)) }
            b[i] = (v * env * 0.25).toFloat()
        }
        return normalize(b)
    }

    private fun pulso(): FloatArray {
        val b = buf(1.4)
        for (k in 0 until 4) {
            val s = k * 0.15
            for (i in 0 until (0.08 * SR).toInt()) {
                val idx = (s * SR).toInt() + i
                val t = i.toDouble() / SR
                val env = minOf(1.0, t / 0.004, (0.08 - t) / 0.004)
                b[idx] += ((sin(2 * PI * 880 * t) + 0.3 * sin(2 * PI * 1760 * t)) * env * 0.6).toFloat()
            }
        }
        return normalize(b)
    }

    private fun normalize(b: FloatArray): FloatArray {
        val peak = b.maxOf { abs(it) }.coerceAtLeast(1e-6f)
        val g = 0.85f / peak
        for (i in b.indices) b[i] *= g
        // fade the edges so the loop doesn't click
        val fade = (0.01 * SR).toInt()
        for (i in 0 until fade) {
            val k = i.toFloat() / fade
            b[i] *= k; b[b.size - 1 - i] *= k
        }
        return b
    }

    private fun writeWav(f: File, data: FloatArray) {
        val tmp = File(f.path + ".tmp")
        DataOutputStream(FileOutputStream(tmp).buffered()).use { o ->
            val bytes = data.size * 2
            fun le32(v: Int) { o.write(v and 255); o.write((v shr 8) and 255); o.write((v shr 16) and 255); o.write((v shr 24) and 255) }
            fun le16(v: Int) { o.write(v and 255); o.write((v shr 8) and 255) }
            o.writeBytes("RIFF"); le32(36 + bytes); o.writeBytes("WAVE")
            o.writeBytes("fmt "); le32(16); le16(1); le16(1); le32(SR); le32(SR * 2); le16(2); le16(16)
            o.writeBytes("data"); le32(bytes)
            for (v in data) le16((v.coerceIn(-1f, 1f) * 32767).toInt())
        }
        tmp.renameTo(f)
    }
}
