package dev.xito.player.playback

import dev.xito.player.data.I18n

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import dev.xito.player.MainActivity
import dev.xito.player.R
import dev.xito.player.data.MediaEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Mantiene la música sonando en segundo plano, con notificación y controles del sistema. */
class PlaybackService : androidx.media.MediaBrowserServiceCompat() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var session: MediaSessionCompat
    private var art: Bitmap? = null
    private var carBmp: Bitmap? = null     // carátula cuadrada con el logo, para la pantalla del coche
    private var carBmpFor: List<Any?>? = null
    private var artColor: Int? = null
    private var artKey: String? = null
    private var artIsLogo = false
    private var foreground = false
    private var lastPos = 0L
    private var lastPosAt = 0L

    override fun onCreate() {
        super.onCreate()
        running = true
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, I18n.L("Reproducción"), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) }
        )
        session = MediaSessionCompat(this, "ZeroPlayer").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() = Player.play()
                override fun onPause() = Player.pause()
                override fun onSkipToNext() = Player.next()
                override fun onSkipToPrevious() = Player.previous()
                override fun onSeekTo(pos: Long) = Player.seekTo(pos)
                override fun onStop() = Player.stop()
                // Coche (Tesla…) y Android Auto: elegir de la cola, de las listas o buscar.
                override fun onSkipToQueueItem(id: Long) = Player.jumpTo(id.toInt())
                // Botones extra (OneUI Now Bar, pantalla de bloqueo, Android 13+): favorita y aleatorio.
                override fun onCustomAction(action: String?, extras: android.os.Bundle?) {
                    when (action) {
                        CA_FAV -> Player.state.value.current?.let { toggleFavorite(it) }
                        CA_SHUFFLE -> Player.toggleShuffle()
                    }
                    updatePlaybackState(Player.state.value)
                }
                override fun onPlayFromMediaId(mediaId: String?, extras: android.os.Bundle?) { mediaId?.let { CarBrowse.play(it) } }
                override fun onPlayFromSearch(query: String?, extras: android.os.Bundle?) { scope.launch { CarBrowse.search(query.orEmpty(), play = true) } }
            })
            setSessionActivity(
                PendingIntent.getActivity(
                    this@PlaybackService, 0,
                    Intent(this@PlaybackService, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
            )
            isActive = true
        }
        sessionToken = session.sessionToken

        scope.launch {
            var last: List<Any?>? = null
            Player.state.collect { s ->
                val cur = s.current
                if (cur == null || !shouldRun(s)) { shutdown(); return@collect }
                // Solo se actualiza la notificación cuando cambia algo que se ve en ella.
                val now = listOf(cur.key, s.playing, s.duration, s.buffering && !s.playing, s.speed, NowInfo.of(cur, s.nowPlaying), s.index, s.queue.size, s.seekable)
                if (now != last) { last = now; publish(s, cur) }
                publishQueue(s)
            }
        }
        scope.launch {
            Player.state.distinctUntilChangedBy { it.current?.key }.collectLatest { s ->
                val cur = s.current ?: return@collectLatest
                if (cur.key == artKey) return@collectLatest
                art = null
                artIsLogo = false
                artKey = cur.key
                val model = cur.art
                if (model != null) {
                    val result = imageLoader.execute(ImageRequest.Builder(this@PlaybackService).data(model).size(720).allowHardware(false).build())
                    art = (result as? SuccessResult)?.image?.toBitmap()
                }
                // Sin carátula: el logo de la app, para que la isla y la pantalla de bloqueo nunca queden vacías.
                if (art == null) artIsLogo = true
                if (art == null) art = runCatching { androidx.core.content.ContextCompat.getDrawable(this@PlaybackService, R.drawable.ic_logo)?.let { d -> Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888).also { b -> val c = android.graphics.Canvas(b); d.setBounds(0, 0, 512, 512); d.draw(c) } } }.getOrNull()
                artColor = art?.let { b -> runCatching { androidx.palette.graphics.Palette.from(b).generate().let { p -> (p.vibrantSwatch ?: p.dominantSwatch)?.rgb } }.getOrNull() }
                Player.state.value.let { now -> if (shouldRun(now)) now.current?.takeIf { it.key == cur.key }?.let { publish(now, it) } }
            }
        }
        scope.launch {
            // Al conectar o desconectar el coche (o cambiar sus ajustes) se vuelve a mandar todo.
            kotlinx.coroutines.flow.combine(dev.xito.player.features.CarLink.car, dev.xito.player.data.Prefs.settings) { c, st -> listOf(c?.name, st.carWatermark, st.carVideoInfo) }
                .distinctUntilChanged().collect {
                    val s = Player.state.value
                    val cur = s.current
                    if (cur == null || !shouldRun(s)) shutdown() else publish(s, cur)
                }
        }
        scope.launch {
            // El programa de la tele cambia con la hora aunque no toques nada.
            var lastText: NowInfo.Text? = null
            while (true) {
                kotlinx.coroutines.delay(30_000)
                val s = Player.state.value
                val cur = s.current ?: continue
                if (!cur.live || !shouldRun(s)) continue
                val t = NowInfo.of(cur, s.nowPlaying)
                if (t != lastText) { lastText = t; publish(s, cur) }
            }
        }
        scope.launch {
            // Si la posición salta (el usuario ha adelantado), avisa al sistema.
            Player.position.collect { pos ->
                val s = Player.state.value
                val now = SystemClock.elapsedRealtime()
                val expected = lastPos + if (s.playing) ((now - lastPosAt) * s.speed).toLong() else 0
                if (abs(pos - expected) > 1500) updatePlaybackState(s)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Los botones de la notificación llevan una contraseña: otras apps no pueden pausar o parar la música.
        val trusted = intent?.getStringExtra("zp.token") == TOKEN
        if (trusted) when (intent?.action) {
            ACTION_TOGGLE -> Player.toggle()
            ACTION_NEXT -> Player.next()
            ACTION_PREV -> Player.previous()
            ACTION_STOP -> { Player.stop(); shutdown(); return START_NOT_STICKY }
        }
        val s = Player.state.value
        val cur = s.current
        if (cur == null || !shouldRun(s)) {
            // Android exige mostrar la notificación aunque no haya nada que reproducir.
            runCatching { startInForeground(buildNotification(s, null)) }
            shutdown()
        } else {
            publish(s, cur)
        }
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!Player.state.value.playing) { Player.stop(); shutdown() }
    }

    override fun onDestroy() {
        running = false
        scope.cancel()
        session.isActive = false
        session.release()
        super.onDestroy()
    }

    private fun shutdown() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        foreground = false
        stopSelf()
    }

    private fun publish(s: Player.State, cur: MediaEntry) {
        val info = NowInfo.of(cur, s.nowPlaying)
        val inCar = dev.xito.player.features.CarLink.car.value != null
        val settings = dev.xito.player.data.Prefs.settings.value
        // En el coche: carátula cuadrada con el logo pequeño (se prepara una vez por canción).
        val shownArt = if (inCar) {
            val k = listOf(artKey, art?.generationId, settings.carWatermark, artColor)
            if (k != carBmpFor) { carBmp = runCatching { NowInfo.carArt(this, art.takeUnless { artIsLogo }, settings.carWatermark, artColor) }.getOrNull(); carBmpFor = k }
            carBmp ?: art
        } else art
        session.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_MEDIA_ID, cur.key)
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, info.title)
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, info.artist)
                .putString(MediaMetadataCompat.METADATA_KEY_ALBUM_ARTIST, info.artist)
                .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, info.album)
                .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_TITLE, info.title)
                .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_SUBTITLE, info.artist)
                .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_DESCRIPTION, info.album)
                .apply {
                    // En directo no hay duración: así el coche no enseña una barra que no avanza.
                    if (!cur.live && s.duration > 0) putLong(MediaMetadataCompat.METADATA_KEY_DURATION, s.duration)
                    if (!cur.live && s.queue.size > 1) {
                        putLong(MediaMetadataCompat.METADATA_KEY_TRACK_NUMBER, (s.index + 1).toLong())
                        putLong(MediaMetadataCompat.METADATA_KEY_NUM_TRACKS, s.queue.size.toLong())
                    }
                    // Además del dibujo, su dirección: algunos coches la piden así.
                    ArtProvider.publish(cur.key, shownArt)?.let { u ->
                        putString(MediaMetadataCompat.METADATA_KEY_ALBUM_ART_URI, u.toString())
                        putString(MediaMetadataCompat.METADATA_KEY_ART_URI, u.toString())
                        putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_ICON_URI, u.toString())
                    }
                    shownArt?.let {
                        putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, it)
                        putBitmap(MediaMetadataCompat.METADATA_KEY_ART, it)
                        putBitmap(MediaMetadataCompat.METADATA_KEY_DISPLAY_ICON, it)
                    }
                }
                .build()
        )
        updatePlaybackState(s)
        val n = buildNotification(s, cur)
        if (s.playing || !foreground) {
            runCatching { startInForeground(n) }
            if (!s.playing) { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH); foreground = false }
        } else {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH)
            foreground = false
            runCatching { getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, n) }
        }
    }

    private fun isFavorite(e: MediaEntry) = dev.xito.player.features.Favorites.isFavorite(e)
    private fun toggleFavorite(e: MediaEntry) = dev.xito.player.features.Favorites.toggle(e)

    private var lastQueue: List<String>? = null

    /** La cola entera para el coche ("Lista de reproducción" en Tesla) y Android Auto. */
    private fun publishQueue(s: Player.State) {
        val keys = s.queue.map { it.key }
        if (keys == lastQueue) return
        lastQueue = keys
        val from = (s.index - 100).coerceAtLeast(0)
        val part = s.queue.subList(from, minOf(s.queue.size, from + 300))
        session.setQueue(part.mapIndexed { i, e ->
            val info = NowInfo.of(e, null)
            android.support.v4.media.session.MediaSessionCompat.QueueItem(
                android.support.v4.media.MediaDescriptionCompat.Builder().setMediaId("queue#${from + i}").setTitle(info.title).setSubtitle(info.artist)
                    .setDescription(info.album).setIconUri(ArtProvider.uriFor(e)).build(),
                (from + i).toLong(),
            )
        })
        session.setQueueTitle(I18n.L("Cola de reproducción"))
    }

    // ------------------------------------------------------------ Navegar desde el coche

    override fun onGetRoot(clientPackageName: String, clientUid: Int, rootHints: android.os.Bundle?): BrowserRoot? {
        // Solo el sistema (Bluetooth del coche, Android Auto) y la propia app pueden ver la biblioteca.
        val allowed = clientUid == android.os.Process.myUid() || clientUid == android.os.Process.SYSTEM_UID || clientUid == 1002 /* Bluetooth */ ||
            clientPackageName in setOf("com.android.bluetooth", "com.google.android.bluetooth", "com.android.systemui", "com.google.android.projection.gearhead", "com.google.android.carassistant")
        if (!allowed) return null
        return BrowserRoot(CarBrowse.ROOT, android.os.Bundle().apply { putBoolean("android.media.browse.SEARCH_SUPPORTED", true) })
    }

    override fun onLoadChildren(parentId: String, result: Result<MutableList<android.support.v4.media.MediaBrowserCompat.MediaItem>>) {
        result.sendResult(CarBrowse.children(parentId).toMutableList())
    }

    override fun onSearch(query: String, extras: android.os.Bundle?, result: Result<MutableList<android.support.v4.media.MediaBrowserCompat.MediaItem>>) {
        result.detach()
        scope.launch { result.sendResult(CarBrowse.search(query, play = false).toMutableList()) }
    }

    private fun startInForeground(n: Notification) {
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, n, type)
        foreground = true
    }

    private fun updatePlaybackState(s: Player.State) {
        lastPos = Player.position.value
        lastPosAt = SystemClock.elapsedRealtime()
        val st = when {
            s.buffering && !s.playing -> PlaybackStateCompat.STATE_BUFFERING
            s.playing -> PlaybackStateCompat.STATE_PLAYING
            else -> PlaybackStateCompat.STATE_PAUSED
        }
        session.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or PlaybackStateCompat.ACTION_PLAY_PAUSE or
                        PlaybackStateCompat.ACTION_SKIP_TO_NEXT or PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                        (if (s.seekable && s.current?.live != true) PlaybackStateCompat.ACTION_SEEK_TO else 0L) or PlaybackStateCompat.ACTION_STOP or
                        PlaybackStateCompat.ACTION_SKIP_TO_QUEUE_ITEM or PlaybackStateCompat.ACTION_PLAY_FROM_MEDIA_ID or PlaybackStateCompat.ACTION_PLAY_FROM_SEARCH
                )
                .setState(st, lastPos, if (s.playing) s.speed else 0f, lastPosAt)
                .setActiveQueueItemId(s.index.toLong())
                .apply {
                    s.current?.takeIf { !it.isVideo || s.asAudio }?.let { cur ->
                        val fav = isFavorite(cur)
                        addCustomAction(PlaybackStateCompat.CustomAction.Builder(CA_FAV, if (fav) I18n.L("Quitar de favoritas") else I18n.L("Favorita"), if (fav) R.drawable.ic_favorite else R.drawable.ic_favorite_border).build())
                        addCustomAction(PlaybackStateCompat.CustomAction.Builder(CA_SHUFFLE, I18n.L("Aleatorio"), R.drawable.ic_shuffle).build())
                    }
                }
                .build()
        )
    }

    private fun action(code: Int, action: String): PendingIntent = PendingIntent.getService(
        this, code, Intent(this, PlaybackService::class.java).setAction(action).putExtra("zp.token", TOKEN), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun buildNotification(s: Player.State, cur: MediaEntry?): Notification {
        val b = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(cur?.let { NowInfo.of(it, s.nowPlaying).title } ?: I18n.L("ZeroPlayer"))
            .setContentText(cur?.let { NowInfo.of(it, s.nowPlaying).artist })
            .setLargeIcon(art)
            .setContentIntent(session.controller.sessionActivity)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setOngoing(s.playing)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .apply { artColor?.let { setColor(it); setColorized(true) } }
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDeleteIntent(action(4, ACTION_STOP))
        if (cur != null) {
            b.addAction(R.drawable.ic_skip_previous, I18n.L("Anterior"), action(1, ACTION_PREV))
            b.addAction(if (s.playing) R.drawable.ic_pause else R.drawable.ic_play, if (s.playing) I18n.L("Pausar") else I18n.L("Reproducir"), action(2, ACTION_TOGGLE))
            b.addAction(R.drawable.ic_skip_next, I18n.L("Siguiente"), action(3, ACTION_NEXT))
            b.setStyle(androidx.media.app.NotificationCompat.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 2))
        }
        return b.build()
    }

    companion object {
        private const val CHANNEL = "playback"
        private const val NOTIFICATION_ID = 7
        private const val ACTION_TOGGLE = "dev.xito.player.TOGGLE"
        private const val ACTION_NEXT = "dev.xito.player.NEXT"
        private const val ACTION_PREV = "dev.xito.player.PREV"
        private const val ACTION_STOP = "dev.xito.player.STOP"
        private val TOKEN = java.util.UUID.randomUUID().toString()
        private const val CA_FAV = "zp.fav"
        private const val CA_SHUFFLE = "zp.shuffle"

        @Volatile
        var running = false
            private set

        /** Hay que estar activo: música, o cualquier cosa si estás en el coche (para que su pantalla lo enseñe). */
        fun shouldRun(s: Player.State): Boolean = s.current != null &&
            (s.audioMode || (dev.xito.player.features.CarLink.car.value != null && dev.xito.player.data.Prefs.settings.value.carVideoInfo))

        fun start(context: Context) {
            if (running) return
            runCatching { ContextCompat.startForegroundService(context, Intent(context, PlaybackService::class.java)) }
        }
    }
}
