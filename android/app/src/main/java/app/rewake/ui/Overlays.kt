package app.rewake.ui

import app.rewake.tr
import app.rewake.Reminders
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.rewake.AlarmScheduler
import app.rewake.AppState
import app.rewake.Assistant
import app.rewake.Banner
import app.rewake.ChatMsg
import app.rewake.ChatArchive
import app.rewake.ChatHistory
import app.rewake.Fmt
import app.rewake.Night
import app.rewake.Store
import app.rewake.VoiceRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.ZonedDateTime

private val noRipple = MutableInteractionSource()

/** Idle: AOD (dim, moving clock) or black. Consumes touches. */
@Composable
fun IdleScreen(st: AppState, now: State<LocalDateTime>, split: Boolean = false) {
    val s = st.settings
    val themed = s.aod && s.clockAod && s.clockTheme != "ios"
    val bg = Color.Black // the always-on display is always black, whatever the home background
    Box(Modifier.fillMaxSize().background(bg).clickable(noRipple, null) {}) {
        if (!s.aod) return@Box
        val minute by remember { derivedStateOf { now.value.withSecond(0).withNano(0) } }
        val night = Night.isNight(minute.toLocalTime(), s)
        if (themed) {
            BoxWithConstraints(Modifier.fillMaxSize().then(if (night && s.nightRed) Modifier.nightRed() else Modifier)) {
                // burn-in: the face walks a grid of positions, one step per minute
                val m = minute.hour * 60 + minute.minute
                val fx = ((m * 37) % 100) / 100f
                val fy = ((m * 61) % 100) / 100f
                // split layout: the date lives in the small pane, so the face can take more of this one
                val cw = maxWidth * (if (split) 0.74f else 0.46f); val ch = maxHeight * (if (split) 0.58f else 0.62f)
                Column(Modifier.offset(x = (maxWidth - cw) * fx, y = (maxHeight - ch) * fy).size(cw, ch), horizontalAlignment = Alignment.CenterHorizontally) {
                    ThemedClock(s.clockTheme, ClockStyle.body(s), minute.hour, minute.minute, s.use24h, Modifier.weight(1f).fillMaxWidth())
                    val next = remember(minute, st.alarms) { AlarmScheduler.nextOverall(st.alarms, ZonedDateTime.now()) }
                    val ink = ClockStyle.ink2(bg)
                    if (!split) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 10.dp)) {
                        Txt(Fmt.shortDate(minute.toLocalDate()), 22.sp, color = ink, weight = FontWeight.Medium)
                        if (next != null) {
                            Spacer(Modifier.size(16.dp)); AlarmIcon(ink, 20.dp); Spacer(Modifier.size(6.dp))
                            Txt(Fmt.time(next.second.hour, next.second.minute, s.use24h), 22.sp, color = ink, weight = FontWeight.Medium)
                        }
                    }
                }
            }
            return@Box
        }
        val color = if (night && s.nightRed) Color(0xFFB3261E) else Color(0xFF8E8E93)
        BoxWithConstraints(Modifier.fillMaxSize()) {
            // Burn-in shift: walks a grid of positions every minute
            val m = minute.hour * 60 + minute.minute
            val fx = ((m * 37) % 100) / 100f
            val fy = ((m * 61) % 100) / 100f
            val w = maxWidth
            val hgt = maxHeight
            Column(
                Modifier.offset(x = (w - 520.dp) * fx + 20.dp, y = (hgt - 260.dp) * fy + 20.dp),
            ) {
                Txt(Fmt.time(minute.hour, minute.minute, s.use24h), 150.sp, color = color, family = Ios.display,
                    weight = FontWeight.Light, tnum = true, letter = (-3).sp, lineHeight = 156.sp)
                val next = remember(minute, st.alarms) { AlarmScheduler.nextOverall(st.alarms, ZonedDateTime.now()) }
                if (!split) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 8.dp)) {
                    Txt(Fmt.shortDate(minute.toLocalDate()),
                        24.sp, color = color, weight = FontWeight.Medium)
                    if (next != null) {
                        Spacer(Modifier.size(18.dp))
                        AlarmIcon(color, 22.dp)
                        Spacer(Modifier.size(6.dp))
                        Txt(Fmt.time(next.second.hour, next.second.minute, s.use24h), 24.sp, color = color, weight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

/** Night mode for coloured faces: keeps only a dim red channel (no blue light in the bedroom). */
fun Modifier.nightRed(): Modifier = graphicsLayer {
    renderEffect = android.graphics.RenderEffect.createColorFilterEffect(
        android.graphics.ColorMatrixColorFilter(floatArrayOf(
            0.26f, 0.26f, 0.08f, 0f, 0f,
            0f, 0f, 0f, 0f, 0f,
            0f, 0f, 0f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        )),
    ).asComposeRenderEffect()
}

/** Sunrise: growing warm light before the alarm. */
@Composable
fun SunriseScreen(st: AppState, progress: State<Float>, now: State<LocalDateTime>) {
    val p by progress
    val t by remember { derivedStateOf { now.value.withSecond(0).withNano(0) } }
    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(
                0f to Color.Black,
                (0.95f - 0.6f * p) to Color(0xFF3A0A00),
                1f to Color(0xFFFF8A00).copy(alpha = 0.35f + 0.65f * p).compositeOver(Color.Black),
            ),
        ).clickable(noRipple, null) {},
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Txt(Fmt.time(t.hour, t.minute, st.settings.use24h), 150.sp, color = Color(0xFFFFD8A8).copy(alpha = 0.4f + 0.6f * p),
                family = Ios.display, weight = FontWeight.Light, tnum = true)
            Txt(tr("Good morning", "Buenos días"), 26.sp, color = Color(0xFFFFD8A8).copy(alpha = 0.3f + 0.5f * p), weight = FontWeight.Medium)
        }
    }
}

