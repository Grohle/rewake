package app.rewake.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.rewake.AppState
import app.rewake.Fmt
import app.rewake.Haptics
import app.rewake.TimerItem
import app.rewake.Timers
import app.rewake.tr
import kotlinx.coroutines.delay

/** Timers + stopwatch (iOS Clock style). [visible]: only animate while this page is on screen. */
@Composable
fun TimersScreen(st: AppState, visible: Boolean) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val land = maxWidth > maxHeight
        if (land) Row(Modifier.fillMaxSize().padding(start = 40.dp, end = 40.dp, top = 30.dp, bottom = 30.dp), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            TimerColumn(st, visible, Modifier.weight(1f).fillMaxHeight())
            StopwatchColumn(st, visible, Modifier.weight(1f).fillMaxHeight())
        } else Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
            TimerColumn(st, visible, Modifier.weight(1f).fillMaxWidth())
            StopwatchColumn(st, visible, Modifier.weight(1f).fillMaxWidth())
        }
    }
}

/** Ticks every [periodMs] while [active] (each frame if 0). Only the reader recomposes. */
@Composable
private fun rememberTicker(active: Boolean, periodMs: Long): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(active, periodMs) {
        while (active) {
            if (periodMs <= 0) withFrameMillis { now = System.currentTimeMillis() }
            else { now = System.currentTimeMillis(); delay(periodMs - now % periodMs) }
        }
    }
    return now
}

@Composable
private fun RoundButton(text: String, bg: Color, fg: Color, size: Dp = 84.dp, onClick: () -> Unit) {
    Box(Modifier.size(size).clip(CircleShape).background(bg.copy(alpha = 0.25f)).tap { Haptics.click(); onClick() }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(size - 8.dp).clip(CircleShape).background(bg.copy(alpha = 0.35f)), contentAlignment = Alignment.Center) {
            Txt(text, 17.sp, color = fg, weight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

@Composable
private fun TimerColumn(st: AppState, visible: Boolean, modifier: Modifier) {
    val ctx = LocalContext.current
    var h by remember { mutableIntStateOf(0) }
    var m by remember { mutableIntStateOf(10) }
    var s by remember { mutableIntStateOf(0) }
    Column(modifier) {
        LargeTitle(tr("Timers", "Temporizadores"))
        Spacer(Modifier.height(12.dp))
        Column(Modifier.fillMaxSize().clip(RoundedCornerShape(22.dp)).background(Ios.card).verticalScroll(rememberScrollState()).padding(20.dp)) {
            // New timer
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Box(Modifier.width(420.dp).height(50.dp).clip(RoundedCornerShape(12.dp)).background(Ios.card2))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Wheel(24, h, { "%d h".format(it) }, { h = it }, 120.dp, itemH = 50.dp, visible = 3)
                    Wheel(60, m, { "%d min".format(it) }, { m = it }, 140.dp, itemH = 50.dp, visible = 3)
                    Wheel(60, s, { "%d s".format(it) }, { s = it }, 120.dp, itemH = 50.dp, visible = 3)
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1, 3, 5, 10, 15, 30).forEach { p ->
                    Box(Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(50)).background(Ios.card3)
                        .tap { Timers.start(ctx, p * 60_000L) }, contentAlignment = Alignment.Center) { Txt("$p min", 15.sp, weight = FontWeight.SemiBold) }
                }
            }
            Spacer(Modifier.height(14.dp))
            Pill(tr("Start", "Iniciar"), Modifier.fillMaxWidth(), bg = Ios.green.copy(alpha = 0.3f), fg = Ios.green, height = 52.dp) {
                val ms = ((h * 60L + m) * 60 + s) * 1000
                if (ms > 0) Timers.start(ctx, ms)
            }
            // Active timers
            if (st.timers.isNotEmpty()) {
                Spacer(Modifier.height(18.dp))
                val now = rememberTicker(visible && st.timers.any { it.running }, 1000)
                st.timers.sortedBy { it.left(now) }.forEach { t -> TimerRow(t, now) }
            }
        }
    }
}

@Composable
private fun TimerRow(t: TimerItem, now: Long) {
    val ctx = LocalContext.current
    val left = t.left(now)
    val frac = if (t.durationMs > 0) left.toFloat() / t.durationMs else 0f
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(84.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val w = 6.dp.toPx()
                drawArc(Color(0xFF3A3A3C), 0f, 360f, false, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), style = Stroke(w))
                drawArc(Ios.orange, -90f, 360f * frac, false, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), style = Stroke(w, cap = StrokeCap.Round))
            }
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Txt(Fmt.clock(left), 40.sp, family = Ios.display, weight = FontWeight.Light, tnum = true, color = if (t.running) Ios.label else Ios.label2)
            Txt(t.label, 14.sp, color = Ios.label2, maxLines = 1)
        }
        RoundButton(if (t.running) tr("Pause", "Pausa") else tr("Resume", "Seguir"), Ios.orange, Ios.orange, 64.dp) {
            if (t.running) Timers.pause(ctx, t.id) else Timers.resume(ctx, t.id)
        }
        Spacer(Modifier.width(10.dp))
        RoundButton("✕", Ios.card3, Ios.label, 64.dp) { Timers.cancel(ctx, t.id) }
    }
}

@Composable
private fun StopwatchColumn(st: AppState, visible: Boolean, modifier: Modifier) {
    val sw = st.stopwatch
    val now = rememberTicker(visible && sw.running, 0)
    val elapsed = sw.elapsed(if (sw.running) now else System.currentTimeMillis())
    Column(modifier) {
        LargeTitle(tr("Stopwatch", "Cronómetro"))
        Spacer(Modifier.height(12.dp))
        Column(Modifier.fillMaxSize().clip(RoundedCornerShape(22.dp)).background(Ios.card).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(10.dp))
            Txt(Fmt.stopwatch(elapsed), 78.sp, family = Ios.display, weight = FontWeight.Light, tnum = true, maxLines = 1)
            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                RoundButton(if (sw.running) tr("Lap", "Vuelta") else tr("Reset", "Reiniciar"), Ios.card3, Ios.label) {
                    if (sw.running) Timers.swLap() else Timers.swReset()
                }
                RoundButton(if (sw.running) tr("Stop", "Parar") else tr("Start", "Iniciar"), if (sw.running) Ios.red else Ios.green, if (sw.running) Ios.red else Ios.green) {
                    if (sw.running) Timers.swStop() else Timers.swStart()
                }
            }
            Spacer(Modifier.height(14.dp))
            Box(Modifier.fillMaxWidth().height(0.6.dp).background(Ios.sep))
            val laps = sw.laps
            LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                val diffs = laps.mapIndexed { i, v -> v - (if (i == 0) 0 else laps[i - 1]) }
                val best = diffs.minOrNull(); val worst = diffs.maxOrNull()
                itemsIndexed(diffs.reversed()) { idx, d ->
                    val n = diffs.size - idx
                    val color = when { diffs.size < 2 -> Ios.label; d == best -> Ios.green; d == worst -> Ios.red; else -> Ios.label }
                    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
                        Txt(tr("Lap $n", "Vuelta $n"), 17.sp, color = color, modifier = Modifier.weight(1f))
                        Txt(Fmt.stopwatch(d), 17.sp, color = color, tnum = true)
                    }
                    Box(Modifier.fillMaxWidth().height(0.6.dp).background(Ios.sep))
                }
            }
        }
    }
}
