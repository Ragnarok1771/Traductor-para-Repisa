package com.yumikata.app

import android.graphics.Rect
import com.yumikata.app.diagnostics.LiveStats
import kotlin.math.max
import kotlin.math.min

/**
 * Las últimas pantallas leídas, para leer solo lo que no es igual en ninguna de ellas: nada si se vuelve a un menú
 * conocido, y solo la descripción si es lo único que cambió. Cada una guarda la pantalla sin nuestras cajas: lo que
 * tapan sigue siendo lo que se leyó antes de taparlo, y de que siga ahí se ocupa [PinholeCheck].
 *
 * Los ajustes que cambian lo que se lee obligan a [forget].
 */
internal class ReadMemory {

    private class Known(
        val screen: Relief, val key: Any, val read: OverlayToolkit.OcrPipelineRead,
        /** Zonas que cambiaron y en las que no se reconoció nada: puede ser medio renglón, y se leen con lo que lo complete. */
        val blank: List<Rect>,
    ) {
        val groups get() = read.result?.ocrResult?.groups.orEmpty()
        val kept get() = read.result?.ocrResult?.keptBounds.orEmpty()
    }

    private val known = ArrayDeque<Known>()

    fun forget() = known.clear()

    /**
     * Lo que se lee en [screen]. [key]: lo que no se mira; con otras zonas excluidas lo leído antes no sirve. [covered]: lo que tapan nuestras cajas. [background]: los bloques que no paran, donde no
     * se busca texto nuevo. [readAreas] lee esas zonas, o todo si es nulo; recibe también los textos de alrededor.
     */
    suspend fun read(
        screen: Relief?, key: List<Rect>, covered: List<Rect>, background: BooleanArray, full: Boolean,
        readAreas: suspend (areas: List<Rect>?, around: List<String>) -> OverlayToolkit.OcrPipelineRead,
    ): OverlayToolkit.OcrPipelineRead {
        if (screen == null) return readAreas(null, emptyList())
        val last = known.lastOrNull()?.takeIf { it.key == key && it.screen.fits(screen) }
        var base: Known? = null
        var areas = emptyList<Rect>()
        if (!full) {
            val mask = screen.mask(covered + key)
            // Bajo el aviso de inicio quedó algo sin leer.
            val near = known.filter { it.key == key && it.screen.fits(screen) && !it.read.underCard }
                .map { it to screen.differing(it.screen, mask) }.minByOrNull { (_, d) -> d.count { it } }
            if (near != null) {
                areas = areas(near.first, screen, near.second, covered, background)
                if (areas.sumOf { it.width() * it.height() } <= screen.crop.width() * screen.crop.height() * MOST) base = near.first
            }
        }
        var fresh: OverlayToolkit.OcrPipelineRead? = null
        if (base != null && areas.isNotEmpty()) {
            val around = base.groups.filter { g -> areas.none { hits(it, g.bounds, screen) } }.map { it.text }
            fresh = readAreas(areas, around)
            // Un texto pegado a un borde interior de la zona está cortado: la referencia no valía.
            if (fresh.result?.ocrResult?.groups.orEmpty().any { cut(it.bounds, areas, screen.crop) }) base = null
            else LiveStats.partialReads++
        }
        val complete = when {
            base == null -> readAreas(null, emptyList())
            fresh == null -> { LiveStats.reusedReads++; base.read }
            else -> join(base, fresh, areas, screen)
        }
        LiveStats.surface(if (base == null) 1f else areas.sumOf { it.width() * it.height() }.toFloat() / max(1, screen.crop.width() * screen.crop.height()))
        // Lo tapado no se ha visto: se arrastra de la última pantalla, que es la que se tapó.
        val hidden = if (covered.isEmpty()) emptyList() else last?.groups.orEmpty().filter { under(it.bounds, covered, screen) }
        if (covered.isEmpty() || last != null && hidden.isNotEmpty()) {
            val whole = screen.copy()
            if (last != null) whole.patch(last.screen, covered)
            if (base != null) whole.patch(base.screen, background.indices.filter { background[it] }.map(screen::rectOf)
                .filter { r -> areas.none { Rect.intersects(it, r) } })
            val found = fresh?.result?.ocrResult?.groups.orEmpty()
            val blank = if (base == null) emptyList() else base.blank.filter { b -> areas.none { Rect.intersects(it, b) } } +
                areas.filter { a -> found.none { hits(a, it.bounds, screen) } }.map { Rect(it).apply { inset(MARGIN, MARGIN) } }
            if (areas.isEmpty()) known.remove(base)
            known.addLast(Known(whole, key, complete.with(complete.groupsOutside(covered, screen) + hidden, last?.read?.result), blank))
            if (known.size > SCREENS) known.removeFirst()
        } else known.clear()
        return if (base == null || covered.isEmpty()) complete else complete.with(complete.groupsOutside(covered, screen))
    }

