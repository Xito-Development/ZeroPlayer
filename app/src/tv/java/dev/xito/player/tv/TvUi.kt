package dev.xito.player.tv

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.DrawerValue
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.NavigationDrawer
import androidx.tv.material3.NavigationDrawerItem
import androidx.tv.material3.Text
import androidx.tv.material3.darkColorScheme
import coil3.compose.AsyncImage
import dev.xito.player.data.I18n
import dev.xito.player.data.MediaEntry
import dev.xito.player.playback.Player
import kotlinx.coroutines.flow.MutableStateFlow

/** Verde de ZeroPlayer sobre negro: se lee bien de lejos y no deslumbra a oscuras. */
val TvGreen = Color(0xFF2ED696)
val TvBg = Color(0xFF0B0F0E)

@Composable
fun TvTheme(content: @Composable () -> Unit) {
    val m3 = androidx.compose.material3.darkColorScheme(
        primary = TvGreen, onPrimary = Color(0xFF00301F), background = TvBg, surface = Color(0xFF141A18),
        surfaceVariant = Color(0xFF1E2724), onSurface = Color(0xFFE6EDEA), onSurfaceVariant = Color(0xFFA9B7B1),
    )
    androidx.compose.material3.MaterialTheme(colorScheme = m3) {
        MaterialTheme(
            colorScheme = darkColorScheme(
                primary = TvGreen, onPrimary = Color(0xFF00301F), background = TvBg, surface = Color(0xFF141A18),
                surfaceVariant = Color(0xFF1E2724), onSurface = Color(0xFFE6EDEA), onSurfaceVariant = Color(0xFFA9B7B1),
                inverseSurface = Color(0xFFE6EDEA), inverseOnSurface = Color(0xFF0B0F0E),
            ),
        ) {
            Box(Modifier.fillMaxSize().background(TvBg)) { content() }
        }
    }
}

enum class TvSection(val label: String, val icon: ImageVector) {
    Home("Inicio", Icons.Rounded.Home),
    Search("Buscar", Icons.Rounded.Search),
    YouTube("YouTube", Icons.Rounded.SmartDisplay),
    YtMusic("YouTube Music", Icons.Rounded.LibraryMusic),
    Live("TV en directo", Icons.Rounded.LiveTv),
    Videos("Vídeos", Icons.Rounded.Movie),
    Music("Música", Icons.Rounded.MusicNote),
    Settings("Ajustes", Icons.Rounded.Settings),
}

/** Toda la app: menú lateral que se despliega al ir a la izquierda, contenido y, encima, el reproductor. */
@Composable
fun TvApp(openPlayer: MutableStateFlow<Boolean>) {
    var section by rememberSaveable { mutableStateOf(TvSection.Home) }
    val showPlayer by openPlayer.collectAsState()
    val ask by TvReceiver.ask.collectAsState()
    LaunchedEffect(Unit) { TvReceiver.openPlayer.collect { openPlayer.value = true } }
    // Un álbum o artista elegido en «Buscar»: se abre en YouTube Music.
    val ytmNav by TvNav.ytm.collectAsState()
    LaunchedEffect(ytmNav) { if (ytmNav != null) section = TvSection.YtMusic }
    // Versión nueva: se mira sola al abrir (y cada 6 horas); recién actualizada, se enseñan las novedades.
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) { if (dev.xito.player.data.Prefs.settings.value.autoUpdate) dev.xito.player.data.Updater.check(manual = false, minGapMs = 6 * 3600_000L, context = context) }
    var whatsNew by remember { mutableStateOf(dev.xito.player.data.Updater.takeWhatsNew()) }

    Box(Modifier.fillMaxSize()) {
        NavigationDrawer(
            drawerContent = { value ->
                Column(
                    Modifier.fillMaxHeight().background(Brush.horizontalGradient(listOf(Color(0xF0101614), Color(0x00101614)))).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
                ) {
                    TvSection.entries.forEach { s ->
                        NavigationDrawerItem(
                            selected = section == s,
                            onClick = { section = s },
                            leadingContent = { Icon(s.icon, contentDescription = null) },
                        ) { Text(I18n.L(s.label), maxLines = 1) }
                    }
                    if (value == DrawerValue.Open) Spacer(Modifier.height(4.dp))
                }
            },
        ) {
            Column(Modifier.fillMaxSize().padding(start = 8.dp)) {
              Box(Modifier.weight(1f).fillMaxWidth()) {
                when (section) {
                    TvSection.Home -> TvHome(onOpenPlayer = { openPlayer.value = true }, onGo = { section = it })
                    TvSection.Search -> TvSearch { openPlayer.value = true }
                    TvSection.YouTube -> TvYouTube { openPlayer.value = true }
                    TvSection.YtMusic -> TvYtMusic { openPlayer.value = true }
                    TvSection.Live -> TvLive { openPlayer.value = true }
                    TvSection.Videos -> TvVideos { openPlayer.value = true }
                    TvSection.Music -> TvMusic { openPlayer.value = true }
                    TvSection.Settings -> TvSettings()
                }
              }
              // La barrita de lo que suena (como en el móvil), si no está abierto el reproductor.
              if (!showPlayer) TvMiniBar { openPlayer.value = true }
            }
        }
        AnimatedVisibility(showPlayer, enter = fadeIn(), exit = fadeOut()) {
            TvPlayer(onClose = { openPlayer.value = false })
        }
        ask?.let { a -> TvAskDialog(a) }
        whatsNew?.let { (v, notes) -> TvWhatsNew(v, notes) { whatsNew = null } }
    }
}

