package app.rewake.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.rewake.Agenda
import app.rewake.AppState
import app.rewake.CalEvent
import app.rewake.Event
import app.rewake.Fmt
import app.rewake.Haptics
import app.rewake.I18n
import app.rewake.Store
import app.rewake.Task
import app.rewake.newId
import app.rewake.tr
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.WeekFields

// ============================================================================ shared month logic

private fun firstDow(): DayOfWeek = WeekFields.of(I18n.locale).firstDayOfWeek

/** 6×7 days covering [month], starting on the locale's first weekday. */
private fun gridDays(month: YearMonth): List<LocalDate> {
    val first = month.atDay(1)
    val shift = (first.dayOfWeek.value - firstDow().value + 7) % 7
    val start = first.minusDays(shift.toLong())
    return (0 until 42).map { start.plusDays(it.toLong()) }
}

private fun weekdayInitials(): List<String> = (0 until 7).map { i ->
    DayOfWeek.of(((firstDow().value - 1 + i) % 7) + 1).getDisplayName(TextStyle.NARROW, I18n.locale).uppercase()
}

private fun ms(d: LocalDate) = d.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

/** Days of [month]'s grid that have something (events or dated reminders). */
private fun busyDays(st: AppState, month: YearMonth): Set<LocalDate> {
    val days = gridDays(month)
    val ev = Agenda.range(st, ms(days.first()), ms(days.last().plusDays(1)))
    val out = HashSet<LocalDate>()
    ev.forEach { e ->
        var d = Fmt.localDate(e.start)
        val last = Fmt.localDate(if (e.end > e.start) e.end - 1 else e.start)
        while (!d.isAfter(last)) { out += d; d = d.plusDays(1) }
    }
    st.tasks.filter { !it.done }.forEach { t -> runCatching { out += LocalDate.parse(t.dueDate) } }
    return out
}

private fun eventsOn(st: AppState, d: LocalDate): List<CalEvent> = Agenda.range(st, ms(d), ms(d.plusDays(1)))
private fun remindersOn(st: AppState, d: LocalDate): List<Task> = st.tasks.filter { it.dueDate == d.toString() }.sortedBy { it.dueTime }

private val eventBlue = Color(0xFF0A84FF)

@Composable
fun MonthGrid(
    month: YearMonth, selected: LocalDate?, busy: Set<LocalDate>, modifier: Modifier = Modifier,
    daySize: Float = 1f, onPick: ((LocalDate) -> Unit)? = null,
) {
    val today = LocalDate.now()
    val days = remember(month, I18n.locale) { gridDays(month) }
    val rows = if (days[35].month != month.month) 5 else 6
    Column(modifier) {
        Row(Modifier.fillMaxWidth()) {
            weekdayInitials().forEach { Txt(it, (12 * daySize).sp, color = Ios.label2, weight = FontWeight.SemiBold, align = TextAlign.Center, modifier = Modifier.weight(1f)) }
        }
        Spacer(Modifier.height((6 * daySize).dp))
        for (r in 0 until rows) {
            Row(Modifier.fillMaxWidth().weight(1f)) {
                for (c in 0 until 7) {
                    val d = days[r * 7 + c]
                    val inMonth = d.month == month.month
                    val isToday = d == today
                    val isSel = d == selected && !isToday
                    Box(Modifier.weight(1f).fillMaxHeight().then(if (onPick != null) Modifier.tap { Haptics.click(); onPick(d) } else Modifier),
                        contentAlignment = Alignment.Center) {
                        Box(Modifier.size((34 * daySize).dp).clip(CircleShape)
                            .background(when { isToday -> Ios.red; isSel -> Ios.label.copy(alpha = 0.18f); else -> Color.Transparent }),
                            contentAlignment = Alignment.Center) {
                            Txt(d.dayOfMonth.toString(), (16 * daySize).sp, weight = if (isToday || isSel) FontWeight.SemiBold else FontWeight.Normal,
                                color = when { isToday -> Color.White; !inMonth -> Ios.label3; else -> Ios.label }, tnum = true)
                        }
                        if (d in busy && inMonth) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = (1 * daySize).dp).size((5 * daySize).dp)
                            .clip(CircleShape).background(if (isToday) Ios.red else Ios.label2))
                    }
                }
            }
        }
    }
}

