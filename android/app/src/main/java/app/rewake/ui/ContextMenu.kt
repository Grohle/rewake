package app.rewake.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import app.rewake.Alarm
import app.rewake.Event
import app.rewake.Haptics
import app.rewake.Store
import app.rewake.Task
import app.rewake.newId
import app.rewake.tr
import kotlinx.coroutines.launch
import java.time.LocalDate

/** One row of a context menu; with [sub] it opens a second level in place. */
class MenuItem(val label: String, val icon: String = "", val destructive: Boolean = false, val sub: List<MenuItem>? = null, val onClick: () -> Unit = {})

/**
 * iOS-style context menu: tap = [onTap]; long press lifts the item (haptic), dims the screen and shows
 * the menu next to it. Tapping outside closes it.
 */
@Composable
fun ContextMenuArea(items: () -> List<MenuItem>, modifier: Modifier = Modifier, onTap: (() -> Unit)? = null, content: @Composable () -> Unit) {
    var bounds by remember { mutableStateOf(Rect.Zero) }
    var open by remember { mutableStateOf(false) }
    val press = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    Box(
        modifier
            .onGloballyPositioned { bounds = it.boundsInWindow() }
            .graphicsLayer { scaleX = press.value; scaleY = press.value }
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        val job = scope.launch { press.animateTo(0.97f, tween(160)) }
                        tryAwaitRelease()
                        job.cancel(); scope.launch { press.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium)) }
                    },
                    onTap = { onTap?.invoke() },
                    onLongPress = { Haptics.heavy(); open = true },
                )
            },
    ) { content() }
    if (open) MenuPopup(bounds, items(), { open = false }, content)
}

