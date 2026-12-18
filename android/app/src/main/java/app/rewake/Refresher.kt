package app.rewake

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Refresca tiempo (30 min) y calendarios ICS (15 min) en segundo plano. */
object Refresher {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private val wake = Channel<Unit>(Channel.CONFLATED)
    @Volatile private var forceWeather = true
    @Volatile private var forceCal = true
    @Volatile private var forceTodoist = true
    private var lastTodoist = 0L
    private var lastWeatherTry = 0L
    private var lastCalTry = 0L

    @Synchronized
    fun start() {
        if (job?.isActive == true) return
        job = scope.launch {
            while (isActive) {
                runCatching { tick() }.onFailure { Log.e("Refresher", "tick", it) }
                withTimeoutOrNull(60_000) { wake.receive() }
            }
        }
    }

    fun kickWeather() { forceWeather = true; wake.trySend(Unit) }
    fun kickCal() { forceCal = true; wake.trySend(Unit) }
    fun kickTodoist() { forceTodoist = true; wake.trySend(Unit) }
    fun kickAll() { forceWeather = true; forceCal = true; forceTodoist = true; wake.trySend(Unit) }

    private fun tick() {
        // Todoist: every 5 min (or right away when kicked)
        val tnow = System.currentTimeMillis()
        if (Store.s.settings.todoistToken.isNotBlank() && (forceTodoist || tnow - lastTodoist > 5 * 60_000L)) {
            forceTodoist = false
            lastTodoist = tnow
            val err = Todoist.sync()
            Store.transient { it.copy(todoistErr = err, todoistSynced = if (err.isEmpty()) tnow else it.todoistSynced) }
        }
        val now = System.currentTimeMillis()
        val st = Store.s
        val locs = st.settings.locations
        val weatherStale = locs.any { l -> st.weather[l.id]?.let { now - it.fetched > 30 * 60_000L } ?: true }
        if ((forceWeather || weatherStale) && (forceWeather || now - lastWeatherTry > 5 * 60_000L)) {
            lastWeatherTry = now
            forceWeather = false
            val got = HashMap<Long, Weather>()
            var err = ""
            for (l in locs) {
                try { got[l.id] = WeatherApi.fetch(l.lat, l.lon) }
                catch (e: Exception) { Log.w("Refresher", "weather ${l.name}", e); err = e.message ?: e.javaClass.simpleName }
            }
            val ids = locs.map { it.id }.toSet()
            Store.update(false) { it.copy(weather = (it.weather + got).filterKeys { k -> k in ids }, weatherErr = err) }
        }

        val calStale = now - st.calFetched > 15 * 60_000L
        if ((forceCal || calStale) && (forceCal || now - lastCalTry > 5 * 60_000L)) {
            lastCalTry = now
            forceCal = false
            val urls = st.settings.ics.lines().map { it.trim() }.filter { it.startsWith("http") || it.startsWith("webcal") }
            if (urls.isEmpty()) {
                Store.update(false) { it.copy(cal = emptyList(), calFetched = now, calErr = "") }
                return
            }
            val zone = ZoneId.systemDefault()
            val from = LocalDate.now().atStartOfDay(zone).toInstant().toEpochMilli()
            val to = LocalDate.now().plusDays(15).atStartOfDay(zone).toInstant().toEpochMilli()
            val all = ArrayList<CalEvent>()
            val errs = ArrayList<String>()
            for (u in urls) {
                try {
                    all += Ics.parse(Http.get(u, 20000), from, to, zone)
                } catch (e: Exception) {
                    errs += (u.substringAfter("://").substringBefore('/') + ": " + (e.message ?: "error"))
                }
            }
            Store.update(false) {
                it.copy(cal = if (errs.size == urls.size) it.cal else all.sortedBy { e -> e.start },
                    calFetched = now, calErr = errs.joinToString("; "))
            }
        }
    }
}

/** Merges ICS and local events into a sorted list starting at [fromMs]. */
object Agenda {
    fun items(st: AppState, fromMs: Long, days: Int): List<CalEvent> =
        range(st, fromMs, LocalDate.now().plusDays(days.toLong()).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli())

    /** Feed + local events overlapping [fromMs, endMs), sorted. */
    fun range(st: AppState, fromMs: Long, endMs: Long): List<CalEvent> {
        val zone = ZoneId.systemDefault()
        val locals = st.events.mapNotNull { e ->
            runCatching {
                val d = LocalDate.parse(e.date)
                if (e.start.isBlank()) {
                    val s = d.atStartOfDay(zone).toInstant().toEpochMilli()
                    CalEvent(e.title, s, d.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(), true, e.location, true, e.id)
                } else {
                    val s = d.atTime(LocalTime.parse(e.start)).atZone(zone).toInstant().toEpochMilli()
                    val en = if (e.end.isBlank()) s else d.atTime(LocalTime.parse(e.end)).atZone(zone).toInstant().toEpochMilli()
                    CalEvent(e.title, s, maxOf(s, en), false, e.location, true, e.id)
                }
            }.getOrNull()
        }
        return (st.cal + locals)
            .filter { (if (it.end > it.start) it.end else it.start + 1) > fromMs && it.start < endMs }
            .sortedWith(compareBy<CalEvent>({ it.start }, { !it.allDay }))
    }
}
