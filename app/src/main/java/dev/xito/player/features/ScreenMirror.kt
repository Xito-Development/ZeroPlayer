package dev.xito.player.features

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Surface
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import dev.xito.player.R
import dev.xito.player.data.I18n
import dev.xito.player.data.MediaEntry
import dev.xito.player.playback.Player
import dev.xito.player.transfer.MiniHttp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

/**
 * Duplicar la pantalla del móvil en ZeroPlayer TV (2.27). El móvil graba su pantalla (y el sonido de las apps, si
 * Android lo deja), lo comprime en vídeo H.264 + AAC y se lo sirve a la tele como una emisión en directo
 * (MPEG-TS) por la wifi de casa; la tele la abre con su motor de VLC con muy poco retraso.
 * Solo la tele elegida puede abrirla, con una dirección imposible de adivinar.
 */
object ScreenMirror {
    /** Tele a la que se está duplicando (null: no se duplica). */
    val active = MutableStateFlow<TvLink.Device?>(null)

    /** Lo pide la pantalla tras aceptar Android la grabación ([resultCode] y [data] de su ventana). */
    fun start(context: Context, device: TvLink.Device, resultCode: Int, data: Intent) {
        val i = Intent(context, MirrorService::class.java)
            .putExtra("code", resultCode).putExtra("data", data)
            .putExtra("host", device.host).putExtra("port", device.port).putExtra("name", device.name).putExtra("manual", device.manual)
        runCatching { ContextCompat.startForegroundService(context, i) }
            .onFailure { Player.notices.tryEmit(I18n.L("No se pudo duplicar la pantalla")) }
    }

    fun stop(context: Context) {
        if (active.value == null) return
        runCatching { context.startService(Intent(context, MirrorService::class.java).setAction(MirrorService.STOP)) }
    }

    fun canCaptureAudio(context: Context) = Build.VERSION.SDK_INT >= 29 &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
}

class MirrorService : Service() {
    companion object { const val STOP = "dev.xito.player.mirror.STOP" }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val main = Handler(Looper.getMainLooper())
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    @Volatile private var video: MediaCodec? = null
    private var videoSurface: Surface? = null
    @Volatile private var running = false
    private var device: TvLink.Device? = null
    private val token = java.security.SecureRandom().let { r -> ByteArray(16).also(r::nextBytes).joinToString("") { "%02x".format(it) } }
    private val http = MiniHttp("zp-mirror", ::serve)
    private var mux = TsMux(audio = false)
    private val clients = CopyOnWriteArrayList<Client>()
    private var lastKeyAsk = 0L
    private var portrait = true
    @Volatile private var videoGen = 0

