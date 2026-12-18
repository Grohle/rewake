package app.rewake

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager

class AlarmReceiver : BroadcastReceiver() {
    companion object {
        const val FIRE = "app.rewake.FIRE"
        const val PRE = "app.rewake.PRE"
        const val REMIND = "app.rewake.REMIND"
    }

    override fun onReceive(ctx: Context, intent: Intent) {
        Store.init(ctx)
        when (intent.action) {
            FIRE -> {
                val id = intent.getLongExtra("id", -1L)
                val a = Store.s.alarms.find { it.id == id } ?: return
                if (!a.enabled && a.snoozeAt == 0L) return
                AlarmService.start(ctx, id)
            }
            PRE -> wakeScreen(ctx)
            REMIND -> remind(ctx)
            Timers.ACTION -> {
                val id = intent.getLongExtra("id", -1L)
                val t = Store.s.timers.find { it.id == id } ?: return
                if (t.running) AlarmService.startTimer(ctx, id)
            }
        }
    }

    private fun remind(ctx: Context) {
        val before = Store.s.banner?.ts
        Reminders.fire(ctx)
        if (Store.s.banner?.ts != before) wakeScreen(ctx)
    }

    @Suppress("DEPRECATION")
    private fun wakeScreen(ctx: Context) {
        Store.requestWake()
        runCatching {
            ctx.getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "rewake:wake")
                .acquire(3000)
        }
        runCatching {
            ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Store.init(ctx)
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) AlarmScheduler.checkMissed(ctx)
        AlarmScheduler.rescheduleAll(ctx)
        RemoteService.start(ctx)
        Refresher.start()
    }
}