// ============================================================================ page

@Composable
fun CalendarScreen(st: AppState, onEditEvent: (Event?, LocalDate) -> Unit, onEditTask: (Task?) -> Unit) {
    var month by remember { mutableStateOf(YearMonth.now()) }
    var selected by remember { mutableStateOf(LocalDate.now()) }
    var dir by remember { mutableIntStateOf(1) }
    val busy = remember(st.cal, st.events, st.tasks, month) { busyDays(st, month) }
    val title = month.atDay(1).format(DateTimeFormatter.ofPattern("LLLL yyyy", I18n.locale)).replaceFirstChar { it.titlecase(I18n.locale) }
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 30.dp)) {
        val land = maxWidth > maxHeight
        val header = @Composable {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                LargeTitle(title, Modifier.weight(1f))
                if (month != YearMonth.now() || selected != LocalDate.now())
                    Txt(tr("Today", "Hoy"), 18.sp, color = Ios.red, weight = FontWeight.SemiBold,
                        modifier = Modifier.tap { dir = if (YearMonth.now() > month) 1 else -1; month = YearMonth.now(); selected = LocalDate.now() }.padding(12.dp))
                Box(Modifier.size(48.dp).clip(CircleShape).background(Ios.card).tap { dir = -1; month = month.minusMonths(1) }, contentAlignment = Alignment.Center) {
                    ChevronIcon(Ios.red, 18.dp, Modifier.graphicsLayer { rotationZ = 180f })
                }
                Spacer(Modifier.width(10.dp))
                Box(Modifier.size(48.dp).clip(CircleShape).background(Ios.card).tap { dir = 1; month = month.plusMonths(1) }, contentAlignment = Alignment.Center) {
                    ChevronIcon(Ios.red, 18.dp)
                }
            }
        }
        val grid = @Composable { m: Modifier ->
            AnimatedContent(month, m, transitionSpec = {
                (slideInHorizontally(tween(260)) { it / 6 * dir } + fadeIn(tween(220))) togetherWith (slideOutHorizontally(tween(220)) { -it / 6 * dir } + fadeOut(tween(160)))
            }, label = "month") { mo ->
                MonthGrid(mo, selected, busy, Modifier.fillMaxSize().clip(RoundedCornerShape(28.dp)).background(Ios.card).padding(18.dp), 1.25f) { d ->
                    selected = d
                    if (YearMonth.from(d) != month) { dir = if (YearMonth.from(d) > month) 1 else -1; month = YearMonth.from(d) }
                }
            }
        }
        val dayPanel = @Composable { m: Modifier -> DayPanel(st, selected, m, onEditEvent, onEditTask) }
        Column(Modifier.fillMaxSize()) {
            header()
            Spacer(Modifier.height(18.dp))
            if (land) Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                grid(Modifier.weight(1.15f).fillMaxHeight())
                dayPanel(Modifier.weight(1f).fillMaxHeight())
            } else Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                grid(Modifier.fillMaxWidth().weight(1f))
                dayPanel(Modifier.fillMaxWidth().weight(1f))
            }
        }
    }
}


