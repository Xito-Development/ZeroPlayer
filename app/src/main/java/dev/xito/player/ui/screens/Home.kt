package dev.xito.player.ui.screens

import kotlinx.coroutines.launch
import dev.xito.player.ui.components.VideoSessionBar
import dev.xito.player.ui.components.ParkedSessionTab
import dev.xito.player.data.I18n

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import dev.xito.player.features.MiniVideoWindow
import dev.xito.player.ui.components.LocalActions
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import dev.chrisbanes.haze.hazeSource
import dev.xito.player.ui.components.liquidGlass
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import dev.xito.player.playback.Player
import dev.xito.player.data.Prefs

/** Pestañas por su número (0 vídeos · 1 música · 2 explorar · 3 ajustes · 4 inicio). Inicio va la primera en la barra. */
private val Tabs: Map<Int, Pair<String, ImageVector>> = mapOf(
    4 to (I18n.L("Inicio") to Icons.Rounded.Home),
    0 to (I18n.L("Vídeos") to Icons.Rounded.VideoLibrary),
    1 to (I18n.L("Música") to Icons.Rounded.LibraryMusic),
    2 to (I18n.L("Explorar") to Icons.Rounded.Explore),
    3 to (I18n.L("Ajustes") to Icons.Rounded.Settings),
)
private val TabOrder = listOf(4, 0, 1, 2, 3)

/** true en tablets y pantallas grandes: barra lateral, más columnas y ajustes a dos paneles. */
val LocalWide = androidx.compose.runtime.staticCompositionLocalOf { false }

/** Decide si se usa el diseño de tablet: automático según el ancho, o forzado en Ajustes. */
@Composable
fun rememberWide(): Boolean {
    val cfg = androidx.compose.ui.platform.LocalConfiguration.current
    val layout = Prefs.settings.collectAsState().value.layout
    return when (layout) {
        1 -> false
        2 -> cfg.screenWidthDp >= 480
        else -> cfg.screenWidthDp >= 840 || (cfg.screenWidthDp >= 600 && cfg.smallestScreenWidthDp >= 600)
    }
}

/** Secciones en las que se puede abrir la app (Ajustes → Al abrir la app, valores 4…7). */
private val startSections = listOf(Sub.Music, Sub.YouTube, Sub.Tv, Sub.Files)

/** Vuelve a montar una colección del móvil (carpeta, álbum, artista, lista) a partir de su acceso directo. */
private fun localDetail(sc: dev.xito.player.data.Shortcuts.Item): Detail? {
    val parts = sc.target.split('|')
    val type = parts.getOrNull(0) ?: return null
    val key = parts.getOrNull(1) ?: return null
    val audios = dev.xito.player.data.MediaRepo.audios.value
    return when (type) {
        "folder" -> {
            val video = parts.getOrNull(2) == "v"
            val items = (if (video) dev.xito.player.data.MediaRepo.videos.value else audios).filter { it.folderPath == key }
            if (items.isEmpty()) null else Detail(sc.label, key, items, video, folder = key)
        }
        "album" -> audios.filter { it.album == key }.takeIf { it.isNotEmpty() }?.let { Detail(sc.label, sc.sub.ifBlank { I18n.L("Álbum") }, it, false, art = it.first().art) }
        "artist" -> audios.filter { it.artist == key }.takeIf { it.isNotEmpty() }?.let { Detail(sc.label, I18n.L("Artista"), it, false, art = it.first().art) }
        "playlist" -> Detail(sc.label, sc.sub.ifBlank { I18n.L("Lista") }, emptyList(), false, playlist = key)
        else -> null
    }
}

/** Pantallas que se abren por encima de las pestañas. */
sealed interface Sub {
    data class Collection(val detail: Detail) : Sub
    data object Files : Sub
    data object Network : Sub
    data object Tv : Sub
    data object YouTube : Sub
    data object Music : Sub
    data object Transfer : Sub

    /** Nombre para recordar la sección al cerrar la app (las carpetas no se recuerdan). */
    val name: String get() = when (this) { is Collection -> ""; Files -> "files"; Network -> "network"; Tv -> "tv"; YouTube -> "youtube"; Music -> "ytmusic"; Transfer -> "transfer" }

    companion object {
        fun fromName(n: String?): Sub? = when (n) { "files" -> Files; "network" -> Network; "tv" -> Tv; "youtube" -> YouTube; "ytmusic" -> Music; "transfer" -> Transfer; else -> null }
    }
}

