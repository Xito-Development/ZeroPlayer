package dev.xito.player.ui.components

import androidx.compose.material3.TextButton
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ClearAll
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import dev.xito.player.data.I18n

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.xito.player.data.formatTime
import dev.xito.player.playback.Player
import dev.xito.player.ui.theme.MonoDigits
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * Hoja desplegable con el mismo aspecto en toda la app: se abre entera (sin quedarse a medias) y con esquinas redondas.
 * Al deslizarla hacia arriba ya abierta no se levanta ni se estira (Material 3 la lanzaba hacia arriba y la
 * deformaba al soltar); hacia abajo se sigue cerrando como siempre.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun XitoBottomSheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    CompositionLocalProvider(LocalOverscrollFactory provides null) {
        ModalBottomSheet(
            onDismissRequest = onDismiss,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(topStart = 36.dp, topEnd = 36.dp),
            dragHandle = { Box(Modifier.noLiftUp()) { androidx.compose.material3.BottomSheetDefaults.DragHandle() } },
        ) {
            Column(Modifier.fillMaxWidth().noLiftUp(), content = content)
        }
    }
}

/**
 * Frena los empujones hacia arriba antes de que lleguen a la hoja: los arrastres hacia arriba
 * (pasado el margen de un toque) y lo que sobra del desplazamiento de las listas de dentro.
 */
private fun Modifier.noLiftUp(): Modifier = this
    .nestedScroll(NoLiftConnection)
    .pointerInput(Unit) {
        val slop = viewConfiguration.touchSlop
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            var up = 0f
            while (true) {
                val e = awaitPointerEvent()
                e.changes.forEach { c ->
                    val dy = c.positionChange().y
                    if (dy < 0f) { up -= dy; if (up > slop && !c.isConsumed) c.consume() } else if (dy > 0f) up = (up - dy).coerceAtLeast(0f)
                }
                if (e.changes.none { it.pressed }) break
            }
        }
    }

private object NoLiftConnection : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
        if (available.y < 0f) Offset(0f, available.y) else Offset.Zero
    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity =
        if (available.y < 0f) Velocity(0f, available.y) else Velocity.Zero
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun XitoSheet(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    XitoBottomSheet(onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 20.dp)) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            Gap(16.dp)
            content()
        }
    }
}

