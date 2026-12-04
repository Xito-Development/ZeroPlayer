package dev.xito.player.ui.components

import dev.xito.player.data.I18n

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.RingVolume
import androidx.compose.material.icons.rounded.Share
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.SkipNext
import dev.xito.player.data.Prefs
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Loop
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.xito.player.data.Library
import dev.xito.player.data.formatTime
import dev.xito.player.playback.Player
import dev.xito.player.ui.theme.MonoDigits
import kotlin.math.roundToInt

/** Inicio de intro marcado a la espera de que se marque el final. */
private var pendingIntroStart by mutableStateOf<Long?>(null)

/** Opciones extra del reproductor (música y vídeo). [onOpen] abre otra hoja por su nombre. */
@Composable
fun MoreSheet(video: Boolean, onDismiss: () -> Unit, onOpen: (String) -> Unit, extra: @Composable ColumnScope.() -> Unit = {}) {
    val state by Player.state.collectAsState()
    val eq by Player.eq.collectAsState()
    XitoSheet(I18n.L("Más opciones"), onDismiss) {
        Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            extra()
            if (!video) MenuRow(Icons.Rounded.Cast, I18n.L("Enviar a TV o altavoz"), state.casting) { onOpen("cast") }
            if (!dev.xito.player.BuildConfig.IS_TV) {
                val jam by dev.xito.player.features.Jam.ui.collectAsState()
                MenuRow(Icons.Rounded.Groups, I18n.L("Jam"), jam?.let { "${it.code} · " + I18n.L("{0} personas en el Jam", it.members.size) } ?: I18n.L("Escuchad juntos y añadid canciones"), highlighted = jam != null) { onDismiss(); dev.xito.player.features.Jam.sheet.value = true }
                MenuRow(Icons.Rounded.Devices, I18n.L("Pasar a otro dispositivo"), I18n.L("Tu móvil, tu tele o tu ordenador")) { onDismiss(); dev.xito.player.features.Devices.sheet.value = true }
            }
            val ctx = androidx.compose.ui.platform.LocalContext.current
            state.current?.let { cur ->
                // Ir a la página del artista / canal / álbum (canciones y vídeos de YouTube).
                val yt = !cur.live && (dev.xito.player.features.SongShare.canLink(cur) || dev.xito.player.features.FastYouTube.videoId(cur.uri.toString()) != null)
                if (yt) {
                    fun leaveVideo() {
                        // Desde la pantalla del vídeo: el vídeo sigue en la barra de abajo y se vuelve a la app.
                        val act = ctx as? android.app.Activity
                        if (act is dev.xito.player.VideoPlayerActivity) {
                            Player.mini.value = true
                            act.startActivity(android.content.Intent(act, dev.xito.player.MainActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
                            act.finish()
                        }
                    }
                    val musicSong = !cur.isVideo || cur.uri.host?.contains("music.youtube") == true
                    MenuRow(Icons.Rounded.Person, if (musicSong) I18n.L("Ir al artista") else I18n.L("Ir al canal"), cur.artist.ifBlank { null }) {
                        dev.xito.player.features.YtNav.open(cur, album = false); onDismiss(); leaveVideo()
                    }
                    if (musicSong && cur.album.isNotBlank()) MenuRow(Icons.Rounded.Album, I18n.L("Ir al álbum"), cur.album) {
                        dev.xito.player.features.YtNav.open(cur, album = true); onDismiss(); leaveVideo()
                    }
                }
                if (!video && dev.xito.player.features.SongShare.canLink(cur)) MenuRow(Icons.Rounded.Share, I18n.L("Compartir canción"), I18n.L("Enlace que abre en Spotify, YouTube Music, Apple Music…")) {
                    val info = dev.xito.player.playback.NowInfo.of(cur, state.nowPlaying)
                    dev.xito.player.features.SongShare.shareLink(ctx, info.title, info.artist, cur.remoteId!!); onDismiss()
                }
                if (!video && dev.xito.player.features.SongShare.canRingtone(cur)) MenuRow(Icons.Rounded.RingVolume, I18n.L("Poner como tono de llamada")) { dev.xito.player.features.SongShare.setRingtone(ctx, cur); onDismiss() }
            }
            val sleeping = state.sleepUntil > 0 || state.sleepEndOfTrack
            MenuRow(Icons.Rounded.Bedtime, I18n.L("Temporizador de apagado"), if (sleeping) I18n.L("Activado") else null, highlighted = sleeping) { onOpen("sleep") }
            MenuRow(Icons.Rounded.GraphicEq, I18n.L("Ecualizador"), if (eq.enabled) I18n.L("Activado") else null, highlighted = eq.enabled) { onOpen("eq") }
            val ab = when {
                state.abStart < 0 -> I18n.L("Toca para marcar el inicio (A)")
                state.abEnd < 0 -> I18n.L("A en {0} · toca otra vez para marcar el final (B)", formatTime(state.abStart))
                else -> I18n.L("Repitiendo de {0} a {1} · toca para quitar", formatTime(state.abStart), formatTime(state.abEnd))
            }
            MenuRow(Icons.Rounded.Loop, I18n.L("Repetir un tramo (A-B)"), ab, highlighted = state.abStart >= 0) { Player.cycleAb() }
            if (state.duration > 0) MenuRow(Icons.Rounded.Schedule, I18n.L("Ir a un momento")) { onOpen("jump") }
            if (state.chapters.isNotEmpty()) MenuRow(Icons.Rounded.Bookmarks, I18n.L("Capítulos"), I18n.L("{0} capítulos", state.chapters.size)) { onOpen("chapters") }
            if (video && state.queue.size > 1) MenuRow(Icons.AutoMirrored.Rounded.QueueMusic, I18n.L("Cola de reproducción"), "${state.index + 1} de ${state.queue.size}") { onOpen("queue") }
            val folder = state.current?.folderPath.orEmpty()
            if (video && folder.isNotBlank() && state.duration > 0) {
                val marks by Prefs.introVersion.collectAsState()
                val intro = remember(folder, marks) { Prefs.introOf(folder) }
                val credits = remember(folder, marks) { Prefs.creditsOf(folder) }
                val start = pendingIntroStart
                MenuRow(
                    Icons.Rounded.SkipNext, I18n.L("Marcar la intro de esta serie"),
                    when {
                        start != null -> I18n.L("Inicio en {0} · avanza hasta donde acaba la intro y toca otra vez", formatTime(start))
                        intro != null -> I18n.L("De {0} a {1} en todos los vídeos de la carpeta · toca para cambiarla", formatTime(intro.first), formatTime(intro.second))
                        else -> I18n.L("Ponte donde empieza la intro y toca. Vale para todos los vídeos de la carpeta")
                    },
                    highlighted = start != null,
                ) {
                    val now = Player.position.value
                    if (start == null) pendingIntroStart = now
                    else { if (now > start + 2000) Prefs.setIntro(folder, start, now); pendingIntroStart = null }
                }
                MenuRow(
                    Icons.Rounded.Movie, I18n.L("Marcar dónde empiezan los créditos"),
                    if (credits > 0) I18n.L("Faltando {0} para el final · toca para cambiarlo", formatTime(credits)) else I18n.L("Ponte donde empiezan los créditos y toca"),
                ) { Prefs.setCredits(folder, (state.duration - Player.position.value).coerceAtLeast(0)) }
                if (intro != null || credits > 0) MenuRow(Icons.Rounded.Close, I18n.L("Borrar las marcas de esta serie")) { Prefs.clearMarks(folder); pendingIntroStart = null }
            }
            if (video && Prefs.settings.value.recognize > 0) MenuRow(Icons.Rounded.MusicNote, I18n.L("¿Qué canción suena?"), I18n.L("Reconoce la música de este momento del vídeo")) { onOpen("songid") }
            if (video && dev.xito.player.data.Library.detected.value.isNotEmpty()) MenuRow(Icons.Rounded.MusicNote, I18n.L("Canciones reconocidas"), I18n.L("{0} canciones", dev.xito.player.data.Library.detected.value.size)) { onOpen("detected") }
            MenuRow(Icons.Rounded.Info, I18n.L("Información")) { onOpen("info") }
            Gap(6.dp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Rounded.VolumeUp, null, Modifier.padding(start = 16.dp).size(22.dp), tint = MaterialTheme.colorScheme.primary)
                Text(I18n.L("Amplificación"), Modifier.weight(1f).padding(start = 14.dp), style = MaterialTheme.typography.titleSmall)
                Text("${state.boost} %", style = MonoDigits, color = if (state.boost > 100) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Slider(state.boost.toFloat(), { Player.setBoost((it / 5).roundToInt() * 5) }, valueRange = 100f..200f)
        }
    }
}

@Composable
fun JumpSheet(onDismiss: () -> Unit) {
    val state by Player.state.collectAsState()
    val start = remember { Player.position.value / 1000 }
    var h by remember { mutableStateOf((start / 3600).toString()) }
    var m by remember { mutableStateOf(((start % 3600) / 60).toString()) }
    var s by remember { mutableStateOf((start % 60).toString()) }
    XitoSheet(I18n.L("Ir a un momento"), onDismiss) {
        Text(I18n.L("Duración total: {0}", formatTime(state.duration)), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Gap(12.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            @Composable
            fun field(value: String, label: String, onChange: (String) -> Unit) = OutlinedTextField(
                value, { v -> onChange(v.filter { it.isDigit() }.take(3)) }, Modifier.weight(1f), label = { Text(label) }, singleLine = true,
                shape = RoundedCornerShape(18.dp), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
            field(h, I18n.L("Horas")) { h = it }
            field(m, I18n.L("Minutos")) { m = it }
            field(s, I18n.L("Segundos")) { s = it }
        }
        Gap(16.dp)
        ExpressiveTextButton(I18n.L("Ir"), null, {
            val total = (h.toLongOrNull() ?: 0) * 3600 + (m.toLongOrNull() ?: 0) * 60 + (s.toLongOrNull() ?: 0)
            Player.seekTo(total * 1000)
            onDismiss()
        }, Modifier.fillMaxWidth())
    }
}

@Composable
fun ChaptersSheet(onDismiss: () -> Unit) {
    val state by Player.state.collectAsState()
    val position by Player.position.collectAsState()
    val current = state.chapters.lastOrNull { it.time <= position }?.index ?: -1
    XitoSheet(I18n.L("Capítulos"), onDismiss) {
        Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            state.chapters.forEach { c ->
                MenuRow(Icons.Rounded.Bookmarks, c.name, formatTime(c.time), highlighted = c.index == current) { Player.setChapter(c.index); onDismiss() }
            }
        }
    }
}

/** Hoja con datos en filas "nombre · valor". */
@Composable
fun InfoSheet(title: String, rows: List<Pair<String, String>>, onDismiss: () -> Unit) {
    XitoSheet(title, onDismiss) {
        SelectionContainer {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                rows.forEach { (k, v) ->
                    Row {
                        Text(k, Modifier.width(104.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        Text(v, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

@Composable
fun NameDialog(title: String, confirm: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(name, { name = it.take(40) }, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(18.dp), placeholder = { Text(I18n.L("Nombre")) }) },
        confirmButton = { TextButton({ onConfirm(name.trim()) }, enabled = name.isNotBlank()) { Text(confirm) } },
        dismissButton = { TextButton(onDismiss) { Text(I18n.L("Cancelar")) } },
    )
}

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onConfirm) { Text(confirm, color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onDismiss) { Text(I18n.L("Cancelar")) } },
    )
}

/** Elegir a qué lista se añaden las canciones [keys]. */
@Composable
fun PlaylistPickerSheet(keys: List<String>, onDismiss: () -> Unit) {
    val playlists by Library.playlists.collectAsState()
    var creating by remember { mutableStateOf(false) }
    XitoSheet(I18n.L("Añadir a una lista"), onDismiss) {
        Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (keys.size == 1) {
                val fav = Library.isFavorite(keys[0])
                MenuRow(if (fav) Icons.Rounded.Check else Icons.Rounded.Favorite, I18n.L("Favoritas"), if (fav) I18n.L("Ya está en favoritas") else null) {
                    if (!fav) Library.toggleFavorite(keys[0])
                    onDismiss()
                }
            }
            playlists.forEach { p ->
                MenuRow(Icons.AutoMirrored.Rounded.PlaylistAdd, p.name, "${p.keys.size} canciones") { Library.addToPlaylist(p.name, keys); onDismiss() }
            }
            MenuRow(Icons.Rounded.Add, I18n.L("Nueva lista…")) { creating = true }
        }
    }
    if (creating) NameDialog(I18n.L("Nueva lista"), I18n.L("Crear"), { creating = false }) { name ->
        if (Library.createPlaylist(name, keys)) onDismiss()
        creating = false
    }
}

/** Elegir el orden de una lista. */
@Composable
fun SortSheet(options: List<String>, selected: Int, onDismiss: () -> Unit, onSelect: (Int) -> Unit) {
    XitoSheet(I18n.L("Ordenar por"), onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            options.forEachIndexed { i, o -> MenuRow(Icons.Rounded.Check.takeIf { i == selected } ?: Icons.Rounded.Add, o, highlighted = i == selected) { onSelect(i); onDismiss() } }
        }
    }
}
