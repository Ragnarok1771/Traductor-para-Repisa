package com.yumikata.app

import android.graphics.Rect
import com.yumikata.app.model.TextSegments

/** Geometría de varias regiones activas a la vez. */
internal object Zones {

    /** La superficie mínima que contiene todas las regiones; nulo si no hay ninguna. */
    fun union(zones: List<RegionEntry>): RegionEntry? = when (zones.size) {
        0 -> null
        1 -> zones[0]
        else -> RegionEntry(
            "${zones.size} regiones", zones.minOf { it.top }, zones.maxOf { it.bottom },
            zones.minOf { it.left }, zones.maxOf { it.right },
        )
    }

    /** Lo que queda de [within] fuera de todas las [zones], en rectángulos que no se pisan. */
    fun outside(zones: List<Rect>, within: Rect): List<Rect> {
        if (zones.isEmpty()) return emptyList()
        val xs = (zones.flatMap { listOf(it.left, it.right) } + within.left + within.right)
            .map { it.coerceIn(within.left, within.right) }.distinct().sorted()
        val ys = (zones.flatMap { listOf(it.top, it.bottom) } + within.top + within.bottom)
            .map { it.coerceIn(within.top, within.bottom) }.distinct().sorted()
        val out = ArrayList<Rect>()
        for ((top, bottom) in ys.zipWithNext()) {
            var open: Rect? = null
            for ((left, right) in xs.zipWithNext()) {
                val cell = Rect(left, top, right, bottom)
                if (zones.any { it.contains(cell) }) open = null
                else open = open?.apply { this.right = right } ?: cell.also(out::add)
            }
        }
        return out
    }

    /**
     * Cómo leer las regiones: cada resultado es una lectura. Se juntan las que se
     * pisan (un texto no puede leerse dos veces) y las que, recortadas juntas, casi
     * no añaden superficie vacía; las demás van aparte, porque leer el hueco que
     * las separa cuesta más que otra pasada pequeña.
     */
    // shortcut: el coste se estima solo por superficie, medirlo por motor si el diagnóstico de la consola lo contradice.
    fun reads(zones: List<Rect>): List<Rect> {
        val out = zones.map { Rect(it) }.toMutableList()
        var merged = true
        while (merged) {
            merged = false
            search@ for (i in out.indices) for (j in i + 1 until out.size) {
                val both = Rect(out[i]).apply { union(out[j]) }
                if (Rect.intersects(out[i], out[j]) || area(both) <= MAX_WASTE * (area(out[i]) + area(out[j]))) {
                    out.removeAt(j)
                    out[i] = both
                    merged = true
                    break@search
                }
            }
        }
        return out.sortedWith(compareBy({ it.top }, { it.left }))
    }

    private fun area(r: Rect) = r.width().toLong() * r.height()

    /** Junta las lecturas parciales en una, en las coordenadas del recorte común. */
    fun merge(parts: List<Pair<Rect, OcrManager.OcrResult>>): OcrManager.OcrResult? {
        if (parts.isEmpty()) return null
        fun Rect.at(origin: Rect) = Rect(this).apply { offset(origin.left, origin.top) }
        val groups = parts.flatMap { (at, part) ->
            part.groups.map { g ->
                g.copy(
                    bounds = g.bounds.at(at),
                    drawBounds = g.drawBounds.at(at),
                    lines = g.lines.map { l ->
                        l.copy(
                            bounds = l.bounds.at(at),
                            elements = l.elements.map { it.copy(bounds = it.bounds.at(at)) },
                            symbols = l.symbols.map { it.copy(bounds = it.bounds.at(at)) },
                        )
                    },
                )
            }
        }
        return parts[0].second.regrouped(groups).copy(
            mangaOcrUsed = parts.any { it.second.mangaOcrUsed },
            keptBounds = parts.flatMap { (at, part) -> part.keptBounds.map { it.at(at) } },
        )
    }

    /** El mismo resultado con [groups] en lugar de los suyos. */
    fun OcrManager.OcrResult.regrouped(groups: List<OcrManager.OcrGroup>): OcrManager.OcrResult = copy(
        fullText = groups.joinToString(" ") { it.text }.trim(),
        segments = TextSegments.ofGroupTexts(groups.map { it.text }),
        groups = groups.mapIndexed { gi, g -> g.copy(lines = g.lines.map { it.copy(groupIndex = gi) }) },
    )

    private const val MAX_WASTE = 1.5
}
