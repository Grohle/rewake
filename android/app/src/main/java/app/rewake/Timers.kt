package app.rewake

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import org.json.JSONObject

/** Countdown timer. Running: endAt > 0. Paused: endAt == 0 and remainingMs > 0. */
data class TimerItem(
    val id: Long,
    val label: String,
    val durationMs: Long,
    val endAt: Long = 0,
    val remainingMs: Long = durationMs,
) {
    val running: Boolean get() = endAt > 0
    fun left(now: Long = System.currentTimeMillis()): Long = if (running) (endAt - now).coerceAtLeast(0) else remainingMs

    fun toJson(): JSONObject = JSONObject().put("id", id).put("label", label).put("durationMs", durationMs)
        .put("endAt", endAt).put("remainingMs", remainingMs)

    companion object {
        fun from(o: JSONObject) = TimerItem(o.getLong("id"), o.optString("label"), o.getLong("durationMs"),
            o.optLong("endAt"), o.optLong("remainingMs"))
    }
}

/** Stopwatch. Running: startedAt > 0. Elapsed = accumulated + (now - startedAt). */
data class Stopwatch(val startedAt: Long = 0, val accumulated: Long = 0, val laps: List<Long> = emptyList()) {
    val running: Boolean get() = startedAt > 0
    fun elapsed(now: Long = System.currentTimeMillis()): Long = accumulated + if (running) now - startedAt else 0

    fun toJson(): JSONObject = JSONObject().put("startedAt", startedAt).put("accumulated", accumulated)
        .put("laps", laps.toJsonArray { it })

    companion object {
        fun from(o: JSONObject?) = if (o == null) Stopwatch() else Stopwatch(
            o.optLong("startedAt"), o.optLong("accumulated"),
            o.optJSONArray("laps")?.let { a -> (0 until a.length()).map { a.getLong(it) } } ?: emptyList(),
        )
    }
}

object Timers {
    const val ACTION = "app.rewake.TIMER"

    private fun pi(ctx: Context, id: Long): PendingIntent = PendingIntent.getBroadcast(
        ctx, ((id xor 0x5EED) and 0x7fffffff).toInt(),
        Intent(ctx, AlarmReceiver::class.java).setAction(ACTION).putExtra("id", id),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** (Re)schedules every running timer with setAlarmClock (same reliability as alarms). */
    fun schedule(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val show = PendingIntent.getActivity(ctx, 2, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        Store.s.timers.forEach { t ->
            if (t.running) {
                val at = maxOf(t.endAt, System.currentTimeMillis() + 500)
                runCatching { am.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), pi(ctx, t.id)) }
                    .onFailure { am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi(ctx, t.id)) }
            } else am.cancel(pi(ctx, t.id))
        }
    }

    private fun cancelPi(ctx: Context, id: Long) = ctx.getSystemService(AlarmManager::class.java).cancel(pi(ctx, id))

    fun label(ms: Long): String = tr("Timer", "Temporizador") + " " + Fmt.duration(ms)

    fun start(ctx: Context, durationMs: Long, label: String = ""): TimerItem {
        val d = durationMs.coerceIn(1000, 24 * 3600_000L)
        val t = TimerItem(newId(), label.ifBlank { label(d) }, d, System.currentTimeMillis() + d, d)
        Store.update(false) { it.copy(timers = it.timers + t) }
        schedule(ctx)
        Haptics.heavy()
        return t
    }

    fun pause(ctx: Context, id: Long) {
        Store.update(false) { st -> st.copy(timers = st.timers.map { if (it.id == id && it.running) it.copy(endAt = 0, remainingMs = it.left()) else it }) }
        cancelPi(ctx, id)
    }

    fun resume(ctx: Context, id: Long) {
        Store.update(false) { st -> st.copy(timers = st.timers.map { if (it.id == id && !it.running) it.copy(endAt = System.currentTimeMillis() + it.remainingMs) else it }) }
        schedule(ctx)
    }

    fun cancel(ctx: Context, id: Long) {
        cancelPi(ctx, id)
        Store.update(false) { st -> st.copy(timers = st.timers.filterNot { it.id == id }) }
    }

    fun cancelAll(ctx: Context) = Store.s.timers.forEach { cancel(ctx, it.id) }

    fun addTime(ctx: Context, id: Long, ms: Long) {
        Store.update(false) { st ->
            st.copy(timers = st.timers.map {
                if (it.id != id) it else if (it.running) it.copy(endAt = it.endAt + ms, durationMs = it.durationMs + ms)
                else it.copy(remainingMs = it.remainingMs + ms, durationMs = it.durationMs + ms)
            })
        }
        schedule(ctx)
    }

    // ---- Stopwatch
    fun swStart() { Store.update(false) { st -> if (st.stopwatch.running) st else st.copy(stopwatch = st.stopwatch.copy(startedAt = System.currentTimeMillis())) } }
    fun swStop() { Store.update(false) { st -> val s = st.stopwatch; if (!s.running) st else st.copy(stopwatch = s.copy(startedAt = 0, accumulated = s.elapsed())) } }
    fun swReset() { Store.update(false) { it.copy(stopwatch = Stopwatch()) } }
    fun swLap() { Store.update(false) { st -> val s = st.stopwatch; if (!s.running) st else st.copy(stopwatch = s.copy(laps = s.laps + s.elapsed())) } }
}
