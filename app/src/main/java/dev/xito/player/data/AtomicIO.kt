package dev.xito.player.data

import java.io.File

/**
 * Guardar un archivo de golpe (2.20): se escribe aparte y luego se cambia por el bueno. Si la app se cierra a mitad,
 * queda el de antes entero (antes podía quedar a medias y al abrir se perdía todo el historial o las listas).
 */
fun File.writeTextAtomic(text: String) {
    parentFile?.mkdirs()
    val af = androidx.core.util.AtomicFile(this)
    val out = af.startWrite()
    try { out.write(text.toByteArray(Charsets.UTF_8)); af.finishWrite(out) } catch (t: Throwable) { af.failWrite(out); throw t }
}

/** Lee lo guardado con [writeTextAtomic] (también recupera la copia si un guardado se quedó a medias). */
fun File.readTextAtomic(): String? = runCatching { androidx.core.util.AtomicFile(this).readFully().toString(Charsets.UTF_8) }.getOrNull()

/** Un hilo aparte para guardar sin parar la pantalla, y sin repetir: si llegan varios seguidos, solo vale el último. */
class Debounced(private val delayMs: Long) {
    private val exec = java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "ZeroPlayer-save").apply { isDaemon = true } }
    private var pending: java.util.concurrent.ScheduledFuture<*>? = null
    @Synchronized fun post(block: () -> Unit) {
        pending?.cancel(false)
        pending = exec.schedule({ runCatching(block).onFailure { dev.xito.player.features.Diag.e("guardar", "no se pudo guardar", it) } }, delayMs, java.util.concurrent.TimeUnit.MILLISECONDS)
    }
}
