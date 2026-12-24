package com.yumikata.app.filter

import android.graphics.Rect
import com.yumikata.app.OcrManager.ElementBox
import com.yumikata.app.OcrManager.LineBox

/**
 * Una barra de controles («Ⓑ Back Ⓐ Confirm», «MenuMemoPhoto Mode») que el OCR lee como un solo renglón. Se separa por
 * lo que se ve: los huecos entre letras, donde suele haber un icono que no se leyó, y los botones que sí se leyeron.
 * Los botones y los huecos se quedan como están en el juego; cada acción se traduce por separado y en su sitio.
 */
internal object ControlBar {

    private const val SYMBOLS = "+−@©®●○◯◎△□▲■×✕☐Ⓐ-Ⓩ⓪①-⑳←-⇿"
    private val CONTROL = Regex("[A-Z$SYMBOLS-]|Z?[LR][1-3]?|[LR][BTS]|Esc|Tab|Ctrl|Shift|Alt|Space|Enter|F\\d{1,2}|LMB|RMB|MMB")
    private val SYMBOL = Regex("[$SYMBOLS]")
    /** Dos acciones pegadas: «SelectManual». */
    private val GLUED_WORDS = Regex("(?<=\\p{Ll}{2})(?=\\p{Lu}\\p{Ll})")
    private val WORDS = setOf("A", "I", "O")
    /** Una acción no empieza ni acaba así: es un trozo de frase. */
    private val LINKS = setOf(
        "to", "the", "a", "an", "and", "or", "of", "for", "with", "in", "on", "at", "by", "from", "your", "you", "my", "is", "are",
        "was", "that", "this", "it", "will", "can", "if", "but", "as", "he", "she", "we", "they", "i",
    )
    private val STARTS_ONLY = LINKS - setOf("on", "in", "for", "at", "by")
    private val PARTICLE = Regex("^(?:.$|を|ボタン|キー)")

    private class Glyph(val offset: Int, val left: Float, val right: Float, val box: Rect) { val x get() = (left + right) / 2 }
    /** Un trozo del renglón, del carácter [from] al anterior a [to]; [gap] si lo separa del anterior un hueco. */
    private class Piece(val from: Int, val to: Int, val gap: Boolean)

    /**
     * Si la letra [i] de una palabra es un botón pegado a su acción: «+Memo», «AConfirm», «Aきめる», «道具L記録», «ModeL»
     * con un hueco detrás. Una cantidad («×3», «+5») no lo es.
     */
    private fun isButton(text: String, i: Int, word: IntRange, gapAt: (Int) -> Boolean): Boolean {
        val c = text[i]
        val next = if (i < word.last && !gapAt(i + 1)) text[i + 1] else null
        val first = i == word.first || gapAt(i)
        if (SYMBOL.matches(c.toString())) return next?.isDigit() != true
        if (c == '-') return first && next?.isLetter() == true
        if (c !in 'A'..'Z') return false
        val before = if (first) null else text[i - 1]
        if (before == null || before.isCjk()) return next?.isCjk() == true || next?.isUpperCase() == true && text.getOrNull(i + 2)?.isLowerCase() == true
        return next == null && i < word.last && before.isLowerCase() && text.getOrNull(i - 2)?.isLowerCase() == true
    }

    private fun Char.isCjk() = code in 0x3040..0x30ff || code in 0x3400..0x9fff

