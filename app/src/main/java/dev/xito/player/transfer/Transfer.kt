package dev.xito.player.transfer

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import dev.xito.player.data.I18n
import dev.xito.player.data.MediaRepo
import dev.xito.player.data.Prefs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface

/** Enviar y recibir en Android: guarda en Fotos, Vídeos, Música o Descargas y pregunta antes de aceptar. */
object Transfer {
    class Request(val from: String, val files: List<LocalSend.InFile>, val answer: CompletableDeferred<Boolean>)

    val request = MutableStateFlow<Request?>(null)
    /** Archivos compartidos desde otra app con "Enviar con ZeroPlayer". */
    val shared = MutableStateFlow<List<Uri>>(emptyList())
    /** Sube cada vez que algo pide abrir "Enviar archivos" (menú de una canción…). */
    val openRequests = MutableStateFlow(0)

    fun sendLater(uris: List<Uri>) { shared.value = uris; openRequests.value++ }

    private lateinit var app: Context
    lateinit var ls: LocalSend
        private set
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var lock: WifiManager.MulticastLock? = null
    private var foreground = 0

    val enabled: Boolean get() = Prefs.getString("lsReceive") != "0"

    val alias: String get() = Prefs.getString("lsAlias")?.ifBlank { null } ?: "ZeroPlayer · ${Build.MODEL}"

    fun init(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
        LocalSend.T.rejected = I18n.L("El otro dispositivo lo ha rechazado")
        LocalSend.T.busy = I18n.L("El otro dispositivo está recibiendo otra cosa")
        LocalSend.T.failed = I18n.L("No se pudo enviar")
        LocalSend.T.untrusted = I18n.L("El dispositivo no es quien dice ser")
        val fp = Prefs.getString("lsFingerprint")?.takeIf { it.length >= 16 } ?: LocalSend.newFingerprint().also { Prefs.putString("lsFingerprint", it) }
        ls = LocalSend(object : LocalSend.Host {
            override val alias get() = Transfer.alias
            override val model = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}"
            override val type = "mobile"
            override val fingerprint = fp

            override suspend fun accept(from: String, files: List<LocalSend.InFile>): Boolean {
                val r = Request(from, files, CompletableDeferred())
                request.value = r
                return try { r.answer.await() } finally { if (request.value === r) request.value = null }
            }

            override fun sink(file: LocalSend.InFile): LocalSend.Sink = sinkFor(file)

            override fun received(paths: List<String>) { scope.launch { runCatching { MediaRepo.refresh(app) } } }

            override fun beforeMulticast() {
                val wm = app.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
                lock = wm.createMulticastLock("zeroplayer-send").apply { setReferenceCounted(false); runCatching { acquire() } }
            }

            override fun afterMulticast() { runCatching { lock?.release() }; lock = null }
        })
    }

    /** La app pasa a primer plano: se puede recibir. */
    fun onForeground() { foreground++; if (enabled) ls.start() }

    /** La app se va: se deja de recibir (salvo que haya algo pasando). */
    fun onBackground() {
        foreground = (foreground - 1).coerceAtLeast(0)
        if (foreground > 0) return
        val p = ls.progress.value
        if (p != null && (p.state == LocalSend.Progress.State.RUNNING || p.state == LocalSend.Progress.State.WAITING)) return
        ls.stop()
    }

    fun setEnabled(on: Boolean) { Prefs.putString("lsReceive", if (on) "1" else "0"); if (on) ls.start() else ls.stop() }

    /** IPs de este móvil en la wifi (para escribirlas en el otro dispositivo si no se ven solos). */
    fun myIps(): List<String> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }.filterIsInstance<Inet4Address>().mapNotNull { it.hostAddress }
    }.getOrDefault(emptyList())

    /** Un archivo elegido para enviar. */
    fun outFile(uri: Uri, index: Int): LocalSend.OutFile? = runCatching {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "archivo"
        var size = -1L
        app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                c.getString(0)?.let { name = it }
                if (!c.isNull(1)) size = c.getLong(1)
            }
        }
        if (size < 0) size = app.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: -1
        if (size < 0) return null
        val mime = app.contentResolver.getType(uri) ?: "application/octet-stream"
        LocalSend.OutFile("f$index-${System.nanoTime()}", name, size, mime) { app.contentResolver.openInputStream(uri) ?: throw IllegalStateException(name) }
    }.getOrNull()

    /** Dónde se guarda lo que llega: fotos en Imágenes, vídeos en Películas, música en Música y lo demás en Descargas. */
    private fun sinkFor(f: LocalSend.InFile): LocalSend.Sink {
        val mime = f.mime.ifBlank { android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.name.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream" }
        if (Build.VERSION.SDK_INT >= 29) {
            val (collection, dir) = when {
                mime.startsWith("image/") -> MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to Environment.DIRECTORY_PICTURES
                mime.startsWith("video/") -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to Environment.DIRECTORY_MOVIES
                mime.startsWith("audio/") -> MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to Environment.DIRECTORY_MUSIC
                else -> MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to Environment.DIRECTORY_DOWNLOADS
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, f.name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "$dir/ZeroPlayer")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = app.contentResolver.insert(collection, values) ?: throw IllegalStateException(f.name)
            val out = app.contentResolver.openOutputStream(uri) ?: throw IllegalStateException(f.name)
            return object : LocalSend.Sink {
                override val out: OutputStream = out
                override fun finish(ok: Boolean): String? {
                    runCatching { out.close() }
                    if (!ok) { runCatching { app.contentResolver.delete(uri, null, null) }; return null }
                    app.contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
                    return uri.toString()
                }
            }
        }
        val base = when {
            mime.startsWith("image/") -> Environment.DIRECTORY_PICTURES
            mime.startsWith("video/") -> Environment.DIRECTORY_MOVIES
            mime.startsWith("audio/") -> Environment.DIRECTORY_MUSIC
            else -> Environment.DIRECTORY_DOWNLOADS
        }
        @Suppress("DEPRECATION")
        val dir = runCatching { File(Environment.getExternalStoragePublicDirectory(base), "ZeroPlayer").apply { mkdirs() } }.getOrNull()?.takeIf { it.canWrite() }
            ?: File(app.getExternalFilesDir(base), "ZeroPlayer").apply { mkdirs() }
        var target = File(dir, f.name)
        var n = 1
        while (target.exists()) { target = File(dir, f.name.substringBeforeLast('.') + " ($n)" + (f.name.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" })); n++ }
        val out = FileOutputStream(target)
        return object : LocalSend.Sink {
            override val out: OutputStream = out
            override fun finish(ok: Boolean): String? {
                runCatching { out.close() }
                if (!ok) { target.delete(); return null }
                android.media.MediaScannerConnection.scanFile(app, arrayOf(target.path), null, null)
                return target.path
            }
        }
    }
}
