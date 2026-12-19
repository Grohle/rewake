package app.rewake.ui

import app.rewake.tr
import app.rewake.Fmt
import app.rewake.TailscaleInfo
import android.content.Intent
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.rewake.AlarmService
import app.rewake.AppState
import app.rewake.Battery
import app.rewake.BuildConfig
import app.rewake.DisplayController
import app.rewake.Loc
import app.rewake.Place
import app.rewake.Refresher
import app.rewake.RemoteServer
import app.rewake.Store
import app.rewake.WeatherApi
import app.rewake.newId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/** A section of Settings: its row on the list (iOS-style icon) and its page. */
private data class Sec(val id: String, val en: String, val es: String, val icon: String, val color: Color)

private val SECTIONS = listOf(
    listOf(
        Sec("battery", "Battery", "Batería", "battery", Color(0xFF34C759)),
        Sec("display", "Display & brightness", "Pantalla y brillo", "sun", Color(0xFF0A84FF)),
        Sec("clock", "Clock style", "Estilo del reloj", "clock", Color(0xFFFF9F0A)),
        Sec("home", "Home screen", "Pantalla de inicio", "grid", Color(0xFF5E5CE6)),
    ),
    listOf(
        Sec("alarms", "Alarms", "Alarmas", "alarm", Color(0xFFFF453A)),
        Sec("calendar", "Calendar & reminders", "Calendario y recordatorios", "cal", Color(0xFFFF6A3D)),
        Sec("weather", "Weather", "Tiempo", "cloud", Color(0xFF32ADE6)),
    ),
    listOf(
        Sec("voice", "Voice & assistant", "Voz y asistente", "wave", Color(0xFFBF5AF2)),
        Sec("remote", "Remote control", "Control remoto", "remote", Color(0xFF30B0C7)),
        Sec("general", "General", "General", "gear", Color(0xFF8E8E93)),
    ),
)

private fun secTitle(id: String) = SECTIONS.flatten().find { it.id == id }?.let { tr(it.en, it.es) } ?: tr("Settings", "Ajustes")

/**
 * iOS-style Settings: a list of sections, each opening its own page. With room (full screen) the list stays on the
 * left and the open section on the right, like Settings on an iPad; in a narrow pane (the split layout's clock pane)
 * the list and the page take turns, with "‹ Settings" (or the back gesture) to go back.
 */
@Composable
fun SettingsScreen(st: AppState) {
    var sec by rememberSaveable { mutableStateOf<String?>(null) }
    BoxWithConstraints(Modifier.fillMaxSize().imePadding()) {
        if (maxWidth >= 1000.dp) {
            val cur = sec ?: "battery"
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.width(380.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(start = 32.dp, end = 16.dp, top = 30.dp, bottom = 40.dp)) {
                    LargeTitle(tr("Settings", "Ajustes"))
                    SectionList(st, cur) { sec = it }
                }
                Box(Modifier.width(0.6.dp).fillMaxHeight().background(Ios.sep))
                SectionPage(cur, st, Modifier.weight(1f), back = null)
            }
        } else {
            BackHandler(enabled = sec != null) { sec = null }
            AnimatedContent(sec, transitionSpec = {
                if (targetState != null) (slideInHorizontally { it } + fadeIn()) togetherWith (slideOutHorizontally { -it / 4 } + fadeOut())
                else (slideInHorizontally { -it / 4 } + fadeIn()) togetherWith (slideOutHorizontally { it } + fadeOut())
            }, label = "settings") { id ->
                if (id == null) Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 40.dp, vertical = 30.dp)) {
                    LargeTitle(tr("Settings", "Ajustes"))
                    SectionList(st, null) { sec = it }
                    Spacer(Modifier.height(80.dp))
                } else SectionPage(id, st, Modifier.fillMaxSize(), back = { sec = null })
            }
        }
    }
}

@Composable
private fun SectionList(st: AppState, selected: String?, onOpen: (String) -> Unit) {
    SECTIONS.forEachIndexed { gi, g ->
        Spacer(Modifier.height(if (gi == 0) 10.dp else 24.dp))
        Group {
            g.forEachIndexed { i, sc ->
                val on = sc.id == selected
                Row(Modifier.fillMaxWidth().background(if (on) Ios.orange else Color.Transparent)
                    .tap { app.rewake.Haptics.click(); onOpen(sc.id) }.heightIn(min = 54.dp).padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    SettingsIcon(sc.icon, sc.color, 30.dp)
                    Spacer(Modifier.width(14.dp))
                    Txt(tr(sc.en, sc.es), 17.sp, color = if (on) Color.Black else Ios.label, modifier = Modifier.weight(1f), maxLines = 1)
                    val v = secValue(sc.id, st)
                    if (v.isNotBlank()) Txt(v, 16.sp, color = if (on) Color.Black.copy(alpha = 0.6f) else Ios.label2, maxLines = 1,
                        modifier = Modifier.widthIn(max = 170.dp).padding(start = 8.dp))
                    Spacer(Modifier.width(8.dp))
                    ChevronIcon(if (on) Color.Black.copy(alpha = 0.45f) else Ios.label3, 14.dp)
                }
                if (i < g.lastIndex) Box(Modifier.padding(start = 58.dp).fillMaxWidth().height(0.6.dp).background(Ios.sep))
            }
        }
    }
}

/** What a section is set to, shown on the right of its row (like iOS: "On", "Wi-Fi name"…). */
@Composable
private fun secValue(id: String, st: AppState): String {
    val s = st.settings
    return when (id) {
        "battery" -> if (s.chargeLimit >= 100) tr("Full charge", "Carga completa") else tr("Limit ${s.chargeLimit} %", "Límite ${s.chargeLimit} %")
        "display" -> if (s.brightAuto) tr("Automatic", "Automático") else DisplayController.pct(s.brightManual)
        "clock" -> ClockStyle.themes.find { it.id == s.clockTheme }?.let { tr(it.en, it.es) }.orEmpty()
        "home" -> if (s.layout == "split") tr("Split", "Dividida") else tr("Full", "Completa")
        "alarms" -> st.alarms.count { it.enabled }.let { tr("$it on", if (it == 1) "1 activa" else "$it activas") }
        "calendar" -> listOfNotNull(if (s.ics.isNotBlank()) "ICS" else null, if (s.todoistToken.isNotBlank()) "Todoist" else null).joinToString(" · ")
        "weather" -> s.primary.name
        "voice" -> tr("Offline", "Sin conexión")
        "remote" -> "Tailscale"
        else -> when (s.language) { "en" -> "English"; "es" -> "Español"; else -> tr("Automatic", "Automático") }
    }
}

