package app.rewake.remote

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.Canvas
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Rewake Remote: the clocks this phone knows (with their status, live) and, inside each one, its panel:
 * alarms, reminders, agenda, timers, assistant and all of its settings. Everything goes over Tailscale.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Clocks.init(this)
        setContent { App() }
    }
}

private val es = Locale.getDefault().language == "es"
fun tr(en: String, sp: String) = if (es) sp else en

object Ui {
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
    val red = Color(0xFFFF453A)
    val inter = FontFamily(Font(R.font.inter_regular, FontWeight.Normal), Font(R.font.inter_semibold, FontWeight.SemiBold), Font(R.font.inter_bold, FontWeight.Bold))
    val display = FontFamily(Font(R.font.interdisplay_light, FontWeight.Light))
}

@Composable
fun Txt(text: String, size: TextUnit, color: Color = Ui.label, weight: FontWeight = FontWeight.Normal, modifier: Modifier = Modifier,
        maxLines: Int = Int.MAX_VALUE, family: FontFamily = Ui.inter, lineHeight: TextUnit = TextUnit.Unspecified) {
    androidx.compose.foundation.text.BasicText(text, modifier, TextStyle(color = color, fontSize = size, fontWeight = weight, fontFamily = family, lineHeight = lineHeight),
        maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}

fun Modifier.tap(onClick: () -> Unit): Modifier = this.then(Modifier.clickable(interactionSource = null, indication = null, onClick = onClick))

@Composable
fun Group(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Ui.card), content = content)

@Composable
fun SectionHeader(text: String) = Txt(text.uppercase(), 13.sp, Ui.label2, modifier = Modifier.padding(start = 18.dp, top = 26.dp, bottom = 7.dp))

