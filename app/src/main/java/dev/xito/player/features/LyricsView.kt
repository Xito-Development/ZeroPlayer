package dev.xito.player.features

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.rounded.Share
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.xito.player.data.I18n
import dev.xito.player.data.MediaEntry
import dev.xito.player.data.Prefs
import dev.xito.player.playback.Player
import dev.xito.player.ui.components.LoadingBlob

private sealed interface LyricsState {
    data object Loading : LyricsState
    data object Missing : LyricsState
    data class Ready(val result: Lyrics.Result) : LyricsState
}

/** Letra de la canción: sincronizada (sigue la canción y se puede tocar una línea para ir a ella) o de texto. */
@Composable
fun LyricsView(entry: MediaEntry, duration: Long, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings by Prefs.settings.collectAsState()
    var state by remember(entry.key) { mutableStateOf<LyricsState>(LyricsState.Loading) }
    var translated by remember(entry.key) { mutableStateOf<List<String>?>(null) }
    var translating by remember(entry.key) { mutableStateOf(false) }
    var translateNote by remember(entry.key) { mutableStateOf<String?>(null) }
    var shareFrom by remember(entry.key) { mutableStateOf<Int?>(null) }

    LaunchedEffect(entry.key, settings.lyricsAuto) {
        // Radio en directo: no hay letra que buscar (el título es el nombre de la emisora).
        if (entry.live) { state = LyricsState.Missing; return@LaunchedEffect }
        state = LyricsState.Loading
        val r = runCatching { Lyrics.load(context, entry, duration, settings.lyricsAuto) }.getOrNull()
        state = if (r == null) LyricsState.Missing else LyricsState.Ready(r)
    }
    val ready = state as? LyricsState.Ready
    LaunchedEffect(ready, settings.lyricsTranslate) {
        translated = null; translateNote = null
        if (ready == null || !settings.lyricsTranslate) return@LaunchedEffect
        translating = true
        val res = runCatching { LyricsTranslator.translate(entry.key, ready.result.lines.map { it.text }, I18n.code) }
        translating = false
        translated = res.getOrNull()
        translateNote = when {
            res.isFailure -> I18n.L("No se pudo traducir (hace falta conexión la primera vez)")
            res.getOrNull() == null -> I18n.L("La letra ya está en tu idioma")
            else -> null
        }
    }

    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Lyrics, null, tint = MaterialTheme.colorScheme.primary)
            Text(I18n.L("Letra"), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.titleMedium)
            // Asistente de voz escuchando: el aviso va aquí, sin tapar el botón de traducir.
            VoiceIndicator(Modifier.padding(end = 8.dp))
            if (ready != null) androidx.compose.material3.IconButton({ shareFrom = ready.result.lines.indexOfLast { it.time <= Player.position.value }.coerceAtLeast(0) }) {
                Icon(Icons.Rounded.Share, I18n.L("Compartir letra"))
            }
            if (ready != null) FilterChip(
                selected = settings.lyricsTranslate,
                onClick = { Prefs.update { it.copy(lyricsTranslate = !it.lyricsTranslate) } },
                label = { Text(if (translating) I18n.L("Traduciendo…") else I18n.L("Traducir")) },
                leadingIcon = { Icon(Icons.Rounded.Translate, null) },
            )
        }
        translateNote?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        AnimatedContent(state, transitionSpec = { fadeIn(tween(300)) togetherWith fadeOut(tween(200)) }, label = "lyrics", modifier = Modifier.weight(1f)) { st ->
            when (st) {
                LyricsState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingBlob() }
                LyricsState.Missing -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        if (settings.lyricsAuto) I18n.L("No se ha encontrado la letra de esta canción") else I18n.L("La búsqueda de letras en internet está desactivada en Ajustes"),
                        style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                is LyricsState.Ready -> LyricLines(st.result, translated) { shareFrom = it }
            }
        }
        if (ready != null) Text(I18n.L("Fuente: {0}", ready.result.source), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    val from = shareFrom
    if (ready != null && from != null) LyricsShareSheet(entry, ready.result.lines.map { it.text }, from) { shareFrom = null }
}

/** Posición suave: entre los avisos del reproductor (cada ~¼ s) se calcula con el reloj. */
@Composable
private fun smoothPosition(): androidx.compose.runtime.State<Long> {
    val position by Player.position.collectAsState()
    val playing = Player.state.collectAsState().value.playing
    val now = remember { mutableStateOf(position) }
    LaunchedEffect(position, playing) {
        val base = position
        val t0 = System.nanoTime()
        now.value = base
        if (!playing) return@LaunchedEffect
        while (true) {
            withFrameNanos { }
            now.value = base + ((System.nanoTime() - t0) / 1_000_000).coerceAtMost(1500)
        }
    }
    return now
}

/** Palabras de una línea con el momento en que empieza cada una (las reales o repartidas según su longitud). */
/** Cada palabra con su inicio y su final: los reales si la letra los trae; si no, repartidos según su longitud. */
private fun timedWords(start: Long, text: String, real: List<Lyrics.Word>?, next: Long?): List<Triple<Long, Long, String>> {
    real?.let { ws -> return ws.mapIndexed { k, w -> Triple(w.time, if (w.end > w.time) w.end else ws.getOrNull(k + 1)?.time ?: (w.time + 450), w.text) } }
    val parts = Regex("""\S+\s*""").findAll(text).map { it.value }.toList()
    if (parts.isEmpty()) return emptyList()
    val chars = parts.sumOf { it.trim().length }.coerceAtLeast(1)
    val gap = ((next ?: (start + 6000)) - start).coerceAtLeast(400)
    // Se canta a unas 14 letras por segundo; si hay pausa después, no se estira toda.
    val span = (chars * 72L).coerceIn(900L, gap * 9 / 10)
    var t = start
    return parts.map { w -> val d = span * w.trim().length.coerceAtLeast(1) / chars; Triple(t, t + d, w).also { t += d } }
}

