package app.rewake.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Mid-century clock faces drawn in code (no bitmaps): glossy/matte plastic with a fine grain,
 * soft shading and recessed dials. Used by the home screen and the always-on display.
 */
object ClockStyle {
    data class Theme(val id: String, val en: String, val es: String, val body: String, val bg: String)

    val themes = listOf(
        Theme("ios", "Modern", "Moderno", "#FFFFFF", "#000000"),
        Theme("flip", "Flip", "Lamas", "#F1EEE6", "#16130F"),
        Theme("flipnoir", "Flip black", "Lamas negro", "#0E0E0E", "#000000"),
        Theme("flipbare", "Flip cards", "Solo lamas", "#F3F0E8", "#000000"),
        Theme("cream", "Cream", "Crema", "#EFE7D6", "#16130F"),
        Theme("donut", "Donut", "Donut", "#E0663A", "#16130F"),
    )

    /** Body colours (name, hex). */
    val bodies = listOf(
        "#EFE7D6", "#F4F2EC", "#0E0E0E", "#E0663A", "#D9A441", "#C83A2E", "#7E8B5A", "#2F6B68", "#9DBBD0", "#4A3428", "#1E1E1E",
    )

    /** Screen backgrounds: dark ones for the bedroom first, then "wall" tones. */
    val backgrounds = listOf(
        "#000000", "#16130F", "#1C2421", "#1A2230", "#2A1F1A", "#E8E1D4", "#D9C3A5", "#C8D3CF",
    )

    fun theme(id: String) = themes.firstOrNull { it.id == id } ?: themes[0]

    /** Width/height of the drawn face (for the clock-only zoom); 0 = text clock. */
    fun aspect(id: String) = when (id) { "flip", "flipnoir" -> 1.9f; "flipbare" -> 1.79f; "cream" -> 1.04f; "donut" -> 1f; else -> 0f }
    fun color(hex: String): Color = Color(android.graphics.Color.parseColor(hex))
    fun body(s: app.rewake.Settings) = color(s.clockBody.ifBlank { theme(s.clockTheme).body })
    fun bg(s: app.rewake.Settings) = color(s.clockBg.ifBlank { theme(s.clockTheme).bg })

    /** Text colour that reads on [bg]. */
    fun ink(bg: Color) = if (bg.luminance() > 0.45f) Color(0xFF2A2522) else Color(0xFFF2EEE6)
    fun ink2(bg: Color) = ink(bg).copy(alpha = 0.62f)
}

private fun Color.lighten(f: Float) = lerp(this, Color.White, f)
private fun Color.darken(f: Float) = lerp(this, Color.Black, f)

/** Tiny tileable grain: gives the plastic a matte, slightly speckled finish. */
private val grain: ImageBitmap by lazy {
    val n = 96
    val bmp = android.graphics.Bitmap.createBitmap(n, n, android.graphics.Bitmap.Config.ARGB_8888)
    val r = java.util.Random(7)
    for (y in 0 until n) for (x in 0 until n) {
        val v = 110 + r.nextInt(36)
        bmp.setPixel(x, y, android.graphics.Color.argb(255, v, v, v))
    }
    bmp.asImageBitmap()
}

private fun DrawScope.grainOver(path: Path, alpha: Float = 0.10f) = clipPath(path) {
    drawRect(ShaderBrush(ImageShader(grain, TileMode.Repeated, TileMode.Repeated)), alpha = alpha, blendMode = BlendMode.Overlay)
}

/** Inner shadow of a recess lit from the top-left: offset strokes clipped to the shape. */
private fun DrawScope.innerShadow(path: Path, shift: Float, strength: Float = 0.22f) = clipPath(path) {
    // many thin, faint layers = a smooth gradient without visible bands
    val n = 16
    for (i in 1..n) {
        val k = i / n.toFloat()
        translate(shift * k, shift * k) {
            drawPath(path, Color.Black.copy(alpha = strength * (1f - k) * 0.22f), style = Stroke(shift * 1.6f * k + 1f))
        }
    }
}