@Composable
private fun DayPanel(st: AppState, day: LocalDate, modifier: Modifier, onEditEvent: (Event?, LocalDate) -> Unit, onEditTask: (Task?) -> Unit) {
    val events = remember(st.cal, st.events, day) { eventsOn(st, day) }
    val reminders = remember(st.tasks, day) { remindersOn(st, day) }
    Column(modifier.clip(RoundedCornerShape(28.dp)).background(Ios.card).padding(horizontal = 24.dp, vertical = 20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Txt(Fmt.dayLabel(day), 15.sp, color = Ios.red, weight = FontWeight.SemiBold)
                Txt(Fmt.longDate(day), 24.sp, weight = FontWeight.Bold, maxLines = 1)
            }
            Box(Modifier.size(46.dp).clip(CircleShape).background(Ios.red).tap { Haptics.click(); onEditEvent(null, day) }, contentAlignment = Alignment.Center) {
                PlusIcon(Color.White, 20.dp)
            }
        }
        Spacer(Modifier.height(14.dp))
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (events.isEmpty() && reminders.isEmpty()) {
                Spacer(Modifier.height(30.dp))
                Txt(tr("No events", "Sin eventos"), 20.sp, color = Ios.label3, weight = FontWeight.Medium, align = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                Txt(tr("Tap + to add one, or ask the assistant", "Toca + para añadir uno, o pídeselo al asistente"), 15.sp, color = Ios.label3,
                    align = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            }
            events.forEach { e ->
                val local = if (e.local) st.events.find { it.id == e.id } else null
                if (local != null) ContextMenuArea({ eventMenu(local) { onEditEvent(local, day) } }, onTap = { onEditEvent(local, day) }) { EventRow(st, e) {} }
                else EventRow(st, e) {}
            }
            if (reminders.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Txt(tr("Reminders", "Recordatorios"), 15.sp, color = Ios.orange, weight = FontWeight.SemiBold)
                reminders.forEach { t ->
                  ContextMenuArea({ taskMenu(t, { onEditTask(t) }) }, onTap = { onEditTask(t) }) {
                    Row(Modifier.fillMaxWidth().background(Ios.card).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        CheckCircle(t.done, Ios.orange, 26.dp, Modifier.tap { Haptics.click(); Store.toggleTask(t.id) })
                        Spacer(Modifier.width(12.dp))
                        Txt(t.title, 18.sp, color = if (t.done) Ios.label2 else Ios.label, maxLines = 2, modifier = Modifier.weight(1f))
                        if (t.dueTime.isNotBlank()) Txt(t.dueTime, 16.sp, color = Ios.label2, tnum = true)
                    }
                  }
                }
            }
        }
    }
}

@Composable
private fun EventRow(st: AppState, e: CalEvent, onClick: () -> Unit) {
    val c = if (e.local) Ios.orange else eventBlue
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Ios.card).background(c.copy(alpha = 0.14f))
        .padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(4.dp, 40.dp).clip(RoundedCornerShape(2.dp)).background(c))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Txt(e.title, 18.sp, weight = FontWeight.SemiBold, maxLines = 2)
            Txt(Fmt.eventWhen(e, st.settings.use24h) + (if (e.location.isNotBlank()) " · " + e.location else ""), 14.sp, color = Ios.label2, maxLines = 1)
        }
    }
}

// ============================================================================ event editor (local events)

