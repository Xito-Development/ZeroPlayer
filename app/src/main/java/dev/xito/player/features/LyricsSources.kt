package dev.xito.player.features

import dev.xito.player.features.Lyrics.Line
import dev.xito.player.features.Lyrics.Word

/**
 * Lectores de letras con tiempo por palabra (escritos para ZeroPlayer):
 * - TTML de Apple Music (lo que devuelve BetterLyrics): palabras, segundo cantante y coros.
 * - Formato propio guardado en caché: LRC "mejorado" con `v2:` (segundo cantante) y líneas `[bg]` (coros).
 */
object LyricsSources {
    // ------------------------------------------------------------ TTML

    private val token = Regex("""<(/?)([\w:.-]+)((?:\s+[\w:.-]+\s*=\s*"[^"]*")*)\s*(/?)>|([^<]+)""")
    private val attr = Regex("""([\w:.-]+)\s*=\s*"([^"]*)"""")

    private fun unescape(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'")
        .replace("&#39;", "'").replace(Regex("&#(\\d+);")) { it.groupValues[1].toInt().toChar().toString() }.replace("&amp;", "&")

    /** "27.395", "1:02.345", "00:01:02.345" o "27.395s" → milisegundos. */
    fun time(t: String?): Long? {
        val s = t?.trim()?.removeSuffix("s") ?: return null
        if (s.isEmpty()) return null
        val parts = s.split(':')
        return runCatching {
            var secs = 0.0
            parts.forEach { p -> secs = secs * 60 + p.toDouble() }
            (secs * 1000).toLong()
        }.getOrNull()
    }

    private class Span(val kind: Int, val begin: Long?, val end: Long?) { val text = StringBuilder() } // 0 palabra · 1 coro · 2 ignorar

    /** Letra de Apple Music (TTML). Null si no trae tiempos. */
    fun parseTtml(xml: String): List<Line>? {
        val lines = ArrayList<Line>()
        val agents = LinkedHashMap<String, Int>()
        var inP = false
        var pBegin = 0L
        var pAgent = 0
        var pText = StringBuilder()
        var bgText = StringBuilder()
        var words = ArrayList<Word>()
        var bg = ArrayList<Word>()
        val stack = ArrayList<Span>()
        fun inBg() = stack.any { it.kind == 1 }
        fun skipping() = stack.any { it.kind == 2 }
        fun addSpace() {
            if (inBg()) { if (bg.isNotEmpty() && !bg.last().text.endsWith(" ")) bg[bg.lastIndex] = bg.last().copy(text = bg.last().text + " "); bgText.append(' ') }
            else { if (words.isNotEmpty() && !words.last().text.endsWith(" ")) words[words.lastIndex] = words.last().copy(text = words.last().text + " "); pText.append(' ') }
        }
        for (m in token.findAll(xml)) {
            val text = m.groups[5]?.value
            if (text != null) {
                if (!inP || skipping()) continue
                val top = stack.lastOrNull()
                if (top != null && top.kind == 0) top.text.append(unescape(text))
                else if (text.isBlank()) { if (text.isNotEmpty()) addSpace() }
                else { val t = unescape(text); if (inBg()) bgText.append(t) else pText.append(t) } // texto suelto (letra por líneas)
                continue
            }
            val closing = m.groupValues[1] == "/"
            val name = m.groupValues[2].substringAfter(':')
            val selfClose = m.groupValues[4] == "/"
            val attrs = attr.findAll(m.groupValues[3]).associate { it.groupValues[1].substringAfter(':') to unescape(it.groupValues[2]) }
            when {
                name == "p" && !closing -> {
                    inP = true; pBegin = time(attrs["begin"]) ?: -1
                    val a = attrs["agent"].orEmpty()
                    // El primer cantante va a la izquierda; los demás, a la derecha. "v1000" es "todos": izquierda.
                    pAgent = if (a.isEmpty() || a == "v1000") 0 else agents.getOrPut(a) { if (agents.isEmpty()) 0 else 1 }
                    pText = StringBuilder(); bgText = StringBuilder(); words = ArrayList(); bg = ArrayList(); stack.clear()
                    if (selfClose) inP = false
                }
                name == "p" && closing -> {
                    inP = false
                    val lineText = pText.toString().replace(Regex("\\s+"), " ").trim()
                    val bgLine = bgText.toString().replace(Regex("\\s+"), " ").trim()
                    if (pBegin >= 0 && (lineText.isNotEmpty() || bgLine.isNotEmpty())) {
                        lines += Line(pBegin, lineText, words.takeIf { it.size > 1 }?.toList(), pAgent,
                            bgLine.takeIf { it.isNotEmpty() }, bg.takeIf { it.isNotEmpty() }?.toList())
                    }
                }
                name == "span" && !closing && inP -> {
                    val role = attrs["role"]
                    val s = when (role) {
                        "x-bg" -> Span(1, null, null)
                        "x-translation", "x-roman", "x-transliteration" -> Span(2, null, null)
                        else -> Span(0, time(attrs["begin"]), time(attrs["end"]))
                    }
                    if (!selfClose) stack += s
                }
                name == "span" && closing && inP -> {
                    val s = stack.removeLastOrNull() ?: continue
                    if (s.kind != 0 || skipping()) continue
                    val w = s.text.toString()
                    if (w.isEmpty()) continue
                    val target = if (inBg()) bg else words
                    if (s.begin != null) target += Word(s.begin, w, s.end ?: -1)
                    if (inBg()) bgText.append(w) else pText.append(w)
                }
            }
        }
        if (lines.isEmpty()) return null
        return lines.sortedBy { it.time }
    }

    // ------------------------------------------------------------ Caché (LRC mejorado)

    private fun stamp(ms: Long) = "%02d:%02d.%02d".format(ms / 60_000, ms / 1000 % 60, ms % 1000 / 10)

    private fun wordsLrc(ws: List<Word>): String = buildString {
        ws.forEachIndexed { i, w ->
            append('<').append(stamp(w.time)).append('>').append(w.text)
            val next = ws.getOrNull(i + 1)?.time
            // El final de la palabra solo hace falta si hay una pausa antes de la siguiente.
            if (w.end > 0 && (next == null || next - w.end > 40)) append('<').append(stamp(w.end)).append('>')
        }
    }

    /** Guarda las líneas como LRC: `[mm:ss.xx]v2:<…>palabra…` y debajo `[bg]<…>(coro)`. */
    fun toLrc(lines: List<Line>): String = buildString {
        for (l in lines) {
            append('[').append(stamp(l.time)).append(']')
            if (l.agent == 1) append("v2:")
            append(l.words?.let { wordsLrc(it) } ?: l.text)
            append('\n')
            if (l.bg != null) append("[bg]").append(l.bgWords?.let { wordsLrc(it) } ?: l.bg).append('\n')
        }
    }
}
