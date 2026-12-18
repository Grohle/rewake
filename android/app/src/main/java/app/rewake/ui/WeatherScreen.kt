package app.rewake.ui

import app.rewake.tr
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.rewake.AppState
import app.rewake.Fmt
import app.rewake.Weather
import app.rewake.Wmo
import java.time.LocalDate

internal val glass = Color.Black.copy(alpha = 0.16f)
internal val white70 = Color.White.copy(alpha = 0.72f)

@Composable
fun WeatherScreen(st: AppState) {
    val locs = st.settings.locations
    var sel by remember { mutableStateOf(0) }
    val idx = sel.coerceIn(0, (locs.size - 1).coerceAtLeast(0))
    val loc = locs.getOrNull(idx) ?: st.settings.primary
    val w = st.weather[loc.id]
    BoxWithConstraints(Modifier.fillMaxSize().background(if (w != null) weatherBrush(w.code, w.isDay) else androidx.compose.ui.graphics.SolidColor(Color.Black))) {
        val land = maxWidth > maxHeight
        if (land) Row(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 26.dp), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            if (locs.size > 1) LocList(st, idx, Modifier.width(250.dp).fillMaxHeight()) { sel = it }
            if (w == null) Loading(st, Modifier.weight(1f))
            else {
                Column(Modifier.weight(0.85f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Header(loc.name, w)
                    Spacer(Modifier.weight(1f))
                    Details(w)
                }
                Column(Modifier.weight(1.25f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Hourly(w)
                    Daily(w, Modifier.weight(1f))
                }
            }
        } else Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 32.dp, vertical = 40.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            if (locs.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                locs.forEachIndexed { i, l -> Pill(l.name, bg = if (i == idx) Color.White.copy(alpha = 0.3f) else glass, height = 38.dp) { sel = i } }
            }
            if (w == null) Loading(st, Modifier) else {
                Header(loc.name, w)
                Hourly(w)
                Daily(w, Modifier, scroll = false)
                Details(w)
            }
        }
    }
}

@Composable
private fun Loading(st: AppState, modifier: Modifier) {
    Box(modifier.fillMaxHeight(), contentAlignment = Alignment.Center) {
        Txt(if (st.weatherErr.isBlank()) tr("Loading weather…", "Cargando el tiempo…") else tr("Couldn't load the weather\n${st.weatherErr}", "No se pudo cargar el tiempo\n${st.weatherErr}"), 20.sp,
            color = Ios.label2, align = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
private fun LocList(st: AppState, selected: Int, modifier: Modifier, onSelect: (Int) -> Unit) {
    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        st.settings.locations.forEachIndexed { i, l ->
            val w = st.weather[l.id]
            val zone = runCatching { java.time.ZoneId.of(w?.tz?.ifBlank { null } ?: l.tz.ifBlank { null } ?: java.time.ZoneId.systemDefault().id) }
                .getOrDefault(java.time.ZoneId.systemDefault())
            val time = java.time.ZonedDateTime.now(zone)
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                    .background(if (w != null) weatherBrush(w.code, w.isDay) else androidx.compose.ui.graphics.SolidColor(Ios.card))
                    .then(if (i == selected) Modifier.background(Color.White.copy(alpha = 0.12f)) else Modifier)
                    .tap { onSelect(i) }.padding(14.dp),
            ) {
                Row(verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f)) {
                        Txt(if (i == 0) tr("Primary", "Principal") else l.name, 17.sp, weight = FontWeight.Bold, maxLines = 1)
                        Txt(if (i == 0) l.name else "%02d:%02d".format(time.hour, time.minute), 13.sp, color = white70, maxLines = 1)
                    }
                    Txt(w?.let { Fmt.deg(it.temp) } ?: "—", 34.sp, family = Ios.display, weight = FontWeight.Light)
                }
                Spacer(Modifier.height(6.dp))
                Row {
                    Txt(w?.let { Wmo.text(it.code) } ?: "", 13.sp, color = white70, modifier = Modifier.weight(1f), maxLines = 1)
                    w?.daily?.firstOrNull()?.let { Txt("${Fmt.deg(it.max)} ${Fmt.deg(it.min)}", 13.sp, color = white70) }
                }
            }
        }
    }
}

@Composable
private fun Header(name: String, w: Weather) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Txt(name, 34.sp, weight = FontWeight.Medium, maxLines = 1)
        Txt(Fmt.deg(w.temp), 108.sp, family = Ios.display, weight = FontWeight.Thin, lineHeight = 112.sp)
        Txt(Wmo.text(w.code), 22.sp, color = white70, weight = FontWeight.Medium)
        w.daily.firstOrNull()?.let { Txt(tr("H:${Fmt.deg(it.max)}  L:${Fmt.deg(it.min)}", "Máx.: ${Fmt.deg(it.max)}  Mín.: ${Fmt.deg(it.min)}"), 21.sp, weight = FontWeight.Medium) }
    }
}

