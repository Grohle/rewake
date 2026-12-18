package app.rewake

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * Light haptic feedback (Taptic-like) using the vibrator's predefined effects.
 * tick: wheel pickers, sliders · click: toggles, page changes · heavy: confirmations · double: errors.
 * Calls are cheap and rate-limited so fast wheel spins don't queue up vibrations.
 */
object Haptics {
    @Volatile private var vib: Vibrator? = null
    @Volatile private var last = 0L

    fun init(ctx: Context) {
        if (vib != null) return
        vib = if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(VibratorManager::class.java)?.defaultVibrator
        else @Suppress("DEPRECATION") ctx.getSystemService(Vibrator::class.java)
    }

    private fun play(effect: Int, minGapMs: Long) {
        if (!Store.s.settings.haptics) return
        val v = vib ?: return
        if (!v.hasVibrator()) return
        val now = System.nanoTime() / 1_000_000
        if (now - last < minGapMs) return
        last = now
        runCatching {
            val e = VibrationEffect.createPredefined(effect)
            if (Build.VERSION.SDK_INT >= 33) v.vibrate(e, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH))
            else @Suppress("DEPRECATION") v.vibrate(e, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).build())
        }
    }

    fun tick() = play(VibrationEffect.EFFECT_TICK, 35)
    fun click() = play(VibrationEffect.EFFECT_CLICK, 60)
    fun heavy() = play(VibrationEffect.EFFECT_HEAVY_CLICK, 80)
    fun double() = play(VibrationEffect.EFFECT_DOUBLE_CLICK, 80)
}
