package app.rewake.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.rewake.AppState
import app.rewake.Haptics
import app.rewake.Page
import java.time.LocalDateTime

/**
 * Side pane of the split layout (right third, beyond the case's bar): the user's widgets stacked
 * vertically and a dock to open pages in the clock pane, talk to the assistant or open Settings.
 */
@Composable
fun SplitSidePane(
    st: AppState, minute: LocalDateTime, open: String?, modifier: Modifier,
    onOpen: (String) -> Unit, onVoice: () -> Unit, onAssistant: () -> Unit,
) {
    Column(modifier.padding(start = 6.dp, end = 26.dp, top = 30.dp, bottom = 24.dp)) {
        HomeWidgets(st, minute, onOpen, Modifier.weight(1f).fillMaxWidth(), stacked = true)
        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            VoiceButton(Modifier, 54.dp, onTap = onVoice, onLong = onAssistant)
            val pages = Page.list(st.settings)
            listOf(Page.ALARMS, Page.CALENDAR, Page.TIMERS, Page.SETTINGS).filter { it in pages }.forEach { id ->
                DockButton(id, open == id) { Haptics.click(); onOpen(id) }
            }
        }
    }
}

@Composable
private fun DockButton(id: String, selected: Boolean, onClick: () -> Unit) {
    val fg = if (selected) Color.Black else Ios.label
    Box(Modifier.size(54.dp).clip(CircleShape).background(if (selected) Ios.orange else Color.White.copy(alpha = 0.08f)).tap(onClick = onClick),
        contentAlignment = Alignment.Center) {
        when (id) {
            Page.ALARMS -> AlarmIcon(fg, 24.dp)
            Page.CALENDAR -> CalendarGlyph(fg, 22.dp)
            Page.TIMERS -> Txt("⏱", 21.sp, color = fg)
            else -> GearGlyph(fg, 24.dp)
        }
    }
}

@Composable
private fun CalendarGlyph(c: Color, size: Dp) = Canvas(Modifier.size(size)) {
    val w = this.size.width; val sw = w * 0.09f
    drawRoundRect(c, Offset(sw, w * 0.16f), Size(w - 2 * sw, w * 0.76f), androidx.compose.ui.geometry.CornerRadius(w * 0.14f), style = Stroke(sw))
    drawLine(c, Offset(sw, w * 0.38f), Offset(w - sw, w * 0.38f), sw)
    drawLine(c, Offset(w * 0.32f, w * 0.06f), Offset(w * 0.32f, w * 0.24f), sw, StrokeCap.Round)
    drawLine(c, Offset(w * 0.68f, w * 0.06f), Offset(w * 0.68f, w * 0.24f), sw, StrokeCap.Round)
}

@Composable
private fun GearGlyph(c: Color, size: Dp) = Canvas(Modifier.size(size)) {
    val r = this.size.width / 2; val ctr = center
    for (i in 0 until 8) {
        val a = Math.toRadians(i * 45.0)
        val o = Offset((kotlin.math.cos(a) * r * 0.62f).toFloat(), (kotlin.math.sin(a) * r * 0.62f).toFloat())
        val e = Offset((kotlin.math.cos(a) * r * 0.95f).toFloat(), (kotlin.math.sin(a) * r * 0.95f).toFloat())
        drawLine(c, ctr + o, ctr + e, r * 0.24f, StrokeCap.Round)
    }
    drawCircle(c, r * 0.62f, ctr, style = Stroke(r * 0.2f))
    drawCircle(c, r * 0.18f, ctr)
}

/** Back-to-clock button shown over a page opened in the clock pane. */
@Composable
fun BackToClock(modifier: Modifier, onClick: () -> Unit) {
    Row(modifier.clip(CircleShape).background(Color(0xE62C2C2E)).tap { Haptics.click(); onClick() }.padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Txt("‹", 22.sp, color = Ios.orange, weight = FontWeight.SemiBold)
        Spacer(Modifier.size(8.dp))
        Txt(app.rewake.tr("Clock", "Reloj"), 17.sp, color = Ios.orange, weight = FontWeight.SemiBold)
    }
}