@Composable
fun HomeScreen(
    hasPermission: Boolean,
    onRequestPermission: () -> Unit,
    onOpenFile: () -> Unit,
    onOpenUrl: (String) -> Unit,
    expandPlayer: Int,
    initialTab: Int = 0,
    tabRequest: Int = 0,
    onContinueVideo: () -> Unit = {},
    transferRequest: Int = 0,
) {
    // Al abrir: la pestaña elegida en Ajustes o, por defecto, la sección donde lo dejaste.
    val startTab = Prefs.settings.value.startTab
    // 2.22 · También se puede abrir directamente en una sección (YouTube Music, YouTube, TV, Almacenamiento).
    val startSub = startSections.getOrNull(startTab - 4)
    var tab by rememberSaveable { mutableIntStateOf(when {
        initialTab != 0 -> initialTab
        startTab == 8 -> 4
        startTab == 3 -> (Prefs.getString("lastTab")?.toIntOrNull() ?: 4).coerceIn(0, 4)
        startSub != null -> 2
        else -> startTab.coerceIn(0, 3)
    }) }
    var sub by remember { mutableStateOf<Sub?>(if (initialTab != 0) null else if (startTab == 3) Sub.fromName(Prefs.getString("lastSub")) else startSub) }
    // 2.19 · «Donde lo dejaste»: se guarda solo al ir HACIA un sitio (tocar una pestaña, abrir una sección). Antes
    // también al ir hacia atrás para salir, y como Atrás pasa por la pestaña de Vídeos, siempre se abría ahí.
    fun savePlace() { Prefs.putString("lastTab", tab.toString()); Prefs.putString("lastSub", sub?.name.orEmpty()) }
    fun goTab(t: Int) {
        // Tocar la pestaña en la que ya estás: vuelve a su principio (en Ajustes, a la lista).
        if (t == tab && sub == null && t == 3) SettingsNav.toHome()
        tab = t; sub = null; savePlace()
    }
    LaunchedEffect(tabRequest) { if (tabRequest >= 1000) { tab = tabRequest / 1000 - 1; savePlace() } }
    LaunchedEffect(transferRequest) { if (transferRequest > 0) sub = Sub.Transfer }
    val transferOpen by dev.xito.player.transfer.Transfer.openRequests.collectAsState()
    LaunchedEffect(transferOpen) { if (transferOpen > 0) sub = Sub.Transfer }
    LaunchedEffect(sub) { if (sub != null) savePlace() }
    // "Ir al artista / álbum / canal": se abre la pantalla que toca.
    val navMusic by dev.xito.player.features.YtNav.music.collectAsState()
    val navChannel by dev.xito.player.features.YtNav.channel.collectAsState()
    // Cada pestaña recuerda dónde estabas (subpestaña, desplazamiento…) al volver de una carpeta o sección.
    val saver = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val progress = remember { Animatable(0f) }
    val state by Player.state.collectAsState()
    val hasAudio = state.audioMode
    LaunchedEffect(hasAudio) { if (!hasAudio) progress.snapTo(0f) }
    LaunchedEffect(expandPlayer) { if (expandPlayer > 0) progress.animateTo(1f, spring(0.82f, 320f)) }
    // La bajada del reproductor va aparte: si no, al atender la petición (que se borra enseguida) se cortaba a medias
    // y el reproductor se quedaba a medio abrir encima de la página del artista.
    val navScope = androidx.compose.runtime.rememberCoroutineScope()
    LaunchedEffect(navMusic) { if (navMusic != null) { sub = Sub.Music; navScope.launch { progress.animateTo(0f, spring(0.9f, 380f)) } } }
    LaunchedEffect(navChannel) { if (navChannel != null) { sub = Sub.YouTube; navScope.launch { progress.animateTo(0f, spring(0.9f, 380f)) } } }
    // Atrás desde otra pestaña vuelve a la de inicio antes de salir de la app. Va primero para
    // que las pantallas de dentro (una sección de Ajustes, el reproductor abierto…) tengan prioridad.
    val homeTab = Prefs.settings.collectAsState().value.startTab.let { if (it == 3 || it == 8) 4 else if (it >= 4) 2 else it }
    // Accesos directos (pantalla de inicio del móvil, atajos del icono o los de Explorar).
    val shortcut by dev.xito.player.data.Shortcuts.request.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(shortcut) {
        val sc = shortcut ?: return@LaunchedEffect
        dev.xito.player.data.Shortcuts.request.value = null
        navScope.launch { progress.animateTo(0f, spring(0.9f, 380f)) }
        when (sc.kind) {
            "sec" -> when (sc.target) {
                "videos" -> { tab = 0; sub = null }
                "music" -> { tab = 1; sub = null }
                "explore" -> { tab = 2; sub = null }
                else -> Sub.fromName(if (sc.target == "ytmusic") "ytmusic" else sc.target)?.let { sub = it }
            }
            "ytm" -> {
                val kind = runCatching { dev.xito.player.features.YtMusic.Kind.valueOf(sc.target.substringBefore('|')) }.getOrDefault(dev.xito.player.features.YtMusic.Kind.PLAYLIST)
                dev.xito.player.features.YtNav.openMusic(dev.xito.player.features.YtMusic.Collection(sc.target.substringAfter('|'), sc.label, sc.sub, sc.thumb, kind))
            }
            "local" -> {
                if (!dev.xito.player.data.MediaRepo.loadedOnce.value) runCatching { dev.xito.player.data.MediaRepo.refresh(context) }
                localDetail(sc)?.let { sub = Sub.Collection(it) } ?: Player.notices.tryEmit(I18n.L("Ya no está en el móvil"))
            }
        }
    }
    BackHandler(enabled = sub == null && tab != homeTab && progress.targetValue < 0.5f) { tab = homeTab }

    val wide = rememberWide()
    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val navReserved = if (wide) navInset + 10.dp else 76.dp + 10.dp + navInset + 10.dp
    val railWidth = if (wide) 96.dp else 0.dp
    val videoBar = dev.xito.player.ui.components.videoBarVisible()
    val bottomPad by animateDpAsState(navReserved + 8.dp + if (hasAudio || videoBar) MiniPlayerHeight + 10.dp else 0.dp, label = "bottomPad")

    // Liquid Glass: las pantallas son lo que se ve (desenfocado) detrás de las barras flotantes.
    val haze = dev.chrisbanes.haze.rememberHazeState()
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground, LocalWide provides wide, dev.xito.player.ui.components.LocalHaze provides haze) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val covered by remember { derivedStateOf { hasAudio && progress.value > 0.98f } }
        AnimatedContent(
            targetState = sub,
            modifier = Modifier.padding(start = railWidth).then(if (covered) Modifier.clearAndSetSemantics { } else Modifier).then(Modifier.hazeSource(haze)),
            transitionSpec = {
                val forward = targetState != null
                val dir = if (forward) 1 else -1
                (slideInHorizontally(tween(380, easing = FastOutSlowInEasing)) { dir * it / 5 } + fadeIn(tween(260, delayMillis = 80))) togetherWith
                    (slideOutHorizontally(tween(380, easing = FastOutSlowInEasing)) { -dir * it / 5 } + fadeOut(tween(160)))
            },
            label = "detail",
        ) { d ->
            when (d) {
                is Sub.Collection -> ScreenBg { CollectionScreen(d.detail, bottomPad) { sub = null } }
                Sub.Files -> ScreenBg { FileBrowser(bottomPad) { sub = null } }
                Sub.Network -> ScreenBg { NetworkBrowser(bottomPad) { sub = null } }
                Sub.Tv -> ScreenBg { LiveTvScreen(bottomPad) { sub = null } }
                Sub.YouTube -> ScreenBg { YouTubeScreen(bottomPad, onOpenUrl) { sub = null } }
                Sub.Music -> ScreenBg { YtMusicScreen(bottomPad) { sub = null } }
                Sub.Transfer -> ScreenBg { TransferScreen(bottomPad) { sub = null } }
                null -> {
                AnimatedContent(
                    targetState = tab,
                    transitionSpec = {
                        val dir = if (TabOrder.indexOf(targetState) > TabOrder.indexOf(initialState)) 1 else -1
                        (fadeIn(tween(240, delayMillis = 90)) + slideInHorizontally(tween(330, easing = FastOutSlowInEasing)) { dir * it / 8 } + scaleIn(tween(330), initialScale = 0.97f)) togetherWith
                            (fadeOut(tween(110)) + slideOutHorizontally(tween(330, easing = FastOutSlowInEasing)) { -dir * it / 8 } + scaleOut(tween(330), targetScale = 0.98f))
                    },
                    label = "tab",
                ) { t ->
                    saver.SaveableStateProvider("tab$t") { ScreenBg { when (t) {
                        0 -> VideoTab(hasPermission, onRequestPermission, bottomPad) { sub = Sub.Collection(it) }
                        1 -> MusicTab(hasPermission, onRequestPermission, bottomPad) { sub = Sub.Collection(it) }
                        2 -> ExploreTab(bottomPad, onOpenFile, onOpenUrl, { sub = Sub.Files }, { sub = Sub.Network }, { sub = Sub.Tv }, { sub = Sub.YouTube }, { sub = Sub.Music }, { sub = Sub.Transfer })
                        4 -> HomeTab(bottomPad, onOpenFile, onOpenUrl, { sub = it }, { goTab(it) }, onContinueVideo) {
                            navScope.launch { progress.animateTo(1f, spring(0.82f, 320f)) }
                        }
                        else -> SettingsTab(bottomPad)
                    } } }
                }
                }
            }
        }

        if (wide) SideRail(tab, { goTab(it) }, Modifier.align(Alignment.CenterStart).graphicsLayer { alpha = (1f - progress.value * 1.5f).coerceIn(0f, 1f) })
        else FloatingNav(
            tab, { goTab(it) },
            Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = navInset + 10.dp)
                .graphicsLayer {
                    translationY = progress.value * 180.dp.toPx()
                    alpha = (1f - progress.value * 1.5f).coerceIn(0f, 1f)
                },
        )

        // En tablet, el reproductor pequeño empieza después de la barra lateral; abierto ocupa toda la pantalla.
        // La barra de música aparece deslizándose desde abajo.
        androidx.compose.animation.AnimatedVisibility(
            hasAudio, Modifier.fillMaxSize(),
            enter = androidx.compose.animation.slideInVertically(androidx.compose.animation.core.spring(0.8f, 380f)) { it / 3 } + androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(160)),
        ) { Box(Modifier.fillMaxSize().padding(start = railWidth * (1f - progress.value.coerceIn(0f, 1f)))) { PlayerSheet(progress, collapsedBottom = navReserved) } }
        val actions = LocalActions.current
        // Vídeo y música a la vez: la barra del vídeo, y en el borde lo otro para cambiar.
        VideoSessionBar(bottom = navReserved, start = railWidth) { actions.showVideo() }
        ParkedSessionTab(bottom = navReserved + MiniPlayerHeight + 12.dp, show = (hasAudio || videoBar) && progress.value < 0.1f)
        MiniVideoWindow(bottomInset = navReserved) { actions.showVideo() }
        // Al abrir la app: si lo último fue un vídeo a medias, se ofrece seguir viéndolo.
        ResumePrompt(Modifier.align(Alignment.BottomCenter).padding(start = railWidth + 16.dp, end = 16.dp, bottom = navReserved + 8.dp), visibleAllowed = !hasAudio && sub == null, onContinueVideo)
    }
    }

    BackHandler(enabled = sub is Sub.Collection && progress.targetValue < 0.5f) { sub = null }
}