@Composable
fun EventEditor(initial: Event?, date: LocalDate, onClose: () -> Unit) {
    val base = remember { initial ?: Event(newId(), "", date.toString(), "%02d:00".format((LocalTime.now().hour + 1).coerceAtMost(23)), "") }
    val baseStart = remember { runCatching { LocalTime.parse(base.start) }.getOrNull() }
    val baseEnd = remember { runCatching { LocalTime.parse(base.end) }.getOrNull() }
    var title by remember { mutableStateOf(base.title) }
    var location by remember { mutableStateOf(base.location) }
    var allDay by remember { mutableStateOf(initial != null && base.start.isBlank()) }
    var hour by remember { mutableIntStateOf(baseStart?.hour ?: 9) }
    var minute by remember { mutableIntStateOf(baseStart?.minute ?: 0) }
    var length by remember {
        mutableIntStateOf(if (baseStart != null && baseEnd != null) java.time.Duration.between(baseStart, baseEnd).toMinutes().toInt().coerceAtLeast(0) else 60)
    }
    val day = remember { runCatching { LocalDate.parse(base.date) }.getOrDefault(date) }

    fun save() {
        if (title.isBlank()) { onClose(); return }
        val start = LocalTime.of(hour, minute)
        val end = start.plusMinutes(length.toLong())
        Store.upsertEvent(base.copy(title = title.trim(), date = day.toString(),
            start = if (allDay) "" else "%02d:%02d".format(hour, minute),
            end = if (allDay || length == 0 || end.isBefore(start)) "" else "%02d:%02d".format(end.hour, end.minute),
            location = location.trim()))
        Haptics.heavy(); onClose()
    }

    Column(Modifier.fillMaxSize().background(Ios.card).imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Txt(tr("Cancel", "Cancelar"), 18.sp, color = Ios.red, modifier = Modifier.tap(onClick = onClose))
            Txt(if (initial == null) tr("New event", "Nuevo evento") else tr("Edit event", "Editar evento"), 18.sp,
                weight = FontWeight.SemiBold, modifier = Modifier.weight(1f), align = TextAlign.Center)
            Txt(tr("Add", "Añadir").takeIf { initial == null } ?: tr("Save", "Guardar"), 18.sp, color = Ios.red, weight = FontWeight.SemiBold, modifier = Modifier.tap { save() })
        }
        Row(Modifier.fillMaxSize().padding(horizontal = 28.dp), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 40.dp)) {
                Group(bg = Ios.card2) {
                    Row(Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) { Field(title, { title = it.take(120) }, tr("Title", "Título"), Modifier.fillMaxWidth(), size = 20.sp) }
                    Box(Modifier.padding(start = 18.dp).fillMaxWidth().height(0.6.dp).background(Ios.sep))
                    Row(Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) { Field(location, { location = it.take(120) }, tr("Location", "Ubicación"), Modifier.fillMaxWidth()) }
                }
                Spacer(Modifier.height(18.dp))
                Group(bg = Ios.card2) {
                    GroupRow(tr("Day", "Día"), Fmt.longDate(day))
                    GroupRow(tr("All day", "Todo el día"), divider = !allDay) { IosToggle(allDay) { allDay = it } }
                    if (!allDay) Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp)) {
                        Txt(tr("Duration", "Duración"), 17.sp)
                        Spacer(Modifier.height(10.dp))
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(0, 15, 30, 45, 60, 90, 120, 180).forEach { m ->
                                val on = m == length
                                Box(Modifier.height(40.dp).clip(RoundedCornerShape(50)).background(if (on) Ios.red else Ios.card3)
                                    .tap { length = m; Haptics.click() }.padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                                    Txt(if (m == 0) tr("None", "Sin fin") else Fmt.duration(m * 60_000L), 15.sp, weight = FontWeight.SemiBold,
                                        color = if (on) Color.White else Ios.label, maxLines = 1)
                                }
                            }
                        }
                    }
                }
                if (initial != null) {
                    Spacer(Modifier.height(24.dp))
                    Group(bg = Ios.card2) {
                        GroupRow(tr("Delete event", "Eliminar evento"), titleColor = Ios.red, divider = false, onClick = { Store.deleteEvent(base.id); onClose() })
                    }
                }
            }
            if (!allDay) Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                Box(Modifier.width(300.dp).height(54.dp).clip(RoundedCornerShape(12.dp)).background(Ios.card2))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Wheel(24, hour, { "%02d".format(it) }, { hour = it }, 110.dp)
                    Txt(":", 34.sp, family = Ios.display, weight = FontWeight.Medium)
                    Wheel(12, minute / 5, { "%02d".format(it * 5) }, { minute = it * 5 }, 110.dp)
                }
                Box(Modifier.align(Alignment.TopCenter).width(320.dp).height(80.dp).background(Brush.verticalGradient(listOf(Ios.card, Color.Transparent))))
                Box(Modifier.align(Alignment.BottomCenter).width(320.dp).height(80.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Ios.card))))
            }
        }
    }
}

