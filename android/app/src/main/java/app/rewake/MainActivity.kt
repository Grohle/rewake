package app.rewake

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import android.app.KeyguardManager
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import app.rewake.ui.AgendaScreen
import app.rewake.ui.AlarmEditor
import app.rewake.ui.AlarmsScreen
import app.rewake.ui.AssistantPanel
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import app.rewake.ui.BackToClock
import app.rewake.ui.SplitGuide
import app.rewake.ui.SplitSidePane
import app.rewake.ui.EventEditor
import app.rewake.ui.CalendarScreen
import app.rewake.ui.BannerCard
import app.rewake.ui.IdleScreen
import app.rewake.ui.Ios
import app.rewake.ui.ReminderEditor
import app.rewake.ui.RingingScreen
import app.rewake.ui.SettingsScreen
import app.rewake.ui.StandbyScreen
import app.rewake.ui.SunriseScreen
import app.rewake.ui.TimersScreen
import app.rewake.ui.VoiceOverlay
import app.rewake.ui.WeatherScreen
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDateTime

/** Clock ticking every second, aligned to the real second. Read only where needed. */
@Composable
fun rememberNow(): State<LocalDateTime> = produceState(LocalDateTime.now()) {
    while (true) {
        value = LocalDateTime.now()
        delay(1000 - System.currentTimeMillis() % 1000 + 5)
    }
}

