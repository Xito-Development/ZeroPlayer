@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package dev.xito.player.desktop

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.window.WindowDraggableArea
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import dev.chrisbanes.haze.hazeSource
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.Tray
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.ui.draganddrop.awtTransferable
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.awt.Cursor
import java.awt.datatransfer.DataFlavor
import java.awt.dnd.DnDConstants
import java.awt.dnd.DropTarget
import java.awt.dnd.DropTargetDropEvent
import java.io.File

private interface Dwm : com.sun.jna.Library { fun DwmSetWindowAttribute(hwnd: Pointer, attr: Int, value: IntByReference, size: Int): Int }

/** Esquinas redondeadas de Windows 11 aunque la ventana no tenga marco. */
private fun roundCorners(handle: Long) {
    if (!System.getProperty("os.name").lowercase().contains("win")) return
    runCatching { Native.load("dwmapi", Dwm::class.java).DwmSetWindowAttribute(Pointer(handle), 33, IntByReference(2), 4) }
}

fun main(args: Array<String>) {
    System.setProperty("skiko.renderApi", System.getProperty("skiko.renderApi") ?: if (System.getProperty("os.name").lowercase().contains("win")) "DIRECT3D" else "OPENGL")
    // Los diálogos de Windows (elegir carpeta) con el aspecto del sistema, no el gris antiguo de Java.
    runCatching { javax.swing.UIManager.setLookAndFeel(javax.swing.UIManager.getSystemLookAndFeelClassName()) }
    PlayLog.start()
    application {
        // Abre la ventana donde y como la dejaste (si esa pantalla sigue conectada).
        val saved = remember {
            Settings.windowBounds()?.takeIf { b ->
                b[2] >= 820 && b[3] >= 560 && runCatching {
                    java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.any { it.defaultConfiguration.bounds.intersects(java.awt.Rectangle(b[0] + 40, b[1] + 10, b[2] - 80, 60)) }
                }.getOrDefault(false)
            }
        }
        val state = rememberWindowState(
            placement = if (saved?.get(4) == 1) WindowPlacement.Maximized else WindowPlacement.Floating,
            size = saved?.let { DpSize(it[2].dp, it[3].dp) } ?: DpSize(1200.dp, 780.dp),
            position = saved?.let { WindowPosition(it[0].dp, it[1].dp) } ?: WindowPosition(Alignment.Center),
        )
        LaunchedEffect(state) {
            androidx.compose.runtime.snapshotFlow { Triple(state.position, state.size, state.placement) }.collectLatest { (pos, size, pl) ->
                delay(500)
                when {
                    pl == WindowPlacement.Floating && pos is WindowPosition.Absolute ->
                        Settings.saveWindow(pos.x.value.toInt(), pos.y.value.toInt(), size.width.value.toInt(), size.height.value.toInt(), false)
                    pl == WindowPlacement.Maximized -> Settings.windowBounds()?.let { b -> Settings.saveWindow(b[0], b[1], b[2], b[3], true) }
                        ?: Settings.saveWindow(100, 80, 1200, 780, true)
                }
            }
        }
        // 2.23 · La sección al abrir: la elegida en Ajustes o donde lo dejaste.
        var section by remember {
            val start = Settings.values.value.startSection
            mutableStateOf(System.getProperty("zp.section")?.let { s -> Section.entries.firstOrNull { it.name == s } }
                ?: if (start < 0) Settings.lastSection()?.let { n -> Section.entries.firstOrNull { it.name == n && it != Section.SETTINGS } } ?: Section.VIDEOS
                else Section.entries.getOrElse(start) { Section.VIDEOS })
        }
        LaunchedEffect(section) { if (section != Section.SETTINGS) Settings.saveLastSection(section.name) }
        // Bandeja del sistema (junto al reloj): si se cierra con algo sonando y está activado, la ventana se esconde.
        var windowVisible by remember { mutableStateOf(true) }
        val tray = androidx.compose.ui.window.rememberTrayState()
        var view by remember { mutableStateOf<String?>(null) } // "video" | "music"
        var onboarding by remember { mutableStateOf(!Settings.values.value.onboarded && System.getProperty("zp.nosplash") == null) }
        var splash by remember { mutableStateOf(!onboarding && System.getProperty("zp.nosplash") == null) }
        val scope = rememberCoroutineScope()
        val engine by Engine.state.collectAsState()
        val fullscreen = state.placement == WindowPlacement.Fullscreen
        fun quit() { Engine.release(); exitApplication() }
        fun close() {
            val st = Engine.state.value
            if (Settings.values.value.closeToTray && st.current != null && st.playing && !st.isVideo) {
                windowVisible = false
                tray.sendNotification(androidx.compose.ui.window.Notification("ZeroPlayer", t("Sigue sonando aquí. Haz clic en el icono para volver.", "Still playing here. Click the icon to come back.")))
            } else quit()
        }
        fun toggleFullscreen() { state.placement = if (fullscreen) WindowPlacement.Floating else WindowPlacement.Fullscreen }
        fun play(items: List<Item>, i: Int) { Engine.playQueue(items, i); view = if (items[i].video) "video" else view }
        fun playUrl(url: String) { Jam.codeFrom(url)?.let { Jam.join(it); return }; if (url.isBlank() || !Resolver.isSafeWebUrl(url)) return; Engine.playQueue(listOf(Item(url, url, null, video = true, remote = true)), 0); view = "video" }
        fun openFile(f: File) { Library.itemFor(f)?.let { play(listOf(it), 0) } }
        /** Lo que se suelta en la ventana: archivos, carpetas, subtítulos o un enlace. */
        fun dropped(files: List<File>, text: String?) {
            // En «Enviar archivos»: a la lista para enviar.
            if (section == Section.TRANSFER && files.isNotEmpty()) { Transfer.dropped.value = files; return }
            // Un archivo de subtítulos sobre un vídeo que se está viendo: se añade a ese vídeo.
            val subs = files.filter { it.extension.lowercase() in setOf("srt", "ass", "ssa", "vtt", "sub") }
            if (subs.isNotEmpty() && Engine.state.value.current != null) { Engine.addSubtitle(subs.first()); Engine.notices.tryEmit(t("Subtítulos añadidos", "Subtitles added")); return }
            // Una carpeta arrastrada: todo lo que haya dentro, en orden.
            val items = files.flatMap { f -> if (f.isDirectory) f.walkTopDown().maxDepth(3).filter { it.isFile }.toList().sortedBy { naturalKey(it.name) } else listOf(f) }.mapNotNull { Library.itemFor(it) }
            if (items.isNotEmpty()) { play(items, 0); return }
            // Un enlace (desde el navegador, por ejemplo).
            val url = text?.let { Regex("""https?://\S+""").find(it)?.value }
            if (url != null) playUrl(url) else if (files.isNotEmpty()) Engine.notices.tryEmit(t("Ese archivo no se puede reproducir", "That file can't be played"))
        }
        var dragging by remember { mutableStateOf(false) }
        /** Abrir uno o varios archivos con la ventana de Windows (varios: en lista, en orden). */
        fun openPicked() { val items = pickFiles().sortedBy { naturalKey(it.name) }.mapNotNull { Library.itemFor(it) }; if (items.isNotEmpty()) play(items, 0) }
        var pip by remember { mutableStateOf(false) }
        var help by remember { mutableStateOf(false) }
        // Mini ventana flotante: con vídeo, el vídeo; con música, una tarjeta con la carátula y los controles.
        fun enterPip() { if (engine.current != null) { pip = true; if (engine.isVideo) view = "video"; if (fullscreen) state.placement = WindowPlacement.Floating; state.isMinimized = true } }
        fun leavePip() { pip = false; state.isMinimized = false; if (engine.isVideo) view = "video" }
        fun pasteLink() {
            val text = runCatching { java.awt.Toolkit.getDefaultToolkit().systemClipboard.getData(DataFlavor.stringFlavor) as? String }.getOrNull()?.trim().orEmpty()
            if (text.startsWith("http://") || text.startsWith("https://")) playUrl(text)
            else Engine.notices.tryEmit(t("No hay ningún enlace copiado", "There's no link on the clipboard"))
        }

        val cfg by Settings.values.collectAsState()
        val es by Engine.state.collectAsState()
        if (cfg.closeToTray || cfg.trackToasts || !windowVisible) {
            Tray(
                icon = logoBitmap?.let { BitmapPainter(it) } ?: androidx.compose.ui.graphics.painter.ColorPainter(Color(0xFF19C37D)),
                state = tray,
                tooltip = es.current?.let { "${es.title}${es.artist?.let { a -> " · $a" } ?: ""}" } ?: "ZeroPlayer",
                onAction = { windowVisible = true; state.isMinimized = false },
                menu = {
                    if (es.current != null) {
                        Item(if (es.playing) t("Pausar", "Pause") else t("Reproducir", "Play"), onClick = { Engine.toggle() })
                        Item(t("Siguiente", "Next"), onClick = { Engine.next() })
                        Item(t("Anterior", "Previous"), onClick = { Engine.previous() })
                        Separator()
                    }
                    Item(t("Abrir ZeroPlayer", "Open ZeroPlayer"), onClick = { windowVisible = true; state.isMinimized = false })
                    Item(t("Salir", "Quit"), onClick = { quit() })
                },
            )
        }
        // Aviso de Windows al empezar cada canción (solo si la ventana no está delante).
        LaunchedEffect(Unit) {
            var lastKey: String? = null
            Engine.state.collectLatest { st ->
                val k = st.current?.key
                if (k != null && k != lastKey && !st.resolving && st.title.isNotBlank()) {
                    val first = lastKey == null
                    lastKey = k
                    val focused = windowVisible && !state.isMinimized && java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow != null
                    if (!first && Settings.values.value.trackToasts && !st.isVideo && !focused)
                        tray.sendNotification(androidx.compose.ui.window.Notification(st.title, st.artist ?: "ZeroPlayer"))
                }
            }
        }

        Window(
            onCloseRequest = ::close, state = state, title = "ZeroPlayer", undecorated = true, resizable = true, visible = windowVisible,
            icon = logoBitmap?.let { BitmapPainter(it) },
            onKeyEvent = { e ->
                if (e.type != KeyEventType.KeyDown) return@Window false
                // Atajos que funcionan en toda la app.
                if (e.isCtrlPressed && e.key == Key.O) { openPicked(); return@Window true }
                if (e.isCtrlPressed && e.key == Key.V && view == null) { pasteLink(); return@Window true }
                if (e.key == Key.F1 || (e.key == Key.Slash && e.isShiftPressed)) { help = !help; return@Window true }
                if (help && e.key == Key.Escape) { help = false; return@Window true }
                // El resto, solo con el reproductor abierto, para no robar teclas (como el espacio) a los cuadros de texto.
                if (engine.current == null || view == null || e.isCtrlPressed || e.isAltPressed) return@Window false
                val digit = listOf(Key.Zero, Key.One, Key.Two, Key.Three, Key.Four, Key.Five, Key.Six, Key.Seven, Key.Eight, Key.Nine).indexOf(e.key)
                if (digit >= 0) { Engine.seekPercent(digit * 10); return@Window true }
                val rates = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)
                when (e.key) {
                    Key.Spacebar, Key.K -> { Engine.toggle(); true }
                    Key.DirectionRight, Key.L -> { Engine.seekBy(if (e.isShiftPressed) 60_000 else 10_000); true }
                    Key.DirectionLeft, Key.J -> { Engine.seekBy(if (e.isShiftPressed) -60_000 else -10_000); true }
                    Key.DirectionUp -> { Engine.setVolume(engine.volume + 5); true }
                    Key.DirectionDown -> { Engine.setVolume(engine.volume - 5); true }
                    Key.F -> { if (view == "video") toggleFullscreen(); true }
                    Key.M -> { Engine.toggleMute(); true }
                    Key.N -> { Engine.next(); true }
                    Key.P -> { Engine.previous(); true }
                    Key.LeftBracket -> { Engine.setRate(rates.lastOrNull { it < engine.rate - 0.01f } ?: rates.first()); Engine.notices.tryEmit(t("Velocidad", "Speed") + " ${Engine.state.value.rate}×"); true }
                    Key.RightBracket -> { Engine.setRate(rates.firstOrNull { it > engine.rate + 0.01f } ?: rates.last()); Engine.notices.tryEmit(t("Velocidad", "Speed") + " ${Engine.state.value.rate}×"); true }
                    Key.S -> { if (engine.isVideo) Engine.snapshot(); true }
                    Key.I -> { if (view == "video") enterPip(); true }
                    Key.Escape -> { if (fullscreen) state.placement = WindowPlacement.Floating else if (view != null) view = null; true }
                    else -> false
                }
            },
        ) {
            LaunchedEffect(Unit) {
                roundCorners(window.windowHandle)
                window.minimumSize = java.awt.Dimension(820, 560)
                // VLC arranca en segundo plano: la ventana responde desde el primer momento.
                Engine.initAsync()
                // 2.26: la cola de música de la última vez (en pausa) y tus dispositivos.
                Engine.restoreSession()
                Devices.start()
                MediaKeys.start()
                args.firstOrNull()?.let { a -> if (a.contains("://")) playUrl(a) else openFile(File(a)) }
                launch { Library.scan() }
                launch { Resolver.selfUpdate(); Resolver.readVersion() }
                if (Settings.values.value.autoUpdate) { delay(4000); Updater.check() }
            }
            // Al volver de la mini ventana, la ventana principal se pone delante.
            LaunchedEffect(pip) { if (!pip) runCatching { window.toFront(); window.requestFocus() } }
            // Al minimizar con algo sonando (si está activado en Ajustes), sigue en la mini ventana.
            LaunchedEffect(state.isMinimized) { if (state.isMinimized && !pip && Settings.values.value.autoPip && engine.playing && engine.current != null) enterPip() }
            LaunchedEffect(Unit) { if (Settings.values.value.rpc) DiscordRpc.start() }
            // Recibir archivos por la wifi mientras la app está abierta.
            LaunchedEffect(Unit) { Transfer.start() }
            // Deja listo lo que YouTube pide antes del primer vídeo.
            LaunchedEffect(Unit) { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { FastYouTube.warmUp() } }
            IncomingTransferDialog()
            DevicesAskDialog()
            LaunchedEffect(windowVisible, state.isMinimized) { Devices.onForeground(windowVisible && !state.isMinimized) }
            LaunchedEffect(Unit) { Devices.trayMsg.collect { (a, b) -> tray.sendNotification(androidx.compose.ui.window.Notification(a, b)) } }
            val settings by Settings.values.collectAsState()
            fun toggleMax() { state.placement = if (state.placement == WindowPlacement.Maximized) WindowPlacement.Floating else WindowPlacement.Maximized }
            // Botones de ventana: los de Windows (arriba a la derecha) o, si se elige en Ajustes, los de macOS (arriba a la izquierda).
            val lights: @Composable () -> Unit = { if (settings.macButtons) TrafficLights(::close, { window.isMinimized = true }, ::toggleMax) }
            val captions: @Composable (Color) -> Unit = { tint -> if (!settings.macButtons) WindowButtons(::close, { window.isMinimized = true }, ::toggleMax, state.placement == WindowPlacement.Maximized, tint = tint) }
            ZeroTheme {
                androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
                val haze = dev.chrisbanes.haze.rememberHazeState()
                androidx.compose.runtime.CompositionLocalProvider(LocalHaze provides haze) {
                // Arrastrar y soltar: archivos, carpetas o enlaces en cualquier parte de la ventana.
                val dropTarget = remember {
                    object : androidx.compose.ui.draganddrop.DragAndDropTarget {
                        override fun onEntered(event: androidx.compose.ui.draganddrop.DragAndDropEvent) { dragging = true }
                        override fun onExited(event: androidx.compose.ui.draganddrop.DragAndDropEvent) { dragging = false }
                        override fun onEnded(event: androidx.compose.ui.draganddrop.DragAndDropEvent) { dragging = false }
                        override fun onDrop(event: androidx.compose.ui.draganddrop.DragAndDropEvent): Boolean {
                            dragging = false
                            val tr = event.awtTransferable
                            val files = runCatching { (tr.getTransferData(DataFlavor.javaFileListFlavor) as List<*>).filterIsInstance<File>() }.getOrDefault(emptyList())
                            val text = if (files.isEmpty()) runCatching { tr.getTransferData(DataFlavor.stringFlavor) as? String }.getOrNull() else null
                            dropped(files, text)
                            return files.isNotEmpty() || text != null
                        }
                    }
                }
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).border(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    .dragAndDropTarget(shouldStartDragAndDrop = { true }, target = dropTarget)) {
                    // 2.23 · Luz ambiente: un resplandor suave del color de la app (o de la carátula) arriba a la derecha.
                    val glow = MaterialTheme.colorScheme.primary
                    val glowA by androidx.compose.animation.core.animateFloatAsState(if (engine.playing) 0.16f else 0.09f, androidx.compose.animation.core.tween(1200))
                    Box(Modifier.fillMaxSize().drawBehind {
                        drawRect(androidx.compose.ui.graphics.Brush.radialGradient(listOf(glow.copy(alpha = glowA), Color.Transparent), center = androidx.compose.ui.geometry.Offset(size.width * 0.88f, -size.height * 0.05f), radius = size.width * 0.65f))
                        drawRect(androidx.compose.ui.graphics.Brush.radialGradient(listOf(glow.copy(alpha = glowA * 0.45f), Color.Transparent), center = androidx.compose.ui.geometry.Offset(size.width * 0.1f, size.height * 1.05f), radius = size.width * 0.5f))
                    })
                    Row(Modifier.fillMaxSize()) {
                        WindowDraggableArea(Modifier.fillMaxHeight()) { Sidebar(section, { section = it; view = if (view == "music") null else view }, lights) { openPicked() } }
                        Box(Modifier.weight(1f).fillMaxHeight()) {
                            WindowDraggableArea(Modifier.fillMaxWidth().height(32.dp)) { Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures(onDoubleTap = { toggleMax() }) }) }
                            AnimatedContent(section, transitionSpec = {
                                // Hacia abajo en la barra lateral, la sección entra desde abajo; hacia arriba, desde arriba.
                                val dir = if (targetState.ordinal > initialState.ordinal) 1 else -1
                                (fadeIn(tween(240, delayMillis = 60)) + slideInVertically(spring(dampingRatio = 0.85f, stiffness = 380f)) { dir * it / 14 } + scaleIn(tween(300), initialScale = 0.985f)) togetherWith
                                    (fadeOut(tween(130)) + slideOutVertically(tween(220)) { -dir * it / 24 })
                            }, modifier = Modifier.hazeSource(haze).onPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Move, androidx.compose.ui.input.pointer.PointerEventPass.Initial) { e ->
                                // El brillo del cristal sigue al ratón.
                                val p = e.changes.firstOrNull()?.position ?: return@onPointerEvent
                                if (size.width > 0 && size.height > 0) GlassLight.pos.value = androidx.compose.ui.geometry.Offset(p.x / size.width, p.y / size.height)
                            }) { sec ->
                                when (sec) {
                                    Section.VIDEOS -> VideosScreen(::play)
                                    Section.MUSIC -> MusicScreen(::play)
                                    Section.TV -> LiveTvScreen(::play)
                                    Section.YTMUSIC -> YtMusicScreen { l, i -> play(l, i) }
                                    Section.INTERNET -> InternetScreen(::playUrl) { l, i -> play(l, i) }
                                    Section.TRANSFER -> TransferScreen()
                                    Section.SETTINGS -> SettingsScreen()
                                }
                            }
                            // Barra de música abajo; si suena un vídeo, un acceso para volver a él.
                            androidx.compose.animation.AnimatedVisibility(engine.current != null && view == null, Modifier.align(Alignment.BottomCenter), enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
                                MiniPlayer({ view = if (engine.isVideo) "video" else "music" }, onPip = ::enterPip)
                            }
                            // Vídeo y música a la vez: en el borde, lo que quedó guardado para cambiar con un clic.
                            val parked by Engine.parked.collectAsState()
                            androidx.compose.animation.AnimatedVisibility(parked != null && engine.current != null && view == null, Modifier.align(Alignment.BottomEnd).padding(bottom = 112.dp),
                                enter = androidx.compose.animation.slideInHorizontally(spring(dampingRatio = 0.7f, stiffness = 320f)) { it } + fadeIn(),
                                exit = androidx.compose.animation.slideOutHorizontally(tween(220)) { it } + fadeOut()) {
                                ParkedChip()
                            }
                        }
                    }
                    AnimatedVisibility(view == "music", enter = slideInVertically(tween(380)) { it } + fadeIn(), exit = slideOutVertically(tween(320)) { it } + fadeOut()) {
                        NowPlaying { view = null }
                    }
                    AnimatedVisibility(view == "video", enter = scaleIn(initialScale = 0.94f) + fadeIn(tween(250)), exit = fadeOut(tween(200))) {
                        Box(Modifier.fillMaxSize()) {
                            VideoView(fullscreen, ::toggleFullscreen, { if (fullscreen) state.placement = WindowPlacement.Floating; view = null }, lights, captions, pip, ::enterPip) { help = true }
                            if (!fullscreen) WindowDraggableArea(Modifier.align(Alignment.TopCenter).padding(start = 420.dp, end = 160.dp).fillMaxWidth().height(36.dp)) { Box(Modifier.fillMaxSize()) }
                        }
                    }
                    UpdateCard(Modifier.align(Alignment.BottomEnd))
                    HandoffOfferCard(Modifier.align(Alignment.BottomCenter).padding(bottom = if (engine.current != null && view == null) 96.dp else 0.dp))
                    JamPanel()
                    DevicesPanel()
                    androidx.compose.animation.AnimatedVisibility(onboarding, enter = fadeIn(), exit = fadeOut(tween(400)) + androidx.compose.animation.scaleOut(targetScale = 1.04f)) {
                        Box(Modifier.fillMaxSize()) {
                            Onboarding { onboarding = false }
                            WindowDraggableArea(Modifier.fillMaxWidth().height(40.dp).padding(start = 90.dp)) { Box(Modifier.fillMaxSize()) }
                            Box(Modifier.padding(16.dp)) { lights() }
                        }
                    }
                    Toast(if (view == "video") Modifier.align(Alignment.TopCenter).padding(top = 64.dp) else Modifier.align(Alignment.BottomCenter).padding(bottom = if (engine.current != null && view == null) 110.dp else 40.dp))
                    if (help) ShortcutsHelp { help = false }
                    if (!fullscreen && view != "video") Box(Modifier.align(Alignment.TopEnd)) { captions(if (view == "music") Color.White else MaterialTheme.colorScheme.onSurface) }
                    // Al arrastrar algo encima: aviso de que se puede soltar.
                    androidx.compose.animation.AnimatedVisibility(dragging, enter = fadeIn(tween(150)), exit = fadeOut(tween(150))) { DropOverlay(section == Section.TRANSFER) }
                    if (splash) SplashAnimation { splash = false }
                    if (state.placement == WindowPlacement.Floating) ResizeGrips(state.size) { state.size = it }
                }
                }
                }
            }
        }
        if (pip) {
            val r = remember { runCatching { java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds }.getOrNull() }
            val ratio = if (engine.videoW > 0 && engine.videoH > 0) engine.videoW.toFloat() / engine.videoH else 16f / 9f
            val musicPip = !engine.isVideo
            val w = if (musicPip) 380 else 420; val h = if (musicPip) 132 else (w / ratio).toInt().coerceIn(180, 520)
            val pipState = rememberWindowState(size = DpSize(w.dp, h.dp),
                position = r?.let { WindowPosition((it.x + it.width - w - 24).dp, (it.y + it.height - h - 24).dp) } ?: WindowPosition(Alignment.BottomEnd))
            Window(onCloseRequest = ::leavePip, state = pipState, title = "ZeroPlayer", undecorated = true, alwaysOnTop = true, resizable = true, icon = logoBitmap?.let { BitmapPainter(it) },
                onKeyEvent = { e -> if (e.type == KeyEventType.KeyDown && e.key == Key.Spacebar) { Engine.toggle(); true } else if (e.type == KeyEventType.KeyDown && e.key == Key.Escape) { leavePip(); true } else false }) {
                LaunchedEffect(Unit) { roundCorners(window.windowHandle); window.minimumSize = java.awt.Dimension(240, 135) }
                // Si el vídeo se cierra, la mini ventana también.
                LaunchedEffect(engine.current) { if (engine.current == null) pip = false }
                ZeroTheme {
                    WindowDraggableArea(Modifier.fillMaxSize()) {
                        if (musicPip) MusicPipContent(::leavePip) { pip = false; state.isMinimized = false }
                        else PipContent(::leavePip) { pip = false; Engine.pause(); state.isMinimized = false }
                    }
                }
            }
        }
    }
}

