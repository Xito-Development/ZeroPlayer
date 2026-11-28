package dev.xito.player.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.xito.player.data.I18n
import dev.xito.player.playback.Player
import dev.xito.player.transfer.LocalSend
import dev.xito.player.transfer.Transfer
import dev.xito.player.ui.components.ExpressiveTextButton
import dev.xito.player.ui.components.Gap
import kotlinx.coroutines.launch

private data class Picked(val uri: Uri, val file: LocalSend.OutFile)

private fun sizeText(b: Long): String = when {
    b >= 1L shl 30 -> "%.1f GB".format(b / (1L shl 30).toDouble())
    b >= 1L shl 20 -> "%.1f MB".format(b / (1L shl 20).toDouble())
    b >= 1024 -> "${b / 1024} KB"
    else -> "$b B"
}

/** Enviar y recibir archivos por la wifi (como LocalSend) o por Bluetooth. */
@Composable
fun TransferScreen(bottomPad: Dp, onExit: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val devices by Transfer.ls.devices.collectAsState()
    val running by Transfer.ls.running.collectAsState()
    val shared by Transfer.shared.collectAsState()
    val picked = remember { mutableStateListOf<Picked>() }
    var addIp by remember { mutableStateOf(false) }
    var receiving by remember { mutableStateOf(Transfer.enabled) }
    BackHandler(onBack = onExit)

    fun add(uris: List<Uri>) {
        scope.launch {
            val start = picked.size
            uris.forEachIndexed { i, u ->
                if (picked.none { it.uri == u }) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Transfer.outFile(u, start + i) }?.let { picked += Picked(u, it) }
            }
        }
    }
    // Lo que llega compartido desde otra app ("Enviar a otro dispositivo").
    androidx.compose.runtime.LaunchedEffect(shared) { if (shared.isNotEmpty()) { add(shared); Transfer.shared.value = emptyList() } }
    androidx.compose.runtime.LaunchedEffect(Unit) { Transfer.ls.start(); Transfer.ls.announce() }

    val media = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(100)) { add(it) }
    val docs = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { add(it) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottomPad + 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(Modifier.statusBarsPadding().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onExit) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, I18n.L("Atrás")) }
                Column(Modifier.weight(1f)) {
                    Text(I18n.L("Enviar archivos"), style = MaterialTheme.typography.headlineMedium)
                    Text(I18n.L("Fotos, vídeos y música a otro móvil o PC"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        // Tú: cómo te ven los demás y si aceptas recibir.
        item {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(MaterialTheme.colorScheme.primaryContainer).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Wifi, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(I18n.L("Visible como «{0}»", Transfer.alias), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onPrimaryContainer, maxLines = 2)
                    Text(if (receiving && running) I18n.L("Recibiendo en la wifi · {0}", Transfer.myIps().joinToString(", ")) else I18n.L("No recibes archivos ahora"),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f))
                }
                Switch(receiving, { receiving = it; Transfer.setEnabled(it) })
            }
        }
        item { TransferProgressCard() }
        // Qué enviar.
        item {
            Text(I18n.L("1. Elige qué enviar"), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.titleMedium)
            Gap(8.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ExpressiveTextButton(I18n.L("Fotos y vídeos"), Icons.Rounded.PhotoLibrary, { media.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }, Modifier.weight(1f))
                ExpressiveTextButton(I18n.L("Archivos"), Icons.Rounded.Add, { docs.launch(arrayOf("*/*")) }, Modifier.weight(1f), primary = false)
            }
        }
        items(picked, key = { it.uri.toString() }) { p ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainerLow).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(iconFor(p.file.mime), null, tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(p.file.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(sizeText(p.file.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton({ picked.remove(p) }) { Icon(Icons.Rounded.Close, I18n.L("Quitar")) }
            }
        }
        if (picked.isNotEmpty()) item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(I18n.L("{0} archivos · {1}", picked.size.toString(), sizeText(picked.sumOf { it.file.size })), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton({ picked.clear() }) { Text(I18n.L("Quitar todo")) }
            }
        }
        // A quién.
        item {
            Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(I18n.L("2. Toca a quién enviarlo"), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton({ addIp = true }) { Text(I18n.L("Por IP")) }
            }
        }
        if (devices.isEmpty()) item { SearchingCard() }
        items(devices, key = { it.fingerprint }) { d ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(MaterialTheme.colorScheme.surfaceContainer).clickable {
                    if (picked.isEmpty()) { Player.notices.tryEmit(I18n.L("Elige primero qué enviar")); return@clickable }
                    val files = picked.map { it.file }
                    scope.launch { if (Transfer.ls.send(d, files)) picked.clear() }
                }.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(46.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
                    Icon(if (d.type == "mobile") Icons.Rounded.PhoneAndroid else Icons.Rounded.Computer, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                }
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(d.alias, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(listOfNotNull(d.model, if (d.zero) "ZeroPlayer" else "LocalSend", d.ip).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
                Icon(Icons.Rounded.Upload, null, tint = MaterialTheme.colorScheme.primary)
            }
        }
        // Bluetooth: con el envío de Android (sirve para PCs con Bluetooth y móviles sin la app).
        item {
            Gap(6.dp)
            ExpressiveTextButton(I18n.L("Enviar por Bluetooth"), Icons.Rounded.Bluetooth, {
                if (picked.isEmpty()) { Player.notices.tryEmit(I18n.L("Elige primero qué enviar")); return@ExpressiveTextButton }
                val uris = ArrayList(picked.map { it.uri })
                val intent = (if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0]) else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris))
                    .setType(picked.map { it.file.mime }.distinct().singleOrNull() ?: "*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                val bt = Intent(intent).setPackage("com.android.bluetooth")
                runCatching { context.startActivity(bt) }.onFailure { runCatching { context.startActivity(Intent.createChooser(intent, I18n.L("Enviar por Bluetooth"))) } }
            }, Modifier.fillMaxWidth(), primary = false)
            Text(I18n.L("Por wifi es mucho más rápido. En el PC, para recibir por Bluetooth usa «Recibir archivos» en la configuración de Bluetooth de Windows (o en ZeroPlayer para Windows)."),
                Modifier.padding(8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    if (addIp) {
        var ip by remember { mutableStateOf("") }
        var error by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { addIp = false },
            title = { Text(I18n.L("Añadir por IP")) },
            text = {
                Column {
                    Text(I18n.L("Escribe la IP que sale en el otro dispositivo (por ejemplo 192.168.1.20)."), style = MaterialTheme.typography.bodySmall)
                    Gap(8.dp)
                    OutlinedTextField(ip, { ip = it.trim(); error = null }, singleLine = true, placeholder = { Text("192.168.1.20") })
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = { TextButton({ scope.launch { if (Transfer.ls.addByIp(ip) != null) addIp = false else error = I18n.L("No responde en esa IP") } }) { Text(I18n.L("Añadir")) } },
            dismissButton = { TextButton({ addIp = false }) { Text(I18n.L("Cancelar")) } },
        )
    }
}

private fun iconFor(mime: String) = when {
    mime.startsWith("image/") -> Icons.Rounded.Image
    mime.startsWith("video/") -> Icons.Rounded.Movie
    mime.startsWith("audio/") -> Icons.Rounded.AudioFile
    else -> Icons.Rounded.Description
}

/** Radar mientras se buscan otros dispositivos. */
@Composable
private fun SearchingCard() {
    val t by rememberInfiniteTransition(label = "lsRadar").animateFloat(0f, 1f, infiniteRepeatable(tween(2000, easing = LinearEasing)), label = "r")
    val c = MaterialTheme.colorScheme.primary
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.size(110.dp)) {
            for (i in 0..2) {
                val k = (t + i / 3f) % 1f
                drawCircle(c.copy(alpha = 0.45f * (1f - k)), size.minDimension / 2 * (0.2f + 0.8f * k), style = Stroke(2.dp.toPx()))
            }
            drawCircle(c, 6.dp.toPx())
        }
        Text(I18n.L("Buscando en tu wifi…"), style = MaterialTheme.typography.titleSmall)
        Text(I18n.L("Abre ZeroPlayer (Enviar archivos) o LocalSend en el otro móvil o PC, conectado a la misma wifi."),
            Modifier.padding(horizontal = 24.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Tarjeta con lo que se está enviando o recibiendo. */
@Composable
fun TransferProgressCard() {
    val p by Transfer.ls.progress.collectAsState()
    AnimatedVisibility(p != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        val x = p ?: return@AnimatedVisibility
        val done = x.state == LocalSend.Progress.State.DONE
        val failed = x.state == LocalSend.Progress.State.FAILED || x.state == LocalSend.Progress.State.CANCELLED
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(if (failed) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer).padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(when { done -> Icons.Rounded.CheckCircle; x.incoming -> Icons.Rounded.Download; else -> Icons.Rounded.Upload }, null)
                Text(
                    when {
                        x.state == LocalSend.Progress.State.WAITING && !x.incoming -> I18n.L("Esperando a que «{0}» acepte…", x.peer)
                        x.state == LocalSend.Progress.State.WAITING -> I18n.L("«{0}» quiere enviarte archivos", x.peer)
                        done && x.incoming -> I18n.L("Recibido de «{0}»", x.peer)
                        done -> I18n.L("Enviado a «{0}»", x.peer)
                        x.state == LocalSend.Progress.State.CANCELLED -> I18n.L("Cancelado")
                        failed -> x.message ?: I18n.L("No se pudo enviar")
                        x.incoming -> I18n.L("Recibiendo de «{0}»", x.peer)
                        else -> I18n.L("Enviando a «{0}»", x.peer)
                    },
                    Modifier.weight(1f).padding(horizontal = 10.dp), style = MaterialTheme.typography.titleSmall,
                )
                if (done || failed) IconButton({ Transfer.ls.progress.value = null }) { Icon(Icons.Rounded.Close, I18n.L("Cerrar")) }
                else TextButton({ Transfer.ls.cancel() }) { Text(I18n.L("Cancelar")) }
            }
            if (!done && !failed) {
                Text("${x.fileName} · ${x.finished}/${x.files}", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Gap(8.dp)
                if (x.total > 0 && x.state == LocalSend.Progress.State.RUNNING) LinearProgressIndicator({ (x.done / x.total.toFloat()).coerceIn(0f, 1f) }, Modifier.fillMaxWidth().height(6.dp).clip(CircleShape))
                else LinearProgressIndicator(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape))
                Text("${sizeText(x.done)} / ${sizeText(x.total)}", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelSmall)
            } else if (done && x.incoming) {
                Text(I18n.L("Guardado en Imágenes, Películas, Música o Descargas (carpeta ZeroPlayer). Lo que sea música o vídeo ya sale en la app."),
                    style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** Pregunta global: alguien quiere enviarte archivos (sale encima de cualquier pantalla). */
@Composable
fun IncomingTransferDialog() {
    val r by Transfer.request.collectAsState()
    val req = r ?: return
    AlertDialog(
        onDismissRequest = {},
        icon = { Icon(Icons.Rounded.Download, null) },
        title = { Text(I18n.L("«{0}» quiere enviarte archivos", req.from)) },
        text = {
            Column {
                req.files.take(6).forEach { f -> Text("• ${f.name} (${sizeText(f.size)})", style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                if (req.files.size > 6) Text(I18n.L("y {0} más", (req.files.size - 6).toString()), style = MaterialTheme.typography.bodySmall)
                Gap(6.dp)
                Text(I18n.L("Total: {0}", sizeText(req.files.sumOf { it.size })), style = MaterialTheme.typography.labelLarge, color = Color.Unspecified)
            }
        },
        confirmButton = { TextButton({ req.answer.complete(true); Transfer.request.value = null }) { Text(I18n.L("Aceptar")) } },
        dismissButton = { TextButton({ req.answer.complete(false); Transfer.request.value = null }) { Text(I18n.L("Rechazar")) } },
    )
}
