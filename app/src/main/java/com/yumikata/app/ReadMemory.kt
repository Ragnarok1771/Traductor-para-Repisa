package com.yumikata.app

import android.graphics.Rect
import android.os.SystemClock
import com.yumikata.app.diagnostics.LiveStats
import com.yumikata.app.filter.OcrFilter
import kotlin.math.max
import kotlin.math.min

/**
 * Las últimas pantallas leídas, para leer solo lo que no es igual en ninguna de ellas: nada si se vuelve a un menú
 * conocido, y solo la descripción si es lo único que cambió. Cada una guarda la pantalla sin nuestras cajas: lo que
 * tapan sigue siendo lo que se leyó antes de taparlo, y de que siga ahí se ocupa [PinholeCheck].
 *
 * Un texto que sale cortado por el borde de una zona no obliga a leer toda la pantalla: se lee otra vez solo ese renglón,
 * con la zona alargada por donde se cortó.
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

    /** Lo que tarda de verdad una lectura parcial frente a lo calculado, y una entera, en este aparato. */
    private var correction = 1.0
    private var fullMs = 0.0

    fun forget() = known.clear()

    /**
     * Lo que se lee en [screen]. [key]: lo que no se mira; con otras zonas excluidas lo leído antes no sirve. [covered]: lo que tapan nuestras cajas. [background]: los bloques que no paran, donde no
     * se busca texto nuevo. [held]: con la escena en marcha, los textos que se sabe que siguen ahí; entonces solo vale la última pantalla. [full]: por qué hay que leerlo todo, o nulo si no hace falta. [cause]: qué llevó a leer, si resulta que cambió casi todo. [readAreas] lee esas zonas, o todo si es nulo; recibe también los textos de alrededor.
     */
    suspend fun read(
        screen: Relief?, key: List<Rect>, covered: List<Rect>, background: BooleanArray, full: String?, held: BooleanArray? = null, cause: String = "pantalla nueva",
        readAreas: suspend (areas: List<Rect>?, around: List<String>) -> OverlayToolkit.OcrPipelineRead,
    ): OverlayToolkit.OcrPipelineRead {
        if (screen == null) return readAreas(null, emptyList()).also { LiveStats.fullRead("sin nada con que comparar") }
        // Lo que solo cambió de luz: se sigue comparando con lo que se leyó.
        val dimmed = ArrayList<Rect>()
        var why = full
        val last = known.lastOrNull()?.takeIf { it.key == key && it.screen.fits(screen) }
        var base: Known? = null
        var areas = emptyList<Rect>()
        if (full == null) {
            val mask = screen.mask(covered + key)
            // Bajo el aviso de inicio quedó algo sin leer.
            val near = (if (held != null) listOfNotNull(last) else known).filter { it.key == key && it.screen.fits(screen) && !it.read.underCard }
                .map { it to screen.differing(it.screen, mask) }.minByOrNull { (_, d) -> d.count { it } }
            if (near != null) {
                // Otra luz lo cambia todo un poco y no escribe nada: se lee lo que cambia de verdad, y el repaso del fondo lo mira todo.
                if (held == null && cause != LookGate.Why.PERIODIC.title && near.second.count { it } * 2 > screen.blocks) {
                    val real = screen.changed(near.first.screen, mask, Relief.LIGHT)
                    if (real.count { it } * 4 < screen.blocks) for (b in real.indices) if (near.second[b] && !real[b]) {
                        near.second[b] = false
                        dimmed += screen.rectOf(b)
                    }
                }
                // Con la escena en marcha no se vuelve a leer donde estaba lo que se fue con ella: basta con olvidarlo.
                val from = if (held == null) near.first else near.first.still(screen)
                areas = areas(from, screen, near.second, covered, background, held)
                if (worth(from, areas, screen)) base = from else why = cause
            } else why = if (known.isEmpty()) "primera pantalla" else "región o zonas distintas"
        }
        var fresh: OverlayToolkit.OcrPipelineRead? = null
        if (base != null && areas.isNotEmpty()) {
            val around = base.groups.filter { g -> areas.none { hits(it, g.bounds, screen) } }.map { it.text }
            val expected = cost(base, areas, screen) * fullMs
            val began = SystemClock.uptimeMillis()
            fresh = readAreas(areas, around)
            if (expected > 0 && part(areas, screen) >= 0.1f) {
                correction = (correction * 0.8 + (SystemClock.uptimeMillis() - began) / expected * 0.2).coerceIn(0.7, 1.4)
            }
            for (tries in 1..WIDENINGS) {
                val cut = cuts(fresh!!, areas, screen).map { widened(it, areas, screen, all = tries == WIDENINGS) }.ifEmpty { break }
                val wider = whole(cut.map { it ?: Rect(screen.crop) }, base, fresh, screen)
                // Alargar varios renglones puede acabar costando lo que la pantalla.
                if (part(areas + wider, screen) > 1f) break
                LiveStats.widened++
                val more = readAreas(wider, around)
                fresh = join(Known(screen, key, fresh, emptyList()), more, wider, screen)
                areas = areas + wider
            }
            if (cuts(fresh!!, areas, screen).isNotEmpty()) {
                base = null
                LiveStats.partialToFull++
                why = "un texto seguía cortado"
            } else LiveStats.partialRead()
        }
        val complete = when {
            base == null -> {
                val began = SystemClock.uptimeMillis()
                readAreas(null, emptyList()).also {
                    val ms = (SystemClock.uptimeMillis() - began).toDouble()
                    // La primera carga los modelos.
                    if (LiveStats.fullReads > 0) fullMs = if (fullMs == 0.0) ms else fullMs * 0.7 + ms * 0.3
                    LiveStats.fullRead(why.orEmpty())
                }
            }
            fresh == null -> { LiveStats.reusedReads++; base.read }
            else -> join(base, fresh, areas, screen)
        }
        LiveStats.surface(if (base == null) 1f else part(areas, screen))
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
            if (base != null) whole.patch(base.screen, dimmed.filter { r -> areas.none { Rect.intersects(it, r) } })
            if (areas.isEmpty()) known.removeAll { it.screen === base?.screen }
            known.addLast(Known(whole, key, complete.with(complete.groupsOutside(covered, screen) + hidden, last?.read?.result), blank))
            if (known.size > SCREENS) known.removeFirst()
        } else known.clear()
        return if (base == null || covered.isEmpty()) complete else complete.with(complete.groupsOutside(covered, screen))
    }

    /** Sin los textos que ya no están en [now]; si se lee ahí, se lee el sitio entero, que lo que se escribe en él puede ir por la mitad. */
    private fun Known.still(now: Relief): Known {
        fun OcrManager.OcrGroup.at() = Rect(bounds).apply { offset(now.crop.left, now.crop.top) }
        val (left, stay) = groups.partition { now.left(screen, it.at()) }
        return if (left.isEmpty()) this else Known(screen, key, read.with(stay), blank + left.map { it.at() })
    }

    /** Las zonas que leer para que [base] vuelva a ser lo que hay en la pantalla, en coordenadas de la captura. */
    private fun areas(base: Known, now: Relief, differs: BooleanArray, covered: List<Rect>, background: BooleanArray, held: BooleanArray?): List<Rect> {
        fun Rect.onScreen() = Rect(this).apply { offset(now.crop.left, now.crop.top) }
        val texts = base.groups.filter { !under(it.bounds, covered, now) }.map { it.bounds.onScreen() }
        val old = texts + base.kept.map { it.onScreen() }.filter { it.height() <= now.crop.height() / 4 } + base.blank
        // Mover la selección suele cambiar solo la tinta o el fondo de una opción: sigue diciendo lo mismo.
        val same = texts.filter { t -> now.recoloured(base.screen, t) }
        val known = if (same.isEmpty()) null else now.mask(covered + same)
        val dirty = differs.indices.filter { b ->
            differs[b] && held?.get(b) != true && (!background[b] || held == null && now.rectOf(b).let { r -> texts.any { Rect.intersects(it, r) } }) &&
                (known == null || now.rectOf(b).let { r -> same.none { Rect.intersects(it, r) } || texts.any { it !in same && Rect.intersects(it, r) } } || now.mayRead(b, known))
        }.map(now::rectOf)
        // Un texto que apenas se distingue del fondo no se puede dar por bueno comparando relieves.
        return grow((dirty + texts.filter { held == null && !now.vouches(it) }).map { Rect(it).apply { inset(-MARGIN, -MARGIN) } }, old, now)
    }

    /** [zones] alargadas hasta que ninguno de los textos [old] quede a medias, y juntas las que compensa. */
    private fun grow(zones: List<Rect>, old: List<Rect>, now: Relief): List<Rect> {
        var out = zones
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

    private fun part(areas: List<Rect>, screen: Relief) =
        areas.sumOf { it.width() * it.height() }.toFloat() / max(1, screen.crop.width() * screen.crop.height())

    /**
     * Lo que cuesta leer [areas] frente a leerlo todo, que vale 1: buscar el texto va con la superficie, y reconocerlo, con los
     * renglones que caen dentro.
     */
    private fun cost(base: Known, areas: List<Rect>, screen: Relief): Double {
        val lines = base.groups.sumOf { max(1, it.lines.size) }
        val inside = base.groups.filter { g -> areas.any { hits(it, g.bounds, screen) } }.sumOf { max(1, it.lines.size) }
        val share = if (lines == 0) 1.0 else inside.toDouble() / lines
        return part(areas, screen) * SEARCH_SHARE + share * (1 - SEARCH_SHARE)
    }

    /** Si compensa leer solo [areas]: ha de ahorrar algo que se note, contando lo que este aparato tarda de verdad. */
    private fun worth(base: Known, areas: List<Rect>, screen: Relief) =
        part(areas, screen).let { it <= ALWAYS || it <= MOST && cost(base, areas, screen) * correction <= WORTH }

    /** Los textos de [read] cortados por un borde interior de su zona. */
    private fun cuts(read: OverlayToolkit.OcrPipelineRead, areas: List<Rect>, screen: Relief): List<Rect> =
        read.result?.ocrResult?.groups.orEmpty().map { it.bounds }.filter { cut(it, areas, screen.crop) }

    /** El sitio de [bounds], alargado solo por donde su zona lo corta; [all]: hasta el borde de la pantalla. Nulo si cae fuera de todas. */
    private fun widened(bounds: Rect, areas: List<Rect>, screen: Relief, all: Boolean): Rect? {
        val b = Rect(bounds).apply { offset(screen.crop.left, screen.crop.top) }
        val crop = screen.crop
        val a = areas.filter { it.contains(b.centerX(), b.centerY()) }.maxByOrNull { it.width() * it.height() } ?: return null
        val out = Rect(b).apply { inset(-MARGIN, -MARGIN) }
        // Lo que falta de un renglón no se sabe: primero otro tanto, y si no, hasta el final.
        val long = if (all) max(crop.width(), crop.height()) else max(b.width(), b.height()).coerceIn(MIN_SIDE * 2, max(crop.width(), crop.height()) / 2)
        val short = if (all) long else min(b.width(), b.height()).coerceAtLeast(MIN_SIDE)
        val (across, down) = if (b.width() >= b.height()) long to short else short to long
        if (b.left <= a.left + EDGE) out.left -= across
        if (b.right >= a.right - EDGE) out.right += across
        if (b.top <= a.top + EDGE) out.top -= down
        if (b.bottom >= a.bottom - EDGE) out.bottom += down
        out.intersect(crop)
        return out
    }

    /** [zones] con los textos ya conocidos que tocan, enteros. */
    private fun whole(zones: List<Rect>, base: Known, fresh: OverlayToolkit.OcrPipelineRead, screen: Relief): List<Rect> = grow(
        zones, (base.groups + fresh.result?.ocrResult?.groups.orEmpty()).map { Rect(it.bounds).apply { offset(screen.crop.left, screen.crop.top) } }, screen,
    )

    /**
     * [group] en sus renglones si cada uno era antes un texto aparte: con la lista entera a la vista se supo que eran opciones, y
     * de dos sueltas que cambian de color a la vez no se puede saber.
     */
    private fun apart(group: OcrManager.OcrGroup, before: List<OcrManager.OcrGroup>): List<OcrManager.OcrGroup> {
        if (group.lines.size < 2 || group.angleDeg != 0f) return listOf(group)
        val was = group.lines.map { l -> before.indexOfFirst { it.lines.size <= 1 && it.bounds.contains(l.bounds.centerX(), l.bounds.centerY()) } }
        val separate = was.none { it < 0 } && was.toSet().size == was.size && was.indices.any { before[was[it]].text == group.lines[it].text }
        return if (separate) group.lines.map { OcrFilter.rebuild(group, listOf(it)) } else listOf(group)
    }

    /** [base] con lo leído ahora en [areas] en lugar de lo que había en ellas. */
    private fun join(base: Known, fresh: OverlayToolkit.OcrPipelineRead, areas: List<Rect>, screen: Relief): OverlayToolkit.OcrPipelineRead {
        val new = fresh.result ?: base.read.result ?: return fresh
        val groups = ArrayList(base.groups.filter { g -> areas.none { hits(it, g.bounds, screen) } })
        for (g in fresh.result?.ocrResult?.groups.orEmpty().flatMap { apart(it, base.groups) }) {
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
        // Si dos zonas se pisan vale la que lo tiene entero.
        val inside = areas.filter { it.contains(b.centerX(), b.centerY()) }
        return inside.none { !cut(b, it, crop) }
    }

    private fun cut(b: Rect, a: Rect, crop: Rect): Boolean {
        return b.left <= a.left + EDGE && a.left > crop.left || b.top <= a.top + EDGE && a.top > crop.top ||
            b.right >= a.right - EDGE && a.right < crop.right || b.bottom >= a.bottom - EDGE && a.bottom < crop.bottom
    }

    private companion object {
        const val SCREENS = 12
        /** Hasta esta parte de la pantalla siempre se lee solo lo que cambió, y por encima de esta otra, nunca. */
        const val ALWAYS = 0.5f
        const val MOST = 0.8f
        /** Una lectura parcial ha de costar como mucho esto de una entera. */
        const val WORTH = 0.85
        /** La parte de una lectura entera que se va en buscar dónde hay texto. Medida con los modelos reales. */
        const val SEARCH_SHARE = 0.55
        /** Veces que se alarga un renglón cortado antes de leerlo todo. */
        const val WIDENINGS = 2
        const val MARGIN = 24
        const val MIN_SIDE = 96
        const val EDGE = 2
    }
}