    private class Client { val q = ArrayBlockingQueue<ByteArray>(400); @Volatile var waitKey = true }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) { finish(stopTv = true); return START_NOT_STICKY }
        if (running) return START_NOT_STICKY
        val code = intent?.getIntExtra("code", 0) ?: 0
        @Suppress("DEPRECATION")
        val data: Intent? = if (Build.VERSION.SDK_INT >= 33) intent?.getParcelableExtra("data", Intent::class.java) else intent?.getParcelableExtra("data")
        val host = intent?.getStringExtra("host")
        if (data == null || host == null) { stopSelf(); return START_NOT_STICKY }
        val d = TvLink.Device(intent.getStringExtra("name").orEmpty().ifBlank { host }, host, intent.getIntExtra("port", TvLink.PORT), intent.getBooleanExtra("manual", false))
        device = d
        // Primero el aviso fijo (Android lo exige antes de empezar a grabar la pantalla).
        val n = notification(d.name)
        runCatching {
            if (Build.VERSION.SDK_INT >= 29) startForeground(9, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION) else startForeground(9, n)
        }.onFailure { stopSelf(); return START_NOT_STICKY }
        val mpm = getSystemService(MediaProjectionManager::class.java)
        val p = runCatching { mpm.getMediaProjection(code, data) }.getOrNull()
        if (p == null) { Player.notices.tryEmit(I18n.L("No se pudo duplicar la pantalla")); finish(stopTv = false); return START_NOT_STICKY }
        projection = p
        p.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { main.post { finish(stopTv = true) } }
        }, main)
        running = true
        // Sin sonido (Android 9 o sin permiso), la emisión no anuncia pista de audio (si no, la tele podría esperarla).
        mux = TsMux(audio = ScreenMirror.canCaptureAudio(this))
        portrait = resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
        if (!startVideo()) { Player.notices.tryEmit(I18n.L("Este móvil no puede comprimir su pantalla")); finish(stopTv = false); return START_NOT_STICKY }
        startAudio(p)
        ScreenMirror.active.value = d
        // Lo que se estuviera enviando a esa tele deja paso a la pantalla.
        if (TvLink.current.value?.key == d.key) Player.setTv(null, stopTv = false, resumeHere = false)
        scope.launch {
            val url = streamUrl(d.host)
            if (url == null) { main.post { Player.notices.tryEmit(I18n.L("No se encuentra la tele. ¿Está encendida y en la misma wifi?")); finish(stopTv = false) }; return@launch }
            val entry = MediaEntry.external(Uri.parse(url), I18n.L("Pantalla de {0}", TvLink.myName), true).copy(live = true, artist = I18n.L("Duplicando la pantalla"))
            val err = TvLink.load(d, entry, 0, false, poll = false)
            if (err != null) main.post { Player.notices.tryEmit(err); finish(stopTv = false) }
        }
        return START_NOT_STICKY
    }

    private fun notification(tv: String): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("mirror", I18n.L("Duplicar la pantalla"), NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 9, Intent(this, MirrorService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val open = packageManager.getLaunchIntentForPackage(packageName)?.let { PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE) }
        return NotificationCompat.Builder(this, "mirror")
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(I18n.L("Duplicando la pantalla en {0}", tv))
            .setContentText(I18n.L("Todo lo que ves en el móvil sale en la tele"))
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(0, I18n.L("Dejar de duplicar"), stop)
            .build()
    }

    // ------------------------------------------------------------------ Imagen

    /** Tamaño de la imagen: como la pantalla, con el lado largo a 1280 (se ve bien en la tele y va fluido por wifi). */
    private fun size(): Pair<Int, Int> {
        val m = resources.displayMetrics
        // Desde un servicio no se puede preguntar a la ventana: se pregunta a la pantalla (tamaño real, girada como esté).
        val real = runCatching {
            val d = getSystemService(DisplayManager::class.java).getDisplay(android.view.Display.DEFAULT_DISPLAY)
            android.util.DisplayMetrics().also { @Suppress("DEPRECATION") d.getRealMetrics(it) }.let { it.widthPixels to it.heightPixels }
        }.getOrDefault(m.widthPixels to m.heightPixels)
        var (w, h) = real
        val long = maxOf(w, h).coerceAtLeast(1)
        val scale = minOf(1f, 1280f / long)
        w = ((w * scale).toInt() / 16) * 16
        h = ((h * scale).toInt() / 16) * 16
        return w.coerceAtLeast(320) to h.coerceAtLeast(320)
    }

    private fun startVideo(): Boolean {
        val (w, h) = size()
        val codec = runCatching {
            val fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, 5_000_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, 30)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
                // Con la pantalla quieta se sigue mandando imagen (si no, la tele cree que se ha cortado).
                setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 100_000)
                setInteger(MediaFormat.KEY_PRIORITY, 0)
                setInteger(MediaFormat.KEY_LATENCY, 1)
                if (Build.VERSION.SDK_INT >= 29) setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
            }
            MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).also { it.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE) }
        }.getOrNull() ?: return false
        val surface = runCatching { codec.createInputSurface() }.getOrNull() ?: run { codec.release(); return false }
        runCatching { codec.start() }.onFailure { codec.release(); return false }
        val dpi = resources.displayMetrics.densityDpi
        val vd = display
        if (vd == null) {
            display = runCatching {
                projection?.createVirtualDisplay("zeroplayer-mirror", w, h, dpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, surface, null, null)
            }.getOrNull() ?: run { codec.release(); return false }
        } else {
            runCatching { vd.resize(w, h, dpi); vd.surface = surface }
        }
        video = codec
        videoSurface = surface
        val gen = ++videoGen
        Thread({ drainVideo(codec, gen) }, "zp-mirror-video").apply { isDaemon = true }.start()
        return true
    }

    /** Al girar el móvil, la imagen se rehace con la nueva forma (vertical u horizontal). */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val p = newConfig.orientation != Configuration.ORIENTATION_LANDSCAPE
        if (!running || p == portrait) return
        portrait = p
        main.postDelayed({
            if (!running) return@postDelayed
            val old = video; val oldSurface = videoSurface
            video = null
            startVideo()
            runCatching { old?.stop() }; runCatching { old?.release() }; runCatching { oldSurface?.release() }
        }, 400)
    }

    private fun drainVideo(codec: MediaCodec, gen: Int) {
        val info = MediaCodec.BufferInfo()
        var config: ByteArray? = null
        // Por si el reloj de las imágenes no es el mismo que el del sonido en algún móvil: se ajusta a la hora real.
        var shift: Long? = null
        while (running && gen == videoGen) {
            val i = try { codec.dequeueOutputBuffer(info, 50_000) } catch (_: Throwable) { break }
            if (i < 0) continue
            val buf = runCatching { codec.getOutputBuffer(i) }.getOrNull()
            if (buf != null && info.size > 0) {
                buf.position(info.offset); buf.limit(info.offset + info.size)
                val bytes = ByteArray(info.size).also { buf.get(it) }
                if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                    config = bytes
                } else {
                    val key = info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0
                    val frame = if (key && config != null) config + bytes else bytes
                    val now = System.nanoTime() / 1000
                    val sh = shift ?: (if (kotlin.math.abs(now - info.presentationTimeUs) > 2_000_000) now - info.presentationTimeUs else 0L).also { shift = it }
                    val ts = synchronized(mux) { mux.video(frame, info.presentationTimeUs + sh, key) }
                    broadcast(ts, key, isVideo = true)
                }
            }
            runCatching { codec.releaseOutputBuffer(i, false) }
        }
    }

    private fun askKeyFrame() {
        val now = System.currentTimeMillis()
        if (now - lastKeyAsk < 500) return
        lastKeyAsk = now
        runCatching { video?.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) }) }
    }

    // ------------------------------------------------------------------ Sonido de las apps (Android 10 o más)

    private fun startAudio(p: MediaProjection) {
        if (!ScreenMirror.canCaptureAudio(this) || Build.VERSION.SDK_INT < 29) return
        Thread({ runCatching { audioLoop(p) } }, "zp-mirror-audio").apply { isDaemon = true }.start()
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun audioLoop(p: MediaProjection) {
        if (Build.VERSION.SDK_INT < 29) return
        val rate = 48_000
        val cfg = AudioPlaybackCaptureConfiguration.Builder(p)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA).addMatchingUsage(AudioAttributes.USAGE_GAME).addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
            .build()
        val fmt = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_IN_STEREO).build()
        val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT).coerceAtLeast(4096)
        val rec = AudioRecord.Builder().setAudioFormat(fmt).setBufferSizeInBytes(min * 4).setAudioPlaybackCaptureConfig(cfg).build()
        if (rec.state != AudioRecord.STATE_INITIALIZED) { rec.release(); return }
        val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        val af = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, 2).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 160_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
        }
        enc.configure(af, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        enc.start()
        rec.startRecording()
        val pcm = ByteArray(4096) // 1024 muestras estéreo: lo que cabe en un trozo de AAC
        val info = MediaCodec.BufferInfo()
        try {
            while (running) {
                val n = rec.read(pcm, 0, pcm.size)
                if (n <= 0) { if (n < 0) break; continue }
                val nowUs = System.nanoTime() / 1000 - n / 4 * 1_000_000L / rate
                val ii = enc.dequeueInputBuffer(10_000)
                if (ii >= 0) {
                    enc.getInputBuffer(ii)?.let { b -> b.clear(); b.put(pcm, 0, n.coerceAtMost(b.remaining())) }
                    enc.queueInputBuffer(ii, 0, n, nowUs, 0)
                }
                while (true) {
                    val o = enc.dequeueOutputBuffer(info, 0)
                    if (o < 0) break
                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        val b = enc.getOutputBuffer(o)
                        if (b != null) {
                            b.position(info.offset); b.limit(info.offset + info.size)
                            val aac = ByteArray(info.size).also { b.get(it) }
                            val ts = synchronized(mux) { mux.audio(adts(aac.size) + aac, info.presentationTimeUs) }
                            if (ts != null) broadcast(ts, key = false, isVideo = false)
                        }
                    }
                    enc.releaseOutputBuffer(o, false)
                }
            }
        } finally {
            runCatching { rec.stop() }; rec.release()
            runCatching { enc.stop() }; enc.release()
        }
    }

    /** Cabecera ADTS (AAC-LC, 48 kHz, estéreo) para cada trozo de sonido. */
    private fun adts(len: Int): ByteArray {
        val total = len + 7
        val profile = 1 // AAC LC
        val freq = 3 // 48 kHz
        val ch = 2
        return byteArrayOf(
            0xFF.toByte(), 0xF1.toByte(),
            ((profile shl 6) or (freq shl 2) or (ch shr 2)).toByte(),
            (((ch and 3) shl 6) or (total shr 11)).toByte(),
            ((total shr 3) and 0xFF).toByte(),
            (((total and 7) shl 5) or 0x1F).toByte(),
            0xFC.toByte(),
        )
    }

    // ------------------------------------------------------------------ Servir a la tele

    private fun streamUrl(tv: String): String? {
        val ip = runCatching { java.net.DatagramSocket().use { s -> s.connect(InetAddress.getByName(tv), 9); s.localAddress.hostAddress } }
            .getOrNull()?.takeIf { it != "0.0.0.0" && !it.contains(':') } ?: return null
        val port = http.start()
        return "http://$ip:$port/zpm/$token/pantalla.ts"
    }

    private fun broadcast(ts: ByteArray, key: Boolean, isVideo: Boolean) {
        for (c in clients) {
            if (c.waitKey) { if (!(isVideo && key)) continue; c.waitKey = false }
            if (!c.q.offer(ts)) {
                // La wifi no da para tanto: se tira lo pendiente y se sigue desde la próxima imagen completa.
                c.q.clear(); c.waitKey = true; askKeyFrame()
            }
        }
    }

    private fun serve(req: MiniHttp.Req): MiniHttp.Resp {
        val parts = req.path.split('/').filter { it.isNotEmpty() }
        if (parts.size < 2 || parts[0] != "zpm" || parts[1] != token) return MiniHttp.Resp.text("no", 404)
        if (req.remote.hostAddress != device?.host) return MiniHttp.Resp.text("no", 403)
        if (req.method == "HEAD") return MiniHttp.Resp(200, "video/mp2t", ByteArray(0))
        return MiniHttp.Resp(200, "video/mp2t", null, emptyMap(), MiniHttp.Resp.STREAM) { out ->
            val c = Client()
            clients += c
            askKeyFrame()
            try {
                while (running) {
                    val chunk = c.q.poll(1, TimeUnit.SECONDS) ?: continue
                    out.write(chunk)
                    if (c.q.isEmpty()) out.flush()
                }
            } catch (_: Throwable) {
            } finally { clients -= c }
        }
    }

    // ------------------------------------------------------------------ Parar

    private fun finish(stopTv: Boolean) {
        val d = device
        val wasRunning = running
        running = false
        if (stopTv && d != null && wasRunning) scope.launch { TvLink.stopOn(d) }
        runCatching { display?.release() }; display = null
        runCatching { video?.stop() }; runCatching { video?.release() }; video = null
        runCatching { videoSurface?.release() }; videoSurface = null
        runCatching { projection?.stop() }; projection = null
        http.stop()
        clients.clear()
        ScreenMirror.active.value = null
        runCatching { if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else @Suppress("DEPRECATION") stopForeground(true) }
        stopSelf()
    }

    override fun onDestroy() {
        if (running) finish(stopTv = true)
        main.postDelayed({ scope.cancel() }, 3000)
        super.onDestroy()
    }
}

