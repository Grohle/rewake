package app.rewake.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Dp
import app.rewake.Wmo
import kotlin.math.cos
import kotlin.math.sin

private val SunYellow = Color(0xFFFFD60A)
private val MoonWhite = Color(0xFFF2F2F7)
private val CloudWhite = Color(0xFFF2F2F7)
private val CloudGray = Color(0xFFAEAEB2)
private val RainBlue = Color(0xFF40A8FF)

/** Hand-drawn multicolor weather icons in the style of SF Symbols. */
@Composable
fun WeatherIcon(code: Int, isDay: Boolean, size: Dp, modifier: Modifier = Modifier) {
    val kind = Wmo.kind(code)
    Canvas(modifier.size(size)) {
        val s = this.size.width
        when (kind) {
            Wmo.Kind.CLEAR -> if (isDay) sun(Offset(s / 2, s / 2), s * 0.24f) else moon(Offset(s / 2, s / 2), s * 0.32f)
            Wmo.Kind.PARTLY -> {
                if (isDay) sun(Offset(s * 0.36f, s * 0.36f), s * 0.17f) else moon(Offset(s * 0.36f, s * 0.34f), s * 0.22f)
                cloud(s * 0.18f, s * 0.42f, s * 0.78f, s * 0.42f, CloudWhite)
            }
            Wmo.Kind.CLOUDY -> {
                cloud(s * 0.30f, s * 0.22f, s * 0.62f, s * 0.36f, CloudGray)
                cloud(s * 0.08f, s * 0.36f, s * 0.80f, s * 0.44f, CloudWhite)
            }
            Wmo.Kind.FOG -> {
                cloud(s * 0.12f, s * 0.14f, s * 0.76f, s * 0.40f, CloudWhite)
                for (i in 0..2) {
                    val y = s * (0.66f + i * 0.11f)
                    drawLine(CloudGray, Offset(s * (0.12f + i * 0.06f), y), Offset(s * (0.88f - i * 0.04f), y), s * 0.06f, StrokeCap.Round)
                }
            }
            Wmo.Kind.DRIZZLE, Wmo.Kind.RAIN -> {
                cloud(s * 0.1f, s * 0.1f, s * 0.8f, s * 0.44f, CloudWhite)
                val n = if (kind == Wmo.Kind.RAIN) 3 else 3
                for (i in 0 until n) {
                    val x = s * (0.3f + i * 0.2f)
                    if (kind == Wmo.Kind.RAIN) drawLine(RainBlue, Offset(x, s * 0.64f), Offset(x - s * 0.08f, s * 0.86f), s * 0.07f, StrokeCap.Round)
                    else drawCircle(RainBlue, s * 0.04f, Offset(x - s * 0.03f, s * 0.72f + (i % 2) * s * 0.1f))
                }
            }
            Wmo.Kind.SNOW -> {
                cloud(s * 0.1f, s * 0.1f, s * 0.8f, s * 0.44f, CloudWhite)
                for (i in 0 until 3) drawCircle(Color.White, s * 0.045f, Offset(s * (0.3f + i * 0.2f), s * (0.7f + (i % 2) * 0.12f)))
            }
            Wmo.Kind.STORM -> {
                cloud(s * 0.1f, s * 0.08f, s * 0.8f, s * 0.44f, CloudGray)
                val p = Path().apply {
                    moveTo(s * 0.55f, s * 0.5f); lineTo(s * 0.38f, s * 0.74f); lineTo(s * 0.5f, s * 0.74f)
                    lineTo(s * 0.42f, s * 0.96f); lineTo(s * 0.66f, s * 0.66f); lineTo(s * 0.53f, s * 0.66f); lineTo(s * 0.62f, s * 0.5f); close()
                }
                drawPath(p, SunYellow)
            }
        }
    }
}

private fun DrawScope.sun(c: Offset, r: Float) {
    for (i in 0 until 8) {
        val a = Math.toRadians(i * 45.0)
        val ca = cos(a).toFloat()
        val sa = sin(a).toFloat()
        drawLine(SunYellow, Offset(c.x + ca * r * 1.4f, c.y + sa * r * 1.4f), Offset(c.x + ca * r * 1.85f, c.y + sa * r * 1.85f), r * 0.28f, StrokeCap.Round)
    }
    drawCircle(SunYellow, r, c)
}

private fun DrawScope.moon(c: Offset, r: Float) {
    val a = Path().apply { addOval(androidx.compose.ui.geometry.Rect(c, r)) }
    val b = Path().apply { addOval(androidx.compose.ui.geometry.Rect(Offset(c.x + r * 0.55f, c.y - r * 0.38f), r * 0.86f)) }
    val m = Path().apply { op(a, b, PathOperation.Difference) }
    drawPath(m, MoonWhite)
}

/** Cloud: rounded base + three circles. (x,y) top-left corner, w,h size. */
private fun DrawScope.cloud(x: Float, y: Float, w: Float, h: Float, color: Color) {
    val baseH = h * 0.52f
    drawRoundRect(color, Offset(x, y + h - baseH), Size(w, baseH), CornerRadius(baseH / 2))
    drawCircle(color, h * 0.30f, Offset(x + w * 0.30f, y + h * 0.58f))
    drawCircle(color, h * 0.42f, Offset(x + w * 0.56f, y + h * 0.46f))
    drawCircle(color, h * 0.26f, Offset(x + w * 0.78f, y + h * 0.66f))
}

fun weatherBrush(code: Int, isDay: Boolean): Brush {
    val (a, b) = when (Wmo.kind(code)) {
        Wmo.Kind.CLEAR -> if (isDay) 0xFF2C7BD9 to 0xFF6AB2F2 else 0xFF0B1433 to 0xFF2A3A6B
        Wmo.Kind.PARTLY -> if (isDay) 0xFF3E7CC0 to 0xFF86B3DD else 0xFF121A33 to 0xFF35425F
        Wmo.Kind.CLOUDY, Wmo.Kind.FOG -> if (isDay) 0xFF5B7591 to 0xFF8EA3B8 else 0xFF1E2530 to 0xFF3A4452
        Wmo.Kind.DRIZZLE, Wmo.Kind.RAIN -> if (isDay) 0xFF3D4D5E to 0xFF66788A else 0xFF161C24 to 0xFF323C48
        Wmo.Kind.SNOW -> if (isDay) 0xFF7890A6 to 0xFFB5C5D3 else 0xFF2A3340 to 0xFF4B5868
        Wmo.Kind.STORM -> if (isDay) 0xFF2D3140 to 0xFF515769 else 0xFF15161C to 0xFF2E313D
    }
    return Brush.verticalGradient(listOf(Color(a), Color(b)))
}
