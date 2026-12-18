package app.rewake

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

/**
 * On-demand downloadable models (kept out of the APK). Downloaded once over Wi-Fi, then 100 % offline.
 * kind "stt" = Vosk speech-to-text (zip), kind "llm" = GGUF for llama-server, kind "tts" = Piper voice (tar.bz2, sherpa-onnx).
 */
object Models {
    private const val PIPER = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models"
    data class Spec(val id: String, val kind: String, val name: String, val lang: String, val url: String, val sizeMb: Int, val note: String)

    val all = listOf(
        Spec("vosk-es", "stt", "Vosk small · Español", "es",
            "https://alphacephei.com/vosk/models/vosk-model-small-es-0.42.zip", 40, "Kaldi · Apache-2.0"),
        Spec("vosk-en", "stt", "Vosk small · English", "en",
            "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip", 41, "Kaldi · Apache-2.0"),
        Spec("qwen3-0.6b", "llm", "Qwen3 0.6B (Q4_0)", "",
            "https://huggingface.co/unsloth/Qwen3-0.6B-GGUF/resolve/main/Qwen3-0.6B-Q4_0.gguf", 382,
            "Recommended · ~6–11 s per command on Cortex-A53 · Apache-2.0"),
        Spec("functiongemma-270m", "llm", "FunctionGemma 270M (Q8_0)", "",
            "https://huggingface.co/ggml-org/functiongemma-270m-it-GGUF/resolve/main/functiongemma-270m-it-q8_0.gguf", 292,
            "Fastest, less accurate without fine-tuning · Gemma terms"),
        // fp32 voices: on Cortex-A53 (no int8 dot-product) they synthesize ~2× faster than the int8 ones
        Spec("piper-es-davefx", "tts", "Piper davefx · Español", "es",
            "$PIPER/vits-piper-es_ES-davefx-medium.tar.bz2", 64, "Recommended · natural voice (Spain) · ~0.5× real time"),
        Spec("piper-es-sharvard", "tts", "Piper sharvard · Español", "es",
            "$PIPER/vits-piper-es_ES-sharvard-medium.tar.bz2", 76, "Alternative voice (Spain)"),
        Spec("piper-es-carlfm", "tts", "Piper carlfm · Español (ligera)", "es",
            "$PIPER/vits-piper-es_ES-carlfm-x_low.tar.bz2", 25, "Smallest download, more robotic"),
        Spec("piper-en-lessac", "tts", "Piper lessac · English", "en",
            "$PIPER/vits-piper-en_US-lessac-medium.tar.bz2", 64, "Recommended · natural US voice"),
        Spec("piper-en-amy", "tts", "Piper amy · English", "en",
            "$PIPER/vits-piper-en_US-amy-low.tar.bz2", 63, "US female voice"),
    )

    fun spec(id: String) = all.firstOrNull { it.id == id }

    /** Download progress per model id: 0..1, or -1 on error. Absent = idle. */
    private val _progress = MutableStateFlow<Map<String, Float>>(emptyMap())
    val progress: StateFlow<Map<String, Float>> get() = _progress
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun root(ctx: Context) = File(ctx.filesDir, "models").apply { mkdirs() }

    fun path(ctx: Context, id: String): File {
        val s = spec(id)!!
        return if (s.kind == "llm") File(root(ctx), "$id.gguf") else File(root(ctx), id)
    }

    fun installed(ctx: Context, id: String): Boolean {
        val f = path(ctx, id)
        return when (spec(id)?.kind) {
            "stt" -> File(f, "conf/model.conf").exists() || File(f, "am").exists()
            "tts" -> File(f, ".complete").exists()
            else -> f.length() > 1_000_000
        }
    }

    /** Language the user speaks in: the "voiceLang" setting, or the app language when it is "auto". */
    fun voiceLang(): String = Store.s.settings.voiceLang.takeIf { it == "es" || it == "en" } ?: if (I18n.spanish) "es" else "en"

    /** Best installed speech model for the spoken language (falls back to any installed one). */
    fun sttFor(ctx: Context): Spec? {
        val lang = voiceLang()
        return all.filter { it.kind == "stt" && installed(ctx, it.id) }.sortedBy { if (it.lang == lang) 0 else 1 }.firstOrNull()
    }

    /** Voice for spoken replies: the chosen one if it matches the language, else the first installed for it. */
    fun ttsFor(ctx: Context, spanish: Boolean = voiceLang() == "es"): Spec? {
        val lang = if (spanish) "es" else "en"
        val ok = all.filter { it.kind == "tts" && it.lang == lang && installed(ctx, it.id) }
        return ok.firstOrNull { it.id == Store.s.settings.ttsVoice } ?: ok.firstOrNull()
    }

    fun llm(ctx: Context): Spec? = spec(Store.s.settings.llmModel)?.takeIf { installed(ctx, it.id) }