/**
 * Empaquetador MPEG-TS mínimo (lo que entiende VLC en una emisión en directo): imagen H.264 en el PID 0x100 y
 * sonido AAC (ADTS) en el 0x101, con las tablas PAT/PMT delante de cada imagen completa.
 */
class TsMux(private val audio: Boolean = true) {
    private val cc = IntArray(0x2000)
    private var base = -1L

    private fun pts90(us: Long): Long? {
        if (base < 0) return null
        val d = us - base
        if (d < -500_000) return null
        return ((d * 9 / 100) + 90_000).coerceAtLeast(0) and 0x1FFFFFFFFL
    }

    fun video(annexB: ByteArray, ptsUs: Long, key: Boolean): ByteArray {
        if (base < 0) base = ptsUs
        val pts = pts90(ptsUs) ?: 90_000
        val out = ByteArrayOutputStream(annexB.size + 1024)
        if (key) { out.write(pat()); out.write(pmt()) }
        // Delimitador de imagen: ayuda al lector a separar cada fotograma.
        val aud = byteArrayOf(0, 0, 0, 1, 0x09, 0xF0.toByte())
        writePes(out, 0x100, pesHeader(0xE0, aud.size + annexB.size, pts, video = true) + aud + annexB, pcr = (pts - 3_600).coerceAtLeast(0), key = key)
        return out.toByteArray()
    }