private fun roundRectPath(l: Float, t: Float, r: Float, b: Float, rad: Float) =
    Path().apply { addRoundRect(RoundRect(Rect(l, t, r, b), CornerRadius(rad))) }

private fun circlePath(c: Offset, rad: Float) = Path().apply { addOval(Rect(c, rad)) }

private fun DrawScope.softShadow(path: Path, dx: Float, dy: Float, alpha: Float) {
    for (i in 6 downTo 1) {
        val k = i / 6f
        translate(dx * k, dy * k) { drawPath(path, Color.Black.copy(alpha = alpha / 6f)) }
    }
}

// =============================================================================================== API

/**
 * Draws the clock face [theme] for [hour]:[minute], as large as fits in [modifier]'s bounds.
 * [animate] = flip cards turn when the minute changes (off in previews).
 */
@Composable
fun ThemedClock(theme: String, body: Color, hour: Int, minute: Int, use24h: Boolean, modifier: Modifier = Modifier, animate: Boolean = true) {
    when (theme) {
        "flip", "flipnoir" -> FlipClock(body, hour, minute, use24h, modifier, animate)
        "flipbare" -> BareFlipClock(body, hour, minute, use24h, modifier, animate)
        "cream" -> CreamClock(body, hour, minute, modifier)
        "donut" -> DonutClock(body, hour, minute, modifier)
        else -> Unit
    }
}

// =============================================================================================== flip

@Composable
private fun FlipClock(body: Color, hour: Int, minute: Int, use24h: Boolean, modifier: Modifier, animate: Boolean) {
    // Only the face: the case is the real, physical one around the tablet. [body] is the face colour;
    // a light face gets black flaps with white numerals, a dark face the reverse.
    val darkFace = body.luminance() < 0.4f
    val flap = if (darkFace) FlapColors(Color(0xFFF3F0E8), Color(0xFFE2DED4), Color(0xFF121212)) else FlapColors(Color(0xFF242424), Color(0xFF0E0E0E), Color(0xFFF1EEE6))
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val ratio = 1.9f
        val w: Dp = min(maxWidth.value, maxHeight.value * ratio).dp
        val h: Dp = w / ratio
        val h12 = if (use24h) hour else (hour % 12).let { if (it == 0) 12 else it }
        val tm = rememberTextMeasurer()
        Box(Modifier.size(w, h)) {
            Canvas(Modifier.fillMaxSize()) {
                val W = size.width; val H = size.height
                val face = roundRectPath(0f, 0f, W, H, H * 0.16f)
                drawPath(face, Brush.verticalGradient(if (darkFace) listOf(body.lighten(0.10f), body, body.darken(0.25f))
                    else listOf(body.lighten(0.5f), body, body.darken(0.12f))))
                grainOver(face, if (darkFace) 0.07f else 0.05f)
                innerShadow(face, W * 0.012f, if (darkFace) 0.5f else 0.25f)
                // name plate, sized to its text
                val st = TextStyle(color = if (darkFace) Color(0xFF151515) else Color(0xFFE8E4DA), fontSize = (H * 0.034f).toSp(),
                    fontWeight = FontWeight.Bold, fontFamily = Ios.text, letterSpacing = (H * 0.005f).toSp())
                val l = tm.measure("REWAKE", st)
                val padX = H * 0.022f; val padY = H * 0.010f
                val tagW = l.size.width + padX * 2; val tagH = l.size.height + padY * 2
                val tx = W * 0.905f - tagW / 2; val ty = H * 0.5f - tagH / 2 + H * 0.06f
                drawRoundRect(if (darkFace) Color(0xFFEDEAE2) else Color(0xFF1A1A1A), Offset(tx, ty), Size(tagW, tagH), CornerRadius(tagH * 0.18f))
                drawText(l, topLeft = Offset(tx + padX, ty + padY))
            }
            val hoursW = w * 0.36f; val hoursH = h * 0.72f
            val minW = w * 0.30f; val minH = h * 0.60f
            FlipCard("$h12", hoursW, hoursH, animate, flap, Modifier.offset(w * 0.07f, (h - hoursH) / 2))
            FlipCard("%02d".format(minute), minW, minH, animate, flap, Modifier.offset(w * 0.50f, (h - minH) / 2 + h * 0.02f))
            // glass reflection
            Canvas(Modifier.fillMaxSize()) {
                val W = size.width; val H = size.height
                clipPath(roundRectPath(0f, 0f, W, H, H * 0.16f)) {
                    drawRect(Brush.linearGradient(0f to Color.White.copy(alpha = 0.14f), 0.32f to Color.Transparent, start = Offset(0f, 0f), end = Offset(W * 0.5f, H)))
                    drawLine(Color.White.copy(alpha = if (darkFace) 0.22f else 0.45f), Offset(H * 0.2f, H * 0.04f), Offset(W - H * 0.2f, H * 0.04f), W * 0.004f, StrokeCap.Round)
                }
            }
        }
    }
}

