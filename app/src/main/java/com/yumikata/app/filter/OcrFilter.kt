package com.yumikata.app.filter

import android.graphics.Rect
import com.yumikata.app.OcrManager.LineBox
import com.yumikata.app.OcrManager.OcrGroup
import com.yumikata.app.OcrManager.OcrResult
import com.yumikata.app.Prefs
import com.yumikata.app.filter.TextFilter.Action
import com.yumikata.app.model.TextSegments

/** Aplica [TextFilter] al resultado del OCR antes de que nadie traduzca o
 *  dibuje: lo que se conserva no genera caja ni queda tapado por otra. */
object OcrFilter {

    fun apply(result: OcrResult, prefs: Prefs): OcrResult? {
        if (!prefs.textFilterEnabled) return result
        val glossary = TextFilter.parseGlossary(prefs.activeGlossary)
        val rules = TextFilter.Rules(prefs.filterNumbers, prefs.filterTimes, prefs.filterSpanish)
        val target = prefs.targetLang
        return apply(result) { TextFilter.decide(it, glossary, rules, target).action }
    }

    internal fun apply(result: OcrResult, decide: (String) -> Action): OcrResult? {
        val kept = ArrayList<Rect>()
        val groups = result.groups.flatMap { split(it, kept, decide) }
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

    private fun split(group: OcrGroup, kept: MutableList<Rect>, decide: (String) -> Action): List<OcrGroup> {
        if (group.lines.isEmpty() || group.angleDeg != 0f) {
            if (decide(group.text) != Action.KEEP) return listOf(group)
            kept += group.bounds
            return emptyList()
        }
        val lines = group.lines.map { trimIcons(it, decide) }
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

    private fun wordCount(text: String): Int {
        val spaced = text.split(' ').count { w -> w.any { it.isLetter() } }
        return if (spaced > 1) spaced else text.count { it.code >= 0x3040 } / 3
    }

    private fun rebuild(group: OcrGroup, lines: List<LineBox>): OcrGroup {
        val glue = if (lines.any { l -> l.text.any { it.code in 0x3040..0x9fff } }) "" else " "
        val text = StringBuilder()
        val placed = lines.map { line ->
            if (text.isNotEmpty()) text.append(glue)
            line.copy(textStart = text.length).also { text.append(it.text) }
        }
        val bounds = Rect(lines.first().bounds).also { r -> lines.forEach { r.union(it.bounds) } }
        return group.copy(text = text.toString(), bounds = bounds, lines = placed, drawBounds = bounds)
    }

    /** Quita del renglón los símbolos sueltos de los extremos (iconos que el OCR
     *  lee como «×», «▲»… o como una letra junto a una etiqueta conocida). */
    private fun trimIcons(line: LineBox, decide: (String) -> Action): LineBox {
        val parts = line.elements
        if (parts.size < 2 || line.angleDeg != 0f) return line
        fun icon(text: String) = text.length <= 2 && text.none { it.isLetterOrDigit() || it in "\"'«»「」『』()[]¿?¡!.,…:-–—+%/$" }
        var from = 0
        var to = parts.size
        while (from < to - 1 && icon(parts[from].text)) from++
        while (to > from + 1 && icon(parts[to - 1].text)) to--
        if (from == 0 && parts[0].text.length == 1 && parts[0].text[0].isLetter() &&
            decide(parts.drop(1).joinToString(" ") { it.text }) == Action.REPLACE
        ) from = 1
        if (from == 0 && to == parts.size) return line
        val used = parts.subList(from, to)
        val bounds = Rect(used.first().bounds).also { r -> used.forEach { r.union(it.bounds) } }
        val start = line.text.indexOf(used.first().text)
        val end = line.text.lastIndexOf(used.last().text) + used.last().text.length
        if (start < 0 || end <= start) return line
        return line.copy(
            text = line.text.substring(start, end),
            bounds = bounds,
            elements = used,
            symbols = line.symbols.filter { it.charOffset in start until end }.map { it.copy(charOffset = it.charOffset - start) },
        )
    }
}
