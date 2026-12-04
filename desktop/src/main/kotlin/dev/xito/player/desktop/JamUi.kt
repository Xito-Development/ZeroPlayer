package dev.xito.player.desktop

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

private fun jamQr(text: String): androidx.compose.ui.graphics.ImageBitmap? = runCatching {
    val m = com.google.zxing.qrcode.QRCodeWriter().encode(text, com.google.zxing.BarcodeFormat.QR_CODE, 0, 0, mapOf(com.google.zxing.EncodeHintType.MARGIN to 0))
    val img = java.awt.image.BufferedImage(m.width, m.height, java.awt.image.BufferedImage.TYPE_INT_RGB)
    for (y in 0 until m.height) for (x in 0 until m.width) img.setRGB(x, y, if (m.get(x, y)) 0x000000 else 0xFFFFFF)
    img.toComposeImageBitmap()
}.getOrNull()

private fun jThumb(o: JSONObject?): String? = o?.optString("th")?.ifBlank { null } ?: o?.optString("id")?.takeIf { it.length == 11 }?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" }

private fun jDevIcon(dev: String): ImageVector = when (dev) { "pc" -> Icons.Rounded.Computer; "web" -> Icons.Rounded.Language; "tv" -> Icons.Rounded.Tv; else -> Icons.Rounded.PhoneAndroid }

/** Botones del reproductor: Jam y pasar a otro dispositivo. */
@Composable
fun JamButtons(tint: Color = MaterialTheme.colorScheme.onSurface, size: androidx.compose.ui.unit.Dp = 40.dp) {
    val jam by Jam.ui.collectAsState()
    RoundIcon(Icons.Rounded.Groups, t("Jam: escuchad juntos", "Jam: listen together"), { Jam.open.value = true }, size = size, tint = tint, active = jam != null)
    RoundIcon(Icons.Rounded.Devices, t("Pasar a otro dispositivo", "Move to another device"), { Devices.open.value = true }, size = size, tint = tint)
}

/** Ventana flotante con un título y una ✕ (se cierra al hacer clic fuera). */
@Composable
private fun JPanel(title: String, icon: ImageVector, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(Color(0x99000000)).pointerInput(Unit) { detectTapGestures { onClose() } }, contentAlignment = Alignment.Center) {
        Column(
            Modifier.width(520.dp).heightIn(max = 720.dp).shadow(30.dp, RoundedCornerShape(26.dp)).clip(RoundedCornerShape(26.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(26.dp)).pointerInput(Unit) { detectTapGestures { } }.padding(24.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
                Text(title, Modifier.weight(1f).padding(start = 10.dp), style = MaterialTheme.typography.titleLarge)
                RoundIcon(Icons.Rounded.Close, t("Cerrar", "Close"), onClose, size = 36.dp)
            }
            Spacer(Modifier.height(12.dp))
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
        }
    }
}

