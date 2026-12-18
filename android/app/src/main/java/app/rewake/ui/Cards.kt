package app.rewake.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.rewake.AppState
import app.rewake.Card
import app.rewake.ChatMsg
import app.rewake.Conversation
import app.rewake.Fmt
import app.rewake.Haptics
import app.rewake.I18n
import app.rewake.Store
import app.rewake.Timers
import app.rewake.Voice
import app.rewake.Wmo
import app.rewake.tr
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Cards + suggestion chips under an assistant message. [live] = it is the latest message (chips are active). */
@Composable
fun MessageExtras(m: ChatMsg, st: AppState, live: Boolean, modifier: Modifier = Modifier) {
    if (m.cards.isEmpty() && (m.chips.isEmpty() || !live)) return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        m.cards.forEach { c -> AssistantCard(c, st) }
        if (live && m.chips.isNotEmpty() && m.ask.isNotEmpty()) Chips(m)
    }
}

@Composable
private fun Chips(m: ChatMsg) {
    val ctx = LocalContext.current
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        m.chips.forEachIndexed { i, chip ->
            val primary = m.ask == "confirm" && i == 0
            Box(
                Modifier.clip(RoundedCornerShape(22.dp))
                    .background(if (primary) Ios.orange else Color.White.copy(alpha = 0.08f))
                    .border(0.8.dp, if (primary) Color.Transparent else Color.White.copy(alpha = 0.12f), RoundedCornerShape(22.dp))
                    .tap { Haptics.click(); Voice.submit(ctx, chip, m.via) }
                    .padding(horizontal = 20.dp, vertical = 11.dp),
            ) { Txt(chip, 17.sp, color = if (primary) Color.Black else Ios.label, weight = FontWeight.SemiBold) }
        }
    }
}

/** Ticks once per second while [on] (live timers / stopwatch). */
@Composable
private fun tick(on: Boolean, periodMs: Long = 250): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(on) { while (on) { now = System.currentTimeMillis(); delay(periodMs) } }
    return if (on) now else System.currentTimeMillis()
}

@Composable
fun AssistantCard(c: Card, st: AppState) {
    val ctx = LocalContext.current
    val faded = c.status == "cancelled" || c.status == "undone" || c.status == "failed"
    Column(
        Modifier.widthIn(max = 760.dp).fillMaxWidth().alpha(if (faded) 0.45f else 1f)
            .clip(RoundedCornerShape(22.dp)).background(Ios.card2)
            .border(0.8.dp, if (c.status == "pending") Ios.orange.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.06f), RoundedCornerShape(22.dp))
            .animateContentSize(spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow))
            .padding(horizontal = 18.dp, vertical = 14.dp),
    ) {
        when (c.kind) {
            "alarm" -> AlarmCard(c, st)
            "timer" -> TimerCard(c, st)
            "stopwatch" -> StopwatchCard(st)
            "reminder" -> ReminderCard(c, st)
            "event" -> EventCard(c)
            "weather" -> WeatherCard(c, st)
            else -> Row(verticalAlignment = Alignment.CenterVertically) {
                Txt("✓", 20.sp, color = Ios.green, weight = FontWeight.Bold)
                Spacer(Modifier.width(12.dp))
                Column {
                    Txt(c.title, 18.sp, weight = FontWeight.SemiBold, maxLines = 2)
                    if (c.sub.isNotBlank()) Txt(c.sub, 15.sp, color = Ios.label2)
                }
            }
        }
        val footer = when (c.status) {
            "pending" -> tr("Waiting for your confirmation", "Pendiente de confirmar")
            "cancelled" -> tr("Cancelled", "Cancelado")
            "undone" -> tr("Undone", "Deshecho")
            "failed" -> tr("Couldn't do it", "No se pudo hacer")
            else -> ""
        }
        if (footer.isNotBlank() || (c.status == "done" && c.undoTool.isNotBlank())) {
            Spacer(Modifier.height(if (footer.isBlank()) 0.dp else 8.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Txt(footer, 14.sp, color = if (c.status == "pending") Ios.orange else Ios.label2, modifier = Modifier.weight(1f))
                if (c.status == "done" && c.undoTool.isNotBlank())
                    Txt(tr("Undo", "Deshacer"), 14.sp, color = Ios.blue, weight = FontWeight.Medium,
                        modifier = Modifier.tap { Voice.keepAlive(); Conversation.undo(ctx, c) }.padding(horizontal = 4.dp, vertical = 2.dp))
            }
        }
    }
}