/** Reproduce una lista desde la tele (lo que estuviera mandando el móvil deja de mandar). */
fun tvPlay(list: List<MediaEntry>, index: Int, asAudio: Boolean = false, shuffle: Boolean = false) {
    if (list.isEmpty()) return
    Player.externalQueue = false
    Player.remoteRoute = null
    TvReceiver.sender.value = null
    Player.playQueue(list, index, shuffle = shuffle, asAudio = asAudio)
}

// ------------------------------------------------------------------ Piezas comunes

@Composable
fun TvTitle(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.padding(start = 48.dp, top = 20.dp, bottom = 10.dp), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)

/** Una fila con título y tarjetas que se recorren con izquierda/derecha. */
@Composable
fun <T> TvRow(title: String, items: List<T>, key: (T) -> Any, card: @Composable (T) -> Unit) {
    if (items.isEmpty()) return
    Column {
        TvTitle(title)
        LazyRow(contentPadding = PaddingValues(horizontal = 48.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            items(items, key = key) { card(it) }
        }
    }
}

/** Tarjeta con imagen (miniatura, carátula o logo) y texto debajo; crece y se ilumina al enfocarla. */
@Composable
fun TvCard(
    title: String, subtitle: String?, art: Any?, width: Dp = 260.dp, ratio: Float = 16f / 9f, fit: Boolean = false,
    progress: Float = 0f, placeholder: ImageVector = Icons.Rounded.Movie, onClick: () -> Unit,
) {
    Column(Modifier.width(width)) {
        Card(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth().aspectRatio(ratio),
            shape = CardDefaults.shape(RoundedCornerShape(14.dp)),
            scale = CardDefaults.scale(focusedScale = 1.08f),
            border = CardDefaults.border(focusedBorder = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(3.dp, TvGreen), shape = RoundedCornerShape(14.dp))),
            colors = CardDefaults.colors(containerColor = Color(0xFF1B2421)),
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(placeholder, null, Modifier.size(44.dp), tint = Color(0x55FFFFFF))
                if (art != null) AsyncImage(
                    art, null, Modifier.fillMaxSize().then(if (fit) Modifier.padding(18.dp) else Modifier),
                    contentScale = if (fit) ContentScale.Fit else ContentScale.Crop,
                )
                if (progress > 0f) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(5.dp).background(Color(0x66000000))) {
                    Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(5.dp).background(TvGreen))
                }
            }
        }
        Text(title, Modifier.padding(top = 10.dp, start = 2.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
        if (!subtitle.isNullOrBlank()) Text(subtitle, Modifier.padding(start = 2.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun TvButton(text: String, icon: ImageVector? = null, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = modifier, shape = ButtonDefaults.shape(RoundedCornerShape(50))) {
        if (icon != null) { Icon(icon, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text)
    }
}

@Composable
fun TvEmpty(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Un móvil nuevo quiere enviar: la tele pregunta (una vez por móvil). */
@Composable
fun TvAskDialog(a: TvReceiver.Ask) {
    BackHandler { a.answer.complete(false) }
    val first = remember { androidx.compose.ui.focus.FocusRequester() }
    Box(Modifier.fillMaxSize().background(Color(0xCC000000)), contentAlignment = Alignment.Center) {
        Column(
            Modifier.width(620.dp).clip(RoundedCornerShape(28.dp)).background(Color(0xFF17201D)).border(1.dp, Color(0x332ED696), RoundedCornerShape(28.dp)).padding(36.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(I18n.L("{0} quiere enviar a esta tele", a.name), style = MaterialTheme.typography.headlineSmall, color = Color.White)
            Text(I18n.L("Si lo permites, ese móvil podrá enviar vídeos y música cuando quiera. Puedes quitarlo en Ajustes."), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(top = 10.dp)) {
                TvButton(I18n.L("Permitir"), modifier = Modifier.focusRequester(first)) { a.answer.complete(true) }
                TvButton(I18n.L("No permitir")) { a.answer.complete(false) }
            }
        }
    }
    LaunchedEffect(a) { runCatching { first.requestFocus() } }
}

/** Texto grande con el nombre de la sección y una línea de ayuda. */
@Composable
fun TvHeader(title: String, hint: String? = null) {
    Column(Modifier.padding(start = 48.dp, top = 36.dp, bottom = 6.dp)) {
        Text(title, style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold, fontSize = 40.sp), color = Color.White)
        if (hint != null) Text(hint, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