/** Calibration guide: the band the bar should cover (red) and the panes' safe edges (green). */
@Composable
fun SplitGuide(geo: app.rewake.SplitGeo) = Canvas(Modifier.fillMaxSize()) {
    drawRect(Color(0x66FF3B30), Offset(geo.barStart.toFloat(), 0f), Size((geo.barEnd - geo.barStart).toFloat(), size.height))
    drawLine(Color(0xFF30D158), Offset(geo.leftEnd.toFloat(), 0f), Offset(geo.leftEnd.toFloat(), size.height), 2f)
    drawLine(Color(0xFF30D158), Offset(geo.rightStart.toFloat(), 0f), Offset(geo.rightStart.toFloat(), size.height), 2f)
}

/** Date and next alarm under the clock in the split layout's clock pane. */
@Composable
fun SplitClockInfo(st: AppState, now: androidx.compose.runtime.State<LocalDateTime>, modifier: Modifier) {
    val minute = now.value.withSecond(0).withNano(0)
    val s = st.settings
    val bg = if (s.clockTheme != "ios") ClockStyle.bg(s) else Color.Black
    val ink = ClockStyle.ink2(bg)
    val next = androidx.compose.runtime.remember(minute, st.alarms) { app.rewake.AlarmScheduler.nextOverall(st.alarms, java.time.ZonedDateTime.now()) }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Txt(app.rewake.Fmt.longDate(minute.toLocalDate()), 24.sp, color = ink, weight = FontWeight.SemiBold)
        if (next != null) {
            Spacer(Modifier.size(22.dp))
            AlarmIcon(ink, 24.dp)
            Spacer(Modifier.size(8.dp))
            Txt(app.rewake.Fmt.time(next.second.hour, next.second.minute, s.use24h) + "  " + next.first.label, 24.sp, color = ink, weight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}


/**
 * Small pane of the split layout in clock-only mode and on the always-on display: the date in the style of
 * the clock face, plus the next alarm. [aod] = always-on display: black, dim, walking for burn-in, red at night.
 */
@Composable
fun SplitDatePane(st: AppState, now: androidx.compose.runtime.State<LocalDateTime>, aod: Boolean, modifier: Modifier) {
    val s = st.settings
    val minute = now.value.withSecond(0).withNano(0)
    val night = app.rewake.Night.isNight(minute.toLocalTime(), s)
    val theme = if (aod && !s.clockAod) "ios" else s.clockTheme
    val bg = if (aod || theme == "ios") Color.Black else ClockStyle.bg(s)
    val ink = if (aod && theme == "ios") (if (night && s.nightRed) Color(0xFFB3261E) else Color(0xFF8E8E93)) else ClockStyle.ink(bg)
    val next = androidx.compose.runtime.remember(minute, st.alarms) { app.rewake.AlarmScheduler.nextOverall(st.alarms, java.time.ZonedDateTime.now()) }
    // keep clear of the frame's rounded outer corners while walking
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.background(bg).padding(vertical = 30.dp, horizontal = 12.dp)
        .then(if (aod && night && s.nightRed && theme != "ios") Modifier.nightRed() else Modifier)) {
        // burn-in: a different walk than the clock pane's, one step per minute (smaller steps when awake)
        val m = minute.hour * 60 + minute.minute
        val fx = ((m * 53) % 100) / 100f
        val fy = ((m * 29) % 100) / 100f
        val cw = maxWidth * (if (aod) 0.72f else 0.86f); val ch = maxHeight * (if (aod) 0.62f else 0.78f)
        val ox = if (aod) (maxWidth - cw) * fx else (maxWidth - cw) / 2 + if (s.burnIn) (((m % 7) - 3) * 3).dp else 0.dp
        val oy = if (aod) (maxHeight - ch) * fy else (maxHeight - ch) / 2 + if (s.burnIn) ((((m / 7) % 5) - 2) * 3).dp else 0.dp
        Column(Modifier.offset(x = ox, y = oy).size(cw, ch), horizontalAlignment = Alignment.CenterHorizontally) {
            ThemedDate(theme, ClockStyle.body(s), minute.toLocalDate(), Modifier.weight(1f).fillMaxWidth(), animate = !aod, ink = ink)
            if (next != null) Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                val c = if (aod) ink.copy(alpha = 0.8f) else ClockStyle.ink2(bg)
                AlarmIcon(c, 20.dp)
                Spacer(Modifier.size(6.dp))
                Txt(app.rewake.Fmt.time(next.second.hour, next.second.minute, s.use24h), 20.sp, color = c, weight = FontWeight.Medium)
            }
        }
    }
}
