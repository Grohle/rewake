package app.rewake

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Reminder scheduling rules (alert time, repeat-until-done, later, done). */
object Reminders {
    /** Repeat presets shown in the UIs (minutes; 0 = once). */
    val repeatOptions = listOf(0, 5, 10, 15, 30, 60, 120, 1440)

    fun repeatLabel(min: Int): String = when {
        min <= 0 -> tr("Once", "Una vez")
        min < 60 -> tr("Every $min min", "Cada $min min")
        min == 60 -> tr("Every hour", "Cada hora")
        min < 1440 -> tr("Every ${min / 60} h", "Cada ${min / 60} h")
        else -> tr("Every day", "Cada día")
    }

    fun dueMs(t: Task): Long? = runCatching {
        if (t.dueTime.isEmpty()) null
        else LocalDateTime.parse(t.due).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }.getOrNull()

    /** Alert time for a new/edited reminder. */
    fun initialNext(t: Task, now: Long = System.currentTimeMillis()): Long {
        if (t.done) return 0
        val due = dueMs(t) ?: return 0
        return when {
            due >= now - 60_000 -> due
            t.repeatMin > 0 -> now + 1000      // overdue but repeating: alert right away
            else -> 0
        }
    }

    /** Normalizes a task being saved: recompute the next alert when timing fields change. */
    fun prepare(new: Task, old: Task?): Task =
        if (old == null || old.due != new.due || old.repeatMin != new.repeatMin || old.done != new.done)
            new.copy(nextAt = initialNext(new), doneAt = if (new.done && !(old?.done ?: false)) System.currentTimeMillis() else new.doneAt)
        else new

    /** Called by the REMIND alarm: shows the card, plays the chime, schedules repeats. */
    fun fire(ctx: Context) {
        val now = System.currentTimeMillis()
        val due = Store.s.tasks.filter { !it.done && it.nextAt in 1..(now + 30_000) }
        if (due.isEmpty()) { AlarmScheduler.rescheduleAll(ctx); return }
        Store.update { st ->
            st.copy(tasks = st.tasks.map { t ->
                if (due.any { it.id == t.id }) t.copy(nextAt = if (t.repeatMin > 0) now + t.repeatMin * 60_000L else 0) else t
            })
        }
        val ids = (due.map { it.id } + (Store.s.banner?.taskIds ?: emptyList())).distinct()
        val all = Store.s.tasks.filter { it.id in ids && !it.done }
        Store.transient {
            it.copy(banner = Banner(
                if (all.size == 1) tr("Reminder", "Recordatorio") else tr("${all.size} reminders", "${all.size} recordatorios"),
                all.joinToString("\n") { "• " + it.title }, taskIds = all.map { it.id },
            ))
        }
        val loud = due.filter { it.sound }
        if (loud.isNotEmpty()) {
            val set = Store.s.settings
            val vol = loud.maxOf { if (it.volume < 0) set.remindVolume else it.volume }
            Sounds.chime(ctx, vol, loud.any { it.ramp })
        }
        Store.requestWake()
    }

    fun later(ids: List<Long>, minutes: Int = 10) {
        val at = System.currentTimeMillis() + minutes * 60_000L
        Store.update { st -> st.copy(tasks = st.tasks.map { if (it.id in ids && !it.done) it.copy(nextAt = at) else it }) }
        Store.transient { it.copy(banner = null) }
    }

    fun done(ctx: Context, ids: List<Long>) {
        ids.forEach { id -> Store.s.tasks.find { it.id == id && !it.done }?.let { Store.toggleTask(id) } }
        Store.transient { it.copy(banner = null) }
        @Suppress("UNUSED_VARIABLE") val unused = ctx
    }
}

/**
 * Todoist sync (API v1, personal token from Todoist → Settings → Integrations → Developer).
 * Pulls active tasks due overdue / within 7 days, closes them when completed on the clock,
 * and (optionally) pushes reminders created on the clock.
 */
object Todoist {
    private const val BASE = "https://api.todoist.com/api/v1"
    private const val TAG = "Todoist"
    private const val QUERY = "overdue | today | 7 days"

    private fun auth(token: String) = mapOf("Authorization" to "Bearer $token")

    data class Remote(val id: String, val title: String, val due: String)

    /** Converts Todoist's due.date (date, floating datetime or UTC "Z" datetime) to our local format. */
    fun localDue(d: String): String = when {
        d.isBlank() -> ""
        d.length == 10 -> d
        d.endsWith("Z") -> runCatching {
            Instant.parse(d).atZone(ZoneId.systemDefault()).toLocalDateTime().format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm"))
        }.getOrDefault(d.take(16))
        d.contains('+') || d.lastIndexOf('-') > 10 -> runCatching {
            OffsetDateTime.parse(d).atZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime()
                .format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm"))
        }.getOrDefault(d.take(16))
        else -> d.take(16) // floating time
    }

    fun fetch(token: String): List<Remote> {
        val out = ArrayList<Remote>()
        var cursor: String? = null
        var pages = 0
        do {
            val url = "$BASE/tasks/filter?limit=200&query=" + URLEncoder.encode(QUERY, "UTF-8") +
                (cursor?.let { "&cursor=" + URLEncoder.encode(it, "UTF-8") } ?: "")
            val o = JSONObject(Http.get(url, 20000, auth(token)))
            val res = o.optJSONArray("results")
            for (i in 0 until (res?.length() ?: 0)) {
                val t = res!!.getJSONObject(i)
                if (t.optBoolean("checked", false)) continue
                out += Remote(t.getString("id"), t.optString("content").take(200), localDue(t.optJSONObject("due")?.optString("date").orEmpty()))
            }
            cursor = o.optString("next_cursor").takeIf { it.isNotBlank() && it != "null" }
        } while (cursor != null && ++pages < 10)
        return out
    }

    fun close(token: String, id: String) {
        Http.send("POST", "$BASE/tasks/$id/close", null, auth(token))
    }

    fun delete(token: String, id: String) {
        Http.send("DELETE", "$BASE/tasks/$id", null, auth(token))
    }

    /** Creates the task in Todoist; returns its id. */
    fun create(token: String, t: Task): String {
        val body = JSONObject().put("content", t.title)
        when {
            t.dueTime.isNotEmpty() -> Reminders.dueMs(t)?.let { body.put("due_datetime", Instant.ofEpochMilli(it).toString()) }
            t.dueDate.isNotEmpty() -> body.put("due_date", t.dueDate)
        }
        return JSONObject(Http.send("POST", "$BASE/tasks", body.toString(), auth(token))).getString("id")
    }

    /** Merges remote tasks into the store, keeping local alert preferences (sound/repeat). */
    fun sync(): String {
        val token = Store.s.settings.todoistToken
        if (token.isBlank()) return ""
        return try {
            val remote = fetch(token)
            val byId = remote.associateBy { it.id }
            Store.update { st ->
                val kept = st.tasks.filter { it.source != "todoist" || it.done || byId.containsKey(it.extId) }
                    .map { t ->
                        val r = if (t.source == "todoist") byId[t.extId] else null
                        if (r == null) t else Reminders.prepare(t.copy(title = r.title, due = r.due), t)
                    }
                val known = kept.filter { it.source == "todoist" }.map { it.extId }.toSet()
                val added = remote.filter { it.id !in known }.map {
                    val t = Task(newId(), it.title, due = it.due, source = "todoist", extId = it.id)
                    t.copy(nextAt = Reminders.initialNext(t))
                }
                st.copy(tasks = kept + added)
            }
            ""
        } catch (e: Exception) {
            Log.w(TAG, "sync", e)
            e.message ?: "error"
        }
    }
}
