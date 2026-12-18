package app.rewake.ui

import app.rewake.tr
import app.rewake.I18n
import app.rewake.Reminders
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.rewake.Agenda
import app.rewake.AppState
import app.rewake.Fmt
import app.rewake.Store
import app.rewake.Task
import app.rewake.newId
import java.time.LocalDate
import java.time.LocalDateTime

@Composable
fun AgendaScreen(st: AppState, nowState: androidx.compose.runtime.State<LocalDateTime>, onEditEvent: (app.rewake.Event) -> Unit = {}, onEditTask: (Task?) -> Unit) {
    val now by rememberMinute(nowState)
    BoxWithConstraints(Modifier.fillMaxSize().imePadding()) {
        val land = maxWidth > maxHeight
        if (land) Row(Modifier.fillMaxSize().padding(start = 40.dp, end = 40.dp, top = 30.dp), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            AgendaColumn(st, now, Modifier.weight(1.15f).fillMaxHeight(), onEditEvent)
            TasksColumn(st, Modifier.weight(1f).fillMaxHeight(), onEditTask)
        } else Column(Modifier.fillMaxSize().padding(start = 32.dp, end = 32.dp, top = 36.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
            AgendaColumn(st, now, Modifier.weight(1f).fillMaxWidth(), onEditEvent)
            TasksColumn(st, Modifier.weight(1f).fillMaxWidth(), onEditTask)
        }
    }
}

@Composable
private fun AgendaColumn(st: AppState, now: LocalDateTime, modifier: Modifier, onEditEvent: (app.rewake.Event) -> Unit) {
    val today = now.toLocalDate()
    val startOfDay = today.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
    val items = Agenda.items(st, startOfDay, 8)
    val grouped = items.groupBy { maxOf(Fmt.localDate(it.start), today) }.toSortedMap()
    Column(modifier) {
        LargeTitle("Agenda")
        Txt(Fmt.longDate(today), 17.sp, color = Ios.red, weight = FontWeight.SemiBold)
        Spacer(Modifier.height(14.dp))
        if (st.calErr.isNotBlank()) Txt("⚠ " + st.calErr, 13.sp, color = Ios.orange, maxLines = 2)
        if (grouped.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Txt(if (st.settings.ics.isBlank() && st.events.isEmpty()) tr("Add calendars or events from the web panel", "Añade calendarios o eventos desde el panel web") else tr("No events this week", "Sin eventos esta semana"),
                    17.sp, color = Ios.label3)
            }
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize().clip(RoundedCornerShape(18.dp)).background(Ios.card)) {
            grouped.forEach { (day, evs) ->
                item(key = "h$day") {
                    Txt(Fmt.dayLabel(day, today) + if (day.isAfter(today.plusDays(1))) "" else " · " + day.dayOfMonth,
                        15.sp, weight = FontWeight.SemiBold, color = if (day == today) Ios.red else Ios.label2,
                        modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 6.dp))
                }
                items(evs, key = { "e${it.start}${it.title}" }) { e ->
                    val past = !e.allDay && e.end < System.currentTimeMillis() && e.end > 0
                    val local = st.events.find { it.id == e.id && e.local }
                    val row = @Composable {
                    Row(Modifier.fillMaxWidth().background(Ios.card).padding(horizontal = 20.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(4.dp, 40.dp).clip(RoundedCornerShape(2.dp)).background(if (e.local) Ios.orange else Ios.blue))
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Txt(e.title, 17.sp, weight = FontWeight.Medium, color = if (past) Ios.label3 else Ios.label, maxLines = 1)
                            val sub = Fmt.eventWhen(e, st.settings.use24h) + if (e.location.isNotBlank()) " · ${e.location}" else ""
                            Txt(sub, 14.sp, color = if (past) Ios.label3 else Ios.label2, maxLines = 1)
                        }
                    }
                    }
                    if (local != null) ContextMenuArea({ eventMenu(local) { onEditEvent(local) } }, onTap = { onEditEvent(local) }) { row() } else row()
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TasksColumn(st: AppState, modifier: Modifier, onEdit: (Task?) -> Unit) {
    var input by remember { mutableStateOf("") }
    var reorder by remember { mutableStateOf(false) }
    val pending = st.tasks.filter { !it.done }.sortedWith(compareBy<Task>({ if (it.pos == 0) Int.MAX_VALUE else it.pos }, { it.due.ifBlank { "9999" } }, { it.created }))
    val done = st.tasks.filter { it.done }.sortedByDescending { it.doneAt }.take(10)
    fun add() {
        if (input.isNotBlank()) Store.upsertTask(Task(newId(), input.trim()))
        input = ""
    }
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LargeTitle(tr("Reminders", "Recordatorios"), Modifier.weight(1f))
            Txt("${pending.size}", 34.sp, weight = FontWeight.Bold, color = Ios.orange)
            Spacer(Modifier.width(14.dp))
            if (reorder) Txt(tr("Done", "Listo"), 20.sp, color = Ios.orange, weight = FontWeight.SemiBold, modifier = Modifier.tap { reorder = false }.padding(10.dp))
            else Box(Modifier.size(48.dp).tap { onEdit(null) }, contentAlignment = Alignment.Center) { PlusIcon(Ios.orange, 28.dp) }
        }
        Txt(if (done.isNotEmpty()) tr("Clear completed", "Borrar completados") else " ", 17.sp, color = Ios.orange,
            modifier = Modifier.tap(enabled = done.isNotEmpty()) { Store.clearDoneTasks() })
        Spacer(Modifier.height(14.dp))
        Column(Modifier.fillMaxSize().clip(RoundedCornerShape(18.dp)).background(Ios.card)) {
            LazyColumn(Modifier.weight(1f)) {
                items(pending + done, key = { it.id }) { t ->
                    val i = pending.indexOf(t)
                    Box(Modifier.animateItem()) {
                        if (reorder && i >= 0) TaskRow(t, {}) {
                            ReorderButtons(i > 0, i < pending.lastIndex,
                                { Store.reorderTasks(pending.map { it.id }.toMutableList().also { java.util.Collections.swap(it, i, i - 1) }) },
                                { Store.reorderTasks(pending.map { it.id }.toMutableList().also { java.util.Collections.swap(it, i, i + 1) }) })
                        }
                        else ContextMenuArea({ taskMenu(t, { onEdit(t) }, if (t.done) null else ({ reorder = true })) }, onTap = { onEdit(t) }) {
                            TaskRow(t, null)
                        }
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(0.6.dp).background(Ios.sep))
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                PlusIcon(Ios.orange, 22.dp, Modifier.tap { add() })
                Spacer(Modifier.width(14.dp))
                Field(input, { input = it }, tr("Quick reminder (no time)", "Recordatorio rápido (sin hora)"), Modifier.weight(1f), onDone = { add() })
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TaskRow(t: Task, onOpen: (() -> Unit)?, trailing: (@Composable () -> Unit)? = null) {
    val now = System.currentTimeMillis()
    Column(Modifier.background(Ios.card)) {
        Row(
            Modifier.fillMaxWidth()
                .then(if (onOpen != null) Modifier.tap(onClick = onOpen) else Modifier)
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CheckCircle(t.done, Ios.orange, 26.dp, Modifier.tap { Store.toggleTask(t.id) })
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Txt(t.title, 17.sp, color = if (t.done) Ios.label3 else Ios.label, maxLines = 2)
                val parts = ArrayList<String>()
                runCatching { LocalDate.parse(t.dueDate) }.getOrNull()?.let { parts += Fmt.dayLabel(it) }
                if (t.dueTime.isNotEmpty()) parts += t.dueTime
                if (t.dueTime.isNotEmpty()) parts += if (t.sound) "🔔" else "🔕"
                if (t.repeatMin > 0) parts += "↻ " + Reminders.repeatLabel(t.repeatMin).lowercase(I18n.locale)
                if (t.source == "todoist") parts += "Todoist"
                if (parts.isNotEmpty()) {
                    val overdue = !t.done && (Reminders.dueMs(t)?.let { it < now } ?: (t.dueDate.isNotEmpty() && t.dueDate < LocalDate.now().toString()))
                    Txt(parts.joinToString(" · "), 14.sp, color = if (overdue) Ios.red else Ios.label2, maxLines = 1)
                }
            }
            if (trailing != null) trailing() else ChevronIcon(Ios.label3, 14.dp)
        }
        Box(Modifier.padding(start = 60.dp).fillMaxWidth().height(0.6.dp).background(Ios.sep))
    }
}
