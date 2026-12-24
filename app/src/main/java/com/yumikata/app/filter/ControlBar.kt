package com.yumikata.app.filter

import android.graphics.Rect
import com.yumikata.app.OcrManager.ElementBox
import com.yumikata.app.OcrManager.LineBox

/**
 * Una barra de controles («Ⓑ Back Ⓐ Confirm», «L1 Previous») que el OCR lee como un solo renglón:
 * los botones se quedan como están en el juego y cada acción se traduce por separado.
 */
internal object ControlBar {

    private const val SYMBOLS = "+−@©®●○◯◎△□▲■×✕☐"
    private val CONTROL = Regex("[A-ZⒶ-Ⓩ$SYMBOLS-]|Z?[LR][1-3]?|[LR][BTS]|Esc|Tab|Ctrl|LMB|RMB")
    private val GLUED = Regex("^(?:[Ⓐ-Ⓩ$SYMBOLS-]|\\p{Lu}(?=\\p{Lu}\\p{Ll}))(?=\\p{Lu}\\p{Ll})|(?<=\\p{Ll}{2})(?=\\p{Lu}\\p{Ll})")
    private val WORDS = setOf("A", "I", "O")

    /** Las acciones y el sitio de los botones, o nulo si [line] no es una barra de controles. */
    fun split(line: LineBox, words: List<ElementBox>): Pair<List<LineBox>, List<Rect>>? {
        if (line.angleDeg != 0f || words.isEmpty() || line.text.last() in ".,;!?…") return null
        val parts = words.flatMap(::unglue)
        val controls = parts.indices.filter { CONTROL.matches(parts[it].text) }
        val runs = ArrayList<IntRange>()
        var from = 0
        for (at in controls + parts.size) {
            if (at > from) runs += from until at
            from = at + 1
        }
        // Lo pegado («SelectManual») separa dos acciones solo si ya se ve que es una barra.
        val actions = if (controls.size < 2) runs else runs.flatMap { run ->
            val cuts = run.filter { it > run.first && parts[it].text === parts[it].text.trim() && parts[it] !in words && parts[it - 1] !in words }
            (listOf(run.first) + cuts).zip(cuts + (run.last + 1)) { a, b -> a until b }
        }
        val named = actions.isNotEmpty() && actions.all { r ->
            r.count() <= 3 && parts[r.first].text.first().isUpperCase() && r.any { parts[it].text.length > 1 }
        }
        val bar = when (controls.size) {
            0 -> false
            1 -> controls[0] == 0 && (parts[0].text !in WORDS || isApart(line, parts))
            else -> controls.any { parts[it].text !in WORDS } || isApart(line, parts)
        }
        if (!named || !bar) return null
        val labels = actions.map { OcrFilter.cut(line, parts, it.first, it.last + 1) ?: return null }
        return labels to controls.map { parts[it].bounds }
    }

    /** «+Memo», «AConfirm» o «SelectManual» son dos piezas pegadas. */
    private fun unglue(word: ElementBox): List<ElementBox> {
        val at = GLUED.find(word.text)?.let { if (it.range.isEmpty()) it.range.first else it.range.last + 1 } ?: return listOf(word)
        if (at <= 0 || at >= word.text.length) return listOf(word)
        val x = word.bounds.left + word.bounds.width() * at / word.text.length
        return listOf(
            ElementBox(word.text.substring(0, at), Rect(word.bounds).apply { right = x }),
            ElementBox(word.text.substring(at), Rect(word.bounds).apply { left = x }),
        )
    }

    /** La primera pieza está más lejos de la siguiente que una palabra de otra. */
    private fun isApart(line: LineBox, parts: List<ElementBox>): Boolean {
        val centers = line.symbols.filter { it.text.isNotBlank() }.sortedBy { it.charOffset }.map { it.bounds.exactCenterX() }
        val first = parts[0].text.length
        if (centers.size < first + 3) return false
        val steps = centers.drop(first).zipWithNext { a, b -> b - a }.sorted()
        return centers[first] - centers[first - 1] > 2.6f * steps[steps.size / 2]
    }
}
