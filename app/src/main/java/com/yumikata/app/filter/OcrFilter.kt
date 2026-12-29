package com.yumikata.app.filter

import android.graphics.Rect
import com.yumikata.app.OcrManager.ElementBox
import com.yumikata.app.OcrManager.LineBox
import com.yumikata.app.OcrManager.OcrGroup
import com.yumikata.app.OcrManager.OcrResult
import com.yumikata.app.Prefs
import com.yumikata.app.filter.TextFilter.Action
import com.yumikata.app.language.SourceLangId
import com.yumikata.app.model.TextSegments
import kotlin.math.abs

/** Aplica [TextFilter] al resultado del OCR antes de que nadie traduzca o
 *  dibuje: lo que se conserva no genera caja ni queda tapado por otra. */
object OcrFilter {

    private const val MAX_BAR_TILT = 6f
    private val WORD = Regex("\\S+")

    /** El motivo por el que [text] no se tradujo, para la captura comparativa. */
    fun why(text: String, prefs: Prefs): String {
        val own = TextFilter.parseGlossary(prefs.activeGlossary)
        fun isIn(terms: List<TextFilter.Term>) = terms.any { it.isName && it.source.equals(text.trim(), ignoreCase = true) }
        val letters = text.count { it.isLetter() }
        return when {
            isIn(own) -> "nombre del glosario"
            isIn(SessionNames.terms(own)) -> "nombre deducido de la pantalla"
            letters == 0 -> "solo cifras o signos"
            letters <= 2 -> "icono, control o resto de lectura"
            text.any { it.isDigit() } -> "dato del juego"
            prefs.targetLang == "es" && TextFilter.isProbablySpanish(text) -> "ya está en español"
            else -> "zona excluida, control o fuera de las regiones"
        }
    }

    /** Si el reconocedor leyó sin dudar, su media queda por encima. */
    private const val SURE = 0.98f

    /** [group] con la letra que se leyó mal en una etiqueta conocida ([GameTerms.repair]); un nombre del glosario no se toca. */
    internal fun repaired(group: OcrGroup, glossary: List<TextFilter.Term>): OcrGroup {
        val line = group.lines.singleOrNull()?.takeIf { it.confidence in 0f..SURE && it.text == group.text } ?: return group
        if (glossary.any { it.isIn(line.text) }) return group
        val text = GameTerms.repair(line.text) ?: return group
        val words = text.split(' ')
        val elements = if (line.elements.size == words.size) line.elements.mapIndexed { i, e -> e.copy(text = words[i]) } else emptyList()
        return group.copy(text = text, lines = listOf(line.copy(text = text, elements = elements, symbols = emptyList())))
    }

    fun apply(read: OcrResult, prefs: Prefs, around: List<String> = emptyList()): OcrResult? {
        if (!prefs.textFilterEnabled) return read
        val own = TextFilter.parseGlossary(prefs.activeGlossary)
        if (prefs.filterNames) SessionNames.learn("${prefs.gameProfile}/${prefs.sourceLangId}", read.groups)
        val glossary = if (prefs.filterNames) own + SessionNames.terms(own) else own
        val groups = if (prefs.sourceLangId == SourceLangId.EN) read.groups.map { repaired(it, glossary) } else read.groups
        val result = if (groups == read.groups) read else read.copy(
            fullText = groups.joinToString(" ") { it.text }.trim(), segments = TextSegments.ofGroupTexts(groups.map { it.text }), groups = groups,
        )
        val rules = TextFilter.Rules(
            prefs.filterNumbers, prefs.filterTimes, prefs.filterSpanish, english = prefs.sourceLangId == SourceLangId.EN,
        )
        val target = prefs.targetLang
        GameTerms.look("${prefs.gameProfile}/${prefs.sourceLangId}", (around + result.groups.flatMap { g -> g.lines.map { it.text } + g.text }).distinct())
        // En los demás idiomas esas mismas letras pueden ser palabras de otro sentido.
        val ghosts = prefs.sourceLangId == SourceLangId.EN || prefs.sourceLangId == SourceLangId.JA
        // El mismo renglón se consulta varias veces, solo y dentro de su grupo.
        val decided = HashMap<String, Action>()
        return apply(result, { text -> glossary.any { it.isName && it.source.equals(text.trim(), ignoreCase = true) } }, ghosts) {
            decided.getOrPut(it) {
                val action = TextFilter.decide(it, glossary, rules, target).action
                if (action == Action.TRANSLATE && TextFilter.direct(it, glossary, target) != null) Action.REPLACE else action
            }
        }
    }

