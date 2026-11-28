package dev.xito.player.desktop

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.xito.player.transfer.LocalSend
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.prefs.Preferences

/** Enviar y recibir archivos por la wifi (compatible con ZeroPlayer en Android y con LocalSend). */
object Transfer {
    class Request(val from: String, val files: List<LocalSend.InFile>, val answer: CompletableDeferred<Boolean>)

    val request = MutableStateFlow<Request?>(null)
    /** Archivos soltados en la ventana estando en «Enviar archivos». */
    val dropped = MutableStateFlow<List<File>>(emptyList())
    private val prefs = Preferences.userRoot().node("dev/xito/zeroplayer")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val folder: File get() = File(prefs.get("lsFolder", File(System.getProperty("user.home"), "Downloads/ZeroPlayer").path))
    var enabled: Boolean
        get() = prefs.getBoolean("lsReceive", true)
        set(v) { prefs.putBoolean("lsReceive", v); if (v) ls.start() else ls.stop() }

    val alias: String get() = "ZeroPlayer · " + (runCatching { java.net.InetAddress.getLocalHost().hostName }.getOrNull()?.takeIf { it.isNotBlank() } ?: "PC")

    val ls: LocalSend by lazy {
        LocalSend.T.rejected = t("El otro dispositivo lo ha rechazado", "The other device declined")
        LocalSend.T.busy = t("El otro dispositivo está recibiendo otra cosa", "The other device is busy receiving")
        LocalSend.T.failed = t("No se pudo enviar", "Couldn't send")
        LocalSend.T.untrusted = t("El dispositivo no es quien dice ser", "The device isn't who it claims to be")
        val fp = prefs.get("lsFingerprint", "").takeIf { it.length >= 16 } ?: LocalSend.newFingerprint().also { prefs.put("lsFingerprint", it) }
        LocalSend(object : LocalSend.Host {
            override val alias get() = Transfer.alias
            override val model = System.getProperty("os.name")
            override val type = "desktop"
            override val fingerprint = fp
            override suspend fun accept(from: String, files: List<LocalSend.InFile>): Boolean {
                val r = Request(from, files, CompletableDeferred())
                request.value = r
                return try { r.answer.await() } finally { if (request.value === r) request.value = null }
            }
            override fun sink(file: LocalSend.InFile): LocalSend.Sink {
                val dir = folder.apply { mkdirs() }
                var target = File(dir, file.name)
                var n = 1
                while (target.exists()) { target = File(dir, file.nameWithoutExt() + " ($n)" + file.ext()); n++ }
                val out = target.outputStream()
                return object : LocalSend.Sink {
                    override val out = out
                    override fun finish(ok: Boolean): String? { runCatching { out.close() }; if (!ok) { target.delete(); return null }; return target.path }
                }
            }
            override fun received(paths: List<String>) {
                Engine.notices.tryEmit(t("Archivos recibidos en {0}", "Files received in {0}").replace("{0}", folder.path))
                scope.launch { runCatching { Library.scan() } }
            }
        })
    }

    private fun LocalSend.InFile.nameWithoutExt() = name.substringBeforeLast('.')
    private fun LocalSend.InFile.ext() = name.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" }

    fun start() { if (enabled) ls.start() }

    fun ips(): List<String> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback && !it.isVirtual }
            .flatMap { it.inetAddresses.toList() }.filterIsInstance<Inet4Address>().mapNotNull { it.hostAddress }
    }.getOrDefault(emptyList())

    fun outFile(f: File, i: Int) = LocalSend.OutFile("f$i-${System.nanoTime()}", f.name, f.length(),
        runCatching { java.nio.file.Files.probeContentType(f.toPath()) }.getOrNull() ?: "application/octet-stream") { f.inputStream() }

    /** Asistente de Bluetooth de Windows (enviar o recibir). */
    fun bluetooth(receive: Boolean) {
        runCatching { ProcessBuilder(if (receive) listOf("fsquirt.exe", "-receive") else listOf("fsquirt.exe", "-send")).start() }
            .onFailure { Engine.notices.tryEmit(t("Este PC no tiene Bluetooth o está apagado", "This PC has no Bluetooth or it's off")) }
    }
}

private fun sizeText(b: Long): String = when {
    b >= 1L shl 30 -> "%.1f GB".format(b / (1L shl 30).toDouble())
    b >= 1L shl 20 -> "%.1f MB".format(b / (1L shl 20).toDouble())
    b >= 1024 -> "${b / 1024} KB"
    else -> "$b B"
}

