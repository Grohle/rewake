package app.rewake.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

/** iOS Settings-style icon: a white glyph on a coloured rounded square. */
@Composable
fun SettingsIcon(kind: String, bg: Color, size: Dp = 30.dp) {
    Box(Modifier.size(size).clip(RoundedCornerShape(size * 0.23f)).background(bg), contentAlignment = Alignment.Center) {
        when (kind) {
            "alarm" -> AlarmIcon(Color.White, size * 0.62f)
            "wave" -> Waveform(Color.White, size * 0.58f)
            else -> Glyph(kind, size * 0.64f)
        }
    }
}

@Composable
private fun Glyph(kind: String, size: Dp) = Canvas(Modifier.size(size)) {
    val w = this.size.width
    val c = Color.White
    val sw = w * 0.10f
    val st = Stroke(sw, cap = StrokeCap.Round)
    when (kind) {
        "battery" -> {
            drawRoundRect(c, Offset(w * 0.04f, w * 0.28f), Size(w * 0.80f, w * 0.44f), CornerRadius(w * 0.10f), style = Stroke(sw * 0.8f))
            drawRoundRect(c, Offset(w * 0.86f, w * 0.40f), Size(w * 0.10f, w * 0.20f), CornerRadius(w * 0.04f))
            drawRoundRect(c, Offset(w * 0.13f, w * 0.37f), Size(w * 0.44f, w * 0.26f), CornerRadius(w * 0.04f))
        }
        "sun" -> {
            drawCircle(c, w * 0.20f, Offset(w / 2, w / 2))
            for (i in 0 until 8) {
                val a = i * Math.PI / 4
                drawLine(c, Offset(w / 2 + (w * 0.32f * cos(a)).toFloat(), w / 2 + (w * 0.32f * sin(a)).toFloat()),
                    Offset(w / 2 + (w * 0.46f * cos(a)).toFloat(), w / 2 + (w * 0.46f * sin(a)).toFloat()), sw * 0.9f, StrokeCap.Round)
            }
        }
        "clock" -> {
            drawCircle(c, w * 0.42f, Offset(w / 2, w / 2), style = Stroke(sw * 0.9f))
            drawLine(c, Offset(w / 2, w / 2), Offset(w / 2, w * 0.22f), sw * 0.9f, StrokeCap.Round)
            drawLine(c, Offset(w / 2, w / 2), Offset(w * 0.70f, w * 0.58f), sw * 0.9f, StrokeCap.Round)
        }
        "grid" -> {
            val g = w * 0.40f; val o = w * 0.06f
            for (r in 0..1) for (k in 0..1) drawRoundRect(c, Offset(o + k * (g + w * 0.08f), o + r * (g + w * 0.08f)), Size(g, g), CornerRadius(w * 0.09f))
        }
        "cal" -> {
            drawRoundRect(c, Offset(w * 0.08f, w * 0.16f), Size(w * 0.84f, w * 0.76f), CornerRadius(w * 0.14f), style = Stroke(sw * 0.85f))
            drawRect(c, Offset(w * 0.08f, w * 0.16f), Size(w * 0.84f, w * 0.20f))
            drawLine(c, Offset(w * 0.32f, w * 0.06f), Offset(w * 0.32f, w * 0.24f), sw * 0.85f, StrokeCap.Round)
            drawLine(c, Offset(w * 0.68f, w * 0.06f), Offset(w * 0.68f, w * 0.24f), sw * 0.85f, StrokeCap.Round)
            for (r in 0..1) for (k in 0..2) drawCircle(c, w * 0.055f, Offset(w * (0.30f + k * 0.20f), w * (0.56f + r * 0.18f)))
        }
        "cloud" -> {
            drawCircle(c, w * 0.20f, Offset(w * 0.33f, w * 0.58f))
            drawCircle(c, w * 0.26f, Offset(w * 0.55f, w * 0.46f))
            drawCircle(c, w * 0.17f, Offset(w * 0.76f, w * 0.60f))
            drawRoundRect(c, Offset(w * 0.14f, w * 0.58f), Size(w * 0.78f, w * 0.20f), CornerRadius(w * 0.10f))
        }
        "remote" -> {
            drawCircle(c, w * 0.09f, Offset(w / 2, w * 0.72f))
            val p = Path()
            for ((r, sweep) in listOf(0.30f to 100f, 0.52f to 100f)) {
                p.reset()
                p.arcTo(androidx.compose.ui.geometry.Rect(Offset(w / 2, w * 0.72f), w * r), 270f - sweep / 2, sweep, true)
                drawPath(p, c, style = st)
            }
        }
        else -> { // gear
            val ctr = Offset(w / 2, w / 2)
            for (i in 0 until 8) {
                val a = i * Math.PI / 4
                drawLine(c, Offset(w / 2 + (w * 0.30f * cos(a)).toFloat(), w / 2 + (w * 0.30f * sin(a)).toFloat()),
                    Offset(w / 2 + (w * 0.46f * cos(a)).toFloat(), w / 2 + (w * 0.46f * sin(a)).toFloat()), sw * 1.5f, StrokeCap.Round)
            }
            drawCircle(c, w * 0.32f, ctr, style = Stroke(sw * 1.1f))
            drawCircle(c, w * 0.11f, ctr, style = Stroke(sw * 0.9f))
        }
    }
}