    fun audio(adtsFrame: ByteArray, ptsUs: Long): ByteArray? {
        val pts = pts90(ptsUs) ?: return null
        val out = ByteArrayOutputStream(adtsFrame.size + 256)
        writePes(out, 0x101, pesHeader(0xC0, adtsFrame.size, pts, video = false) + adtsFrame, pcr = null, key = false)
        return out.toByteArray()
    }

    private fun pesHeader(streamId: Int, payload: Int, pts: Long, video: Boolean): ByteArray {
        val len = if (video) 0 else (payload + 8).coerceAtMost(0xFFFF)
        return byteArrayOf(
            0, 0, 1, streamId.toByte(), (len shr 8).toByte(), (len and 0xFF).toByte(),
            0x80.toByte(), 0x80.toByte(), 5,
            (0x21 or ((pts shr 29) and 0x0E).toInt()).toByte(),
            ((pts shr 22) and 0xFF).toByte(),
            (((pts shr 14) and 0xFE) or 1).toByte(),
            ((pts shr 7) and 0xFF).toByte(),
            (((pts shl 1) and 0xFE) or 1).toByte(),
        )
    }

    private fun writePes(out: ByteArrayOutputStream, pid: Int, pes: ByteArray, pcr: Long?, key: Boolean) {
        var pos = 0
        var first = true
        while (pos < pes.size) {
            val pkt = ByteArray(188)
            pkt[0] = 0x47
            pkt[1] = ((if (first) 0x40 else 0) or ((pid shr 8) and 0x1F)).toByte()
            pkt[2] = (pid and 0xFF).toByte()
            val af: ByteArray? = if (first && (pcr != null || key)) {
                if (pcr != null) byteArrayOf(
                    ((if (key) 0x40 else 0) or 0x10).toByte(),
                    (pcr shr 25).toByte(), (pcr shr 17).toByte(), (pcr shr 9).toByte(), (pcr shr 1).toByte(),
                    (((pcr and 1) shl 7) or 0x7E).toByte(), 0,
                ) else byteArrayOf(0x40)
            } else null
            val afRoom = if (af != null) 1 + af.size else 0
            val payload = minOf(pes.size - pos, 184 - afRoom)
            val stuff = 184 - afRoom - payload
            val hasAf = af != null || stuff > 0
            var i = 4
            if (hasAf) {
                if (af == null) {
                    if (stuff == 1) pkt[i++] = 0
                    else { pkt[i++] = (stuff - 1).toByte(); pkt[i++] = 0; repeat(stuff - 2) { pkt[i++] = 0xFF.toByte() } }
                } else {
                    pkt[i++] = (af.size + stuff).toByte()
                    af.copyInto(pkt, i); i += af.size
                    repeat(stuff) { pkt[i++] = 0xFF.toByte() }
                }
            }
            pkt[3] = ((if (hasAf) 0x30 else 0x10) or (cc[pid] and 0x0F)).toByte()
            cc[pid] = (cc[pid] + 1) and 0x0F
            System.arraycopy(pes, pos, pkt, i, payload)
            pos += payload
            first = false
            out.write(pkt)
        }
    }

