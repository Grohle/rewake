package app.rewake.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.rewake.Fmt
import app.rewake.Reminders
import app.rewake.Store
import app.rewake.Task
import app.rewake.newId
import app.rewake.tr
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** Reminder editor: title, day + time wheels, sound, repeat-until-done. */
@Composable
fun ReminderEditor(initial: Task?, onClose: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val today = remember { LocalDate.now() }
    val base = remember {
        initial ?: LocalTime.now().plusMinutes(30).let { Task(newId(), "", due = "${today}T%02d:%02d".format(it.hour, it.minute - it.minute % 5)) }
    }
    val baseDate = remember { runCatching { LocalDate.parse(base.dueDate) }.getOrNull() }
    val baseTime = remember { runCatching { LocalTime.parse(base.dueTime) }.getOrNull() }
    var title by remember { mutableStateOf(base.title) }
    var hasDate by remember { mutableStateOf(baseDate != null) }
    var hasTime by remember { mutableStateOf(baseTime != null) }
    var dayOffset by remember { mutableIntStateOf(baseDate?.let { ChronoUnit.DAYS.between(today, it).toInt().coerceIn(0, 59) } ?: 0) }
    var hour by remember { mutableIntStateOf(baseTime?.hour ?: 9) }
    var minute by remember { mutableIntStateOf(baseTime?.minute ?: 0) }
    var sound by remember { mutableStateOf(base.sound) }
    var repeat by remember { mutableIntStateOf(base.repeatMin) }
    val defVol = Store.s.settings.remindVolume
    var volume by remember { mutableIntStateOf(if (base.volume < 0) defVol else base.volume) }
    var ramp by remember { mutableStateOf(if (initial == null) Store.s.settings.remindRamp else base.ramp) }

    fun save() {
        if (title.isBlank()) { onClose(); return }
        val date = today.plusDays(dayOffset.toLong())
        val due = when {
            hasTime -> "${date}T%02d:%02d".format(hour, minute)
            hasDate -> date.toString()
            else -> ""
        }
        Store.upsertTask(base.copy(title = title.trim(), due = due, sound = sound, repeatMin = if (hasTime) repeat else 0, done = false,
            volume = if (volume == defVol && base.volume < 0) -1 else volume, ramp = ramp))
        onClose()
    }

    Column(Modifier.fillMaxSize().background(Ios.card).imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Txt(tr("Cancel", "Cancelar"), 18.sp, color = Ios.orange, modifier = Modifier.tap(onClick = onClose))
            Txt(if (initial == null) tr("New reminder", "Nuevo recordatorio") else tr("Edit reminder", "Editar recordatorio"), 18.sp,
                weight = FontWeight.SemiBold, modifier = Modifier.weight(1f), align = TextAlign.Center)
            Txt(tr("Save", "Guardar"), 18.sp, color = Ios.orange, weight = FontWeight.SemiBold, modifier = Modifier.tap { save() })
        }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val land = maxWidth > maxHeight
            val wheels = @Composable { m: Modifier ->
                Box(m, contentAlignment = Alignment.Center) {
                    Box(Modifier.width(520.dp).height(54.dp).clip(RoundedCornerShape(12.dp)).background(Ios.card2))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Wheel(60, dayOffset, { i -> Fmt.dayLabel(today.plusDays(i.toLong()), today) }, { dayOffset = it; hasDate = true }, 240.dp, loop = false)
                        if (hasTime) {
                            Wheel(24, hour, { "%02d".format(it) }, { hour = it }, 110.dp)
                            Txt(":", 34.sp, family = Ios.display, weight = FontWeight.Medium)
                            Wheel(60, minute, { "%02d".format(it) }, { minute = it }, 110.dp)
                        }
                    }
                    Box(Modifier.align(Alignment.TopCenter).width(540.dp).height(80.dp)
                        .background(Brush.verticalGradient(listOf(Ios.card, Color.Transparent))))
                    Box(Modifier.align(Alignment.BottomCenter).width(540.dp).height(80.dp)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Ios.card))))
                }
            }
            val options = @Composable { m: Modifier ->
                Column(m.verticalScroll(rememberScrollState()).padding(horizontal = 28.dp).padding(bottom = 40.dp)) {
                    Group(bg = Ios.card2) {
                        Row(Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
                            Field(title, { title = it.take(200) }, tr("What should I remind you?", "¿Qué hay que recordar?"), Modifier.fillMaxWidth(), size = 20.sp)
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    Group(bg = Ios.card2) {
                        GroupRow(tr("Date", "Fecha"), if (hasDate) Fmt.dayLabel(today.plusDays(dayOffset.toLong()), today) else tr("No date", "Sin fecha")) {
                            IosToggle(hasDate) { hasDate = it; if (!it) hasTime = false }
                        }
                        GroupRow(tr("Time (alert)", "Hora (aviso)"), if (hasTime) "%02d:%02d".format(hour, minute) else tr("No alert", "Sin aviso"), divider = hasTime) {
                            IosToggle(hasTime) { hasTime = it; if (it) hasDate = true }
                        }
                        if (hasTime) {
                            GroupRow(tr("Sound", "Sonido"), if (sound) tr("Chime + on-screen card", "Aviso sonoro + tarjeta en pantalla") else tr("Silent, on-screen only", "Silencioso, solo en pantalla")) {
                                IosToggle(sound) { sound = it }
                            }
                            if (sound) {
                                Column(Modifier.padding(horizontal = 18.dp, vertical = 8.dp)) {
                                    Row { Txt(tr("Volume", "Volumen"), 17.sp, modifier = Modifier.weight(1f)); Txt("$volume %", 17.sp, color = Ios.label2) }
                                    IosSlider(volume / 100f, { volume = (it * 100).toInt().coerceIn(5, 100) }, Modifier.fillMaxWidth(), tint = Ios.orange)
                                }
                                GroupRow(tr("Gradual", "Gradual"), tr("3 chimes, getting louder", "3 avisos, cada vez más fuertes")) {
                                    IosToggle(ramp) { ramp = it }
                                }
                                GroupRow(tr("Preview", "Escuchar"), titleColor = Ios.orange,
                                    onClick = { app.rewake.Sounds.chime(ctx, volume, ramp) })
                            }
                            Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp)) {
                                Txt(tr("Repeat until done", "Repetir hasta completarlo"), 17.sp)
                                Spacer(Modifier.height(10.dp))
                                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Reminders.repeatOptions.forEach { r ->
                                        val on = r == repeat
                                        Box(Modifier.height(40.dp).clip(RoundedCornerShape(50)).background(if (on) Ios.orange else Ios.card3)
                                            .tap { repeat = r }.padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                                            Txt(Reminders.repeatLabel(r), 15.sp, weight = FontWeight.SemiBold, color = if (on) Color.Black else Ios.label, maxLines = 1)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (initial?.source == "todoist") {
                        Txt(tr("Synced with Todoist", "Sincronizado con Todoist"), 13.sp, color = Ios.label2, modifier = Modifier.padding(start = 18.dp, top = 10.dp))
                    }
                    if (initial != null) {
                        Spacer(Modifier.height(24.dp))
                        Group(bg = Ios.card2) {
                            GroupRow(if (initial.done) tr("Mark as not done", "Marcar como pendiente") else tr("Mark as done", "Marcar como hecho"),
                                titleColor = Ios.orange, onClick = { Store.toggleTask(initial.id); onClose() })
                            GroupRow(tr("Delete reminder", "Eliminar recordatorio"), titleColor = Ios.red, divider = false,
                                onClick = { Store.deleteTask(initial.id); onClose() })
                        }
                    }
                }
            }
            if (land) Row(Modifier.fillMaxSize()) {
                wheels(Modifier.weight(1.1f).fillMaxHeight())
                options(Modifier.weight(1f).fillMaxHeight())
            } else Column(Modifier.fillMaxSize()) {
                wheels(Modifier.fillMaxWidth().height(300.dp))
                options(Modifier.weight(1f).fillMaxWidth())
            }
        }
    }
}
