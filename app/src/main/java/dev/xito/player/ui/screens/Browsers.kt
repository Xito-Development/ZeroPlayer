package dev.xito.player.ui.screens

import dev.xito.player.data.I18n

import android.content.Context
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Environment
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.xito.player.data.MediaEntry
import dev.xito.player.data.MediaRepo
import dev.xito.player.data.Prefs
import dev.xito.player.data.formatSize
import dev.xito.player.playback.Player
import dev.xito.player.ui.components.Artwork
import dev.xito.player.ui.components.ExpressiveIconButton
import dev.xito.player.ui.components.ExpressiveTextButton
import dev.xito.player.ui.components.Gap
import dev.xito.player.ui.components.LocalActions
import dev.xito.player.ui.components.SectionTitle
import dev.xito.player.ui.components.bouncyClick
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.videolan.libvlc.interfaces.IMedia
import org.videolan.libvlc.util.MediaBrowser
import java.io.File

@Composable
private fun BrowserHeader(title: String, subtitle: String, onBack: () -> Unit, action: @Composable () -> Unit = {}) {
    Column(Modifier.statusBarsPadding().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 10.dp)) {
        Row {
            ExpressiveIconButton(Icons.AutoMirrored.Rounded.ArrowBack, onBack, description = I18n.L("Atrás"))
            Box(Modifier.weight(1f))
            action()
        }
        Gap(14.dp)
        Text(title, style = MaterialTheme.typography.displaySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.StartEllipsis)
    }
}

@Composable
private fun BrowserRow(icon: ImageVector, title: String, subtitle: String?, modifier: Modifier = Modifier, art: Any? = null, video: Boolean = false, trailing: @Composable () -> Unit = {}, onClick: () -> Unit) {
    Row(
        modifier.padding(horizontal = 16.dp, vertical = 3.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow).bouncyClick(onClick = onClick).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (art != null) Artwork(art, Modifier.size(48.dp), RoundedCornerShape(14.dp), video = video, iconSize = 22.dp)
        else Box(Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
        }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!subtitle.isNullOrBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        trailing()
    }
}

// ----------------------------------------------------------------- Almacenamiento

private fun storageRoots(context: Context): List<Pair<String, File>> {
    val out = ArrayList<Pair<String, File>>()
    val internal = Environment.getExternalStorageDirectory()
    out += I18n.L("Almacenamiento interno") to internal
    runCatching {
        context.getExternalFilesDirs(null).filterNotNull().forEach { dir ->
            val root = File(dir.absolutePath.substringBefore("/Android/"))
            if (root.absolutePath != internal.absolutePath && out.none { it.second.absolutePath == root.absolutePath }) out += I18n.L("Tarjeta SD o USB ({0})", root.name) to root
        }
    }
    return out
}

