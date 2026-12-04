package dev.xito.player.ui.components

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.xito.player.data.I18n
import dev.xito.player.features.Devices
import dev.xito.player.features.Jam
import dev.xito.player.features.Rooms
import dev.xito.player.features.YtMusic
import dev.xito.player.playback.Player
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Carátula de una canción del Jam (si no viene, la miniatura de YouTube). */
private fun jamThumb(o: JSONObject?): String? = o?.optString("th")?.ifBlank { null } ?: o?.optString("id")?.takeIf { it.length == 11 }?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" }

private fun devIcon(dev: String): ImageVector = when (dev) { "pc" -> Icons.Rounded.Computer; "web" -> Icons.Rounded.Language; "tv" -> Icons.Rounded.Tv; else -> Icons.Rounded.PhoneAndroid }

// ================================================================== Jam

/** Hoja del Jam: empezar, unirse, ver lo que suena y lo que viene, añadir canciones y controlar. */
@Composable
fun JamSheet(onDismiss: () -> Unit) {
    val u by Jam.ui.collectAsState()
    XitoSheet(I18n.L("Jam"), onDismiss) {
        Column(Modifier.heightIn(max = 620.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val cur = u
            if (cur == null) JamStart() else JamRoom(cur, onDismiss)
        }
    }
}

@Composable
private fun JamStart() {
    var code by remember { mutableStateOf("") }
    Text(
        I18n.L("Escuchad música juntos: los demás ven lo que suena, añaden canciones y, si quieren, lo escuchan a la vez en su móvil, en su ordenador o en el navegador, sin instalar nada."),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    ExpressiveButton({ Jam.start() }, Modifier.fillMaxWidth().heightIn(min = 52.dp), container = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) {
        Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Rounded.Groups, null); Gap(w = 8.dp); Text(I18n.L("Empezar un Jam"), fontWeight = FontWeight.SemiBold) }
    }
    Gap(4.dp)
    Text(I18n.L("¿Te han pasado un código?"), style = MaterialTheme.typography.titleSmall)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
            code, { code = it.uppercase().filter { c -> c.isLetterOrDigit() }.take(6) }, Modifier.weight(1f), singleLine = true,
            placeholder = { Text("ABC234") },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { Jam.join(code) }),
        )
        ExpressiveButton({ Jam.join(code) }, Modifier.heightIn(min = 52.dp), enabled = code.length == 6) { Text(I18n.L("Unirse"), Modifier.padding(horizontal = 14.dp)) }
    }
}

