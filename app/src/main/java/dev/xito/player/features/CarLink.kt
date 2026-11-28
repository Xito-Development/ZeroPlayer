package dev.xito.player.features

import android.Manifest
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import dev.xito.player.data.I18n
import dev.xito.player.data.Prefs
import dev.xito.player.playback.Player
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Sabe cuándo el móvil está conectado por Bluetooth al coche (Tesla, VW, Seat…).
 * Con el coche conectado, la pantalla del coche recibe siempre título, artista, álbum,
 * duración y carátula (con el logo pequeño de ZeroPlayer), también de vídeos, radio y TV.
 */
object CarLink {
    data class Car(val name: String, val tesla: Boolean)

    /** El coche conectado ahora mismo, o null. */
    val car = MutableStateFlow<Car?>(null)

    private lateinit var app: Context
    private val am by lazy { app.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    private var started = false

    private val carWords = Regex(
        "tesla|model ?[3sxy]\\b|cybertruck|\\bcar\\b|carkit|car ?kit|car ?audio|car ?multimedia|coche|auto(?!mat)|\\bvw\\b|volkswagen|\\bseat\\b|cupra|skoda|audi|bmw|mercedes|\\bmb ?bluetooth|toyota|lexus|\\bkia\\b|hyundai|\\bford\\b|\\bsync\\b|renault|r-link|easy ?link|peugeot|citro[eë]n|\\bds\\b|opel|vauxhall|nissan|mazda|honda|volvo|uconnect|fiat|jeep|alfa|dacia|\\bmg\\b|\\bbyd\\b|polestar|porsche|jaguar|land ?rover|range ?rover|\\bmini\\b|smart|subaru|suzuki|mitsubishi|lynk|xpeng|nio|my ?car|mylink|intellilink|carplay|android ?auto|headunit|head ?unit|pioneer|kenwood|alpine|sony xav|jvc|parrot",
        RegexOption.IGNORE_CASE,
    )

    private val btTypes = buildSet {
        add(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
        if (Build.VERSION.SDK_INT >= 31) { add(AudioDeviceInfo.TYPE_BLE_HEADSET); add(AudioDeviceInfo.TYPE_BLE_SPEAKER) }
        if (Build.VERSION.SDK_INT >= 33) add(AudioDeviceInfo.TYPE_BLE_BROADCAST)
    }

    fun init(context: Context) {
        if (started) return
        started = true
        app = context.applicationContext
        am.registerAudioDeviceCallback(object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) = evaluate()
            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>?) = evaluate()
        }, Handler(Looper.getMainLooper()))
        evaluate()
    }

    /** ¿Tiene permiso para mirar qué tipo de aparato es (coche o auriculares)? */
    fun canIdentify(context: Context) = Build.VERSION.SDK_INT < 31 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    /** Vuelve a mirar (al cambiar los ajustes o al dar el permiso). */
    fun evaluate() {
        if (!started) return
        val mode = Prefs.settings.value.carMode
        val outs = runCatching { am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).filter { it.type in btTypes } }.getOrDefault(emptyList())
        val found = if (mode == 2) null else outs.firstNotNullOfOrNull { d ->
            val name = d.productName?.toString()?.trim().orEmpty()
            if (mode == 1 || isCar(name)) name.ifBlank { I18n.L("el coche") } else null
        }
        val before = car.value
        val now = found?.let { Car(it, it.contains("tesla", true) || Regex("model ?[3sxy]\\b", RegexOption.IGNORE_CASE).containsMatchIn(it)) }
        if (now?.name == before?.name) return
        car.value = now
        if (now != null && before == null) {
            Player.notices.tryEmit(I18n.L("Conectado a {0}", now.name))
            // Al subir al coche, seguir con lo que estaba en pausa (si lo has pedido en Ajustes).
            val s = Player.state.value
            if (Prefs.settings.value.carResume && s.current != null && !s.playing && s.audioMode) Player.play()
        }
        // Que la pantalla del coche reciba ya lo que suena (también si es un vídeo).
        if (now != null && dev.xito.player.playback.PlaybackService.shouldRun(Player.state.value)) dev.xito.player.playback.PlaybackService.start(app)
    }

    private fun isCar(name: String): Boolean {
        if (name.isNotBlank() && carWords.containsMatchIn(name)) return true
        // Con permiso, Android dice si el aparato se presenta como equipo de coche.
        if (!canIdentify(app) || name.isBlank()) return false
        return runCatching {
            @Suppress("MissingPermission")
            val dev = app.getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices?.firstOrNull { it.name == name }
            val cls = dev?.bluetoothClass?.deviceClass
            cls == BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO || cls == BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE
        }.getOrDefault(false)
    }
}