@Composable
fun AnimatedVisibilityScope.BannerCard(b: Banner, onClose: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxSize().animateEnterExit(enter = fadeIn(tween(220)), exit = fadeOut(tween(200)))
            .background(Color.Black.copy(alpha = 0.30f)).clickable(noRipple, null) { onClose() })
        Column(
            Modifier.animateEnterExit(
                enter = scaleIn(spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow), initialScale = 0.85f) + fadeIn(tween(180)),
                exit = scaleOut(tween(180), targetScale = 0.92f) + fadeOut(tween(160)),
            ).widthIn(max = 760.dp).padding(40.dp).clip(RoundedCornerShape(28.dp)).background(Ios.card)
                .padding(28.dp).clickable(noRipple, null) {},
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CheckCircle(false, Ios.orange, 28.dp)
                Spacer(Modifier.size(12.dp))
                Txt(b.title, 26.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(14.dp))
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                Txt(b.text, 21.sp, color = Ios.label, lineHeight = 29.sp)
            }
            Spacer(Modifier.height(20.dp))
            if (b.taskIds.isEmpty()) {
                Pill(tr("Got it", "Entendido"), Modifier.fillMaxWidth(), bg = Ios.orange, fg = Color.Black, height = 56.dp, onClick = onClose)
            } else {
                val ctx = LocalContext.current
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Pill(tr("Later (10 min)", "Más tarde (10 min)"), Modifier.weight(1f), bg = Ios.card3, height = 56.dp) {
                        Reminders.later(b.taskIds, 10)
                    }
                    Pill(tr("Done", "Hecho"), Modifier.weight(1f), bg = Ios.orange, fg = Color.Black, height = 56.dp) {
                        Reminders.done(ctx, b.taskIds)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Txt(tr("Tap outside to close", "Toca fuera para cerrar"), 13.sp, color = Ios.label3,
                    modifier = Modifier.align(Alignment.CenterHorizontally))
            }
        }
    }
}