@Composable
fun SpeedSheet(onDismiss: () -> Unit) {
    val state by Player.state.collectAsState()
    XitoSheet(I18n.L("Velocidad"), onDismiss) {
        Text("%.2f×".format(state.speed), style = MaterialTheme.typography.displayMedium, color = MaterialTheme.colorScheme.primary)
        Slider(
            value = state.speed,
            onValueChange = { Player.setSpeed((it * 20).roundToInt() / 20f) },
            valueRange = 0.25f..3f,
        )
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f).forEach { v ->
                FilterChip(selected = state.speed == v, onClick = { Player.setSpeed(v) }, label = { Text(if (v == 1f) I18n.L("Normal") else "${v}×") })
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SleepSheet(onDismiss: () -> Unit) {
    val state by Player.state.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
    XitoSheet(I18n.L("Temporizador de apagado"), onDismiss) {
        val status = when {
            state.sleepEndOfTrack -> I18n.L("Se pausará al terminar esta pista")
            state.sleepUntil > now -> I18n.L("Se pausará en {0}", formatTime(state.sleepUntil - now))
            else -> I18n.L("Desactivado")
        }
        Text(status, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Gap(16.dp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(5, 15, 30, 45, 60, 90).forEach { m ->
                FilterChip(selected = false, onClick = { Player.setSleep(m); onDismiss() }, label = { Text("${m} min") })
            }
            FilterChip(selected = state.sleepEndOfTrack, onClick = { Player.setSleepEndOfTrack(); onDismiss() }, label = { Text(I18n.L("Al terminar la pista")) })
            FilterChip(selected = false, onClick = { Player.setSleep(0); onDismiss() }, label = { Text(I18n.L("Desactivar")) })
        }
    }
}

private val EqNames = mapOf(
    I18n.L("Flat") to I18n.L("Plano"), I18n.L("Classical") to I18n.L("Clásica"), I18n.L("Club") to I18n.L("Club"), I18n.L("Dance") to I18n.L("Baile"), I18n.L("Full bass") to I18n.L("Graves"),
    I18n.L("Full bass and treble") to I18n.L("Graves y agudos"), I18n.L("Full treble") to I18n.L("Agudos"), I18n.L("Headphones") to I18n.L("Auriculares"),
    I18n.L("Large Hall") to I18n.L("Sala grande"), I18n.L("Live") to I18n.L("Directo"), I18n.L("Party") to I18n.L("Fiesta"), I18n.L("Soft") to I18n.L("Suave"), I18n.L("Soft rock") to I18n.L("Rock suave"),
)

@Composable
fun EqualizerSheet(onDismiss: () -> Unit) {
    val eq by Player.eq.collectAsState()
    val presets = Player.eqPresets
    val freqs = Player.eqFrequencies
    XitoSheet(I18n.L("Ecualizador"), onDismiss) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.GraphicEq, null, tint = MaterialTheme.colorScheme.primary)
            Text(I18n.L("Activar ecualizador"), Modifier.weight(1f).padding(horizontal = 12.dp), style = MaterialTheme.typography.titleMedium)
            Switch(eq.enabled, { Player.setEqEnabled(it) })
        }
        Gap(8.dp)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            presets.forEachIndexed { i, name ->
                FilterChip(selected = eq.enabled && eq.preset == i, onClick = { Player.setEqPreset(i) }, label = { Text(EqNames[name] ?: name) })
            }
        }
        Gap(8.dp)
        Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
            freqs.forEachIndexed { i, f ->
                val v = eq.bands.getOrElse(i) { 0f }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (f >= 1000) "%.0f kHz".format(f / 1000) else "%.0f Hz".format(f), Modifier.width(58.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Slider(v, { Player.setEqBand(i, it) }, Modifier.weight(1f), enabled = eq.enabled && eq.bands.isNotEmpty(), valueRange = -20f..20f)
                    val r = v.roundToInt()
                    Text(if (r > 0) "+${r}" else "${r}", Modifier.width(34.dp), style = MonoDigits, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
fun QueueSheet(onDismiss: () -> Unit) {
    val state by Player.state.collectAsState()
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (state.index - 1).coerceAtLeast(0))
    var saving by remember { mutableStateOf(false) }
    // Claves únicas aunque una canción esté dos veces en la cola.
    val keys = remember(state.queue) {
        val seen = HashMap<String, Int>()
        state.queue.map { e -> val n = (seen[e.key] ?: 0) + 1; seen[e.key] = n; "${e.key}#${n}" }
    }
    var adding by remember { mutableStateOf(false) }
    var undo by remember { mutableStateOf<Pair<Int, dev.xito.player.data.MediaEntry>?>(null) }
    LaunchedEffect(undo) { if (undo != null) { kotlinx.coroutines.delay(5000); undo = null } }
    XitoSheet(I18n.L("Cola · {0}", state.queue.size), onDismiss) {
        // 2.26: añadir canciones buscándolas y borrar lo que viene.
        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ExpressiveTextButton(I18n.L("Añadir canciones"), if (adding) Icons.Rounded.Close else Icons.Rounded.Add, { adding = !adding }, Modifier.weight(1f), primary = adding, height = 44.dp)
            if (state.index + 1 < state.queue.size) ExpressiveTextButton(I18n.L("Borrar lo que viene"), Icons.Rounded.ClearAll, { Player.clearUpcoming() }, Modifier.weight(1f), primary = false, height = 44.dp)
        }
        if (adding) QueueAddSearch()
        undo?.let { (i, e) ->
            Row(Modifier.fillMaxWidth().padding(bottom = 6.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.inverseSurface).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(I18n.L("Quitada: {0}", e.title), Modifier.weight(1f), color = MaterialTheme.colorScheme.inverseOnSurface, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                TextButton({ Player.restoreAt(i, e); undo = null }) { Text(I18n.L("Deshacer"), color = MaterialTheme.colorScheme.inversePrimary, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold) }
            }
        }
        LazyColumn(Modifier.heightIn(max = 430.dp), listState, contentPadding = PaddingValues(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            itemsIndexed(state.queue, key = { i, _ -> keys[i] }) { i, e ->
                val current = i == state.index
                Row(
                    Modifier
                        .animateItem()
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(if (current) 24.dp else 14.dp))
                        .background(if (current) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh)
                        .clickable { Player.jumpTo(i) }
                        .padding(start = 8.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Artwork(e.art, Modifier.size(44.dp), RoundedCornerShape(12.dp), video = e.isVideo, iconSize = 20.dp)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(e.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = if (current) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface)
                        if (e.artist.isNotBlank()) Text(e.artist, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (!current && i != state.index + 1) IconButton({ Player.moveNext(i) }, Modifier.size(36.dp)) { Icon(Icons.AutoMirrored.Rounded.QueueMusic, I18n.L("Poner la siguiente"), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                    IconButton({ Player.moveInQueue(i, -1) }, Modifier.size(36.dp), enabled = i > 0) { Icon(Icons.Rounded.KeyboardArrowUp, I18n.L("Subir"), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                    IconButton({ Player.moveInQueue(i, 1) }, Modifier.size(36.dp), enabled = i < state.queue.lastIndex) { Icon(Icons.Rounded.KeyboardArrowDown, I18n.L("Bajar"), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                    if (current) dev.xito.player.features.PlayingBars(state.playing, Modifier.padding(horizontal = 14.dp), color = MaterialTheme.colorScheme.primary)
                    else IconButton({ val e2 = state.queue[i]; Player.removeAt(i); undo = i to e2 }) { Icon(Icons.Rounded.Close, I18n.L("Quitar de la cola"), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        }
        if (state.queue.size > 1 && state.queue.none { it.isVideo || it.isNetwork }) {
            Gap(8.dp)
            ExpressiveTextButton(I18n.L("Guardar como lista"), Icons.AutoMirrored.Rounded.PlaylistAdd, { saving = true }, Modifier.fillMaxWidth(), primary = false, height = 48.dp)
        }
    }
    if (saving) NameDialog(I18n.L("Guardar la cola como lista"), I18n.L("Guardar"), { saving = false }) { name ->
        dev.xito.player.data.Library.createPlaylist(name, state.queue.map { it.key })
        saving = false
    }
}

/** Buscar en YouTube Music y añadir a la cola (como la siguiente o al final). */
@Composable
private fun QueueAddSearch() {
    val scope = rememberCoroutineScope()
    var q by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<dev.xito.player.features.YtMusic.Track>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var added by remember { mutableStateOf(setOf<String>()) }
    fun go() { if (q.isBlank()) return; loading = true; scope.launch { results = runCatching { dev.xito.player.features.YtMusic.search(q.trim()).tracks.take(10) }.getOrDefault(emptyList()); loading = false } }
    androidx.compose.material3.OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), singleLine = true,
        placeholder = { Text(I18n.L("Buscar canciones para añadir")) },
        trailingIcon = { if (loading) androidx.compose.material3.CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else IconButton({ go() }) { Icon(Icons.Rounded.Search, I18n.L("Buscar")) } },
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { go() }))
    results.forEach { t ->
        val e = remember(t) { t.entry() }
        val done = t.id in added
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Artwork(e.art, Modifier.size(40.dp), RoundedCornerShape(10.dp), iconSize = 18.dp)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(t.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(t.artists, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton({ Player.playNext(e); added = added + t.id }, Modifier.size(40.dp)) { Icon(Icons.AutoMirrored.Rounded.QueueMusic, I18n.L("Poner la siguiente")) }
            IconButton({ if (!done) { Player.addToQueue(e); added = added + t.id } }, Modifier.size(40.dp)) { Icon(if (done) Icons.Rounded.Check else Icons.Rounded.Add, I18n.L("Añadir al final"), tint = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface) }
        }
    }
    Gap(6.dp)
}

@Composable
private fun TrackRow(name: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(if (selected) 22.dp else 12.dp))
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface)
        if (selected) Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun DelayStepper(label: String, value: Long, onChange: (Long) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        ExpressiveIconButton(Icons.Rounded.Remove, { onChange(value - 50) }, size = 40.dp, iconSize = 20.dp, description = I18n.L("Menos"))
        Text("${value} ms", Modifier.width(84.dp).padding(horizontal = 8.dp), style = MonoDigits, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        ExpressiveIconButton(Icons.Rounded.Add, { onChange(value + 50) }, size = 40.dp, iconSize = 20.dp, description = I18n.L("Más"))
    }
}

/** Pistas de audio y subtítulos del vídeo. */
@Composable
fun TracksSheet(onDismiss: () -> Unit, onAddSubtitle: () -> Unit) {
    val state by Player.state.collectAsState()
    XitoSheet(I18n.L("Audio y subtítulos"), onDismiss) {
        Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(I18n.L("Audio"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            if (state.audioTracks.isEmpty()) Text(I18n.L("Sin pistas de audio"), color = MaterialTheme.colorScheme.onSurfaceVariant)
            state.audioTracks.forEach { t -> TrackRow(t.name, t.id == state.audioTrack) { Player.setAudioTrack(t.id) } }
            Gap(4.dp)
            DelayStepper(I18n.L("Retraso del audio"), state.audioDelayMs) { Player.setAudioDelay(it) }
            Gap(12.dp)
            Text(I18n.L("Subtítulos"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            TrackRow(I18n.L("Desactivados"), state.subTrack == -1) { Player.setSubTrack(-1) }
            state.subTracks.forEach { t -> TrackRow(t.name, t.id == state.subTrack) { Player.setSubTrack(t.id) } }
            Gap(4.dp)
            DelayStepper(I18n.L("Retraso de los subtítulos"), state.subDelayMs) { Player.setSubDelay(it) }
            Gap(8.dp)
            AutoSubsSection()
            Gap(8.dp)
            ExpressiveTextButton(I18n.L("Añadir archivo de subtítulos"), Icons.Rounded.Add, { onAddSubtitle(); onDismiss() }, Modifier.fillMaxWidth(), primary = false)
        }
    }
}