@Composable
fun Chevron(color: Color = Ui.label3, size: Dp = 13.dp) = Canvas(Modifier.size(size)) {
    val w = this.size.width; val h = this.size.height
    val p = androidx.compose.ui.graphics.Path().apply { moveTo(w * 0.32f, h * 0.12f); lineTo(w * 0.72f, h * 0.5f); lineTo(w * 0.32f, h * 0.88f) }
    drawPath(p, color, style = Stroke(width = w * 0.16f, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
}

@Composable
fun Plus(color: Color, size: Dp) = Canvas(Modifier.size(size)) {
    val s = this.size.width; val sw = s * 0.12f
    drawLine(color, androidx.compose.ui.geometry.Offset(s / 2, s * 0.1f), androidx.compose.ui.geometry.Offset(s / 2, s * 0.9f), sw, androidx.compose.ui.graphics.StrokeCap.Round)
    drawLine(color, androidx.compose.ui.geometry.Offset(s * 0.1f, s / 2), androidx.compose.ui.geometry.Offset(s * 0.9f, s / 2), sw, androidx.compose.ui.graphics.StrokeCap.Round)
}

@Composable
fun PillButton(text: String, bg: Color, fg: Color, modifier: Modifier = Modifier, height: Dp = 50.dp, onClick: () -> Unit) =
    Box(modifier.height(height).clip(RoundedCornerShape(50)).background(bg).tap(onClick).padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
        Txt(text, 16.sp, fg, FontWeight.SemiBold, maxLines = 1)
    }

// ---------------------------------------------------------------- navigation

@Composable
fun App() {
    // "list", "add", "edit:<host>", "clock:<host>"
    var screen by rememberSaveable { mutableStateOf("list") }
    Box(Modifier.fillMaxSize().background(Ui.bg)) {
        // the panel's WebView stays out of AnimatedContent: inside its fade layer it draws nothing
        if (screen.startsWith("clock:")) {
            val c = Clocks.find(screen.removePrefix("clock:"))
            if (c == null) LaunchedEffect(Unit) { screen = "list" } else ClockScreen(c, back = { screen = "list" })
            return@Box
        }
        AnimatedContent(screen, transitionSpec = {
            if (targetState != "list") (slideInHorizontally { it / 3 } + fadeIn()) togetherWith fadeOut()
            else fadeIn() togetherWith (slideOutHorizontally { it / 3 } + fadeOut())
        }, label = "nav") { s ->
            when {
                s == "list" -> ListScreen(open = { screen = "clock:$it" }, add = { screen = "add" }, edit = { screen = "edit:$it" })
                s == "add" -> EditScreen(null, done = { screen = it?.let { h -> "clock:$h" } ?: "list" })
                s.startsWith("edit:") -> EditScreen(Clocks.find(s.removePrefix("edit:")), done = { screen = "list" })
                else -> Box(Modifier.fillMaxSize())
            }
        }
    }
}

// ---------------------------------------------------------------- list of clocks

@Composable
fun ListScreen(open: (String) -> Unit, add: () -> Unit, edit: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { while (true) { Clocks.refresh(); delay(8_000) } }
    DisposableEffect(Unit) { Clocks.startDiscovery(); onDispose { Clocks.stopDiscovery() } }
    // ticks the clocks' time between refreshes
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(44.dp).tap(add), contentAlignment = Alignment.Center) { Plus(Ui.orange, 20.dp) }
        }
        Txt(tr("Clocks", "Despertadores"), 34.sp, weight = FontWeight.Bold)
        Txt(tr("Over Tailscale, from anywhere", "Por Tailscale, desde cualquier sitio"), 15.sp, Ui.label2, modifier = Modifier.padding(top = 2.dp, bottom = 6.dp))

        if (Clocks.list.isEmpty()) EmptyState(add)
        Clocks.list.forEach { c ->
            Spacer(Modifier.height(14.dp))
            ClockCard(c, Clocks.status[c.host], now, open = { open(c.host) }, edit = { edit(c.host) },
                act = { path, body -> scope.launch(Dispatchers.IO) { Clocks.post(c, path, body); Clocks.refresh() } })
        }

        if (Clocks.found.isNotEmpty()) {
            SectionHeader(tr("Found", "Encontrados"))
            Group {
                Clocks.found.forEachIndexed { i, f ->
                    if (i > 0) Box(Modifier.padding(start = 18.dp).fillMaxWidth().height(0.6.dp).background(Ui.sep))
                    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Txt(f.name, 17.sp, maxLines = 1)
                            Txt(f.host + if (f.lan.isNotBlank() && f.lan != f.host) "  ·  " + f.lan else "", 13.sp, Ui.label2, maxLines = 1)
                        }
                        PillButton(tr("Add", "Añadir"), Ui.card3, Ui.orange, height = 36.dp) {
                            scope.launch {
                                val c0 = Clock(f.host, f.name, "", f.devId, if (f.lan != f.host) f.lan else "")
                                val st = withContext(Dispatchers.IO) { Clocks.probeBest(c0) }
                                Clocks.upsert(c0.copy(name = st.info?.optString("name")?.ifBlank { null } ?: f.name, devId = f.devId.ifBlank { st.info?.optString("id").orEmpty() }))
                                Clocks.status[f.host] = st
                                Clocks.found.remove(f)
                                if (st.needsToken) edit(f.host)
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(26.dp))
        Txt(tr("Clocks on your home network appear on their own. Away from home, the phone needs Tailscale on, in the same account as the clocks. Long-press a clock to edit or remove it.",
            "Los despertadores de tu red de casa aparecen solos. Fuera de casa, el móvil necesita Tailscale activo, con la misma cuenta que los despertadores. Mantén pulsado un despertador para editarlo o quitarlo."),
            13.sp, Ui.label3, lineHeight = 18.sp, modifier = Modifier.padding(horizontal = 18.dp))
        Spacer(Modifier.height(40.dp))
    }
}

@Composable
private fun EmptyState(add: () -> Unit) {
    Spacer(Modifier.height(18.dp))
    Group {
        Column(Modifier.padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            MiniFace(JSONObject().put("theme", "donut").put("body", "#E0663A").put("bg", "#16130F"), "07:30", Modifier.size(120.dp, 86.dp))
            Spacer(Modifier.height(16.dp))
            Txt(tr("Add your first clock", "Añade tu primer despertador"), 20.sp, weight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Txt(tr("1. Install Tailscale on this phone and sign in with the clock's account.\n2. On the clock: Settings → Remote control shows its address.\n3. Tap + and type it (usually just «rewake»).",
                "1. Instala Tailscale en este móvil con la misma cuenta que el despertador.\n2. En el despertador: Ajustes → Control remoto muestra su dirección.\n3. Pulsa + y escríbela (normalmente basta con «rewake»)."),
                15.sp, Ui.label2, lineHeight = 22.sp)
            Spacer(Modifier.height(18.dp))
            PillButton(tr("Add clock", "Añadir despertador"), Ui.orange, Color.Black, Modifier.fillMaxWidth(), onClick = add)
        }
    }
}

private fun hex(s: String?, d: Color): Color = runCatching { Color(android.graphics.Color.parseColor(s)) }.getOrDefault(d)
private fun ink(bg: Color) = if (bg.luminance() > 0.45f) Color(0xFF2A2522) else Color(0xFFF2EEE6)

/** The clock's own face, small: same theme and colours as on its screen. */
@Composable
fun MiniFace(face: JSONObject?, time: String, modifier: Modifier) {
    val theme = face?.optString("theme").orEmpty().ifBlank { "ios" }
    val body = hex(face?.optString("body"), Color.White)
    val bg = if (theme == "ios") Color.Black else hex(face?.optString("bg"), Color.Black)
    val hh = time.substringBefore(':').padStart(2, '0'); val mm = time.substringAfter(':').take(2)
    Box(modifier.clip(RoundedCornerShape(14.dp)).background(bg).border(0.8.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(14.dp)),
        contentAlignment = Alignment.Center) {
        when {
            theme == "ios" -> Txt(time, 26.sp, Color.White, FontWeight.Light, family = Ui.display, maxLines = 1)
            theme.startsWith("flip") -> Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                listOf(hh, mm).forEach { d ->
                    Box(Modifier.clip(RoundedCornerShape(6.dp)).background(body).padding(horizontal = 4.dp, vertical = 3.dp)) {
                        Txt(d, 19.sp, ink(body), FontWeight.SemiBold, maxLines = 1)
                    }
                }
            }
            else -> Box(Modifier.size(54.dp).clip(if (theme == "donut") CircleShape else RoundedCornerShape(13.dp)).background(body), contentAlignment = Alignment.Center) {
                Txt("$hh:$mm", 13.sp, ink(body), FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ClockCard(c: Clock, st: Status?, now: Long, open: () -> Unit, edit: () -> Unit, act: (String, JSONObject) -> Unit) {
    val info = st?.info
    val ringing = info?.optJSONObject("ringing")
    val name = info?.optString("name")?.ifBlank { null } ?: c.name.ifBlank { c.host }
    val time = remember(info, now / 1000) { clockTime(info, now) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Ui.card)
        .then(if (ringing != null) Modifier.border(2.dp, Ui.orange, RoundedCornerShape(18.dp)) else Modifier)
        .combinedClickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = open, onLongClick = edit)
        .padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MiniFace(info?.optJSONObject("face"), time ?: "--:--", Modifier.size(92.dp, 66.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Txt(name, 20.sp, weight = FontWeight.SemiBold, maxLines = 1)
                Spacer(Modifier.height(3.dp))
                val (dot, line) = statusLine(st)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
                    Spacer(Modifier.width(6.dp))
                    Txt(line, 14.sp, Ui.label2, maxLines = 2, lineHeight = 18.sp)
                }
            }
            Spacer(Modifier.width(8.dp))
            Chevron()
        }
        if (info != null && st.online && !st.needsToken && !st.old) {
            val chips = buildList {
                info.optJSONObject("weather")?.let { add("${Math.round(it.optDouble("temp"))}° ${it.optString("place")}") }
                info.optJSONObject("battery")?.let { b -> add("${b.optInt("level")} %" + if (b.optString("state").contains("carg") || b.optString("state").contains("charg")) " ⚡" else "") }
                info.optInt("alarmsOn").let { n -> add(if (n == 0) tr("No alarms", "Sin alarmas") else tr("$n alarm" + if (n > 1) "s" else "", "$n alarma" + if (n > 1) "s" else "")) }
                info.optInt("pending").takeIf { it > 0 }?.let { n -> add(tr("$n reminder" + if (n > 1) "s" else "", "$n recordatorio" + if (n > 1) "s" else "")) }
                info.optInt("timers").takeIf { it > 0 }?.let { n -> add("⏱ $n") }
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                chips.take(4).forEach { t ->
                    Box(Modifier.clip(RoundedCornerShape(50)).background(Ui.card2).padding(horizontal = 10.dp, vertical = 5.dp)) {
                        Txt(t, 13.sp, Ui.label2, maxLines = 1)
                    }
                }
            }
        }
        if (ringing != null) {
            Spacer(Modifier.height(12.dp))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Ui.orange).padding(12.dp)) {
                Txt("⏰ " + ringing.optString("label"), 17.sp, Color.Black, FontWeight.Bold, maxLines = 1)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val m = ringing.optInt("snoozeMin", 10)
                    PillButton(tr("Snooze $m min", "Posponer $m min"), Color.Black.copy(alpha = 0.2f), Color.Black, Modifier.weight(1f), 40.dp) {
                        act("snooze", JSONObject().put("minutes", m))
                    }
                    PillButton(tr("Stop", "Detener"), Color.Black, Ui.orange, Modifier.weight(1f), 40.dp) { act("stop", JSONObject()) }
                }
            }
        }
    }
}

/** The clock's time in its own time zone (it may be in another country). */
private fun clockTime(info: JSONObject?, now: Long): String? {
    if (info == null || !info.has("tz")) return null
    return runCatching {
        val z = ZoneId.of(info.getString("tz"))
        val t = Instant.ofEpochMilli(now).atZone(z).toLocalTime()
        if (info.optBoolean("use24h", true)) t.format(DateTimeFormatter.ofPattern("HH:mm")) else t.format(DateTimeFormatter.ofPattern("h:mm"))
    }.getOrNull()
}

private fun statusLine(st: Status?): Pair<Color, String> = when {
    st == null -> Ui.label3 to tr("Connecting…", "Conectando…")
    !st.online && st.info?.optString("error") == "403" -> Ui.red to tr("Refused: only accepts Tailscale (or allow the local network on the clock)", "Rechazado: solo acepta Tailscale (o permite la red local en el despertador)")
    !st.online -> Ui.label3 to tr("Offline · is Tailscale on?", "Sin conexión · ¿Tailscale activo?")
    st.needsToken -> Ui.orange to tr("Needs its access token · hold to add it", "Pide su token de acceso · mantén pulsado")
    st.old -> Ui.green to tr("Connected · update Rewake to see its status here", "Conectado · actualiza Rewake para ver aquí su estado")
    else -> {
        val i = st.info!!
        val r = i.optJSONObject("ringing")
        val n = i.optJSONObject("nextAlarm")
        Ui.green to when {
            r != null -> tr("Ringing now", "Sonando ahora")
            i.optString("banner").isNotBlank() -> "🔔 " + i.optString("banner")
            n != null -> "⏰ " + n.optString("text")
            else -> tr("Connected · no alarms on", "Conectado · sin alarmas activas")
        }
    }
}

// ---------------------------------------------------------------- add / edit

@Composable
fun EditScreen(c: Clock?, done: (String?) -> Unit) {
    val scope = rememberCoroutineScope()
    var host by rememberSaveable { mutableStateOf(c?.host ?: "rewake") }
    var token by rememberSaveable { mutableStateOf(c?.token ?: "") }
    var msg by remember { mutableStateOf("") }
    var trying by remember { mutableStateOf(false) }
    BackHandler { done(null) }

    fun connect() {
        val h = host.trim().removeSuffix("/")
        if (h.isBlank() || trying) return
        trying = true; msg = tr("Trying ${url(h)}…", "Probando ${url(h)}…")
        scope.launch {
            val st = withContext(Dispatchers.IO) { Clocks.probe(h, token.trim()) }
            trying = false
            when {
                !st.online && st.info?.optString("error") == "403" -> msg = tr("The clock refused the connection: it only accepts Tailscale. Use its Tailscale name or 100.x address.",
                    "El despertador rechazó la conexión: solo acepta Tailscale. Usa su nombre de Tailscale o su dirección 100.x.")
                !st.online -> msg = tr("No answer from ${url(h)}.\nCheck that Tailscale is on in this phone, with the same account.",
                    "Sin respuesta de ${url(h)}.\nComprueba que Tailscale está activo en este móvil, con la misma cuenta.")
                st.needsToken -> msg = if (token.isBlank()) tr("This clock asks for an access token (Settings → Remote control on the clock).", "Este despertador pide un token de acceso (Ajustes → Control remoto en el despertador).")
                    else tr("Wrong token.", "El token no es correcto.")
                else -> {
                    val name = st.info?.optString("name").orEmpty()
                    Clocks.upsert(Clock(h, name, token.trim(), st.info?.optString("id").orEmpty().ifBlank { c?.devId.orEmpty() }, c?.lan.orEmpty()), replacing = c?.host)
                    Clocks.status[h] = st
                    done(if (c == null) h else null)
                }
            }
        }
    }

    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
        Spacer(Modifier.height(10.dp))
        Row(Modifier.height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            Txt("‹ " + tr("Clocks", "Despertadores"), 17.sp, Ui.orange, FontWeight.SemiBold, modifier = Modifier.tap { done(null) })
        }
        Txt(c?.let { it.name.ifBlank { it.host } } ?: tr("Add clock", "Añadir despertador"), 34.sp, weight = FontWeight.Bold, maxLines = 2)
        Spacer(Modifier.height(18.dp))
        Group {
            FieldRow(tr("Address", "Dirección"), host, { host = it.trim() }, "rewake / 100.x.y.z", KeyboardType.Uri, false) { connect() }
            Box(Modifier.padding(start = 18.dp).fillMaxWidth().height(0.6.dp).background(Ui.sep))
            FieldRow(tr("Token", "Token"), token, { token = it.trim() }, tr("if it asks for one", "si lo pide"), KeyboardType.Password, true) { connect() }
        }
        Txt(tr("The clock shows both in Settings → Remote control. With MagicDNS its name («rewake») is enough; otherwise use its 100.x address.",
            "El despertador muestra ambos en Ajustes → Control remoto. Con MagicDNS basta su nombre («rewake»); si no, su dirección 100.x."),
            13.sp, Ui.label3, lineHeight = 18.sp, modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp))
        if (msg.isNotBlank()) Txt(msg, 15.sp, if (trying) Ui.label2 else Ui.orange, lineHeight = 21.sp, modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp))
        Spacer(Modifier.height(10.dp))
        PillButton(if (trying) tr("Connecting…", "Conectando…") else if (c == null) tr("Connect", "Conectar") else tr("Save", "Guardar"),
            Ui.orange, Color.Black, Modifier.fillMaxWidth()) { connect() }
        if (c != null) {
            Spacer(Modifier.height(26.dp))
            Group {
                val i = Clocks.list.indexOfFirst { it.host == c.host }
                if (i > 0) ActionRow(tr("Move up", "Subir en la lista"), Ui.orange) { Clocks.move(c.host, -1) }
                if (i in 0 until Clocks.list.lastIndex) ActionRow(tr("Move down", "Bajar en la lista"), Ui.orange) { Clocks.move(c.host, 1) }
                ActionRow(tr("Remove from this phone", "Quitar de este móvil"), Ui.red) { Clocks.remove(c.host); done(null) }
            }
        }
        Spacer(Modifier.height(40.dp))
    }
}