    internal fun apply(result: OcrResult, isName: (String) -> Boolean = { false }, ghosts: Boolean = false, decide: (String) -> Action): OcrResult? {
        val kept = ArrayList<Rect>()
        val groups = result.groups.filterNot { g -> (ghosts && isGhost(g, decide)).also { if (it) kept += g.bounds } }
            .flatMap { split(it, kept, isName, decide) }
        if (kept.isEmpty() && groups == result.groups) return result
        if (groups.isEmpty()) return null
        val indexed = groups.mapIndexed { i, g -> g.copy(lines = g.lines.map { it.copy(groupIndex = i) }) }
        return result.copy(
            fullText = indexed.joinToString(" ") { it.text }.trim(),
            segments = TextSegments.ofGroupTexts(indexed.map { it.text }),
            groups = indexed,
            keptBounds = result.keptBounds + kept,
        )
    }

    private fun split(
        group: OcrGroup, kept: MutableList<Rect>, isName: (String) -> Boolean, decide: (String) -> Action,
    ): List<OcrGroup> {
        if (group.lines.isEmpty()) return if (keep(group, kept, decide)) emptyList() else listOf(group)
        // Una barra puede verse un poco inclinada; un rótulo inclinado de verdad no se parte.
        val bars = if (abs(group.angleDeg) > MAX_BAR_TILT) emptyList() else group.lines.map { ControlBar.split(it, partsOf(it)) }
        if (bars.any { it != null } && bars.count { it != null } * 2 >= bars.size) {
            return group.lines.flatMapIndexed { i, line ->
                val (labels, controls) = bars[i] ?: (listOf(line) to emptyList())
                kept += controls
                labels.flatMap { label ->
                    val one = rebuild(group, listOf(label)).copy(angleDeg = 0f, orientedWidth = 0f, orientedHeight = 0f)
                    // Ya es una sola acción: partirla otra vez no lleva a nada.
                    if (keep(one, kept, decide)) emptyList() else listOf(one)
                }
            }
        }
        if (group.angleDeg != 0f) return if (keep(group, kept, decide)) emptyList() else listOf(group)
        val whole = group.lines.size > 1 && isLabel(group.lines) && group.lines.any { decide(it.text) == Action.TRANSLATE }
        if (whole || group.lines.size > 1 && isLabel(group.lines) && decide(group.text) == Action.REPLACE &&
            // «Sword / Shield» son dos opciones aunque juntas parezcan un nombre; «Gathering / Tools», no.
            (GameTerms.isFixed(group.text) || group.lines.any { decide(it.text) != Action.REPLACE })
        ) return listOf(group)
        val lines = group.lines.map { trimIcons(it, isName, decide) }
        // Tampoco el icono que se ha quitado del renglón puede acabar bajo una caja.
        lines.zip(group.lines) { now, was ->
            if (now.bounds.left > was.bounds.left) kept += Rect(was.bounds).apply { right = now.bounds.left }
            if (now.bounds.right < was.bounds.right) kept += Rect(was.bounds).apply { left = now.bounds.right }
        }
        val actions = lines.map { decide(it.text) }
        // En un párrafo, un renglón que solo trae una cifra es parte de la frase.
        val paragraph = lines.indices.any { actions[it] == Action.TRANSLATE && wordCount(lines[it].text) >= 4 }
        if (lines == group.lines && (paragraph || actions.all { it == Action.TRANSLATE })) return listOf(group)
        val out = ArrayList<OcrGroup>()
        var run = ArrayList<LineBox>()
        fun flush() {
            if (run.isNotEmpty()) out += rebuild(group, run)
            run = ArrayList()
        }
        lines.forEachIndexed { i, line ->
            when {
                paragraph || actions[i] == Action.TRANSLATE -> run += line
                actions[i] == Action.KEEP -> { flush(); kept += line.bounds }
                // Etiquetas del glosario apiladas: cada una es su propia caja.
                else -> { flush(); run += line; flush() }
            }
        }
        flush()
        return out
    }

    /** Una o dos letras solas en su sitio; el glosario de la persona manda. */
    private fun isGhost(group: OcrGroup, decide: (String) -> Action): Boolean {
        val line = group.lines.singleOrNull() ?: return false
        return TextFilter.isGhost(group.text, line.confidence, line.bounds.height().toFloat() / line.bounds.width().coerceAtLeast(1)) &&
            (decide(group.text) != Action.REPLACE || GameTerms.find(group.text) != null)
    }

    /** Si [group] se queda como está en el juego. */
    private fun keep(group: OcrGroup, kept: MutableList<Rect>, decide: (String) -> Action): Boolean =
        (decide(group.text) == Action.KEEP).also { if (it) kept += group.bounds }

    /** Dos o tres renglones cortos, juntos y centrados entre sí: una sola etiqueta que no cabía a lo ancho. */
    private fun isLabel(lines: List<LineBox>): Boolean {
        val h = lines.maxOf { it.bounds.height() }
        return lines.size <= 3 && lines.none { l -> l.text.any(Char::isDigit) } && lines.zipWithNext().all { (a, b) ->
            abs(a.bounds.centerX() - b.bounds.centerX()) <= 0.4f * h &&
                b.bounds.top - a.bounds.bottom <= (if (abs(a.bounds.width() - b.bounds.width()) >= 0.25f * h) 0.6f else 0.3f) * h
        }
    }

