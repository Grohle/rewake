package app.rewake.ui

import app.rewake.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.rewake.Alarm
import app.rewake.Haptics
import app.rewake.AlarmScheduler
import app.rewake.AppState
import app.rewake.Fmt
import app.rewake.Sounds
import app.rewake.Store
import app.rewake.newId
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.abs

@Composable
fun AlarmsScreen(st: AppState, onEdit: (Alarm?) -> Unit) {
    val use24 = st.settings.use24h
    val next = AlarmScheduler.nextOverall(st.alarms, ZonedDateTime.now())
    var reorder by remember { mutableStateOf(false) }
    // manual order once the user reordered (new alarms go last), else by time
    val sorted = st.alarms.sortedWith(compareBy<Alarm>({ if (it.pos == 0) Int.MAX_VALUE else it.pos }, { it.hour * 60 + it.minute }))
    Column(Modifier.fillMaxSize().padding(start = 40.dp, end = 40.dp, top = 30.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LargeTitle(tr("Alarms", "Alarmas"), Modifier.weight(1f))
            if (reorder) Txt(tr("Done", "Listo"), 20.sp, color = Ios.orange, weight = FontWeight.SemiBold, modifier = Modifier.tap { reorder = false }.padding(12.dp))
            else Box(Modifier.size(52.dp).tap { onEdit(null) }, contentAlignment = Alignment.Center) { PlusIcon(Ios.orange, 30.dp) }
        }
        Txt(
            if (next != null) tr("Next: ", "Próxima: ") + Fmt.nextAlarm(next.second, use24) else tr("No active alarms", "No hay alarmas activas"),
            17.sp, color = Ios.label2,
        )
        Spacer(Modifier.height(20.dp))
        if (st.alarms.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Txt(tr("Tap + to create an alarm", "Pulsa + para crear una alarma"), 20.sp, color = Ios.label3)
            }
            return@Column
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(400.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(bottom = 48.dp),
        ) {
            items(sorted, key = { it.id }) { a ->
                val i = sorted.indexOf(a)
                fun move(d: Int) = Store.reorderAlarms(sorted.map { it.id }.toMutableList().also { java.util.Collections.swap(it, i, i + d) })
                Box(Modifier.animateItem()) {
                    if (reorder) AlarmCard(a, use24, onClick = {}) { ReorderButtons(i > 0, i < sorted.lastIndex, { move(-1) }, { move(1) }) }
                    else ContextMenuArea({ alarmMenu(a, { onEdit(a) }, { reorder = true }) }, onTap = { onEdit(a) }) {
                        AlarmCard(a, use24, onClick = null)
                    }
                }
            }
        }
    }
}

@Composable
private fun AlarmCard(a: Alarm, use24: Boolean, onClick: (() -> Unit)?, trailing: (@Composable () -> Unit)? = null) {
    val active = a.enabled || a.snoozeAt > System.currentTimeMillis()
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Ios.card).then(if (onClick != null) Modifier.tap(onClick = onClick) else Modifier)
            .padding(horizontal = 24.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Txt(Fmt.time(a.hour, a.minute, use24), 58.sp, family = Ios.display, weight = FontWeight.Light,
                    color = if (active) Ios.label else Ios.label2, tnum = true, letter = (-1).sp)
                if (!use24) Txt(Fmt.ampm(a.hour), 22.sp, color = if (active) Ios.label else Ios.label2,
                    modifier = Modifier.padding(start = 6.dp, bottom = 10.dp))
            }
            Txt(Fmt.alarmSubtitle(a), 16.sp, color = if (active) Ios.label else Ios.label2, maxLines = 1)
            if (a.snoozeAt > System.currentTimeMillis()) {
                val t = Instant.ofEpochMilli(a.snoozeAt).atZone(ZoneId.systemDefault())
                Txt(tr("Snoozed until ${Fmt.time(t.hour, t.minute, use24)}", "Pospuesta hasta las ${Fmt.time(t.hour, t.minute, use24)}"), 14.sp, color = Ios.orange)
            }
        }
        if (trailing != null) trailing() else IosToggle(a.enabled) { Store.setAlarmEnabled(a.id, it) }
    }
}

