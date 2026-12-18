package app.rewake

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/** Foreground service that plays the alarm. */
class AlarmService : Service() {

    companion object {
        const val START = "app.rewake.RING"
        const val SNOOZE = "app.rewake.SNOOZE"
        const val STOP = "app.rewake.STOP"
        private const val NOTIF_ID = 42
        const val TEST_ID = -1L

        fun start(ctx: Context, id: Long) {
            ctx.startForegroundService(Intent(ctx, AlarmService::class.java).setAction(START).putExtra("id", id))
        }

        const val START_TIMER = "app.rewake.RING_TIMER"

        fun startTimer(ctx: Context, timerId: Long) {
            ctx.startForegroundService(Intent(ctx, AlarmService::class.java).setAction(START_TIMER).putExtra("id", timerId))
        }

        fun send(ctx: Context, action: String, minutes: Int = 0) {
            if (Store.s.ringing == null) return
            runCatching { ctx.startService(Intent(ctx, AlarmService::class.java).setAction(action).putExtra("min", minutes)) }
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var wake: PowerManager.WakeLock? = null
    private var currentId = Long.MIN_VALUE
    private var currentTimer = 0L
    private var savedVolume = -1

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Store.init(this)
        when (intent?.action) {
            START -> { currentTimer = 0; ring(intent.getLongExtra("id", TEST_ID)) }
            START_TIMER -> ringTimer(intent.getLongExtra("id", 0))
            SNOOZE -> snooze(intent.getIntExtra("min", 0))
            STOP -> stopRinging()
            else -> if (Store.s.ringing == null) stopSelf()
        }
        return START_NOT_STICKY
    }

    /** A finished timer rings like an alarm: "Stop" removes it, "snooze" = +1 minute. */
    private fun ringTimer(timerId: Long) {
        val t = Store.s.timers.find { it.id == timerId } ?: return
        currentTimer = timerId
        val now = LocalTime.now()
        ring(TEST_ID, Alarm(TEST_ID, now.hour, now.minute, t.label, snooze = true, snoozeMin = 1,
            sound = "builtin:campanas", volume = 75, ramp = 0))
    }

    private fun ring(id: Long, preset: Alarm? = null) {
        val now = LocalTime.now()
        val a = preset ?: Store.s.alarms.find { it.id == id }
            ?: Alarm(TEST_ID, now.hour, now.minute, tr("Test alarm", "Prueba de alarma"), snooze = true, snoozeMin = Store.s.settings.snoozeMin)

        startForeground(NOTIF_ID, notification(a), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)

        stopPlayer()
        handler.removeCallbacksAndMessages(null)
        currentId = a.id

        if (a.id != TEST_ID) {
            // One-time alarms switch off after ringing (like iOS). Clears any snooze.
            Store.update { st ->
                st.copy(alarms = st.alarms.map {
                    if (it.id == a.id) it.copy(snoozeAt = 0, enabled = if (it.days == 0) false else it.enabled, date = if (it.days == 0) "" else it.date) else it
                })
            }
        }
        Store.setRinging(Ringing(a.id, a.label, System.currentTimeMillis(), a.snooze, a.snoozeMin, timer = currentTimer != 0L))

        if (wake == null) {
            wake = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "rewake:ring")
                .apply { setReferenceCounted(false) }
        }
        wake?.acquire((Store.s.settings.ringMax + 1) * 60_000L)

        play(a)
        runCatching {
            startActivity(Intent(this, AlarmActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION))
        }
        handler.postDelayed({ stopRinging() }, Store.s.settings.ringMax * 60_000L)
    }

    private fun play(a: Alarm) {
        val am = getSystemService(AudioManager::class.java)
        val max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM)
        if (savedVolume < 0) savedVolume = am.getStreamVolume(AudioManager.STREAM_ALARM)
        runCatching { am.setStreamVolume(AudioManager.STREAM_ALARM, (max * a.volume / 100f).roundToInt().coerceIn(1, max), 0) }

