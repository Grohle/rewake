package app.rewake.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.rewake.AppState
import app.rewake.Voice
import app.rewake.tr
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.draw.drawWithContent

private val siri = listOf(Color(0xFF3D7BFF), Color(0xFFB15CFF), Color(0xFFFF5E8A), Color(0xFFFF9F45), Color(0xFF34D3FF), Color(0xFF3D7BFF))

/** Minimal iOS-style voice button: frosted circle with a waveform glyph. Tap = talk, long-press = typed chat. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VoiceButton(modifier: Modifier, size: Dp = 56.dp, onTap: () -> Unit, onLong: () -> Unit, light: Boolean = false) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.88f else 1f, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium), label = "vb")
    Box(
        modifier.size(size).graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(CircleShape).background(if (light) Color.Black.copy(alpha = 0.07f) else Color.White.copy(alpha = 0.07f))
            .border(0.8.dp, if (light) Color.Black.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.14f), CircleShape)
            .combinedClickable(src, null, onLongClick = onLong, onClick = onTap),
        contentAlignment = Alignment.Center,
    ) { Waveform(if (light) Color(0xA02A2522) else Ios.label2, size * 0.42f) }
}

@Composable
fun Waveform(color: Color, size: Dp, level: Float = 0f, animated: Boolean = false) {
    val t = rememberInfiniteTransition(label = "wf")
    val phase by t.animateFloat(0f, 6.283f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "ph")
    Canvas(Modifier.size(size)) {
        val bars = 5
        val w = this.size.width / (bars * 2f - 1)
        val base = listOf(0.35f, 0.7f, 1f, 0.7f, 0.35f)
        for (i in 0 until bars) {
            val k = if (animated) (0.35f + 0.65f * level) * (0.6f + 0.4f * kotlin.math.sin(phase + i * 1.3f)) else 1f
            val h = (this.size.height * base[i] * k).coerceAtLeast(w)
            val x = i * 2 * w + w / 2
            drawLine(color, Offset(x, (this.size.height - h) / 2), Offset(x, (this.size.height + h) / 2), w, StrokeCap.Round)
        }
    }
}

/**
 * Gemini-style voice overlay: Siri edge glow + the conversation of this session (your words, the reply,
 * live widget cards and suggestion chips) + a control bar (keyboard · mic · close).
 * One tap anywhere: while you talk it stops listening and answers; while it talks it stops speaking;
 * otherwise a tap outside closes it. [compact] = the chat sheet is open (it shows the conversation itself).
 */
