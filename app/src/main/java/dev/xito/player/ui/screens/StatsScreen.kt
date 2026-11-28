package dev.xito.player.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.xito.player.data.I18n
import dev.xito.player.features.MusicHistory
import dev.xito.player.features.YtMusic
import dev.xito.player.playback.Player
import dev.xito.player.ui.components.Artwork
import dev.xito.player.ui.components.Gap
import dev.xito.player.ui.components.PillTabs
import java.text.NumberFormat
import java.util.Calendar

/** Tarjeta de la pantalla de YouTube Music que abre "Tu resumen". */
@Composable
internal fun StatsCard(onOpen: () -> Unit) {
    val plays by MusicHistory.plays.collectAsState()
    val week = remember(plays) { MusicHistory.stats(System.currentTimeMillis() - 7 * 86_400_000L) }
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(28.dp))
            .background(MaterialTheme.colorScheme.secondaryContainer).clickable(onClick = onOpen).padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(48.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondary), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Insights, null, tint = MaterialTheme.colorScheme.onSecondary)
        }
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(I18n.L("Tu resumen"), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSecondaryContainer)
            Text(
                if (week.plays > 0) I18n.L("{0} minutos esta semana · tu top de canciones y artistas", fmt(week.minutes)) else I18n.L("Tus canciones y artistas más escuchados, y cuándo escuchas más"),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f), maxLines = 2,
            )
        }
    }
}

private fun fmt(n: Long) = NumberFormat.getIntegerInstance().format(n)

/** Las veces, en texto ("1 vez", "12 veces"). */
private fun times(n: Int) = if (n == 1) I18n.L("1 vez") else I18n.L("{0} veces", n)

/**
 * "Tu resumen" (como las estadísticas de Echo Music): minutos escuchados, racha, tu artista nº 1, las canciones
 * y artistas que más pones y a qué horas escuchas, en los últimos 7 días, 30 días, este año o desde siempre.
 * Todo se calcula en el móvil con lo que suena en ZeroPlayer.
 */