/** Texto que se va encendiendo palabra a palabra. */
private fun karaoke(words: List<Triple<Long, Long, String>>, position: Long, dim: Color, lit: Color) = buildAnnotatedString {
    words.forEach { (t, end, word) ->
        val f = ((position - t).toFloat() / (end - t).coerceAtLeast(1)).coerceIn(0f, 1f)
        withStyle(SpanStyle(color = lerp(dim, lit, f))) { append(word) }
    }
}

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun LyricLines(result: Lyrics.Result, translated: List<String>?, onShare: (Int) -> Unit) {
    val settings by Prefs.settings.collectAsState()
    val style = if (result.synced) settings.lyricsStyle else 0
    val pos = if (style != 0) smoothPosition() else Player.position.collectAsState()
    val list = rememberLazyListState()
    val current by remember(result, pos) { derivedStateOf { if (!result.synced) -1 else result.lines.indexOfLast { it.time <= pos.value + 250 } } }
    val third = with(LocalDensity.current) { 120.dp.roundToPx() }
    LaunchedEffect(current) { if (current >= 0) runCatching { list.animateScrollToItem(current, -third) } }
    val onSurface = MaterialTheme.colorScheme.onSurface
    val dim = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
    LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(vertical = 40.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        itemsIndexed(result.lines) { i, line ->
            val active = i == current
            val passed = result.synced && i < current
            val color by animateColorAsState(
                when {
                    !result.synced || active -> onSurface
                    passed -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                    else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                }, tween(300), label = "lineColor",
            )
            // La línea actual crece un poco. Todas ocupan el 93 % del ancho para que al crecer no se corten por la
            // derecha, y el grosor no cambia (si cambiase, las palabras saltarían de línea).
            val scale by animateFloatAsState(if (active) 1.07f else 1f, spring(0.7f, 280f), label = "lineScale")
            // Estilo desenfoque: cuanto más lejos de la línea actual, más borrosa.
            val blurDp by animateFloatAsState(if (style == 2 && current >= 0 && !active) (kotlin.math.abs(i - current).coerceAtMost(4) * 1.6f) else 0f, tween(400), label = "lineBlur")
            // Segundo cantante (en los duetos): a la derecha, como en Apple Music.
            val right = line.agent == 1
            val align = if (right) androidx.compose.ui.text.style.TextAlign.End else androidx.compose.ui.text.style.TextAlign.Start
            Column(
                Modifier.fillMaxWidth()
                    .graphicsLayer { scaleX = scale; scaleY = scale; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(if (right) 1f else 0f, 0.5f) }
                    .then(if (blurDp > 0.1f && android.os.Build.VERSION.SDK_INT >= 31) Modifier.blur(blurDp.dp, BlurredEdgeTreatment.Unbounded) else Modifier)
                    .clip(RoundedCornerShape(16.dp))
                    .combinedClickable(onLongClick = { if (line.text.isNotBlank()) onShare(i) }) { if (result.synced && line.time >= 0) Player.seekTo(line.time) }
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                horizontalAlignment = if (right) Alignment.End else Alignment.Start,
            ) {
                val textStyle = (if (result.synced) MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold) else MaterialTheme.typography.titleMedium)
                    .let { st -> st.copy(fontSize = st.fontSize * listOf(0.8f, 1f, 1.25f).getOrElse(settings.lyricsSize) { 1f }) }
                val karaokeOn = (style == 1 || line.words != null && style != 0) && active
                if (karaokeOn && line.text.isNotBlank()) {
                    // Palabra a palabra: se van encendiendo según se cantan.
                    val words = remember(line) { timedWords(line.time, line.text, line.words, result.lines.getOrNull(i + 1)?.time) }
                    Text(karaoke(words, pos.value, dim, onSurface), Modifier.fillMaxWidth(0.93f), style = textStyle, textAlign = align)
                } else if (line.text.isNotBlank() || line.bg == null) {
                    Text(line.text.ifBlank { "♪" }, color = color, modifier = Modifier.fillMaxWidth(0.93f), style = textStyle, textAlign = align)
                }
                // Coros: más pequeños, debajo.
                line.bg?.let { bg ->
                    val bgStyle = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
                    if (karaokeOn && line.bgWords != null) {
                        val bw = remember(line) { timedWords(line.bgWords.first().time, bg, line.bgWords, null) }
                        Text(karaoke(bw, pos.value, dim.copy(alpha = 0.45f), onSurface.copy(alpha = 0.8f)), Modifier.fillMaxWidth(0.93f), style = bgStyle, textAlign = align)
                    } else Text(bg, color = color.copy(alpha = color.alpha * 0.7f), modifier = Modifier.fillMaxWidth(0.93f), style = bgStyle, textAlign = align)
                }
                translated?.getOrNull(i)?.takeIf { it.isNotBlank() }?.let {
                    Text(it, color = MaterialTheme.colorScheme.primary.copy(alpha = if (active || !result.synced) 1f else 0.7f), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth(0.93f), textAlign = align)
                }
            }
        }
    }
}