@Composable
fun TransferScreen() {
    val scope = rememberCoroutineScope()
    val devices by Transfer.ls.devices.collectAsState()
    val running by Transfer.ls.running.collectAsState()
    val picked = remember { mutableStateListOf<File>() }
    var receiving by remember { mutableStateOf(Transfer.enabled) }
    var ip by remember { mutableStateOf("") }
    var ipError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { Transfer.ls.start(); Transfer.ls.announce() }
    val drop by Transfer.dropped.collectAsState()
    LaunchedEffect(drop) {
        if (drop.isEmpty()) return@LaunchedEffect
        drop.flatMap { f -> if (f.isDirectory) f.walkTopDown().maxDepth(2).filter { it.isFile }.toList() else listOf(f) }
            .filter { it.isFile && picked.none { p -> p.path == it.path } }.forEach { picked += it }
        Transfer.dropped.value = emptyList()
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 110.dp)) {
        item { Header(t("Enviar archivos", "Send files"), t("Fotos, vídeos y música entre tu PC y tus móviles por la wifi (compatible con LocalSend)", "Photos, videos and music between your PC and phones over Wi-Fi (LocalSend compatible)"), null, null) }
        item {
            Column(Modifier.padding(horizontal = 32.dp).widthIn(max = 980.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.primaryContainer).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Wifi, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(t("Visible como «{0}»", "Visible as \"{0}\"").replace("{0}", Transfer.alias), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                        Text(if (receiving && running) t("Recibiendo · {0} · se guarda en {1}", "Receiving · {0} · saved to {1}").replace("{0}", Transfer.ips().joinToString(", ")).replace("{1}", Transfer.folder.path) else t("No recibes archivos ahora", "Not receiving files now"),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f))
                    }
                    Switch(receiving, { receiving = it; Transfer.enabled = it })
                }
                TransferProgressCard()
                Text(t("1. Elige qué enviar", "1. Choose what to send"), style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PillButton(t("Elegir archivos", "Choose files"), Icons.Rounded.Add, {
                        NativeDialogs.openFiles(true).filter { it.isFile && picked.none { p -> p.path == it.path } }.forEach { picked += it }
                    })
                    if (picked.isNotEmpty()) PillButton(t("Quitar todo", "Clear"), Icons.Rounded.Close, { picked.clear() }, primary = false)
                }
                picked.forEach { f ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(f.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(sizeText(f.length()), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.width(8.dp))
                        RoundIcon(Icons.Rounded.Close, t("Quitar", "Remove"), { picked.remove(f) }, size = 28.dp)
                    }
                }
                Text(t("2. Haz clic en a quién enviarlo", "2. Click who to send it to"), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium)
                if (devices.isEmpty()) Searching()
                devices.forEach { d ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainer).border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
                            .pointerHoverIcon(Hand).clickable {
                                if (picked.isEmpty()) { Engine.notices.tryEmit(t("Elige primero qué enviar", "Choose what to send first")); return@clickable }
                                val files = picked.mapIndexed { i, f -> Transfer.outFile(f, i) }
                                scope.launch { if (Transfer.ls.send(d, files)) picked.clear() }
                            }.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(42.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
                            Icon(if (d.type == "mobile") Icons.Rounded.PhoneAndroid else Icons.Rounded.Computer, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                        }
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(d.alias, style = MaterialTheme.typography.titleSmall)
                            Text(listOfNotNull(d.model, if (d.zero) "ZeroPlayer" else "LocalSend", d.ip).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Icon(Icons.Rounded.Upload, null, tint = MaterialTheme.colorScheme.primary)
                    }
                }
                // Añadir por IP si la red no deja que se vean solos.
                Row(Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        if (ip.isEmpty()) Text(t("¿No sale? Escribe la IP del otro dispositivo", "Not listed? Type the other device's IP"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        BasicTextField(ip, { ip = it.trim(); ipError = null }, singleLine = true, textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface), cursorBrush = SolidColor(MaterialTheme.colorScheme.primary), modifier = Modifier.fillMaxWidth())
                    }
                    PillButton(t("Añadir", "Add"), null, { scope.launch { if (Transfer.ls.addByIp(ip) == null) ipError = t("No responde en esa IP", "No answer at that IP") else ip = "" } }, enabled = ip.isNotBlank())
                }
                ipError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Text(t("Bluetooth (más lento)", "Bluetooth (slower)"), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PillButton(t("Enviar por Bluetooth", "Send via Bluetooth"), Icons.Rounded.Bluetooth, { Transfer.bluetooth(false) }, primary = false)
                    PillButton(t("Recibir por Bluetooth", "Receive via Bluetooth"), Icons.Rounded.Download, { Transfer.bluetooth(true) }, primary = false)
                    PillButton(t("Abrir carpeta", "Open folder"), Icons.Rounded.Folder, { runCatching { Transfer.folder.mkdirs(); java.awt.Desktop.getDesktop().open(Transfer.folder) } }, primary = false)
                }
            }
        }
    }
}

