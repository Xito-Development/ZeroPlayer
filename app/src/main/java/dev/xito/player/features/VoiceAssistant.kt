package dev.xito.player.features

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import androidx.core.content.ContextCompat
import dev.xito.player.data.I18n
import dev.xito.player.data.Prefs
import dev.xito.player.playback.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.SpeakerModel
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

/**
 * Asistente de voz sin conexión (Vosk): escucha solo frases que empiezan por la palabra de activación
 * ("Cero" en español, "Zero" en inglés…). El reconocimiento se hace en el teléfono; no sale audio a internet.
 */
object VoiceAssistant {
    enum class Cmd { PLAY, PAUSE, NEXT, PREV, FWD, BACK, FWD30, BACK30, FWD60, BACK60, VOL_UP, VOL_DOWN, SUBS, FASTER, SLOWER, NORMAL, MUTE, UNMUTE, REPEAT, SHUFFLE, RESTART,
        /** Con número: [SEEK] ms (±), [GOTO] ms, [VOLUME] %, [SPEED] centésimas. */
        SEEK, GOTO, VOLUME, SPEED, SKIP_INTRO,
        /** Brillo: [BRIGHT_UP]/[BRIGHT_DOWN] a pasos; [BRIGHTNESS] con % (0 = el automático del sistema). */
        BRIGHT_UP, BRIGHT_DOWN, BRIGHTNESS, SKIP_CREDITS,
        /** Música: qué suena (lo dice en voz alta), tu mix, me gusta, radio, temporizador ([SLEEP] minutos; 0 quita; -1 al acabar) y «pon …» ([SEARCH]). */
        WHAT, MIX, LIKE, RADIO, SLEEP, SEARCH }

    /** Una orden con su número, si lo lleva. */
    data class Order(val cmd: Cmd, val arg: Long = 0)

    sealed interface State {
        data object Off : State
        data class Downloading(val progress: Float) : State
        data object Loading : State
        data object Listening : State
        data class Heard(val text: String) : State
        data class Failed(val reason: String) : State
    }

    private class Lang(val code: String, val model: String, val wake: String, base: Map<String, Cmd>, extra: Map<String, Order> = emptyMap()) {
        val phrases: Map<String, Order> = base.mapValues { Order(it.value) } + extra
    }

    private fun table(wake: String, vararg pairs: Pair<String, Cmd>) = pairs.associate { (p, c) -> "$wake $p" to c }

