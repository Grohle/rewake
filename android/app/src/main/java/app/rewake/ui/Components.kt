package app.rewake.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.rewake.Haptics
import app.rewake.R
import kotlin.math.roundToInt

object Ios {
    val bg = Color.Black
    val card = Color(0xFF1C1C1E)
    val card2 = Color(0xFF2C2C2E)
    val card3 = Color(0xFF3A3A3C)
    val sep = Color(0xFF38383A)
    val label = Color.White
    val label2 = Color(0x99EBEBF5)
    val label3 = Color(0x4DEBEBF5)
    val orange = Color(0xFFFF9F0A)
    val green = Color(0xFF30D158)
    val blue = Color(0xFF0A84FF)
    val red = Color(0xFFFF453A)
    val yellow = Color(0xFFFFD60A)
    val teal = Color(0xFF64D2FF)
    val purple = Color(0xFFBF5AF2)

    val text = FontFamily(
        Font(R.font.inter_regular, FontWeight.Normal),
        Font(R.font.inter_medium, FontWeight.Medium),
        Font(R.font.inter_semibold, FontWeight.SemiBold),
        Font(R.font.inter_bold, FontWeight.Bold),
    )
    val display = FontFamily(
        Font(R.font.interdisplay_thin, FontWeight.Thin),
        Font(R.font.interdisplay_light, FontWeight.Light),
        Font(R.font.interdisplay_medium, FontWeight.Medium),
        Font(R.font.interdisplay_semibold, FontWeight.SemiBold),
    )
}

@Composable
fun Txt(
    text: String,
    size: TextUnit,
    modifier: Modifier = Modifier,
    color: Color = Ios.label,
    weight: FontWeight = FontWeight.Normal,
    family: FontFamily = Ios.text,
    align: TextAlign = TextAlign.Start,
    maxLines: Int = Int.MAX_VALUE,
    letter: TextUnit = TextUnit.Unspecified,
    tnum: Boolean = false,
    lineHeight: TextUnit = TextUnit.Unspecified,
) {
    BasicText(
        text = text,
        modifier = modifier,
        style = TextStyle(
            color = color, fontSize = size, fontWeight = weight, fontFamily = family,
            textAlign = align, letterSpacing = letter, lineHeight = lineHeight,
            fontFeatureSettings = if (tnum) "tnum" else null,
        ),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

/** iOS-style press: no ripple, lowers opacity while pressed. */
fun Modifier.tap(enabled: Boolean = true, onClick: () -> Unit): Modifier = composed {
    val src = remember { MutableInteractionSource() }
    val pressed = src.collectIsPressedAsState()
    // The pressed state is read only in the draw phase (graphicsLayer): nothing recomposes.
    this
        .graphicsLayer { alpha = if (pressed.value) 0.5f else 1f }
        .clickable(interactionSource = src, indication = null, enabled = enabled, onClick = onClick)
}

@Composable
fun IosToggle(on: Boolean, onChange: (Boolean) -> Unit) {
    val x by animateDpAsState(if (on) 22.dp else 2.dp, spring(dampingRatio = 0.72f, stiffness = 700f), label = "tx")
    val bg by animateColorAsState(if (on) Ios.green else Color(0xFF39393D), label = "tbg")
    val src = remember { MutableInteractionSource() }
    Box(
        Modifier
            .size(51.dp, 31.dp)
            .clip(RoundedCornerShape(50))
            .background(bg)
            .clickable(src, null) { Haptics.click(); onChange(!on) },
    ) {
        Box(
            Modifier
                .offset(x = x, y = 2.dp)
                .size(27.dp)
                .shadow(3.dp, CircleShape)
                .background(Color.White, CircleShape),
        )
    }
}

@Composable
fun IosSlider(value: Float, onChange: (Float) -> Unit, modifier: Modifier = Modifier, tint: Color = Ios.blue) {
    val cbRaw by rememberUpdatedState(onChange)
    val lastStep = remember { intArrayOf((value * 20).toInt()) }
    val cb: (Float) -> Unit = { v -> val st = (v * 20).toInt(); if (st != lastStep[0]) { lastStep[0] = st; Haptics.tick() }; cbRaw(v) }
    BoxWithConstraints(modifier.height(36.dp)) {
        val w = constraints.maxWidth.toFloat()
        val thumb = with(LocalDensity.current) { 28.dp.toPx() }
        fun v(x: Float) = ((x - thumb / 2) / (w - thumb)).coerceIn(0f, 1f)
        Box(
            Modifier
                .fillMaxWidth()
                .height(36.dp)
                .pointerInput(w) { detectTapGestures { cb(v(it.x)) } }
                .pointerInput(w) { detectHorizontalDragGestures { ch, _ -> ch.consume(); cb(v(ch.position.x)) } },
        ) {
            Canvas(Modifier.fillMaxWidth().height(36.dp)) {
                val y = size.height / 2
                val h = 4.dp.toPx()
                val left = thumb / 2
                val right = size.width - thumb / 2
                val cx = left + (right - left) * value
                drawRoundRect(Color(0xFF3A3A3C), Offset(left, y - h / 2), Size(right - left, h), CornerRadius(h / 2))
                drawRoundRect(tint, Offset(left, y - h / 2), Size(cx - left, h), CornerRadius(h / 2))
            }
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .offset { IntOffset(((w - thumb) * value).roundToInt(), 0) }
                    .size(28.dp)
                    .shadow(4.dp, CircleShape)
                    .background(Color.White, CircleShape),
            )
        }
    }
}

@Composable
fun Group(modifier: Modifier = Modifier, bg: Color = Ios.card, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(bg), content = content)
}

