package dev.xito.player.features

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import dev.xito.player.data.Prefs

/**
 * Ahorro de datos. Se activa siempre o solo con datos móviles (o una red limitada, como compartir internet desde otro móvil).
 * Cuando está activo: calidad máxima limitada en internet y en la TV en directo, opcionalmente solo sonido en vídeos
 * de internet, sin cargar imágenes de internet y sin descargas en segundo plano (actualizaciones, listas de canales…).
 */
object DataSaver {
    private var app: Context? = null
    fun init(context: Context) { app = context.applicationContext }

    /** Altura máxima de imagen para cada opción de [dev.xito.player.data.AppSettings.saverQuality]. */
    val HEIGHTS = listOf(360, 480, 720)

    /** La conexión actual es de datos móviles o limitada (se paga por lo que se gasta). */
    fun metered(): Boolean {
        val cm = app?.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = runCatching { cm.getNetworkCapabilities(cm.activeNetwork) }.getOrNull() ?: return cm.isActiveNetworkMetered
        return !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    /** ¿Está ahorrando datos ahora mismo? */
    fun active(): Boolean = when (Prefs.settings.value.dataSaver) {
        2 -> true
        1 -> metered()
        else -> false
    }

    /** Altura máxima de vídeo si el ahorro está activo (null = sin límite). */
    fun maxHeight(): Int? = if (active()) HEIGHTS.getOrElse(Prefs.settings.value.saverQuality) { 480 } else null
    fun audioOnly(): Boolean = active() && Prefs.settings.value.saverAudioOnly
    fun blockImages(): Boolean = active() && Prefs.settings.value.saverImages
    /** Sin descargas en segundo plano (actualizaciones, listas, guía…) mientras ahorra. */
    fun limitBackground(): Boolean = active() && Prefs.settings.value.saverBackground
}
