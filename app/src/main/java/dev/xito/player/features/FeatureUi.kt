package dev.xito.player.features

import androidx.compose.material.icons.automirrored.rounded.ScreenShare
import androidx.compose.material.icons.automirrored.rounded.StopScreenShare
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.xito.player.data.I18n
import kotlinx.coroutines.launch
import dev.xito.player.ui.components.scallopShape

/** Estado de la tarjeta de canción reconocida en el vídeo. */
sealed interface SongCard {
    data object Listening : SongCard
    data class Found(val match: SongId.Match) : SongCard
    data class Message(val text: String) : SongCard
}

/**
 * Animación de «escuchando música» (estilo Shazam, pero de ZeroPlayer): ondas que salen del centro, una corona de
 * barritas que bailan con el sonido y un botón central que late. [level] es el volumen del micrófono (0–1);
 * si es null, se mueve sola. [progress] dibuja un aro con lo que lleva escuchando.
 */
@Composable
fun ListeningOrb(modifier: Modifier = Modifier, level: Float? = null, progress: Float? = null, size: androidx.compose.ui.unit.Dp = 200.dp,
                 color: Color = MaterialTheme.colorScheme.primary, onColor: Color = MaterialTheme.colorScheme.onPrimary) {
    val t = rememberInfiniteTransition(label = "orb")
    val clock by t.animateFloat(0f, 1f, infiniteRepeatable(tween(2600, easing = LinearEasing)), label = "clock")
    val spin by t.animateFloat(0f, 360f, infiniteRepeatable(tween(9000, easing = LinearEasing)), label = "spin")
    val auto by t.animateFloat(0.25f, 0.7f, infiniteRepeatable(tween(700), androidx.compose.animation.core.RepeatMode.Reverse), label = "auto")
    val target = level ?: auto
    val lv by androidx.compose.animation.core.animateFloatAsState(target, spring(0.55f, 380f), label = "lv")
    val prog by androidx.compose.animation.core.animateFloatAsState(progress ?: 0f, tween(300), label = "prog")
    val track = color.copy(alpha = 0.18f)
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        androidx.compose.foundation.Canvas(Modifier.matchParentSize()) {
            val c = center
            val r0 = this.size.minDimension * 0.24f
            val maxR = this.size.minDimension / 2f
            // Ondas que salen del centro (tres, desfasadas); con más volumen, más intensas.
            for (i in 0 until 3) {
                val p = (clock + i / 3f) % 1f
                val r = r0 + (maxR - r0) * p
                drawCircle(color.copy(alpha = (1f - p) * (0.16f + 0.3f * lv)), r, c)
            }
            // Corona de barritas que bailan con la música.
            val bars = 36
            val inner = r0 * 1.22f
            for (i in 0 until bars) {
                val a = Math.toRadians((i * 360.0 / bars) + spin)
                val wob = (kotlin.math.sin(clock * 6.283f * 2 + i * 1.7f) + 1f) / 2f
                val len = r0 * (0.12f + lv * (0.35f + 0.55f * wob))
                val ca = kotlin.math.cos(a).toFloat(); val sa = kotlin.math.sin(a).toFloat()
                drawLine(color.copy(alpha = 0.55f + 0.45f * wob * lv), androidx.compose.ui.geometry.Offset(c.x + ca * inner, c.y + sa * inner),
                    androidx.compose.ui.geometry.Offset(c.x + ca * (inner + len), c.y + sa * (inner + len)), strokeWidth = r0 * 0.07f,
                    cap = androidx.compose.ui.graphics.StrokeCap.Round)
            }
            // Aro con lo que lleva escuchando.
            if (progress != null) {
                val pr = r0 * 1.08f
                val st = androidx.compose.ui.graphics.drawscope.Stroke(r0 * 0.06f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                drawCircle(track, pr, c, style = st)
                drawArc(color, -90f, 360f * prog, false, androidx.compose.ui.geometry.Offset(c.x - pr, c.y - pr), androidx.compose.ui.geometry.Size(pr * 2, pr * 2), style = st)
            }
        }
        // Botón central: late con el sonido.
        val beat = 1f + lv * 0.12f
        Box(Modifier.size(size * 0.42f).graphicsLayer { scaleX = beat; scaleY = beat }.clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.MusicNote, null, Modifier.size(size * 0.18f).graphicsLayer { rotationZ = kotlin.math.sin(clock * 6.283f) * 10f * (0.4f + lv) }, tint = onColor)
        }
    }
}

