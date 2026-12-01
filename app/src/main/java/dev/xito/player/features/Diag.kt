package dev.xito.player.features

import android.content.Context
import android.os.Build
import dev.xito.player.BuildConfig
import java.io.File
import java.util.concurrent.ConcurrentLinkedDeque

/**
 * Registro de diagnóstico (2.20): los últimos 500 fallos y avisos, solo en el móvil y sin datos personales (nada de
 * búsquedas, enlaces completos ni cuentas). Si la app se cierra de golpe, el fallo se guarda y aparece la próxima vez.
 * Desde Ajustes › Acerca de › «Enviar diagnóstico» se puede compartir para saber qué ha pasado.
 */
object Diag {
    private const val MAX = 500
    private val buf = ConcurrentLinkedDeque<String>()
    private var crashFile: File? = null
    private val time = java.text.SimpleDateFormat("MM-dd HH:mm:ss", java.util.Locale.ROOT)

    fun init(context: Context) {
        val f = File(context.filesDir, "diag_crash.txt")
        crashFile = f
        // El cierre de la vez anterior.
        runCatching { if (f.exists()) { f.readLines().takeLast(80).forEach { add(it) }; f.delete() } }
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { th, ex ->
            runCatching {
                e("cierre", "hilo ${th.name}", ex)
                f.writeText((listOf("--- cierre de la app (${time.format(java.util.Date())}) ---") + ex.stackTraceToString().lines().take(60)).joinToString("\n"))
            }
            prev?.uncaughtException(th, ex)
        }
    }

    private fun add(line: String) {
        buf.addLast(line.take(600))
        while (buf.size > MAX) buf.pollFirst()
    }

    /** Un fallo: [what] dice dónde (sin datos personales); [t], el error. */
    fun e(tag: String, what: String, t: Throwable? = null) {
        val err = t?.let { " · " + it.javaClass.simpleName + (it.message?.let { m -> ": " + clean(m) } ?: "") }.orEmpty()
        add("${time.format(java.util.Date())} E/$tag $what$err")
        if (BuildConfig.DEBUG) android.util.Log.e("ZeroPlayer/$tag", what, t)
    }

    fun i(tag: String, what: String) {
        add("${time.format(java.util.Date())} I/$tag $what")
        if (BuildConfig.DEBUG) android.util.Log.i("ZeroPlayer/$tag", what)
    }

    /** Quita de los mensajes de error lo que pueda ser personal (direcciones con datos, rutas de archivos). */
    private fun clean(m: String): String = m.take(300)
        .replace(Regex("""(https?://[^/\s?#]+)\S*""")) { it.groupValues[1] }
        .replace(Regex("""/storage/\S+|/data/\S+"""), "<archivo>")

    fun dump(): String {
        val head = listOf(
            "ZeroPlayer ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})${if (BuildConfig.IS_TV) " · TV" else ""}",
            "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL}",
            "",
        )
        return (head + buf.toList().ifEmpty { listOf("(sin fallos registrados)") }).joinToString("\n")
    }

    /** Compartir el diagnóstico como texto (correo, Telegram, GitHub…). */
    fun share(context: Context) {
        val i = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
            .putExtra(android.content.Intent.EXTRA_SUBJECT, "ZeroPlayer · diagnóstico")
            .putExtra(android.content.Intent.EXTRA_TEXT, dump())
        runCatching { context.startActivity(android.content.Intent.createChooser(i, dev.xito.player.data.I18n.L("Enviar diagnóstico")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}