@Composable
private fun Searching() {
    val tr by rememberInfiniteTransition().animateFloat(0f, 1f, infiniteRepeatable(tween(2000, easing = LinearEasing)))
    val c = MaterialTheme.colorScheme.primary
    Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(56.dp)) {
            for (i in 0..2) { val k = (tr + i / 3f) % 1f; drawCircle(c.copy(alpha = 0.45f * (1f - k)), size.minDimension / 2 * (0.2f + 0.8f * k), style = Stroke(2.dp.toPx())) }
            drawCircle(c, 4.dp.toPx())
        }
        Column(Modifier.padding(start = 12.dp)) {
            Text(t("Buscando en tu wifi…", "Searching your Wi-Fi…"), style = MaterialTheme.typography.titleSmall)
            Text(t("Abre ZeroPlayer (Enviar archivos) o LocalSend en el móvil, en la misma wifi.", "Open ZeroPlayer (Send files) or LocalSend on the phone, on the same Wi-Fi."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun TransferProgressCard() {
    val p by Transfer.ls.progress.collectAsState()
    AnimatedVisibility(p != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        val x = p ?: return@AnimatedVisibility
        val done = x.state == LocalSend.Progress.State.DONE
        val failed = x.state == LocalSend.Progress.State.FAILED || x.state == LocalSend.Progress.State.CANCELLED
        fun r(s: String) = s.replace("{0}", x.peer)
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(if (failed) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer).padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(when { done -> Icons.Rounded.CheckCircle; x.incoming -> Icons.Rounded.Download; else -> Icons.Rounded.Upload }, null)
                Text(
                    when {
                        x.state == LocalSend.Progress.State.WAITING && !x.incoming -> r(t("Esperando a que «{0}» acepte…", "Waiting for \"{0}\" to accept…"))
                        x.state == LocalSend.Progress.State.WAITING -> r(t("«{0}» quiere enviarte archivos", "\"{0}\" wants to send you files"))
                        done && x.incoming -> r(t("Recibido de «{0}»", "Received from \"{0}\""))
                        done -> r(t("Enviado a «{0}»", "Sent to \"{0}\""))
                        x.state == LocalSend.Progress.State.CANCELLED -> t("Cancelado", "Cancelled")
                        failed -> x.message ?: t("No se pudo enviar", "Couldn't send")
                        x.incoming -> r(t("Recibiendo de «{0}»", "Receiving from \"{0}\""))
                        else -> r(t("Enviando a «{0}»", "Sending to \"{0}\""))
                    }, Modifier.weight(1f).padding(horizontal = 10.dp), style = MaterialTheme.typography.titleSmall,
                )
                if (done || failed) RoundIcon(Icons.Rounded.Close, t("Cerrar", "Close"), { Transfer.ls.progress.value = null }, size = 30.dp)
                else TextButton({ Transfer.ls.cancel() }) { Text(t("Cancelar", "Cancel")) }
            }
            if (!done && !failed) {
                Text("${x.fileName} · ${x.finished}/${x.files}", style = MaterialTheme.typography.bodySmall, maxLines = 1)
                Spacer(Modifier.height(8.dp))
                if (x.total > 0 && x.state == LocalSend.Progress.State.RUNNING) LinearProgressIndicator({ (x.done / x.total.toFloat()).coerceIn(0f, 1f) }, Modifier.fillMaxWidth().height(6.dp).clip(CircleShape))
                else LinearProgressIndicator(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape))
                Text("${sizeText(x.done)} / ${sizeText(x.total)}", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

/** Pregunta: alguien quiere enviarte archivos (sale en cualquier sección). */
@Composable
fun IncomingTransferDialog() {
    val r by Transfer.request.collectAsState()
    val req = r ?: return
    AlertDialog(
        onDismissRequest = {},
        icon = { Icon(Icons.Rounded.Download, null) },
        title = { Text(t("«{0}» quiere enviarte archivos", "\"{0}\" wants to send you files").replace("{0}", req.from)) },
        text = {
            Column {
                req.files.take(8).forEach { f -> Text("• ${f.name} (${sizeText(f.size)})", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                if (req.files.size > 8) Text(t("y {0} más", "and {0} more").replace("{0}", (req.files.size - 8).toString()))
                Spacer(Modifier.height(6.dp))
                Text(t("Total: {0} · se guarda en {1}", "Total: {0} · saved to {1}").replace("{0}", sizeText(req.files.sumOf { it.size })).replace("{1}", Transfer.folder.path), style = MaterialTheme.typography.labelLarge)
            }
        },
        confirmButton = { TextButton({ req.answer.complete(true); Transfer.request.value = null }) { Text(t("Aceptar", "Accept")) } },
        dismissButton = { TextButton({ req.answer.complete(false); Transfer.request.value = null }) { Text(t("Rechazar", "Decline")) } },
    )
}