// ============================================================================ home widgets

/** iOS Calendar-style widget: month grid, plus the next events when there is room. */
@Composable
fun CalendarWidget(st: AppState, modifier: Modifier) {
    val today = LocalDate.now()
    val month = YearMonth.from(today)
    val busy = remember(st.cal, st.events, st.tasks, today) { busyDays(st, month) }
    val upcoming = remember(st.cal, st.events, today) { Agenda.items(st, System.currentTimeMillis(), 7).take(4) }
    BoxWithConstraints(modifier.clip(RoundedCornerShape(32.dp)).background(Ios.card).padding(horizontal = 24.dp, vertical = 20.dp)) {
        val wide = maxWidth > maxHeight * 1.4f
        val gridScale = (maxHeight.value / 300f).coerceIn(0.6f, 1f)
        val monthName = today.format(DateTimeFormatter.ofPattern("LLLL", I18n.locale)).uppercase()
        val grid = @Composable { m: Modifier ->
            Column(m) {
                Txt(monthName, 14.sp, color = Ios.red, weight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                MonthGrid(month, null, busy, Modifier.weight(1f).fillMaxWidth(), gridScale)
            }
        }
        if (wide) Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            grid(Modifier.weight(1f).fillMaxHeight())
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Txt(Fmt.dayLabel(today).uppercase() + " · " + today.dayOfMonth, 14.sp, color = Ios.label2, weight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                if (upcoming.isEmpty()) Txt(tr("No upcoming events", "Sin próximos eventos"), 18.sp, color = Ios.label3, weight = FontWeight.Medium)
                upcoming.forEach { e ->
                    Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(4.dp, 36.dp).clip(RoundedCornerShape(2.dp)).background(if (e.local) Ios.orange else eventBlue))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Txt(e.title, 17.sp, weight = FontWeight.Medium, maxLines = 1)
                            val d = Fmt.localDate(e.start)
                            Txt((if (d != today) Fmt.dayLabel(d) + " · " else "") + Fmt.eventWhen(e, st.settings.use24h), 14.sp, color = Ios.label2, maxLines = 1)
                        }
                    }
                }
            }
        } else grid(Modifier.fillMaxSize())
    }
}

/** iOS Reminders-style widget: pending reminders with tappable circles. */
@Composable
fun RemindersWidget(st: AppState, modifier: Modifier) {
    val pending = remember(st.tasks) {
        st.tasks.filter { !it.done }.sortedWith(compareBy<Task>({ it.dueDate.ifBlank { "9999" } }, { it.dueTime.ifBlank { "99" } }))
    }
    Column(modifier.clip(RoundedCornerShape(32.dp)).background(Ios.card).padding(horizontal = 22.dp, vertical = 20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Txt(tr("Reminders", "Recordatorios"), 17.sp, color = Ios.orange, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Txt(pending.size.toString(), 26.sp, weight = FontWeight.Bold, color = Ios.orange)
        }
        Spacer(Modifier.height(8.dp))
        if (pending.isEmpty()) Txt(tr("All done", "Todo hecho"), 18.sp, color = Ios.label3, weight = FontWeight.Medium)
        BoxWithConstraints(Modifier.weight(1f)) {
            val fit = (maxHeight.value / 44f).toInt().coerceAtLeast(1)
            Column {
                pending.take(fit).forEach { t ->
                    Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                        CheckCircle(false, Ios.orange, 24.dp, Modifier.tap { Haptics.click(); Store.toggleTask(t.id) })
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Txt(t.title, 17.sp, maxLines = 1)
                            val w = app.rewake.Conversation.whenText(t.dueDate, t.dueTime)
                            if (w.isNotBlank()) Txt(Fmt.cap(w), 13.sp, color = Ios.label2, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}