// ------------------------------------------------------------------------- kinds

@Composable
private fun CardIcon(bg: Color, content: @Composable () -> Unit) {
    Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(bg), contentAlignment = Alignment.Center) { content() }
}

@Composable
private fun AlarmCard(c: Card, st: AppState) {
    val al = st.alarms.find { it.id == c.ref }
    Row(verticalAlignment = Alignment.CenterVertically) {
        CardIcon(Ios.orange) { AlarmIcon(Color.Black, 24.dp) }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            val time = al?.let { Fmt.time(it.hour, it.minute, st.settings.use24h) } ?: c.title
            Txt(time, 40.sp, weight = FontWeight.Light, tnum = true, color = if (al == null || al.enabled) Ios.label else Ios.label2)
            Txt(al?.let { Fmt.alarmSubtitle(it) } ?: c.sub, 15.sp, color = Ios.label2, maxLines = 2)
        }
        if (al != null && c.status == "done") IosToggle(al.enabled) { on ->
            Voice.keepAlive(); Store.upsertAlarm(al.copy(enabled = on, snoozeAt = 0))
        }
    }
}

@Composable
private fun TimerCard(c: Card, st: AppState) {
    val ctx = LocalContext.current
    val t = st.timers.find { it.id == c.ref }
    val now = tick(t?.running == true)
    val left = t?.left(now) ?: 0L
    val total = t?.durationMs ?: 1L
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(64.dp)) {
                val w = 5.dp.toPx()
                drawArc(Color.White.copy(alpha = 0.12f), 0f, 360f, false, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), style = Stroke(w))
                val frac = if (t == null) 0f else (left.toFloat() / total).coerceIn(0f, 1f)
                drawArc(Ios.orange, -90f, -360f * frac, false, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), style = Stroke(w, cap = StrokeCap.Round))
            }
            Txt("⏱", 22.sp)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Txt(if (t != null) Fmt.clock(left) else c.title, 40.sp, weight = FontWeight.Light, tnum = true, color = if (t == null) Ios.label2 else Ios.label)
            Txt(listOf(t?.label ?: c.sub, if (t == null) tr("finished", "terminado") else if (!t.running) tr("paused", "en pausa") else "")
                .filter { it.isNotBlank() }.joinToString(" · ").ifBlank { tr("Timer", "Temporizador") }, 15.sp, color = Ios.label2)
        }
        if (t != null && c.status == "done") {
            RoundBtn(if (t.running) "❚❚" else "▶", Ios.orange.copy(alpha = 0.22f), Ios.orange) {
                Voice.keepAlive(); if (t.running) Timers.pause(ctx, t.id) else Timers.resume(ctx, t.id)
            }
            Spacer(Modifier.width(10.dp))
            RoundBtn("✕", Color.White.copy(alpha = 0.10f), Ios.label) { Voice.keepAlive(); Timers.cancel(ctx, t.id) }
        }
    }
}

@Composable
private fun StopwatchCard(st: AppState) {
    val sw = st.stopwatch
    val now = tick(sw.running, 100)
    Row(verticalAlignment = Alignment.CenterVertically) {
        CardIcon(Ios.orange.copy(alpha = 0.22f)) { Txt("⏱", 22.sp) }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Txt(Fmt.stopwatch(sw.elapsed(now)), 40.sp, weight = FontWeight.Light, tnum = true)
            Txt(if (sw.running) tr("Running", "En marcha") + (if (sw.laps.isNotEmpty()) " · ${sw.laps.size} " + tr("laps", "vueltas") else "")
                else tr("Stopped", "Parado"), 15.sp, color = Ios.label2)
        }
        if (sw.running) { RoundBtn(tr("Lap", "Vuelta"), Color.White.copy(alpha = 0.10f), Ios.label) { Voice.keepAlive(); Timers.swLap() }; Spacer(Modifier.width(10.dp)) }
        RoundBtn(if (sw.running) "❚❚" else "▶", if (sw.running) Ios.red.copy(alpha = 0.22f) else Ios.green.copy(alpha = 0.22f), if (sw.running) Ios.red else Ios.green) {
            Voice.keepAlive(); if (sw.running) Timers.swStop() else Timers.swStart()
        }
    }
}