/**
 * Fondo opaco de cada pantalla, con el resplandor de color arriba. Así, al cambiar de
 * pestaña o abrir una sección, la que sale no se transparenta por debajo de la que entra.
 */
@Composable
private fun ScreenBg(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Box(Modifier.fillMaxWidth().height(300.dp).background(Brush.verticalGradient(listOf(MaterialTheme.colorScheme.primary.copy(alpha = 0.22f), Color.Transparent))))
        content()
    }
}

/** Barra lateral para tablets: el logo arriba y las pestañas en vertical, con la misma píldora de color. */
@Composable
private fun SideRail(selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxHeight().width(96.dp).background(MaterialTheme.colorScheme.surfaceContainerLow).statusBarsPadding().navigationBarsPadding().padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(dev.xito.player.R.drawable.ic_logo), null, Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)))
        Box(Modifier.height(18.dp))
        TabOrder.forEach { i -> val (label, icon) = Tabs.getValue(i)
            val isSel = i == selected
            val pill by animateColorAsState(if (isSel) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0f), tween(260), label = "railPill")
            val fg by animateColorAsState(if (isSel) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant, tween(260), label = "railFg")
            val width by animateDpAsState(if (isSel) 64.dp else 40.dp, spring(0.6f, 450f), label = "railW")
            Column(Modifier.width(88.dp).clip(RoundedCornerShape(20.dp)).clickable { onSelect(i) }.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.height(34.dp).width(width).clip(RoundedCornerShape(17.dp)).background(pill), contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(24.dp), tint = fg) }
                Text(label, Modifier.padding(top = 4.dp), color = if (isSel) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }
        }
    }
}