@Composable
private fun JamRoom(u: Jam.Ui, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val ps by Player.state.collectAsState()
    // Código grande y compartir.
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(I18n.L("Código"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(u.code, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, letterSpacing = 4.sp, color = MaterialTheme.colorScheme.primary)
        }
        ExpressiveButton({
            val text = I18n.L("Únete a mi Jam en ZeroPlayer: {0}", u.link)
            runCatching { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), I18n.L("Compartir enlace"))) }
        }, Modifier.heightIn(min = 48.dp)) {
            Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Rounded.Share, null, Modifier.size(20.dp)); Gap(w = 6.dp); Text(I18n.L("Compartir enlace")) }
        }
    }
    val status = when {
        u.ended -> I18n.L("El Jam ha terminado")
        u.status != Rooms.OPEN -> I18n.L("Conectando…")
        !u.host && !u.hostOnline -> I18n.L("El anfitrión se ha desconectado")
        u.members.size <= 1 -> I18n.L("Comparte el código o el enlace para que se unan")
        else -> I18n.L("{0} personas en el Jam", u.members.size)
    }
    Text(status, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    // QR con el enlace: los que están al lado lo escanean con la cámara (se ve mientras no hay nadie, o tocando «Ver QR»).
    var showQr by remember(u.code) { mutableStateOf(u.host) }
    LaunchedEffect(u.members.size > 1) { if (u.members.size > 1) showQr = false }
    if (u.host && !u.ended) {
        if (showQr) {
            val qr = remember(u.code) { dev.xito.player.ui.screens.qrBitmap(u.link) }
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Box(Modifier.size(180.dp).clip(RoundedCornerShape(22.dp)).background(Color.White).clickable { showQr = false }.padding(12.dp)) {
                    if (qr != null) androidx.compose.foundation.Image(qr, I18n.L("Código QR"), Modifier.fillMaxSize(), filterQuality = androidx.compose.ui.graphics.FilterQuality.None)
                }
            }
            Text(I18n.L("Escanéalo con la cámara para unirte"), Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        } else TextButton({ showQr = true }) { Text(I18n.L("Ver QR")) }
    }
    if (u.members.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        u.members.forEach { m ->
            Row(Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(devIcon(m.dev), null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Gap(w = 6.dp)
                Text(if (m.peer == Rooms.peer) I18n.L("Tú") else m.name, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                if (m.host) { Gap(w = 4.dp); Text("★", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge) }
            }
        }
    }
    if (u.host) JamSwitch(I18n.L("Los demás pueden controlar"), I18n.L("Pausar, pasar de canción y volver atrás"), u.allowControl) { Jam.setAllowControl(it) }
    else JamSwitch(I18n.L("Escuchar también aquí"), I18n.L("Suena a la vez que en el anfitrión"), u.follow) { Jam.setFollow(it) }

    // Lo que suena.
    val now = u.now
    if (now != null) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Artwork(jamThumb(now), Modifier.size(56.dp), RoundedCornerShape(14.dp))
            Gap(w = 12.dp)
            Column(Modifier.weight(1f)) {
                Text(I18n.L("Sonando"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                Text(now.optString("t"), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(listOf(now.optString("a"), now.optString("by").takeIf { it.isNotBlank() }?.let { I18n.L("añadida por {0}", it) }).filter { !it.isNullOrBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (now.optBoolean("loc") && !u.host) Text(I18n.L("Esta canción solo suena en el anfitrión"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
            }
        }
        if (u.canControl) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            ExpressiveIconButton(Icons.Rounded.SkipPrevious, { Jam.control("prev") }, description = I18n.L("Anterior"))
            Gap(w = 16.dp)
            val playing = if (u.host) ps.playing else u.playing
            ExpressiveButton({ Jam.control("toggle") }, Modifier.size(64.dp), container = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) { PlayPauseIcon(playing, Modifier.size(30.dp)) }
            Gap(w = 16.dp)
            ExpressiveIconButton(Icons.Rounded.SkipNext, { Jam.control("next") }, description = I18n.L("Siguiente"))
        }
    } else if (u.status == Rooms.OPEN) {
        Text(if (u.host) I18n.L("Pon algo de música o añade canciones abajo") else I18n.L("Todavía no suena nada"), style = MaterialTheme.typography.bodyMedium)
    }

    JamSearch()

    val next = u.queue.drop(1).take(30)
    if (next.isNotEmpty()) {
        SectionTitle(I18n.L("A continuación"))
        next.forEach { o -> JamTrackRow(o) }
    }
    Gap(4.dp)
    MenuRow(Icons.AutoMirrored.Rounded.Logout, if (u.host) I18n.L("Terminar el Jam") else I18n.L("Salir del Jam"), danger = true) { Jam.leave(); onDismiss() }
}

@Composable
private fun JamSwitch(title: String, text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainer).clickable { onChange(!checked) }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked, onChange)
    }
}

@Composable
private fun JamTrackRow(o: JSONObject, trailing: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Artwork(jamThumb(o), Modifier.size(44.dp), RoundedCornerShape(10.dp), iconSize = 20.dp)
        Gap(w = 12.dp)
        Column(Modifier.weight(1f)) {
            Text(o.optString("t"), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = listOf(o.optString("a"), o.optString("by").takeIf { it.isNotBlank() }?.let { I18n.L("añadida por {0}", it) }).filter { !it.isNullOrBlank() }.joinToString(" · ")
            if (sub.isNotBlank()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        trailing?.invoke()
    }
}

/** Buscar en YouTube Music y añadir al Jam. */
@Composable
private fun JamSearch() {
    val scope = rememberCoroutineScope()
    var q by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<YtMusic.Track>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var added by remember { mutableStateOf(setOf<String>()) }
    fun go() {
        if (q.isBlank()) return
        loading = true
        scope.launch { results = runCatching { YtMusic.search(q.trim()).tracks.take(12) }.getOrDefault(emptyList()); loading = false }
    }
    OutlinedTextField(
        q, { q = it }, Modifier.fillMaxWidth(), singleLine = true,
        leadingIcon = { Icon(Icons.Rounded.Search, null) },
        trailingIcon = { if (loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else if (q.isNotEmpty()) Icon(Icons.Rounded.Close, I18n.L("Borrar"), Modifier.clickable { q = ""; results = emptyList() }) },
        placeholder = { Text(I18n.L("Añadir canciones al Jam")) },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { go() }),
    )
    results.forEach { t ->
        val o = t.toJson()
        JamTrackRow(o) {
            val done = t.id in added
            ExpressiveIconButton(if (done) Icons.Rounded.Check else Icons.Rounded.Add, { if (!done && Jam.add(t.entry())) added = added + t.id }, description = I18n.L("Añadir"), selected = done)
        }
    }
}

/** Pastilla arriba mientras estás en un Jam (tócala para abrirlo). */
@Composable
fun JamPill() {
    val u by Jam.ui.collectAsState()
    val open by Jam.sheet.collectAsState()
    val cur = u
    Box(Modifier.fillMaxSize().statusBarsPadding().padding(top = 6.dp), contentAlignment = Alignment.TopCenter) {
        AnimatedVisibility(cur != null && !open, enter = fadeIn() + slideInVertically { -it }, exit = fadeOut() + slideOutVertically { -it }) {
            val c = cur ?: return@AnimatedVisibility
            Row(
                Modifier.shadow(6.dp, CircleShape).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer).clickable { Jam.sheet.value = true }
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Groups, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                Gap(w = 6.dp)
                Text("Jam · ${c.code}" + if (c.members.size > 1) " · ${c.members.size}" else "", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
    }
    if (open) JamSheet { Jam.sheet.value = false }
}

// ================================================================== Tus dispositivos

/** Hoja «Tus dispositivos»: pasar la música entre ellos y vincular otros. */
@Composable
fun DevicesSheet(onDismiss: () -> Unit) {
    XitoSheet(I18n.L("Tus dispositivos"), onDismiss) {
        Column(Modifier.heightIn(max = 620.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            DevicesContent()
        }
    }
}

/** Lo mismo que la hoja, para Ajustes. */
@Composable
fun DevicesContent() {
    var linked by remember { mutableStateOf(Devices.linked) }
    val peers by Devices.peers.collectAsState()
    val connected by Devices.connected.collectAsState()
    val code by Devices.pairCode.collectAsState()
    val pairStatus by Devices.pairStatus.collectAsState()
    val waiting by Devices.waiting.collectAsState()
    val ps by Player.state.collectAsState()
    var entering by remember { mutableStateOf(false) }
    var typed by remember { mutableStateOf("") }
    var name by remember { mutableStateOf(Rooms.deviceName) }
    LaunchedEffect(pairStatus) { linked = Devices.linked }
    LaunchedEffect(Unit) { while (true) { delay(1500); linked = Devices.linked } }

    Text(
        I18n.L("Pasa la música (con toda la cola) de un dispositivo a otro: móvil, tele u ordenador con ZeroPlayer. El otro dispositivo siempre tiene que aceptarlo."),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (linked) {
        if (!connected) Text(I18n.L("Conectando…"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        else if (peers.isEmpty()) Text(I18n.L("Ahora mismo no hay ningún otro dispositivo tuyo con ZeroPlayer abierto."), style = MaterialTheme.typography.bodyMedium)
        peers.forEach { p ->
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(devIcon(p.dev), null, tint = MaterialTheme.colorScheme.primary)
                    Gap(w = 12.dp)
                    Column(Modifier.weight(1f)) {
                        Text(p.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (p.title.isNotBlank()) (if (p.playing) "▶ " else "❚❚ ") + listOf(p.title, p.artist).filter { it.isNotBlank() }.joinToString(" · ") else I18n.L("No suena nada"),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (waiting == p.peer) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                }
                Gap(10.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (p.title.isNotBlank() && p.canSend) ExpressiveButton({ Devices.pull(p) }, Modifier.heightIn(min = 40.dp), container = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) {
                        Text(I18n.L("Pasar aquí"), Modifier.padding(horizontal = 12.dp))
                    }
                    if (ps.current?.let { Rooms.wire(it) } != null) ExpressiveButton({ Devices.push(p) }, Modifier.heightIn(min = 40.dp)) {
                        Text(I18n.L("Enviar lo que suena"), Modifier.padding(horizontal = 12.dp))
                    }
                }
            }
        }
        OutlinedTextField(name, { name = it.take(40) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(I18n.L("Nombre de este dispositivo")) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { Rooms.deviceName = name }),
            trailingIcon = { if (name != Rooms.deviceName && name.isNotBlank()) Icon(Icons.Rounded.Check, I18n.L("Guardar"), Modifier.clickable { Rooms.deviceName = name }) })
    }

    // Vincular.
    SectionTitle(if (linked) I18n.L("Vincular otro dispositivo") else I18n.L("Vincular un dispositivo"))
    if (code != null) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.primaryContainer).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(I18n.L("Escribe este código en el otro dispositivo (Ajustes › Tus dispositivos):"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
            Gap(6.dp)
            Text(code!!.chunked(3).joinToString(" "), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, letterSpacing = 4.sp, color = MaterialTheme.colorScheme.onPrimaryContainer)
            TextButton({ Devices.stopPairing() }) { Text(I18n.L("Cancelar")) }
        }
    } else if (entering) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(typed, { typed = it.filter { c -> c.isDigit() }.take(6) }, Modifier.weight(1f), singleLine = true, placeholder = { Text("123456") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go), keyboardActions = KeyboardActions(onGo = { Devices.enterCode(typed) }))
            ExpressiveButton({ Devices.enterCode(typed) }, Modifier.heightIn(min = 52.dp), enabled = typed.length == 6) { Text(I18n.L("Vincular"), Modifier.padding(horizontal = 14.dp)) }
        }
        if (pairStatus.isNotBlank()) Text(pairStatus, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
    } else {
        MenuRow(Icons.Rounded.Devices, I18n.L("Mostrar un código"), I18n.L("Para escribirlo en el otro dispositivo")) { Devices.startPairing() }
        MenuRow(Icons.Rounded.Add, I18n.L("Escribir un código"), I18n.L("El que enseña el otro dispositivo")) { entering = true; Devices.pairStatus.value = "" }
    }
    if (linked) MenuRow(Icons.Rounded.LinkOff, I18n.L("Desvincular este dispositivo"), danger = true) { Devices.unlink(); linked = false }
}

/** Otro dispositivo pide algo (llevarse la música, pasárnosla o vincularse): hay que aceptarlo o rechazarlo. */
@Composable
fun DevicesAskDialog() {
    val ask by Devices.ask.collectAsState()
    val a = ask ?: return
    val (title, text) = when (a.kind) {
        "pull" -> I18n.L("¿Pasar la música a {0}?", a.name) to I18n.L("{0} quiere seguir escuchando «{1}» y la cola. Aquí se pausará.", a.name, a.title)
        "push" -> I18n.L("¿Recibir la música de {0}?", a.name) to I18n.L("«{0}» y la cola seguirán sonando aquí.", a.title)
        else -> I18n.L("¿Vincular {0}?", a.name) to I18n.L("Podrá ver qué suena aquí y pedirte la música (siempre tendrás que aceptarlo). Si no has sido tú, recházalo.")
    }
    fun answer(ok: Boolean) { if (a.kind == "pair") Devices.decidePair(a.at, ok) else Devices.decide(a.at, ok) }
    AlertDialog(
        onDismissRequest = {},
        icon = { Icon(Icons.Rounded.Devices, null) },
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton({ answer(true) }) { Text(if (a.kind == "pull") I18n.L("Pasar") else I18n.L("Aceptar")) } },
        dismissButton = { TextButton({ answer(false) }) { Text(I18n.L("Rechazar")) } },
    )
}

/** Al abrir la app: «Suena en tu PC… ¿Pasar aquí?». */
@Composable
fun HandoffOffer(bottom: androidx.compose.ui.unit.Dp = 104.dp) {
    val offer by Devices.offer.collectAsState()
    val p = offer
    LaunchedEffect(p?.peer, p?.title) { if (p != null) { delay(20_000); if (Devices.offer.value == p) Devices.offer.value = null } }
    Box(Modifier.fillMaxSize().navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = bottom), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(p != null, enter = fadeIn() + slideInVertically { it }, exit = fadeOut() + slideOutVertically { it }) {
            val c = p ?: return@AnimatedVisibility
            Row(
                Modifier.widthIn(max = 520.dp).fillMaxWidth().shadow(10.dp, RoundedCornerShape(24.dp)).clip(RoundedCornerShape(24.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(start = 12.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Artwork(c.np?.optString("th")?.ifBlank { null }, Modifier.size(44.dp), RoundedCornerShape(12.dp), iconSize = 20.dp)
                Gap(w = 12.dp)
                Column(Modifier.weight(1f)) {
                    Text(I18n.L("Suena en {0}", c.name), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, maxLines = 1)
                    Text(c.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                ExpressiveButton({ Devices.pull(c) }, Modifier.heightIn(min = 40.dp), container = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) {
                    Text(I18n.L("Pasar aquí"), Modifier.padding(horizontal = 12.dp), fontWeight = FontWeight.SemiBold)
                }
                ExpressiveIconButton(Icons.Rounded.Close, { Devices.offer.value = null }, description = I18n.L("Cerrar"), container = Color.Transparent)
            }
        }
    }
    val open by Devices.sheet.collectAsState()
    if (open) DevicesSheet { Devices.sheet.value = false }
}

// ================================================================== Teclado físico (2.26)

/** Lista de atajos de teclado (tecla «?» o F1 con un teclado conectado). */
@Composable
fun KeyboardHelpDialog(video: Boolean = false) {
    val show by dev.xito.player.features.HardKeys.help.collectAsState()
    if (!show) return
    AlertDialog(
        onDismissRequest = { dev.xito.player.features.HardKeys.help.value = false },
        icon = { Icon(Icons.Rounded.Keyboard, null) },
        title = { Text(I18n.L("Atajos de teclado")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                dev.xito.player.features.HardKeys.list(video).forEach { (k, what) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(k, Modifier.widthIn(min = 120.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(horizontal = 8.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        Gap(w = 12.dp)
                        Text(what, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = { TextButton({ dev.xito.player.features.HardKeys.help.value = false }) { Text(I18n.L("Cerrar")) } },
    )
}
