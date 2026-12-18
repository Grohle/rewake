package app.rewake

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

object AlarmScheduler {
    private const val REQ_PRE = 900_001
    private const val REQ_REMIND = 900_002

    private fun regular(a: Alarm, now: ZonedDateTime): ZonedDateTime? {
        if (a.days == 0 && a.date.isNotBlank()) {
            val d = runCatching { java.time.LocalDate.parse(a.date) }.getOrNull() ?: return null
            val at = d.atTime(a.hour, a.minute).atZone(now.zone)
            return if (at.isAfter(now)) at else null
        }
        var c = now.withHour(a.hour).withMinute(a.minute).withSecond(0).withNano(0)
        if (!c.isAfter(now)) c = c.plusDays(1)
        if (a.days == 0) return c
        repeat(8) {
            if (a.days and (1 shl (c.dayOfWeek.value - 1)) != 0) return c
            c = c.plusDays(1)
        }
        return null
    }

    /** Next trigger of an alarm (including a pending snooze). */
    fun next(a: Alarm, now: ZonedDateTime = ZonedDateTime.now()): ZonedDateTime? {
        val nowMs = now.toInstant().toEpochMilli()
        val snooze = if (a.snoozeAt > nowMs) Instant.ofEpochMilli(a.snoozeAt).atZone(now.zone) else null
        val reg = if (a.enabled) regular(a, now) else null
        return listOfNotNull(snooze, reg).minOrNull()
    }

    fun nextOverall(alarms: List<Alarm>, now: ZonedDateTime = ZonedDateTime.now()): Pair<Alarm, ZonedDateTime>? =
        alarms.mapNotNull { a -> next(a, now)?.let { a to it } }.minByOrNull { it.second }

    fun taskTime(t: Task): Long? = Reminders.dueMs(t)

    private fun req(id: Long) = (id and 0x7fffffff).toInt()

    private fun firePi(ctx: Context, id: Long): PendingIntent = PendingIntent.getBroadcast(
        ctx, req(id),
        Intent(ctx, AlarmReceiver::class.java).setAction(AlarmReceiver.FIRE).putExtra("id", id),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun simplePi(ctx: Context, action: String, code: Int): PendingIntent = PendingIntent.getBroadcast(
        ctx, code, Intent(ctx, AlarmReceiver::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun cancel(ctx: Context, id: Long) {
        ctx.getSystemService(AlarmManager::class.java).cancel(firePi(ctx, id))
    }

    private fun schedFile(ctx: Context) = File(ctx.filesDir, "sched.txt")

    fun rescheduleAll(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val show = PendingIntent.getActivity(ctx, 1, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val st = Store.s
        val now = ZonedDateTime.now()
        val sched = StringBuilder()
        for (a in st.alarms) {
            val pi = firePi(ctx, a.id)
            val t = next(a, now)
            if (t == null) { am.cancel(pi); continue }
            val ms = t.toInstant().toEpochMilli()
            sched.append(a.id).append('=').append(ms).append('\n')
            try {
                am.setAlarmClock(AlarmManager.AlarmClockInfo(ms, show), pi)
            } catch (e: SecurityException) {
                Log.w("Sched", "setAlarmClock denied, fallback", e)
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, pi)
            }
        }
        runCatching { schedFile(ctx).writeText(sched.toString()) }

        // Sunrise light: wake the screen N minutes before
        val next = nextOverall(st.alarms, now)
        val prePi = simplePi(ctx, AlarmReceiver.PRE, REQ_PRE)
        val preMin = st.settings.preAlarmMin
        if (next != null && preMin > 0) {
            val preMs = next.second.toInstant().toEpochMilli() - preMin * 60_000L
            if (preMs > System.currentTimeMillis()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, preMs, prePi)
            else am.cancel(prePi)
        } else am.cancel(prePi)

        // Timed reminders
        val remPi = simplePi(ctx, AlarmReceiver.REMIND, REQ_REMIND)
        val nextTask = st.tasks.filter { !it.done && it.nextAt > 0 }.minOfOrNull { it.nextAt }
        if (nextTask != null) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, maxOf(nextTask, System.currentTimeMillis() + 1000), remPi)
        else am.cancel(remPi)

        Timers.schedule(ctx)
        RootConf.write(ctx)
    }

    /** On boot: if an alarm was due < 60 min ago and didn't ring (device off), ring it now. */
    fun checkMissed(ctx: Context): Boolean {
        val f = schedFile(ctx)
        if (!f.exists()) return false
        val now = System.currentTimeMillis()
        val missed = f.readLines().mapNotNull { l ->
            val p = l.split('='); if (p.size != 2) null else p[0].toLongOrNull()?.let { it to (p[1].toLongOrNull() ?: 0L) }
        }.filter { (_, at) -> at in (now - 60 * 60_000L)..now }.maxByOrNull { it.second } ?: return false
        if (Store.s.alarms.none { it.id == missed.first }) return false
        Log.w("Sched", "alarma perdida ${missed.first}, sonando ahora")
        AlarmService.start(ctx, missed.first)
        return true
    }

    @Suppress("unused")
    private fun today() = LocalDate.now()
}
