package dev.xito.player.data

import android.content.Context
import android.content.Intent
import org.json.JSONObject
import java.util.Locale

/**
 * Idiomas de la app. Los textos se escriben en español en el código y se traducen con las tablas de
 * assets/i18n/<idioma>.json (clave = texto en español). Los valores {0}, {1}… se sustituyen por [args].
 */
object I18n {
    /** Código, nombre propio del idioma. El índice coincide con el ajuste guardado (0 = el del teléfono). */
    val languages = listOf("" to "Automático", "es" to "Español", "en" to "English", "pt" to "Português", "fr" to "Français", "de" to "Deutsch", "it" to "Italiano")

    var code: String = "es"
        private set
    private var table: Map<String, String> = emptyMap()

    fun init(context: Context) {
        val saved = context.getSharedPreferences("i18n", Context.MODE_PRIVATE).getInt("lang", 0)
        val device = Locale.getDefault().language
        code = languages.getOrNull(saved)?.first?.takeIf { it.isNotEmpty() }
            ?: languages.map { it.first }.firstOrNull { it == device && it.isNotEmpty() } ?: "en"
        table = if (code == "es") emptyMap() else runCatching {
            val o = JSONObject(context.assets.open("i18n/$code.json").bufferedReader().use { it.readText() })
            o.keys().asSequence().associateWith { o.getString(it) }
        }.getOrDefault(emptyMap())
    }

    fun saved(context: Context) = context.getSharedPreferences("i18n", Context.MODE_PRIVATE).getInt("lang", 0)

    /** Guarda el idioma y reinicia la app para aplicarlo en todas las pantallas. */
    fun change(context: Context, index: Int) {
        context.getSharedPreferences("i18n", Context.MODE_PRIVATE).edit().putInt("lang", index).commit()
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
        context.startActivity(Intent.makeRestartActivityTask(launch.component))
        Runtime.getRuntime().exit(0)
    }

    fun L(text: String, vararg args: Any?): String {
        var out = table[text] ?: text
        args.forEachIndexed { i, a -> out = out.replace("{$i}", a.toString()) }
        return out
    }
}