@Composable
private fun JField(value: String, onChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier, onEnter: () -> Unit = {}) {
    Box(modifier.height(46.dp).clip(RoundedCornerShape(23.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) {
        if (value.isEmpty()) Text(placeholder, color = MaterialTheme.colorScheme.onSurfaceVariant)
        BasicTextField(value, onChange, singleLine = true, textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface), cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            modifier = Modifier.fillMaxWidth().onPreviewKeyEvent { e -> if (e.type == KeyEventType.KeyDown && e.key == Key.Enter) { onEnter(); true } else false })
    }
}

@Composable
private fun JMuted(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

// ================================================================== Jam

@Composable
fun JamPanel() {
    val show by Jam.open.collectAsState()
    if (!show) return
    val u by Jam.ui.collectAsState()
    JPanel("Jam", Icons.Rounded.Groups, { Jam.open.value = false }) {
        val cur = u
        if (cur == null) JamStart() else JamRoom(cur)
    }
}

@Composable
private fun JamStart() {
    var code by remember { mutableStateOf("") }
    JMuted(t("Escuchad música juntos: los demás ven lo que suena, añaden canciones y, si quieren, lo escuchan a la vez en su móvil, en su ordenador o en el navegador, sin instalar nada.",
        "Listen to music together: others see what's playing, add songs and, if they want, listen at the same time on their phone, computer or browser, without installing anything."))
    PillButton(t("Empezar un Jam", "Start a Jam"), Icons.Rounded.Groups, { Jam.start() })
    Text(t("¿Te han pasado un código?", "Got a code?"), style = MaterialTheme.typography.titleSmall)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        JField(code, { code = it.uppercase().filter { c -> c.isLetterOrDigit() }.take(6) }, "ABC234", Modifier.weight(1f)) { Jam.join(code) }
        PillButton(t("Unirse", "Join"), null, { Jam.join(code) }, primary = false, enabled = code.length == 6)
    }
}

@Composable
private fun JamRoom(u: Jam.Ui) {
    val es by Engine.state.collectAsState()
    var copied by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(t("Código", "Code"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(u.code, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, letterSpacing = 4.sp, color = MaterialTheme.colorScheme.primary)
        }
        PillButton(if (copied) t("Copiado", "Copied") else t("Copiar enlace", "Copy link"), if (copied) Icons.Rounded.Check else Icons.Rounded.Link, {
            runCatching { java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(java.awt.datatransfer.StringSelection(u.link), null) }; copied = true
        }, primary = false)
    }
    LaunchedEffect(copied) { if (copied) { delay(2000); copied = false } }
    // QR con el enlace para unirse con la cámara del móvil (mientras no hay nadie más).
    if (u.host && !u.ended && u.members.size <= 1) {
        val qr = remember(u.code) { jamQr(u.link) }
        if (qr != null) Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(132.dp).clip(RoundedCornerShape(16.dp)).background(Color.White).padding(10.dp)) {
                androidx.compose.foundation.Image(qr, "QR", Modifier.fillMaxSize(), filterQuality = androidx.compose.ui.graphics.FilterQuality.None)
            }
            Spacer(Modifier.width(16.dp))
            JMuted(t("Escanéalo con la cámara del móvil para unirte, o comparte el enlace.", "Scan it with your phone's camera to join, or share the link."))
        }
    }
    JMuted(when {
        u.ended -> t("El Jam ha terminado", "The Jam has ended")
        u.status != Rooms.OPEN -> t("Conectando…", "Connecting…")
        !u.host && !u.hostOnline -> t("El anfitrión se ha desconectado", "The host disconnected")
        u.members.size <= 1 -> t("Comparte el código o el enlace para que se unan: ", "Share the code or the link so others can join: ") + u.link
        else -> t("{0} personas en el Jam", "{0} people in the Jam").replace("{0}", u.members.size.toString())
    })
    if (u.members.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        u.members.forEach { m ->
            Row(Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(jDevIcon(m.dev), null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(6.dp))
                Text(if (m.peer == Rooms.peer) t("Tú", "You") else m.name, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                if (m.host) Text(" ★", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
    if (u.host) JSwitchRow(t("Los demás pueden controlar", "Others can control"), t("Pausar, pasar de canción y volver atrás", "Pause, skip and go back"), u.allowControl) { Jam.setAllowControl(it) }
    else JSwitchRow(t("Escuchar también aquí", "Also listen here"), t("Suena a la vez que en el anfitrión", "Plays at the same time as on the host"), u.follow) { Jam.setFollow(it) }

    val now = u.now
    if (now != null) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            ArtBox(jThumb(now), now.optString("id") + now.optString("u"), Modifier.size(56.dp), 12.dp)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(t("Sonando", "Now playing"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                Text(now.optString("t"), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(jSub(now), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (now.optBoolean("loc") && !u.host) Text(t("Esta canción solo suena en el anfitrión", "This song only plays on the host"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
            }
            if (u.canControl) {
                RoundIcon(Icons.Rounded.SkipPrevious, t("Anterior", "Previous"), { Jam.control("prev") }, size = 38.dp)
                MorphPlayButton(if (u.host) es.playing else u.playing, { Jam.control("toggle") }, 44.dp)
                RoundIcon(Icons.Rounded.SkipNext, t("Siguiente", "Next"), { Jam.control("next") }, size = 38.dp)
            }
        }
    } else if (u.status == Rooms.OPEN) JMuted(if (u.host) t("Pon algo de música o añade canciones abajo", "Play some music or add songs below") else t("Todavía no suena nada", "Nothing is playing yet"))

    JamSearch()

    val next = u.queue.drop(1).take(30)
    if (next.isNotEmpty()) {
        Text(t("A continuación", "Up next"), style = MaterialTheme.typography.titleSmall)
        next.forEach { o -> JTrackLine(o) }
    }
    TextButton({ Jam.leave(); Jam.open.value = false }) {
        Icon(Icons.AutoMirrored.Rounded.Logout, null, tint = MaterialTheme.colorScheme.error)
        Spacer(Modifier.width(8.dp))
        Text(if (u.host) t("Terminar el Jam", "End the Jam") else t("Salir del Jam", "Leave the Jam"), color = MaterialTheme.colorScheme.error)
    }
}

private fun jSub(o: JSONObject): String = listOf(o.optString("a"), o.optString("by").takeIf { it.isNotBlank() }?.let { t("añadida por {0}", "added by {0}").replace("{0}", it) })
    .filter { !it.isNullOrBlank() }.joinToString(" · ")

@Composable
private fun JTrackLine(o: JSONObject, trailing: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        ArtBox(jThumb(o), o.optString("id") + o.optString("u") + o.optString("t"), Modifier.size(42.dp), 8.dp, 18.dp)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(o.optString("t"), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val s = jSub(o)
            if (s.isNotBlank()) Text(s, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        trailing?.invoke()
    }
}

@Composable
private fun JamSearch() {
    val scope = rememberCoroutineScope()
    var q by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<YtMusic.Track>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var added by remember { mutableStateOf(setOf<String>()) }
    fun go() { if (q.isBlank()) return; loading = true; scope.launch { results = runCatching { YtMusic.search(q.trim()).tracks.take(12) }.getOrDefault(emptyList()); loading = false } }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        JField(q, { q = it }, t("Añadir canciones al Jam", "Add songs to the Jam"), Modifier.weight(1f)) { go() }
        if (loading) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp) else PillButton(t("Buscar", "Search"), Icons.Rounded.Search, { go() }, primary = false, enabled = q.isNotBlank())
    }
    results.forEach { tr ->
        val o = JSONObject().put("t", tr.title).put("a", tr.artists).put("th", tr.thumb ?: "").put("id", tr.id)
        JTrackLine(o) {
            val done = tr.id in added
            RoundIcon(if (done) Icons.Rounded.Check else Icons.Rounded.Add, t("Añadir", "Add"), { if (!done && Jam.add(tr.item())) added = added + tr.id }, size = 36.dp, active = done)
        }
    }
}

@Composable
private fun JSwitchRow(title: String, text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest).clickable { onChange(!checked) }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked, onChange)
    }
}

// ================================================================== Tus dispositivos

@Composable
fun DevicesPanel() {
    val show by Devices.open.collectAsState()
    if (!show) return
    JPanel(t("Tus dispositivos", "Your devices"), Icons.Rounded.Devices, { Devices.open.value = false; Devices.stopPairing() }) { DevicesContent() }
}

@Composable
fun DevicesContent() {
    val linked by Devices.linkedFlow.collectAsState()
    val peers by Devices.peers.collectAsState()
    val connected by Devices.connected.collectAsState()
    val code by Devices.pairCode.collectAsState()
    val pairStatus by Devices.pairStatus.collectAsState()
    val waiting by Devices.waiting.collectAsState()
    val es by Engine.state.collectAsState()
    var entering by remember { mutableStateOf(false) }
    var typed by remember { mutableStateOf("") }
    var name by remember { mutableStateOf(Rooms.deviceName) }
    JMuted(t("Pasa la música (con toda la cola) de un dispositivo a otro: móvil, tele u ordenador con ZeroPlayer. El otro dispositivo siempre tiene que aceptarlo.",
        "Move the music (with the whole queue) from one device to another: phone, TV or computer with ZeroPlayer. The other device always has to accept."))
    if (linked) {
        if (!connected) JMuted(t("Conectando…", "Connecting…"))
        else if (peers.isEmpty()) JMuted(t("Ahora mismo no hay ningún otro dispositivo tuyo con ZeroPlayer abierto.", "None of your other devices has ZeroPlayer open right now."))
        peers.forEach { p ->
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(jDevIcon(p.dev), null, tint = MaterialTheme.colorScheme.primary)
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(p.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (p.title.isNotBlank()) (if (p.playing) "▶ " else "❚❚ ") + listOf(p.title, p.artist).filter { it.isNotBlank() }.joinToString(" · ") else t("No suena nada", "Nothing playing"),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (waiting == p.peer) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (p.title.isNotBlank() && p.canSend) PillButton(t("Pasar aquí", "Move here"), Icons.Rounded.Download, { Devices.pull(p) })
                    if (es.current?.let { Rooms.wire(it) } != null) PillButton(t("Enviar lo que suena", "Send what's playing"), Icons.Rounded.Send, { Devices.push(p) }, primary = false)
                }
            }
        }
        Text(t("Nombre de este dispositivo", "This device's name"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            JField(name, { name = it.take(40) }, "PC", Modifier.weight(1f)) { if (name.isNotBlank()) Rooms.deviceName = name }
            if (name != Rooms.deviceName && name.isNotBlank()) PillButton(t("Guardar", "Save"), Icons.Rounded.Check, { Rooms.deviceName = name }, primary = false)
        }
    }
    Text(if (linked) t("Vincular otro dispositivo", "Link another device") else t("Vincular un dispositivo", "Link a device"), style = MaterialTheme.typography.titleSmall)
    when {
        code != null -> Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.primaryContainer).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(t("Escribe este código en el otro dispositivo (Ajustes › Tus dispositivos):", "Type this code on the other device (Settings › Your devices):"), color = MaterialTheme.colorScheme.onPrimaryContainer)
            Text(code!!.chunked(3).joinToString(" "), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, letterSpacing = 4.sp, color = MaterialTheme.colorScheme.onPrimaryContainer)
            TextButton({ Devices.stopPairing() }) { Text(t("Cancelar", "Cancel")) }
        }
        entering -> {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                JField(typed, { typed = it.filter { c -> c.isDigit() }.take(6) }, "123456", Modifier.weight(1f)) { Devices.enterCode(typed) }
                PillButton(t("Vincular", "Link"), null, { Devices.enterCode(typed) }, enabled = typed.length == 6)
            }
            if (pairStatus.isNotBlank()) Text(pairStatus, color = MaterialTheme.colorScheme.primary)
        }
        else -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton(t("Mostrar un código", "Show a code"), Icons.Rounded.Pin, { Devices.startPairing() }, primary = false)
            PillButton(t("Escribir un código", "Enter a code"), Icons.Rounded.Keyboard, { entering = true; Devices.pairStatus.value = "" }, primary = false)
        }
    }
    if (linked) TextButton({ Devices.unlink() }) {
        Icon(Icons.Rounded.LinkOff, null, tint = MaterialTheme.colorScheme.error); Spacer(Modifier.width(8.dp))
        Text(t("Desvincular este dispositivo", "Unlink this device"), color = MaterialTheme.colorScheme.error)
    }
}