/** Barra de navegación inferior: icono con píldora de color cuando está elegido, y su nombre debajo. */
@Composable
private fun FloatingNav(selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .padding(horizontal = 12.dp)
            .fillMaxWidth()
            .then(if (dev.xito.player.ui.components.glassOn()) Modifier.liquidGlass(RoundedCornerShape(30.dp)) else Modifier.clip(RoundedCornerShape(30.dp)).background(MaterialTheme.colorScheme.surfaceContainer))
            .height(76.dp)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TabOrder.forEach { i -> val (label, icon) = Tabs.getValue(i)
            val isSel = i == selected
            val interaction = remember { MutableInteractionSource() }
            val pressed by interaction.collectIsPressedAsState()
            val pill by animateColorAsState(if (isSel) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0f), tween(260), label = "navPill")
            val fg by animateColorAsState(if (isSel) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant, tween(260), label = "navFg")
            val width by animateDpAsState(if (isSel) 64.dp else if (pressed) 52.dp else 40.dp, spring(0.6f, 450f), label = "navW")
            val bounce by animateFloatAsState(if (isSel) 1f else 0.9f, spring(0.4f, 500f), label = "navBounce")
            Column(
                Modifier.weight(1f).fillMaxHeight().clickable(interaction, null) { onSelect(i) },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                Box(Modifier.height(34.dp).width(width.coerceAtLeast(34.dp)).clip(RoundedCornerShape(17.dp)).background(pill), contentAlignment = Alignment.Center) {
                    Icon(icon, null, Modifier.size(24.dp).graphicsLayer { scaleX = bounce; scaleY = bounce }, tint = fg)
                }
                Text(label, Modifier.padding(top = 4.dp), color = if (isSel) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }
        }
    }
}