/** Just the two flip cards on the screen background: no face, no case. [body] = card colour. */
@Composable
private fun BareFlipClock(body: Color, hour: Int, minute: Int, use24h: Boolean, modifier: Modifier, animate: Boolean) {
    val ink = if (body.luminance() > 0.4f) Color(0xFF111111) else Color(0xFFF3F0E8)
    val flap = FlapColors(body.lighten(0.25f), body.darken(0.07f), ink)
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val ratio = 1.79f
        val w: Dp = min(maxWidth.value, maxHeight.value * ratio).dp
        val cardW = w / 2.06f
        val cardH = cardW * 1.15f
        val h12 = if (use24h) hour else (hour % 12).let { if (it == 0) 12 else it }
        Box(Modifier.size(w, cardH)) {
            FlipCard("$h12", cardW, cardH, animate, flap, Modifier)
            FlipCard("%02d".format(minute), cardW, cardH, animate, flap, Modifier.offset(w - cardW))
        }
    }
}

private data class FlapColors(val top: Color, val bottom: Color, val ink: Color)

/** One split-flap card; the top flap falls when [value] changes. */
@Composable
private fun FlipCard(value: String, w: Dp, h: Dp, animate: Boolean, colors: FlapColors, modifier: Modifier) {
    var shown by remember { mutableStateOf(value) }
    var prev by remember { mutableStateOf(value) }
    val p = remember { Animatable(1f) }
    LaunchedEffect(value) {
        if (value != shown) {
            prev = shown; shown = value
            if (animate) { p.snapTo(0f); p.animateTo(1f, tween(720, easing = FastOutSlowInEasing)) } else p.snapTo(1f)
        }
    }
    val t = p.value
    Box(modifier.size(w, h)) {
        CardHalf(shown, w, h, top = true, colors)
        CardHalf(if (t < 0.5f) prev else shown, w, h, top = false, colors)
        if (t < 0.5f) CardHalf(prev, w, h, top = true, colors, Modifier.graphicsLayer {
            transformOrigin = TransformOrigin(0.5f, 1f); rotationX = -180f * t; cameraDistance = 14f * density
        })
        else if (t < 1f) CardHalf(shown, w, h, top = false, colors, Modifier.graphicsLayer {
            transformOrigin = TransformOrigin(0.5f, 0f); rotationX = 180f * (1f - t); cameraDistance = 14f * density
        })
        // split line + hinge shadow
        Canvas(Modifier.fillMaxSize()) {
            val y = size.height / 2
            drawLine(Color.Black, Offset(0f, y), Offset(size.width, y), size.height * 0.018f)
            drawLine(Color.White.copy(alpha = 0.07f), Offset(0f, y + size.height * 0.014f), Offset(size.width, y + size.height * 0.014f), size.height * 0.006f)
        }
    }
}