@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier) {
    Txt(text.uppercase(), 13.sp, modifier.padding(start = 18.dp, top = 22.dp, bottom = 7.dp), color = Ios.label2, letter = 0.3.sp)
}

@Composable
fun GroupRow(
    title: String,
    subtitle: String? = null,
    divider: Boolean = true,
    titleColor: Color = Ios.label,
    onClick: (() -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Column {
        // Title on the left, control on the right. When the control does not leave the title at least ~40 % of the row
        // (narrow panes such as the split layout's clock pane), the control drops below the title instead of squeezing
        // the title to zero width (which left tall empty gaps).
        Layout(
            content = {
                Column {
                    Txt(title, 17.sp, color = titleColor)
                    if (!subtitle.isNullOrEmpty()) Txt(subtitle, 13.sp, color = Ios.label2, maxLines = 2)
                }
                Row(verticalAlignment = Alignment.CenterVertically, content = trailing)
            },
            modifier = Modifier
                .fillMaxWidth()
                .then(if (onClick != null) Modifier.tap(onClick = onClick) else Modifier)
                .heightIn(min = 54.dp)
                .padding(horizontal = 18.dp, vertical = 10.dp),
        ) { ms, c ->
            val w = c.maxWidth
            val gap = 12.dp.roundToPx()
            val tm = ms[0]; val rm = ms[1]
            val rNat = rm.maxIntrinsicWidth(Constraints.Infinity).coerceAtMost(w)
            val tNeed = minOf(tm.maxIntrinsicWidth(Constraints.Infinity), (w * 0.42f).toInt())
            if (rNat == 0 || w - rNat - gap >= tNeed) {
                val rp = rm.measure(Constraints(maxWidth = (w - tNeed - gap).coerceAtLeast(0)))
                val tp = tm.measure(Constraints(maxWidth = (w - rp.width - if (rp.width > 0) gap else 0).coerceAtLeast(0)))
                val h = maxOf(tp.height, rp.height, c.minHeight)
                layout(w, h) { tp.place(0, (h - tp.height) / 2); rp.place(w - rp.width, (h - rp.height) / 2) }
            } else {
                val tp = tm.measure(Constraints(maxWidth = w))
                val rp = rm.measure(Constraints(maxWidth = w))
                val g = 8.dp.roundToPx()
                val h = maxOf(tp.height + g + rp.height, c.minHeight)
                layout(w, h) { tp.place(0, 0); rp.place(w - rp.width, tp.height + g) }
            }
        }
        if (divider) Box(Modifier.padding(start = 18.dp).fillMaxWidth().height(0.6.dp).background(Ios.sep))
    }
}

@Composable
fun Field(
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    size: TextUnit = 17.sp,
    singleLine: Boolean = true,
    keyboard: KeyboardType = KeyboardType.Text,
    align: TextAlign = TextAlign.Start,
    onDone: (() -> Unit)? = null,
) {
    BasicTextField(
        value = value,
        onValueChange = onChange,
        modifier = modifier,
        singleLine = singleLine,
        textStyle = TextStyle(color = Ios.label, fontSize = size, fontFamily = Ios.text, textAlign = align),
        cursorBrush = SolidColor(Ios.orange),
        keyboardOptions = KeyboardOptions(keyboardType = keyboard, imeAction = if (singleLine) ImeAction.Done else ImeAction.Default),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
        decorationBox = { inner ->
            Box(contentAlignment = if (align == TextAlign.End) Alignment.CenterEnd else Alignment.CenterStart) {
                if (value.isEmpty()) Txt(placeholder, size, color = Ios.label3, align = align)
                inner()
            }
        },
    )
}

@Composable
fun Pill(
    text: String,
    modifier: Modifier = Modifier,
    bg: Color = Ios.card2,
    fg: Color = Ios.label,
    size: TextUnit = 17.sp,
    height: Dp = 44.dp,
    onClick: () -> Unit,
) {
    Box(
        modifier.height(height).clip(RoundedCornerShape(50)).background(bg).tap { Haptics.click(); onClick() }.padding(horizontal = 22.dp),
        contentAlignment = Alignment.Center,
    ) { Txt(text, size, color = fg, weight = FontWeight.SemiBold) }
}

@Composable
fun LargeTitle(text: String, modifier: Modifier = Modifier) {
    Txt(text, 34.sp, modifier, weight = FontWeight.Bold, letter = 0.2.sp)
}

@Composable
fun Stepper(value: Int, onChange: (Int) -> Unit, range: IntRange, suffix: String = "") {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Txt("$value$suffix", 17.sp, color = Ios.label2)
        Row(Modifier.clip(RoundedCornerShape(9.dp)).background(Ios.card3)) {
            Box(Modifier.size(46.dp, 32.dp).tap { if (value > range.first) { Haptics.tick(); onChange(value - 1) } }, contentAlignment = Alignment.Center) {
                Txt("−", 22.sp)
            }
            Box(Modifier.size(1.dp, 32.dp).padding(vertical = 6.dp).background(Ios.sep))
            Box(Modifier.size(46.dp, 32.dp).tap { if (value < range.last) { Haptics.tick(); onChange(value + 1) } }, contentAlignment = Alignment.Center) {
                Txt("+", 22.sp)
            }
        }
    }
}