@Composable
private fun SectionPage(id: String, st: AppState, modifier: Modifier, back: (() -> Unit)?) {
    key(id) {
        Column(modifier.fillMaxHeight().verticalScroll(rememberScrollState()).padding(horizontal = if (back != null) 40.dp else 36.dp, vertical = 30.dp)) {
            if (back != null) Txt("‹ " + tr("Settings", "Ajustes"), 17.sp, color = Ios.orange, weight = FontWeight.Medium,
                modifier = Modifier.tap(onClick = back).padding(vertical = 6.dp))
            LargeTitle(secTitle(id))
            when (id) {
                "battery" -> BatteryGroup(st.settings.chargeLimit)
                "display" -> SecDisplay(st)
                "clock" -> ClockStyleGroup(st)
                "home" -> { HomeLayoutGroup(st); PagesGroup(st) }
                "alarms" -> SecAlarms(st)
                "calendar" -> SecCalendars(st)
                "weather" -> SecWeather(st)
                "voice" -> SecVoice(st)
                "remote" -> SecRemote(st)
                else -> SecGeneral(st)
            }
            Spacer(Modifier.height(90.dp))
        }
    }
}

private fun sep() = Unit

@Composable
private fun Divider() = Box(Modifier.padding(start = 18.dp).fillMaxWidth().height(0.6.dp).background(Ios.sep))

@Composable
private fun SliderRow(title: String, value: Float, label: String, tint: androidx.compose.ui.graphics.Color = Ios.blue, onChange: (Float) -> Unit) {
    Column(Modifier.padding(horizontal = 18.dp, vertical = 10.dp)) {
        Row { Txt(title, 17.sp, modifier = Modifier.weight(1f)); Txt(label, 17.sp, color = Ios.label2) }
        IosSlider(value, onChange, Modifier.fillMaxWidth(), tint = tint)
    }
}

@Composable
private fun ColumnScope.SecDisplay(st: AppState) {
    val s = st.settings

    // ---------------- Display
    Spacer(Modifier.height(14.dp))
    Group {
        GroupRow(tr("Auto brightness", "Brillo automático"), tr("Light sensor, with gradual ramp", "Sensor de luz, con subida gradual")) {
            IosToggle(s.brightAuto) { v -> Store.updateSettings { it.copy(brightAuto = v) } }
        }
        if (s.brightAuto) SliderRow(tr("Adjust", "Ajuste"), (s.brightOffset + 1f) / 2f, if (s.brightOffset < -0.05f) tr("darker", "más oscuro") else if (s.brightOffset > 0.05f) tr("brighter", "más claro") else "normal") { v ->
            Store.updateSettings { it.copy(brightOffset = v * 2f - 1f) }
        } else SliderRow(tr("Brightness", "Brillo"), s.brightManual, DisplayController.pct(s.brightManual)) { v ->
            Store.updateSettings { it.copy(brightManual = v) }
        }
        Divider()
        SliderRow(tr("Max brightness at night", "Brillo máximo de noche"), s.nightCap / 0.3f, DisplayController.pct(s.nightCap), Ios.red) { v ->
            Store.updateSettings { it.copy(nightCap = v * 0.3f) }
        }
        Divider()
        GroupRow(tr("Always-on display (AOD)", "Siempre visible (AOD)"), tr("When idle, shows the time at minimum brightness", "En reposo muestra la hora con brillo mínimo")) {
            IosToggle(s.aod) { v -> Store.updateSettings { it.copy(aod = v) } }
        }
        if (s.aod) SliderRow(tr("Idle brightness", "Brillo en reposo"), s.idleLevel / 0.05f, DisplayController.pct(s.idleLevel), Ios.red) { v ->
            Store.updateSettings { it.copy(idleLevel = v * 0.05f) }
        }
        Divider()
        GroupRow(tr("Idle after", "Reposo tras")) {
            Stepper(s.idleSec, { v -> Store.updateSettings { it.copy(idleSec = v) } }, 5..600, " s")
        }
        GroupRow(tr("Double-tap when screen is off", "Doble toque con la pantalla apagada"), tr("Wakes the tablet if it was turned off with the button", "Despierta la tablet si se apagó con el botón")) {
            IosToggle(s.dt2w) { v -> Store.updateSettings { it.copy(dt2w = v) } }
        }
        GroupRow(tr("Haptic feedback", "Vibración háptica")) { IosToggle(s.haptics) { v -> Store.updateSettings { it.copy(haptics = v) } } }
        GroupRow(tr("24-hour time", "Formato 24 horas")) { IosToggle(s.use24h) { v -> Store.updateSettings { it.copy(use24h = v) } } }
        GroupRow(tr("Show seconds", "Mostrar segundos")) { IosToggle(s.showSeconds) { v -> Store.updateSettings { it.copy(showSeconds = v) } } }
        GroupRow(tr("Burn-in protection", "Protección anti-quemado"), divider = false) { IosToggle(s.burnIn) { v -> Store.updateSettings { it.copy(burnIn = v) } } }
    }

    SectionHeader(tr("Night mode", "Modo noche"))
    Group {
        GroupRow(tr("From", "Desde")) { TimeField(s.nightStart) { v -> Store.updateSettings { it.copy(nightStart = v) } } }
        GroupRow(tr("Until", "Hasta")) { TimeField(s.nightEnd) { v -> Store.updateSettings { it.copy(nightEnd = v) } } }
        GroupRow(tr("Red clock (AOD)", "Hora en rojo (AOD)"), divider = false) { IosToggle(s.nightRed) { v -> Store.updateSettings { it.copy(nightRed = v) } } }
    }

}

@Composable
private fun ColumnScope.SecAlarms(st: AppState) {
    val s = st.settings
    val ctx = LocalContext.current
    SectionHeader(tr("Snooze, sunrise and sound", "Posponer, amanecer y sonido"))
    Group {
        GroupRow(tr("Default snooze", "Posponer por defecto")) { Stepper(s.snoozeMin, { v -> Store.updateSettings { it.copy(snoozeMin = v) } }, 1..60, " min") }
        GroupRow(tr("Sunrise light before", "Luz de amanecer antes"), tr("The screen turns on and brightens slowly", "La pantalla se enciende y sube poco a poco")) {
            Stepper(s.preAlarmMin, { v -> Store.updateSettings { it.copy(preAlarmMin = v) } }, 0..60, " min")
        }
        if (s.preAlarmMin > 0) SliderRow(tr("Sunrise final brightness", "Brillo final del amanecer"), s.sunriseMax, DisplayController.pct(s.sunriseMax), Ios.orange) { v ->
            Store.updateSettings { it.copy(sunriseMax = v.coerceAtLeast(0.02f)) }
        }
        GroupRow(tr("Keep screen on after", "Pantalla encendida después"), tr("After stopping the alarm", "Tras apagar la alarma")) {
            Stepper(s.postAlarmMin, { v -> Store.updateSettings { it.copy(postAlarmMin = v) } }, 0..120, " min")
        }
        GroupRow(tr("Stop ringing after", "Dejar de sonar tras")) { Stepper(s.ringMax, { v -> Store.updateSettings { it.copy(ringMax = v) } }, 1..60, " min") }
        SliderRow(tr("Reminder volume", "Volumen de los recordatorios"), s.remindVolume / 100f, "${s.remindVolume} %", Ios.orange) { v ->
            Store.updateSettings { it.copy(remindVolume = (v * 100).toInt().coerceIn(5, 100)) }
        }
        GroupRow(tr("Gradual reminder sound", "Sonido gradual en recordatorios"), tr("Plays 3 times, getting louder", "Suena 3 veces, cada vez más fuerte")) {
            IosToggle(s.remindRamp) { v -> Store.updateSettings { it.copy(remindRamp = v) } }
        }
        GroupRow(tr("Test reminder sound", "Probar sonido de recordatorio"), titleColor = Ios.orange, onClick = { app.rewake.Sounds.chime(ctx, s.remindVolume, s.remindRamp) })
        GroupRow(tr("Test alarm", "Probar alarma"), divider = false, titleColor = Ios.orange, onClick = { AlarmService.start(ctx, AlarmService.TEST_ID) })
    }
}

