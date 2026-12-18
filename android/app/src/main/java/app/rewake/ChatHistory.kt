package app.rewake

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Past assistant conversations. When a new conversation starts (the "New" button, or a user message after
 * [PAUSE_MS] of silence) the current one is moved here. Kept in its own file (chats.json) so state.json,
 * which is written on every change, stays small. Conversations older than Settings.chatKeepDays (15 or 30)
 * are deleted on start, on every archive and whenever the setting changes.
 */
object ChatHistory {
    private const val TAG = "ChatHistory"
    const val PAUSE_MS = 30 * 60_000L
    private const val MAX = 300
    @Volatile private var ctx: Context? = null
    private val _list = MutableStateFlow<List<ChatArchive>>(emptyList())
    /** Newest first. */
    val list: StateFlow<List<ChatArchive>> get() = _list

    fun init(c: Context) {
        ctx = c.applicationContext
        _list.value = runCatching {
            val f = file()
            if (!f.exists()) emptyList()
            else JSONObject(f.readText()).optJSONArray("chats")?.let { a -> (0 until a.length()).map { ChatArchive.from(a.getJSONObject(it)) } } ?: emptyList()
        }.onFailure { Log.w(TAG, "load", it) }.getOrDefault(emptyList()).sortedByDescending { it.end }
        purge()
    }

    private fun file() = File(ctx!!.filesDir, "chats.json")

    @Synchronized
    private fun save() {
        val c = ctx ?: return
        runCatching {
            val tmp = File(c.filesDir, "chats.json.tmp")
            tmp.writeText(JSONObject().put("v", 1).put("chats", JSONArray().apply { _list.value.forEach { put(it.toJson()) } }).toString())
            val f = file()
            if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
        }.onFailure { Log.w(TAG, "save", it) }
    }

    /** Keeps [msgs] as a past conversation if the user said something in it. */
    @Synchronized
    fun archive(msgs: List<ChatMsg>) {
        if (ctx == null || msgs.none { it.role == "user" }) return
        val first = msgs.first { it.role == "user" }.text.removePrefix("🎤").trim()
        val title = first.lineSequence().firstOrNull().orEmpty().let { if (it.length > 70) it.take(68).trimEnd() + "…" else it }
            .ifBlank { tr("Voice message", "Mensaje de voz") }
        val a = ChatArchive(msgs.first().ts, msgs.first().ts, msgs.last().ts, title, msgs)
        _list.value = (listOf(a) + _list.value.filterNot { it.id == a.id }).sortedByDescending { it.end }.take(MAX)
        purge(saveAnyway = true)
    }

    @Synchronized
    fun delete(id: Long) {
        _list.value = _list.value.filterNot { it.id == id }
        save()
    }

    /** Deletes conversations older than the setting (15 or 30 days). */
    @Synchronized
    fun purge(saveAnyway: Boolean = false) {
        if (ctx == null) return
        val days = Store.s.settings.chatKeepDays.takeIf { it == 15 || it == 30 } ?: 30
        val limit = System.currentTimeMillis() - days * 86_400_000L
        val kept = _list.value.filter { it.end >= limit }
        val changed = kept.size != _list.value.size
        if (changed) _list.value = kept
        if (changed || saveAnyway) save()
    }
}