@Composable
fun BoxScope.VoiceOverlay(st: AppState, compact: Boolean, onKeyboard: () -> Unit) {
    val v by Voice.state.collectAsState()
    val ctx = LocalContext.current
    val active = v.phase == Voice.Phase.LISTENING || v.phase == Voice.Phase.THINKING || v.phase == Voice.Phase.SPEAKING
    AnimatedVisibility(active, enter = fadeIn(tween(350)), exit = fadeOut(tween(500))) {
        EdgeGlow(when (v.phase) { Voice.Phase.LISTENING -> v.level; Voice.Phase.SPEAKING -> 0.45f; else -> 0.25f }, v.phase == Voice.Phase.THINKING)
    }
    if (compact) return
    fun tapAt(outside: Boolean) = when (v.phase) {
        Voice.Phase.LISTENING -> Voice.stopListening()
        Voice.Phase.SPEAKING -> Voice.stopSpeaking()
        Voice.Phase.THINKING -> Unit
        else -> if (outside) Voice.dismiss() else Voice.keepAlive()
    }
    val open = v.phase != Voice.Phase.IDLE
    // soft bottom shade for legibility: it only fades (nothing dark slides)
    AnimatedVisibility(open, Modifier.matchParentSize(), enter = fadeIn(tween(300)), exit = fadeOut(tween(350))) {
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.38f), 0.5f to Color.Black.copy(alpha = 0.62f), 1f to Color.Black.copy(alpha = 0.86f)))
            .clickable(remember { MutableInteractionSource() }, null) { tapAt(true) })
    }
    AnimatedVisibility(
        open,
        Modifier.matchParentSize(),
        enter = slideInVertically(spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessLow)) { it / 3 } + fadeIn(tween(250)),
        exit = slideOutVertically(tween(280)) { it / 4 } + fadeOut(tween(240)),
    ) {
        val msgs = st.chat.filter { it.ts >= v.since }.takeLast(16)
        val scroll = rememberScrollState()
        LaunchedEffect(msgs.size, msgs.lastOrNull()?.cards, v.partial, v.phase) { scroll.animateScrollTo(scroll.maxValue) }
        // the conversation can grow up to the top of the screen; it stays anchored above the control bar
        Column(Modifier.fillMaxSize().padding(top = 16.dp, bottom = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
          Box(Modifier.weight(1f).widthIn(max = 900.dp).fillMaxWidth().padding(horizontal = 24.dp)) {
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .clickable(remember { MutableInteractionSource() }, null) { tapAt(false) }
                    // older lines fade out at the top edge instead of being cut
                    .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        drawRect(Brush.verticalGradient(0f to Color.Transparent, 0.12f to Color.Black), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
                    }
                    .verticalScroll(scroll).padding(top = 40.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                msgs.forEachIndexed { i, m ->
                    if (m.role == "user") {
                        Txt(m.text, 20.sp, color = Ios.label2, lineHeight = 27.sp, align = TextAlign.End, modifier = Modifier.fillMaxWidth().padding(start = 80.dp))
                    } else {
                        Txt(m.text, 24.sp, weight = FontWeight.Medium, lineHeight = 32.sp, modifier = Modifier.fillMaxWidth().padding(end = 40.dp))
                        MessageExtras(m, st, live = i == msgs.lastIndex)
                    }
                }
                when (v.phase) {
                    Voice.Phase.LISTENING -> Txt(v.partial.ifBlank { if (v.follow) tr("I'm listening…", "Te escucho…") else tr("Listening…", "Te escucho…") },
                        26.sp, weight = FontWeight.Medium, color = if (v.partial.isBlank()) Ios.label2 else Ios.label, lineHeight = 34.sp,
                        align = TextAlign.End, modifier = Modifier.fillMaxWidth().padding(start = 80.dp))
                    Voice.Phase.THINKING -> {
                        if (msgs.lastOrNull()?.role != "user") Txt(v.heard, 20.sp, color = Ios.label2, align = TextAlign.End, modifier = Modifier.fillMaxWidth().padding(start = 80.dp))
                        ThinkingDots()
                    }
                    Voice.Phase.ERROR -> if (msgs.lastOrNull()?.text != v.reply) Txt(v.reply, 22.sp, color = Ios.orange, weight = FontWeight.Medium)
                    else -> Unit
                }
            }
          }
            Spacer(Modifier.height(18.dp))
            ControlBar(v, st.settings.voiceLang, onKeyboard = { Voice.keepAlive(); onKeyboard() }, onMic = {
                when (v.phase) {
                    Voice.Phase.LISTENING -> Voice.stopListening()
                    Voice.Phase.SPEAKING -> { Voice.stopSpeaking(); Voice.start(ctx) }
                    else -> Voice.start(ctx)
                }
            }, onClose = { Voice.dismiss() })
        }
    }
}