@Composable
private fun ColumnScope.SecWeather(st: AppState) {
    val s = st.settings
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    // ---------------- Locations
    var q by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Place>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    fun search() {
        if (q.isBlank()) return
        searching = true
        scope.launch {
            results = withContext(Dispatchers.IO) { runCatching { WeatherApi.geocode(q) }.getOrDefault(emptyList()) }
            searching = false
        }
    }
    SectionHeader(tr("Weather locations", "Ubicaciones del tiempo"))
    Group {
        s.locations.forEachIndexed { i, l ->
            GroupRow(l.name, if (i == 0) tr("Primary · ${l.region}", "Principal · ${l.region}") else l.region) {
                if (i > 0) Txt(tr("Primary", "Principal"), 15.sp, color = Ios.orange, modifier = Modifier.tap { Store.makePrimary(l.id) }.padding(8.dp))
                if (s.locations.size > 1) Txt(tr("Remove", "Quitar"), 15.sp, color = Ios.red, modifier = Modifier.tap { Store.removeLocation(l.id) }.padding(8.dp))
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Field(q, { q = it }, tr("Add city…", "Añadir ciudad…"), Modifier.weight(1f), onDone = { search() })
            Pill(if (searching) "…" else tr("Search", "Buscar"), bg = Ios.card3, height = 38.dp) { search() }
        }
        results.forEach { p ->
            GroupRow(p.name, listOf(p.region, p.country, p.tz).filter { it.isNotBlank() }.joinToString(" · "), onClick = {
                Store.addLocation(Loc(newId(), p.name, listOf(p.region, p.country).filter { it.isNotBlank() }.joinToString(", "), p.lat, p.lon, p.tz))
                results = emptyList(); q = ""
            }) { PlusIcon(Ios.orange, 20.dp) }
        }
        val w = st.primaryWeather
        GroupRow(tr("Updated", "Actualizado"), if (w != null) tr("at ", "a las ") + Instant.ofEpochMilli(w.fetched).atZone(ZoneId.systemDefault()).toLocalTime().toString().take(5)
            + if (st.weatherErr.isNotBlank()) " · error: ${st.weatherErr}" else "" else st.weatherErr.ifBlank { tr("never", "nunca") }, divider = false) {
            Txt(tr("Refresh", "Actualizar"), 17.sp, color = Ios.orange, modifier = Modifier.tap { Refresher.kickAll() })
        }
    }

}

@Composable
private fun ColumnScope.TimeZoneGroup(st: AppState) {
    val s = st.settings
    var tzOpen by remember { mutableStateOf(false) }
    var tzQ by remember { mutableStateOf("") }
    SectionHeader(tr("Time zone", "Zona horaria"))
    Group {
        val cur = ZoneId.systemDefault().id
        val nowTz = ZonedDateTime.now()
        GroupRow(cur, tr("Now: %02d:%02d · UTC%s", "Ahora: %02d:%02d · UTC%s").format(nowTz.hour, nowTz.minute, nowTz.offset.id.replace("Z", "+00:00")), onClick = { tzOpen = !tzOpen }) {
            Txt(tr("Change", "Cambiar"), 17.sp, color = Ios.orange)
        }
        val ptz = s.primary.tz.ifBlank { st.primaryWeather?.tz.orEmpty() }
        if (ptz.isNotBlank() && ptz != cur) GroupRow(tr("Use ${s.primary.name}'s", "Usar la de ${s.primary.name}"), ptz, titleColor = Ios.orange, onClick = {
            Store.updateSettings { it.copy(timezone = ptz) }
        })
        if (tzOpen) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp)) {
                Field(tzQ, { tzQ = it }, tr("Search (London, New York, Madrid…)", "Buscar (Madrid, Canary, London…)"), Modifier.weight(1f))
            }
            val all = remember { ZoneId.getAvailableZoneIds().filter { '/' in it && !it.startsWith("Etc") && !it.startsWith("SystemV") }.sorted() }
            val common = listOf("Europe/Madrid", "Atlantic/Canary", "Europe/Lisbon", "Europe/London", "Europe/Paris", "Europe/Berlin",
                "America/New_York", "America/Mexico_City", "America/Bogota", "America/Argentina/Buenos_Aires", "Asia/Tokyo")
            val list = if (tzQ.isBlank()) common else all.filter { it.contains(tzQ.replace(' ', '_'), ignoreCase = true) }.take(30)
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                list.forEach { z ->
                    GroupRow(z.replace('_', ' '), onClick = { Store.updateSettings { it.copy(timezone = z) }; tzOpen = false; tzQ = "" }) {
                        if (z == cur) Txt("✓", 17.sp, color = Ios.orange)
                    }
                }
            }
        }
        Txt(tr("Applied by the system service within a few seconds.", "La aplica el servicio del sistema en unos segundos."), 13.sp, color = Ios.label2, modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp))
    }

}