/** Tarjeta que entra por la derecha con la canción reconocida (o el disco girando mientras escucha). */
@Composable
fun SongIdCard(card: SongCard?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val last = remember { mutableStateOf<SongCard?>(null) }
    if (card != null) last.value = card
    AnimatedVisibility(card != null, modifier, enter = slideInHorizontally(spring(0.65f, 320f)) { it } + fadeIn(), exit = slideOutHorizontally(tween(260)) { it } + fadeOut()) {
        val c = last.value ?: return@AnimatedVisibility
        Row(
            Modifier.widthIn(max = 320.dp).clip(RoundedCornerShape(28.dp)).background(Color.Black.copy(alpha = 0.78f))
                .clickable(enabled = c is SongCard.Found) { (c as? SongCard.Found)?.let { SongId.openInMusicApp(context, it.match) } }
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (c is SongCard.Listening) ListeningOrb(size = 60.dp)
            else Box(Modifier.size(52.dp).clip(if (c is SongCard.Found) RoundedCornerShape(16.dp) else CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.MusicNote, null, tint = MaterialTheme.colorScheme.onPrimary)
                (c as? SongCard.Found)?.match?.art?.let { AsyncImage(it, null, Modifier.size(52.dp), contentScale = ContentScale.Crop) }
            }
            Column(Modifier.weight(1f, fill = false).padding(horizontal = 12.dp)) {
                when (c) {
                    SongCard.Listening -> {
                        Text(I18n.L("Escuchando…"), color = Color.White, style = MaterialTheme.typography.titleSmall)
                        Text(I18n.L("Buscando qué canción suena"), color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.bodySmall)
                    }
                    is SongCard.Found -> {
                        Text(I18n.L("CANCIÓN DETECTADA"), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
                        Text(c.match.title, color = Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(c.match.artist, color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    is SongCard.Message -> Text(c.text, color = Color.White, style = MaterialTheme.typography.bodyMedium, maxLines = 3)
                }
            }
            if (c is SongCard.Found) {
                Box(Modifier.size(40.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.16f)).clickable { SongId.searchGoogle(context, c.match) }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Search, I18n.L("Buscar en Google"), Modifier.size(20.dp), tint = Color.White)
                }
            }
        }
    }
}

/**
 * Indicador del asistente de voz: un botoncito redondo en una esquina que late mientras escucha.
 * Al tocarlo se despliega con la palabra de activación y ejemplos; al reconocer una orden se abre un momento
 * con lo que ha entendido y vuelve a plegarse solo.
 */
@Composable
fun VoiceIndicator(modifier: Modifier = Modifier, alignEnd: Boolean = true) {
    val st by VoiceAssistant.state.collectAsState()
    val visible = st is VoiceAssistant.State.Listening || st is VoiceAssistant.State.Heard || st is VoiceAssistant.State.Downloading || st is VoiceAssistant.State.Loading
    var open by remember { mutableStateOf(false) }
    val heard = st as? VoiceAssistant.State.Heard
    val busy = st is VoiceAssistant.State.Downloading || st is VoiceAssistant.State.Loading
    // Se pliega solo a los pocos segundos.
    LaunchedEffect(open) { if (open) { kotlinx.coroutines.delay(5000); open = false } }
    val expanded = open || heard != null || busy
    val pulse by rememberInfiniteTransition(label = "mic").animateFloat(0.9f, 1.08f, infiniteRepeatable(tween(1100), androidx.compose.animation.core.RepeatMode.Reverse), label = "p")
    AnimatedVisibility(visible, modifier, enter = scaleIn(spring(0.55f, 400f)) + fadeIn(), exit = scaleOut() + fadeOut()) {
        Row(
            Modifier.clip(CircleShape)
                .background(if (heard != null) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = if (expanded) 0.62f else 0.38f))
                .clickable { open = !open }
                .animateContentSize(spring(0.75f, 420f))
                .padding(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            @Composable fun Orb() {
                Box(
                    Modifier.size(26.dp).graphicsLayer { if (heard == null && !busy) { scaleX = pulse; scaleY = pulse } }
                        .clip(remember { scallopShape(8, 0.1f) })
                        .background(if (heard != null) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary.copy(alpha = if (expanded) 1f else 0.85f)),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Mic, I18n.L("Asistente de voz"), Modifier.size(15.dp), tint = if (heard != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onPrimary) }
            }
            @Composable fun Label() {
                Column(Modifier.padding(horizontal = 8.dp)) {
                    Text(
                        when (st) {
                            is VoiceAssistant.State.Heard -> "«${heard!!.text}»"
                            is VoiceAssistant.State.Downloading -> I18n.L("Descargando voz… {0} %", ((st as VoiceAssistant.State.Downloading).progress * 100).toInt())
                            VoiceAssistant.State.Loading -> I18n.L("Preparando…")
                            else -> I18n.L("Di «{0}…»", VoiceAssistant.wakeWord)
                        },
                        color = if (heard != null) MaterialTheme.colorScheme.onPrimary else Color.White, style = MaterialTheme.typography.labelLarge, maxLines = 1,
                    )
                    if (open && heard == null && !busy) {
                        Text(VoiceAssistant.examples.take(3).joinToString(" · ") { "«$it»" }, color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.labelSmall, maxLines = 2)
                    }
                }
            }
            // En la esquina derecha, el texto sale hacia la izquierda.
            if (alignEnd) { if (expanded) Label(); Orb() } else { Orb(); if (expanded) Label() }
        }
    }
}

/** Mientras esta pantalla esté visible y [active] sea cierto, el asistente de voz escucha. */
@Composable
fun VoiceAssistantEffect(active: Boolean) {
    val context = LocalContext.current
    androidx.compose.runtime.DisposableEffect(active) {
        if (active) VoiceAssistant.acquire(context)
        onDispose { if (active) VoiceAssistant.release() }
    }
}

/**
 * Lista de televisores y altavoces de la red a los que se puede enviar, con un radar mientras busca.
 * Primero las teles con ZeroPlayer TV (Android TV, Google TV, Fire TV: calidad original) y después los Chromecast.
 */
@Composable
fun CastSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val devices by Cast.devices.collectAsState()
    val current by Cast.current.collectAsState()
    val tvs by TvLink.devices.collectAsState()
    val tvCurrent by TvLink.current.collectAsState()
    val waiting by TvLink.waitingAccept.collectAsState()
    val state by dev.xito.player.playback.Player.state.collectAsState()
    var addIp by remember { mutableStateOf(false) }
    // Duplicar la pantalla (2.27): Android pide permiso para grabarla; el sonido de las apps necesita el micrófono.
    val mirroring by ScreenMirror.active.collectAsState()
    var mirrorTo by remember { mutableStateOf<TvLink.Device?>(null) }
    val captureLauncher = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { r ->
        val d = mirrorTo
        if (d != null && r.resultCode == android.app.Activity.RESULT_OK && r.data != null) { ScreenMirror.start(context, d, r.resultCode, r.data!!); onDismiss() }
        mirrorTo = null
    }
    fun askCapture() {
        val mpm = context.getSystemService(android.media.projection.MediaProjectionManager::class.java)
        runCatching { captureLauncher.launch(mpm.createScreenCaptureIntent()) }
    }
    val micLauncher = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { askCapture() }
    fun beginMirror(d: TvLink.Device) {
        mirrorTo = d
        if (android.os.Build.VERSION.SDK_INT >= 29 && !ScreenMirror.canCaptureAudio(context)) micLauncher.launch(android.Manifest.permission.RECORD_AUDIO) else askCapture()
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        Cast.startDiscovery(context); TvLink.startDiscovery(context)
        onDispose { Cast.stopDiscovery(); TvLink.stopDiscovery() }
    }
    val connectedName = tvCurrent?.name ?: current?.name
    dev.xito.player.ui.components.XitoSheet(I18n.L("Enviar a TV o altavoz"), onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            connectedName?.let { name ->
                // Conectado: tarjeta con lo que suena, ondas y botón para volver al móvil.
                Row(
                    Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(28.dp)).background(MaterialTheme.colorScheme.primaryContainer).padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CastWaves(Modifier.size(56.dp), MaterialTheme.colorScheme.primary)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(I18n.L("Reproduciendo en {0}", name), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                        Text(state.current?.title.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f), maxLines = 1)
                        Text(I18n.L("Los botones de volumen del móvil cambian el de la tele"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.6f))
                    }
                }
                dev.xito.player.ui.components.ExpressiveTextButton(I18n.L("Desconectar y seguir en el móvil"), androidx.compose.material.icons.Icons.Rounded.PhoneAndroid, {
                    if (tvCurrent != null) dev.xito.player.playback.Player.setTv(null) else Cast.select(null)
                    onDismiss()
                }, Modifier.fillMaxWidth(), primary = false)
            }
            if (connectedName == null) dev.xito.player.ui.components.MenuRow(androidx.compose.material.icons.Icons.Rounded.PhoneAndroid, I18n.L("Este teléfono"), highlighted = true) { onDismiss() }
            if (waiting) Text(
                I18n.L("Acepta este móvil en la tele (solo la primera vez)…"),
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary,
            )
            // Teles con ZeroPlayer TV: abren el archivo original, sin convertir nada en el móvil.
            tvs.forEach { d ->
                val on = tvCurrent?.key == d.key
                dev.xito.player.ui.components.MenuRow(
                    androidx.compose.material.icons.Icons.Rounded.Tv, d.name,
                    if (on) I18n.L("Conectado") else I18n.L("ZeroPlayer TV · calidad original"), highlighted = on,
                ) { if (!on) dev.xito.player.playback.Player.setTv(d); onDismiss() }
            }
            // Duplicar la pantalla del móvil en una tele con ZeroPlayer TV.
            mirroring?.let { m ->
                dev.xito.player.ui.components.MenuRow(androidx.compose.material.icons.Icons.AutoMirrored.Rounded.StopScreenShare, I18n.L("Dejar de duplicar la pantalla"), m.name, highlighted = true) {
                    ScreenMirror.stop(context); onDismiss()
                }
            }
            if (mirroring == null) tvs.forEach { d ->
                dev.xito.player.ui.components.MenuRow(androidx.compose.material.icons.Icons.AutoMirrored.Rounded.ScreenShare, I18n.L("Duplicar la pantalla en {0}", d.name), I18n.L("Lo que ves en el móvil, en la tele (con sonido)")) { beginMirror(d) }
            }
            devices.forEach { d ->
                val speaker = d.name.contains("speaker", true) || d.name.contains("altavoz", true) || d.name.contains("home mini", true) || d.name.contains("nest audio", true) || d.name.contains("audio", true)
                val on = current?.key == d.key
                dev.xito.player.ui.components.MenuRow(
                    if (speaker) androidx.compose.material.icons.Icons.Rounded.Speaker else androidx.compose.material.icons.Icons.Rounded.Tv,
                    d.name, if (on) I18n.L("Conectado") else "Chromecast", highlighted = on,
                ) { if (!on) Cast.select(d); onDismiss() }
            }
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                CastRadar(Modifier.size(34.dp), MaterialTheme.colorScheme.primary)
                Text(
                    if (devices.isEmpty() && tvs.isEmpty()) I18n.L("Buscando Chromecast y otros dispositivos en tu wifi…") else I18n.L("Buscando más dispositivos…"),
                    Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            dev.xito.player.ui.components.MenuRow(androidx.compose.material.icons.Icons.Rounded.Add, I18n.L("Añadir una tele por su dirección")) { addIp = true }
            // Los Echo (Alexa) no aceptan que otras apps les envíen por wifi; por Bluetooth sí, y suena todo.
            dev.xito.player.ui.components.MenuRow(androidx.compose.material.icons.Icons.Rounded.Speaker, I18n.L("Altavoz Echo (Alexa) u otro altavoz Bluetooth"), I18n.L("Di «Alexa, empareja Bluetooth» y elígelo aquí")) {
                runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
            // Fire TV y las teles Android no reciben Chromecast (o lo convierten todo): con ZeroPlayer TV, sí.
            Text(
                I18n.L("¿Tienes Android TV, Google TV o Fire TV? Instala ZeroPlayer TV en la tele: zeroplayer.pages.dev/tv"),
                Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp)).clickable {
                    runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://zeroplayer.pages.dev/download/#tv"))) }
                }.padding(horizontal = 16.dp, vertical = 10.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (addIp) AddTvDialog({ addIp = false }) { d -> addIp = false; dev.xito.player.playback.Player.setTv(d); onDismiss() }
}

/** La tele enseña su dirección en su pantalla de inicio (por si no aparece sola en la lista). */
@Composable
private fun AddTvDialog(onDismiss: () -> Unit, onAdded: (TvLink.Device) -> Unit) {
    var text by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(I18n.L("Añadir una tele por su dirección")) },
        text = {
            Column {
                Text(I18n.L("Está en la pantalla de inicio de ZeroPlayer TV, por ejemplo 192.168.1.40"), style = MaterialTheme.typography.bodyMedium)
                androidx.compose.material3.OutlinedTextField(
                    text, { text = it; failed = false }, Modifier.fillMaxWidth().padding(top = 12.dp), singleLine = true,
                    placeholder = { Text("192.168.1.40") }, isError = failed,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri),
                    supportingText = if (failed) ({ Text(I18n.L("No se encuentra ZeroPlayer TV en esa dirección")) }) else null,
                )
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(enabled = !busy && text.isNotBlank(), onClick = {
                busy = true
                scope.launch { val d = TvLink.addManual(text); busy = false; if (d != null) onAdded(d) else failed = true }
            }) { Text(I18n.L("Añadir")) }
        },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text(I18n.L("Cancelar")) } },
    )
}

