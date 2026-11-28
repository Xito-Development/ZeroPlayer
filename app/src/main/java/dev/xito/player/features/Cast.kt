package dev.xito.player.features

import dev.xito.player.playback.Player
import kotlinx.coroutines.flow.MutableStateFlow
import org.videolan.libvlc.RendererDiscoverer
import org.videolan.libvlc.RendererItem

/** Busca Chromecast y otros receptores de la red con el motor de VLC, que convierte el vídeo si hace falta. */
object Cast {
    data class Device(val item: RendererItem, val name: String, val video: Boolean)

    val devices = MutableStateFlow<List<Device>>(emptyList())
    val current = MutableStateFlow<Device?>(null)
    private val discoverers = ArrayList<RendererDiscoverer>()
    private var users = 0

    fun startDiscovery() {
        users++
        if (discoverers.isNotEmpty()) return
        val lib = Player.libVlc() ?: return
        runCatching {
            RendererDiscoverer.list(lib).forEach { d ->
                val rd = RendererDiscoverer(lib, d.name)
                rd.setEventListener { e ->
                    val item = e.item ?: return@setEventListener
                    when (e.type) {
                        RendererDiscoverer.Event.ItemAdded -> {
                            item.retain()
                            if (devices.value.none { it.item == item }) devices.value = devices.value + Device(item, item.displayName ?: item.name, true)
                        }
                        RendererDiscoverer.Event.ItemDeleted -> devices.value = devices.value.filter { it.item != item }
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
        // Se conservan los dispositivos para poder seguir enviando.
    }

    fun select(device: Device?) {
        current.value = device
        Player.setRenderer(device?.item)
    }
}