@Composable
fun AnimatedVisibilityScope.AssistantPanel(st: AppState, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
    var recording by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val list = rememberLazyListState()
    var hist by remember { mutableStateOf(false) }          // showing the history
    var openId by remember { mutableStateOf<Long?>(null) }  // a past conversation open (read-only)
    val past by ChatHistory.list.collectAsState()
    LaunchedEffect(hist) { if (hist) ChatHistory.purge() }
    LaunchedEffect(st.chat.size, st.thinking) { if (st.chat.isNotEmpty() && !hist) list.animateScrollToItem(st.chat.size) }
    val provider = when (st.settings.aiProvider) { "openai" -> "OpenAI-compatible · ${st.settings.aiModel}"; "bridge" -> tr("Gemini CLI bridge", "Puente Gemini CLI"); else -> "Gemini · ${st.settings.aiModel}" }

    val voice by app.rewake.Voice.state.collectAsState()
    val localMic = app.rewake.Voice.canListen(ctx)
    val busy = st.thinking || voice.phase == app.rewake.Voice.Phase.THINKING
    LaunchedEffect(voice.phase) { if (st.chat.isNotEmpty()) list.animateScrollToItem(st.chat.size) }

    fun send(text: String, audio: ByteArray? = null) {
        if (text.isBlank() && audio == null) return
        input = ""
        // local pipeline first (parser → on-device LLM → cloud); raw audio only goes to Gemini
        if (audio == null) app.rewake.Voice.submit(ctx, text, "text") else scope.launch(Dispatchers.IO) { Assistant.ask(ctx, text, audio) }
    }

    Box(Modifier.fillMaxSize()) {
        // The scrim only fades; the sheet slides on a spring (iOS sheet), so nothing dark slides around.
        Box(Modifier.fillMaxSize().animateEnterExit(enter = fadeIn(tween(250)), exit = fadeOut(tween(220)))
            .background(Color.Black.copy(alpha = 0.30f)).clickable(noRipple, null) { onClose() })
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxHeight(0.96f).widthIn(max = 900.dp).fillMaxWidth()
                .animateEnterExit(
                    enter = slideInVertically(spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)) { it },
                    exit = slideOutVertically(spring(dampingRatio = 1f, stiffness = Spring.StiffnessMedium)) { it },
                )
                .clip(RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)).background(Ios.card).clickable(noRipple, null) {}.imePadding(),
        ) {
            Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp).size(40.dp, 5.dp).clip(RoundedCornerShape(3.dp)).background(Ios.label3))
            Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 18.dp, top = 10.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.07f)), contentAlignment = Alignment.Center) { Waveform(Ios.label2, 18.dp) }
                Spacer(Modifier.size(12.dp))
                val opened = past.find { it.id == openId }
                Column(Modifier.weight(1f)) {
                    Txt(when { opened != null -> opened.title; hist -> tr("History", "Historial"); else -> tr("Assistant", "Asistente") }, 22.sp, weight = FontWeight.Bold, maxLines = 1)
                    Txt(when {
                        opened != null -> pastWhen(opened)
                        hist -> tr("Deleted after ${st.settings.chatKeepDays} days · change it in Settings", "Se borran a los ${st.settings.chatKeepDays} días · cámbialo en Ajustes")
                        else -> provider
                    }, 13.sp, color = Ios.label2, maxLines = 1)
                }
                when {
                    opened != null -> {
                        Txt(tr("Delete", "Borrar"), 16.sp, color = Ios.red, modifier = Modifier.tap { ChatHistory.delete(opened.id); openId = null }.padding(10.dp))
                        Txt(tr("‹ History", "‹ Historial"), 16.sp, color = Ios.orange, modifier = Modifier.tap { openId = null }.padding(10.dp))
                    }
                    hist -> Txt(tr("‹ Chat", "‹ Chat"), 16.sp, color = Ios.orange, modifier = Modifier.tap { hist = false }.padding(10.dp))
                    else -> {
                        Txt(tr("History", "Historial"), 16.sp, color = Ios.orange, modifier = Modifier.tap { hist = true }.padding(10.dp))
                        if (st.chat.isNotEmpty()) Txt(tr("New", "Nueva"), 16.sp, color = Ios.orange, modifier = Modifier.tap { Store.clearChat() }.padding(10.dp))
                    }
                }
                Txt(tr("Close", "Cerrar"), 16.sp, color = Ios.orange, weight = FontWeight.SemiBold, modifier = Modifier.tap(onClick = onClose).padding(10.dp))
            }
            val opened = past.find { it.id == openId }
            if (opened != null) PastConversation(opened, st, Modifier.weight(1f).fillMaxWidth())
            else if (hist) PastList(past, Modifier.weight(1f).fillMaxWidth()) { openId = it }
            else LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, contentPadding = androidx.compose.foundation.layout.PaddingValues(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (st.chat.isEmpty()) item {
                    Column(Modifier.fillMaxWidth().padding(top = 30.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Txt(tr("How can I help?", "¿En qué te ayudo?"), 24.sp, weight = FontWeight.SemiBold)
                        Spacer(Modifier.height(16.dp))
                        listOf(tr("Plan my day tomorrow", "Planifícame mañana"), tr("Set an alarm at 7:15 on weekdays", "Pon una alarma a las 7:15 entre semana"), tr("What's the weather this weekend?", "¿Qué tiempo hará el fin de semana?"), tr("Remind me to buy bread today at 6 pm", "Recuérdame comprar pan hoy a las 18:00"))
                            .forEach { sug ->
                                Txt(sug, 17.sp, color = Ios.blue, modifier = Modifier.padding(6.dp).clip(RoundedCornerShape(14.dp))
                                    .background(Ios.card2).tap { send(sug) }.padding(horizontal = 16.dp, vertical = 10.dp))
                            }
                    }
                }
                itemsIndexed(st.chat, key = { _, m -> m.ts.toString() + m.role }) { i, m ->
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Bubble(m)
                        if (m.role != "user") MessageExtras(m, st, live = i == st.chat.lastIndex)
                    }
                }
                if (busy) item { Thinking() }
            }
            if (error.isNotBlank()) Txt(error, 13.sp, color = Ios.red, modifier = Modifier.padding(horizontal = 24.dp))
            if (!hist && opened == null) Row(Modifier.fillMaxWidth().padding(14.dp).clip(RoundedCornerShape(26.dp)).background(Ios.card2).padding(start = 18.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                val micOn = recording || voice.phase == app.rewake.Voice.Phase.LISTENING
                if (micOn) {
                    val t = rememberInfiniteTransition(label = "rec")
                    val a by t.animateFloat(0.3f, 1f, infiniteRepeatable(tween(600), RepeatMode.Reverse), label = "a")
                    Box(Modifier.size(12.dp).alpha(a).background(Ios.red, CircleShape))
                    Spacer(Modifier.size(10.dp))
                    Txt(voice.partial.takeIf { !recording && it.isNotBlank() } ?: tr("Listening… tap to send", "Escuchando… pulsa para enviar"), 17.sp,
                        color = Ios.label2, modifier = Modifier.weight(1f), maxLines = 2)
                } else {
                    Field(input, { input = it }, tr("Ask or request anything…", "Pregunta o pide algo…"), Modifier.weight(1f).padding(vertical = 10.dp), onDone = { send(input) })
                }
                Box(Modifier.size(44.dp).clip(CircleShape).background(if (micOn) Ios.red else Ios.card3).tap {
                    if (localMic && !recording) {
                        error = ""
                        if (voice.phase == app.rewake.Voice.Phase.LISTENING) app.rewake.Voice.stopListening() else app.rewake.Voice.start(ctx)
                    } else if (!recording) {
                        error = ""
                        if (VoiceRecorder.start()) recording = true else error = tr("Can't use the microphone (RECORD_AUDIO permission)", "No se puede usar el micrófono (permiso RECORD_AUDIO)")
                    } else {
                        recording = false
                        val wav = VoiceRecorder.stop()
                        if (wav != null) send(input, wav) else error = tr("Recording too short", "Grabación demasiado corta")
                    }
                }, contentAlignment = Alignment.Center) { MicIcon(Color.White, 24.dp) }
                Spacer(Modifier.size(6.dp))
                SendIcon(if (input.isNotBlank()) Ios.orange else Ios.card3, 44.dp, Modifier.tap { send(input) })
            }
        }
    }
}