/** Explorador de carpetas del teléfono: muestra las carpetas y los archivos de vídeo y audio. */
@Composable
fun FileBrowser(bottomPad: Dp, onExit: () -> Unit) {
    val context = LocalContext.current
    val actions = LocalActions.current
    val roots = remember { storageRoots(context) }
    val videos by MediaRepo.videos.collectAsState()
    val audios by MediaRepo.audios.collectAsState()
    val known = remember(videos, audios) { (videos + audios).filter { it.path != null }.associateBy { it.path!! } }
    var dir by rememberSaveable { mutableStateOf(if (roots.size == 1) roots[0].second.absolutePath else null) }
    var entries by remember { mutableStateOf<List<File>?>(null) }

    LaunchedEffect(dir) {
        entries = null
        val d = dir
        entries = if (d == null) emptyList() else withContext(Dispatchers.IO) {
            runCatching {
                File(d).listFiles().orEmpty()
                    .filter { !it.name.startsWith(".") && (it.isDirectory || MediaEntry.isVideoName(it.name) || MediaEntry.isAudioName(it.name)) }
                    .sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
            }.getOrDefault(emptyList())
        }
    }

    val isRoot = dir != null && roots.any { it.second.absolutePath == dir }
    val goUp = {
        val d = dir
        when {
            d == null -> onExit()
            isRoot -> if (roots.size == 1) onExit() else dir = null
            else -> dir = File(d).parent
        }
    }
    BackHandler(onBack = goUp)

    fun entryOf(file: File) = known[file.absolutePath] ?: MediaEntry.fromFile(file)

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottomPad)) {
        item(key = "header") {
            val d = dir
            BrowserHeader(
                if (d == null) I18n.L("Almacenamiento") else if (isRoot) roots.first { it.second.absolutePath == d }.first else File(d).name,
                d ?: I18n.L("Elige dónde buscar"), goUp,
            )
        }
        val list = entries
        when {
            dir == null -> items(roots, key = { it.second.absolutePath }) { (label, root) ->
                BrowserRow(Icons.Rounded.SdStorage, label, root.absolutePath) { dir = root.absolutePath }
            }
            list == null -> item { Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { dev.xito.player.ui.components.LoadingBlob() } }
            list.isEmpty() -> item {
                Text(I18n.L("Aquí no hay carpetas ni archivos de vídeo o audio."), Modifier.padding(horizontal = 20.dp, vertical = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            else -> itemsIndexed(list, key = { _, f -> f.absolutePath }) { _, f ->
                if (f.isDirectory) {
                    BrowserRow(Icons.Rounded.Folder, f.name, null, Modifier.animateItem()) { dir = f.absolutePath }
                } else {
                    val e = entryOf(f)
                    BrowserRow(if (e.isVideo) Icons.Rounded.Movie else Icons.Rounded.MusicNote, f.name, formatSize(e.size), Modifier.animateItem(), art = e.art, video = e.isVideo) {
                        // Se reproduce junto con el resto de archivos del mismo tipo de la carpeta.
                        val siblings = list.filter { it.isFile && MediaEntry.isVideoName(it.name) == e.isVideo }.map { entryOf(it) }
                        val index = siblings.indexOfFirst { it.key == e.key }.coerceAtLeast(0)
                        if (e.isVideo) actions.playVideo(siblings, index) else Player.playQueue(siblings, index)
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------- Red local

private data class NetItem(val name: String, val uri: Uri, val isDir: Boolean)

/** Quita la contraseña de una dirección para poder mostrarla. */
private fun display(uri: Uri): String =
    "${uri.scheme}://${uri.host.orEmpty()}${if (uri.port > 0) ":${uri.port}" else ""}${uri.path.orEmpty().replace("//", "/")}"

/**
 * Explorador de la red local con el motor de VLC: servidores multimedia (UPnP/DLNA)
 * que se anuncian solos y carpetas compartidas (SMB, FTP, SFTP, NFS) añadidas a mano.
 */
@Composable
fun NetworkBrowser(bottomPad: Dp, onExit: () -> Unit) {
    val context = LocalContext.current
    val actions = LocalActions.current
    val servers by Prefs.servers.collectAsState()
    val stack = remember { mutableStateListOf<NetItem>() }
    var items by remember { mutableStateOf<List<NetItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var adding by remember { mutableStateOf(false) }
    val current = stack.lastOrNull()

    BackHandler { if (stack.isEmpty()) onExit() else stack.removeAt(stack.lastIndex) }

    // Necesario para que el teléfono reciba los anuncios de los servidores de la red.
    DisposableEffect(Unit) {
        val lock = runCatching {
            (context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).createMulticastLock("xito-red").apply { setReferenceCounted(false); acquire() }
        }.getOrNull()
        onDispose { runCatching { lock?.release() } }
    }

    DisposableEffect(current?.uri) {
        items = emptyList()
        loading = true
        val found = ArrayList<NetItem>()
        val browser = runCatching {
            Player.libVlc()?.let { lib ->
                MediaBrowser(lib, object : MediaBrowser.EventListener {
                    override fun onMediaAdded(index: Int, media: IMedia) {
                        val uri = media.uri ?: return
                        val name = runCatching { media.getMeta(IMedia.Meta.Title) }.getOrNull()?.takeIf { it.isNotBlank() }
                            ?: uri.lastPathSegment ?: uri.host ?: uri.toString()
                        val type = runCatching { media.type }.getOrDefault(IMedia.Type.Unknown)
                        val isDir = type == IMedia.Type.Directory || (type != IMedia.Type.File && !MediaEntry.isVideoName(name) && !MediaEntry.isAudioName(name))
                        if (isDir || MediaEntry.isVideoName(name) || MediaEntry.isAudioName(name) || type == IMedia.Type.File) {
                            if (found.none { it.uri == uri }) { found += NetItem(name, uri, isDir); items = found.sortedWith(compareBy({ !it.isDir }, { it.name.lowercase() })) }
                        }
                    }

                    override fun onMediaRemoved(index: Int, media: IMedia) {
                        val uri = media.uri ?: return
                        if (found.removeAll { it.uri == uri }) items = found.toList()
                    }

                    override fun onBrowseEnd() { loading = false }
                })
            }
        }.getOrNull()
        runCatching { if (current == null) browser?.discoverNetworkShares() else browser?.browse(current.uri, 0) }
        if (browser == null) loading = false
        onDispose { runCatching { browser?.release() } }
    }
    // La búsqueda de servidores no avisa de que ha terminado: se da por hecha a los pocos segundos.
    LaunchedEffect(current?.uri) { if (current == null) { delay(9000); loading = false } }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottomPad)) {
        item(key = "header") {
            BrowserHeader(current?.name ?: I18n.L("Red local"), current?.let { display(it.uri) } ?: I18n.L("Servidores y carpetas compartidas de tu wifi"), { if (stack.isEmpty()) onExit() else stack.removeAt(stack.lastIndex) }) {
                if (loading) dev.xito.player.ui.components.ExpressiveLoader(Modifier.padding(10.dp), size = 32.dp)
            }
        }
        if (current == null) {
            item(key = "add") {
                ExpressiveTextButton(I18n.L("Añadir servidor"), Icons.Rounded.Add, { adding = true }, Modifier.padding(horizontal = 16.dp).fillMaxWidth(), primary = false)
            }
            if (servers.isNotEmpty()) {
                item(key = "savedTitle") { Gap(8.dp); SectionTitle(I18n.L("Guardados")) }
                items(servers, key = { "s:${it}" }) { url ->
                    val uri = Uri.parse(url)
                    BrowserRow(Icons.Rounded.Dns, uri.host ?: url, display(uri), Modifier.animateItem(), trailing = {
                        IconButton({ Prefs.removeServer(url) }) { Icon(Icons.Rounded.Close, I18n.L("Quitar"), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }) { stack.add(NetItem(uri.host ?: url, uri, true)) }
                }
            }
            item(key = "foundTitle") { Gap(8.dp); SectionTitle(I18n.L("Encontrados en la red")) }
        }
        if (items.isEmpty()) {
            item(key = "empty") {
                Text(
                    when {
                        loading -> I18n.L("Buscando…")
                        current == null -> I18n.L("No se ha encontrado ningún servidor multimedia. Comprueba que estás en la wifi o añade uno con su dirección.")
                        else -> I18n.L("Vacío o sin acceso. Revisa la dirección, el usuario y la contraseña.")
                    },
                    Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(items, key = { "i:" + it.uri }) { item ->
            val video = MediaEntry.isVideoName(item.name)
            BrowserRow(if (item.isDir) (if (current == null) Icons.Rounded.Dns else Icons.Rounded.Folder) else if (video) Icons.Rounded.Movie else Icons.Rounded.MusicNote, item.name, if (current == null) display(item.uri) else null, Modifier.animateItem()) {
                if (item.isDir) stack.add(item) else actions.openUri(item.uri, item.name)
            }
        }
    }

    if (adding) AddServerDialog({ adding = false }) { url ->
        adding = false
        Prefs.addServer(url)
        val uri = Uri.parse(url)
        stack.add(NetItem(uri.host ?: url, uri, true))
    }
}

@Composable
private fun AddServerDialog(onDismiss: () -> Unit, onAdd: (String) -> Unit) {
    val protocols = listOf("smb", "ftp", "sftp", "nfs")
    var protocol by remember { mutableIntStateOf(0) }
    var host by remember { mutableStateOf("") }
    var folder by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    val shape = RoundedCornerShape(18.dp)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(I18n.L("Añadir servidor")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    protocols.forEachIndexed { i, p -> FilterChip(protocol == i, { protocol = i }, { Text(p.uppercase()) }) }
                }
                OutlinedTextField(host, { host = it.trim() }, Modifier.fillMaxWidth(), label = { Text(I18n.L("Dirección (p. ej. 192.168.1.20)")) }, singleLine = true, shape = shape, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                OutlinedTextField(folder, { folder = it }, Modifier.fillMaxWidth(), label = { Text(I18n.L("Carpeta (opcional)")) }, singleLine = true, shape = shape)
                OutlinedTextField(user, { user = it }, Modifier.fillMaxWidth(), label = { Text(I18n.L("Usuario (opcional)")) }, singleLine = true, shape = shape)
                OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), label = { Text(I18n.L("Contraseña (opcional)")) }, singleLine = true, shape = shape, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            }
        },
        confirmButton = {
            TextButton({
                val auth = if (user.isBlank()) "" else Uri.encode(user) + (if (password.isEmpty()) "" else ":" + Uri.encode(password)) + "@"
                val path = folder.trim().trim('/').split('/').filter { it.isNotBlank() }.joinToString("/") { Uri.encode(it) }
                onAdd("${protocols[protocol]}://${auth}${host}/" + path)
            }, enabled = host.isNotBlank()) { Text(I18n.L("Conectar")) }
        },
        dismissButton = { TextButton(onDismiss) { Text(I18n.L("Cancelar")) } },
    )
}