@Composable
private fun ColumnScope.SecVoice(st: AppState) {
    val s = st.settings
    var key by remember(s.aiKey) { mutableStateOf(s.aiKey) }
    var model by remember(s.aiModel) { mutableStateOf(s.aiModel) }
    var base by remember(s.aiBase) { mutableStateOf(s.aiBase) }
    var bridge by remember(s.aiBridge) { mutableStateOf(s.aiBridge) }
    VoiceAiGroup(st)

    SectionHeader(tr("AI assistant", "Asistente IA"))
    Group {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp)) {
            Segmented(listOf("gemini" to "Gemini", "openai" to "OpenAI / compatible", "bridge" to tr("CLI bridge", "Puente CLI")), s.aiProvider,
                { v -> Store.updateSettings { it.copy(aiProvider = v, aiModel = if (v == "gemini" && !it.aiModel.startsWith("gemini")) "gemini-2.5-flash" else it.aiModel) } },
                Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            Txt(when (s.aiProvider) {
                "openai" -> tr("Any OpenAI-compatible API: OpenAI, OpenRouter, Ollama or LiteLLM on your server.", "Cualquier API compatible con OpenAI: OpenAI, OpenRouter, Ollama o LiteLLM en tu servidor.")
                "bridge" -> tr("Uses Gemini CLI with your Google account on your server (bridge script included). It has MCP access to the clock.", "Usa Gemini CLI con tu cuenta de Google en tu servidor (script puente incluido). Tiene acceso MCP al despertador.")
                else -> tr("Free key from your account at aistudio.google.com/apikey. Supports voice.", "Clave gratuita de tu cuenta en aistudio.google.com/apikey. Admite voz.")
            }, 13.sp, color = Ios.label2)
        }
        Divider()
        if (s.aiProvider != "bridge") GroupRow(tr("Model", "Modelo")) {
            Field(model, { model = it.trim() }, "gemini-2.5-flash", Modifier.width(240.dp), align = TextAlign.End,
                onDone = { Store.updateSettings { it.copy(aiModel = model) } })
        }
        if (s.aiProvider == "openai") GroupRow("URL base") {
            Field(base, { base = it.trim() }, "https://api.openai.com/v1", Modifier.width(280.dp), align = TextAlign.End, keyboard = KeyboardType.Uri,
                onDone = { Store.updateSettings { it.copy(aiBase = base) } })
        }
        if (s.aiProvider == "bridge") GroupRow(tr("Bridge URL", "URL del puente")) {
            Field(bridge, { bridge = it.trim() }, tr("http://server:8787/ask", "http://servidor:8787/ask"), Modifier.width(280.dp), align = TextAlign.End, keyboard = KeyboardType.Uri,
                onDone = { Store.updateSettings { it.copy(aiBridge = bridge) } })
        }
        GroupRow(if (s.aiProvider == "bridge") tr("Bridge token", "Token del puente") else tr("API key", "Clave de API")) {
            SecretField(key, { key = it.trim() }, if (s.aiKey.isNotBlank()) tr("saved", "guardada") else tr("paste here", "pegar aquí"), Modifier.width(220.dp))
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp), horizontalArrangement = Arrangement.End) {
            Pill(tr("Save", "Guardar"), bg = Ios.orange, fg = androidx.compose.ui.graphics.Color.Black, height = 38.dp) {
                Store.updateSettings { it.copy(aiKey = key, aiModel = model.ifBlank { it.aiModel }, aiBase = base, aiBridge = bridge) }
            }
        }
    }

}

@Composable
private fun ColumnScope.SecCalendars(st: AppState) {
    val s = st.settings
    var ics by remember(s.ics) { mutableStateOf(s.ics) }
    SectionHeader(tr("Calendars (ICS / CalDAV)", "Calendarios (ICS / CalDAV)"))
    Group {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp)) {
            Field(ics, { ics = it }, tr("https://server/calendar.ics\n(one URL per line; supports user:pass@ and tailnet hosts)", "https://servidor/calendario.ics\n(una URL por línea; admite usuario:clave@ y equipos de la tailnet)"),
                Modifier.fillMaxWidth().height(96.dp), size = 15.sp, singleLine = false, keyboard = KeyboardType.Uri)
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Txt(when {
                    st.calErr.isNotBlank() -> "Error: " + st.calErr
                    s.ics.isBlank() -> tr("No calendars", "Sin calendarios")
                    else -> tr("${st.cal.size} upcoming events", "${st.cal.size} eventos próximos")
                }, 13.sp, color = if (st.calErr.isNotBlank()) Ios.orange else Ios.label2, modifier = Modifier.weight(1f), maxLines = 2)
                Pill(tr("Save", "Guardar"), bg = Ios.card3, height = 36.dp) { Store.updateSettings { it.copy(ics = ics.trim()) } }
            }
            Spacer(Modifier.height(8.dp))
            Txt(tr("Google Calendar: open calendar.google.com → Settings → your calendar → \"Integrate calendar\" → copy the \"Secret address in iCal format\" and paste it here. Outlook/iCloud/Nextcloud: use their ICS or CalDAV export link.",
                "Google Calendar: abre calendar.google.com → Configuración → tu calendario → «Integrar el calendario» → copia la «Dirección secreta en formato iCal» y pégala aquí. Outlook/iCloud/Nextcloud: usa su enlace ICS o CalDAV."),
                13.sp, color = Ios.label2)
        }
    }

    // ---------------- Todoist
    var todo by remember(s.todoistToken) { mutableStateOf(s.todoistToken) }
    SectionHeader("Todoist")
    Group {
        GroupRow(tr("API token", "Token de API"), tr("Todoist → Settings → Integrations → Developer", "Todoist → Ajustes → Integraciones → Desarrollador")) {
            SecretField(todo, { todo = it.trim() }, if (s.todoistToken.isNotBlank()) tr("saved", "guardado") else tr("paste here", "pegar aquí"), Modifier.width(170.dp),
                onDone = { Store.updateSettings { it.copy(todoistToken = todo) } })
            Spacer(Modifier.width(8.dp))
            Txt("OK", 17.sp, color = Ios.orange, modifier = Modifier.tap { Store.updateSettings { it.copy(todoistToken = todo) } })
        }
        GroupRow(tr("Send new reminders to Todoist", "Enviar los recordatorios nuevos a Todoist")) {
            IosToggle(s.todoistPush) { v -> Store.updateSettings { it.copy(todoistPush = v) } }
        }
        GroupRow(
            tr("Status", "Estado"),
            when {
                s.todoistToken.isBlank() -> tr("Not connected", "Sin conectar")
                st.todoistErr.isNotBlank() -> "Error: " + st.todoistErr
                st.todoistSynced > 0 -> tr("Synced at ", "Sincronizado a las ") + Fmt.time(st.todoistSynced, s.use24h) +
                    " · " + tr("${st.tasks.count { it.source == "todoist" && !it.done }} tasks", "${st.tasks.count { it.source == "todoist" && !it.done }} tareas")
                else -> tr("Syncing…", "Sincronizando…")
            },
            divider = false,
        ) {
            if (s.todoistToken.isNotBlank()) Txt(tr("Sync now", "Sincronizar"), 17.sp, color = Ios.orange, modifier = Modifier.tap { Refresher.kickTodoist() })
        }
    }

}

