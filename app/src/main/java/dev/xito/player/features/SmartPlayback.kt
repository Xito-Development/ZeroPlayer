package dev.xito.player.features

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import dev.xito.player.data.Prefs
import dev.xito.player.playback.Player

/**
 * Reproducción inteligente (como en Echo Music):
 * - Pausar al bajar el volumen del todo y seguir al subirlo.
 * - Seguir sonando al volver a conectar los auriculares (si se pausó al quitarlos hace menos de 30 min).
 */
object SmartPlayback {
    private var started = false
    private var mutedPause = false

    private val headphoneTypes = buildSet {
        add(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP); add(AudioDeviceInfo.TYPE_WIRED_HEADSET); add(AudioDeviceInfo.TYPE_WIRED_HEADPHONES)
        if (Build.VERSION.SDK_INT >= 26) add(AudioDeviceInfo.TYPE_USB_HEADSET)
        if (Build.VERSION.SDK_INT >= 31) add(AudioDeviceInfo.TYPE_BLE_HEADSET)
    }

    fun init(context: Context) {
        if (started) return
        started = true
        val app = context.applicationContext
        val am = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        // Volumen a cero = pausa; al subirlo, sigue.
        ContextCompat.registerReceiver(app, object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) {
                if (i?.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", -1) != AudioManager.STREAM_MUSIC) return
                if (!Prefs.settings.value.pauseOnMute) return
                val s = Player.state.value
                if (s.casting != null || s.current == null) return
                val vol = runCatching { am.getStreamVolume(AudioManager.STREAM_MUSIC) }.getOrDefault(1)
                if (vol == 0 && s.playing) { Player.pause(); mutedPause = true }
                else if (vol > 0 && mutedPause) { mutedPause = false; if (!s.playing) Player.play() }
            }
        }, IntentFilter("android.media.VOLUME_CHANGED_ACTION"), ContextCompat.RECEIVER_NOT_EXPORTED)
        // Auriculares conectados de nuevo.
        am.registerAudioDeviceCallback(object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) {
                if (!Prefs.settings.value.resumeOnHeadphones) return
                if (added.orEmpty().none { it.isSink && it.type in headphoneTypes }) return
                val at = Player.noisyPausedAt
                if (at == 0L || SystemClock.elapsedRealtime() - at > 30 * 60_000) return
                val s = Player.state.value
                if (s.current == null || s.playing || s.casting != null) return
                Player.noisyPausedAt = 0L
                // El sonido tarda un momento en pasar a los auriculares.
                Handler(Looper.getMainLooper()).postDelayed({ if (!Player.state.value.playing) Player.play() }, 900)
            }
        }, Handler(Looper.getMainLooper()))
    }
}
