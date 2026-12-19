package app.rewake.ui

import app.rewake.tr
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import app.rewake.Page
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.rewake.Agenda
import app.rewake.AlarmScheduler
import app.rewake.AppState
import app.rewake.Fmt
import app.rewake.Night
import app.rewake.Wmo
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZonedDateTime

/** Derived current minute: changes once per minute (few recompositions). */
@Composable
fun rememberMinute(now: State<LocalDateTime>): State<LocalDateTime> =
    remember(now) { derivedStateOf { now.value.withSecond(0).withNano(0) } }

/**
 * Geometry for the home ⇄ clock-only morph: the clock group is scaled and moved so that its key part
 * (the digits, or the clock face) ends up centred and as large as the screen allows.
 */
private class Morph {
    var root: LayoutCoordinates? = null
    var stage by mutableStateOf(Size.Zero)
    var group by mutableStateOf(Rect.Zero)     // clock group, in screen-root coordinates (untransformed)
    var inner: LayoutCoordinates? = null       // the group's own coordinates (inside its layer)
    var target by mutableStateOf(Rect.Zero)    // key part, in the group's coordinates
    var aspect = 0f                            // > 0: the key part is a face of this width/height ratio

    fun scale(): Float {
        val t = target
        if (t.width <= 0f || stage.width <= 0f) return 1f
        return if (aspect > 0f) {
            val fw = minOf(t.width, t.height * aspect); val fh = fw / aspect
            minOf(stage.width * 0.9f / fw, stage.height * 0.86f / fh)
        } else minOf(stage.width * 0.9f / t.width, stage.height * 0.62f / t.height)
    }

    /** Applies the morph for progress [e] (eased 0..1) to a layer. */
    fun apply(gs: GraphicsLayerScope, e: Float) {
        if (e <= 0f || group.width <= 0f) return
        val s = 1f + (scale() - 1f) * e
        val col = group.center
        val key = group.topLeft + target.center
        val stageC = Offset(stage.width / 2, stage.height / 2)
        gs.scaleX = s; gs.scaleY = s
        gs.translationX = e * (stageC.x - key.x) + (key.x - col.x) * (1 - s)
        gs.translationY = e * (stageC.y - key.y) + (key.y - col.y) * (1 - s)
    }
}

private fun ease(x: Float) = x * x * (3 - 2 * x)

