package app.rewake

import android.app.KeyguardManager
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import app.rewake.ui.RingingScreen

/** Ringing alarm screen (shown on top of everything). */
class AlarmActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        getSystemService(KeyguardManager::class.java)?.requestDismissKeyguard(this, null)
        @Suppress("DEPRECATION")
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or WindowManager.LayoutParams.FLAG_FULLSCREEN)
        window.attributes = window.attributes.also { it.screenBrightness = 0.8f }
        window.decorView
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let {
                it.hide(WindowInsets.Type.systemBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        }
        setContent {
            val st by Store.state.collectAsState()
            val now = rememberNow()
            val r = st.ringing
            LaunchedEffect(r == null) { if (r == null) finish() }
            // split layout: the ringing screen stays in the clock pane, the side pane stays dark
            androidx.compose.foundation.layout.BoxWithConstraints(androidx.compose.ui.Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black)) {
                val split = st.settings.layout == "split" && maxWidth > maxHeight
                val w = with(androidx.compose.ui.platform.LocalDensity.current) { splitGeo(st.settings, constraints.maxWidth).leftEnd.toDp() }
                androidx.compose.foundation.layout.Box(if (split) androidx.compose.ui.Modifier.width(w).fillMaxHeight() else androidx.compose.ui.Modifier.fillMaxSize()) {
                    if (r != null) RingingScreen(r, now, st.settings.use24h,
                        onSnooze = { m -> AlarmService.send(this@AlarmActivity, AlarmService.SNOOZE, m) },
                        onStop = { AlarmService.send(this@AlarmActivity, AlarmService.STOP) })
                }
            }
        }
    }

    override fun onResume() { super.onResume(); UiState.resumed(true) }
    override fun onPause() { UiState.resumed(false); super.onPause() }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && Build.VERSION.SDK_INT >= 30) window.insetsController?.let {
            it.hide(WindowInsets.Type.systemBars())
            it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            AlarmService.send(this, if (Store.s.ringing?.canSnooze == true) AlarmService.SNOOZE else AlarmService.STOP)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }
}