/** Aviso flotante breve (por ejemplo "Continuando donde lo dejaste"). */
@Composable
private fun Toast(modifier: Modifier) {
    var text by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { Engine.notices.collectLatest { text = it; delay(2600); text = null } }
    AnimatedVisibility(text != null, modifier, enter = fadeIn() + slideInVertically { it / 2 }, exit = fadeOut()) {
        var last by remember { mutableStateOf("") }
        text?.let { last = it }
        Text(last, Modifier.shadow(16.dp, RoundedCornerShape(50)).clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.inverseSurface).padding(horizontal = 18.dp, vertical = 10.dp),
            color = MaterialTheme.colorScheme.inverseOnSurface, style = MaterialTheme.typography.labelLarge)
    }
}

/** Bordes para cambiar el tamaño de la ventana sin marco (derecha, abajo y esquina). */
@Composable
private fun BoxScope.ResizeGrips(size: DpSize, onResize: (DpSize) -> Unit) {
    val density = LocalDensity.current
    val current by rememberUpdatedState(size)
    @Composable
    fun grip(mod: Modifier, cursor: Int, dx: Boolean, dy: Boolean) {
        Box(mod.pointerHoverIcon(PointerIcon(Cursor(cursor))).pointerInput(Unit) {
            detectDragGestures { change, d ->
                change.consume()
                with(density) { onResize(DpSize((current.width + if (dx) d.x.toDp() else 0.dp).coerceAtLeast(820.dp), (current.height + if (dy) d.y.toDp() else 0.dp).coerceAtLeast(560.dp))) }
            }
        })
    }
    grip(Modifier.align(Alignment.CenterEnd).width(5.dp).fillMaxHeight(), Cursor.E_RESIZE_CURSOR, true, false)
    grip(Modifier.align(Alignment.BottomCenter).height(5.dp).fillMaxWidth(), Cursor.S_RESIZE_CURSOR, false, true)
    grip(Modifier.align(Alignment.BottomEnd).size(14.dp), Cursor.SE_RESIZE_CURSOR, true, true)
}