@Composable
private fun CardHalf(text: String, w: Dp, h: Dp, top: Boolean, colors: FlapColors, modifier: Modifier = Modifier) {
    val tm = rememberTextMeasurer()
    // two condensed digits must fit the card's width as well as its height
    val fs = with(LocalDensity.current) { minOf(h * 0.80f, w * 0.84f).toSp() }
    Box(modifier.offset(y = if (top) 0.dp else h / 2).size(w, h / 2).clipToBounds()) {
        Canvas(Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).size(w, h).offset(y = if (top) 0.dp else -h / 2)) {
            val W = size.width; val H = size.height
            val r = W * 0.05f
            drawRoundRect(Brush.verticalGradient(listOf(colors.top, colors.bottom, colors.bottom.darken(0.06f), colors.top.darken(0.04f))), cornerRadius = CornerRadius(r))
            // the stacked flaps' edges
            for (i in 1..3) drawLine(Color.Black.copy(alpha = if (colors.top.luminance() > 0.5f) 0.10f else 0.35f), Offset(W * i / 4f, 0f), Offset(W * i / 4f, H), W * 0.006f)
            val st = TextStyle(color = colors.ink, fontSize = fs, fontWeight = FontWeight.Bold, fontFamily = Ios.text, letterSpacing = (-0.02f * fs.value).let { androidx.compose.ui.unit.TextUnit(it, androidx.compose.ui.unit.TextUnitType.Sp) })
            val l = tm.measure(text, st)
            // condensed, like printed flap numerals
            val sx = 0.78f
            withTransform({ scale(sx, 1f, Offset(W / 2, H / 2)) }) {
                drawText(l, topLeft = Offset((W - l.size.width) / 2f, (H - l.size.height) / 2f))
            }
            drawRoundRect(Color.White.copy(alpha = 0.05f), style = Stroke(W * 0.008f), cornerRadius = CornerRadius(r))
        }
    }
}

// =============================================================================================== cream

@Composable
private fun CreamClock(body: Color, hour: Int, minute: Int, modifier: Modifier) {
    val accent = if (body.luminance() > 0.5f) Color(0xFFD23A2C) else Color(0xFFF1E9DA)
    Canvas(modifier) {
        val S = min(size.width, size.height / 0.96f)
        val ox = (size.width - S) / 2f
        val oy = (size.height - S * 0.96f) / 2f
        translate(ox, oy) {
            val bw = S; val bh = S * 0.96f
            drawCreamBody(body, S)
            // hands
            val c = Offset(bw / 2, bh / 2)
            val ha = ((hour % 12) + minute / 60f) * 30f
            val ma = minute * 6f
            fun hand(angle: Float, len: Float, width: Float) {
                val a = Math.toRadians((angle - 90f).toDouble())
                val end = c + Offset((cos(a) * len).toFloat(), (sin(a) * len).toFloat())
                val tail = c - Offset((cos(a) * len * 0.12f).toFloat(), (sin(a) * len * 0.12f).toFloat())
                drawLine(Color.Black.copy(alpha = 0.18f), tail + Offset(S * 0.012f, S * 0.02f), end + Offset(S * 0.012f, S * 0.02f), width, StrokeCap.Round)
                drawLine(accent, tail, end, width, StrokeCap.Round)
            }
            hand(ha, S * 0.20f, S * 0.026f)
            hand(ma, S * 0.31f, S * 0.019f)
            drawCircle(Color(0xFF1B1B1B), S * 0.028f, c)
            drawCircle(accent.darken(0.2f), S * 0.010f, c)
        }
    }
}

/** The cream clock's soft-lit squircle shell and recessed dial, at the origin, [S] wide. */
private fun DrawScope.drawCreamBody(body: Color, S: Float) {
    val bw = S; val bh = S * 0.96f
    val rad = S * 0.30f
    val shell = roundRectPath(0f, 0f, bw, bh, rad)
    softShadow(shell, S * 0.035f, S * 0.05f, 0.35f)
    drawPath(shell, Brush.radialGradient(listOf(body.lighten(0.22f), body, body.darken(0.16f)), center = Offset(bw * 0.3f, bh * 0.25f), radius = S * 1.05f))
    grainOver(shell, 0.09f)
    drawPath(shell, body.darken(0.2f).copy(alpha = 0.6f), style = Stroke(S * 0.004f))
    val inset = S * 0.11f
    val dial = roundRectPath(inset, inset, bw - inset, bh - inset, rad * 0.62f)
    drawPath(dial, Brush.linearGradient(listOf(body.darken(0.05f), body.lighten(0.05f)), start = Offset(inset, inset), end = Offset(bw - inset, bh - inset)))
    grainOver(dial, 0.06f)
    innerShadow(dial, S * 0.028f, 0.30f)
    clipPath(dial) { translate(-S * 0.01f, -S * 0.01f) { drawPath(dial, Color.White.copy(alpha = 0.25f), style = Stroke(S * 0.012f)) } }
}

