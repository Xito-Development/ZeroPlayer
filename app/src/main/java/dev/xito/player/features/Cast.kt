package dev.xito.player.features

import android.content.Context
import android.net.wifi.WifiManager
import dev.xito.player.playback.Player
import kotlinx.coroutines.flow.MutableStateFlow
import org.videolan.libvlc.RendererDiscoverer
import org.videolan.libvlc.RendererItem

/**
 * Busca Chromecast y otros receptores de la red con el motor de VLC, que convierte el vídeo si hace falta.
 * (Para Android TV, Google TV y Fire TV es mejor ZeroPlayer TV: ver [TvLink].)
 */
object Cast {
    /** [key] identifica el aparato aunque el motor lo vuelva a anunciar con otro objeto. */
    data class Device(val item: RendererItem, val name: String, val video: Boolean, val key: String)

    val devices = MutableStateFlow<List<Device>>(emptyList())
    val current = MutableStateFlow<Device?>(null)
    private val discoverers = ArrayList<RendererDiscoverer>()
    private var users = 0
    private var lock: WifiManager.MulticastLock? = null

    private fun keyOf(item: RendererItem) = item.name.ifBlank { item.displayName.orEmpty() } + "|" + item.type

    fun startDiscovery(context: Context? = null) {
        users++
        if (discoverers.isNotEmpty()) return
        // Muchos móviles descartan los avisos de la red (mDNS) si ninguna app los pide: sin esto, el Chromecast no aparece.
        context?.let { c ->
            runCatching {
                val wm = c.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                lock = wm.createMulticastLock("zeroplayer-cast").apply { setReferenceCounted(false); acquire() }
            }
        }
        val lib = Player.libVlc() ?: return
        runCatching {
            RendererDiscoverer.list(lib).forEach { d ->
                val rd = RendererDiscoverer(lib, d.name)
                rd.setEventListener { e ->
                    val item = e.item ?: return@setEventListener
                    val key = keyOf(item)
                    when (e.type) {
                        RendererDiscoverer.Event.ItemAdded -> {
                            item.retain()
                            val video = true
                            val dev = Device(item, item.displayName?.ifBlank { null } ?: item.name, video, key)
                            // El mismo aparato anunciado otra vez: se sustituye (antes salía repetido).
                            val old = devices.value.firstOrNull { it.key == key }
                            devices.value = devices.value.filter { it.key != key } + dev
                            if (old != null && old != current.value) runCatching { old.item.release() }
                        }
                        RendererDiscoverer.Event.ItemDeleted -> {
                            // Antes se comparaba el objeto y nunca coincidía: los aparatos apagados no desaparecían.
                            val gone = devices.value.filter { it.key == key && it.key != current.value?.key }
                            devices.value = devices.value - gone.toSet()
                            gone.forEach { runCatching { it.item.release() } }
                        }
                    }
                }
                if (rd.start()) discoverers += rd else rd.release()
            }
        }
    }

    fun stopDiscovery() {
        users = (users - 1).coerceAtLeast(0)
        if (users > 0) return
        discoverers.forEach { runCatching { it.stop(); it.release() } }
        discoverers.clear()
        runCatching { lock?.release() }
        lock = null
        // Se conservan los dispositivos para poder seguir enviando.
    }

    fun select(device: Device?) {
        current.value = device
        Player.setRenderer(device?.item)
    }
}