    /** Las zonas que leer para que [base] vuelva a ser lo que hay en la pantalla, en coordenadas de la captura. */
    private fun areas(base: Known, now: Relief, differs: BooleanArray, covered: List<Rect>, background: BooleanArray): List<Rect> {
        fun Rect.onScreen() = Rect(this).apply { offset(now.crop.left, now.crop.top) }
        val texts = base.groups.filter { !under(it.bounds, covered, now) }.map { it.bounds.onScreen() }
        val old = texts + base.kept.map { it.onScreen() }.filter { it.height() <= now.crop.height() / 4 } + base.blank
        val dirty = differs.indices.filter { b ->
            differs[b] && (!background[b] || now.rectOf(b).let { r -> texts.any { Rect.intersects(it, r) } })
        }.map(now::rectOf)
        // Un texto que apenas se distingue del fondo no se puede dar por bueno comparando relieves.
        var out = (dirty + texts.filter { !now.vouches(it) }).map { Rect(it).apply { inset(-MARGIN, -MARGIN) } }
        while (true) {
            val before = out
            out = Zones.reads(out.map { a ->
                Rect(a).also { r ->
                    for (t in old) {
                        // Media línea de aire: un renglón nuevo justo debajo es del mismo párrafo.
                        val near = Rect(t).apply { inset(-MARGIN, -min(MARGIN * 2, t.height() / 2)) }
                        if (Rect.intersects(near, r)) r.union(near)
                    }
                    r.intersect(now.crop)
                }
            })
            if (out == before) break
        }
        return out.map { r ->
            Rect(r).apply {
                if (width() < MIN_SIDE) { left = max(now.crop.left, centerX() - MIN_SIDE / 2); right = min(now.crop.right, left + MIN_SIDE) }
                if (height() < MIN_SIDE) { top = max(now.crop.top, centerY() - MIN_SIDE / 2); bottom = min(now.crop.bottom, top + MIN_SIDE) }
            }
        }
    }

    /** [base] con lo leído ahora en [areas] en lugar de lo que había en ellas. */
    private fun join(base: Known, fresh: OverlayToolkit.OcrPipelineRead, areas: List<Rect>, screen: Relief): OverlayToolkit.OcrPipelineRead {
        val new = fresh.result ?: base.read.result ?: return fresh
        val groups = ArrayList(base.groups.filter { g -> areas.none { hits(it, g.bounds, screen) } })
        for (g in fresh.result?.ocrResult?.groups.orEmpty()) {
            val at = groups.indexOfFirst { it.bounds.top >= g.bounds.centerY() }
            groups.add(if (at < 0) groups.size else at, g)
        }
        val kept = base.kept.filter { k -> areas.none { hits(it, k, screen) } } + fresh.result?.ocrResult?.keptBounds.orEmpty()
        return fresh.copy(result = new.copy(ocrResult = new.ocrResult.copy(keptBounds = kept)), attribution = fresh.attribution ?: base.read.attribution)
            .with(groups)
    }

    private fun OverlayToolkit.OcrPipelineRead.groupsOutside(covered: List<Rect>, screen: Relief) =
        result?.ocrResult?.groups.orEmpty().filter { !under(it.bounds, covered, screen) }

    /** La misma lectura con otros grupos; sin ninguno, sin texto. */
    private fun OverlayToolkit.OcrPipelineRead.with(
        groups: List<OcrManager.OcrGroup>, empty: OverlayToolkit.OcrPipelineResult? = null,
    ): OverlayToolkit.OcrPipelineRead {
        val r = result ?: empty ?: return this
        if (r === result && groups == r.ocrResult.groups) return this
        return copy(result = if (groups.isEmpty()) null else r.copy(ocrResult = with(Zones) { r.ocrResult.regrouped(groups) }))
    }

    private fun hits(area: Rect, bounds: Rect, screen: Relief) =
        Rect.intersects(area, Rect(bounds).apply { offset(screen.crop.left, screen.crop.top) })

    private fun under(bounds: Rect, covered: List<Rect>, screen: Relief) =
        covered.any { it.contains(bounds.centerX() + screen.crop.left, bounds.centerY() + screen.crop.top) }

    /** Si [bounds], leído en una de [areas], toca un borde de ella que no es el de la pantalla. */
    private fun cut(bounds: Rect, areas: List<Rect>, crop: Rect): Boolean {
        val b = Rect(bounds).apply { offset(crop.left, crop.top) }
        val a = areas.firstOrNull { it.contains(b.centerX(), b.centerY()) } ?: return true
        return b.left <= a.left + EDGE && a.left > crop.left || b.top <= a.top + EDGE && a.top > crop.top ||
            b.right >= a.right - EDGE && a.right < crop.right || b.bottom >= a.bottom - EDGE && a.bottom < crop.bottom
    }

    private companion object {
        const val SCREENS = 12
        /** Por encima de esta parte de la pantalla sale mejor leerla entera. */
        const val MOST = 0.55
        const val MARGIN = 24
        const val MIN_SIDE = 96
        const val EDGE = 2
    }
}