/** Capa al arrastrar archivos o enlaces sobre la ventana. */
@Composable
private fun DropOverlay(transfer: Boolean) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)).padding(28.dp), contentAlignment = Alignment.Center) {
        val c = MaterialTheme.colorScheme.primary
        Box(Modifier.fillMaxSize().clip(RoundedCornerShape(28.dp)).background(c.copy(alpha = 0.10f))
            .border(3.dp, c, RoundedCornerShape(28.dp)), contentAlignment = Alignment.Center) {
            androidx.compose.foundation.layout.Column(horizontalAlignment = Alignment.CenterHorizontally) {
                androidx.compose.material3.Icon(if (transfer) androidx.compose.material.icons.Icons.Rounded.Upload else androidx.compose.material.icons.Icons.Rounded.PlayCircle, null, Modifier.size(72.dp), tint = c)
                Text(if (transfer) t("Suelta para añadir a la lista de envío", "Drop to add to the send list") else t("Suelta para reproducir", "Drop to play"),
                    Modifier.padding(top = 14.dp), style = MaterialTheme.typography.headlineSmall, color = Color.White)
                if (!transfer) Text(t("Vídeos, música, carpetas, subtítulos o enlaces", "Videos, music, folders, subtitles or links"),
                    Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.75f))
            }
        }
    }
}