@Composable
private fun ReminderCard(c: Card, st: AppState) {
    val t = st.tasks.find { it.id == c.ref }
    Row(verticalAlignment = Alignment.CenterVertically) {
        CheckCircle(t?.done == true, Ios.orange, 30.dp, Modifier.tap(enabled = t != null && c.status == "done") {
            Voice.keepAlive(); Haptics.click(); t?.let { Store.toggleTask(it.id) }
        })
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Txt(t?.title ?: c.title, 19.sp, weight = FontWeight.SemiBold, maxLines = 3, color = if (t?.done == true) Ios.label2 else Ios.label)
            val sub = t?.let { Conversation.whenText(it.dueDate, it.dueTime) } ?: c.sub
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt(if (t?.sound == false) "🔕" else "🔔", 13.sp)
                Spacer(Modifier.width(6.dp))
                Txt(Fmt.cap(sub.ifBlank { tr("No time", "Sin hora") }) + (t?.takeIf { it.repeatMin > 0 }?.let { " · ↻ " + app.rewake.Reminders.repeatLabel(it.repeatMin) } ?: ""),
                    15.sp, color = Ios.orange)
            }
        }
    }
}

@Composable
private fun EventCard(c: Card) {
    val g = runCatching { JSONObject(c.args) }.getOrNull()
    val d = runCatching { LocalDate.parse(g?.optString("date")?.take(10)) }.getOrNull()
    Row(verticalAlignment = Alignment.CenterVertically) {
        // iOS Calendar-style tile
        Column(Modifier.width(56.dp).clip(RoundedCornerShape(12.dp)).background(Color.White), horizontalAlignment = Alignment.CenterHorizontally) {
            Txt((d?.format(DateTimeFormatter.ofPattern("EEE", I18n.locale)) ?: "").replace(".", "").uppercase(), 11.sp,
                color = Ios.red, weight = FontWeight.Bold, modifier = Modifier.padding(top = 5.dp))
            Txt(d?.dayOfMonth?.toString() ?: "–", 26.sp, color = Color.Black, weight = FontWeight.Light, modifier = Modifier.padding(bottom = 4.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Txt(c.title, 19.sp, weight = FontWeight.SemiBold, maxLines = 2)
            Txt(Fmt.cap(c.sub), 15.sp, color = Ios.label2)
            g?.optString("location")?.takeIf { it.isNotBlank() }?.let { Txt(it, 14.sp, color = Ios.label3, maxLines = 1) }
        }
    }
}

@Composable
private fun WeatherCard(c: Card, st: AppState) {
    val w = st.primaryWeather ?: run { Txt(tr("No weather data yet", "Aún no hay datos del tiempo"), 16.sp, color = Ios.label2); return }
    val tomorrow = c.sub == "tomorrow"
    val d = w.daily.getOrNull(if (tomorrow) 1 else 0)
    Row(verticalAlignment = Alignment.CenterVertically) {
        WeatherIcon(if (tomorrow) d?.code ?: w.code else w.code, !tomorrow && w.isDay || tomorrow, 52.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Txt(st.settings.primary.name + if (tomorrow) " · " + tr("Tomorrow", "Mañana") else "", 15.sp, color = Ios.label2)
            Txt(if (tomorrow) d?.let { "${Fmt.deg(it.max)} / ${Fmt.deg(it.min)}" } ?: "–" else Fmt.deg(w.temp), 36.sp, weight = FontWeight.Light)
            Txt(Wmo.text(if (tomorrow) d?.code ?: w.code else w.code) + (d?.let { "  ·  💧 ${it.pop}%" } ?: ""), 15.sp, color = Ios.label2)
        }
        if (!tomorrow && d != null) Column(horizontalAlignment = Alignment.End) {
            Txt("↑ " + Fmt.deg(d.max), 16.sp)
            Txt("↓ " + Fmt.deg(d.min), 16.sp, color = Ios.label2)
        }
    }
}

@Composable
private fun RoundBtn(label: String, bg: Color, fg: Color, onClick: () -> Unit) {
    Box(Modifier.height(44.dp).widthIn(min = 44.dp).clip(CircleShape).background(bg).tap { Haptics.click(); onClick() }.padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center) { Txt(label, 15.sp, color = fg, weight = FontWeight.SemiBold) }
}