@Composable
internal fun StatsPage(bottomPad: Dp, onBack: () -> Unit, onPlayList: (List<YtMusic.Track>, Int, Boolean) -> Unit) {
    val plays by MusicHistory.plays.collectAsState()
    val items by MusicHistory.items.collectAsState()
    var period by rememberSaveable { mutableIntStateOf(0) }
    val from = remember(period) {
        when (period) {
            0 -> System.currentTimeMillis() - 7 * 86_400_000L
            1 -> System.currentTimeMillis() - 30 * 86_400_000L
            2 -> Calendar.getInstance().apply { set(Calendar.DAY_OF_YEAR, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0) }.timeInMillis
            else -> 0L
        }
    }
    val st = remember(plays, items, from) { MusicHistory.stats(from) }
    val state by Player.state.collectAsState()

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottomPad + 16.dp)) {
        item {
            Row(Modifier.statusBarsPadding().padding(start = 4.dp, end = 16.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, I18n.L("Atrás")) }
                Text(I18n.L("Tu resumen"), style = MaterialTheme.typography.headlineMedium, maxLines = 1)
            }
        }
        item { PillTabs(listOf(I18n.L("7 días"), I18n.L("30 días"), I18n.L("Este año"), I18n.L("Desde siempre")), period, { period = it }, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
        if (st.plays == 0) {
            item {
                Text(
                    I18n.L("Aún no hay nada en este periodo. Escucha música de YouTube Music en ZeroPlayer y aquí verás tu resumen."),
                    Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            return@LazyColumn
        }
        // Lo grande: minutos.
        item {
            val shown by animateFloatAsState(st.minutes.toFloat(), tween(900), label = "minutes")
            Column(
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(32.dp))
                    .background(Brush.linearGradient(listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.tertiary)))
                    .padding(22.dp),
            ) {
                Text(I18n.L("Has escuchado"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f))
                Text(fmt(shown.toLong()), style = MaterialTheme.typography.displayLarge.copy(fontWeight = FontWeight.Black, fontSize = 64.sp), color = MaterialTheme.colorScheme.onPrimary)
                Text(I18n.L("minutos de música"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimary)
                Gap(16.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatPill(fmt(st.plays.toLong()), I18n.L("escuchas"))
                    StatPill(fmt(st.songs.toLong()), I18n.L("canciones"))
                    StatPill(fmt(st.artists.toLong()), I18n.L("artistas"))
                }
                if (st.streak > 1) {
                    Gap(12.dp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.LocalFireDepartment, null, tint = MaterialTheme.colorScheme.onPrimary)
                        Text(I18n.L("Racha de {0} días seguidos escuchando", st.streak), Modifier.padding(start = 6.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimary)
                    }
                }
            }
        }
        // Tu artista nº 1.
        st.topArtists.firstOrNull()?.let { a ->
            item {
                Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(28.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer).clickable { onPlayList(listOf(a.top), 0, false) }.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Artwork(a.thumb, Modifier.size(84.dp), CircleShape, iconSize = 32.dp)
                    Column(Modifier.weight(1f).padding(start = 16.dp)) {
                        Text(I18n.L("Tu artista nº 1"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        Text(a.name, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(I18n.L("{0} · {1} min", times(a.plays), fmt(a.minutes)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        // Canciones.
        item {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 16.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(I18n.L("Canciones más escuchadas"), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                IconButton({ onPlayList(st.topSongs.map { it.first }, 0, true) }) { Icon(Icons.Rounded.Shuffle, I18n.L("Aleatorio")) }
                IconButton({ onPlayList(st.topSongs.map { it.first }, 0, false) }) { Icon(Icons.Rounded.PlayArrow, I18n.L("Reproducir")) }
            }
        }
        val songs = st.topSongs.take(10)
        itemsIndexed(songs, key = { _, p -> "s" + p.first.id }) { i, (t, n) ->
            val current = state.current?.remoteId == t.id
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp).clip(RoundedCornerShape(18.dp))
                    .background(if (current) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)
                    .clickable { onPlayList(st.topSongs.map { it.first }, i, false) }.padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("${i + 1}", Modifier.width(30.dp), style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Black), color = if (i < 3) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                Artwork(t.thumb ?: t.entry().thumb, Modifier.size(52.dp), RoundedCornerShape(14.dp), iconSize = 22.dp)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(t.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(t.artists, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(times(n), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        // Artistas.
        if (st.topArtists.size > 1) {
            item { Text(I18n.L("Tus artistas"), Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 10.dp), style = MaterialTheme.typography.titleLarge) }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    itemsIndexed(st.topArtists.take(15), key = { _, a -> "a" + a.name }) { i, a ->
                        Column(Modifier.width(112.dp).clip(RoundedCornerShape(20.dp)).clickable { onPlayList(listOf(a.top), 0, false) }, horizontalAlignment = Alignment.CenterHorizontally) {
                            Box {
                                Artwork(a.thumb, Modifier.size(104.dp), CircleShape, iconSize = 36.dp)
                                Box(Modifier.align(Alignment.BottomStart).size(30.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                                    Text("${i + 1}", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Black), color = MaterialTheme.colorScheme.onPrimary)
                                }
                            }
                            Text(a.name, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(times(a.plays), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        // Cuándo escuchas.
        if (st.hours.sum() > 0) {
            item {
                val max = (st.hours.maxOrNull() ?: 1).coerceAtLeast(1)
                val peak = st.hours.indices.maxBy { st.hours[it] }
                Column(Modifier.padding(horizontal = 16.dp, vertical = 16.dp).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(18.dp)) {
                    Text(I18n.L("Cuándo escuchas"), style = MaterialTheme.typography.titleLarge)
                    Text(
                        when (peak) { in 6..11 -> I18n.L("Sobre todo por la mañana (a las {0}:00)", peak); in 12..19 -> I18n.L("Sobre todo por la tarde (a las {0}:00)", peak); else -> I18n.L("Sobre todo por la noche (a las {0}:00)", peak) },
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Gap(14.dp)
                    Row(Modifier.fillMaxWidth().height(96.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
                        st.hours.forEachIndexed { h, n ->
                            val f by animateFloatAsState(n / max.toFloat(), tween(700), label = "hour$h")
                            Box(
                                Modifier.weight(1f).fillMaxHeight(0.06f + 0.94f * f).clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp, bottomStart = 2.dp, bottomEnd = 2.dp))
                                    .background(if (h == peak) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                            )
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                        listOf("0h", "6h", "12h", "18h", "24h").forEachIndexed { i, l ->
                            Text(l, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = when (i) { 0 -> androidx.compose.ui.text.style.TextAlign.Start; 4 -> androidx.compose.ui.text.style.TextAlign.End; else -> androidx.compose.ui.text.style.TextAlign.Center })
                        }
                    }
                }
            }
        }
        item {
            Text(
                I18n.L("Se calcula solo en tu móvil con lo que suena en ZeroPlayer (cuenta si suena al menos 30 segundos)."),
                Modifier.padding(horizontal = 24.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun StatPill(value: String, label: String) {
    Column(
        Modifier.clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.16f)).padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(value, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.onPrimary)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f))
    }
}