// =============================================================================================== donut

@Composable
private fun DonutClock(body: Color, hour: Int, minute: Int, modifier: Modifier) {
    val tm = rememberTextMeasurer()
    val dialColor = if (body.luminance() > 0.7f) Color(0xFF2A2522) else Color(0xFFF4EDE0)
    val ink = if (body.luminance() > 0.7f) Color(0xFFF4EDE0) else body.darken(0.08f)
    Canvas(modifier) {
        val S = min(size.width, size.height)
        val c = Offset(size.width / 2, size.height / 2)
        val R = S * 0.47f; val r = R * 0.58f
        drawDonutBody(body, dialColor, c, S)
        // numerals 12/3/6/9 and hour dots
        val st = TextStyle(color = ink, fontSize = (S * 0.075f).toSp(), fontWeight = FontWeight.SemiBold, fontFamily = Ios.text)
        for (i in 0 until 12) {
            val a = Math.toRadians((i * 30 - 90).toDouble())
            val p = c + Offset((cos(a) * r * 0.80f).toFloat(), (sin(a) * r * 0.80f).toFloat())
            if (i % 3 == 0) {
                val l = tm.measure(if (i == 0) "12" else "${i}", st)
                drawText(l, topLeft = p - Offset(l.size.width / 2f, l.size.height / 2f))
            } else drawCircle(ink, S * 0.008f, p)
        }
        // hands made of beads
        fun beads(angle: Float, len: Float, n: Int, rad: Float) {
            val a = Math.toRadians((angle - 90f).toDouble())
            for (k in 1..n) {
                val d = len * k / n
                val p = c + Offset((cos(a) * d).toFloat(), (sin(a) * d).toFloat())
                drawCircle(Color.Black.copy(alpha = 0.18f), rad, p + Offset(rad * 0.35f, rad * 0.5f))
                drawCircle(Brush.radialGradient(listOf(body.lighten(0.25f), body, body.darken(0.25f)), center = p - Offset(rad * 0.4f, rad * 0.4f), radius = rad * 1.6f), rad, p)
            }
        }
        beads(((hour % 12) + minute / 60f) * 30f, r * 0.46f, 3, S * 0.019f)
        beads(minute * 6f, r * 0.70f, 5, S * 0.016f)
        drawCircle(body.darken(0.15f), S * 0.026f, c)
    }
}

/** The donut's shaded torus and recessed dial centred at [c] ([S] = diameter box). */
private fun DrawScope.drawDonutBody(body: Color, dialColor: Color, c: Offset, S: Float) {
    val R = S * 0.47f; val r = R * 0.58f
    softShadow(circlePath(c, R), S * 0.06f, S * 0.04f, 0.45f)
    val mid = (R + r) / 2f
    val tube = Brush.radialGradient(
        (r / R) to body.darken(0.42f),
        ((r + (R - r) * 0.22f) / R) to body.darken(0.05f),
        ((r + (R - r) * 0.52f) / R) to body.lighten(0.14f),
        ((r + (R - r) * 0.80f) / R) to body,
        1f to body.darken(0.35f),
        center = c, radius = R,
    )
    drawCircle(tube, mid, c, style = Stroke(R - r))
    drawCircle(Brush.linearGradient(0f to Color.White.copy(alpha = 0.22f), 0.5f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.25f),
        start = c - Offset(R, R), end = c + Offset(R, R)), mid, c, style = Stroke(R - r))
    val ring = Path().apply { addOval(Rect(c, R)); addOval(Rect(c, r)); fillType = androidx.compose.ui.graphics.PathFillType.EvenOdd }
    grainOver(ring, 0.10f)
    drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.28f), Color.Transparent), center = c + Offset(-mid * 0.62f, -mid * 0.62f), radius = (R - r) * 0.55f),
        (R - r) * 0.55f, c + Offset(-mid * 0.62f, -mid * 0.62f))
    val dial = circlePath(c, r * 0.99f)
    drawPath(dial, Brush.linearGradient(listOf(dialColor.darken(0.06f), dialColor), start = c - Offset(r, r), end = c + Offset(r, r)))
    grainOver(dial, 0.05f)
    innerShadow(dial, S * 0.03f, 0.38f)
}