        fun mk(key: String) = MediaPlayer().apply {
            setAudioAttributes(Sounds.alarmAttrs)
            setDataSource(this@AlarmService, Sounds.uri(this@AlarmService, key))
            isLooping = true
            prepare()
        }
        player = try { mk(a.sound) } catch (e: Exception) {
            Log.w("Ring", "sound failed, fallback", e)
            runCatching { mk("builtin:amanecer") }.getOrNull()
        }
        val p = player ?: return
        if (a.ramp <= 0) {
            p.setVolume(1f, 1f)
        } else {
            // Perceptual ramp: the gain rises evenly in decibels (from almost silent to the chosen
            // volume), so the loudness grows steadily for the whole ramp instead of jumping at the start.
            val t0 = android.os.SystemClock.elapsedRealtime()
            val total = a.ramp * 1000L
            p.setVolume(Sounds.rampGain(0f), Sounds.rampGain(0f))
            val r = object : Runnable {
                override fun run() {
                    val pl = player ?: return
                    val f = ((android.os.SystemClock.elapsedRealtime() - t0).toFloat() / total).coerceIn(0f, 1f)
                    val v = Sounds.rampGain(f)
                    runCatching { pl.setVolume(v, v) }
                    if (f < 1f) handler.postDelayed(this, 200)
                }
            }
            handler.postDelayed(r, 200)
        }
        p.start()
    }

    private fun snooze(minutes: Int) {
        if (currentTimer != 0L) {
            // Timer "+1 min" (or the requested minutes): restart it
            val t = Store.s.timers.find { it.id == currentTimer }
            Timers.cancel(this, currentTimer)
            currentTimer = 0
            Timers.start(this, (if (minutes > 0) minutes else 1) * 60_000L, t?.label ?: "")
            stopRinging()
            return
        }
        val id = currentId
        val min = if (minutes > 0) minutes else Store.s.ringing?.snoozeMin ?: Store.s.settings.snoozeMin
        if (id != TEST_ID && id != Long.MIN_VALUE) {
            Store.update { st ->
                st.copy(alarms = st.alarms.map {
                    if (it.id == id) it.copy(snoozeAt = System.currentTimeMillis() + min * 60_000L) else it
                })
            }
        }
        stopRinging()
    }

    private fun stopPlayer() {
        player?.runCatching { stop(); release() }
        player = null
    }

    private fun stopRinging() {
        if (currentTimer != 0L) { Timers.cancel(this, currentTimer); currentTimer = 0 }
        handler.removeCallbacksAndMessages(null)
        stopPlayer()
        if (savedVolume >= 0) {
            runCatching { getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_ALARM, savedVolume, 0) }
            savedVolume = -1
        }
        wake?.runCatching { if (isHeld) release() }
        Store.setRinging(null)
        currentId = Long.MIN_VALUE
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        stopPlayer()
        wake?.runCatching { if (isHeld) release() }
        if (Store.s.ringing != null) Store.setRinging(null)
        super.onDestroy()
    }

    private fun notification(a: Alarm): Notification {
        val full = PendingIntent.getActivity(
            this, 0, Intent(this, AlarmActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        fun act(action: String, code: Int) = PendingIntent.getService(
            this, code, Intent(this, AlarmService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        // While Rewake is on screen it shows its own ringing screen: no system pop-up over it.
        // Otherwise (app in the background or screen off) the full-screen alarm notification is the safety net.
        val quiet = UiState.visible && getSystemService(android.os.PowerManager::class.java).isInteractive
        val b = Notification.Builder(this, if (quiet) App.CH_SERVICE else App.CH_ALARM)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle(a.label)
            .setContentText(LocalTime.of(a.hour, a.minute).format(DateTimeFormatter.ofPattern("HH:mm")))
            .setCategory(Notification.CATEGORY_ALARM)
            .setOngoing(true)
            .setContentIntent(full)
        if (!quiet) b.setFullScreenIntent(full, true)
        if (a.snooze) b.addAction(Notification.Action.Builder(null, tr("Snooze", "Posponer"), act(SNOOZE, 11)).build())
        b.addAction(Notification.Action.Builder(null, tr("Stop", "Detener"), act(STOP, 12)).build())
        return b.build()
    }
}