@Composable
fun StandbyScreen(st: AppState, now: State<LocalDateTime>, onPage: (String) -> Unit, onVoice: () -> Unit, onAssistant: () -> Unit,
                  focus: () -> Float = { 0f }) {
    val minuteState = rememberMinute(now)
    val themed = st.settings.clockTheme != "ios"
    val bg = if (themed) ClockStyle.bg(st.settings) else Color.Black
    val morph = remember { Morph() }
    morph.aspect = ClockStyle.aspect(st.settings.clockTheme)
    BoxWithConstraints(Modifier.fillMaxSize().background(bg).onGloballyPositioned { morph.root = it; morph.stage = Size(it.size.width.toFloat(), it.size.height.toFloat()) }) {
        val land = maxWidth > maxHeight
        val minute by minuteState
        val m = minute.minute
        val dx = if (st.settings.burnIn) (((m % 7) - 3) * 3).dp else 0.dp
        val dy = if (st.settings.burnIn) ((((m / 7) % 5) - 2) * 3).dp else 0.dp
        val night = Night.isNight(minute.toLocalTime(), st.settings)
        if (land) {
            Row(
                Modifier.fillMaxSize().offset(dx, dy).padding(horizontal = 40.dp, vertical = 36.dp),
                horizontalArrangement = Arrangement.spacedBy(30.dp),
            ) {
                if (themed) ThemedBigClock(st, now, bg, Modifier.weight(1.3f).fillMaxHeight().tap { onPage(Page.ALARMS) }, morph, focus)
                else BigClock(st, now, night, Modifier.weight(1.3f).fillMaxHeight().tap { onPage(Page.ALARMS) }, morph, focus)
                HomeWidgets(st, minute, onPage, Modifier.weight(1f).fillMaxHeight().widgetsOut(focus))
            }
        } else {
            Column(
                Modifier.fillMaxSize().offset(dx, dy).padding(horizontal = 32.dp, vertical = 40.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                if (themed) ThemedBigClock(st, now, bg, Modifier.weight(1.1f).fillMaxWidth().tap { onPage(Page.ALARMS) }, morph, focus)
                else BigClock(st, now, night, Modifier.weight(1.1f).fillMaxWidth().tap { onPage(Page.ALARMS) }, morph, focus)
                HomeWidgets(st, minute, onPage, Modifier.weight(1.2f).fillMaxWidth().widgetsOut(focus))
            }
        }
        // while the clock has taken over, the faded widgets and button must not catch taps
        val hidden by remember { androidx.compose.runtime.derivedStateOf { focus() > 0.5f } }
        if (!hidden) VoiceButton(Modifier.align(Alignment.BottomStart).padding(start = 40.dp, bottom = 34.dp)
            .graphicsLayer { alpha = (1f - focus() * 2f).coerceIn(0f, 1f) }, onTap = onVoice, onLong = onAssistant,
            light = themed && bg.luminance() > 0.45f)
        if (hidden) Box(Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(0.45f)
            .pointerInput(Unit) { detectTapGestures { } })
    }
}

/** Widgets slide aside and fade as the clock takes over the screen. */
private fun Modifier.widgetsOut(focus: () -> Float) = graphicsLayer {
    val e = ease(focus())
    translationX = e * size.width * 0.55f
    alpha = (1f - e * 1.6f).coerceIn(0f, 1f)
    scaleX = 1f - 0.06f * e; scaleY = scaleX
}

/** The clock group: measured untransformed, then morphed in its own layer. */
private fun Modifier.morphing(morph: Morph, focus: () -> Float) = this
    .onGloballyPositioned { c -> morph.root?.let { r -> if (r.isAttached && c.isAttached) morph.group = r.localBoundingBoxOf(c, clipBounds = false) } }
    .graphicsLayer { morph.apply(this, ease(focus())) }
    .onGloballyPositioned { morph.inner = it }

private fun Modifier.morphTarget(morph: Morph) =
    onGloballyPositioned { c -> morph.inner?.let { g -> if (g.isAttached && c.isAttached) morph.target = g.localBoundingBoxOf(c, clipBounds = false) } }

/** Lines around the clock (date, timers, next alarm) fade out in clock-only mode. */
private fun Modifier.auxOut(focus: () -> Float) = graphicsLayer { alpha = (1f - ease(focus()) * 1.4f).coerceIn(0f, 1f) }

@Composable
private fun BigClock(st: AppState, now: State<LocalDateTime>, night: Boolean, modifier: Modifier, morph: Morph, focus: () -> Float) {
    val s = st.settings
    BoxWithConstraints(modifier) {
        val fs = minOf(maxWidth.value * 0.30f, maxHeight.value * 0.55f)
        val minute by rememberMinute(now)
        val clockColor = if (night) Ios.label.copy(alpha = 0.75f) else Ios.label
        Column(Modifier.align(Alignment.CenterStart).morphing(morph, focus)) {
            Txt(
                Fmt.longDate(minute.toLocalDate()),
                (fs * 0.115f).sp, color = Ios.red, weight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = (fs * 0.04f).dp).auxOut(focus),
            )
            Row(Modifier.morphTarget(morph), verticalAlignment = Alignment.Bottom) {
                Txt(
                    Fmt.time(minute.hour, minute.minute, s.use24h),
                    fs.sp, color = clockColor, family = Ios.display, weight = FontWeight.SemiBold, tnum = true,
                    letter = (-fs * 0.03f).sp, lineHeight = (fs * 1.05f).sp, maxLines = 1,
                )
                if (s.showSeconds) Seconds(now, fs)
                if (!s.use24h) Txt(
                    Fmt.ampm(minute.hour), (fs * 0.16f).sp, color = Ios.label2, weight = FontWeight.Medium,
                    modifier = Modifier.padding(start = 10.dp, bottom = (fs * 0.18f).dp),
                )
            }
            ActiveTimersChip(st, (fs * 0.09f), Modifier.padding(start = (fs * 0.04f).dp, top = 2.dp).auxOut(focus))
            val next = remember(minute, st.alarms) { AlarmScheduler.nextOverall(st.alarms, ZonedDateTime.now()) }
            Row(Modifier.padding(start = (fs * 0.04f).dp, top = 4.dp).auxOut(focus), verticalAlignment = Alignment.CenterVertically) {
                AlarmIcon(if (next != null) Ios.orange else Ios.label3, (fs * 0.13f).dp)
                Spacer(Modifier.width(10.dp))
                Txt(
                    if (next != null) Fmt.time(next.second.hour, next.second.minute, s.use24h) + "  " + next.first.label else tr("No alarms", "Sin alarmas"),
                    (fs * 0.11f).sp, color = if (next != null) Ios.orange else Ios.label3, weight = FontWeight.SemiBold, maxLines = 1,
                )
            }
        }
    }
}

