package app.rewake

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject
import java.io.File

/** Single app state, persisted as JSON in internal storage. */
object Store {
    private const val TAG = "Store"
    @Volatile private var ctx: Context? = null
    private val _state = MutableStateFlow(AppState())
    val state: StateFlow<AppState> get() = _state
    val s: AppState get() = _state.value

    fun init(c: Context) {
        if (ctx != null) return
        synchronized(this) {
            if (ctx != null) return
            ctx = c.applicationContext
            load()
            ChatHistory.init(c.applicationContext)
            I18n.apply(_state.value.settings.language)
            RootConf.write(c.applicationContext)
        }
    }

    private fun file() = File(ctx!!.filesDir, "state.json")

    private fun load() {
        try {
            val f = file()
            _state.value = if (f.exists()) AppState.from(JSONObject(f.readText()))
            else AppState(alarms = listOf(Alarm(newId(), 7, 30, tr("Wake up", "Despertar"), enabled = false, days = 0b0011111)))
        } catch (e: Exception) {
            Log.e(TAG, "load", e)
            val bak = File(file().path + ".bak")
            if (bak.exists()) runCatching { _state.value = AppState.from(JSONObject(bak.readText())) }
        }
    }

    private fun save() {
        val c = ctx ?: return
        try {
            val f = file()
            val tmp = File(c.filesDir, "state.json.tmp")
            tmp.writeText(_state.value.toJson().toString())
            if (f.exists()) f.copyTo(File(f.path + ".bak"), overwrite = true)
            if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
        } catch (e: Exception) {
            Log.e(TAG, "save", e)
        }
    }

    fun update(reschedule: Boolean = true, fn: (AppState) -> AppState) {
        synchronized(this) {
            _state.value = fn(_state.value)
            I18n.apply(_state.value.settings.language)
            save()
        }
        if (reschedule) ctx?.let { AlarmScheduler.rescheduleAll(it) }
    }

    /** Ephemeral changes (not saved to disk). */
    fun transient(fn: (AppState) -> AppState) = _state.update(fn)

    fun setRinging(r: Ringing?) = _state.update {
        it.copy(ringing = r, lastAlarmEnd = if (r == null && it.ringing != null) System.currentTimeMillis() else it.lastAlarmEnd)
    }

    fun requestWake() = _state.update { it.copy(wakeReq = System.currentTimeMillis()) }

    // ---- Alarms
    fun upsertAlarm(a: Alarm) = update { st ->
        val exists = st.alarms.any { it.id == a.id }
        st.copy(alarms = if (exists) st.alarms.map { if (it.id == a.id) a else it } else st.alarms + a)
    }

    fun deleteAlarm(id: Long) {
        ctx?.let { AlarmScheduler.cancel(it, id) }
        update { st -> st.copy(alarms = st.alarms.filterNot { it.id == id }) }
    }

    fun setAlarmEnabled(id: Long, on: Boolean) = update { st ->
        st.copy(alarms = st.alarms.map { if (it.id == id) it.copy(enabled = on, snoozeAt = 0) else it })
    }

    // ---- Reminders (reschedules because they may have a time)
    fun upsertTask(t: Task) {
        val old = s.tasks.find { it.id == t.id }
        val ready = Reminders.prepare(t, old)
        update { st -> st.copy(tasks = if (old != null) st.tasks.map { if (it.id == t.id) ready else it } else st.tasks + ready) }
        // New local reminder -> also create it in Todoist (if connected)
        val set = s.settings
        if (old == null && ready.source.isEmpty() && set.todoistToken.isNotBlank() && set.todoistPush) background {
            val ext = Todoist.create(set.todoistToken, ready)
            update(false) { st -> st.copy(tasks = st.tasks.map { if (it.id == ready.id) it.copy(source = "todoist", extId = ext) else it }) }
        }
    }

    fun deleteTask(id: Long) {
        val t = s.tasks.find { it.id == id }
        update { st -> st.copy(tasks = st.tasks.filterNot { it.id == id }) }
        if (t != null && t.source == "todoist" && !t.done) todoist { Todoist.delete(it, t.extId) }
    }

    fun toggleTask(id: Long) {
        val t = s.tasks.find { it.id == id } ?: return
        val now = !t.done
        update { st -> st.copy(tasks = st.tasks.map { if (it.id == id) Reminders.prepare(it.copy(done = now, doneAt = if (now) System.currentTimeMillis() else 0), it) else it }) }
        if (t.source == "todoist" && now) todoist { Todoist.close(it, t.extId) }
    }