// ---------- Iconos dibujados (estilo SF Symbols)

@Composable
fun PlusIcon(color: Color, size: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val s = this.size.width
        val st = Stroke(width = s * 0.1f, cap = StrokeCap.Round)
        drawLine(color, Offset(s * 0.5f, s * 0.15f), Offset(s * 0.5f, s * 0.85f), st.width, StrokeCap.Round)
        drawLine(color, Offset(s * 0.15f, s * 0.5f), Offset(s * 0.85f, s * 0.5f), st.width, StrokeCap.Round)
    }
}

@Composable
fun ChevronIcon(color: Color, size: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val s = this.size.width
        val p = Path().apply { moveTo(s * 0.35f, s * 0.15f); lineTo(s * 0.68f, s * 0.5f); lineTo(s * 0.35f, s * 0.85f) }
        drawPath(p, color, style = Stroke(s * 0.13f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun AlarmIcon(color: Color, size: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val s = this.size.width
        val c = Offset(s * 0.5f, s * 0.55f)
        val w = s * 0.09f
        drawCircle(color, radius = s * 0.36f, center = c, style = Stroke(w))
        drawLine(color, c, Offset(c.x, c.y - s * 0.2f), w, StrokeCap.Round)
        drawLine(color, c, Offset(c.x + s * 0.14f, c.y + s * 0.08f), w, StrokeCap.Round)
        drawArc(color, 200f, 70f, false, Offset(s * 0.02f, s * 0.02f), Size(s * 0.42f, s * 0.42f), style = Stroke(w * 1.2f, cap = StrokeCap.Round))
        drawArc(color, 270f, 70f, false, Offset(s * 0.56f, s * 0.02f), Size(s * 0.42f, s * 0.42f), style = Stroke(w * 1.2f, cap = StrokeCap.Round))
    }
}

@Composable
fun LocationIcon(color: Color, size: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val s = this.size.width
        val p = Path().apply {
            moveTo(s * 0.9f, s * 0.1f); lineTo(s * 0.1f, s * 0.45f); lineTo(s * 0.48f, s * 0.52f); lineTo(s * 0.55f, s * 0.9f); close()
        }
        drawPath(p, color)
    }
}

@Composable
fun CheckCircle(done: Boolean, color: Color, size: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val s = this.size.width
        if (done) {
            drawCircle(color, radius = s * 0.46f)
            val p = Path().apply { moveTo(s * 0.28f, s * 0.52f); lineTo(s * 0.44f, s * 0.67f); lineTo(s * 0.72f, s * 0.36f) }
            drawPath(p, Color.Black, style = Stroke(s * 0.09f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        } else {
            drawCircle(Ios.label3, radius = s * 0.44f, style = Stroke(s * 0.07f))
        }
    }
}

@Composable
fun Segmented(options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.clip(RoundedCornerShape(10.dp)).background(Ios.card3).padding(2.dp)) {
        options.forEach { (k, label) ->
            val on = k == selected
            Box(
                Modifier.weight(1f).height(36.dp).clip(RoundedCornerShape(8.dp))
                    .background(if (on) Color(0xFF636366) else Color.Transparent)
                    .tap { if (k != selected) Haptics.click(); onSelect(k) },
                contentAlignment = Alignment.Center,
            ) { Txt(label, 15.sp, weight = if (on) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1) }
        }
    }
}

@Composable
fun SecretField(value: String, onChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier, onDone: (() -> Unit)? = null) {
    BasicTextField(
        value = value,
        onValueChange = onChange,
        modifier = modifier,
        singleLine = true,
        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
        textStyle = TextStyle(color = Ios.label, fontSize = 17.sp, fontFamily = Ios.text, textAlign = TextAlign.End),
        cursorBrush = SolidColor(Ios.orange),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
        decorationBox = { inner ->
            Box(contentAlignment = Alignment.CenterEnd) {
                if (value.isEmpty()) Txt(placeholder, 17.sp, color = Ios.label3, align = TextAlign.End)
                inner()
            }
        },
    )
}

@Composable
fun SparkleIcon(color: Color, size: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val s = this.size.width
        fun star(cx: Float, cy: Float, r: Float) {
            val p = Path().apply {
                moveTo(cx, cy - r)
                quadraticTo(cx, cy, cx + r, cy)
                quadraticTo(cx, cy, cx, cy + r)
                quadraticTo(cx, cy, cx - r, cy)
                quadraticTo(cx, cy, cx, cy - r)
                close()
            }
            drawPath(p, color)
        }
        star(s * 0.42f, s * 0.56f, s * 0.38f)
        star(s * 0.80f, s * 0.20f, s * 0.17f)
    }
}

@Composable
fun MicIcon(color: Color, size: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val s = this.size.width
        val w = s * 0.09f
        drawRoundRect(color, Offset(s * 0.36f, s * 0.08f), Size(s * 0.28f, s * 0.5f), CornerRadius(s * 0.14f))
        drawArc(color, 0f, 180f, false, Offset(s * 0.22f, s * 0.22f), Size(s * 0.56f, s * 0.5f), style = Stroke(w, cap = StrokeCap.Round))
        drawLine(color, Offset(s * 0.5f, s * 0.72f), Offset(s * 0.5f, s * 0.9f), w, StrokeCap.Round)
    }
}

@Composable
fun SendIcon(color: Color, size: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val s = this.size.width
        drawCircle(color, s / 2)
        val p = Path().apply { moveTo(s * 0.5f, s * 0.25f); lineTo(s * 0.5f, s * 0.75f) }
        drawPath(p, Color.Black, style = Stroke(s * 0.1f, cap = StrokeCap.Round))
        val a = Path().apply { moveTo(s * 0.3f, s * 0.45f); lineTo(s * 0.5f, s * 0.25f); lineTo(s * 0.7f, s * 0.45f) }
        drawPath(a, Color.Black, style = Stroke(s * 0.1f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