@Composable
private fun ColumnScope.SecRemote(st: AppState) {
    val s = st.settings
    val ctx = LocalContext.current
    var token by remember(s.token) { mutableStateOf(s.token) }
    PhoneAccess(st)

    SectionHeader(tr("Remote control (Tailscale)", "Control remoto (Tailscale)"))
    Group {
        val ips = remember(st.calFetched) { RemoteServer.addresses() }
        val lan = ips.firstOrNull { !it.startsWith("100.") }
        val (tsIp, tsName) = TailscaleInfo.read(ctx)
        val host = tsName.substringBefore('.').ifBlank { tsIp.ifBlank { "rewake" } }
        GroupRow(tr("Web panel", "Panel web"), "http://$host:${s.port}" + if (tsIp.isNotBlank()) "  ·  http://$tsIp:${s.port}" else "")
        GroupRow(tr("MCP for AI agents", "MCP para agentes"), "http://$host:${s.port}/mcp")
        GroupRow(tr("Access token", "Token de acceso"), tr("Recommended. Asked for by the panel/app.", "Recomendado. Se pide en el panel/app.")) {
            SecretField(token, { token = it.trim() }, if (s.token.isNotBlank()) tr("saved", "guardado") else tr("no token", "sin token"), Modifier.width(170.dp),
                onDone = { Store.updateSettings { it.copy(token = token) } })
            Spacer(Modifier.width(8.dp))
            Txt("OK", 17.sp, color = Ios.orange, modifier = Modifier.tap { Store.updateSettings { it.copy(token = token) } })
        }
        GroupRow(tr("Allow local network", "Permitir red local"), if (lan != null) tr("In addition to Tailscale: http://$lan:${s.port}", "Además de Tailscale: http://$lan:${s.port}") else tr("In addition to Tailscale", "Además de Tailscale"), divider = false) {
            IosToggle(s.allowLan) { v -> Store.updateSettings { it.copy(allowLan = v) } }
        }
    }

}

@Composable
private fun ColumnScope.SecGeneral(st: AppState) {
    val s = st.settings
    val ctx = LocalContext.current
    SectionHeader(tr("System", "Sistema"))
    Group {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp)) {
            Txt(tr("Language", "Idioma"), 17.sp)
            Spacer(Modifier.height(8.dp))
            Segmented(listOf("auto" to tr("Automatic", "Automático"), "en" to "English", "es" to "Español"), s.language,
                { v -> Store.updateSettings { it.copy(language = v) } }, Modifier.fillMaxWidth())
        }
        Divider()
        var name by remember(s.deviceName) { mutableStateOf(s.deviceName) }
        GroupRow(tr("Name", "Nombre"), tr("Shown in the remote app's list of clocks", "Aparece en la lista de despertadores de la app remota")) {
            Field(name, { name = it.take(40) }, app.rewake.Api.name(ctx), Modifier.width(200.dp), align = TextAlign.End,
                onDone = { Store.updateSettings { it.copy(deviceName = name.trim()) } })
            if (name.trim() != s.deviceName) Txt("OK", 17.sp, color = Ios.orange, modifier = Modifier.tap { Store.updateSettings { it.copy(deviceName = name.trim()) } }.padding(start = 10.dp))
        }
        GroupRow("Wi-Fi", onClick = { ctx.startActivity(Intent(AndroidSettings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }) {
            ChevronIcon(Ios.label3, 16.dp)
        }
        GroupRow(tr("Android settings", "Ajustes de Android"), onClick = { ctx.startActivity(Intent(AndroidSettings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }) {
            ChevronIcon(Ios.label3, 16.dp)
        }
        GroupRow(tr("Version", "Versión"), tr("Rewake ${BuildConfig.VERSION_NAME} · no telemetry · weather by Open-Meteo", "Rewake ${BuildConfig.VERSION_NAME} · sin telemetría · tiempo de Open-Meteo"), divider = false)
    }
    TimeZoneGroup(st)
    LaunchedEffect(Unit) { sep() }
}

@Composable
private fun BatteryGroup(chargeLimit: Int) {
    val ctx = LocalContext.current
    // Own recomposition scope: the periodic refresh doesn't recompose the rest of Settings
    val bat by produceState(Battery.info(ctx), chargeLimit) {
        while (true) { value = Battery.info(ctx); delay(15_000) }
    }
    SectionHeader(tr("Always plugged in", "Siempre enchufada"))
    Group {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt("${bat.optInt("level")} %", 30.sp, weight = FontWeight.Bold)
                Spacer(Modifier.width(12.dp))
                Txt(bat.optString("state"), 16.sp, color = Ios.label2, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            Txt(tr("Charge limit", "Límite de carga"), 17.sp)
            Spacer(Modifier.height(8.dp))
            Segmented(
                listOf("50" to "50 %", "60" to "60 %", "70" to "70 %", "80" to "80 %", "90" to "90 %", "100" to tr("Full", "Completa")),
                chargeLimit.toString(),
                { v -> Store.updateSettings { it.copy(chargeLimit = v.toInt()) } },
                Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            Txt(tr("At the limit, charging stops and the tablet runs straight from the charger. Recommended: 60–80 %.", "Al llegar al límite se corta la carga y la tablet funciona directamente del cargador. Recomendado: 60–80 %."),
                13.sp, color = Ios.label2)
        }
    }
}

@Composable
private fun TimeField(value: String, onSave: (String) -> Unit) {
    var v by remember(value) { mutableStateOf(value) }
    val re = Regex("^([01]?\\d|2[0-3]):[0-5]\\d$")
    Field(v, {
        v = it.take(5)
        if (re.matches(v)) onSave(if (v.length == 4) "0$v" else v)
    }, "HH:MM", Modifier.width(90.dp), align = TextAlign.End, keyboard = KeyboardType.Number)
    if (!re.matches(v)) Txt(" !", 17.sp, color = Ios.red)
}

/** "Control it from your phone": QR codes for the web panel and the Android remote app. */
@Composable
private fun PhoneAccess(st: AppState) {
    val ctx = LocalContext.current
    val port = st.settings.port
    // ts.conf is refreshed by the root daemon every minute
    val ts by produceState(TailscaleInfo.read(ctx)) { while (true) { value = TailscaleInfo.read(ctx); delay(20_000) } }
    val (ip, name) = ts
    SectionHeader(tr("Control from your phone", "Contrólalo desde el móvil"))
    Group {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
            if (ip.isBlank()) {
                Txt(tr("Waiting for Tailscale… (the root service publishes the address every minute)",
                    "Esperando a Tailscale… (el servicio del sistema publica la dirección cada minuto)"), 15.sp, color = Ios.label2)
                return@Column
            }
            Txt(tr("1. Install Tailscale on your phone and sign in to the same account.\n2. Scan a code with the camera.",
                "1. Instala Tailscale en el móvil e inicia sesión con la misma cuenta.\n2. Escanea un código con la cámara."),
                15.sp, color = Ios.label2, lineHeight = 21.sp)
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                QrCard("http://$ip:$port", tr("Web panel", "Panel web"), tr("Any phone / PWA", "Cualquier móvil / PWA"))
                QrCard("http://$ip:$port/remote.apk", tr("Android app", "App Android"), "Rewake Remote")
            }
            Spacer(Modifier.height(12.dp))
            Txt("http://${name.substringBefore('.').ifBlank { ip }}:$port   ·   http://$ip:$port", 13.sp, color = Ios.label3)
        }
    }
}

@Composable
private fun QrCard(text: String, title: String, sub: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(16.dp)).background(androidx.compose.ui.graphics.Color.White).padding(10.dp)) {
            QrCode(text, 170.dp)
        }
        Spacer(Modifier.height(8.dp))
        Txt(title, 16.sp, weight = FontWeight.SemiBold)
        Txt(sub, 13.sp, color = Ios.label2)
    }
}