class MainActivity : ComponentActivity() {
    private lateinit var display: DisplayController
    private val lastTouch = mutableLongStateOf(System.currentTimeMillis())
    private var pager: PagerState? = null
    private var closeTop: (() -> Boolean)? = null
    private val ui = MainScope()
    private var swallow = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        display = DisplayController(this)
        RemoteService.start(this)
        Refresher.start()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        getSystemService(KeyguardManager::class.java)?.requestDismissKeyguard(this, null)
        setShowWhenLocked(true)
        setTurnScreenOn(true)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (closeTop?.invoke() == true) return
                pager?.let { p -> ui.launch { p.animateScrollToPage(Page.list(Store.s.settings).indexOf(Page.home(Store.s.settings, false)).coerceAtLeast(0)) } }
            }
        })
        setContent { Root() }
        immersive()
    }

    /** First touch while idle: wakes with a brightness ramp and never reaches the UI. */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            lastTouch.longValue = System.currentTimeMillis()
            if (display.touch()) {
                swallow = true
                return true
            }
        }
        if (swallow) {
            if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) swallow = false
            return true
        }
        return super.dispatchTouchEvent(ev)
    }

    @Composable
    private fun Root() {
        val st by Store.state.collectAsState()
        val now = rememberNow()
        val mode by display.mode
        // pages are ids; their order and visibility come from the settings
        val pages = remember(st.settings.pages, st.settings.clockPage) { Page.list(st.settings) }
        val pagesState = androidx.compose.runtime.rememberUpdatedState(pages)
        val pagerState = rememberPagerState(initialPage = remember { pages.indexOf(Page.home(Store.s.settings, true)).coerceAtLeast(0) }) { pagesState.value.size }
        fun indexOf(id: String) = pagesState.value.indexOf(id)
        // when the page list changes, stay on the same page (by id)
        var lastPageId by remember { mutableStateOf(pages.getOrNull(pagerState.currentPage) ?: Page.HOME) }
        LaunchedEffect(pages) {
            val i = pages.indexOf(lastPageId).takeIf { it >= 0 } ?: pages.indexOf(Page.HOME)
            if (i != pagerState.currentPage) pagerState.scrollToPage(i)
        }
        val voice by Voice.state.collectAsState()
        pager = pagerState
        val scope = rememberCoroutineScope()
        var editing by remember { mutableStateOf<Alarm?>(null) }
        val editorOpenState = remember { mutableStateOf(false) }
        val assistantOpenState = remember { mutableStateOf(false) }
        var editorOpen by editorOpenState
        val taskEditorState = remember { mutableStateOf(false) }
        var taskEditorOpen by taskEditorState
        var editingTask by remember { mutableStateOf<Task?>(null) }
        val eventEditorState = remember { mutableStateOf(false) }
        var eventEditorOpen by eventEditorState
        var editingEvent by remember { mutableStateOf<Event?>(null) }
        var eventDate by remember { mutableStateOf(java.time.LocalDate.now()) }
        var assistantOpen by assistantOpenState
        display.hold = editorOpen || taskEditorOpen || eventEditorOpen || assistantOpen || st.banner != null || st.thinking || voice.phase != Voice.Phase.IDLE
        closeTop = {
            when {
                st.banner != null -> { Store.transient { it.copy(banner = null) }; true }
                assistantOpen -> { assistantOpen = false; true }
                editorOpen -> { editorOpen = false; true }
                taskEditorOpen -> { taskEditorOpen = false; true }
                eventEditorOpen -> { eventEditorOpen = false; true }
                else -> false
            }
        }
        // Effects that don't recompose Root: observed with snapshotFlow
        // Haptic tick when the page changes
        LaunchedEffect(pagerState) {
            snapshotFlow { pagerState.settledPage }.collect { p ->
                Haptics.click()
                val id = pagesState.value.getOrNull(p) ?: return@collect
                lastPageId = id
                // remember whether the user left the full home or the clock-only view
                val v = when (id) { Page.HOME -> "home"; Page.CLOCK -> "clock"; else -> null }
                if (v != null && v != Store.s.settings.lastView) Store.updateSettings { it.copy(lastView = v) }
            }
        }
        LaunchedEffect(pagerState) {
            snapshotFlow { Triple(lastTouch.longValue, pagerState.currentPage, editorOpenState.value || assistantOpenState.value || taskEditorState.value || eventEditorState.value) }
                .collectLatest { (_, page, open) ->
                    val id = pagesState.value.getOrNull(page)
                    if (id != Page.HOME && id != Page.CLOCK && !open) { delay(60_000); pagerState.animateScrollToPage(indexOf(Page.home(Store.s.settings, false)).coerceAtLeast(0)) }
                }
        }
        LaunchedEffect(pagerState) {
            snapshotFlow { display.mode.value }.collect { m ->
                if (m == Mode.IDLE) {
                    editorOpenState.value = false; taskEditorState.value = false; eventEditorState.value = false; assistantOpenState.value = false
                    pagerState.scrollToPage(indexOf(Page.home(Store.s.settings, false)).coerceAtLeast(0))
                }
            }
        }

        // Split layout (a bar of the case divides the screen): everything below lives in the clock pane,
        // and a side pane with widgets + dock is drawn beyond the bar.
        val split = st.settings.layout == "split" &&
            androidx.compose.ui.platform.LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        var splitPage by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(split) { if (!split) splitPage = null }
        LaunchedEffect(Unit) {
            snapshotFlow { lastTouch.longValue to splitPage }.collectLatest { (_, p) -> if (p != null) { delay(60_000); splitPage = null } }
        }
        LaunchedEffect(Unit) { snapshotFlow { display.mode.value }.collect { if (it != Mode.ACTIVE) splitPage = null } }
        val dens = androidx.compose.ui.platform.LocalDensity.current
        // split layout, clock-only mode: 0 = clock + widgets, 1 = time in the big pane and the date in the small one.
        // Swipe right (either pane) to go to it, left to come back; it is remembered like the full layout's clock page.
        val splitFocus = remember { Animatable(if (Store.s.settings.lastView == "clock") 1f else 0f) }
        val splitSwipe = Modifier.pointerInput(Unit) {
            fun settle() {
                scope.launch {
                    val t = if (splitFocus.value > 0.5f) 1f else 0f
                    splitFocus.animateTo(t, spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow))
                    val v = if (t == 1f) "clock" else "home"
                    if (Store.s.settings.lastView != v) Store.updateSettings { it.copy(lastView = v) }
                }
            }
            detectHorizontalDragGestures(onDragEnd = { settle() }, onDragCancel = { settle() }) { change, dx ->
                change.consume()
                scope.launch { splitFocus.snapTo((splitFocus.value + dx / (size.width * 0.6f)).coerceIn(0f, 1f)) }
            }
        }
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black)) {
        val geo = app.rewake.splitGeo(st.settings, constraints.maxWidth)
        val paneMod = if (split) Modifier.width(with(dens) { geo.leftEnd.toDp() }).fillMaxHeight() else Modifier.fillMaxSize()
        Box(paneMod.background(Ios.bg)) {
            // All 5 pages are composed once and kept; each is a cached hardware layer
            // (texture): swiping only moves textures -> steady 60 fps.
            // iOS-style: the screen behind the assistant (voice overlay or chat sheet) is blurred.
            // The radius is read in the layer block only, so animating it never recomposes the pages.
            val blurOn = assistantOpen || voice.phase != Voice.Phase.IDLE
            val blurPx = remember { Animatable(0f) }
            LaunchedEffect(blurOn) { blurPx.animateTo(if (blurOn) 60f else 0f, tween(if (blurOn) 380 else 300)) }
            Box(Modifier.fillMaxSize().graphicsLayer {
                val r = blurPx.value
                renderEffect = if (r > 0.5f) BlurEffect(r, r, TileMode.Clamp) else null
            }) {
            // 1 on the clock-only page, 0 on the full home (read in draw lambdas only)
            val hasClock = pages.firstOrNull() == Page.CLOCK
            val focus = { if (!hasClock) 0f else 1f - (pagerState.currentPage + pagerState.currentPageOffsetFraction).coerceIn(0f, 1f) }
            val go: (String) -> Unit = { id ->
                if (split) splitPage = id
                else indexOf(id).takeIf { it >= 0 }?.let { i -> scope.launch { pagerState.animateScrollToPage(i) } }
            }
            val pageContent: @Composable (String, Boolean) -> Unit = { id, visible ->
                when (id) {
                    Page.ALARMS -> AlarmsScreen(st) { a -> Haptics.click(); editing = a; editorOpen = true }
                    Page.CALENDAR -> CalendarScreen(st, { ev, d -> Haptics.click(); editingEvent = ev; eventDate = d; eventEditorOpen = true },
                        { t -> Haptics.click(); editingTask = t; taskEditorOpen = true })
                    Page.TIMERS -> TimersScreen(st, visible)
                    Page.AGENDA -> AgendaScreen(st, now, { ev -> Haptics.click(); editingEvent = ev; eventDate = runCatching { java.time.LocalDate.parse(ev.date) }.getOrDefault(java.time.LocalDate.now()); eventEditorOpen = true }) { t ->
                        Haptics.click(); editingTask = t; taskEditorOpen = true }
                    Page.WEATHER -> WeatherScreen(st)
                    Page.SETTINGS -> SettingsScreen(st)
                    else -> Unit
                }
            }
            if (split) {
                // clock pane: the clock alone, or a page opened from the side pane's dock
                val p = splitPage
                if (p == null) Box(Modifier.fillMaxSize().then(splitSwipe)) {
                    StandbyScreen(st, now, go, onVoice = { Voice.start(this@MainActivity) },
                        onAssistant = { Haptics.heavy(); assistantOpen = true }, focus = { 1f })
                    app.rewake.ui.SplitClockInfo(st, now, Modifier.align(Alignment.BottomCenter).padding(bottom = 54.dp)
                        .graphicsLayer { alpha = 1f - splitFocus.value })
                }
                else {
                    pageContent(p, true)
                    BackToClock(Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp)) { splitPage = null }
                }
            } else {
            HorizontalPager(pagerState, Modifier.fillMaxSize(), beyondViewportPageCount = (pages.size - 1).coerceAtLeast(1), key = { pages.getOrElse(it) { "$it" } }) { page ->
                val id = pages.getOrNull(page) ?: Page.HOME
                Box(Modifier.fillMaxSize().graphicsLayer {
                    compositingStrategy = CompositingStrategy.Offscreen
                    // The home page does not slide towards the clock page (to its left): it stays put and morphs
                    // instead; the clock page itself is an empty touch surface. Towards the other pages it slides.
                    if (id == Page.HOME) translationX = -focus() * size.width
                }) {
                when (id) {
                    Page.HOME -> StandbyScreen(st, now, go,
                        onVoice = { Voice.start(this@MainActivity) }, onAssistant = { Haptics.heavy(); assistantOpen = true }, focus = focus)
                    Page.CLOCK -> Box(Modifier.fillMaxSize())
                    else -> pageContent(id, pagerState.currentPage == page)
                }
                }
            }
            PageDots(pagerState, hasClock, Modifier.align(Alignment.BottomCenter))
            }
            }
            AnimatedVisibility(editorOpen, enter = slideInVertically(spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)) { it }, exit = slideOutVertically(spring(dampingRatio = 1f, stiffness = Spring.StiffnessMedium)) { it }) {
                AlarmEditor(editing, st) { editorOpen = false }
            }
            AnimatedVisibility(taskEditorOpen, enter = slideInVertically(spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)) { it }, exit = slideOutVertically(spring(dampingRatio = 1f, stiffness = Spring.StiffnessMedium)) { it }) {
                ReminderEditor(editingTask) { taskEditorOpen = false }
            }
            AnimatedVisibility(eventEditorOpen, enter = slideInVertically(spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)) { it }, exit = slideOutVertically(spring(dampingRatio = 1f, stiffness = Spring.StiffnessMedium)) { it }) {
                EventEditor(editingEvent, eventDate) { eventEditorOpen = false }
            }
            AnimatedVisibility(assistantOpen, enter = EnterTransition.None, exit = ExitTransition.None) {
                AssistantPanel(st) { assistantOpen = false }
            }

            // Screen layers: idle / sunrise (above everything except the alarm)
            AnimatedVisibility(mode == Mode.IDLE && st.ringing == null, enter = fadeIn(tween(900)), exit = fadeOut(tween(350))) {
                IdleScreen(st, now, split)
            }
            AnimatedVisibility(mode == Mode.SUNRISE && st.ringing == null, enter = fadeIn(tween(1500)), exit = fadeOut(tween(500))) {
                SunriseScreen(st, display.sunrise, now)
            }
            // keep the last banner while it animates out
            val lastBanner = remember { mutableStateOf<Banner?>(null) }
            if (st.banner != null) lastBanner.value = st.banner
            AnimatedVisibility(st.banner != null, enter = EnterTransition.None, exit = ExitTransition.None) {
                lastBanner.value?.let { b -> BannerCard(b) { Store.transient { it.copy(banner = null) } } }
            }
            VoiceOverlay(st, compact = assistantOpen) { Haptics.click(); assistantOpen = true }
            st.ringing?.let { r ->
                RingingScreen(r, now, st.settings.use24h,
                    onSnooze = { m -> AlarmService.send(this@MainActivity, AlarmService.SNOOZE, m) },
                    onStop = { AlarmService.send(this@MainActivity, AlarmService.STOP) })
            }
        }
        if (split) {
            // side pane: dark while resting, at sunrise or while an alarm rings (the AOD lives in the clock pane only)
            AnimatedVisibility(mode == Mode.ACTIVE && st.ringing == null,
                Modifier.offset(x = with(dens) { geo.rightStart.toDp() }).width(with(dens) { (constraints.maxWidth - geo.rightStart).toDp() }).fillMaxHeight(),
                enter = fadeIn(tween(600)), exit = fadeOut(tween(400))) {
                val minute = remember(now.value.hour, now.value.minute) { now.value.withSecond(0).withNano(0) }
                val dateShown by remember { derivedStateOf { splitFocus.value > 0.5f } }
                Box(Modifier.fillMaxSize().then(splitSwipe)) {
                    SplitSidePane(st, minute, splitPage, Modifier.fillMaxSize().graphicsLayer {
                        val f = splitFocus.value
                        alpha = (1f - f * 1.6f).coerceIn(0f, 1f); translationX = f * 60.dp.toPx()
                    },
                        onOpen = { id -> splitPage = if (splitPage == id) null else id },
                        onVoice = { Voice.start(this@MainActivity) }, onAssistant = { Haptics.heavy(); assistantOpen = true })
                    app.rewake.ui.SplitDatePane(st, now, aod = false, Modifier.fillMaxSize().graphicsLayer {
                        val f = splitFocus.value
                        alpha = ((f - 0.25f) / 0.75f).coerceIn(0f, 1f); val sc = 0.92f + 0.08f * f; scaleX = sc; scaleY = sc
                    })
                    // while the date is shown, the faded widgets underneath must not take taps
                    if (dateShown) Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } })
                }
            }
            // always-on display: the time in the big pane, the date in the small one
            AnimatedVisibility(mode == Mode.IDLE && st.settings.aod && st.ringing == null,
                Modifier.offset(x = with(dens) { geo.rightStart.toDp() }).width(with(dens) { (constraints.maxWidth - geo.rightStart).toDp() }).fillMaxHeight(),
                enter = fadeIn(tween(900)), exit = fadeOut(tween(350))) {
                app.rewake.ui.SplitDatePane(st, now, aod = true, Modifier.fillMaxSize())
            }
            if (st.settings.splitGuide) SplitGuide(geo)
        }
        }
    }

    @Composable
    private fun PageDots(pagerState: PagerState, hasClock: Boolean, modifier: Modifier) {
        var visible by remember { mutableStateOf(true) }
        LaunchedEffect(pagerState) {
            snapshotFlow { lastTouch.longValue to pagerState.currentPage }.collectLatest {
                visible = true; delay(3500); visible = false
            }
        }
        val a by animateFloatAsState(if (visible) 1f else 0f, tween(400), label = "dots")
        Row(modifier.padding(bottom = 14.dp).graphicsLayer { alpha = a }, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            // home and clock-only share the first dot
            val shift = if (hasClock) 1 else 0
            val cur = (pagerState.currentPage - shift).coerceAtLeast(0)
            repeat(pagerState.pageCount - shift) { i -> Box(Modifier.size(8.dp).background(if (i == cur) Ios.label else Ios.label3, CircleShape)) }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (Store.s.ringing != null && (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)) {
            AlarmService.send(this, if (Store.s.ringing?.canSnooze == true) AlarmService.SNOOZE else AlarmService.STOP)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onResume() {
        super.onResume()
        UiState.resumed(true)
        immersive()
        display.start()
        Refresher.start()
    }

    override fun onPause() {
        UiState.resumed(false)
        display.stop()
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) immersive()
    }

    @Suppress("DEPRECATION")
    private fun immersive() {
        window.decorView
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let {
                it.hide(WindowInsets.Type.systemBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE)
        }
    }
}