// =============================================================================================== dates

/**
 * The date in the style of the chosen clock face (split layout, clock-only mode and AOD):
 * flip cards (weekday · day · month), a small cream clock body or donut with the day in its dial,
 * or iOS-style text.
 */
@Composable
fun ThemedDate(theme: String, body: Color, date: java.time.LocalDate, modifier: Modifier, animate: Boolean = true, ink: Color = Ios.label) {
    val loc = app.rewake.I18n.locale
    val wd = date.format(java.time.format.DateTimeFormatter.ofPattern("EEE", loc)).replace(".", "").uppercase(loc)
    val mon = date.format(java.time.format.DateTimeFormatter.ofPattern("MMM", loc)).replace(".", "").uppercase(loc)
    val day = date.dayOfMonth.toString()
    when (theme) {
        "flip", "flipnoir", "flipbare" -> FlipDate(theme, body, wd, day, mon, modifier, animate)
        "cream" -> CreamDate(body, wd, day, mon, modifier)
        "donut" -> DonutDate(body, wd, day, mon, modifier)
        else -> BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
            val u = min(maxWidth.value, maxHeight.value * 0.75f)
            val d = LocalDensity.current
            androidx.compose.foundation.layout.Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Txt(date.format(java.time.format.DateTimeFormatter.ofPattern("EEEE", loc)).replaceFirstChar { it.titlecase(loc) },
                    with(d) { (u * 0.13f).dp.toSp() }, color = Ios.red, weight = FontWeight.SemiBold)
                Txt(day, with(d) { (u * 0.62f).dp.toSp() }, color = ink, family = Ios.display, weight = FontWeight.Light, tnum = true,
                    lineHeight = with(d) { (u * 0.66f).dp.toSp() })
                Txt(date.format(java.time.format.DateTimeFormatter.ofPattern("LLLL", loc)).replaceFirstChar { it.titlecase(loc) },
                    with(d) { (u * 0.12f).dp.toSp() }, color = ink.copy(alpha = 0.62f), weight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun FlipDate(theme: String, body: Color, wd: String, day: String, mon: String, modifier: Modifier, animate: Boolean) {
    val bare = theme == "flipbare"
    val flap = if (bare) FlapColors(body.lighten(0.25f), body.darken(0.07f), if (body.luminance() > 0.4f) Color(0xFF111111) else Color(0xFFF3F0E8))
        else if (body.luminance() < 0.4f) FlapColors(Color(0xFFF3F0E8), Color(0xFFE2DED4), Color(0xFF121212))
        else FlapColors(Color(0xFF242424), Color(0xFF0E0E0E), Color(0xFFF1EEE6))
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        // weekday and month cards are short, the day card square-ish; the whole stack is about 2× as tall as wide
        val cw: Dp = min(maxWidth.value * (if (bare) 0.86f else 0.74f), maxHeight.value * (if (bare) 0.5f else 0.44f)).dp
        val small = cw * 0.42f; val big = cw * 0.98f; val gap = cw * 0.06f
        val pad = if (bare) 0.dp else cw * 0.09f
        Box(contentAlignment = Alignment.Center) {
            if (!bare) Canvas(Modifier.size(cw + pad * 2, small * 2 + big + gap * 2 + pad * 2)) {
                val face = roundRectPath(0f, 0f, size.width, size.height, size.width * 0.12f)
                val dark = body.luminance() < 0.4f
                drawPath(face, Brush.verticalGradient(if (dark) listOf(body.lighten(0.10f), body, body.darken(0.25f)) else listOf(body.lighten(0.5f), body, body.darken(0.12f))))
                grainOver(face, if (dark) 0.07f else 0.05f)
                innerShadow(face, size.width * 0.02f, if (dark) 0.5f else 0.25f)
            }
            androidx.compose.foundation.layout.Column(Modifier.padding(pad), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(gap)) {
                FlipCard(wd, cw, small, animate, flap, Modifier)
                FlipCard(day, cw, big, animate, flap, Modifier)
                FlipCard(mon, cw, small, animate, flap, Modifier)
            }
        }
    }
}

@Composable
private fun CreamDate(body: Color, wd: String, day: String, mon: String, modifier: Modifier) {
    val accent = if (body.luminance() > 0.5f) Color(0xFFD23A2C) else Color(0xFFF1E9DA)
    val ink = if (body.luminance() > 0.5f) Color(0xFF3A332D) else Color(0xFFF1E9DA)
    val tm = rememberTextMeasurer()
    Canvas(modifier) {
        val S = min(size.width * 0.92f, size.height / 0.96f * 0.92f)
        val ox = (size.width - S) / 2f
        val oy = (size.height - S * 0.96f) / 2f
        translate(ox, oy) {
            drawCreamBody(body, S)
            val cx = S / 2; val cy = S * 0.48f
            fun t(s: String, size: Float, color: Color, y: Float, w: FontWeight) {
                val l = tm.measure(s, TextStyle(color = color, fontSize = size.toSp(), fontWeight = w, fontFamily = Ios.text, letterSpacing = (size * 0.04f).toSp()))
                drawText(l, topLeft = Offset(cx - l.size.width / 2f, y - l.size.height / 2f))
            }
            t(wd, S * 0.075f, ink.copy(alpha = 0.7f), cy - S * 0.21f, FontWeight.Bold)
            t(day, S * 0.30f, accent, cy + S * 0.01f, FontWeight.SemiBold)
            t(mon, S * 0.075f, ink.copy(alpha = 0.7f), cy + S * 0.22f, FontWeight.Bold)
        }
    }
}

@Composable
private fun DonutDate(body: Color, wd: String, day: String, mon: String, modifier: Modifier) {
    val tm = rememberTextMeasurer()
    val dialColor = if (body.luminance() > 0.7f) Color(0xFF2A2522) else Color(0xFFF4EDE0)
    val ink = if (body.luminance() > 0.7f) Color(0xFFF4EDE0) else body.darken(0.08f)
    Canvas(modifier) {
        val S = min(size.width, size.height) * 0.95f
        val c = Offset(size.width / 2, size.height / 2)
        drawDonutBody(body, dialColor, c, S)
        val r = S * 0.47f * 0.58f
        fun t(s: String, sz: Float, color: Color, y: Float, w: FontWeight) {
            val l = tm.measure(s, TextStyle(color = color, fontSize = sz.toSp(), fontWeight = w, fontFamily = Ios.text, letterSpacing = (sz * 0.04f).toSp()))
            drawText(l, topLeft = Offset(c.x - l.size.width / 2f, y - l.size.height / 2f))
        }
        t(wd, r * 0.26f, ink.copy(alpha = 0.75f), c.y - r * 0.52f, FontWeight.Bold)
        t(day, r * 0.85f, ink, c.y + r * 0.02f, FontWeight.SemiBold)
        t(mon, r * 0.26f, ink.copy(alpha = 0.75f), c.y + r * 0.55f, FontWeight.Bold)
    }
}

/** Small static preview for the settings picker. */
@Composable
fun ThemePreview(theme: String, body: Color, modifier: Modifier) {
    if (theme == "ios") {
        Box(modifier, contentAlignment = Alignment.Center) { Txt("10:09", androidx.compose.ui.unit.TextUnit(30f, androidx.compose.ui.unit.TextUnitType.Sp), family = Ios.display, weight = FontWeight.SemiBold) }
    } else ThemedClock(theme, body, 10, 9, true, modifier, animate = false)
}

@Suppress("unused")
private fun DrawScope.rotated(deg: Float, block: DrawScope.() -> Unit) = rotate(deg) { block() }