/** Offline voice + local LLM: download / select / delete models (kept out of the APK). */
@Composable
private fun VoiceAiGroup(st: AppState) {
    val ctx = LocalContext.current
    val s = st.settings
    val prog by app.rewake.Models.progress.collectAsState()
    SectionHeader(tr("Voice & AI (100 % offline)", "Voz e IA (100 % sin conexión)"))
    Group {
        Txt(tr("Tap the waveform button on the home screen and speak. Simple commands (alarms, timers, stopwatch, reminders) are resolved instantly on the tablet; the local model only handles the rest and sleeps when unused.",
            "Toca el botón de onda en la pantalla de inicio y habla. Las órdenes sencillas (alarmas, temporizadores, cronómetro, recordatorios) se resuelven al instante en la tablet; el modelo local solo se usa para el resto y se duerme cuando no se usa."),
            13.sp, color = Ios.label2, modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp), lineHeight = 18.sp)
        app.rewake.Models.all.forEach { m ->
            val installed = remember(prog, m.id) { app.rewake.Models.installed(ctx, m.id) }
            val p = prog[m.id]
            val ttsActive = m.kind == "tts" && installed && app.rewake.Models.ttsFor(ctx, m.lang == "es")?.id == m.id
            val active = m.kind == "stt" || s.llmModel == m.id || ttsActive
            GroupRow(
                (if (m.kind == "tts") "🔊 " else if (m.kind == "stt") "🎙 " else "🧠 ") + m.name + if (m.kind != "stt" && active && installed) "  ✓" else "",
                "${m.sizeMb} MB · " + m.note + when {
                    p != null && p in 0f..0.999f -> " · " + tr("downloading ", "descargando ") + "${(p * 100).toInt()} %"
                    p != null && p < 0f -> " · " + tr("download failed", "falló la descarga")
                    else -> ""
                },
            ) {
                when {
                    p != null && p in 0f..0.999f -> Txt("${(p * 100).toInt()} %", 15.sp, color = Ios.label2)
                    !installed -> Txt(tr("Download", "Descargar"), 15.sp, color = Ios.orange, modifier = Modifier.tap { app.rewake.Models.download(ctx, m.id) }.padding(8.dp))
                    else -> {
                        if (m.kind == "llm" && !active) Txt(tr("Use", "Usar"), 15.sp, color = Ios.orange,
                            modifier = Modifier.tap { Store.updateSettings { it.copy(llmModel = m.id) }; app.rewake.LocalLlm.stop() }.padding(8.dp))
                        if (m.kind == "tts" && !active) Txt(tr("Use", "Usar"), 15.sp, color = Ios.orange,
                            modifier = Modifier.tap { Store.updateSettings { it.copy(ttsVoice = m.id) }; app.rewake.Speech.release() }.padding(8.dp))
                        if (m.kind == "tts") Txt("▶", 15.sp, color = Ios.orange, modifier = Modifier.tap {
                            if (!active) Store.updateSettings { it.copy(ttsVoice = m.id) }
                            app.rewake.Speech.say(ctx, if (m.lang == "es") "Hola, soy tu despertador. Mañana te despierto a las 07:30." else "Hi, I'm your alarm clock. I'll wake you up tomorrow at 07:30.", m.lang == "es")
                        }.padding(8.dp))
                        Txt(tr("Delete", "Borrar"), 15.sp, color = Ios.red, modifier = Modifier.tap { app.rewake.LocalLlm.stop(); app.rewake.Models.delete(ctx, m.id) }.padding(8.dp))
                    }
                }
            }
        }
        GroupRow(tr("Language you speak", "Idioma en que le hablas"), tr("Picks the speech model and the voice; spoken answers use it too", "Elige el modelo de reconocimiento y la voz; las respuestas habladas también lo usan")) {
            Segmented(listOf("auto" to tr("App", "App"), "es" to "Español", "en" to "English"), s.voiceLang,
                { v -> Store.updateSettings { it.copy(voiceLang = v) } }, Modifier.widthIn(max = 330.dp))
        }
        GroupRow(tr("Spoken replies", "Responder en voz alta"), tr("Offline voice (Piper). Tap the screen to interrupt it.", "Voz sin conexión (Piper). Toca la pantalla para cortarla.")) {
            Segmented(listOf("voice" to tr("When I talk", "Si hablo"), "always" to tr("Always", "Siempre"), "off" to tr("Off", "No")), s.speak,
                { v -> Store.updateSettings { it.copy(speak = v) } }, Modifier.widthIn(max = 330.dp))
        }
        Column(Modifier.padding(horizontal = 18.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt(tr("Voice volume", "Volumen de la voz"), 17.sp, modifier = Modifier.weight(1f))
                Txt("${s.voiceVolume} %", 16.sp, color = Ios.label2)
                Txt(tr("Try", "Probar"), 16.sp, color = Ios.orange, weight = FontWeight.SemiBold, modifier = Modifier.tap {
                    app.rewake.Speech.say(ctx, tr("This is how loud I'll answer.", "Así de alto te responderé."))
                }.padding(start = 14.dp))
            }
            IosSlider(s.voiceVolume / 100f, { v -> Store.updateSettings { it.copy(voiceVolume = (v * 100).toInt().coerceIn(5, 100)) } }, Modifier.fillMaxWidth(), tint = Ios.orange)
        }
        Divider()
        GroupRow(tr("Whisper", "Susurrar"), tr("Quieter and slower during the night hours or when you speak softly", "Más bajo y despacio en horario nocturno o si le hablas bajito")) {
            IosToggle(s.whisper) { v -> Store.updateSettings { it.copy(whisper = v) } }
            Txt(tr("Try", "Probar"), 16.sp, color = Ios.orange, weight = FontWeight.SemiBold, modifier = Modifier.tap {
                app.rewake.Speech.say(ctx, tr("Good night. I'll wake you up at seven.", "Buenas noches. Te despierto a las siete."), whisper = true)
            }.padding(start = 14.dp))
        }
        GroupRow(tr("Ask before acting", "Pedir confirmación"), tr("Auto: when the local model guessed or something is deleted", "Auto: si el modelo local ha deducido algo o se va a borrar algo")) {
            Segmented(listOf("auto" to "Auto", "always" to tr("Always", "Siempre"), "never" to tr("Never", "Nunca")), s.confirm,
                { v -> Store.updateSettings { it.copy(confirm = v) } }, Modifier.widthIn(max = 330.dp))
        }
        GroupRow(tr("Keep conversations", "Guardar conversaciones"), tr("Past chats are in the assistant → History, then deleted", "Las anteriores están en el asistente → Historial; después se borran")) {
            Segmented(listOf("15" to tr("15 days", "15 días"), "30" to tr("30 days", "30 días")), s.chatKeepDays.toString(),
                { v -> Store.updateSettings { it.copy(chatKeepDays = v.toInt()) } }, Modifier.widthIn(max = 220.dp))
        }
        GroupRow(tr("Listen for the answer", "Escuchar la respuesta"), tr("After a spoken question, the mic re-opens by itself", "Tras una pregunta hablada, el micro se vuelve a abrir solo")) {
            IosToggle(s.followUp) { v -> Store.updateSettings { it.copy(followUp = v) } }
        }
        GroupRow(tr("Keep models loaded", "Mantener modelos cargados"),
            tr("Always: dormant in RAM (0 % CPU), instant answers · otherwise unloaded after idle time", "Siempre: en reposo en RAM (0 % CPU), respuesta inmediata · si no, se descargan tras ese tiempo")) {
            Segmented(listOf("0" to tr("Always", "Siempre"), "5" to "5 min", "15" to "15 min", "60" to "1 h"), s.llmIdleMin.toString(), { v ->
                Store.updateSettings { it.copy(llmIdleMin = v.toInt()) }
                if (v == "0") { app.rewake.LocalLlm.prepare(ctx); app.rewake.Voice.preload(ctx); app.rewake.Speech.preload(ctx) }
            }, Modifier.widthIn(max = 330.dp))
        }
        GroupRow(tr("CPU threads", "Hilos de CPU"), divider = false) {
            Stepper(s.llmThreads, { v -> Store.updateSettings { it.copy(llmThreads = v) }; app.rewake.LocalLlm.stop() }, 1..8, "")
        }
    }
}

