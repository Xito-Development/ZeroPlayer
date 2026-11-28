package dev.xito.player.features

import android.content.Context
import dev.xito.player.data.I18n
import dev.xito.player.data.MediaEntry
import dev.xito.player.data.Prefs
import dev.xito.player.playback.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Subtítulos automáticos: el móvil escucha el sonido del vídeo un poco por delante de lo que se ve y lo pasa a
 * texto con el modelo de voz sin conexión (Vosk), con el tiempo de cada palabra. Opcionalmente se traducen a tu
 * idioma (ML Kit, también en el móvil). No se envía nada a internet salvo la primera descarga de los modelos.
 */
object AutoSubs {
    data class Cue(val start: Long, val end: Long, val text: String, val translated: String? = null)

    /** null = apagados; si no, el idioma que se habla en el vídeo. */
    val lang = MutableStateFlow<String?>(null)
    /** Traducir al idioma de la app. */
    val translate = MutableStateFlow(false)
    val cues = MutableStateFlow<List<Cue>>(emptyList())
    /** Aviso para la pantalla ("Descargando el modelo… 40 %", "Generando…"), o null. */
    val status = MutableStateFlow<String?>(null)

    private const val CHUNK = 15_000L
    private const val AHEAD = 45_000L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null

    fun start(context: Context, code: String) {
        val app = context.applicationContext
        lang.value = code
        Prefs.putString("autoSubsLang", code)
        job?.cancel()
        cues.value = emptyList()
        job = scope.launch {
            if (!VoiceAssistant.hasModelFor(app, code)) {
                status.value = I18n.L("Descargando el modelo de voz…")
                val ok = runCatching { VoiceAssistant.downloadFor(app, code) { p -> status.value = I18n.L("Descargando el modelo de voz… {0} %", (p * 100).toInt()) } }.isSuccess
                if (!ok) { status.value = I18n.L("No se pudo descargar el modelo de voz (hace falta conexión)"); delay(5000); stop(); return@launch }
            }
            status.value = null
            Player.state.map { it.current }.distinctUntilChanged { a, b -> a?.key == b?.key }.collectLatest { e -> follow(app, e, code) }
        }
    }

    fun stop() {
        job?.cancel(); job = null
        lang.value = null; cues.value = emptyList(); status.value = null
    }

    /** El idioma que se usó la última vez (o el de la app). */
    fun lastLang(): String = Prefs.getString("autoSubsLang") ?: VoiceAssistant.speechLangs.firstOrNull { it.first == I18n.code }?.first ?: "en"

    private suspend fun follow(context: Context, e: MediaEntry?, code: String) {
        cues.value = emptyList()
        // Solo vídeos (la música ya tiene letra).
        if (e == null || !e.isVideo || Player.state.value.asAudio) return
        if (e.live) { status.value = I18n.L("Los subtítulos automáticos no funcionan en directo"); delay(4000); status.value = null; return }
        val done = HashSet<Long>()
        var translator: com.google.mlkit.nl.translate.Translator? = null
        try {
            while (true) {
                val pos = Player.position.value
                // El primer trozo que falta desde donde estás (si saltas, se empieza por ahí).
                var at = pos / CHUNK * CHUNK
                while (at in done) at += CHUNK
                val dur = Player.state.value.duration
                if (at > pos + AHEAD || (dur > 0 && at >= dur)) { delay(700); continue }
                if (cues.value.isEmpty() && at <= pos + CHUNK) status.value = I18n.L("Generando subtítulos…")
                val pcm = grab(context, e, at)
                done += at
                if (pcm == null) { status.value = I18n.L("No se puede leer el sonido de este vídeo"); delay(4000); status.value = null; return }
                val words = VoiceAssistant.words(context, pcm.samples, code) ?: return
                var fresh = group(words, at)
                // Traducción a tu idioma (si se pide y el vídeo está en otro).
                val target = I18n.code
                if (translate.value && target != code && fresh.isNotEmpty()) {
                    if (translator == null) translator = runCatching { translatorFor(code, target) }.getOrNull()
                    translator?.let { tr -> fresh = fresh.map { c -> c.copy(translated = runCatching { tr.translate(c.text).await() }.getOrNull()) } }
                }
                cues.value = (cues.value + fresh).sortedBy { it.start }.takeLast(600)
                status.value = null
            }
        } finally { translator?.close() }
    }

    private suspend fun <T> com.google.android.gms.tasks.Task<T>.await(): T = suspendCancellableCoroutine { c ->
        addOnSuccessListener { c.resumeWith(Result.success(it)) }
        addOnFailureListener { c.resumeWith(Result.failure(it)) }
    }

    private suspend fun translatorFor(src: String, dst: String): com.google.mlkit.nl.translate.Translator {
        val s = com.google.mlkit.nl.translate.TranslateLanguage.fromLanguageTag(src) ?: error("lang")
        val d = com.google.mlkit.nl.translate.TranslateLanguage.fromLanguageTag(dst) ?: error("lang")
        val t = com.google.mlkit.nl.translate.Translation.getClient(com.google.mlkit.nl.translate.TranslatorOptions.Builder().setSourceLanguage(s).setTargetLanguage(d).build())
        status.value = I18n.L("Preparando la traducción…")
        t.downloadModelIfNeeded(com.google.mlkit.common.model.DownloadConditions.Builder().build()).await()
        return t
    }

    private fun grab(context: Context, e: MediaEntry, atMs: Long): AudioDecode.Pcm? {
        val stream = Player.currentStream
        val url = if (e.isNetwork) stream?.let { it.audioUrl ?: it.videoUrl } ?: e.uri.toString() else null
        if (url != null && Hls.looksLike(url)) return null
        return AudioDecode.decode(context, e, atMs, CHUNK, 16000, url = url, timeoutMs = 20_000)
    }

    /** Junta las palabras en frases cortas: se corta en las pausas, a los ~42 caracteres o a los 4 segundos. */
    private fun group(words: List<VoiceAssistant.Word>, offset: Long): List<Cue> {
        val out = ArrayList<Cue>()
        var cur = ArrayList<VoiceAssistant.Word>()
        fun flush() {
            if (cur.isEmpty()) return
            val text = cur.joinToString(" ") { it.text }.replaceFirstChar { it.uppercase() }
            out += Cue(offset + cur.first().start, offset + maxOf(cur.last().end + 500, cur.first().start + 1200), text)
            cur = ArrayList()
        }
        for (w in words) {
            val prev = cur.lastOrNull()
            val len = cur.sumOf { it.text.length + 1 }
            if (prev != null && (w.start - prev.end > 700 || len + w.text.length > 42 || w.end - cur.first().start > 4000)) flush()
            cur += w
        }
        flush()
        // Que una frase no se quede puesta encima de la siguiente.
        for (i in 0 until out.size - 1) if (out[i].end > out[i + 1].start) out[i] = out[i].copy(end = out[i + 1].start)
        return out
    }
}