/** Radar que gira mientras se buscan dispositivos. */
@Composable
fun CastRadar(modifier: Modifier, color: Color) {
    val t by rememberInfiniteTransition(label = "radar").animateFloat(0f, 1f, infiniteRepeatable(tween(1600, easing = androidx.compose.animation.core.LinearEasing)), label = "r")
    androidx.compose.foundation.Canvas(modifier) {
        val r = size.minDimension / 2
        for (i in 0..2) {
            val k = (t + i / 3f) % 1f
            drawCircle(color.copy(alpha = 0.5f * (1f - k)), r * k, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
        }
        drawArc(androidx.compose.ui.graphics.Brush.sweepGradient(listOf(Color.Transparent, color.copy(alpha = 0.6f)), center), t * 360f - 60f, 60f, true)
        drawCircle(color, 3.dp.toPx())
    }
}

/** Ondas que salen del icono de envío mientras suena en la tele. */
@Composable
fun CastWaves(modifier: Modifier, color: Color) {
    val t by rememberInfiniteTransition(label = "waves").animateFloat(0f, 1f, infiniteRepeatable(tween(2000, easing = androidx.compose.animation.core.LinearEasing)), label = "w")
    Box(modifier, contentAlignment = Alignment.Center) {
        androidx.compose.foundation.Canvas(Modifier.matchParentSize()) {
            val r = size.minDimension / 2
            for (i in 0..2) {
                val k = (t + i / 3f) % 1f
                drawCircle(color.copy(alpha = 0.45f * (1f - k)), r * (0.45f + 0.55f * k), style = androidx.compose.ui.graphics.drawscope.Stroke(2.5.dp.toPx()))
            }
        }
        Icon(androidx.compose.material.icons.Icons.Rounded.CastConnected, null, Modifier.size(24.dp), tint = color)
    }
}

/** Canciones reconocidas en los vídeos: toca para abrirlas en tu app de música. */
@Composable
fun DetectedSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val list by dev.xito.player.data.Library.detected.collectAsState()
    dev.xito.player.ui.components.XitoSheet(I18n.L("Canciones reconocidas"), onDismiss) {
        Column(Modifier.heightIn(max = 460.dp).verticalScroll(androidx.compose.foundation.rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            list.forEach { k ->
                val title = k.substringBefore('\u0001'); val artist = k.substringAfter('\u0001')
                dev.xito.player.ui.components.MenuRow(Icons.Rounded.MusicNote, title, artist) { SongId.openInMusicApp(context, SongId.Match(title, artist, "", null, null)) }
            }
        }
    }
}