/** Clock face: theme tiles (live mini previews), main colour and background swatches. */
@Composable
private fun ClockStyleGroup(st: AppState) {
    val s = st.settings
    val body = ClockStyle.body(s)
    val bg = ClockStyle.bg(s)
    Spacer(Modifier.height(14.dp))
    Group {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ClockStyle.themes.forEach { t ->
                val on = s.clockTheme == t.id
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.tap {
                    app.rewake.Haptics.click()
                    // a new theme starts from its own colours
                    Store.updateSettings { it.copy(clockTheme = t.id, clockBody = "", clockBg = "") }
                }) {
                    val tileBg = if (t.id == "ios") Color.Black else ClockStyle.color(if (on && s.clockBg.isNotBlank()) s.clockBg else t.bg)
                    Box(Modifier.size(150.dp, 104.dp).clip(RoundedCornerShape(16.dp)).background(tileBg)
                        .border(if (on) 2.5.dp else 0.8.dp, if (on) Ios.orange else Color.White.copy(alpha = 0.12f), RoundedCornerShape(16.dp)).padding(12.dp),
                        contentAlignment = Alignment.Center) {
                        ThemePreview(t.id, ClockStyle.color(if (on && s.clockBody.isNotBlank()) s.clockBody else t.body), Modifier.fillMaxSize())
                    }
                    Spacer(Modifier.height(6.dp))
                    Txt(tr(t.en, t.es), 14.sp, color = if (on) Ios.orange else Ios.label2, weight = FontWeight.Medium)
                }
            }
        }
        if (s.clockTheme != "ios") {
            Divider()
            Swatches(tr("Main colour", "Color principal"), ClockStyle.bodies, body) { hex -> Store.updateSettings { it.copy(clockBody = hex) } }
            Divider()
            Swatches(tr("Background", "Fondo"), ClockStyle.backgrounds, bg) { hex -> Store.updateSettings { it.copy(clockBg = hex) } }
            Divider()
            GroupRow(tr("Use on the always-on display", "Usar en la pantalla siempre visible"), tr("Always on black, moving slowly; red at night", "Siempre sobre negro, moviéndose despacio; rojo de noche"), divider = false) {
                IosToggle(s.clockAod) { v -> Store.updateSettings { it.copy(clockAod = v) } }
            }
        }
    }
}

@Composable
private fun Swatches(title: String, colors: List<String>, current: Color, onPick: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp)) {
        Txt(title, 17.sp)
        Spacer(Modifier.height(10.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            colors.forEach { hex ->
                val c = ClockStyle.color(hex)
                val on = c == current
                Box(Modifier.size(40.dp).clip(CircleShape).background(c)
                    .border(if (on) 3.dp else 1.dp, if (on) Ios.orange else Color.White.copy(alpha = 0.18f), CircleShape)
                    .tap { app.rewake.Haptics.click(); onPick(hex) })
            }
        }
    }
}

private fun widgetColor(id: String) = when (id) {
    "calendar" -> Ios.red; "reminders" -> Ios.orange; "weather" -> Ios.blue; "events" -> Ios.purple; else -> Ios.green
}