@Composable
private fun Bubble(m: ChatMsg) {
    val user = m.role == "user"
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (user) Arrangement.End else Arrangement.Start) {
        Box(
            Modifier.widthIn(max = 560.dp).clip(RoundedCornerShape(20.dp))
                .background(if (user) Ios.orange else Ios.card2).padding(horizontal = 16.dp, vertical = 11.dp),
        ) { Txt(m.text, 17.sp, color = if (user) Color.Black else Ios.label, lineHeight = 24.sp) }
    }
}

private fun pastWhen(a: ChatArchive): String {
    val z = java.time.ZoneId.systemDefault()
    val d = java.time.Instant.ofEpochMilli(a.start).atZone(z)
    return Fmt.dayLabel(d.toLocalDate()) + " · " + "%02d:%02d".format(d.hour, d.minute) + " · " +
        a.msgs.size + tr(" messages", " mensajes")
}

/** Past conversations, newest first, grouped by day. */
@Composable
private fun PastList(past: List<ChatArchive>, modifier: Modifier, onOpen: (Long) -> Unit) {
    if (past.isEmpty()) {
        Box(modifier.padding(30.dp), contentAlignment = Alignment.TopCenter) {
            Txt(tr("No past conversations yet. Tap New in the chat to keep the current one here.",
                "Aún no hay conversaciones anteriores. Pulsa Nueva en el chat para guardar aquí la actual."), 17.sp, color = Ios.label2)
        }
        return
    }
    val z = java.time.ZoneId.systemDefault()
    val groups = past.groupBy { java.time.Instant.ofEpochMilli(it.start).atZone(z).toLocalDate() }
    LazyColumn(modifier, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 18.dp, vertical = 8.dp)) {
        groups.forEach { (day, convs) ->
            item(key = "d$day") { Txt(Fmt.dayLabel(day), 15.sp, color = Ios.label2, weight = FontWeight.SemiBold, modifier = Modifier.padding(start = 6.dp, top = 14.dp, bottom = 6.dp)) }
            items(convs, key = { it.id }) { a ->
                val t = java.time.Instant.ofEpochMilli(a.start).atZone(z)
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(14.dp)).background(Ios.card2)
                    .tap { onOpen(a.id) }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Txt(a.title, 17.sp, maxLines = 1)
                        Txt("%02d:%02d".format(t.hour, t.minute) + " · " + a.msgs.size + tr(" messages", " mensajes"), 13.sp, color = Ios.label2)
                    }
                    Txt("›", 22.sp, color = Ios.label3)
                }
            }
        }
    }
}

