package dev.xito.player.features

import android.app.Activity
import android.content.Context
import android.hardware.input.InputManager
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.InputDevice
import android.view.KeyEvent
import android.widget.Toast
import dev.xito.player.data.I18n
import dev.xito.player.playback.Player
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Atajos con teclado físico (2.26): si hay un teclado conectado al móvil o la tablet (Bluetooth o USB), las teclas
 * controlan la música y los vídeos como en YouTube o en ZeroPlayer para Windows. No hacen nada mientras escribes en
 * un campo de texto. Con «?» se ven todos.
 */
object HardKeys {
    /** Hay un teclado de verdad conectado. */
    val present = MutableStateFlow(false)
    /** Enseñar la lista de atajos. */
    val help = MutableStateFlow(false)

    private lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())

    fun init(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
        val im = app.getSystemService(InputManager::class.java) ?: return
        refresh(announce = false)
        im.registerInputDeviceListener(object : InputManager.InputDeviceListener {
            override fun onInputDeviceAdded(deviceId: Int) = refresh(announce = true)
            override fun onInputDeviceRemoved(deviceId: Int) = refresh(announce = false)
            override fun onInputDeviceChanged(deviceId: Int) = refresh(announce = true)
        }, main)
    }

    private fun isKeyboard(d: InputDevice?): Boolean {
        d ?: return false
        if (d.isVirtual || d.keyboardType != InputDevice.KEYBOARD_TYPE_ALPHABETIC) return false
        if ((d.sources and InputDevice.SOURCE_KEYBOARD) != InputDevice.SOURCE_KEYBOARD) return false
        return Build.VERSION.SDK_INT < 29 || d.isExternal
    }

    fun refresh(announce: Boolean) {
        val now = runCatching { InputDevice.getDeviceIds().any { isKeyboard(InputDevice.getDevice(it)) } }.getOrDefault(false)
        val was = present.value
        present.value = now
        if (announce && now && !was) runCatching { Toast.makeText(app, I18n.L("Teclado conectado: pulsa ? para ver los atajos"), Toast.LENGTH_LONG).show() }
    }

    /** Escribiendo en un campo de texto (la vista con el foco edita texto: en Compose, solo con un campo enfocado). */
    private fun typing(a: Activity): Boolean = runCatching { a.currentFocus?.onCheckIsTextEditor() == true }.getOrDefault(false)

    private fun volume(dir: Int) {
        runCatching { app.getSystemService(AudioManager::class.java).adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, AudioManager.FLAG_SHOW_UI) }
    }

    private fun toast(t: String) { runCatching { Toast.makeText(app, t, Toast.LENGTH_SHORT).show() } }

    /**
     * Atiende una tecla. [video] = en el reproductor de vídeo (las flechas saltan 5 s y cambian el volumen; en el
     * resto de la app las flechas siguen sirviendo para moverse por la pantalla).
     */
    fun handle(a: Activity, e: KeyEvent, video: Boolean): Boolean {
        if (!present.value || e.action != KeyEvent.ACTION_DOWN) return false
        if (e.isAltPressed || e.isMetaPressed) return false
        val ctrl = e.isCtrlPressed
        val shift = e.isShiftPressed
        // «?» y F1: la lista de atajos (también con un campo de texto, F1).
        if (e.keyCode == KeyEvent.KEYCODE_F1 || (e.keyCode == KeyEvent.KEYCODE_SLASH && shift && !typing(a))) { help.value = !help.value; return true }
        if (typing(a)) return false
        if (help.value && e.keyCode == KeyEvent.KEYCODE_ESCAPE) { help.value = false; return true }
        val s = Player.state.value
        val has = s.current != null
        when (e.keyCode) {
            KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_K -> { if (!has) return false; if (e.repeatCount == 0) Player.toggle(); return true }
            KeyEvent.KEYCODE_J -> { if (!has) return false; Player.seekBy(-10_000); return true }
            KeyEvent.KEYCODE_L -> { if (!has) return false; Player.seekBy(10_000); return true }
            KeyEvent.KEYCODE_N -> { if (e.repeatCount == 0) Player.next(); return true }
            KeyEvent.KEYCODE_P -> { if (e.repeatCount == 0) Player.previous(); return true }
            KeyEvent.KEYCODE_M -> { volume(AudioManager.ADJUST_TOGGLE_MUTE); return true }
            KeyEvent.KEYCODE_PLUS, KeyEvent.KEYCODE_NUMPAD_ADD, KeyEvent.KEYCODE_EQUALS -> { volume(AudioManager.ADJUST_RAISE); return true }
            KeyEvent.KEYCODE_MINUS, KeyEvent.KEYCODE_NUMPAD_SUBTRACT -> { volume(AudioManager.ADJUST_LOWER); return true }
            KeyEvent.KEYCODE_S -> { if (video || ctrl) return false; Player.toggleShuffle(); toast(if (Player.state.value.shuffle) I18n.L("Aleatorio activado") else I18n.L("Aleatorio desactivado")); return true }
            KeyEvent.KEYCODE_R -> {
                if (ctrl) return false
                Player.cycleRepeat()
                toast(when (Player.state.value.repeat) { 1 -> I18n.L("Repetir todo"); 2 -> I18n.L("Repetir una"); else -> I18n.L("Sin repetir") })
                return true
            }
            KeyEvent.KEYCODE_COMMA, KeyEvent.KEYCODE_PERIOD -> {
                if (!shift || !has) return false // «<» y «>»: velocidad
                val steps = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)
                val i = steps.indexOfFirst { it >= s.speed - 0.01f }.coerceAtLeast(0)
                val sp = steps[(i + if (e.keyCode == KeyEvent.KEYCODE_PERIOD) 1 else -1).coerceIn(0, steps.lastIndex)]
                Player.setSpeed(sp); toast(I18n.L("Velocidad {0}x", sp.toString().removeSuffix(".0")))
                return true
            }
            in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> {
                // 0-9: ir al 0 %, 10 %… 90 % (como en YouTube).
                if (!has || s.duration <= 0 || ctrl) return false
                Player.seekTo(s.duration * (e.keyCode - KeyEvent.KEYCODE_0) / 10); return true
            }
            KeyEvent.KEYCODE_HOME -> { if (!video || !has) return false; Player.seekTo(0); return true }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (!has) return false
                if (!video && !ctrl) return false
                val step = if (video && !ctrl) 5_000L else 10_000L
                Player.seekBy(if (e.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) step else -step); return true
            }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (!video && !ctrl) return false
                volume(if (e.keyCode == KeyEvent.KEYCODE_DPAD_UP) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER); return true
            }
        }
        return false
    }

    /** Lista de atajos (tecla, qué hace) para la ayuda. */
    fun list(video: Boolean): List<Pair<String, String>> = buildList {
        add("Espacio · K" to I18n.L("Reproducir o pausar"))
        add("J · L" to I18n.L("10 segundos atrás o adelante"))
        if (video) add("← →" to I18n.L("5 segundos atrás o adelante")) else add("Ctrl + ← →" to I18n.L("10 segundos atrás o adelante"))
        add("N · P" to I18n.L("Siguiente o anterior"))
        if (video) add("↑ ↓ · + −" to I18n.L("Volumen")) else add("+ − · Ctrl + ↑ ↓" to I18n.L("Volumen"))
        add("M" to I18n.L("Silenciar"))
        add("0 … 9" to I18n.L("Ir a ese punto (0 %, 10 %… 90 %)"))
        add("< >" to I18n.L("Velocidad"))
        if (!video) add("S" to I18n.L("Aleatorio"))
        add("R" to I18n.L("Repetir"))
        add("? · F1" to I18n.L("Ver los atajos"))
    }
}
