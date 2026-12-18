package app.rewake

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

class App : Application() {
    companion object {
        const val CH_ALARM = "alarm"
        const val CH_SERVICE = "service"
    }

    override fun onCreate() {
        super.onCreate()
        Store.init(this)
        Haptics.init(this)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_ALARM, tr("Alarms", "Alarmas"), NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(null, null)
            enableVibration(false)
            setBypassDnd(true)
        })
        nm.createNotificationChannel(NotificationChannel(CH_SERVICE, tr("Service", "Servicio"), NotificationManager.IMPORTANCE_MIN).apply {
            setShowBadge(false)
        })
        AlarmScheduler.rescheduleAll(this)
        Refresher.start()
        RemoteService.start(this)
        Thread { Models.cleanup(this) }.start()
        LocalLlm.boot(this) // preloads the local models when "always loaded" is on
    }
}

/** Keeps the process and the remote-control server alive. */
class RemoteService : Service() {
    companion object {
        fun start(ctx: Context) {
            runCatching { ctx.startForegroundService(Intent(ctx, RemoteService::class.java)) }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Store.init(this)
        val n = Notification.Builder(this, App.CH_SERVICE)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle(tr("Rewake is running", "Rewake activo"))
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(7, n)
        RemoteServer.start(this, Store.s.settings.port)
        Refresher.start()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        RemoteServer.start(this, Store.s.settings.port)
        return START_STICKY
    }

    override fun onDestroy() {
        RemoteServer.stop()
        super.onDestroy()
    }
}

/** Whether one of Rewake's activities is in the foreground (no system alarm pop-up over our own screens). */
object UiState {
    private val count = java.util.concurrent.atomic.AtomicInteger()
    val visible: Boolean get() = count.get() > 0
    fun resumed(on: Boolean) { if (on) count.incrementAndGet() else count.updateAndGet { maxOf(0, it - 1) } }
}