    private fun psiPacket(pid: Int, section: ByteArray): ByteArray {
        val pkt = ByteArray(188) { 0xFF.toByte() }
        pkt[0] = 0x47
        pkt[1] = (0x40 or ((pid shr 8) and 0x1F)).toByte()
        pkt[2] = (pid and 0xFF).toByte()
        pkt[3] = (0x10 or (cc[pid] and 0x0F)).toByte()
        cc[pid] = (cc[pid] + 1) and 0x0F
        pkt[4] = 0 // pointer_field
        val crc = crc32(section)
        section.copyInto(pkt, 5)
        val e = 5 + section.size
        pkt[e] = (crc ushr 24).toByte(); pkt[e + 1] = (crc ushr 16).toByte(); pkt[e + 2] = (crc ushr 8).toByte(); pkt[e + 3] = crc.toByte()
        return pkt
    }

    private fun pat(): ByteArray {
        val len = 13
        return psiPacket(0, byteArrayOf(0x00, (0xB0 or (len shr 8)).toByte(), len.toByte(), 0x00, 0x01, 0xC1.toByte(), 0x00, 0x00, 0x00, 0x01, 0xF0.toByte(), 0x00))
    }

    private fun pmt(): ByteArray {
        val v = byteArrayOf(0x1B, 0xE1.toByte(), 0x00, 0xF0.toByte(), 0x00)
        val streams = if (audio) v + byteArrayOf(0x0F, 0xE1.toByte(), 0x01, 0xF0.toByte(), 0x00) else v
        val len = 9 + streams.size + 4
        return psiPacket(0x1000, byteArrayOf(0x02, (0xB0 or (len shr 8)).toByte(), len.toByte(), 0x00, 0x01, 0xC1.toByte(), 0x00, 0x00, 0xE1.toByte(), 0x00, 0xF0.toByte(), 0x00) + streams)
    }

    private fun crc32(data: ByteArray): Int {
        var crc = -1
        for (b in data) {
            crc = crc xor ((b.toInt() and 0xFF) shl 24)
            repeat(8) { crc = if (crc and 0x80000000.toInt() != 0) (crc shl 1) xor 0x04C11DB7 else crc shl 1 }
        }
        return crc
    }
}