/** Otro dispositivo pide algo: aceptar o rechazar. */
@Composable
fun DevicesAskDialog() {
    val ask by Devices.ask.collectAsState()
    val a = ask ?: return
    val (title, text) = when (a.kind) {
        "pull" -> t("¿Pasar la música a {0}?", "Move the music to {0}?").replace("{0}", a.name) to
            t("{0} quiere seguir escuchando «{1}» y la cola. Aquí se pausará.", "{0} wants to keep listening to \"{1}\" and the queue. It will pause here.").replace("{0}", a.name).replace("{1}", a.title)
        "push" -> t("¿Recibir la música de {0}?", "Receive the music from {0}?").replace("{0}", a.name) to
            t("«{0}» y la cola seguirán sonando aquí.", "\"{0}\" and the queue will keep playing here.").replace("{0}", a.title)
        else -> t("¿Vincular {0}?", "Link {0}?").replace("{0}", a.name) to
            t("Podrá ver qué suena aquí y pedirte la música (siempre tendrás que aceptarlo). Si no has sido tú, recházalo.", "It will see what's playing here and can ask for the music (you'll always have to accept). If it wasn't you, decline.")
    }
    fun answer(ok: Boolean) { if (a.kind == "pair") Devices.decidePair(a.at, ok) else Devices.decide(a.at, ok) }
    AlertDialog(
        onDismissRequest = {},
        icon = { Icon(Icons.Rounded.Devices, null) },
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton({ answer(true) }) { Text(if (a.kind == "pull") t("Pasar", "Move") else t("Aceptar", "Accept")) } },
        dismissButton = { TextButton({ answer(false) }) { Text(t("Rechazar", "Decline")) } },
    )
}