/** iOS-style wheel picker. */
@Composable
fun Wheel(count: Int, initial: Int, label: (Int) -> String, onChange: (Int) -> Unit, width: Dp, itemH: Dp = 54.dp, visible: Int = 5, loop: Boolean = true) {
    val loops = if (loop) 400 else 1
    val start = remember { if (loop) (loops / 2) * count + initial else initial }
    val state = rememberLazyListState(initialFirstVisibleItemIndex = start)
    val fling = rememberSnapFlingBehavior(state)
    val cb by rememberUpdatedState(onChange)
    val center by remember {
        derivedStateOf {
            val info = state.layoutInfo
            val c = (info.viewportStartOffset + info.viewportEndOffset) / 2
            info.visibleItemsInfo.minByOrNull { abs(it.offset + it.size / 2 - c) }?.index ?: start
        }
    }
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(center) {
        cb(center % count)
        if (first) first = false else Haptics.tick() // Taptic-like tick per row, like iOS pickers
    }
    Box(Modifier.width(width).height(itemH * visible)) {
        LazyColumn(
            state = state,
            flingBehavior = fling,
            contentPadding = PaddingValues(vertical = itemH * (visible / 2)),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(count * loops) { i ->
                val d = abs(i - center)
                Box(Modifier.height(itemH).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Txt(
                        label(i % count), if (d == 0) 34.sp else 30.sp, family = Ios.display,
                        weight = if (d == 0) FontWeight.Medium else FontWeight.Light, tnum = true,
                        color = if (d == 0) Ios.label else Ios.label.copy(alpha = (0.55f - d * 0.15f).coerceAtLeast(0.12f)),
                    )
                }
            }
        }
    }
}

