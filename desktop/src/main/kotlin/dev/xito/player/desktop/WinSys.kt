package dev.xito.player.desktop

import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.io.File

private val onWindows = System.getProperty("os.name").lowercase().contains("win")

private interface Shell32Folders : Library {
    fun SHGetFolderPathW(hwnd: Pointer?, csidl: Int, token: Pointer?, flags: Int, path: CharArray): Int
}

/**
 * Carpetas reales del usuario. Si el Escritorio o Imágenes están en OneDrive (muy común),
 * "C:\Users\nombre\Desktop" no es la buena: se le pregunta a Windows.
 */
object KnownDirs {
    private fun folder(csidl: Int, fallback: String): File {
        if (onWindows) runCatching {
            val buf = CharArray(1024)
            if (Native.load("shell32", Shell32Folders::class.java).SHGetFolderPathW(null, csidl, null, 0, buf) == 0) {
                val path = Native.toString(buf)
                if (path.isNotBlank() && File(path).isDirectory) return File(path)
            }
        }
        return File(System.getProperty("user.home"), fallback)
    }
    fun desktop(): File = folder(0x0010, "Desktop")      // CSIDL_DESKTOPDIRECTORY
    fun pictures(): File = folder(0x0027, "Pictures")    // CSIDL_MYPICTURES
}

private interface User32Keys : Library {
    fun RegisterHotKey(hWnd: Pointer?, id: Int, fsModifiers: Int, vk: Int): Boolean
    fun UnregisterHotKey(hWnd: Pointer?, id: Int): Boolean
    fun GetMessageW(msg: Pointer, hWnd: Pointer?, min: Int, max: Int): Int
    fun PeekMessageW(msg: Pointer, hWnd: Pointer?, min: Int, max: Int, remove: Int): Boolean
    fun PostThreadMessageW(threadId: Int, msg: Int, wParam: Pointer?, lParam: Pointer?): Boolean
}
private interface Kernel32Thread : Library { fun GetCurrentThreadId(): Int }

/**
 * Teclas multimedia del teclado (reproducir/pausa, siguiente, anterior, detener) aunque ZeroPlayer no esté delante.
 * Solo se reservan mientras hay algo cargado, para no quitárselas a otras apps el resto del tiempo.
 */
object MediaKeys {
    private const val WM_HOTKEY = 0x0312
    private const val WM_USER = 0x0400
    private const val MOD_NOREPEAT = 0x4000
    private val keys = mapOf(1 to 0xB3, 2 to 0xB0, 3 to 0xB1, 4 to 0xB2) // play/pausa, siguiente, anterior, detener
    @Volatile private var threadId = 0
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun start() {
        if (!onWindows || threadId != 0) return
        val t = Thread({ runCatching { loop() } }, "zp-media-keys").apply { isDaemon = true }
        t.start()
        scope.launch {
            Engine.state.combine(Settings.values) { s, v -> s.current != null && v.mediaKeys }.distinctUntilChanged().collect { on ->
                // Espera a que el hilo tenga su cola de mensajes.
                repeat(50) { if (threadId == 0) kotlinx.coroutines.delay(100) }
                val id = threadId; if (id == 0) return@collect
                runCatching { Native.load("user32", User32Keys::class.java).PostThreadMessageW(id, if (on) WM_USER + 1 else WM_USER + 2, null, null) }
            }
        }
    }

    private fun loop() {
        val u = Native.load("user32", User32Keys::class.java)
        val msg = Memory(64) // MSG ocupa 48 bytes en 64 bits: se reserva de sobra.
        u.PeekMessageW(msg, null, WM_USER, WM_USER, 0) // crea la cola de mensajes de este hilo
        threadId = Native.load("kernel32", Kernel32Thread::class.java).GetCurrentThreadId()
        var registered = false
        while (u.GetMessageW(msg, null, 0, 0) > 0) {
            when (msg.getInt(8)) {
                WM_USER + 1 -> if (!registered) { keys.forEach { (id, vk) -> u.RegisterHotKey(null, id, MOD_NOREPEAT, vk) }; registered = true }
                WM_USER + 2 -> if (registered) { keys.keys.forEach { u.UnregisterHotKey(null, it) }; registered = false }
                WM_HOTKEY -> when (msg.getLong(16).toInt()) {
                    1 -> Engine.toggle()
                    2 -> Engine.next()
                    3 -> Engine.previous()
                    4 -> Engine.pause()
                }
            }
        }
    }
}
