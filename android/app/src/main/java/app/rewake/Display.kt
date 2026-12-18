package app.rewake

import android.animation.ValueAnimator
import android.app.Activity
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.LinearInterpolator
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import java.time.LocalTime
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow

enum class Mode { ACTIVE, IDLE, SUNRISE }

/**
 * Controls screen state and brightness outside Compose (no recompositions):
 * - ACTIVE: normal UI, automatic brightness from the light sensor (or manual).
 * - IDLE: always-on display (time at minimum brightness) or black.
 * - SUNRISE: gradual light before the alarm.
 * Brightness ramps use ValueAnimator (vsync-synchronised).
 */
class DisplayController(private val act: Activity) : SensorEventListener {
    val mode = mutableStateOf(Mode.ACTIVE)
    val sunrise = mutableFloatStateOf(0f)
    /** true while the user has something open (editor, assistant) and the screen must not go idle. */
    var hold = false

    private val h = Handler(Looper.getMainLooper())
    private var lux = -1f
    private var lastTouch = System.currentTimeMillis()
    private var lastWakeReq = 0L
    private var applied = -2f
    private var animator: ValueAnimator? = null
    private var animTarget = -2f
    private val sm = act.getSystemService(SensorManager::class.java)

    fun start() {
        sm?.getDefaultSensor(Sensor.TYPE_LIGHT)?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
        h.removeCallbacks(tick)
        h.post(tick)
    }

    fun stop() {
        sm?.unregisterListener(this)
        h.removeCallbacks(tick)
    }

    override fun onSensorChanged(e: SensorEvent) {
        val v = e.values[0].coerceAtLeast(0f)
        lux = if (lux < 0) v else lux + (v - lux) * 0.25f // smoothing
    }

    override fun onAccuracyChanged(s: Sensor?, a: Int) {}

    /** First touch: if idle, wake up with a ramp and return true (consume the event). */
    fun touch(): Boolean {
        lastTouch = System.currentTimeMillis()
        if (mode.value != Mode.ACTIVE) {
            mode.value = Mode.ACTIVE
            animateTo(activeTarget(), 1400, ease = true)
            return true
        }
        return false
    }

    fun autoLevel(): Float {
        val s = Store.s.settings
        if (!s.brightAuto) return s.brightManual
        val l = if (lux < 0) 50f else lux
        val b = (ln(1f + l) / ln(2001f)).coerceIn(0f, 1f)
        return ((0.01f + 0.9f * b * b) * 2f.pow(s.brightOffset * 1.5f)).coerceIn(0f, 1f)
    }

    private fun activeTarget(): Float {
        val s = Store.s.settings
        val night = Night.isNight(LocalTime.now(), s)
        val a = autoLevel()
        return if (night) minOf(a, s.nightCap) else a
    }

    private val tick = object : Runnable {
        override fun run() {
            evaluate()
            h.postDelayed(this, 1000)
        }
    }

    private fun evaluate() {
        val st = Store.s
        val s = st.settings
        val now = System.currentTimeMillis()
        if (st.wakeReq > lastWakeReq) { lastWakeReq = st.wakeReq; lastTouch = now; if (mode.value != Mode.ACTIVE) touch() }

        // Sunrise light before the alarm
        val next = AlarmScheduler.nextOverall(st.alarms)
        val preMs = s.preAlarmMin * 60_000L
        val left = next?.second?.toInstant()?.toEpochMilli()?.minus(now) ?: Long.MAX_VALUE
        val inSunrise = st.ringing == null && preMs > 0 && left in 0..preMs
        val inPost = st.lastAlarmEnd > 0 && now - st.lastAlarmEnd < s.postAlarmMin * 60_000L

        when {
            st.ringing != null -> {
                if (mode.value != Mode.ACTIVE) mode.value = Mode.ACTIVE
                lastTouch = now
                animateTo(maxOf(0.6f, activeTarget()), 800, ease = true)
                return
            }
            inSunrise && st.banner == null && now - lastTouch > s.idleSec * 1000L -> {
                val p = (1f - left.toFloat() / preMs).coerceIn(0f, 1f)
                sunrise.floatValue = p
                if (mode.value != Mode.SUNRISE) mode.value = Mode.SUNRISE
                animateTo(s.sunriseMax * p * p, 1000, ease = false)
                return
            }
        }

        val idleOk = !hold && !inPost && now - lastTouch > s.idleSec * 1000L
        if (mode.value != Mode.IDLE && idleOk) {
            mode.value = Mode.IDLE
            animateTo(if (s.aod) s.idleLevel else 0f, 1500, ease = true)
            return
        }
        if (mode.value == Mode.IDLE) {
            animateTo(if (s.aod) s.idleLevel else 0f, 1500, ease = true)
            return
        }
        if (mode.value == Mode.SUNRISE) { mode.value = Mode.ACTIVE }
        val t = activeTarget()
        // Hysteresis: only re-target on noticeable changes (avoids animating on sensor noise)
        if (animator?.isRunning != true && abs(t - applied) > maxOf(0.04f, applied * 0.25f)) animateTo(t, 2500, ease = true)
    }

    private fun animateTo(target: Float, ms: Long, ease: Boolean) {
        val tgt = target.coerceIn(0f, 1f)
        if (abs(tgt - animTarget) < 0.002f && animator?.isRunning == true) return
        if (abs(tgt - applied) < 0.002f) { animator?.cancel(); animTarget = tgt; return }
        animator?.cancel()
        animTarget = tgt
        val from = if (applied < 0) tgt else applied
        // Perceptual ramp: interpolate on a log scale (that's how the eye perceives brightness)
        val a = ln(from + 0.004f)
        val b = ln(tgt + 0.004f)
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = if (ease) maxOf(ms, 1800L) else ms
            interpolator = if (ease) AccelerateDecelerateInterpolator() else LinearInterpolator()
            addUpdateListener {
                val t = it.animatedValue as Float
                apply(if (t >= 1f) tgt else (kotlin.math.exp(a + (b - a) * t) - 0.004f).coerceIn(0f, 1f))
            }
            start()
        }
    }

    /** Applies brightness only when the real panel level (1..255) changes: avoids useless work. */
    private var lastApplyAt = 0L

    private fun apply(v: Float) {
        val level = (v * 254).toInt()
        if (applied >= 0 && level == (applied * 254).toInt() && v != animTarget) return
        // Max ~30 updates/s: every attribute change costs a window relayout
        val t = System.nanoTime()
        if (v != animTarget && t - lastApplyAt < 32_000_000L) return
        lastApplyAt = t
        applied = v
        val w = act.window
        w.attributes = w.attributes.also { it.screenBrightness = v.coerceIn(0f, 1f) }
    }

    companion object {
        /** Real backlight % for a brightness value (level 1..255). */
        fun pct(v: Float): String {
            val level = (v * 254).toInt() + 1
            val p = level * 100f / 255f
            return if (p < 10) "%.1f %%".format(I18n.locale, p) else "${p.toInt()} %"
        }
    }
}