/** «Suena en tu móvil… ¿Pasar aquí?» al abrir la app. */
@Composable
fun HandoffOfferCard(modifier: Modifier = Modifier) {
    val offer by Devices.offer.collectAsState()
    val p = offer
    LaunchedEffect(p?.peer, p?.title) { if (p != null) { delay(20_000); if (Devices.offer.value == p) Devices.offer.value = null } }
    AnimatedVisibility(p != null, modifier, enter = fadeIn() + slideInVertically { it }, exit = fadeOut() + slideOutVertically { it }) {
        val c = p ?: return@AnimatedVisibility
        Row(
            Modifier.padding(20.dp).width(440.dp).shadow(24.dp, RoundedCornerShape(22.dp)).clip(RoundedCornerShape(22.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(22.dp)).padding(start = 12.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ArtBox(c.np?.optString("th")?.ifBlank { null }, c.peer + c.title, Modifier.size(44.dp), 10.dp, 20.dp)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(t("Suena en {0}", "Playing on {0}").replace("{0}", c.name), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, maxLines = 1)
                Text(c.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            PillButton(t("Pasar aquí", "Move here"), null, { Devices.pull(c) })
            RoundIcon(Icons.Rounded.Close, t("Cerrar", "Close"), { Devices.offer.value = null }, size = 34.dp)
        }
    }
}