@Composable
fun AlarmEditor(initial: Alarm?, st: AppState, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val base = remember { initial ?: Alarm(newId(), 7, 0, tr("Alarm", "Alarma"), snoozeMin = st.settings.snoozeMin) }
    var hour by remember { mutableIntStateOf(base.hour) }
    var minute by remember { mutableIntStateOf(base.minute) }
    var label by remember { mutableStateOf(base.label) }
    var days by remember { mutableIntStateOf(base.days) }
    var snooze by remember { mutableStateOf(base.snooze) }
    var snoozeMin by remember { mutableIntStateOf(base.snoozeMin) }
    var sound by remember { mutableStateOf(base.sound) }
    var volume by remember { mutableFloatStateOf(base.volume / 100f) }
    var ramp by remember { mutableIntStateOf(base.ramp) }
    var pickSound by remember { mutableStateOf(false) }
    val sounds = remember { Sounds.list(ctx) }
    DisposableEffect(Unit) { onDispose { Sounds.stopPreview() } }

    fun save() {
        Store.upsertAlarm(
            base.copy(
                hour = hour, minute = minute, label = label.ifBlank { tr("Alarm", "Alarma") }, days = days,
                snooze = snooze, snoozeMin = snoozeMin, sound = sound, volume = (volume * 100).toInt().coerceIn(5, 100),
                ramp = ramp, enabled = true, snoozeAt = 0,
            ),
        )
        onClose()
    }

    Column(Modifier.fillMaxSize().background(Ios.card).imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Txt(tr("Cancel", "Cancelar"), 18.sp, color = Ios.orange, modifier = Modifier.tap(onClick = onClose))
            Txt(if (initial == null) tr("New alarm", "Nueva alarma") else tr("Edit alarm", "Editar alarma"), 18.sp, weight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f), align = androidx.compose.ui.text.style.TextAlign.Center)
            Txt(tr("Save", "Guardar"), 18.sp, color = Ios.orange, weight = FontWeight.SemiBold, modifier = Modifier.tap { save() })
        }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val land = maxWidth > maxHeight
            val picker = @Composable { m: Modifier ->
                Box(m, contentAlignment = Alignment.Center) {
                    Box(Modifier.width(300.dp).height(54.dp).clip(RoundedCornerShape(12.dp)).background(Ios.card2))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Wheel(24, base.hour, { "%02d".format(it) }, { hour = it }, 120.dp)
                        Txt(":", 34.sp, family = Ios.display, weight = FontWeight.Medium)
                        Wheel(60, base.minute, { "%02d".format(it) }, { minute = it }, 120.dp)
                    }
                    // top and bottom fades
                    Box(Modifier.align(Alignment.TopCenter).width(320.dp).height(80.dp)
                        .background(Brush.verticalGradient(listOf(Ios.card, Color.Transparent))))
                    Box(Modifier.align(Alignment.BottomCenter).width(320.dp).height(80.dp)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Ios.card))))
                }
            }
            val options = @Composable { m: Modifier ->
                Column(m.verticalScroll(rememberScrollState()).padding(horizontal = 28.dp).padding(bottom = 40.dp)) {
                    Group(bg = Ios.card2) {
                        Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
                            Txt(tr("Repeat", "Repetir"), 17.sp)
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Fmt.dayLetters.forEachIndexed { i, l ->
                                    val on = days and (1 shl i) != 0
                                    Box(
                                        Modifier.size(44.dp).clip(CircleShape).background(if (on) Ios.orange else Ios.card3)
                                            .tap { days = days xor (1 shl i) },
                                        contentAlignment = Alignment.Center,
                                    ) { Txt(l, 17.sp, weight = FontWeight.SemiBold, color = if (on) Color.Black else Ios.label) }
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Txt(Fmt.repeat(days).ifEmpty { tr("Never (one time)", "Una sola vez") }, 14.sp, color = Ios.label2)
                        }
                        Box(Modifier.padding(start = 18.dp).fillMaxWidth().height(0.6.dp).background(Ios.sep))
                        GroupRow(tr("Label", "Etiqueta")) {
                            Field(label, { label = it.take(40) }, tr("Alarm", "Alarma"), Modifier.width(240.dp), align = androidx.compose.ui.text.style.TextAlign.End)
                        }
                        GroupRow(tr("Sound", "Sonido"), onClick = { pickSound = !pickSound }) {
                            Txt(sounds.firstOrNull { it.first == sound }?.second ?: tr("Sunrise", "Amanecer"), 17.sp, color = Ios.label2, maxLines = 1,
                                modifier = Modifier.padding(end = 8.dp))
                            ChevronIcon(Ios.label3, 16.dp)
                        }
                        if (pickSound) {
                            sounds.forEach { (k, n) ->
                                Row(
                                    Modifier.fillMaxWidth().tap { sound = k; Sounds.preview(ctx, k) }
                                        .padding(start = 36.dp, end = 18.dp, top = 12.dp, bottom = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Txt(n, 16.sp, modifier = Modifier.weight(1f), color = if (k == sound) Ios.orange else Ios.label)
                                    if (k == sound) Txt("✓", 17.sp, color = Ios.orange)
                                }
                            }
                            Box(Modifier.padding(start = 18.dp).fillMaxWidth().height(0.6.dp).background(Ios.sep))
                        }
                        Column(Modifier.padding(horizontal = 18.dp, vertical = 10.dp)) {
                            Txt(tr("Volume", "Volumen"), 17.sp)
                            IosSlider(volume, { volume = it }, Modifier.fillMaxWidth(), tint = Ios.orange)
                        }
                        Box(Modifier.padding(start = 18.dp).fillMaxWidth().height(0.6.dp).background(Ios.sep))
                        Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Txt(tr("Gradual volume increase", "Subida gradual del volumen"), 17.sp)
                                    Txt(if (ramp == 0) tr("Starts at full volume", "Suena a tope desde el principio")
                                        else tr("From almost silent to full in ", "De casi inaudible al máximo en ") + Sounds.rampLabel(ramp),
                                        13.sp, color = Ios.label2)
                                }
                                if (ramp > 0) Txt(tr("Try", "Probar"), 16.sp, color = Ios.orange, weight = FontWeight.SemiBold,
                                    modifier = Modifier.tap { Sounds.previewRamp(ctx, sound, (volume * 100).toInt(), ramp) }.padding(6.dp))
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Sounds.rampOptions.forEach { r ->
                                    val on = r == ramp
                                    Box(Modifier.height(40.dp).clip(RoundedCornerShape(50)).background(if (on) Ios.orange else Ios.card3)
                                        .tap { ramp = r; app.rewake.Haptics.click() }.padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                                        Txt(Sounds.rampLabel(r), 15.sp, weight = FontWeight.SemiBold, color = if (on) Color.Black else Ios.label, maxLines = 1)
                                    }
                                }
                            }
                        }
                        Box(Modifier.padding(start = 18.dp).fillMaxWidth().height(0.6.dp).background(Ios.sep))
                        GroupRow(tr("Snooze", "Posponer"), divider = !snooze) { IosToggle(snooze) { snooze = it } }
                        if (snooze) GroupRow(tr("Snooze minutes", "Minutos al posponer"), divider = false) { Stepper(snoozeMin, { snoozeMin = it }, 1..60, " min") }
                    }
                    if (initial != null) {
                        Spacer(Modifier.height(24.dp))
                        Group(bg = Ios.card2) {
                            GroupRow(tr("Delete alarm", "Eliminar alarma"), titleColor = Ios.red, divider = false, onClick = {
                                Store.deleteAlarm(base.id); onClose()
                            })
                        }
                    }
                }
            }
            if (land) Row(Modifier.fillMaxSize()) {
                picker(Modifier.weight(1f).fillMaxHeight())
                options(Modifier.weight(1.2f).fillMaxHeight())
            } else Column(Modifier.fillMaxSize()) {
                picker(Modifier.fillMaxWidth().height(300.dp))
                options(Modifier.weight(1f).fillMaxWidth())
            }
        }
    }
}