@Composable
private fun GlassCard(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(glass).padding(horizontal = 18.dp, vertical = 14.dp)) {
        Txt(title.uppercase(), 13.sp, color = white70, weight = FontWeight.Medium, letter = 0.3.sp)
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth().height(0.6.dp).background(Color.White.copy(alpha = 0.2f)))
        Spacer(Modifier.height(10.dp))
        content()
    }
}

@Composable
private fun Hourly(w: Weather) {
    GlassCard(tr("Hourly forecast", "Previsión por horas")) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(26.dp)) {
            w.hourly.take(24).forEachIndexed { i, h ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Txt(if (i == 0) tr("Now", "Ahora") else h.time.substring(11, 13), 15.sp, weight = FontWeight.Medium)
                    Spacer(Modifier.height(8.dp))
                    WeatherIcon(h.code, h.isDay, 28.dp)
                    Txt(if (h.pop >= 20) "${h.pop}%" else " ", 12.sp, color = Ios.teal, weight = FontWeight.SemiBold)
                    Txt(Fmt.deg(h.temp), 18.sp, weight = FontWeight.Medium)
                }
            }
        }
    }
}

@Composable
private fun Daily(w: Weather, modifier: Modifier, scroll: Boolean = true) {
    val lo = w.daily.minOfOrNull { it.min } ?: 0.0
    val hi = w.daily.maxOfOrNull { it.max } ?: 1.0
    val span = (hi - lo).coerceAtLeast(1.0)
    GlassCard(tr("${w.daily.size}-day forecast", "Previsión de ${w.daily.size} días"), modifier) {
        // inside an already scrolling page (portrait) it must not scroll itself (unbounded height)
        Column(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier) {
            w.daily.forEachIndexed { i, d ->
                val date = runCatching { LocalDate.parse(d.date) }.getOrNull()
                Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Txt(date?.let { Fmt.shortDay(it) } ?: d.date, 19.sp, weight = FontWeight.Medium, modifier = Modifier.width(70.dp))
                    Column(Modifier.width(54.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        WeatherIcon(d.code, true, 28.dp)
                        if (d.pop >= 20) Txt("${d.pop}%", 11.sp, color = Ios.teal, weight = FontWeight.SemiBold)
                    }
                    Txt(Fmt.deg(d.min), 19.sp, color = white70, weight = FontWeight.Medium, modifier = Modifier.width(52.dp),
                        align = androidx.compose.ui.text.style.TextAlign.End)
                    Canvas(Modifier.weight(1f).height(8.dp).padding(horizontal = 14.dp)) {
                        val h = size.height
                        drawRoundRect(Color.Black.copy(alpha = 0.22f), Offset.Zero, size, CornerRadius(h / 2))
                        val x0 = ((d.min - lo) / span * size.width).toFloat()
                        val x1 = ((d.max - lo) / span * size.width).toFloat().coerceAtLeast(x0 + h)
                        drawRoundRect(
                            Brush.horizontalGradient(listOf(Color(0xFF8FD5FF), Color(0xFFFFD60A), Color(0xFFFF9F0A)), 0f, size.width),
                            Offset(x0, 0f), Size(x1 - x0, h), CornerRadius(h / 2),
                        )
                        if (i == 0) {
                            val xn = ((w.temp - lo) / span * size.width).toFloat().coerceIn(x0, x1)
                            drawCircle(Color.Black.copy(alpha = 0.35f), h * 0.85f, Offset(xn, h / 2))
                            drawCircle(Color.White, h * 0.6f, Offset(xn, h / 2))
                        }
                    }
                    Txt(Fmt.deg(d.max), 19.sp, weight = FontWeight.Medium, modifier = Modifier.width(48.dp))
                }
            }
        }
    }
}

@Composable
private fun Details(w: Weather) {
    val today = w.daily.firstOrNull()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Tile(tr("Feels like", "Sensación"), Fmt.deg(w.feels), Modifier.weight(1f))
        Tile(tr("Humidity", "Humedad"), "${w.humidity}%", Modifier.weight(1f))
        Tile(tr("Wind", "Viento"), "${Math.round(w.wind)} km/h", Modifier.weight(1f))
    }
    Spacer(Modifier.height(12.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Tile(tr("Sunrise", "Amanecer"), today?.sunrise?.takeLast(5) ?: "—", Modifier.weight(1f))
        Tile(tr("Sunset", "Atardecer"), today?.sunset?.takeLast(5) ?: "—", Modifier.weight(1f))
        Tile(tr("Rain today", "Lluvia hoy"), "${today?.pop ?: 0}%", Modifier.weight(1f))
    }
}

@Composable
private fun Tile(title: String, value: String, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(glass).padding(14.dp)) {
        Txt(title.uppercase(), 12.sp, color = white70, weight = FontWeight.Medium, maxLines = 1)
        Spacer(Modifier.height(6.dp))
        Txt(value, 24.sp, weight = FontWeight.Medium, maxLines = 1)
    }
}