/** Aviso al abrir la app: "Seguir viendo …" con el vídeo que dejaste a medias. Se va solo a los 12 s. */
@Composable
private fun ResumePrompt(modifier: Modifier, visibleAllowed: Boolean, onContinue: () -> Unit) {
    val info = remember {
        if (Prefs.getString("lastKind") != "video" || Player.state.value.current != null) null
        else Prefs.lastVideoInfo()?.takeIf { (_, f, at) -> f in 0.01f..0.96f && System.currentTimeMillis() - at < 14L * 24 * 3600_000 }
    }
    var show by remember { mutableStateOf(info != null) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(12_000); show = false }
    androidx.compose.animation.AnimatedVisibility(
        show && visibleAllowed && info != null, modifier,
        enter = androidx.compose.animation.slideInVertically(spring(0.75f, 300f)) { it } + fadeIn(),
        exit = androidx.compose.animation.slideOutVertically(tween(220)) { it } + fadeOut(),
    ) {
        val (title, frac, _) = info ?: return@AnimatedVisibility
        Row(
            Modifier.fillMaxWidth().height(64.dp).shadow(10.dp, RoundedCornerShape(32.dp)).clip(RoundedCornerShape(32.dp))
                .background(MaterialTheme.colorScheme.primaryContainer).clickable { show = false; onContinue() }.padding(start = 8.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(48.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Rounded.PlayArrow, null, tint = MaterialTheme.colorScheme.onPrimary)
            }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(I18n.L("Seguir viendo"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f))
                Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onPrimaryContainer, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Box(Modifier.padding(top = 4.dp).fillMaxWidth().height(3.dp).clip(CircleShape).background(MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.15f))) {
                    Box(Modifier.fillMaxWidth(frac).fillMaxHeight().clip(CircleShape).background(MaterialTheme.colorScheme.primary))
                }
            }
            androidx.compose.material3.IconButton({ show = false }) { androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Rounded.Close, I18n.L("Cerrar"), tint = MaterialTheme.colorScheme.onPrimaryContainer) }
        }
    }
}