@Composable
private fun ControlBar(v: Voice.State, voiceLang: String, onKeyboard: () -> Unit, onMic: () -> Unit, onClose: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(40.dp)).background(Color(0xF21C1C1E)).border(0.8.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(40.dp))
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(56.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.08f)).tap(onClick = onKeyboard), contentAlignment = Alignment.Center) {
            KeyboardIcon(Ios.label, 26.dp)
        }
        val listening = v.phase == Voice.Phase.LISTENING
        Row(
            Modifier.height(56.dp).widthIn(min = 150.dp).clip(RoundedCornerShape(28.dp))
                .background(if (listening) Color.White else Color.White.copy(alpha = 0.14f)).tap(onClick = onMic).padding(horizontal = 22.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
        ) {
            Waveform(if (listening) Color.Black else Ios.label, 24.dp, if (listening) v.level else 0.4f, animated = listening || v.phase == Voice.Phase.SPEAKING)
            Spacer(Modifier.width(10.dp))
            Txt(when (v.phase) {
                Voice.Phase.LISTENING -> tr("Tap to send", "Toca para enviar")
                Voice.Phase.SPEAKING -> tr("Tap to interrupt", "Toca para cortar")
                Voice.Phase.THINKING -> tr("Thinking…", "Pensando…")
                else -> tr("Talk", "Hablar")
            }, 17.sp, weight = FontWeight.SemiBold, color = if (listening) Color.Black else Ios.label)
        }
        // quick switch of the language you speak (only when both speech models are installed)
        val ctx = LocalContext.current
        val both = remember(v.phase) { app.rewake.Models.installed(ctx, "vosk-es") && app.rewake.Models.installed(ctx, "vosk-en") }
        if (both) {
            val lang = voiceLang.takeIf { it == "es" || it == "en" } ?: if (app.rewake.I18n.spanish) "es" else "en"
            Box(Modifier.size(56.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.08f)).tap {
                app.rewake.Haptics.click(); Voice.keepAlive()
                app.rewake.Store.updateSettings { it.copy(voiceLang = if (lang == "es") "en" else "es") }
            }, contentAlignment = Alignment.Center) { Txt(lang.uppercase(), 16.sp, color = Ios.label, weight = FontWeight.Bold) }
        }
        Box(Modifier.size(56.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.08f)).tap(onClick = onClose), contentAlignment = Alignment.Center) {
            Txt("✕", 20.sp, color = Ios.label, weight = FontWeight.Medium)
        }
    }
}

@Composable
private fun ThinkingDots() {
    val t = rememberInfiniteTransition(label = "dots")
    val p by t.animateFloat(0f, 3f, infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "p")
    Row(Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        repeat(3) { i ->
            val k = 1f - kotlin.math.abs(((p - i + 3f) % 3f) - 1f).coerceIn(0f, 1f)
            Box(Modifier.size(12.dp).graphicsLayer { alpha = 0.3f + 0.7f * k; scaleX = 0.8f + 0.3f * k; scaleY = scaleX }
                .background(Brush.linearGradient(listOf(siri[i], siri[i + 1])), CircleShape))
        }
    }
}

@Composable
fun KeyboardIcon(color: Color, size: Dp) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width; val h = this.size.height
        val sw = w * 0.07f
        drawRoundRect(color, Offset(sw, h * 0.2f), Size(w - 2 * sw, h * 0.6f), CornerRadius(w * 0.1f), style = Stroke(sw))
        val r = w * 0.045f
        for (row in 0..1) for (col in 0..4) drawCircle(color, r, Offset(w * (0.22f + col * 0.14f), h * (0.38f + row * 0.13f)))
        drawLine(color, Offset(w * 0.32f, h * 0.65f), Offset(w * 0.68f, h * 0.65f), sw, StrokeCap.Round)
    }
}

@Composable
private fun EdgeGlow(level: Float, thinking: Boolean) {
    val t = rememberInfiniteTransition(label = "glow")
    val rot by t.animateFloat(0f, 360f, infiniteRepeatable(tween(if (thinking) 1400 else 3200, easing = LinearEasing)), label = "rot")
    val breathe by t.animateFloat(0.75f, 1f, infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "br")
    val lv by animateFloatAsState(level, tween(120), label = "lv")
    Canvas(Modifier.fillMaxSize()) {
        // Linear gradient whose axis rotates around the centre: the colours travel along the edge.
        val ang = Math.toRadians(rot.toDouble())
        val d = Offset((kotlin.math.cos(ang) * size.width / 2).toFloat(), (kotlin.math.sin(ang) * size.height / 2).toFloat())
        val brush = Brush.linearGradient(siri, start = center - d, end = center + d)
        val r = 34.dp.toPx()
        val k = (0.55f + 0.45f * lv) * breathe
        // soft outer layers + one sharp line = cheap glow without a blur pass
        listOf(28.dp to 0.10f, 18.dp to 0.18f, 10.dp to 0.35f, 4.dp to 0.9f).forEach { (w, a) ->
            val px = w.toPx() * k
            drawRoundRect(brush, Offset(px / 2, px / 2), Size(size.width - px, size.height - px), CornerRadius(r), alpha = a, style = Stroke(px))
        }
    }
}
