package dev.xito.player.desktop

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Temporizador para dormir: pausa al cabo de unos minutos o al acabar la canción. */
object SleepTimer {
    /** Hora (ms) a la que se pausa, o 0. */
    val until = MutableStateFlow(0L)
    val endOfTrack = MutableStateFlow(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null

    fun cancel() { job?.cancel(); until.value = 0; endOfTrack.value = false }

    fun minutes(m: Int) {
        cancel()
        until.value = System.currentTimeMillis() + m * 60_000L
        job = scope.launch {
            while (System.currentTimeMillis() < until.value) delay(1000)
            fadeAndPause()
            until.value = 0
        }
        Engine.notices.tryEmit(t("Se parará dentro de $m min", "Stopping in $m min"))
    }

    fun atEndOfTrack() {
        cancel()
        val key = Engine.state.value.current?.key ?: return
        endOfTrack.value = true
        job = scope.launch {
            // Cuando empieza otra canción (o se acaba la lista), se para.
            Engine.state.first { it.current?.key != key || (!it.playing && it.length > 0 && it.time >= it.length - 1500) }
            Engine.pause()
            endOfTrack.value = false
        }
        Engine.notices.tryEmit(t("Se parará al acabar esta canción", "Stopping at the end of this song"))
    }

    /** Baja el volumen poco a poco durante 8 s y pausa (luego deja el volumen como estaba). */
    private suspend fun fadeAndPause() {
        val v0 = Engine.state.value.volume
        for (i in 1..16) { Engine.setVolume((v0 * (16 - i) / 16f).toInt()); delay(500) }
        Engine.pause(); delay(300); Engine.setVolume(v0)
    }
}