@Composable
private fun MenuPopup(anchor: Rect, items: List<MenuItem>, onClose: () -> Unit, content: @Composable () -> Unit) {
    var level by remember { mutableStateOf<List<MenuItem>?>(null) }
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow)) }
    val d = LocalDensity.current
    // full-window popup at the window origin, so the item's window bounds can be used as-is
    val atOrigin = remember {
        object : androidx.compose.ui.window.PopupPositionProvider {
            override fun calculatePosition(anchorBounds: androidx.compose.ui.unit.IntRect, windowSize: androidx.compose.ui.unit.IntSize,
                layoutDirection: androidx.compose.ui.unit.LayoutDirection, popupContentSize: androidx.compose.ui.unit.IntSize) = IntOffset.Zero
        }
    }
    Popup(popupPositionProvider = atOrigin, onDismissRequest = onClose, properties = PopupProperties(focusable = true, clippingEnabled = false)) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val a = appear.value
            // the popup window can stop short of the (hidden) navigation bar: overdraw the dim layer below it
            Box(Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).requiredSize(maxWidth, maxHeight + 240.dp)
                .graphicsLayer { alpha = a.coerceIn(0f, 1f) }.background(Color.Black.copy(alpha = 0.55f))
                .pointerInput(Unit) { detectTapGestures { onClose() } })
            // the lifted item
            with(d) {
                Box(Modifier.offset { IntOffset(anchor.left.toInt(), anchor.top.toInt()) }.size(anchor.width.toDp(), anchor.height.toDp())
                    .graphicsLayer { val s = 1f + 0.03f * a; scaleX = s; scaleY = s }
                    .shadow((18 * a).dp, RoundedCornerShape(22.dp), clip = false)) { content() }
            }
            // the menu: below the item, or above if there is no room
            val list = level ?: items
            val menuW = 300.dp
            val rowH = 54.dp
            val menuH = rowH * (list.size + if (level != null) 1 else 0)
            with(d) {
                val below = anchor.bottom + 12.dp.toPx() + menuH.toPx() < constraints.maxHeight
                val x = anchor.left.coerceAtMost(constraints.maxWidth - menuW.toPx() - 16.dp.toPx())
                val y = if (below) anchor.bottom + 12.dp.toPx() else (anchor.top - 12.dp.toPx() - menuH.toPx()).coerceAtLeast(16.dp.toPx())
                Column(
                    Modifier.offset { IntOffset(x.toInt(), y.toInt()) }.width(menuW)
                        .graphicsLayer {
                            alpha = a.coerceIn(0f, 1f); val s = 0.85f + 0.15f * a; scaleX = s; scaleY = s
                            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.1f, if (below) 0f else 1f)
                        }
                        .clip(RoundedCornerShape(16.dp)).background(Color(0xF22C2C2E))
                        .border(0.6.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(16.dp)),
                ) {
                    if (level != null) MenuRow(MenuItem(tr("Back", "Atrás"), "‹"), rowH, true) { level = null }
                    list.forEachIndexed { i, it ->
                        MenuRow(it, rowH, i < list.lastIndex) {
                            if (it.sub != null) { Haptics.click(); level = it.sub }
                            else { Haptics.click(); onClose(); it.onClick() }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MenuRow(it: MenuItem, h: androidx.compose.ui.unit.Dp, divider: Boolean, onClick: () -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth().height(h).tap(onClick = onClick).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Txt(it.label, 17.sp, color = if (it.destructive) Ios.red else Ios.label, modifier = Modifier.weight(1f), maxLines = 1)
            if (it.sub != null) ChevronIcon(Ios.label2, 13.dp)
            else if (it.icon.isNotBlank()) Txt(it.icon, 17.sp, color = if (it.destructive) Ios.red else Ios.label2, weight = FontWeight.Medium)
        }
        if (divider) Box(Modifier.fillMaxWidth().height(0.5.dp).background(Color.White.copy(alpha = 0.10f)))
    }
}

// ---------------------------------------------------------------------------------- shared menus

private fun moveTaskTo(t: Task, day: LocalDate?) {
    val due = when {
        day == null -> ""
        t.dueTime.isNotBlank() -> "${day}T${t.dueTime}"
        else -> day.toString()
    }
    Store.upsertTask(t.copy(due = due, done = false))
}

/** Menu for a reminder. [onReorder] enables "Reorder" (lists that support manual order). */
fun taskMenu(t: Task, onEdit: () -> Unit, onReorder: (() -> Unit)? = null): List<MenuItem> {
    val today = LocalDate.now()
    val move = listOfNotNull(
        onReorder?.let { MenuItem(tr("Reorder in the list", "Reordenar en la lista"), "↕", onClick = it) },
        MenuItem(tr("To today", "A hoy"), "◷") { moveTaskTo(t, today) },
        MenuItem(tr("To tomorrow", "A mañana"), "→") { moveTaskTo(t, today.plusDays(1)) },
        MenuItem(tr("One day later", "Un día después"), "+1") { moveTaskTo(t, (runCatching { LocalDate.parse(t.dueDate) }.getOrNull() ?: today).plusDays(1)) },
        MenuItem(tr("No date", "Sin fecha"), "∅") { moveTaskTo(t, null) },
    )
    return listOf(
        MenuItem(tr("Edit", "Editar"), "✎", onClick = onEdit),
        MenuItem(if (t.done) tr("Mark as not done", "Marcar sin hacer") else tr("Mark as done", "Marcar como hecho"), "✓") { Store.toggleTask(t.id) },
        MenuItem(tr("Move", "Mover"), sub = move),
        MenuItem(tr("Delete", "Eliminar"), "🗑", destructive = true) { Store.deleteTask(t.id) },
    )
}

/** Menu for a local calendar event. */
fun eventMenu(e: Event, onEdit: () -> Unit): List<MenuItem> {
    val today = LocalDate.now()
    val d = runCatching { LocalDate.parse(e.date) }.getOrDefault(today)
    fun to(x: LocalDate) = Store.upsertEvent(e.copy(date = x.toString()))
    return listOf(
        MenuItem(tr("Edit", "Editar"), "✎", onClick = onEdit),
        MenuItem(tr("Move", "Mover"), sub = listOf(
            MenuItem(tr("Previous day", "Día anterior"), "−1") { to(d.minusDays(1)) },
            MenuItem(tr("Next day", "Día siguiente"), "+1") { to(d.plusDays(1)) },
            MenuItem(tr("To today", "A hoy"), "◷") { to(today) },
            MenuItem(tr("To tomorrow", "A mañana"), "→") { to(today.plusDays(1)) },
            MenuItem(tr("One week later", "Una semana después"), "+7") { to(d.plusDays(7)) },
        )),
        MenuItem(tr("Duplicate", "Duplicar"), "⧉") { Store.upsertEvent(e.copy(id = newId())) },
        MenuItem(tr("Delete", "Eliminar"), "🗑", destructive = true) { Store.deleteEvent(e.id) },
    )
}

/** Menu for an alarm. */
fun alarmMenu(a: Alarm, onEdit: () -> Unit, onReorder: () -> Unit): List<MenuItem> = listOf(
    MenuItem(tr("Edit", "Editar"), "✎", onClick = onEdit),
    MenuItem(if (a.enabled) tr("Turn off", "Desactivar") else tr("Turn on", "Activar"), if (a.enabled) "○" else "●") { Store.upsertAlarm(a.copy(enabled = !a.enabled, snoozeAt = 0)) },
    MenuItem(tr("Move", "Mover"), sub = listOf(
        MenuItem(tr("Reorder in the list", "Reordenar en la lista"), "↕", onClick = onReorder),
        MenuItem(tr("5 minutes earlier", "5 minutos antes"), "−5") { shift(a, -5) },
        MenuItem(tr("5 minutes later", "5 minutos después"), "+5") { shift(a, 5) },
        MenuItem(tr("15 minutes later", "15 minutos después"), "+15") { shift(a, 15) },
    )),
    MenuItem(tr("Duplicate", "Duplicar"), "⧉") { Store.upsertAlarm(a.copy(id = newId(), pos = a.pos)) },
    MenuItem(tr("Delete", "Eliminar"), "🗑", destructive = true) { Store.deleteAlarm(a.id) },
)

private fun shift(a: Alarm, min: Int) {
    val t = java.time.LocalTime.of(a.hour, a.minute).plusMinutes(min.toLong())
    Store.upsertAlarm(a.copy(hour = t.hour, minute = t.minute, snoozeAt = 0))
}

/** Up/down buttons shown while reordering a list. */
@Composable
fun ReorderButtons(canUp: Boolean, canDown: Boolean, onUp: () -> Unit, onDown: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(50)).background(if (canUp) Ios.card3 else Color.Transparent).tap(enabled = canUp) { Haptics.click(); onUp() },
            contentAlignment = Alignment.Center) { Txt("↑", 20.sp, color = if (canUp) Ios.orange else Ios.label3, weight = FontWeight.SemiBold) }
        Box(Modifier.width(8.dp))
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(50)).background(if (canDown) Ios.card3 else Color.Transparent).tap(enabled = canDown) { Haptics.click(); onDown() },
            contentAlignment = Alignment.Center) { Txt("↓", 20.sp, color = if (canDown) Ios.orange else Ios.label3, weight = FontWeight.SemiBold) }
    }
}