/** Mini schematic of a layout: rows of coloured blocks. */
@Composable
private fun LayoutThumb(layout: String, selected: Boolean, onClick: () -> Unit) {
    val rows = app.rewake.HomeWidget.parse(layout)
    Column(Modifier.size(132.dp, 96.dp).clip(RoundedCornerShape(14.dp)).background(Color.Black)
        .border(if (selected) 2.5.dp else 0.8.dp, if (selected) Ios.orange else Color.White.copy(alpha = 0.12f), RoundedCornerShape(14.dp))
        .tap(onClick = onClick).padding(8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        rows.forEach { r ->
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                r.forEach { id ->
                    Box(Modifier.weight(1f).fillMaxSize().clip(RoundedCornerShape(6.dp)).background(widgetColor(id).copy(alpha = 0.75f)), contentAlignment = Alignment.Center) {
                        val sym = when (id) { "calendar" -> "▦"; "reminders" -> "✓"; "weather" -> "☀"; "events" -> "◷"; else -> "≡" }
                        Txt(if (r.size > 1) sym else sym + " " + app.rewake.HomeWidget.name(id), 11.sp, color = Color.White, weight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
            }
        }
    }
}

/** Home screen: what opens first, and the widget layout (rows of widgets that share the width). */
@Composable
private fun HomeLayoutGroup(st: AppState) {
    val s = st.settings
    val rows = app.rewake.HomeWidget.parse(s.homeWidgets)
    fun save(r: List<List<String>>) = Store.updateSettings { it.copy(homeWidgets = app.rewake.HomeWidget.format(r).ifBlank { "weather" }) }
    var adding by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(-1) }
    Spacer(Modifier.height(14.dp))
    Group {
        GroupRow(tr("Layout", "Diseño"), tr("Split: for a case with a bar at 2/3 of the screen (clock | widgets)",
            "Dividido: para una carcasa con una barra a 2/3 de la pantalla (reloj | widgets)")) {
            Segmented(listOf("full" to tr("Full", "Completa"), "split" to tr("Split", "Dividida")), s.layout,
                { v -> Store.updateSettings { it.copy(layout = v) } }, Modifier.widthIn(max = 260.dp))
        }
        if (s.layout == "split") {
            GroupRow(tr("Bar position", "Posición de la barra"), tr("Pixels from 2/3 of the width", "Píxeles respecto a 2/3 del ancho")) {
                Stepper(s.splitOffset, { v -> Store.updateSettings { it.copy(splitOffset = v) } }, -80..80, " px")
            }
            GroupRow(tr("Bar width", "Ancho de la barra"), tr("7 mm ≈ 60 px on a Tab K10", "7 mm ≈ 60 px en una Tab K10")) {
                Stepper(s.splitWidth, { v -> Store.updateSettings { it.copy(splitWidth = v) } }, 20..140, " px")
            }
            GroupRow(tr("Calibration guide", "Guía de calibración"), tr("Red = must be under the bar, green = pane edges", "Rojo = debe quedar bajo la barra, verde = bordes de los paneles")) {
                IosToggle(s.splitGuide) { v -> Store.updateSettings { it.copy(splitGuide = v) } }
            }
        }
        Divider()
        GroupRow(tr("When it opens", "Al abrir"), tr("Swipe right on Home to leave only the clock; swipe left to bring the info back",
            "Desliza a la derecha en Inicio para dejar solo el reloj; a la izquierda vuelve la información")) {
            Segmented(listOf("home" to tr("Home", "Inicio"), "clock" to tr("Clock", "Reloj"), "last" to tr("Last used", "Último")), s.startView,
                { v -> Store.updateSettings { it.copy(startView = v) } }, Modifier.widthIn(max = 330.dp))
        }
        Divider()
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp)) {
            Txt(tr("Widget layout", "Disposición de widgets"), 17.sp)
            Spacer(Modifier.height(10.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                app.rewake.HomeWidget.presets.forEach { p ->
                    LayoutThumb(p, p == s.homeWidgets) { app.rewake.Haptics.click(); Store.updateSettings { it.copy(homeWidgets = p) } }
                }
            }
        }
        Divider()
        // row editor
        rows.forEachIndexed { ri, row ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Txt(tr("Row ", "Fila ") + (ri + 1), 15.sp, color = Ios.label2, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    if (ri > 0) Txt("↑", 20.sp, color = Ios.orange, modifier = Modifier.tap {
                        save(rows.toMutableList().also { java.util.Collections.swap(it, ri, ri - 1) }) }.padding(horizontal = 10.dp))
                    if (ri < rows.lastIndex) Txt("↓", 20.sp, color = Ios.orange, modifier = Modifier.tap {
                        save(rows.toMutableList().also { java.util.Collections.swap(it, ri, ri + 1) }) }.padding(horizontal = 10.dp))
                    if (rows.size > 1) Txt(tr("Remove", "Quitar"), 15.sp, color = Ios.red, modifier = Modifier.tap {
                        save(rows.filterIndexed { i, _ -> i != ri }) }.padding(start = 10.dp))
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    row.forEachIndexed { wi, id ->
                        Row(Modifier.height(40.dp).clip(RoundedCornerShape(50)).background(widgetColor(id).copy(alpha = 0.25f)).padding(horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            if (wi > 0) Txt("‹", 22.sp, color = Ios.label, modifier = Modifier.tap {
                                save(rows.mapIndexed { i, r -> if (i == ri) r.toMutableList().also { java.util.Collections.swap(it, wi, wi - 1) } else r }) }.padding(horizontal = 8.dp))
                            Txt(app.rewake.HomeWidget.name(id), 15.sp, weight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 6.dp))
                            if (wi < row.lastIndex) Txt("›", 22.sp, color = Ios.label, modifier = Modifier.tap {
                                save(rows.mapIndexed { i, r -> if (i == ri) r.toMutableList().also { java.util.Collections.swap(it, wi, wi + 1) } else r }) }.padding(horizontal = 8.dp))
                            if (rows.sumOf { it.size } > 1) Txt("✕", 14.sp, color = Ios.label2, modifier = Modifier.tap {
                                save(rows.mapIndexed { i, r -> if (i == ri) r.filterIndexed { j, _ -> j != wi } else r }) }.padding(horizontal = 8.dp))
                        }
                    }
                    if (row.size < 3) Box(Modifier.size(40.dp).clip(CircleShape).background(Ios.card3).tap { adding = if (adding == ri) -1 else ri },
                        contentAlignment = Alignment.Center) { PlusIcon(Ios.orange, 16.dp) }
                }
                if (adding == ri) {
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        app.rewake.HomeWidget.ids.forEach { id ->
                            Box(Modifier.height(36.dp).clip(RoundedCornerShape(50)).background(Ios.card3).tap {
                                save(rows.mapIndexed { i, r -> if (i == ri) r + id else r }); adding = -1
                            }.padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                                Txt("+ " + app.rewake.HomeWidget.name(id), 14.sp, color = widgetColor(id), weight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
            Divider()
        }
        if (rows.size < 3) GroupRow(tr("Add a row", "Añadir fila"), titleColor = Ios.orange, divider = false,
            onClick = { save(rows + listOf(listOf("upnext"))) })
    }
}

/** Which pages exist and in which order (swipe order after Home). Settings can't be hidden. */
@Composable
private fun PagesGroup(st: AppState) {
    val s = st.settings
    val entries = app.rewake.Page.entries(s.pages)
    fun save(e: List<Pair<String, Boolean>>) = Store.updateSettings { it.copy(pages = app.rewake.Page.format(e)) }
    SectionHeader(tr("Pages", "Páginas"))
    Group {
        GroupRow(app.rewake.Page.name(app.rewake.Page.CLOCK), tr("Before Home: swipe right to leave only the clock", "Antes de Inicio: desliza a la derecha para dejar solo el reloj")) {
            IosToggle(s.clockPage) { v -> Store.updateSettings { it.copy(clockPage = v, lastView = if (!v) "home" else it.lastView) } }
        }
        GroupRow(app.rewake.Page.name(app.rewake.Page.HOME), tr("Always there", "Siempre visible"))
        entries.forEachIndexed { i, (id, visible) ->
            GroupRow(app.rewake.Page.name(id), if (id == app.rewake.Page.SETTINGS) tr("Can't be hidden", "No se puede ocultar") else null,
                titleColor = if (visible) Ios.label else Ios.label3, divider = i < entries.lastIndex) {
                if (i > 0) Txt("↑", 22.sp, color = Ios.orange, modifier = Modifier.tap {
                    app.rewake.Haptics.click(); save(entries.toMutableList().also { java.util.Collections.swap(it, i, i - 1) }) }.padding(horizontal = 12.dp))
                if (i < entries.lastIndex) Txt("↓", 22.sp, color = Ios.orange, modifier = Modifier.tap {
                    app.rewake.Haptics.click(); save(entries.toMutableList().also { java.util.Collections.swap(it, i, i + 1) }) }.padding(horizontal = 12.dp))
                if (id != app.rewake.Page.SETTINGS) IosToggle(visible) { v -> save(entries.mapIndexed { j, e -> if (j == i) e.first to v else e }) }
            }
        }
    }
}