/** Mid-century face + date above and next alarm below, in ink that reads on the chosen background. */
@Composable
private fun ThemedBigClock(st: AppState, now: State<LocalDateTime>, bg: Color, modifier: Modifier, morph: Morph, focus: () -> Float) {
    val s = st.settings
    val minute by rememberMinute(now)
    val ink = ClockStyle.ink(bg); val ink2 = ClockStyle.ink2(bg)
    val body = ClockStyle.body(s)
    Column(modifier.morphing(morph, focus), horizontalAlignment = Alignment.CenterHorizontally) {
        Txt(Fmt.longDate(minute.toLocalDate()), 26.sp, color = ink2, weight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp).auxOut(focus))
        ThemedClock(s.clockTheme, body, minute.hour, minute.minute, s.use24h,
            Modifier.weight(1f).fillMaxWidth().padding(vertical = 18.dp).morphTarget(morph))
        ActiveTimersChip(st, 22f, Modifier.auxOut(focus))
        val next = remember(minute, st.alarms) { AlarmScheduler.nextOverall(st.alarms, ZonedDateTime.now()) }
        Row(Modifier.auxOut(focus), verticalAlignment = Alignment.CenterVertically) {
            AlarmIcon(if (next != null) ink else ink2, 24.dp)
            Spacer(Modifier.width(10.dp))
            Txt(if (next != null) Fmt.time(next.second.hour, next.second.minute, s.use24h) + "  " + next.first.label else tr("No alarms", "Sin alarmas"),
                24.sp, color = if (next != null) ink else ink2, weight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

/** Isolated seconds: only this piece recomposes every second. */
@Composable
private fun Seconds(now: State<LocalDateTime>, fs: Float) {
    val sec by remember(now) { derivedStateOf { now.value.second } }
    Txt(":%02d".format(sec), (fs * 0.3f).sp, family = Ios.display, color = Ios.label2, tnum = true,
        modifier = Modifier.padding(bottom = (fs * 0.16f).dp))
}

@Composable
fun WeatherWidget(st: AppState, modifier: Modifier) {
    val w = st.primaryWeather
    val loc = st.settings.primary
    Box(modifier.clip(RoundedCornerShape(32.dp)).background(if (w != null) weatherBrush(w.code, w.isDay) else SolidColor(Ios.card))) {
        if (w == null) {
            Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Txt(loc.name, 20.sp, weight = FontWeight.SemiBold)
                Txt(if (st.weatherErr.isNotBlank()) tr("Offline", "Sin conexión") else tr("Loading weather…", "Cargando el tiempo…"), 16.sp, color = Ios.label2)
            }
            return@Box
        }
        BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 26.dp, vertical = 22.dp)) {
            val compact = maxHeight < 240.dp
            Column(Modifier.fillMaxSize()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Txt(loc.name, 19.sp, weight = FontWeight.SemiBold, maxLines = 1)
                    Spacer(Modifier.width(6.dp))
                    LocationIcon(Ios.label, 13.dp)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // the temperature keeps its width (it used to wrap the ° onto a second line in narrow widgets);
                    // the condition column on the right gives way instead
                    Txt(Fmt.deg(w.temp), if (compact) 54.sp else 68.sp, family = Ios.display, weight = FontWeight.Light, maxLines = 1)
                    Spacer(Modifier.weight(1f).widthIn(min = 8.dp))
                    Column(Modifier.weight(1f, fill = false), horizontalAlignment = Alignment.End) {
                        WeatherIcon(w.code, w.isDay, 30.dp)
                        Spacer(Modifier.height(4.dp))
                        Txt(Wmo.text(w.code), 16.sp, weight = FontWeight.Medium, maxLines = 1)
                        w.daily.firstOrNull()?.let { d ->
                            Txt(tr("H:${Fmt.deg(d.max)}  L:${Fmt.deg(d.min)}", "Máx. ${Fmt.deg(d.max)}  Mín. ${Fmt.deg(d.min)}"), 15.sp, color = Ios.label.copy(alpha = 0.85f), maxLines = 1)
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                if (!compact) {
                    Box(Modifier.fillMaxWidth().height(0.6.dp).background(Ios.label.copy(alpha = 0.25f)))
                    Spacer(Modifier.height(10.dp))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    w.hourly.take(6).forEachIndexed { i, h ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Txt(if (i == 0) tr("Now", "Ahora") else h.time.substring(11, 13), 14.sp, weight = FontWeight.Medium, color = Ios.label.copy(alpha = 0.9f))
                            Spacer(Modifier.height(6.dp))
                            WeatherIcon(h.code, h.isDay, 24.dp)
                            Spacer(Modifier.height(6.dp))
                            Txt(Fmt.deg(h.temp), 16.sp, weight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UpNextWidget(st: AppState, minute: LocalDateTime, modifier: Modifier) {
    val items = remember(st.cal, st.events, minute) { Agenda.items(st, System.currentTimeMillis(), 2).take(3) }
    val pending = remember(st.tasks) { st.tasks.filter { !it.done } }
    val today = minute.toLocalDate()
    Column(modifier.clip(RoundedCornerShape(32.dp)).background(Ios.card).padding(horizontal = 26.dp, vertical = 22.dp)) {
        Txt(tr("Up next", "A continuación"), 15.sp, color = Ios.red, weight = FontWeight.SemiBold)
        Spacer(Modifier.height(10.dp))
        if (items.isEmpty()) Txt(tr("Nothing on the agenda", "Nada en la agenda"), 19.sp, color = Ios.label2, weight = FontWeight.Medium)
        items.forEach { e ->
            Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(4.dp, 38.dp).clip(RoundedCornerShape(2.dp)).background(if (e.local) Ios.orange else Ios.blue))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Txt(e.title, 18.sp, weight = FontWeight.Medium, maxLines = 1)
                    val d = Fmt.localDate(e.start)
                    val prefix = if (d != today) Fmt.dayLabel(d, today) + " · " else ""
                    Txt(prefix + Fmt.eventWhen(e, st.settings.use24h), 14.sp, color = Ios.label2, maxLines = 1)
                }
            }
        }
        Spacer(Modifier.weight(1f))
        if (pending.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CheckCircle(false, Ios.orange, 20.dp)
                Spacer(Modifier.width(10.dp))
                val first = pending.first()
                val at = if (first.dueTime.isNotEmpty()) " · ${first.dueTime}" else ""
                Txt(if (pending.size == 1) first.title + at else tr("${pending.size} reminders · ${first.title}$at", "${pending.size} recordatorios · ${first.title}$at"), 16.sp, color = Ios.label2, maxLines = 1)
            }
        }
    }
}

@Suppress("unused")
private fun unused(d: LocalDate) = d

/** The user's widget layout (Settings → Home screen): rows stacked, widgets in a row share the width. */
@Composable
fun HomeWidgets(st: AppState, minute: LocalDateTime, onPage: (String) -> Unit, modifier: Modifier, stacked: Boolean = false) {
    val rows = remember(st.settings.homeWidgets, stacked) {
        app.rewake.HomeWidget.parse(st.settings.homeWidgets).ifEmpty { listOf(listOf("weather"), listOf("upnext")) }
            .let { r -> if (stacked) r.flatten().map { listOf(it) } else r } // split side pane: one widget per row
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(20.dp)) {
        rows.forEach { row ->
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                row.forEach { id ->
                    val m = Modifier.weight(1f).fillMaxHeight()
                    when (id) {
                        "calendar" -> CalendarWidget(st, m.tap { onPage(Page.CALENDAR) })
                        "reminders" -> RemindersWidget(st, m.tap { onPage(Page.AGENDA) })
                        "weather" -> WeatherWidget(st, m.tap { onPage(Page.WEATHER) })
                        "events" -> EventsWidget(st, minute, m.tap { onPage(Page.CALENDAR) })
                        else -> UpNextWidget(st, minute, m.tap { onPage(Page.AGENDA) })
                    }
                }
            }
        }
    }
}

/** Just the next events (no reminders line). */
@Composable
private fun EventsWidget(st: AppState, minute: LocalDateTime, modifier: Modifier) {
    val items = remember(st.cal, st.events, minute) { Agenda.items(st, System.currentTimeMillis(), 7).take(5) }
    val today = minute.toLocalDate()
    Column(modifier.clip(RoundedCornerShape(32.dp)).background(Ios.card).padding(horizontal = 24.dp, vertical = 20.dp)) {
        Txt(tr("Events", "Eventos"), 15.sp, color = Ios.red, weight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        if (items.isEmpty()) Txt(tr("Nothing coming up", "Nada próximamente"), 18.sp, color = Ios.label2, weight = FontWeight.Medium)
        items.forEach { e ->
            Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(4.dp, 34.dp).clip(RoundedCornerShape(2.dp)).background(if (e.local) Ios.orange else Ios.blue))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Txt(e.title, 17.sp, weight = FontWeight.Medium, maxLines = 1)
                    val d = Fmt.localDate(e.start)
                    Txt((if (d != today) Fmt.dayLabel(d, today) + " · " else "") + Fmt.eventWhen(e, st.settings.use24h), 13.sp, color = Ios.label2, maxLines = 1)
                }
            }
        }
    }
}


/** "⏱ 4:59 · Pasta   ⏱ 03:12" — running timers / stopwatch, ticking once per second (only this recomposes). */
@Composable
private fun ActiveTimersChip(st: AppState, size: Float, modifier: Modifier) {
    if (st.timers.isEmpty() && !st.stopwatch.running) return
    val now by androidx.compose.runtime.produceState(System.currentTimeMillis(), st.timers, st.stopwatch) {
        while (true) { value = System.currentTimeMillis(); kotlinx.coroutines.delay(1000 - value % 1000) }
    }
    val parts = st.timers.sortedBy { it.left(now) }.take(2).map { "⏱ " + Fmt.clock(it.left(now)) + if (it.running) "" else " ⏸" } +
        (if (st.stopwatch.running) listOf("◷ " + Fmt.clock(st.stopwatch.elapsed(now))) else emptyList())
    Txt(parts.joinToString("   "), size.sp, color = Ios.teal, weight = FontWeight.SemiBold, tnum = true, maxLines = 1, modifier = modifier)
}