    /** Removes leftovers: unfinished downloads, unknown/old model folders and voices without a completion marker. */
    fun cleanup(ctx: Context) = runCatching {
        val keep = all.map { path(ctx, it.id).name }.toSet()
        root(ctx).listFiles()?.forEach { f ->
            val stale = f.name !in keep || (spec(f.name)?.kind == "tts" && !File(f, ".complete").exists())
            if (stale && (_progress.value[f.name.substringBefore('.')] ?: -1f) !in 0f..0.999f) f.deleteRecursively()
        }
    }

    /** Deletes a model in the background (voices and LLMs are tens or hundreds of MB). */
    fun delete(ctx: Context, id: String) {
        if (spec(id)?.kind == "tts") Speech.release()
        if (Store.s.settings.llmModel == id) Store.updateSettings { it.copy(llmModel = "") }
        _progress.update { it - id }
        scope.launch { path(ctx, id).deleteRecursively() }
    }

    fun download(ctx: Context, id: String) {
        val s = spec(id) ?: return
        if ((_progress.value[id] ?: -1f) in 0f..0.999f) return
        _progress.update { it + (id to 0f) }
        scope.launch {
            val tmp = File(root(ctx), "$id.part")
            try {
                var url = URL(s.url)
                var c: HttpURLConnection
                var hops = 0
                while (true) { // follow cross-host redirects (Hugging Face -> CDN)
                    c = url.openConnection() as HttpURLConnection
                    c.instanceFollowRedirects = false
                    c.connectTimeout = 20000; c.readTimeout = 60000
                    c.setRequestProperty("User-Agent", "Rewake/1.0")
                    val code = c.responseCode
                    if (code in 300..399 && hops++ < 6) { url = URL(url, c.getHeaderField("Location")); c.disconnect(); continue }
                    if (code !in 200..299) throw RuntimeException("HTTP $code")
                    break
                }
                val total = c.contentLengthLong.takeIf { it > 0 } ?: (s.sizeMb * 1_000_000L)
                c.inputStream.use { inp ->
                    tmp.outputStream().use { out ->
                        val buf = ByteArray(1 shl 16)
                        var done = 0L; var last = 0L
                        while (true) {
                            val n = inp.read(buf); if (n < 0) break
                            out.write(buf, 0, n); done += n
                            if (done - last > 1_000_000) { last = done; _progress.update { it + (id to (done.toFloat() / total).coerceAtMost(0.99f)) } }
                        }
                    }
                }
                when (s.kind) {
                    "stt" -> unzip(tmp, path(ctx, id))
                    "tts" -> untarBz2(tmp, path(ctx, id))
                    else -> tmp.renameTo(path(ctx, id))
                }
                tmp.delete()
                _progress.update { it + (id to 1f) }
                if (s.kind == "llm" && Store.s.settings.llmModel.isBlank()) Store.updateSettings { it.copy(llmModel = id) }
                if (s.kind == "tts") Speech.release()
            } catch (e: Exception) {
                Log.w("Models", "download $id", e)
                tmp.delete()
                _progress.update { it + (id to -1f) }
            }
        }
    }

    /** Vosk zips contain one top folder (vosk-model-small-xx/...): strip it. */
    private fun unzip(zip: File, dest: File) {
        dest.deleteRecursively(); dest.mkdirs()
        ZipInputStream(zip.inputStream().buffered()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                val rel = e.name.substringAfter('/', "")
                if (rel.isEmpty() || rel.contains("..")) continue
                val f = File(dest, rel)
                if (e.isDirectory) f.mkdirs() else { f.parentFile?.mkdirs(); f.outputStream().use { z.copyTo(it) } }
            }
        }
    }

    /** sherpa-onnx voice archives: one top folder with model .onnx, tokens.txt and espeak-ng-data/. */
    private fun untarBz2(file: File, final: File) {
        // extract next to the target, then swap it in: a half-extracted voice is never "installed"
        val dest = File(final.parentFile, final.name + ".tmp")
        dest.deleteRecursively(); dest.mkdirs()
        val base = dest.canonicalPath + File.separator
        org.apache.commons.compress.archivers.tar.TarArchiveInputStream(
            org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream(file.inputStream().buffered(1 shl 16)),
        ).use { tar ->
            while (true) {
                val e = tar.nextEntry ?: break
                val rel = e.name.substringAfter('/', "")
                if (rel.isEmpty()) continue
                val f = File(dest, rel)
                if (!f.canonicalPath.startsWith(base)) continue // no path traversal
                if (e.isDirectory) f.mkdirs() else { f.parentFile?.mkdirs(); f.outputStream().use { tar.copyTo(it) } }
            }
        }
        File(dest, ".complete").writeText("ok")
        final.deleteRecursively()
        if (!dest.renameTo(final)) throw RuntimeException("rename failed")
    }
}