@Composable
private fun ActionRow(text: String, color: Color, onClick: () -> Unit) =
    Box(Modifier.fillMaxWidth().heightIn(min = 52.dp).tap(onClick).padding(horizontal = 18.dp), contentAlignment = Alignment.CenterStart) { Txt(text, 17.sp, color) }

@Composable
private fun FieldRow(title: String, value: String, onChange: (String) -> Unit, hint: String, kb: KeyboardType, secret: Boolean, go: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
        Txt(title, 17.sp, modifier = Modifier.widthIn(min = 96.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            if (value.isEmpty()) Txt(hint, 17.sp, Ui.label3, maxLines = 1)
            BasicTextField(value, onChange, Modifier.fillMaxWidth(), singleLine = true,
                textStyle = TextStyle(color = Ui.label, fontSize = 17.sp, fontFamily = Ui.inter, textAlign = androidx.compose.ui.text.style.TextAlign.End),
                cursorBrush = SolidColor(Ui.orange),
                visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = KeyboardOptions(keyboardType = kb, imeAction = ImeAction.Go, autoCorrectEnabled = false),
                keyboardActions = KeyboardActions(onGo = { go() }))
        }
    }
}

// ---------------------------------------------------------------- one clock: its panel

/** Called by the panel (window.RewakeRemote). */
class Bridge(private val onBack: () -> Unit, private val onToken: (String) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    @JavascriptInterface fun back() { main.post(onBack) }
    @JavascriptInterface fun token(t: String) { main.post { onToken(t) } }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ClockScreen(c: Clock, back: () -> Unit) {
    var web by remember { mutableStateOf<WebView?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf(false) }
    val base = url(Clocks.status[c.host]?.via?.ifBlank { null } ?: c.host)
    fun load(w: WebView) {
        error = false; loading = true
        w.loadUrl(base + "/" + (if (c.token.isNotBlank()) "?t=" + Uri.encode(c.token) else ""))
    }
    BackHandler { val w = web; if (w != null && !error && w.canGoBack()) w.goBack() else back() }
    DisposableEffect(Unit) { onDispose { web?.destroy() } }
    Box(Modifier.fillMaxSize().background(Ui.bg)) {
        AndroidView(factory = { ctx ->
            WebView(ctx).apply {
                setBackgroundColor(android.graphics.Color.BLACK)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.setSupportZoom(false)
                settings.userAgentString = settings.userAgentString + " RewakeRemote/1.1"
                addJavascriptInterface(Bridge(back) { t -> Clocks.setToken(c.host, t) }, "RewakeRemote")
                webChromeClient = object : WebChromeClient() {
                    override fun onConsoleMessage(m: android.webkit.ConsoleMessage): Boolean {
                        android.util.Log.d("Panel", "${m.messageLevel()} ${m.message()} @${m.lineNumber()}"); return true
                    }
                }
                webViewClient = object : WebViewClient() {
                    override fun onPageStarted(view: WebView, u: String?, favicon: Bitmap?) { loading = true }
                    override fun onPageFinished(view: WebView, u: String?) { loading = false }
                    override fun onReceivedError(view: WebView, req: WebResourceRequest, err: WebResourceError) {
                        if (req.isForMainFrame) { error = true; loading = false }
                    }
                    override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                        val u = req.url
                        if (u.host == Uri.parse(base).host) return false
                        runCatching { view.context.startActivity(Intent(Intent.ACTION_VIEW, u)) }
                        return true
                    }
                }
                web = this
                load(this)
            }
        }, modifier = Modifier.fillMaxSize())
        if (loading || error) Column(Modifier.fillMaxSize().background(Ui.bg).padding(28.dp), verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally) {
            MiniFace(Clocks.status[c.host]?.info?.optJSONObject("face"), clockTime(Clocks.status[c.host]?.info, System.currentTimeMillis()) ?: "--:--", Modifier.size(120.dp, 86.dp))
            Spacer(Modifier.height(16.dp))
            Txt(c.name.ifBlank { c.host }, 22.sp, weight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Txt(if (error) tr("Can't reach it. Is Tailscale on in this phone?", "No responde. ¿Está Tailscale activo en este móvil?") else tr("Connecting…", "Conectando…"),
                15.sp, Ui.label2)
            if (error) {
                Spacer(Modifier.height(22.dp))
                PillButton(tr("Try again", "Reintentar"), Ui.orange, Color.Black, Modifier.widthIn(min = 200.dp)) { web?.let { load(it) } }
                Spacer(Modifier.height(10.dp))
                PillButton("‹ " + tr("Clocks", "Despertadores"), Ui.card2, Ui.label, Modifier.widthIn(min = 200.dp), onClick = back)
            }
        }
    }
}
