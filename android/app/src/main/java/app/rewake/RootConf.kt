package app.rewake

import android.content.Context
import java.io.File

/**
 * Configuration for the root daemon (main.sh), which reads it every 5 s:
 * charge limit, time zone, RTC power-on alarm, double-tap wake, watchdog.
 */
object RootConf {
    @Synchronized
    fun write(ctx: Context) {
        val st = Store.s
        val s = st.settings
        val next = AlarmScheduler.nextOverall(st.alarms)
        // Power the device on 3 min before (or before the sunrise light) if it is off
        val rtc = next?.second?.toEpochSecond()?.minus(180L + s.preAlarmMin * 60L)
        val txt = buildString {
            append("charge_limit=").append(s.chargeLimit).append('\n')
            if (s.timezone.isNotBlank()) append("timezone=").append(s.timezone).append('\n')
            append("rtc_wake=").append(rtc ?: "").append('\n')
            append("dt2w=").append(if (s.dt2w) 1 else 0).append('\n')
            append("watchdog=1\n")
        }
        runCatching {
            val f = File(ctx.filesDir, "root.conf")
            if (f.exists() && f.readText() == txt) return
            val tmp = File(ctx.filesDir, "root.conf.tmp")
            tmp.writeText(txt)
            tmp.renameTo(f)
        }
    }
}