    /** Las acciones y el sitio de los botones, o nulo si [line] no es una barra de controles. */
    fun split(line: LineBox, words: List<ElementBox>): Pair<List<LineBox>, List<Rect>>? {
        val text = line.text
        if (words.isEmpty() || text.last() in ".,;!?…。、！？」") return null
        val glyphs = glyphs(line, words) ?: return null
        val at = glyphs.associateBy { it.offset }
        val height = line.bounds.height().toFloat()
        val steps = glyphs.zipWithNext().filter { (a, b) -> b.offset == a.offset + 1 }.map { (a, b) -> b.x - a.x }.sorted()
        val step = if (steps.size < 2) height / 2 else steps[steps.size / 2]
        val wide = maxOf(if (step > 0.75f * height) 1.7f * step else 2.2f * step, 0.75f * height)

        // Palabras, partidas donde hay un hueco de icono y donde un botón va pegado a su acción.
        val pieces = ArrayList<Piece>()
        for (word in Regex("[^\\s\u3000]+").findAll(text)) {
            val range = word.range
            val before = glyphs.lastOrNull { it.offset < range.first }
            fun gapAt(i: Int): Boolean {
                val a = (if (i == range.first) before else at[i - 1]) ?: return false
                val b = at[i] ?: return false
                // Los kanji y el kana son más anchos que la letra media de un renglón mezclado.
                val hole = if (text[a.offset].isCjk() || text[b.offset].isCjk()) maxOf(wide, 1.2f * height) else wide
                return b.x - a.x > if (i == range.first) hole + step else hole
            }
            var from = range.first
            for (i in range.first + 1..range.last) if (gapAt(i) || isButton(text, i, range, ::gapAt) || isButton(text, i - 1, range, ::gapAt)) {
                pieces += Piece(from, i, gapAt(from))
                from = i
            }
            pieces += Piece(from, range.last + 1, gapAt(from))
        }
        fun String.isControl() = CONTROL.matches(this)
        fun of(p: Piece) = text.substring(p.from, p.to)
        val controls = pieces.indices.filter { of(pieces[it]).isControl() }
        val gaps = pieces.count { it.gap }
        val evident = controls.any { of(pieces[it]) !in WORDS }
        // Una «A» o una «I» sueltas son palabras, salvo que un hueco las aparte del texto.
        fun apart(i: Int) = pieces[i].gap || pieces.getOrNull(i + 1)?.gap == true
        val bar = when {
            gaps > 0 -> true
            controls.size > 1 -> evident
            controls.size == 1 -> controls[0] == 0 && evident
            else -> false
        }
        if (!bar || controls.isEmpty() && gaps == 0) return null
        val real = controls.filter { of(pieces[it]) !in WORDS || controls.size > 1 && evident || apart(it) }.toSet()

        val runs = ArrayList<List<Piece>>()
        var run = ArrayList<Piece>()
        fun flush() { if (run.isNotEmpty()) runs += run; run = ArrayList() }
        pieces.forEachIndexed { i, p ->
            if (i in real) { flush(); return@forEachIndexed }
            if (p.gap) flush()
            // Lo pegado («SelectManual») separa dos acciones solo si ya se ve que es una barra.
            val cut = if (gaps + real.size < 2) null else GLUED_WORDS.find(of(p))?.range?.first
            if (cut == null) run += p else {
                run += Piece(p.from, p.from + cut, p.gap)
                flush()
                run += Piece(p.from + cut, p.to, false)
            }
        }
        flush()
        if (runs.isEmpty() || runs.size == 1 && real.isEmpty()) return null
        val lower = runs.none { r -> of(r[0])[0].isUpperCase() }
        val named = runs.all { r ->
            val names = r.map(::of)
            val label = names.joinToString(" ")
            val first = label[0]
            val separated = r[0].gap || r[0] === runs[0][0] || pieces.getOrNull(pieces.indexOf(r[0]) - 1)?.let { SYMBOL.matches(of(it)) } == true
            val short = if (label.any { it.isCjk() }) label.length <= 12 && !PARTICLE.containsMatchIn(label) else names.size <= 5
            short && names[0].lowercase() !in STARTS_ONLY && names.last().lowercase() !in LINKS - setOf("on", "in", "it") &&
                (gaps > 0 || names.any { it.length > 1 }) && (!first.isLowerCase() || separated || lower)
        }
        if (!named) return null

        fun boundsOf(from: Int, to: Int): Rect? {
            val inside = glyphs.filter { it.offset in from until to }.ifEmpty { return null }
            // Hay motores que dan la celda entera hasta la letra siguiente: en los extremos no puede medir más que una letra.
            val left = maxOf(inside.first().left, inside.first().x - step)
            val right = minOf(inside.last().right, inside.last().x + step)
            return Rect(left.toInt(), inside.minOf { it.box.top }, kotlin.math.ceil(right).toInt(), inside.maxOf { it.box.bottom })
        }
        val labels = runs.map { r ->
            val from = r.first().from
            val to = r.last().to
            line.copy(
                text = text.substring(from, to), bounds = boundsOf(from, to) ?: return null, elements = emptyList(),
                symbols = line.symbols.filter { it.charOffset in from until to }.map { it.copy(charOffset = it.charOffset - from) },
                angleDeg = 0f, orientedWidth = 0f, orientedHeight = 0f,
            )
        }
        val drawn = pieces.filter { it.gap }.mapNotNull { p ->
            val next = at[p.from] ?: return@mapNotNull null
            val last = glyphs.last { it.offset < p.from }
            Rect(minOf(last.right, last.x + step).toInt(), line.bounds.top, maxOf(next.left, next.x - step).toInt(), line.bounds.bottom).takeIf { it.width() > 0 }
        }
        return labels to real.sorted().mapNotNull { boundsOf(pieces[it].from, pieces[it].to) } + drawn
    }

    /** Las letras y su sitio: las que da el motor o, si no las da, repartidas dentro de cada palabra. */
    private fun glyphs(line: LineBox, words: List<ElementBox>): List<Glyph>? {
        val given = line.symbols.filter { it.text.isNotBlank() }.sortedBy { it.charOffset }
        if (given.isNotEmpty()) return given.map { Glyph(it.charOffset, it.bounds.left.toFloat(), it.bounds.right.toFloat(), it.bounds) }
        var from = 0
        return words.flatMap { w ->
            val at = line.text.indexOf(w.text, from)
            if (at < 0) return null
            from = at + w.text.length
            val each = w.bounds.width().toFloat() / w.text.length
            w.text.indices.map { Glyph(at + it, w.bounds.left + it * each, w.bounds.left + (it + 1) * each, w.bounds) }
        }
    }
}