/** A past conversation, read-only: the bubbles and, under each answer, what it did (cards as plain lines). */
@Composable
private fun PastConversation(a: ChatArchive, st: AppState, modifier: Modifier) {
    LazyColumn(modifier, contentPadding = androidx.compose.foundation.layout.PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(a.msgs, key = { it.ts.toString() + it.role }) { m ->
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Bubble(m)
                m.cards.forEach { c ->
                    // cards are live views (the weather card shows today's forecast, the others have controls that act on
                    // today's alarms and timers), so the history lists what they did as text; the weather is already in the reply
                    if (c.kind != "weather") listOf(c.title, c.sub).filter { it.isNotBlank() }.joinToString(" — ").takeIf { it.isNotBlank() }?.let {
                        Txt("· $it", 14.sp, color = Ios.label2, modifier = Modifier.padding(start = 14.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun Thinking() {
    val t = rememberInfiniteTransition(label = "th")
    val a by t.animateFloat(0.25f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "a")
    Row(Modifier.clip(RoundedCornerShape(20.dp)).background(Ios.card2).padding(horizontal = 18.dp, vertical = 14.dp)) {
        repeat(3) { i -> Box(Modifier.padding(horizontal = 3.dp).size(9.dp).alpha(if (i == 1) a else (1.25f - a).coerceIn(0f, 1f)).background(Ios.label2, CircleShape)) }
    }
}