    private fun wordCount(text: String): Int {
        val spaced = text.split(' ').count { w -> w.any { it.isLetter() } }
        return if (spaced > 1) spaced else text.count { it.code >= 0x3040 } / 3
    }

    internal fun rebuild(group: OcrGroup, lines: List<LineBox>): OcrGroup {
        val glue = if (lines.any { l -> l.text.any { it.code in 0x3040..0x9fff } }) "" else " "
        val text = StringBuilder()
        val placed = lines.map { line ->
            if (text.isNotEmpty()) text.append(glue)
            line.copy(textStart = text.length).also { text.append(it.text) }
        }
        val bounds = Rect(lines.first().bounds).also { r -> lines.forEach { r.union(it.bounds) } }
        return group.copy(text = text.toString(), bounds = bounds, lines = placed, drawBounds = bounds)
    }

    /** Quita del renglón los símbolos sueltos de los extremos: iconos que el OCR
     *  lee como «×», «▲»… o como una letra. Lo quitado no se borra del juego: solo
     *  queda fuera de la caja, así que un botón «A» o «X» de verdad sigue a la vista. */
    private fun trimIcons(line: LineBox, isName: (String) -> Boolean, decide: (String) -> Action): LineBox {
        val parts = partsOf(line)
        if (parts.size < 2 || line.angleDeg != 0f) return line
        fun icon(text: String) = text in "」』）)]" || text.length <= 2 && text.none { it.isLetterOrDigit() || it in "\"'«»「」『』()[]¿?¡!.,…:-–—+%/$" }
        fun letter(text: String) = text.length == 1 && text[0].isLetter() && text[0].code < 0x3000
        fun known(words: List<ElementBox>) = words.joinToString(" ") { it.text }.let { isName(it) || decide(it) == Action.REPLACE }
        var from = 0
        var to = parts.size
        while (from < to - 1 && icon(parts[from].text)) from++
        while (to > from + 1 && icon(parts[to - 1].text)) to--
        if (to - from > 1 && letter(parts[from].text)) {
            val rest = parts.subList(from + 1, to)
            if (known(rest) || looksDrawn(parts[from], rest, rest.first().bounds.left - parts[from].bounds.right)) from++
        }
        if (to - from > 1 && letter(parts[to - 1].text)) {
            val rest = parts.subList(from, to - 1)
            if (known(rest) || looksDrawn(parts[to - 1], rest, parts[to - 1].bounds.left - rest.last().bounds.right)) to--
        }
        if (from == 0 && to == parts.size) return line
        return cut(line, parts, from, to) ?: line
    }

    /** El trozo de [line] que va de la palabra [from] a la anterior a [to]. */
    internal fun cut(line: LineBox, parts: List<ElementBox>, from: Int, to: Int): LineBox? {
        val used = parts.subList(from, to)
        val bounds = Rect(used.first().bounds).also { r -> used.forEach { r.union(it.bounds) } }
        // Las letras se sitúan a ojo dentro del renglón: en sus extremos manda la caja leída.
        if (from == 0) bounds.left = line.bounds.left
        if (to == parts.size) bounds.right = line.bounds.right
        // La posición de cada palabra, en orden: la letra quitada puede repetirse dentro del nombre.
        var at = 0
        val starts = parts.map { p -> line.text.indexOf(p.text, at).also { if (it >= 0) at = it + p.text.length } }
        if (starts.any { it < 0 }) return null
        val start = starts[from]
        val end = starts[to - 1] + used.last().text.length
        return line.copy(
            text = line.text.substring(start, end),
            bounds = bounds,
            elements = if (line.elements.isEmpty()) emptyList() else used,
            symbols = line.symbols.filter { it.charOffset in start until end }.map { it.copy(charOffset = it.charOffset - start) },
        )
    }

    /** Una letra suelta que es un dibujo: separada del texto más que una palabra
     *  de otra, o claramente más alta o más baja que las letras que acompaña. */
    private fun looksDrawn(letter: ElementBox, rest: List<ElementBox>, gap: Int): Boolean {
        val height = rest.maxOf { it.bounds.height() }.toFloat()
        val ratio = letter.bounds.height() / height
        return height > 0 && rest.size <= 3 && (gap > 0.9f * height || ratio > 1.35f || ratio < 0.5f)
    }

    private fun partsOf(line: LineBox) = line.elements.ifEmpty { wordsOf(line) }

    /** Las palabras del renglón a partir de sus letras, para los motores que no las dan. */
    private fun wordsOf(line: LineBox): List<ElementBox> =
        WORD.findAll(line.text).toList().map { word ->
            val chars = line.symbols.filter { it.charOffset in word.range }
            if (chars.isEmpty()) return emptyList()
            ElementBox(word.value, Rect(chars.first().bounds).also { r -> chars.forEach { r.union(it.bounds) } })
        }
}
