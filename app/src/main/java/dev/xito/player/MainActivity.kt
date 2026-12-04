package dev.xito.player

import dev.xito.player.features.followVoiceBrightness
import dev.xito.player.data.I18n

import android.Manifest
import android.app.Activity
import android.app.RecoverableSecurityException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import dev.xito.player.data.Updater
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.lifecycle.lifecycleScope
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import dev.xito.player.data.Library
import dev.xito.player.data.MediaEntry
import dev.xito.player.data.MediaRepo
import dev.xito.player.data.Prefs
import dev.xito.player.playback.Player
import dev.xito.player.ui.components.AppActions
import dev.xito.player.ui.components.LocalActions
import dev.xito.player.ui.screens.HomeScreen
import dev.xito.player.ui.screens.Onboarding
import dev.xito.player.ui.theme.XitoTheme
import dev.xito.player.ui.theme.isDarkTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : ComponentActivity() {
    private val expandPlayer = mutableIntStateOf(0)
    private val pendingLink = mutableStateOf<String?>(null)
    private val transferRequest = androidx.compose.runtime.mutableIntStateOf(0)
    /** Desde el mosaico «¿Qué suena?» de Ajustes rápidos. */
    private val recognizeRequest = androidx.compose.runtime.mutableStateOf(false)
    private val refreshTick = mutableIntStateOf(0)
    /** Petición de cambiar de pestaña desde una notificación: (pestaña + 1) * 1000 + contador. */
    private val tabRequest = mutableIntStateOf(0)

    companion object {
        /** ¿Está la app a la vista? (para decidir si avisar con notificación). */
        @Volatile var visible = false
    }

    private val mediaPermissions: Array<String>
        get() = if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO)
        else if (Build.VERSION.SDK_INT >= 29) arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)

    private fun hasMediaPermission() = mediaPermissions.all { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }

    /** Confirmación del sistema para borrar un archivo que no ha creado la app. */
    private val deleteLauncher = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            // En Android 10 el permiso se concede primero y el borrado hay que repetirlo.
            pendingDelete?.let { if (Build.VERSION.SDK_INT < 30) runCatching { contentResolver.delete(it, null, null) } }
            refreshTick.intValue++
        }
        pendingDelete = null
    }
    private var pendingDelete: Uri? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        Library.init(this)
        Player.init(this)
        useHighRefreshRate()
        // «Te piden el mando desde la web»: al tocar la notificación se enciende.
        if (webStartAllowed(intent)) dev.xito.player.features.WebRemote.startCloud(this)

        val actions = AppActions(
            playVideo = { list, index -> VideoPlayerActivity.start(this, list, index) },
            showVideo = { VideoPlayerActivity.resume(this) },
            share = ::share,
            delete = ::delete,
            openUri = { uri, _ -> openUri(uri, null) },
        )

        setContent {
            XitoTheme {
                val settings by Prefs.settings.collectAsState()
                var splash by remember { mutableStateOf(savedInstanceState == null) }
                var granted by remember { mutableStateOf(hasMediaPermission()) }
                var asked by remember { mutableStateOf(false) }
                var resumes by remember { mutableIntStateOf(0) }
                val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
                    granted = hasMediaPermission()
                    // Si Android ya no muestra el aviso, se abre la pantalla de permisos de la app.
                    if (!granted && asked && mediaPermissions.none { ActivityCompat.shouldShowRequestPermissionRationale(this, it) }) {
                        runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))) }
                    }
                    asked = true
                }
                val request = {
                    val extra = if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.POST_NOTIFICATIONS) else emptyArray()
                    permissionLauncher.launch(mediaPermissions + extra)
                }
                val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) openUri(uri, null) }

                val onboarded = settings.onboarded
                LaunchedEffect(onboarded) { if (onboarded && !granted) request() }
                LaunchedEffect(granted, resumes, refreshTick.intValue) {
                    if (granted) { MediaRepo.refresh(this@MainActivity); dev.xito.player.features.Notifier.markMediaSeen() }
                    restoreSession()
                }
                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                    granted = hasMediaPermission()
                    resumes++
                }

                // Iconos de la barra de estado claros u oscuros según el tema de la app.
                val dark = isDarkTheme(settings)
                DisposableEffect(dark) {
                    val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                    enableEdgeToEdge(style, style)
                    onDispose {}
                }

                // Actualizaciones desde GitHub: comprueba al abrir y avisa si hay versión nueva.
                // Se mira SIEMPRE al abrir la app y, al volver a ella, si han pasado más de 15 minutos.
                val update by Updater.state.collectAsState()
                var dismissedVersion by remember { mutableStateOf<String?>(null) }
                val scope = rememberCoroutineScope()
                LaunchedEffect(Unit) { if (settings.autoUpdate) Updater.check(manual = false, minGapMs = if (savedInstanceState == null) 0 else 15 * 60_000L, context = this@MainActivity) }
                val updateVersion = when (val u = update) { is Updater.State.Available -> u.version; is Updater.State.Downloading -> u.version; is Updater.State.Ready -> u.version; is Updater.State.Installing -> u.version; else -> null }
                // Versión que enseña el aviso: se recuerda para que, si la descarga falla, el aviso siga abierto con el error.
                var sheetVersion by remember { mutableStateOf<String?>(null) }
                if (updateVersion != null && updateVersion != sheetVersion) sheetVersion = updateVersion
                val updateDismissed = sheetVersion != null && sheetVersion == dismissedVersion
                val showUpdate = update is Updater.State.Installing || !updateDismissed && (updateVersion != null || (update is Updater.State.Failed && sheetVersion != null))
                if (showUpdate) dev.xito.player.ui.components.UpdateSheet { dismissedVersion = sheetVersion }
                // Recién actualizada: enseñar las novedades una vez.
                var whatsNew by remember { mutableStateOf(dev.xito.player.data.Updater.takeWhatsNew()) }
                whatsNew?.let { (v, notes) -> if (!showUpdate) dev.xito.player.ui.components.WhatsNewSheet(v, notes) { whatsNew = null } }
                // Al volver de dar el permiso de instalar, se abre el instalador (el usuario ya pulsó "Permitir e instalar").
                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                    (Updater.state.value as? Updater.State.Ready)?.let { if (Updater.installRequested && Updater.canInstall(this@MainActivity) && !updateDismissed) Updater.install(this@MainActivity, it.file) }
                    if (Prefs.settings.value.autoUpdate) scope.launch { Updater.check(manual = false, minGapMs = 15 * 60_000L, context = this@MainActivity) }
                    dev.xito.player.features.Notifier.cancelUpdate(this@MainActivity)
                }
                // Puesta al día de yt-dlp (YouTube cambia a menudo).
                LaunchedEffect(Unit) { dev.xito.player.features.Resolver.update(this@MainActivity) }

                // Enlace compartido desde otra app (YouTube, navegador…): reproducir o descargar.
                // Alguien quiere enviarte archivos por la wifi.
                dev.xito.player.ui.screens.IncomingTransferDialog()
                if (recognizeRequest.value) dev.xito.player.ui.screens.WhatsPlayingDialog { recognizeRequest.value = false }
                pendingLink.value?.let { link -> dev.xito.player.ui.components.LinkSheet(link, onPlay = { pendingLink.value = null; openUri(Uri.parse(link), null) }, onDismiss = { pendingLink.value = null }) }

                if (!settings.onboarded) {
                    Onboarding { Prefs.update { it.copy(onboarded = true) } }
                } else CompositionLocalProvider(LocalActions provides actions) {
                    HomeScreen(
                        hasPermission = granted,
                        onRequestPermission = request,
                        onOpenFile = { runCatching { filePicker.launch(arrayOf("video/*", "audio/*", "application/octet-stream")) } },
                        onOpenUrl = { url -> Prefs.addRecent(url); openUri(Uri.parse(url), null) },
                        expandPlayer = expandPlayer.intValue,
                        tabRequest = tabRequest.intValue,
                        onContinueVideo = { handleIntent(Intent().putExtra("zp.open", "continue")) },
                        transferRequest = transferRequest.intValue,
                    )
                }

                if (settings.onboarded) {
                    // Un navegador pide entrar en el mando por internet: se acepta o se rechaza aquí.
                    dev.xito.player.ui.components.WebPairDialog()
                    // El control remoto web se apagó solo: ofrecer encenderlo otra vez.
                    if (savedInstanceState == null) dev.xito.player.ui.components.RemoteRestartPopup()
                    // Jam y tus dispositivos (2.26).
                    dev.xito.player.ui.components.JamPill()
                    dev.xito.player.ui.components.HandoffOffer()
                    dev.xito.player.ui.components.DevicesAskDialog()
                    dev.xito.player.ui.components.KeyboardHelpDialog()
                }
                // Al abrir: píldora "Buscando actualizaciones…" → "Tienes la última versión".
                if (settings.onboarded && settings.autoUpdate && savedInstanceState == null) {
                    androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize().statusBarsPadding().padding(top = 8.dp), contentAlignment = androidx.compose.ui.Alignment.TopCenter) {
                        dev.xito.player.ui.components.UpdateCheckPill(enabled = !splash)
                    }
                }
                // Animación de arranque (solo al abrir la app, no al girar la pantalla).
                if (splash) dev.xito.player.ui.components.SplashAnimation { splash = false }
            }
        }
        if (savedInstanceState == null) handleIntent(intent)
        dev.xito.player.features.Notifier.schedule(this)
        dev.xito.player.data.Shortcuts.publishAppShortcuts(this)
        followVoiceBrightness()
    }

    override fun onStart() {
        super.onStart(); visible = true; dev.xito.player.transfer.Transfer.onForeground()
        dev.xito.player.features.Devices.onForeground(true)
        // «Escuchar siempre»: el servicio del micrófono solo se puede arrancar con la app delante.
        val s = dev.xito.player.data.Prefs.settings.value
        if (s.voice && s.voiceAlways) dev.xito.player.features.VoiceService.start(this)
    }

    override fun onStop() {
        visible = false
        dev.xito.player.transfer.Transfer.onBackground()
        dev.xito.player.features.Devices.onForeground(false)
        super.onStop()
        if (Player.mini.value && !isChangingConfigurations) Player.pause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (webStartAllowed(intent)) { dev.xito.player.features.WebRemote.startCloud(this); return }
        handleIntent(intent)
    }

    /** Solo la notificación propia puede encender el mando (lleva una clave de un solo uso). */
    private fun webStartAllowed(i: Intent?): Boolean {
        val got = runCatching { i?.getStringExtra("startWebRemote") }.getOrNull() ?: return false
        val want = Prefs.getString("webStartNonce").orEmpty()
        if (want.length != 32 || !java.security.MessageDigest.isEqual(got.toByteArray(), want.toByteArray())) return false
        Prefs.putString("webStartNonce", "")
        return true
    }

    /** Deja lista, en pausa, la última cola de música si no hay nada sonando. */
    private suspend fun restoreSession() {
        if (!Prefs.settings.value.restoreQueue || Player.state.value.current != null) return
        val session = withContext(Dispatchers.IO) {
            Library.loadSession()?.let { (queue, index, position) ->
                val current = queue.getOrNull(index)
                // Se descartan las canciones cuyo archivo ya no existe.
                val alive = queue.filter { e -> e.path?.let { File(it).exists() } ?: true }
                if (alive.isEmpty()) null else Triple(alive, alive.indexOf(current).coerceAtLeast(0), if (current in alive) position else 0L)
            }
        } ?: return
        if (Player.state.value.current == null) Player.restore(session.first, session.second, session.third)
    }

    /** Archivos o enlaces abiertos desde otra app ("Abrir con…"). */
    private fun handleIntent(intent: Intent?) {
        // Acceso directo de la pantalla de inicio (o de los atajos del icono).
        dev.xito.player.data.Shortcuts.from(intent)?.let { dev.xito.player.data.Shortcuts.request.value = it; return }
        // Toque en una notificación de ZeroPlayer.
        when (intent?.getStringExtra("zp.open")) {
            "update" -> { lifecycleScope.launch { if (Updater.state.value !is Updater.State.Ready) Updater.check(manual = true, context = this@MainActivity) } }
            "recognize" -> recognizeRequest.value = true
            "videos" -> tabRequest.intValue = 1000 + (tabRequest.intValue % 1000 + 1) % 1000
            "music" -> tabRequest.intValue = 2000 + (tabRequest.intValue % 1000 + 1) % 1000
            "continue" -> lifecycleScope.launch {
                val k0 = Prefs.lastVideoKey()
                // Un vídeo de YouTube a medias: se abre su enlace (sigue donde lo dejaste).
                if (k0.startsWith("https://")) { openUri(Uri.parse(k0), null); return@launch }
                MediaRepo.refresh(this@MainActivity)
                val k = Prefs.lastVideoKey()
                val list = MediaRepo.videos.value
                val i = list.indexOfFirst { it.key == k }
                if (i >= 0) VideoPlayerActivity.start(this@MainActivity, list, i)
            }
        }
        intent?.removeExtra("zp.open")
        when (intent?.action) {
            Intent.ACTION_VIEW -> {
                val uri = intent.data ?: return
                // Seguridad: no se abren archivos de dentro de la propia app que otra app intente pasar.
                if (isPrivateFile(uri)) return
                // Enlace de un Jam (zeroplayer.pages.dev/jam/CÓDIGO): entrar.
                dev.xito.player.features.Jam.codeFrom(uri.toString())?.let { dev.xito.player.features.Jam.join(it); return }
                // Enlaces de webs (YouTube…): se pregunta si reproducir o descargar.
                if (dev.xito.player.features.Resolver.needsResolve(uri)) pendingLink.value = uri.toString() else openUri(uri, intent.type)
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                @Suppress("DEPRECATION") val list = intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty().filterNot { isPrivateFile(it) }
                // «Reproducir con ZeroPlayer» con varios archivos: se reproducen en orden.
                if (intent.component?.className?.endsWith("PlayShared") == true) { playShared(list, intent.type); return }
                // "Enviar a otro dispositivo" desde la galería u otra app: se abre Enviar archivos con ellos.
                if (list.isNotEmpty()) { dev.xito.player.transfer.Transfer.shared.value = list; transferRequest.intValue++ }
            }
            Intent.ACTION_SEND -> {
                @Suppress("DEPRECATION") val stream = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)?.takeUnless { isPrivateFile(it) }
                if (stream != null && intent.component?.className?.endsWith("SendFiles") == true) { dev.xito.player.transfer.Transfer.shared.value = listOf(stream); transferRequest.intValue++; return }
                // «Reproducir con ZeroPlayer» desde el menú Compartir.
                if (stream != null && intent.component?.className?.endsWith("PlayShared") == true) { playShared(listOf(stream), intent.type); return }
                val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
                val url = Regex("""https?://\S+""").find(text)?.value?.trimEnd('.', ',', ')', '»', '"') ?: return
                if (dev.xito.player.features.Resolver.isSafeWebUrl(url)) pendingLink.value = url
            }
        }
    }

    /**
     * ¿Es un archivo de dentro de la propia app (ajustes, sesiones, biblioteca…)? Otra app podría intentar pasárnoslo
     * con «Abrir con» o «Compartir» para que lo enviemos a otro dispositivo; esos se ignoran.
     */
    private fun isPrivateFile(uri: Uri): Boolean {
        // Las direcciones content:// de la propia app (sus archivos internos y carátulas) tampoco valen desde fuera.
        if (uri.scheme?.lowercase() == "content") return uri.authority?.let { it == packageName || it.startsWith("$packageName.") || it.startsWith("dev.xito.player.") } == true
        if (uri.scheme?.lowercase() != "file") return false
        val path = uri.path ?: return true
        return runCatching {
            val c = java.io.File(path).canonicalPath
            listOfNotNull(java.io.File(applicationInfo.dataDir).canonicalPath, filesDir.parentFile?.canonicalPath, getExternalFilesDir(null)?.parentFile?.canonicalPath)
                .any { d -> c == d || c.startsWith(d.trimEnd('/') + "/") }
        }.getOrDefault(true)
    }

    /** Archivos compartidos con «Reproducir con ZeroPlayer»: uno se abre como siempre; varios, en lista. */
    private fun playShared(uris: List<Uri>, mime: String?) {
        val list = uris.filter { it.scheme == "content" || it.scheme == "http" || it.scheme == "https" }
        if (list.isEmpty()) return
        if (list.size == 1) { openUri(list[0], mime); return }
        val entries = list.map { uri ->
            val name = MediaRepo.displayName(this, uri)
            val type = runCatching { contentResolver.getType(uri) }.getOrNull() ?: mime
            val audio = type?.startsWith("audio/") == true || (type?.startsWith("video/") != true && MediaEntry.isAudioName(name))
            MediaEntry.external(uri, name, isVideo = !audio)
        }
        // Si hay algún vídeo, se ven en el reproductor de vídeo; si todo es música, en el de música.
        if (entries.all { !it.isVideo }) { Player.playQueue(entries, 0); expandPlayer.intValue++ }
        else VideoPlayerActivity.start(this, entries, 0)
    }

    private fun openUri(uri: Uri, mime: String?) {
        val type = mime ?: runCatching { contentResolver.getType(uri) }.getOrNull()
        // Lista o canal de YouTube: se reproducen todos sus vídeos en orden.
        if (dev.xito.player.features.Resolver.isYoutubeList(uri.toString())) {
            lifecycleScope.launch {
                Player.notices.tryEmit(I18n.L("Abriendo la lista…"))
                val list = runCatching { dev.xito.player.features.Resolver.ytList(this@MainActivity, uri.toString()) }
                list.getOrNull()?.takeIf { it.isNotEmpty() }?.let { VideoPlayerActivity.start(this@MainActivity, it.map { v -> v.entry() }, 0) }
                    ?: android.widget.Toast.makeText(this@MainActivity, list.exceptionOrNull()?.let { dev.xito.player.features.Resolver.friendly(it) } ?: I18n.L("La lista está vacía"), android.widget.Toast.LENGTH_LONG).show()
            }
            return
        }
        if (dev.xito.player.features.Resolver.needsResolve(uri)) {
            // Se reproduce como vídeo; si resulta ser solo audio, pasa solo al reproductor de música.
            VideoPlayerActivity.start(this, listOf(MediaEntry.external(uri, uri.host ?: uri.toString(), isVideo = true)), 0)
            return
        }
        val name = uri.lastPathSegment ?: ""
        val audio = type?.startsWith("audio/") == true || (type?.startsWith("video/") != true && MediaEntry.isAudioName(name))
        val entry = MediaEntry.external(uri, MediaRepo.displayName(this, uri), isVideo = !audio)
        if (audio) {
            Player.playQueue(listOf(entry), 0)
            expandPlayer.intValue++
        } else {
            VideoPlayerActivity.start(this, listOf(entry), 0)
        }
    }

    /** Pantallas de 90/120 Hz: algunos móviles dejan las apps a 60 Hz si no lo piden. */
    private fun useHighRefreshRate() {
        if (android.os.Build.VERSION.SDK_INT < 23) return
        runCatching {
            @Suppress("DEPRECATION")
            val d = if (android.os.Build.VERSION.SDK_INT >= 30) display else windowManager.defaultDisplay
            d ?: return
            val cur = d.mode
            val best = d.supportedModes.filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }.maxByOrNull { it.refreshRate } ?: return
            if (best.refreshRate > cur.refreshRate + 1) window.attributes = window.attributes.apply { preferredDisplayModeId = best.modeId }
        }
    }

    private fun share(entry: MediaEntry) {
        if (entry.uri.scheme != "content") { toast(I18n.L("Este archivo no se puede compartir")); return }
        val send = Intent(Intent.ACTION_SEND)
            .setType(if (entry.isVideo) "video/*" else "audio/*")
            .putExtra(Intent.EXTRA_STREAM, entry.uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { startActivity(Intent.createChooser(send, I18n.L("Compartir «{0}»", entry.title))) }
    }

    private fun delete(entry: MediaEntry) {
        if (entry.uri.scheme != "content") { toast(I18n.L("Este archivo no se puede eliminar desde aquí")); return }
        if (Player.state.value.current?.key == entry.key) Player.stop()
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                // Android pide confirmación con su propio aviso.
                val request = MediaStore.createDeleteRequest(contentResolver, listOf(entry.uri))
                deleteLauncher.launch(IntentSenderRequest.Builder(request.intentSender).build())
            } else {
                contentResolver.delete(entry.uri, null, null)
                refreshTick.intValue++
            }
        } catch (e: SecurityException) {
            val recoverable = if (Build.VERSION.SDK_INT >= 29) e as? RecoverableSecurityException else null
            if (recoverable != null) {
                pendingDelete = entry.uri
                runCatching { deleteLauncher.launch(IntentSenderRequest.Builder(recoverable.userAction.actionIntent.intentSender).build()) }
            } else toast(I18n.L("No se pudo eliminar"))
        } catch (e: Exception) {
            toast(I18n.L("No se pudo eliminar"))
        }
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    /** Enviando a la tele: volumen del móvil = volumen de la tele. */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        // Teclado físico conectado: atajos (2.26).
        if (dev.xito.player.features.HardKeys.handle(this, event, video = false)) return true
        if (event.action == android.view.KeyEvent.ACTION_DOWN && Player.state.value.casting != null &&
            (event.keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP || event.keyCode == android.view.KeyEvent.KEYCODE_VOLUME_DOWN)) {
            if (Player.castVolumeStep(event.keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP)) return true
        }
        return super.dispatchKeyEvent(event)
    }

}
