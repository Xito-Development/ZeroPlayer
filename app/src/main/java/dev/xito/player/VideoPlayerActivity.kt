package dev.xito.player

import dev.xito.player.features.followVoiceBrightness
import dev.xito.player.data.I18n

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.OpenableColumns
import android.util.Rational
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import dev.xito.player.data.Library
import dev.xito.player.data.MediaEntry
import dev.xito.player.data.Prefs
import dev.xito.player.playback.Player
import dev.xito.player.ui.screens.VideoPlayerScreen
import dev.xito.player.ui.theme.XitoTheme
import org.videolan.libvlc.util.VLCVideoLayout

/** Pantalla del reproductor de vídeo. */
class VideoPlayerActivity : ComponentActivity() {
    private var layout: VLCVideoLayout? = null
    private val inPip = mutableStateOf(false)
    private var userRotated = false
    private var instanceId = 0
    private var pipExitAt = 0L
    private var canPip = false

    private val subtitlePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) Player.addSubtitle(this, uri, fileName(uri))
    }

    /** Botón de reproducir/pausar de la ventana flotante. */
    private val pipReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) = Player.toggle()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        Library.init(this)
        Player.init(this)
        if (Prefs.settings.value.autoRotate) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        if (Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
        }
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }

        var start = pending
        pending = null
        if (start == null && Player.state.value.current?.isVideo != true) { finish(); return }
        // Si el vídeo estaba en la ventana pequeña, vuelve a pantalla completa.
        Player.mini.value = false
        instanceId = ++counter
        active = instanceId
        canPip = packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
        ContextCompat.registerReceiver(this, pipReceiver, IntentFilter(ACTION_PIP_TOGGLE), ContextCompat.RECEIVER_NOT_EXPORTED)
        followVoiceBrightness()

        setContent {
            XitoTheme(forceDark = true) {
                dev.xito.player.ui.components.KeyboardHelpDialog(video = true)
                VideoPlayerScreen(
                    inPip = inPip.value,
                    makeLayout = { context ->
                        VLCVideoLayout(context).also { view ->
                            layout = view
                            Player.attach(view)
                            start?.let { (list, index) -> Player.playQueue(list, index) }
                                // Al volver desde la barra de abajo, el vídeo sigue donde estaba.
                                ?: run { if (!Player.state.value.playing) Player.play() }
                            start = null
                            // Si venía sonando como audio, vuelve a ser un vídeo normal.
                            Player.backToVideo()
                        }
                    },
                    onBack = { finish() },
                    onPip = if (canPip) ({ enterPip() }) else null,
                    onAsAudio = { Player.playVideoAsAudio(); finish() },
                    onMinimize = { Player.mini.value = true; finish() },
                    onRotate = {
                        userRotated = true
                        requestedOrientation = if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
                            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    },
                    onPickSubtitle = { runCatching { subtitlePicker.launch(arrayOf("*/*")) } },
                    onVideoSize = { w, h ->
                        // Girar solo: sigue al sensor del móvil (también tumbado o boca abajo), aunque el giro automático
                        // del sistema esté apagado. Si giras tú con el botón, manda tu elección.
                        if (Prefs.settings.value.autoRotate) {
                            if (!userRotated) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
                            return@VideoPlayerScreen
                        }
                        when (Prefs.settings.value.orientation) {
                            1 -> requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_USER
                            2 -> requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                        }
                        if (Prefs.settings.value.orientation == 0 && !userRotated && w > 0 && h > 0) {
                            requestedOrientation = if (w >= h) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                        }
                    },
                    onPlaybackChanged = { syncWindow() },
                    getBrightness = { window.attributes.screenBrightness.takeIf { it >= 0f } ?: 0.5f },
                    setBrightness = { v -> window.attributes = window.attributes.apply { screenBrightness = v } },
                )
            }
        }
    }

    private fun fileName(uri: Uri): String {
        runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.let { return it }
            }
        }
        return uri.lastPathSegment ?: "subtitulos.srt"
    }

    private fun pipParams(): PictureInPictureParams {
        val s = Player.state.value
        val ratio = if (s.videoWidth > 0 && s.videoHeight > 0) s.videoWidth.toFloat() / s.videoHeight else 16f / 9f
        val label = if (s.playing) I18n.L("Pausar") else I18n.L("Reproducir")
        val toggle = PendingIntent.getBroadcast(this, 1, Intent(ACTION_PIP_TOGGLE).setPackage(packageName), PendingIntent.FLAG_IMMUTABLE)
        val b = PictureInPictureParams.Builder()
            .setAspectRatio(Rational((ratio.coerceIn(0.45f, 2.35f) * 1000).toInt(), 1000))
            .setActions(listOf(RemoteAction(Icon.createWithResource(this, if (s.playing) R.drawable.ic_pause else R.drawable.ic_play), label, label, toggle)))
        if (Build.VERSION.SDK_INT >= 31) b.setAutoEnterEnabled(Prefs.settings.value.onLeave == 0 && s.playing)
        return b.build()
    }

    /** Mantiene la pantalla encendida solo mientras se reproduce y pone al día la ventana flotante. */
    private fun syncWindow() {
        if (Player.state.value.playing) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (canPip) runCatching { setPictureInPictureParams(pipParams()) }
    }

    private fun enterPip() {
        if (!canPip || isInPictureInPictureMode) return
        runCatching { enterPictureInPictureMode(pipParams()) }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Prefs.settings.value.onLeave == 0 && Player.state.value.playing) enterPip()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip.value = isInPictureInPictureMode
        if (!isInPictureInPictureMode) pipExitAt = SystemClock.uptimeMillis()
    }

    override fun onStart() {
        super.onStart()
        visible.value = true
        dev.xito.player.transfer.Transfer.onForeground()
        if (active != instanceId) return
        layout?.let { Player.attach(it) }
        if (Player.state.value.current?.isVideo == true) Player.backToVideo()
    }

    override fun onStop() {
        super.onStop()
        visible.value = false
        dev.xito.player.transfer.Transfer.onBackground()
        // Si ya hay otra pantalla de vídeo más nueva, esta no debe tocar la reproducción.
        if (active != instanceId) return
        val s = Player.state.value
        val closedPip = inPip.value || SystemClock.uptimeMillis() - pipExitAt < 1500
        if (!isChangingConfigurations) {
            when {
                s.asAudio || Player.mini.value -> {}
                !isFinishing && !closedPip && Prefs.settings.value.onLeave == 1 && s.playing -> Player.playVideoAsAudio()
                else -> Player.pause()
            }
        }
        layout?.let { Player.detach(it) }
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(pipReceiver) }
        super.onDestroy()
        val s = Player.state.value
        // Si antes sonaba música, el vídeo no se cierra: queda abajo en una barra y la música en el borde, para cambiar entre ellos.
        if (active == instanceId && isFinishing && s.current?.isVideo == true && !s.asAudio && !Player.mini.value && Player.parked.value == null) Player.stop()
    }

    companion object {
        private const val ACTION_PIP_TOGGLE = "dev.xito.player.PIP_TOGGLE"

        /** Lista y posición que debe abrir la próxima pantalla de vídeo. */
        private var pending: Pair<List<MediaEntry>, Int>? = null
        private var counter = 0
        private var active = 0

        /** ¿Se está viendo la pantalla de vídeo? (si no, el vídeo en pausa se enseña en la barra de abajo). */
        val visible = kotlinx.coroutines.flow.MutableStateFlow(false)

        fun start(context: Context, list: List<MediaEntry>, index: Int) {
            if (list.isEmpty()) return
            pending = list to index
            context.startActivity(Intent(context, VideoPlayerActivity::class.java))
        }

        /** Vuelve a mostrar la imagen de un vídeo que estaba sonando como audio. */
        fun resume(context: Context) {
            pending = null
            context.startActivity(Intent(context, VideoPlayerActivity::class.java))
        }
    }

    /** Enviando a la tele: volumen del móvil = volumen de la tele. */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        // Teclado físico conectado: atajos (2.26).
        if (dev.xito.player.features.HardKeys.handle(this, event, video = true)) return true
        if (event.action == android.view.KeyEvent.ACTION_DOWN && Player.state.value.casting != null &&
            (event.keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP || event.keyCode == android.view.KeyEvent.KEYCODE_VOLUME_DOWN)) {
            if (Player.castVolumeStep(event.keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP)) return true
        }
        return super.dispatchKeyEvent(event)
    }

}