    private fun todoist(block: (String) -> Unit) {
        val token = s.settings.todoistToken
        if (token.isNotBlank()) background { block(token) }
    }

    private fun background(block: () -> Unit) {
        Thread { runCatching(block).onFailure { Log.w(TAG, "background", it) } }.start()
    }

    fun clearDoneTasks() = update(false) { st -> st.copy(tasks = st.tasks.filterNot { it.done }) }

    // ---- Local events
    fun upsertEvent(e: Event) = update(false) { st ->
        val exists = st.events.any { it.id == e.id }
        st.copy(events = if (exists) st.events.map { if (it.id == e.id) e else it } else st.events + e)
    }

    fun deleteEvent(id: Long) = update(false) { st -> st.copy(events = st.events.filterNot { it.id == id }) }

    // ---- Locations
    fun addLocation(l: Loc, primary: Boolean = false) = updateSettings { s ->
        val rest = s.locations.filterNot { it.lat == l.lat && it.lon == l.lon }
        s.copy(locations = if (primary) listOf(l) + rest else rest + l)
    }

    fun removeLocation(id: Long) = updateSettings { s ->
        val left = s.locations.filterNot { it.id == id }
        s.copy(locations = left.ifEmpty { s.locations })
    }

    fun makePrimary(id: Long) = updateSettings { s ->
        val l = s.locations.find { it.id == id } ?: return@updateSettings s
        s.copy(locations = listOf(l) + s.locations.filterNot { it.id == id })
    }

    // ---- Chat
    /** A user message after a long pause starts a new conversation; the previous one goes to the history. */
    fun addChat(m: ChatMsg) {
        val last = s.chat.lastOrNull()
        if (m.role == "user" && last != null && m.ts - last.ts > ChatHistory.PAUSE_MS) ChatHistory.archive(s.chat)
        update(false) { st ->
            val base = if (m.role == "user" && last != null && m.ts - last.ts > ChatHistory.PAUSE_MS) emptyList() else st.chat
            st.copy(chat = (base + m).takeLast(60))
        }
    }
    /** Updates one card (by id) in whatever message holds it. */
    fun updateCard(id: Long, fn: (Card) -> Card) = update(false) { st ->
        st.copy(chat = st.chat.map { m -> if (m.cards.none { it.id == id }) m else m.copy(cards = m.cards.map { if (it.id == id) fn(it) else it }) })
    }
    /** Clears the pending question / chips of a message once it has been answered. */
    fun closeAsk(ts: Long) = update(false) { st -> st.copy(chat = st.chat.map { if (it.ts == ts) it.copy(ask = "", chips = emptyList()) else it }) }
    /** Manual order: [ids] top to bottom. */
    fun reorderAlarms(ids: List<Long>) = update(false) { st -> st.copy(alarms = st.alarms.map { a -> ids.indexOf(a.id).let { i -> if (i >= 0) a.copy(pos = i + 1) else a } }) }
    fun reorderTasks(ids: List<Long>) = update(false) { st -> st.copy(tasks = st.tasks.map { t -> ids.indexOf(t.id).let { i -> if (i >= 0) t.copy(pos = i + 1) else t } }) }

    /** "New conversation": the current one is kept in the history (not deleted) and the chat starts empty. */
    fun clearChat() {
        ChatHistory.archive(s.chat)
        update(false) { it.copy(chat = emptyList()) }
    }

    // ---- Settings
    fun updateSettings(fn: (Settings) -> Settings) {
        val old = s.settings
        update(false) { it.copy(settings = fn(it.settings)) }
        val new = s.settings
        if (old.locations != new.locations) Refresher.kickWeather()
        if (old.ics != new.ics) Refresher.kickCal()
        if (old.todoistToken != new.todoistToken) Refresher.kickTodoist()
        if (old.chatKeepDays != new.chatKeepDays) ChatHistory.purge()
        ctx?.let { c ->
            if (old.port != new.port) RemoteServer.start(c, new.port)
            else if (old.deviceName != new.deviceName) Discovery.register(c, new.port)
            if (old.preAlarmMin != new.preAlarmMin) AlarmScheduler.rescheduleAll(c)
            RootConf.write(c)
        }
    }
}