    // ---- Números dichos con palabras, para órdenes como “cero adelanta treinta segundos” o “cero volumen cincuenta”.
    private val esUnits = listOf("cero", "uno", "dos", "tres", "cuatro", "cinco", "seis", "siete", "ocho", "nueve", "diez", "once", "doce", "trece", "catorce", "quince",
        "dieciséis", "diecisiete", "dieciocho", "diecinueve", "veinte", "veintiuno", "veintidós", "veintitrés", "veinticuatro", "veinticinco", "veintiséis", "veintisiete", "veintiocho", "veintinueve")
    private val esTens = mapOf(30 to "treinta", 40 to "cuarenta", 50 to "cincuenta", 60 to "sesenta", 70 to "setenta", 80 to "ochenta", 90 to "noventa")
    private fun es(n: Int): String = when {
        n < 30 -> esUnits[n]
        n == 100 -> "cien"
        n % 10 == 0 -> esTens.getValue(n)
        else -> esTens.getValue(n / 10 * 10) + " y " + esUnits[n % 10]
    }
    private val enUnits = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen",
        "sixteen", "seventeen", "eighteen", "nineteen")
    private val enTens = mapOf(20 to "twenty", 30 to "thirty", 40 to "forty", 50 to "fifty", 60 to "sixty", 70 to "seventy", 80 to "eighty", 90 to "ninety")
    private fun en(n: Int): String = when {
        n < 20 -> enUnits[n]
        n == 100 -> "one hundred"
        n % 10 == 0 -> enTens.getValue(n)
        else -> enTens.getValue(n / 10 * 10) + " " + enUnits[n % 10]
    }

    private val SECONDS = listOf(5, 10, 15, 20, 30, 45)
    private val MINUTES = (1..10) + listOf(15, 20, 30)

    private fun esExtra(w: String): Map<String, Order> = buildMap {
        for (n in SECONDS) for (v in listOf("adelanta", "avanza")) put("$w $v ${es(n)} segundos", Order(Cmd.SEEK, n * 1000L))
        for (n in SECONDS) for (v in listOf("atrasa", "retrocede")) put("$w $v ${es(n)} segundos", Order(Cmd.SEEK, -n * 1000L))
        for (n in MINUTES) {
            val unit = if (n == 1) "un minuto" else "${es(n)} minutos"
            for (v in listOf("adelanta", "avanza")) put("$w $v $unit", Order(Cmd.SEEK, n * 60_000L))
            for (v in listOf("atrasa", "retrocede")) put("$w $v $unit", Order(Cmd.SEEK, -n * 60_000L))
        }
        for (n in 1..90) { put("$w ve al minuto ${if (n == 1) "uno" else es(n)}", Order(Cmd.GOTO, n * 60_000L)); put("$w minuto ${if (n == 1) "uno" else es(n)}", Order(Cmd.GOTO, n * 60_000L)) }
        for (n in 10..100 step 10) { put("$w volumen ${es(n)}", Order(Cmd.VOLUME, n.toLong())); put("$w volumen al ${es(n)}", Order(Cmd.VOLUME, n.toLong())) }
        put("$w volumen al máximo", Order(Cmd.VOLUME, 100))
        put("$w velocidad doble", Order(Cmd.SPEED, 200)); put("$w velocidad media", Order(Cmd.SPEED, 50))
        put("$w velocidad uno y medio", Order(Cmd.SPEED, 150)); put("$w velocidad uno coma cinco", Order(Cmd.SPEED, 150))
        for (p in listOf("salta la intro", "salta intro", "saltar intro", "quita la intro", "pasa la intro", "fuera la intro", "salta el principio")) put("$w $p", Order(Cmd.SKIP_INTRO))
        for (p in listOf("siguiente episodio", "siguiente capítulo", "el siguiente", "pon el siguiente", "pasa al siguiente")) put("$w $p", Order(Cmd.NEXT))
        for (p in listOf("episodio anterior", "capítulo anterior", "el anterior", "pon el anterior")) put("$w $p", Order(Cmd.PREV))
        for (p in listOf("pon pausa", "detente", "espera")) put("$w $p", Order(Cmd.PAUSE))
        for (p in listOf("dale", "dale al play", "continúa reproduciendo")) put("$w $p", Order(Cmd.PLAY))
        put("$w ve al principio", Order(Cmd.RESTART)); put("$w empieza de nuevo", Order(Cmd.RESTART))
        for (p in listOf("sube el brillo", "más brillo", "aumenta el brillo")) put("$w $p", Order(Cmd.BRIGHT_UP))
        for (p in listOf("baja el brillo", "menos brillo", "reduce el brillo", "oscurece")) put("$w $p", Order(Cmd.BRIGHT_DOWN))
        for (n in 10..100 step 10) { put("$w brillo ${es(n)}", Order(Cmd.BRIGHTNESS, n.toLong())); put("$w brillo al ${es(n)}", Order(Cmd.BRIGHTNESS, n.toLong())) }
        put("$w brillo al máximo", Order(Cmd.BRIGHTNESS, 100)); put("$w brillo al mínimo", Order(Cmd.BRIGHTNESS, 3)); put("$w brillo automático", Order(Cmd.BRIGHTNESS, 0))
        for (p in listOf("salta los créditos", "salta créditos", "quita los créditos", "pasa los créditos", "fuera los créditos")) put("$w $p", Order(Cmd.SKIP_CREDITS))
        // Música
        for (p in listOf("qué suena", "qué canción es", "qué canción es esta", "qué es esto", "cómo se llama esta canción", "quién canta", "quién canta esto")) put("$w $p", Order(Cmd.WHAT))
        for (p in listOf("pon mi mix", "mi mix", "pon algo", "pon algo de música", "sorpréndeme", "pon música variada")) put("$w $p", Order(Cmd.MIX))
        for (p in listOf("me gusta", "me gusta esta", "me encanta", "favorita", "a favoritas", "añade a favoritas", "guarda esta canción")) put("$w $p", Order(Cmd.LIKE))
        for (p in listOf("pon la radio", "radio", "pon canciones parecidas", "más como esta", "pon algo parecido", "canciones parecidas")) put("$w $p", Order(Cmd.RADIO))
        for (n in listOf(5, 10, 15, 20, 30, 45, 60, 90)) for (v in listOf("apaga en", "para en", "temporizador", "temporizador de")) put("$w $v ${es(n)} minutos", Order(Cmd.SLEEP, n.toLong()))
        put("$w apaga en una hora", Order(Cmd.SLEEP, 60)); put("$w apaga en media hora", Order(Cmd.SLEEP, 30))
        for (p in listOf("quita el temporizador", "cancela el temporizador", "sin temporizador")) put("$w $p", Order(Cmd.SLEEP, 0))
        for (p in listOf("apaga al acabar la canción", "para al acabar la canción", "para cuando acabe")) put("$w $p", Order(Cmd.SLEEP, -1))
        for (p in SEARCH_ES) put("$w $p", Order(Cmd.SEARCH))
        // Formas coloquiales (y alguna malsonante) de pedir lo mismo, como se habla de verdad.
        for ((cmd, list) in esColloquial) for (p in list) putIfAbsent("$w $p", Order(cmd))
    }
    /** «Cero pon …» y lo que digas después se busca en YouTube Music. */
    private val SEARCH_ES = listOf("pon", "ponme", "reproduce la canción", "busca", "quiero escuchar", "pon la canción", "pon canciones de", "pon música de")
    private val SEARCH_EN = listOf("put on", "search", "search for", "i want to hear", "play the song", "play songs by", "play music by")

    /** Muchas maneras de decir cada orden: tú/usted, España y Latinoamérica, coloquial y vulgar. Solo palabras que conoce el modelo. */
    private val esColloquial: Map<Cmd, List<String>> = mapOf(
        Cmd.PAUSE to listOf("para ya", "para eso", "para esto", "para la música", "para el vídeo", "para la canción", "pare", "pará", "detente", "espera", "espera un momento",
            "un momento", "un segundo", "quieto", "alto", "calla", "cállate", "cállate ya", "corta", "corta ya", "basta", "basta ya", "joder para", "para joder", "frena", "deja de sonar"),
        Cmd.PLAY to listOf("venga dale", "ponlo", "ponla", "pon la música", "pon música", "pon el vídeo", "arranca", "vamos", "quita la pausa", "quita pausa", "continua",
            "dale play", "reproducir", "empieza", "seguimos"),
        Cmd.NEXT to listOf("la siguiente", "otra", "otra canción", "pon otra", "pasa", "pasa de canción", "pasa de esta", "pasa esta", "cambia", "cambia de canción", "cambia la canción",
            "cambia esto", "salta", "salta esta", "salta esta canción", "esta no", "esta no me gusta", "quita esta", "quita esto", "quita esta canción", "quita esta mierda", "quita esa mierda",
            "vaya mierda de canción", "próxima", "la próxima", "próxima canción", "siguiente tema", "otro tema", "otro vídeo", "pasa al siguiente vídeo", "dale a siguiente"),
        Cmd.PREV to listOf("la anterior", "pon la anterior", "vuelve a la anterior", "canción anterior", "vídeo anterior", "pon la de antes", "la otra", "vuelve a la otra"),
        Cmd.FWD to listOf("pasa un poco", "más adelante", "pa alante", "palante", "tira para adelante", "adelanta un poco", "avanza un poco"),
        Cmd.BACK to listOf("atrás", "vuelve atrás", "pa atrás", "echa atrás", "echa para atrás", "un poco atrás", "atrasa un poco", "retrocede un poco", "no lo he oído", "repite eso"),
        Cmd.VOL_UP to listOf("sube", "sube eso", "sube la música", "sube el sonido", "más alto", "más fuerte", "a tope", "ponlo a tope", "pon a tope", "dale volumen",
            "no oigo nada", "que no se oye", "sube un poco"),
        Cmd.VOL_DOWN to listOf("baja", "baja eso", "baja la música", "baja el sonido", "más bajo", "más flojo", "bájale", "bájalo", "baja un poco", "está muy alto", "demasiado alto",
            "no tan alto", "que está muy alto"),
        Cmd.MUTE to listOf("silencia", "sin sonido", "quita el volumen", "mute"),
        Cmd.UNMUTE to listOf("quita el silencio", "con sonido", "vuelve el sonido", "devuelve el sonido"),
        Cmd.SUBS to listOf("pon subtítulos", "quita subtítulos", "pon los subtítulos", "quita los subtítulos", "subtítulos sí", "subtítulos no"),
        Cmd.FASTER to listOf("acelera", "más deprisa", "rápido"),
        Cmd.SLOWER to listOf("más despacio", "despacio", "frena un poco", "lento"),
        Cmd.NORMAL to listOf("velocidad normal", "normal", "a velocidad normal"),
        Cmd.REPEAT to listOf("otra vez", "ponla otra vez", "en bucle", "bucle", "repite la canción"),
        Cmd.SHUFFLE to listOf("mezcla", "modo aleatorio", "pon aleatorio", "mezcla las canciones"),
        Cmd.RESTART to listOf("desde el inicio", "vuelve a empezar", "otra vez desde el principio", "al principio", "desde cero"),
    )
    /** Coletillas al principio y al final que no cambian la orden ("oye cero pausa por favor", "eh cero sube ya"). */
    private val esLead = listOf("oye", "eh", "venga")
    private val esTail = listOf("por favor", "porfa", "ya", "tío", "tía")
    private val enLead = listOf("hey", "okay")
    private val enTail = listOf("please", "now")

    private fun enExtra(w: String): Map<String, Order> = buildMap {
        for (n in SECONDS) for (v in listOf("skip", "forward", "skip forward")) put("$w $v ${en(n)} seconds", Order(Cmd.SEEK, n * 1000L))
        for (n in SECONDS) for (v in listOf("back", "rewind", "go back")) put("$w $v ${en(n)} seconds", Order(Cmd.SEEK, -n * 1000L))
        for (n in MINUTES) {
            val unit = if (n == 1) "one minute" else "${en(n)} minutes"
            for (v in listOf("skip", "forward")) put("$w $v $unit", Order(Cmd.SEEK, n * 60_000L))
            for (v in listOf("back", "rewind", "go back")) put("$w $v $unit", Order(Cmd.SEEK, -n * 60_000L))
        }
        for (n in 1..90) put("$w go to minute ${en(n)}", Order(Cmd.GOTO, n * 60_000L))
        for (n in 10..100 step 10) put("$w volume ${en(n)}", Order(Cmd.VOLUME, n.toLong()))
        put("$w max volume", Order(Cmd.VOLUME, 100))
        put("$w double speed", Order(Cmd.SPEED, 200)); put("$w half speed", Order(Cmd.SPEED, 50)); put("$w speed one point five", Order(Cmd.SPEED, 150))
        for (p in listOf("skip intro", "skip the intro")) put("$w $p", Order(Cmd.SKIP_INTRO))
        for (p in listOf("next episode", "play next", "next one")) put("$w $p", Order(Cmd.NEXT))
        for (p in listOf("previous episode", "previous one")) put("$w $p", Order(Cmd.PREV))
        put("$w from the beginning", Order(Cmd.RESTART))
        for (p in listOf("brightness up", "brighter", "more brightness")) put("$w $p", Order(Cmd.BRIGHT_UP))
        for (p in listOf("brightness down", "darker", "less brightness", "dim the screen")) put("$w $p", Order(Cmd.BRIGHT_DOWN))
        for (n in 10..100 step 10) put("$w brightness ${en(n)}", Order(Cmd.BRIGHTNESS, n.toLong()))
        put("$w max brightness", Order(Cmd.BRIGHTNESS, 100)); put("$w min brightness", Order(Cmd.BRIGHTNESS, 3)); put("$w auto brightness", Order(Cmd.BRIGHTNESS, 0))
        for (p in listOf("skip credits", "skip the credits")) put("$w $p", Order(Cmd.SKIP_CREDITS))
        val colloquial = mapOf(
            Cmd.PAUSE to listOf("hold on", "wait", "shut up", "be quiet", "stop it", "stop that", "hang on"),
            Cmd.PLAY to listOf("go", "go on", "keep going", "play it", "hit play", "let's go"),
            Cmd.NEXT to listOf("skip this", "skip it", "skip this song", "change the song", "another one", "next track", "this sucks", "not this one"),
            Cmd.PREV to listOf("last song", "previous track", "go back a song", "the one before"),
            Cmd.VOL_UP to listOf("turn it up", "crank it up", "louder please", "i can't hear", "turn up the volume"),
            Cmd.VOL_DOWN to listOf("turn it down", "too loud", "lower the volume", "turn down the volume"),
            Cmd.REPEAT to listOf("play it again", "again", "loop"),
            Cmd.RESTART to listOf("from the start", "start again", "restart"),
        )
        for ((cmd, list) in colloquial) for (p in list) putIfAbsent("$w $p", Order(cmd))
        for (p in listOf("what is playing", "what song is this", "who is singing", "what is this song")) put("$w $p", Order(Cmd.WHAT))
        for (p in listOf("play my mix", "my mix", "play something", "surprise me")) put("$w $p", Order(Cmd.MIX))
        for (p in listOf("i like this", "i love this", "like this song", "add to favorites", "save this song")) put("$w $p", Order(Cmd.LIKE))
        for (p in listOf("start radio", "radio", "play something similar", "more like this", "similar songs")) put("$w $p", Order(Cmd.RADIO))
        for (n in listOf(5, 10, 15, 20, 30, 45, 60, 90)) for (v in listOf("sleep in", "stop in", "sleep timer")) put("$w $v ${en(n)} minutes", Order(Cmd.SLEEP, n.toLong()))
        put("$w sleep in one hour", Order(Cmd.SLEEP, 60))
        for (p in listOf("cancel the sleep timer", "cancel sleep timer", "no sleep timer")) put("$w $p", Order(Cmd.SLEEP, 0))
        for (p in listOf("stop after this song", "sleep after this song")) put("$w $p", Order(Cmd.SLEEP, -1))
        for (p in SEARCH_EN) put("$w $p", Order(Cmd.SEARCH))
    }

    private val langs = listOf(
        Lang("es", "vosk-model-small-es-0.42", "cero", table("cero",
            "pausa" to Cmd.PAUSE, "para" to Cmd.PAUSE, "continúa" to Cmd.PLAY, "reproduce" to Cmd.PLAY, "sigue" to Cmd.PLAY,
            "siguiente" to Cmd.NEXT, "anterior" to Cmd.PREV, "adelanta" to Cmd.FWD, "avanza" to Cmd.FWD, "atrasa" to Cmd.BACK, "retrocede" to Cmd.BACK,
            "sube el volumen" to Cmd.VOL_UP, "más volumen" to Cmd.VOL_UP, "baja el volumen" to Cmd.VOL_DOWN, "menos volumen" to Cmd.VOL_DOWN,
            "subtítulos" to Cmd.SUBS, "más rápido" to Cmd.FASTER, "más lento" to Cmd.SLOWER, "velocidad normal" to Cmd.NORMAL,
            "siguiente canción" to Cmd.NEXT, "siguiente vídeo" to Cmd.NEXT, "anterior canción" to Cmd.PREV,
            "adelanta treinta segundos" to Cmd.FWD30, "atrasa treinta segundos" to Cmd.BACK30, "adelanta un minuto" to Cmd.FWD60, "atrasa un minuto" to Cmd.BACK60,
            "silencio" to Cmd.MUTE, "quita el sonido" to Cmd.MUTE, "pon el sonido" to Cmd.UNMUTE, "repite" to Cmd.REPEAT, "repetir" to Cmd.REPEAT,
            "aleatorio" to Cmd.SHUFFLE, "desde el principio" to Cmd.RESTART, "play" to Cmd.PLAY, "stop" to Cmd.PAUSE), esExtra("cero")),
        Lang("en", "vosk-model-small-en-us-0.15", "zero", table("zero",
            "pause" to Cmd.PAUSE, "stop" to Cmd.PAUSE, "play" to Cmd.PLAY, "resume" to Cmd.PLAY, "next" to Cmd.NEXT, "previous" to Cmd.PREV,
            "forward" to Cmd.FWD, "skip ahead" to Cmd.FWD, "rewind" to Cmd.BACK, "go back" to Cmd.BACK, "volume up" to Cmd.VOL_UP, "louder" to Cmd.VOL_UP,
            "volume down" to Cmd.VOL_DOWN, "quieter" to Cmd.VOL_DOWN, "subtitles" to Cmd.SUBS, "faster" to Cmd.FASTER, "slower" to Cmd.SLOWER, "normal speed" to Cmd.NORMAL,
            "next song" to Cmd.NEXT, "next video" to Cmd.NEXT, "skip" to Cmd.NEXT, "previous song" to Cmd.PREV, "go back thirty seconds" to Cmd.BACK30,
            "skip thirty seconds" to Cmd.FWD30, "forward one minute" to Cmd.FWD60, "back one minute" to Cmd.BACK60, "mute" to Cmd.MUTE, "unmute" to Cmd.UNMUTE,
            "repeat" to Cmd.REPEAT, "shuffle" to Cmd.SHUFFLE, "start over" to Cmd.RESTART, "continue" to Cmd.PLAY), enExtra("zero")),
        Lang("pt", "vosk-model-small-pt-0.3", "zero", table("zero",
            "pausa" to Cmd.PAUSE, "parar" to Cmd.PAUSE, "continuar" to Cmd.PLAY, "tocar" to Cmd.PLAY, "próximo" to Cmd.NEXT, "anterior" to Cmd.PREV,
            "avançar" to Cmd.FWD, "voltar" to Cmd.BACK, "aumentar volume" to Cmd.VOL_UP, "baixar volume" to Cmd.VOL_DOWN, "legendas" to Cmd.SUBS,
            "mais rápido" to Cmd.FASTER, "mais devagar" to Cmd.SLOWER, "velocidade normal" to Cmd.NORMAL,
            "silêncio" to Cmd.MUTE, "repetir" to Cmd.REPEAT, "aleatório" to Cmd.SHUFFLE, "próxima música" to Cmd.NEXT,
            "mais brilho" to Cmd.BRIGHT_UP, "menos brilho" to Cmd.BRIGHT_DOWN)),
        Lang("fr", "vosk-model-small-fr-0.22", "zéro", table("zéro",
            "pause" to Cmd.PAUSE, "stop" to Cmd.PAUSE, "lecture" to Cmd.PLAY, "reprendre" to Cmd.PLAY, "suivant" to Cmd.NEXT, "précédent" to Cmd.PREV,
            "avance" to Cmd.FWD, "recule" to Cmd.BACK, "plus fort" to Cmd.VOL_UP, "moins fort" to Cmd.VOL_DOWN, "sous titres" to Cmd.SUBS,
            "plus vite" to Cmd.FASTER, "moins vite" to Cmd.SLOWER, "vitesse normale" to Cmd.NORMAL,
            "silence" to Cmd.MUTE, "répète" to Cmd.REPEAT, "aléatoire" to Cmd.SHUFFLE, "chanson suivante" to Cmd.NEXT,
            "plus lumineux" to Cmd.BRIGHT_UP, "moins lumineux" to Cmd.BRIGHT_DOWN)),
        Lang("de", "vosk-model-small-de-0.15", "null", table("null",
            "pause" to Cmd.PAUSE, "stopp" to Cmd.PAUSE, "weiter" to Cmd.PLAY, "abspielen" to Cmd.PLAY, "nächstes" to Cmd.NEXT, "zurück" to Cmd.PREV,
            "vorspulen" to Cmd.FWD, "zurückspulen" to Cmd.BACK, "lauter" to Cmd.VOL_UP, "leiser" to Cmd.VOL_DOWN, "untertitel" to Cmd.SUBS,
            "schneller" to Cmd.FASTER, "langsamer" to Cmd.SLOWER, "normale geschwindigkeit" to Cmd.NORMAL,
            "stumm" to Cmd.MUTE, "wiederholen" to Cmd.REPEAT, "zufällig" to Cmd.SHUFFLE, "nächster titel" to Cmd.NEXT,
            "heller" to Cmd.BRIGHT_UP, "dunkler" to Cmd.BRIGHT_DOWN)),
        Lang("it", "vosk-model-small-it-0.22", "zero", table("zero",
            "pausa" to Cmd.PAUSE, "stop" to Cmd.PAUSE, "riprendi" to Cmd.PLAY, "riproduci" to Cmd.PLAY, "successivo" to Cmd.NEXT, "precedente" to Cmd.PREV,
            "avanti" to Cmd.FWD, "indietro" to Cmd.BACK, "alza il volume" to Cmd.VOL_UP, "abbassa il volume" to Cmd.VOL_DOWN, "sottotitoli" to Cmd.SUBS,
            "più veloce" to Cmd.FASTER, "più lento" to Cmd.SLOWER, "velocità normale" to Cmd.NORMAL,
            "muto" to Cmd.MUTE, "ripeti" to Cmd.REPEAT, "casuale" to Cmd.SHUFFLE, "prossima canzone" to Cmd.NEXT,
            "più luminoso" to Cmd.BRIGHT_UP, "meno luminoso" to Cmd.BRIGHT_DOWN)),
    )

    val state = MutableStateFlow<State>(State.Off)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var model: Model? = null
    private var modelLang: String? = null
    private var speaker: SpeakerModel? = null
    private var capture: Capture? = null
    private var recognizer: Recognizer? = null
    private var users = 0
    private var job: Job? = null

    /** Peticiones de brillo (las aplica la pantalla que esté abierta). */
    data class Bright(val delta: Float = 0f, val absolute: Float? = null)
    val brightness = kotlinx.coroutines.flow.MutableSharedFlow<Bright>(extraBufferCapacity = 4)

    // ------------------------------------------------------------------ Voces registradas

    /** Una persona registrada: su nombre y la "huella" media de su voz. */
    data class Voice(val name: String, val vector: FloatArray)

    val voices = MutableStateFlow<List<Voice>>(emptyList())

    fun loadVoices() {
        voices.value = runCatching {
            val a = JSONArray(Prefs.getString("voiceProfiles") ?: "[]")
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i); val v = o.getJSONArray("v")
                Voice(o.getString("name"), FloatArray(v.length()) { v.getDouble(it).toFloat() })
            }
        }.getOrDefault(emptyList())
    }

    private fun saveVoices(list: List<Voice>) {
        voices.value = list
        Prefs.putString("voiceProfiles", JSONArray(list.map { v -> JSONObject().put("name", v.name).put("v", JSONArray(v.vector.map { it.toDouble() })) }).toString())
    }

    fun addVoice(name: String, samples: List<FloatArray>) {
        if (samples.isEmpty()) return
        val dim = samples.first().size
        val mean = FloatArray(dim)
        for (s in samples) { val n = norm(s); for (i in 0 until dim) mean[i] += s[i] / n }
        saveVoices(voices.value.filter { it.name != name } + Voice(name, mean))
        reset()
    }

    fun removeVoice(name: String) { saveVoices(voices.value.filter { it.name != name }); reset() }

    private fun norm(v: FloatArray) = kotlin.math.sqrt(v.fold(0.0) { a, x -> a + x * x }).toFloat().coerceAtLeast(1e-6f)
    private fun cosine(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size) return 0f
        var d = 0.0; for (i in a.indices) d += a[i] * b[i]
        return (d / (norm(a) * norm(b))).toFloat()
    }

    /** Mientras se registra una voz, las frases reconocidas (con su huella) van aquí en vez de ejecutarse. */
    @Volatile var enrollListener: ((String, FloatArray?) -> Unit)? = null

    private fun spkDir(context: Context) = File(context.filesDir, "vosk/spk")
    fun hasSpeakerModel(context: Context) = File(spkDir(context), "ready").exists()

    /** Descarga el modelo que distingue voces (~14 MB, una sola vez). */
    suspend fun downloadSpeakerModel(context: Context) {
        if (hasSpeakerModel(context)) return
        unzipFrom(context, "https://alphacephei.com/vosk/models/vosk-model-spk-0.4.zip", spkDir(context))
        File(spkDir(context), "ready").writeText("vosk-model-spk-0.4")
    }

    private fun needSpeaker() = voices.value.isNotEmpty() || enrollListener != null

    // ------------------------------------------------------------------ Arranque y parada

    private fun lang(): Lang {
        val i = Prefs.settings.value.voiceLang
        val code = if (i == 0) I18n.code else I18n.languages.getOrNull(i)?.first ?: "es"
        return langs.firstOrNull { it.code == code } ?: langs[1]
    }

    /** Palabra de activación del idioma elegido, con mayúscula. */
    val wakeWord: String get() = lang().wake.replaceFirstChar { it.uppercase() }

    /** Ejemplos de órdenes para enseñarlas en Ajustes. */
    val examples: List<String> get() {
        val l = lang()
        val wanted = if (l.code == "es") listOf("pon", "pausa", "siguiente", "qué suena", "pon mi mix", "me gusta", "apaga en treinta minutos", "adelanta treinta segundos", "volumen cincuenta", "salta la intro", "sube el brillo", "subtítulos")
            else if (l.code == "en") listOf("put on", "pause", "next", "what is playing", "play my mix", "i like this", "sleep in thirty minutes", "skip thirty seconds", "volume fifty", "skip intro", "subtitles")
            else emptyList()
        val list = wanted.map { "${l.wake} $it" }.filter { it in l.phrases }.ifEmpty { l.phrases.keys.take(6).toList() }
        return list.map { it.replaceFirstChar { c -> c.uppercase() } }
    }

    /** Frases para registrar una voz. */
    val enrollPhrases: List<String> get() {
        val l = lang()
        val wanted = if (l.code == "es") listOf("pausa", "siguiente", "sube el volumen", "adelanta treinta segundos", "baja el brillo")
            else if (l.code == "en") listOf("pause", "next", "volume up", "skip thirty seconds", "brightness down")
            else l.phrases.keys.map { it.removePrefix(l.wake + " ") }.take(5)
        return wanted.map { "${l.wake} $it" }.filter { it in l.phrases }.map { it.replaceFirstChar { c -> c.uppercase() } }
    }

    fun hasModel(context: Context) = File(modelDir(context, lang().code), "ready").exists()

    private fun modelDir(context: Context, code: String) = File(context.filesDir, "vosk/$code")

    fun acquire(context: Context) {
        users++
        if (users == 1) start(context.applicationContext)
    }

    fun release() {
        users = (users - 1).coerceAtLeast(0)
        if (users == 0) stop()
    }

    private fun start(context: Context) {
        if (!Prefs.settings.value.voice) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            state.value = State.Failed(I18n.L("Falta el permiso de micrófono")); return
        }
        if (voices.value.isEmpty()) loadVoices()
        job?.cancel()
        job = scope.launch {
            val l = lang()
            try {
                if (!hasModel(context)) download(context, l)
                state.value = State.Loading
                val m = withContext(Dispatchers.IO) {
                    if (modelLang == l.code && model != null) model!! else {
                        runCatching { model?.close() }
                        Model(findModelRoot(modelDir(context, l.code)).absolutePath).also { model = it; modelLang = l.code }
                    }
                }
                // Modelo de voces solo si hay alguna registrada (o se está registrando una).
                val spk = if (needSpeaker()) withContext(Dispatchers.IO) {
                    runCatching { downloadSpeakerModel(context) }
                    speaker ?: runCatching { SpeakerModel(findModelRoot(spkDir(context)).let { r -> r.walkTopDown().maxDepth(2).firstOrNull { File(it, "final.ext.raw").exists() } ?: r }.absolutePath) }.getOrNull()?.also { speaker = it }
                } else null
                if (users == 0) return@launch
                val grammar = JSONArray(grammarFor(l)).toString()
                val rec = Recognizer(m, 16000f, grammar)
                rec.setWords(true)
                if (spk != null) rec.setSpeakerModel(spk)
                recognizer = rec
                capture = Capture(rec, l, context, Prefs.settings.value.voiceEcho).also { it.start() }
                state.value = State.Listening
            } catch (t: Throwable) {
                state.value = State.Failed(I18n.L("No se pudo activar el asistente de voz"))
            }
        }
    }

    private fun stop() {
        job?.cancel()
        capture?.let { c -> c.running = false; runCatching { c.join(800) } }
        capture = null
        runCatching { recognizer?.close() }
        recognizer = null
        if (ducked) duck(false)
        if (state.value !is State.Downloading) state.value = State.Off
    }

    /** Cambia de idioma, de ajustes o de voces: se vuelve a arrancar con lo nuevo. */
    fun reset() {
        val active = users > 0
        stop()
        runCatching { model?.close() }
        model = null; modelLang = null
        if (!needSpeaker()) { runCatching { speaker?.close() }; speaker = null }
        if (active && Prefs.settings.value.voice) start(appContext ?: return)
    }

    private var appContext: Context? = null
    fun init(context: Context) { appContext = context.applicationContext }

    @Volatile private var remoteDownloading = false

    /**
     * Pasa a texto un trozo de voz que llega del control remoto web (16 kHz, mono). Frase libre (no solo órdenes),
     * con el mismo modelo del asistente. Null si aún no hay modelo (entonces empieza a descargarlo).
     */
    suspend fun transcribe(context: Context, pcm: ShortArray): String? = withContext(Dispatchers.IO) {
        val l = lang()
        if (!hasModel(context)) {
            if (!remoteDownloading) { remoteDownloading = true; scope.launch { runCatching { download(context, l) }; remoteDownloading = false } }
            return@withContext null
        }
        val m = synchronized(this@VoiceAssistant) {
            if (modelLang == l.code && model != null) model!! else Model(findModelRoot(modelDir(context, l.code)).absolutePath).also { runCatching { model?.close() }; model = it; modelLang = l.code }
        }
        Recognizer(m, 16000f).use { rec ->
            val bytes = ByteArray(pcm.size * 2)
            for (i in pcm.indices) { bytes[2 * i] = (pcm[i].toInt() and 0xFF).toByte(); bytes[2 * i + 1] = (pcm[i].toInt() shr 8).toByte() }
            var off = 0
            while (off < bytes.size) { val n = minOf(8000, bytes.size - off); rec.acceptWaveForm(bytes.copyOfRange(off, off + n), n); off += n }
            org.json.JSONObject(rec.finalResult).optString("text").trim()
        }
    }

    /** Idioma del reconocedor (código de 2 letras). */
    val langCode: String get() = lang().code

    // ---------------------------------------------------------------- Subtítulos automáticos
    /** Idiomas con modelo de voz (código y nombre), para los subtítulos automáticos. */
    val speechLangs: List<Pair<String, String>> get() = langs.map { it.code to java.util.Locale(it.code).getDisplayLanguage(java.util.Locale(it.code)).replaceFirstChar { c -> c.uppercase() } }

    fun hasModelFor(context: Context, code: String) = File(modelDir(context, code), "ready").exists()

    /** Descarga el modelo de voz de [code] (para subtítulos). [progress] de 0 a 1. */
    suspend fun downloadFor(context: Context, code: String, progress: (Float) -> Unit = {}) {
        val l = langs.firstOrNull { it.code == code } ?: return
        unzipFrom(context, "https://alphacephei.com/vosk/models/${l.model}.zip", modelDir(context, l.code), progress)
        File(modelDir(context, l.code), "ready").writeText(l.model)
    }

    /** Palabra reconocida con su tiempo (milisegundos desde el principio del trozo). */
    class Word(val start: Long, val end: Long, val text: String)

    private var subModel: Model? = null
    private var subModelLang: String? = null

    /** Pasa a texto un trozo de sonido (16 kHz, mono) con los tiempos de cada palabra. Null si no hay modelo. */
    suspend fun words(context: Context, pcm: ShortArray, code: String): List<Word>? = withContext(Dispatchers.IO) {
        if (!hasModelFor(context, code)) return@withContext null
        val m = synchronized(this@VoiceAssistant) {
            when {
                // El del asistente, si es el mismo idioma (no se carga dos veces).
                modelLang == code && model != null -> model!!
                subModelLang == code && subModel != null -> subModel!!
                else -> Model(findModelRoot(modelDir(context, code)).absolutePath).also { runCatching { subModel?.close() }; subModel = it; subModelLang = code }
            }
        }
        val out = ArrayList<Word>()
        fun take(json: String) {
            val arr = org.json.JSONObject(json).optJSONArray("result") ?: return
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { w ->
                val t = w.optString("word")
                if (t.isNotBlank() && t != "[unk]") out += Word((w.optDouble("start") * 1000).toLong(), (w.optDouble("end") * 1000).toLong(), t)
            }
        }
        Recognizer(m, 16000f).use { rec ->
            rec.setWords(true)
            val bytes = ByteArray(pcm.size * 2)
            for (i in pcm.indices) { bytes[2 * i] = (pcm[i].toInt() and 0xFF).toByte(); bytes[2 * i + 1] = (pcm[i].toInt() shr 8).toByte() }
            var off = 0
            while (off < bytes.size) {
                val n = minOf(8000, bytes.size - off)
                if (rec.acceptWaveForm(bytes.copyOfRange(off, off + n), n)) take(rec.result)
                off += n
            }
            take(rec.finalResult)
        }
        out
    }

    private fun findModelRoot(dir: File): File =
        dir.walkTopDown().maxDepth(3).firstOrNull { File(it, "am").isDirectory || File(it, "conf").isDirectory || File(it, "mfcc.conf").exists() } ?: dir

    /** Descarga y descomprime el modelo de voz del idioma (~40 MB). */
    suspend fun download(context: Context) = download(context, lang())

    private suspend fun download(context: Context, l: Lang) {
        state.value = State.Downloading(0f)
        unzipFrom(context, "https://alphacephei.com/vosk/models/${l.model}.zip", modelDir(context, l.code)) { p -> state.value = State.Downloading(p) }
        File(modelDir(context, l.code), "ready").writeText(l.model)
    }

    private suspend fun unzipFrom(context: Context, url: String, dir: File, progress: (Float) -> Unit = {}) = withContext(Dispatchers.IO) {
        dir.deleteRecursively(); dir.mkdirs()
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000; c.readTimeout = 30_000
        val total = c.contentLengthLong.coerceAtLeast(1)
        var read = 0L
        var lastEmit = 0L
        val counting = object : java.io.FilterInputStream(c.inputStream) {
            override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { n ->
                if (n > 0) { read += n; if (read - lastEmit > 400_000) { lastEmit = read; progress((read / total.toFloat()).coerceIn(0f, 1f)) } }
            }
        }
        ZipInputStream(counting.buffered()).use { zip ->
            var e = zip.nextEntry
            while (e != null) {
                val out = File(dir, e.name)
                // Seguridad: ningún archivo del zip puede escribirse fuera de su carpeta (“zip slip”).
                if (!out.canonicalPath.startsWith(dir.canonicalPath + File.separator)) throw SecurityException("zip")
                if (e.isDirectory) out.mkdirs() else { out.parentFile?.mkdirs(); out.outputStream().use { zip.copyTo(it) } }
                e = zip.nextEntry
            }
        }
    }

    // ------------------------------------------------------------------ Micrófono

    /**
     * Escucha el micrófono en su propio hilo. Con [echo], usa el modo de llamada de Android, que resta del micrófono
     * lo que suena por el altavoz del móvil: así el diálogo de la serie no se confunde con tu voz.
     */
    private class Capture(val rec: Recognizer, val l: Lang, val context: Context, val echo: Boolean) : Thread("zp-voice") {
        @Volatile var running = true
        /** Los últimos 8 s de audio (para volver a escuchar lo que dijiste después de «Cero pon»). */
        val ring = ShortArray(16000 * 8)
        @Volatile var total = 0L
        /** Muestras que no pasaron por el reconocedor (las del dictado): sus tiempos van por detrás de [total]. */
        @Volatile var skipped = 0L
        /** Dictado: tras «Cero pon» y una pausa, lo siguiente que digas (hasta 6 s) se pasa a texto. */
        @Volatile var dictation: ((ShortArray) -> Unit)? = null
        private var dictBuf = ShortArray(0); private var dictLen = 0; private var dictSpoke = false; private var dictQuiet = 0

        fun segment(fromSec: Double, toSec: Double): ShortArray {
            val from = ((fromSec * 16000).toLong() + skipped).coerceAtLeast(total - ring.size)
            val to = ((toSec * 16000).toLong() + skipped).coerceAtMost(total)
            if (to <= from) return ShortArray(0)
            return ShortArray((to - from).toInt()) { ring[((from + it) % ring.size).toInt()] }
        }

        private fun feedDictation(buf: ShortArray, n: Int) {
            if (dictBuf.isEmpty()) { dictBuf = ShortArray(16000 * 6); dictLen = 0; dictSpoke = false; dictQuiet = 0 }
            val k = minOf(n, dictBuf.size - dictLen); System.arraycopy(buf, 0, dictBuf, dictLen, k); dictLen += k
            var sum = 0.0; for (i in 0 until n) sum += buf[i].toDouble() * buf[i]
            val rms = kotlin.math.sqrt(sum / n)
            if (rms > 700) { dictSpoke = true; dictQuiet = 0 } else if (dictSpoke) dictQuiet += n
            // Para al callarte 1,2 s, a los 6 s o si no dices nada en 4 s.
            if ((dictSpoke && dictQuiet > 19200) || dictLen >= dictBuf.size || (!dictSpoke && dictLen > 64000)) {
                val cb = dictation; dictation = null
                val out = if (dictSpoke) dictBuf.copyOf(dictLen) else ShortArray(0)
                dictBuf = ShortArray(0)
                cb?.invoke(out)
            }
        }

        @android.annotation.SuppressLint("MissingPermission")
        private fun open(source: Int, size: Int): android.media.AudioRecord? = runCatching {
            android.media.AudioRecord(source, 16000, android.media.AudioFormat.CHANNEL_IN_MONO, android.media.AudioFormat.ENCODING_PCM_16BIT, size)
                .takeIf { it.state == android.media.AudioRecord.STATE_INITIALIZED }
        }.getOrNull()

        override fun run() {
            val min = android.media.AudioRecord.getMinBufferSize(16000, android.media.AudioFormat.CHANNEL_IN_MONO, android.media.AudioFormat.ENCODING_PCM_16BIT)
            val size = maxOf(min, 16000) // medio segundo
            val ar = (if (echo) open(android.media.MediaRecorder.AudioSource.VOICE_COMMUNICATION, size) else null)
                ?: open(android.media.MediaRecorder.AudioSource.VOICE_RECOGNITION, size)
                ?: run { post { VoiceAssistant.state.value = VoiceAssistant.State.Failed(I18n.L("El micrófono no está disponible")) }; return }
            val effects = ArrayList<android.media.audiofx.AudioEffect>()
            if (echo) {
                runCatching { if (android.media.audiofx.AcousticEchoCanceler.isAvailable()) android.media.audiofx.AcousticEchoCanceler.create(ar.audioSessionId)?.also { it.enabled = true; effects += it } }
                runCatching { if (android.media.audiofx.NoiseSuppressor.isAvailable()) android.media.audiofx.NoiseSuppressor.create(ar.audioSessionId)?.also { it.enabled = true; effects += it } }
            }
            val buf = ShortArray(1600) // 100 ms
            try {
                ar.startRecording()
                while (running) {
                    val n = ar.read(buf, 0, buf.size)
                    if (n <= 0) continue
                    for (i in 0 until n) ring[((total + i) % ring.size).toInt()] = buf[i]
                    total += n
                    if (dictation != null) { skipped += n; feedDictation(buf, n); continue }
                    if (rec.acceptWaveForm(buf, n)) { val r = rec.result; post { onResult(context, l, r) } }
                    else { val p = rec.partialResult; post { onPartial(l, p) } }
                }
            } catch (_: Throwable) {
                post { if (running) VoiceAssistant.state.value = VoiceAssistant.State.Failed(I18n.L("El micrófono no está disponible")) }
            } finally {
                runCatching { ar.stop() }; runCatching { ar.release() }
                effects.forEach { runCatching { it.release() } }
            }
        }

        private fun post(block: () -> Unit) { scope.launch { block() } }
    }

    // ------------------------------------------------------------------ Resultados

    /** Cuánto tiene que estar seguro (palabra de activación, frase entera, parecido de voz) según la sensibilidad. */
    private data class Strictness(val wake: Double, val avg: Double, val voice: Float, val acceptNoVoice: Boolean)
    private fun strictness() = when (Prefs.settings.value.voiceSensitivity) {
        0 -> Strictness(0.85, 0.85, 0.58f, false)
        2 -> Strictness(0.45, 0.55, 0.40f, true)
        else -> Strictness(0.65, 0.72, 0.48f, false)
    }

    private fun onResult(context: Context, l: Lang, json: String) {
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return
        val text = o.optString("text").trim()
        if (text.isEmpty() || text == "[unk]") { if (ducked) duck(false); return }
        val words = o.optJSONArray("result")?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.orEmpty()
        val spk = o.optJSONArray("spk")?.let { a -> FloatArray(a.length()) { a.getDouble(it).toFloat() } }
        val clean = stripFillers(l, text)
        if (ducked) duck(false)
        enrollListener?.let { it(clean, spk); return }
        // «Cero pon [lo que sea]»: la orden + palabras que no están en la lista ([unk]) → se busca lo que dijiste.
        val searchPrefix = l.phrases.entries.filter { it.value.cmd == Cmd.SEARCH }.map { it.key }.sortedByDescending { it.length }
            .firstOrNull { clean == it || (clean.startsWith("$it ") && clean.removePrefix("$it ").split(' ').all { w -> w == "[unk]" }) }
        val order = (if (searchPrefix != null) l.phrases[searchPrefix] else l.phrases[clean]) ?: return
        // 1) Seguridad del reconocimiento: el diálogo de una serie suele "parecerse" a una orden, pero con poca confianza.
        val st = strictness()
        val wakeConf = words.firstOrNull { it.optString("word") == l.wake }?.optDouble("conf", 0.0) ?: 0.0
        val known = words.filter { it.optString("word") != "[unk]" }
        val avg = if (known.isEmpty()) 0.0 else known.sumOf { it.optDouble("conf", 0.0) } / known.size
        // Con acentos la confianza baja un poco; una frase de 3 o más palabras es difícil de confundir, así que se le da algo más de margen.
        val longPhrase = clean.split(' ').size >= 3
        if (wakeConf < st.wake - (if (longPhrase) 0.05 else 0.0) || avg < st.avg - (if (longPhrase) 0.08 else 0.0)) return
        // 2) Si hay voces registradas, solo obedece a ellas.
        val vs = voices.value
        if (vs.isNotEmpty() && Prefs.settings.value.voiceOnlyMine) {
            if (spk == null) { if (!st.acceptNoVoice) return }
            else if (vs.maxOf { cosine(it.vector, spk) } < st.voice) return
        }
        feedback(context)
        if (order.cmd == Cmd.SEARCH) {
            // Lo que dijiste justo después de la orden, sacado del audio guardado; si no dijiste nada, se escucha ahora.
            val lastCmdWord = searchPrefix!!.split(' ').last()
            val cmdEnd = words.lastOrNull { it.optString("word") == lastCmdWord }?.optDouble("end", 0.0) ?: 0.0
            val uttEnd = words.lastOrNull()?.optDouble("end", 0.0) ?: 0.0
            val cap = capture
            val seg = if (cap != null && uttEnd - cmdEnd > 0.5) cap.segment(cmdEnd, uttEnd + 0.3) else ShortArray(0)
            if (seg.size > 8000) searchAndPlay(context, seg)
            else if (cap != null) {
                state.value = State.Heard(I18n.L("¿Qué pongo?"))
                cap.dictation = { pcm -> scope.launch { if (pcm.isEmpty()) state.value = State.Listening else searchAndPlay(context, pcm) } }
            }
            return
        }
        execute(context, order)
        state.value = State.Heard(clean.replaceFirstChar { it.uppercase() })
        scope.launch { delay(1800); if (state.value is State.Heard) state.value = State.Listening }
    }

    /** Las frases que entiende: cada orden, con o sin coletillas ("oye", "por favor"…). */
    private fun grammarFor(l: Lang): List<String> {
        val lead = if (l.code == "es") esLead else if (l.code == "en") enLead else listOf("hey")
        val tail = if (l.code == "es") esTail else if (l.code == "en") enTail else emptyList()
        val out = LinkedHashSet<String>()
        // Las órdenes con número son muchas: a esas solo se les añade la coletilla del principio.
        val numbered = setOf(Cmd.SEEK, Cmd.GOTO, Cmd.VOLUME, Cmd.SPEED, Cmd.BRIGHTNESS)
        for ((p, o) in l.phrases) {
            out += p
            lead.forEach { out += "$it $p" }
            if (o.cmd !in numbered) tail.forEach { t -> out += "$p $t"; out += "${lead.first()} $p $t" }
        }
        out += "[unk]"
        return out.toList()
    }

    /** Quita las coletillas para quedarse con la orden. */
    private fun stripFillers(l: Lang, text: String): String {
        var t = text.trim()
        val lead = if (l.code == "es") esLead else if (l.code == "en") enLead else listOf("hey")
        val tail = if (l.code == "es") esTail else if (l.code == "en") enTail else emptyList()
        lead.firstOrNull { t.startsWith("$it ") }?.let { t = t.removePrefix("$it ") }
        if (t !in l.phrases) tail.firstOrNull { t.endsWith(" $it") }?.let { t = t.removeSuffix(" $it") }
        return t.trim()
    }

    /** Para las pruebas: todas las frases de un idioma. */
    fun debugGrammar(code: String): List<String> = grammarFor(langs.first { it.code == code })

    private fun onPartial(l: Lang, json: String) {
        if (!Prefs.settings.value.voiceDuck || enrollListener != null) return
        val text = stripFillers(l, runCatching { JSONObject(json).optString("partial") }.getOrNull().orEmpty())
        // Solo si la frase EMPIEZA por la palabra de activación y lleva algo más (no cada vez que suena "cero" en la serie).
        if (!ducked && text.startsWith(l.wake + " ") && l.phrases.keys.any { it.startsWith(text) }) duck(true)
    }

    private var ducked = false
    private var savedBoost = 100
    private var mutedBoost = 100

    /** Mientras se dice la orden, la música baja para que el micrófono la oiga mejor (opcional). */
    private fun duck(on: Boolean) {
        if (on == ducked) return
        ducked = on
        if (on) { savedBoost = Player.state.value.boost; Player.setBoost((savedBoost * 0.35f).toInt()); scope.launch { delay(3000); duck(false) } }
        else Player.setBoost(savedBoost)
    }

    /** Pequeña vibración para confirmar que se ha entendido la orden. */
    private fun feedback(context: Context) {
        runCatching {
            val v = context.getSystemService(android.os.Vibrator::class.java)
            v?.vibrate(android.os.VibrationEffect.createOneShot(30, 120))
        }
    }

    private fun execute(context: Context, order: Order) {
        val cmd = order.cmd
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val s = Player.state.value
        val step = Prefs.settings.value.seekStep * 1000L
        when (cmd) {
            Cmd.PLAY -> Player.play()
            Cmd.PAUSE -> Player.pause()
            Cmd.NEXT -> Player.next()
            Cmd.PREV -> Player.previous()
            Cmd.FWD -> Player.seekBy(step)
            Cmd.BACK -> Player.seekBy(-step)
            Cmd.VOL_UP -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
            Cmd.VOL_DOWN -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
            Cmd.SUBS -> Player.setSubTrack(if (s.subTrack == -1) s.subTracks.firstOrNull()?.id ?: -1 else -1)
            Cmd.FASTER -> Player.setSpeed(s.speed + 0.25f)
            Cmd.SLOWER -> Player.setSpeed(s.speed - 0.25f)
            Cmd.NORMAL -> Player.setSpeed(1f)
            Cmd.FWD30 -> Player.seekBy(30_000)
            Cmd.BACK30 -> Player.seekBy(-30_000)
            Cmd.FWD60 -> Player.seekBy(60_000)
            Cmd.BACK60 -> Player.seekBy(-60_000)
            Cmd.MUTE -> { if (s.boost > 0) mutedBoost = s.boost; Player.setBoost(0); savedBoost = 0 }
            Cmd.UNMUTE -> { Player.setBoost(mutedBoost.coerceAtLeast(100)); savedBoost = Player.state.value.boost }
            Cmd.REPEAT -> Player.cycleRepeat()
            Cmd.SHUFFLE -> Player.toggleShuffle()
            Cmd.RESTART -> Player.seekTo(0)
            Cmd.SEEK -> Player.seekBy(order.arg)
            Cmd.GOTO -> Player.seekTo(order.arg)
            Cmd.VOLUME -> {
                val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                am.setStreamVolume(AudioManager.STREAM_MUSIC, (max * order.arg / 100f).toInt().coerceIn(0, max), AudioManager.FLAG_SHOW_UI)
            }
            Cmd.SPEED -> Player.setSpeed(order.arg / 100f)
            Cmd.SKIP_INTRO -> if (Player.state.value.current?.live == true) Player.notices.tryEmit(I18n.L("En directo no hay intro que saltar"))
                else if (!Player.skipIntro()) Player.notices.tryEmit(I18n.L("No hay intro detectada en este vídeo"))
            Cmd.SKIP_CREDITS -> if (Player.state.value.current?.live == true) Player.notices.tryEmit(I18n.L("En directo no hay créditos que saltar")) else Player.next()
            Cmd.BRIGHT_UP -> brightness.tryEmit(Bright(delta = 0.15f))
            Cmd.BRIGHT_DOWN -> brightness.tryEmit(Bright(delta = -0.15f))
            Cmd.BRIGHTNESS -> brightness.tryEmit(Bright(absolute = if (order.arg == 0L) -1f else order.arg / 100f))
            Cmd.WHAT -> {
                val e = s.current
                speak(context, if (e == null) I18n.L("No suena nada") else listOf(e.title, s.nowPlaying ?: e.artist).filter { it.isNotBlank() }.joinToString(I18n.L(", de ")))
            }
            Cmd.MIX -> scope.launch {
                val mix = withContext(Dispatchers.IO) { runCatching { MusicHistory.mix(40) }.getOrDefault(emptyList()) }
                if (mix.isEmpty()) Player.notices.tryEmit(I18n.L("Escucha algo de YouTube Music para tener tu mix"))
                else { Player.playQueue(mix.map { it.entry() }, 0); Player.notices.tryEmit(I18n.L("Poniendo tu mix")) }
            }
            Cmd.LIKE -> s.current?.let { e ->
                if (!dev.xito.player.data.Library.isFavorite(e.key)) dev.xito.player.data.Library.toggleFavorite(e.key)
                Player.notices.tryEmit(I18n.L("Añadida a favoritas"))
            }
            Cmd.RADIO -> {
                val e = s.current
                if (e?.remoteId == null) Player.notices.tryEmit(I18n.L("La radio funciona con canciones de YouTube Music"))
                else { Player.extendNow(); Player.notices.tryEmit(I18n.L("Añadiendo canciones parecidas")) }
            }
            Cmd.SLEEP -> when {
                order.arg < 0 -> { Player.setSleepEndOfTrack(); Player.notices.tryEmit(I18n.L("Se parará al acabar la canción")) }
                order.arg == 0L -> { Player.setSleep(0); Player.notices.tryEmit(I18n.L("Temporizador quitado")) }
                else -> { Player.setSleep(order.arg.toInt()); Player.notices.tryEmit(I18n.L("Se parará dentro de {0} min", order.arg)) }
            }
            Cmd.SEARCH -> Unit
        }
    }

    /** Pasa a texto lo que dijiste (frase libre) y lo pone de YouTube Music, con canciones parecidas detrás. */
    private fun searchAndPlay(context: Context, pcm: ShortArray) {
        state.value = State.Heard(I18n.L("Buscando…"))
        scope.launch {
            val text = runCatching { transcribe(context, pcm) }.getOrNull()?.trim().orEmpty()
            if (text.isBlank()) { state.value = State.Heard(I18n.L("No te he entendido")); delay(1500); state.value = State.Listening; return@launch }
            state.value = State.Heard("«$text»")
            val res = withContext(Dispatchers.IO) { runCatching { YtMusic.search(text) }.getOrNull() }
            val t = res?.tracks?.firstOrNull { !it.video } ?: res?.tracks?.firstOrNull()
            if (t == null) { Player.notices.tryEmit(I18n.L("No he encontrado «{0}»", text)); state.value = State.Listening; return@launch }
            Player.playQueue(listOf(t.entry()), 0)
            Player.notices.tryEmit(I18n.L("Poniendo «{0}»", t.title + (if (t.artists.isNotBlank()) " · " + t.artists else "")))
            val more = withContext(Dispatchers.IO) {
                val radio = runCatching { YtMusic.radio(t.id) }.getOrDefault(emptyList()).filter { it.id != t.id }
                QueueBrain.radioBatch(listOf(radio), setOf(t.id), setOf(QueueBrain.songKey(t.title, t.artists)), MusicHistory.recent(40).mapTo(HashSet()) { it.id }, listOf(QueueBrain.mainArtist(t.artists)), limit = 25, seedTexts = listOf(t.title + " " + t.artists), seedArtists = setOf(QueueBrain.mainArtist(t.artists)))
            }
            if (Player.state.value.current?.remoteId == t.id) Player.appendQueue(more.map { it.entry() })
            delay(1500); if (state.value is State.Heard) state.value = State.Listening
        }
    }

    private var tts: android.speech.tts.TextToSpeech? = null
    /** Dice algo en voz alta (por ejemplo, qué canción suena). */
    private fun speak(context: Context, text: String) {
        val t = tts
        if (t != null) { t.speak(text, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "zp"); return }
        tts = android.speech.tts.TextToSpeech(context.applicationContext) { ok ->
            if (ok == android.speech.tts.TextToSpeech.SUCCESS) { tts?.language = java.util.Locale(lang().code); tts?.speak(text, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "zp") }
        }
    }
}

/** La pantalla abierta aplica las órdenes de brillo ("cero sube el brillo", "cero brillo cincuenta"…). */
fun androidx.activity.ComponentActivity.followVoiceBrightness() {
    lifecycleScope.launch {
        repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            VoiceAssistant.brightness.collect { b ->
                val now = window.attributes.screenBrightness.takeIf { it >= 0f }
                    ?: runCatching { android.provider.Settings.System.getInt(contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS) / 255f }.getOrDefault(0.5f)
                val v = b.absolute ?: (now + b.delta).coerceIn(0.02f, 1f)
                window.attributes = window.attributes.apply { screenBrightness = if (v < 0f) android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE else v.coerceIn(0.01f, 1f) }
                Player.notices.tryEmit(if (v < 0f) I18n.L("Brillo automático") else I18n.L("Brillo {0} %", (v * 100).toInt()))
            }
        }
    }
}
