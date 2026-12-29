package com.yumikata.app

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.children
import androidx.test.core.app.ApplicationProvider
import com.yumikata.app.diagnostics.LiveStats
import com.yumikata.app.language.SourceLangId
import com.yumikata.app.testutil.LiveGame
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

/**
 * Pantallas que cambian, vistas como quien juega: qué traducciones salen fuera de sitio, cuáles son de una pantalla que
 * ya no está, cuándo queda la definitiva y cuántas lecturas cuesta. El reloj es simulado (lectura de 400 ms y traducción
 * de 60): sirve para comparar versiones con las mismas entradas, no dice lo que tarda una consola.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-mdpi")
class TransitionTest(private val name: String, clean: Boolean) {

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun streams() = listOf(arrayOf<Any>("pantalla entera", false), arrayOf<Any>("una aplicacion", true))
    }

    private val game = LiveGame(ApplicationProvider.getApplicationContext(), clean)

    @After fun stop() = game.close()

    // ── El juego ─────────────────────────────────────────────────────────

    private var made = 0
    private val syllables = listOf("ka", "ro", "mi", "ten", "lu", "sor", "ve", "dra", "pin", "gol", "ush", "bel")

    private fun name(seed: Int) = java.util.Random(seed * 7919L).let { r -> List(3) { List(2) { syllables[r.nextInt(12)] }.joinToString("") }.joinToString(" ") }

    private fun color(n: Int) = Color.rgb(255 - n % 40, 120 + n * 37 % 130, 40 + n * 53 % 200)

    /** Un menú de [n] filas que se queda en x = 120. */
    private fun menu(n: Int = 6, left: Int = 120, top: Int = 70): List<LiveGame.Word> = List(n) { i ->
        val id = ++made
        LiveGame.Word(name(id), Rect(left, top + i * 60, left + 200 + id * 23 % 90, top + 26 + i * 60), color(id))
    }

    private fun swap(old: List<LiveGame.Word>, new: List<LiveGame.Word>) {
        game.words -= old.toSet()
        game.words += new
    }

    // ── Lo que se ve ─────────────────────────────────────────────────────

    private class Outcome(val stale: Int, val misplaced: Int, val jumps: Int, val doneMs: Int, val reads: Int) {
        override fun toString() = "de otra pantalla $stale ms · fuera de sitio $misplaced ms · saltos $jumps · definitiva $doneMs ms · lecturas $reads"
    }

    private fun seen(): Map<String, Rect> = (game.ui.translationOverlayForDisplay(0) as? ViewGroup)?.children.orEmpty()
        .filterIsInstance<TextView>().filter { it.visibility == View.VISIBLE && it.isLaidOut && it.text.isNotBlank() }
        .associate { it.text.toString().removePrefix("es:") to Rect(it.left, it.top, it.right, it.bottom) }

    /** Deja correr [ms], moviendo el juego con [step] cada 50 ms, y cuenta lo que se ve mal. */
    private fun watch(ms: Int, expected: () -> List<LiveGame.Word> = { game.words }, step: (at: Int) -> Unit = {}): Outcome {
        var stale = 0; var misplaced = 0; var jumps = 0; var done = -1
        val before = game.reads.size
        val places = HashMap<String, Rect>()
        for (at in 0 until ms step 50) {
            step(at)
            game.run(50)
            val now = seen()
            val words = game.words.associateBy { it.text }
            if (now.keys.any { it !in words }) stale += 50
            val off = now.any { (t, r) -> words[t]?.let { !Rect.intersects(r, it.at) || kotlin.math.abs(r.centerX() - it.at.centerX()) > 80 } == true }
            if (off) misplaced += 50
            for ((t, r) in now) places.put(t, r)?.let { if (it != r) jumps++ }
            val want = expected().map { it.text }.toSet()
            if (now.keys != want || off) done = -1 else if (done < 0) done = at + 50
        }
        return Outcome(stale, misplaced, jumps, done, game.reads.size - before)
    }

    private fun begin(words: List<LiveGame.Word>, perf: Performance = Performance.BALANCED) {
        game.prefs.performance = perf
        game.ocrMs = 400
        game.translateMs = 60
        game.words += words
        game.start()
        game.run(5_000)
        // El primer arranque de la máquina virtual va atrasado respecto al reloj simulado; aquí no se mide.
        repeat(40) { if (seen().size < words.size) game.run(250) }
        assertEquals(words.map { it.text }.toSet(), seen().keys)
    }

    private fun report(what: String, o: Outcome) = println("TRANSICION [$name] $what: $o")

    /** El menú nuevo entra desde la derecha en [ms]. */
    private fun slide(old: List<LiveGame.Word>, new: List<LiveGame.Word>, ms: Int): (Int) -> Unit {
        val home = new.map { it.at.left }
        return { at ->
            if (at == 0) swap(old, new)
            val left = 700 * (ms - at).coerceAtLeast(0) / ms.coerceAtLeast(1)
            new.forEachIndexed { i, w -> w.at = Rect(home[i] + left, w.at.top, home[i] + left + w.at.width(), w.at.bottom) }
        }
    }

    private fun assertClean(what: String, o: Outcome, withinMs: Int, reads: Int, staleMs: Int = 300) {
        report(what, o)
        assertEquals("$what: fuera de sitio", 0, o.misplaced)
        assertEquals("$what: recolocadas", 0, o.jumps)
        assertTrue("$what: de otra pantalla ${o.stale} ms", o.stale <= staleMs)
        assertTrue("$what: definitiva a los ${o.doneMs} ms", o.doneMs in 0..withinMs)
        assertTrue("$what: ${o.reads} lecturas", o.reads <= reads)
    }

    // ── La batería ───────────────────────────────────────────────────────

    @Test fun `un menu que entra se lee cuando llega y sale una vez, en su sitio`() {
        var now = menu()
        begin(now)
        for (ms in listOf(0, 200, 400, 800, 1_500)) for (button in listOf(false, true)) {
            game.run(1_350) // que el cambio no coincida siempre con el mismo punto del ciclo
            val next = menu()
            val move = slide(now, next, ms)
            val o = watch(6_000) { at -> if (button && at == 0) game.press(); move(at) }
            assertClean("animación de $ms ms" + if (button) " con botón" else "", o, withinMs = ms + 1_900, reads = if (ms > 1_000) 3 else 2)
            now = next
        }
    }

    @Test fun `varios menus seguidos sin esperar acaban en el ultimo`() {
        var now = menu()
        begin(now)
        val o = watch(6_000) { at -> if (at in listOf(0, 300, 600, 900)) { game.press(); menu().let { swap(now, it); now = it } } }
        assertClean("cuatro menús en un segundo", o, withinMs = 900 + 1_500, reads = 3)
    }

    @Test fun `una lista que se desplaza sale al pararse`() {
        val list = menu(12, top = 40)
        begin(list.take(8))
        val o = watch(6_000) { at ->
            if (at < 1_000) list.forEach { it.at.offset(0, -12) }
            game.words.clear()
            game.words += list.filter { it.at.top in 0..510 }
        }
        assertClean("lista que se desplaza 1 s", o, withinMs = 1_000 + 1_500, reads = 3)
    }

    @Test fun `mover la seleccion no toca las demas filas`() {
        val rows = menu()
        begin(rows)
        var at0 = 0
        var gone = 0
        val o = watch(4_000) { at ->
            if (at % 1_000 == 0) { game.press(); at0 = (at0 + 1) % 6 }
            if (seen().size < 6) gone++
            game.scenery = { c -> c.drawRect(100f, 70f + at0 * 60, 108f, 96f + at0 * 60, Paint().apply { color = Color.WHITE }) }
        }
        report("cursor que baja por el menú", o)
        assertEquals(0, gone)
        assertTrue("${o.reads}", o.reads <= 3)
    }

    /** Un fondo que no para, con un menú quieto encima: se traduce, y no se relee sin fin. */
    @Test fun `el fondo animado no impide traducir ni hace releer sin fin`() {
        val old = menu()
        animate()
        begin(old)
        val next = menu()
        val o = watch(6_000) { at -> if (at == 0) { game.press(); swap(old, next) } }
        assertClean("menú nuevo sobre fondo animado", o, withinMs = 2_600, reads = 3, staleMs = 600)
        val before = game.reads.size
        var missing = 0
        watch(60_000) { if (seen().size < 6) missing++ }
        println("TRANSICION [$name] un minuto con el fondo animado: lecturas ${game.reads.size - before}, faltó alguna traducción ${missing * 50} ms")
        assertTrue("${game.reads.size - before}", game.reads.size - before <= 24)
    }

    /** Barras y personajes que se mueven por todo el fondo, menos por la banda del menú. */
    private fun animate() {
        var t = 0
        game.scenery = { c: Canvas ->
            t++
            for (i in 0 until 14) {
                val x = (i * 71 + t * 9) % 480 + 470
                c.drawRect(x.toFloat(), (i * 37 % 480).toFloat(), x + 22f, (i * 37 % 480) + 40f, Paint().apply { color = Color.rgb(60, 90, 70 + i) })
            }
        }
    }

    @Test fun `pulsar sin parar mientras se anda no hace leer de mas`() {
        val rows = menu(3)
        animate()
        begin(rows)
        val o = watch(20_000) { at -> if (at % 250 == 0) game.press() }
        report("20 s pulsando 4 veces por segundo", o)
        assertEquals(0, o.stale + o.misplaced + o.jumps)
        assertTrue("${o.reads} lecturas", o.reads <= 9)
    }

    @Test fun `subtitulos que cambian solos`() {
        animate()
        val first = menu(1, left = 100, top = 440)
        begin(first, Performance.DIALOGUE)
        var now = first
        for (i in 0 until 4) {
            val next = menu(1, left = 100, top = 440)
            val o = watch(3_000) { at -> if (at == 0) swap(now, next) }
            assertClean("subtítulo $i en Diálogos", o, withinMs = 1_900, reads = 4, staleMs = 600)
            now = next
        }
    }

    @Test fun `volver a un menu ya leido no vuelve a leerlo`() {
        val a = menu()
        val b = menu()
        begin(a)
        watch(4_000) { at -> if (at == 0) { game.press(); swap(a, b) } }
        watch(4_000) { at -> if (at == 0) { game.press(); swap(b, a) } }
        val o = watch(4_000) { at -> if (at == 0) { game.press(); swap(a, b) } }
        assertClean("menú ya conocido", o, withinMs = 400, reads = 1)
    }

    /** Un inventario en el que solo cambia la descripción al bajar el cursor, y luego la lista entera. */
    @Test fun `se lee solo la parte que cambia y lo demas ni se toca`() {
        val rows = menu()
        var said = menu(1, left = 560, top = 400)
        begin(rows + said)
        for (i in 0 until 5) {
            val next = menu(1, left = 560, top = 400)
            game.surfaces.clear()
            val o = watch(3_000) { at -> if (at == 0) { game.press(); swap(said, next) } }
            assertClean("descripción $i", o, withinMs = 1_400, reads = 2) // la espera de texto a medio escribir
            assertTrue("se leyó ${game.surfaces}", game.surfaces.sum() < 0.2f)
            said = next
        }
        game.surfaces.clear()
        val o = watch(4_000) { at -> if (at == 0) { game.press(); swap(rows + said, menu()) } }
        assertClean("todo cambia", o, withinMs = 1_300, reads = 2)
    }

    /** Pasar deprisa por varios menús y pararse en uno, con el cambio cayendo en cada momento de la lectura. */
    @Test fun `navegar deprisa por varios menus y pararse`() {
        val done = ArrayList<Int>()
        var reads = 0
        var stale = 0
        for (every in listOf(900, 750, 600, 450, 300)) {
            val menus = List(5) { menu() }
            if (game.words.isEmpty()) begin(menus[0]) else swap(game.words.toList(), menus[0])
            game.run(3_000)
            val o = watch(every * 4 + 3_000) { at -> if (at > 0 && at % every == 0 && at / every <= 4) swap(menus[at / every - 1], menus[at / every]) }
            done += o.doneMs - every * 4
            reads += o.reads
            stale += o.stale
        }
        println("TRANSICION [$name] navegar deprisa: desde que se para $done ms · lecturas $reads · vieja $stale ms")
        assertTrue("$done", done.all { it in 1..1_600 })
    }

    /**
     * Un inventario usado como lo usa una persona: baja por la lista cada vez a un ritmo, se para, cambia de pestaña varias
     * veces seguidas y habla con alguien. Lo que cuenta es el trabajo de OCR de todo el recorrido y que al pararse salga todo.
     */
    @Test fun `un rato en el inventario`() {
        val tab = menu(7)
        var info = menu(2, left = 560, top = 90)
        begin(tab + info)
        val reads = game.reads.size
        val work = game.work
        val done = ArrayList<Int>()
        val each = ArrayList<String>()
        fun moves(n: Int, every: Int, rest: Int, next: () -> List<LiveGame.Word>) {
            val (r, w) = game.reads.size to game.work
            val o = watch(n * every + rest) { at -> if (at % every == 0 && at / every < n) { game.press(); swap(game.words.toList(), next()) } }
            done += o.doneMs - (n - 1) * every
            each += "$n cada $every ms: ${game.reads.size - r} lecturas, %.1f".format(java.util.Locale.ROOT, game.work - w)
            assertEquals(game.words.map { it.text }.toSet(), seen().keys)
        }
        var list = tab
        for (every in listOf(250, 400, 600, 900)) moves(8, every, 3_000) { info = menu(2, left = 560, top = 90); list + info }
        for (every in listOf(300, 500, 700)) moves(4, every, 3_000) { list = menu(7); info = menu(2, left = 560, top = 90); list + info }
        println("TRANSICION [$name] un rato en el inventario: desde que se para $done ms · lecturas ${game.reads.size - reads} · trabajo ${"%.1f".format(game.work - work)} enteras · $each")
        assertTrue("$done", done.all { it in 1..2_400 })
    }

    /** Una sesión larga: cien menús nuevos después, la memoria es la de los primeros. */
    @Test fun `la memoria no crece con la sesion`() {
        begin(menu())
        fun used(): Long {
            repeat(3) { System.gc(); Thread.sleep(50) }
            return Runtime.getRuntime().run { totalMemory() - freeMemory() } shr 10
        }
        fun play(n: Int) = repeat(n) { swap(game.words.toList(), menu()); game.run(1_000) }
        play(30)
        val before = used()
        play(100)
        val after = used()
        println("TRANSICION [$name] sesión larga: de $before a $after KB, ${game.reads.size} lecturas")
        assertTrue("de $before a $after KB", after - before < 6_000)
        game.run(2_000)
        assertEquals("y sigue traduciendo", game.words.map { it.text }.toSet(), seen().keys)
    }

    /** Mirar con fotos sueltas: sin avisos de Android y con el medio segundo que obliga a dejar entre una y otra. */
    @Test fun `con fotos sueltas se sigue el juego igual`() {
        game.signals = false
        game.floorMs = 500
        val a = menu()
        val b = menu()
        begin(a)
        val still = watch(20_000)
        assertEquals("quieta no se lee", 0, still.reads)
        val new = watch(5_000) { at -> if (at == 0) swap(a, b) }
        report("menú nuevo con fotos sueltas", new)
        animate()
        game.run(5_000)
        val before = LiveStats.reusedReads
        game.run(20_000)
        assertTrue("con el fondo animado se mira, no se prepara una lectura cada vez: ${LiveStats.reusedReads - before}", LiveStats.reusedReads - before <= 8)
        assertClean("menú nuevo con fotos sueltas", new, withinMs = 2_000, reads = 2, staleMs = 600)
    }

    /** Todas las cajas a la vista y vuelta a una pestaña ya leída, sobre una escena que no para en media pantalla. */
    @Test fun `volver a una pestana sobre una escena animada`() {
        val a = menu()
        val b = menu()
        animate()
        begin(a)
        watch(4_000) { at -> if (at == 0) swap(a, b) }
        game.surfaces.clear()
        val back = watch(4_000) { at -> if (at == 0) swap(b, a) }
        assertClean("volver a la primera pestaña", back, withinMs = 1_300, reads = 3, staleMs = 600)
        assertTrue("se leyó ${game.surfaces}", game.surfaces.sum() <= 2f)
    }

    /** Un renglón nuevo pegado a otro conocido se lee con él; uno que se va deja los demás. */
    @Test fun `filas que entran y salen de una lista quieta`() {
        val rows = menu(5)
        begin(rows)
        val sixth = LiveGame.Word(name(++made), Rect(120, 70 + 5 * 60, 340, 96 + 5 * 60), color(made))
        watch(3_000) { at -> if (at == 0) game.words += sixth }
        assertEquals((rows + sixth).map { it.text }.toSet(), seen().keys)
        watch(3_000) { at -> if (at == 0) game.words -= rows[2] }
        assertEquals((rows - rows[2] + sixth).map { it.text }.toSet(), seen().keys)
        watch(3_000) { at -> if (at == 0) game.words += rows[2] }
        assertEquals((rows + sixth).map { it.text }.toSet(), seen().keys)
    }

    @Test fun `una pantalla quieta durante minutos casi no trabaja`() {
        begin(menu())
        val o = watch(180_000)
        report("tres minutos quieta", o)
        assertEquals(0, o.stale + o.misplaced + o.jumps)
        assertTrue("${o.reads}", o.reads <= 3)
    }

    /** Un diálogo que se escribe poco a poco y se queda: nada a medias que baile, y la frase entera al acabar. */
    @Test fun `dialogo que se escribe poco a poco`() {
        val rows = menu(2)
        begin(rows, Performance.DIALOGUE)
        val said = name(777)
        val full = Rect(100, 440, 640, 466)
        val o = watch(6_000, expected = { rows + LiveGame.Word(said, full, 0) }) { at ->
            if (at <= 1_500) {
                game.words.retainAll(rows)
                val part = said.take((said.length * (at + 100) / 1_600).coerceAtLeast(1))
                game.words += LiveGame.Word(part, Rect(full.left, full.top, full.left + full.width() * part.length / said.length, full.bottom), color(999))
            }
        }
        report("diálogo que se escribe en 1,5 s", o)
        assertEquals(setOf(said) + rows.map { it.text }, seen().keys)
        assertTrue("definitiva a los ${o.doneMs}", o.doneMs in 0..1_500 + 2_000)
        assertTrue("${o.reads} lecturas", o.reads <= 6)
    }

    /** De 0,6 a 2,8 s, empezando con un botón: ninguno se queda sin traducir. */
    @Test fun `dialogos de distinto largo`() {
        val rows = menu(2)
        begin(rows, Performance.DIALOGUE)
        val times = ArrayList<Int>(); val reads = ArrayList<Int>()
        for (k in 0 until 14) {
            val len = 600 + k * 170
            val said = List(5) { name(900 + k * 10 + it).split(' ')[0] }.joinToString(" ")
            val full = Rect(120, 420, 560, 446)
            val o = watch(len + 5_000, { rows + LiveGame.Word(said, full, color(999)) }) { at ->
                if (at % 150 == 0 && at <= len + 150 || at == 0) {
                    val part = said.take((said.length * (at + 1) / len).coerceIn(1, said.length))
                    if (at == 0) game.press()
                    game.words.clear(); game.words += rows
                    game.words += LiveGame.Word(part, Rect(full.left, full.top, full.left + full.width() * part.length / said.length, full.bottom), color(999))
                }
            }
            times += if (o.doneMs < 0) -1 else o.doneMs - len; reads += o.reads
        }
        println("TRANSICION [$name] diálogos de distinto largo, desde que acaban: $times ms, media ${times.average().toInt()} · lecturas $reads")
        assertTrue("$times", times.all { it in 0..3_000 })
    }

    @Test fun `cambiar una region mientras entra otro menu`() {
        var now = menu()
        begin(now)
        val half = game.zone(Rect(0, 0, game.width, 240), "a")
        val next = menu()
        val move = slide(now, next, 800)
        watch(4_000) { at ->
            move(at)
            if (at == 400) { game.prefs.setTranslationZones(0, listOf(half)); game.choices.regionsChanged() }
        }
        assertEquals("solo lo de la región", next.filter { it.at.bottom <= 240 }.map { it.text }.toSet(), seen().keys)
        now = next
        game.prefs.setTranslationZones(0, emptyList())
        game.choices.regionsChanged()
        game.run(4_000)
        assertEquals("todo otra vez", now.map { it.text }.toSet(), seen().keys)
    }

    @Test fun `la captura se pierde un rato y vuelve, y el OCR falla y se recupera`() {
        var now = menu()
        begin(now)
        game.captureLost = true
        val reads = game.reads.size
        val lost = menu().also { swap(now, it) }
        game.run(8_000)
        assertEquals("sin imagen no se lee", reads, game.reads.size)
        assertEquals("lo que no se puede comprobar no se queda", emptySet<String>(), seen().keys)
        game.captureLost = false
        game.run(18_000)
        assertEquals("vuelve sola", lost.map { it.text }.toSet(), seen().keys)
        now = lost
        game.failReads = List(3) { IllegalStateException("falla el OCR") }
        val next = menu().also { swap(now, it) }
        game.run(18_000)
        assertEquals("tras tres fallos seguidos", next.map { it.text }.toSet(), seen().keys)
    }

    /** La configuración con la que se probó la 0.4.6: un menú nuevo esperaba hasta 9 s si no se pulsaba nada. */
    @Test fun `una pausa larga no retrasa los cambios que no vienen de un boton`() {
        var now = menu()
        begin(now)
        game.prefs.captureIntervalSec = 9f
        for (i in 0 until 6) {
            game.run(1_300 + i * 1_700L)
            val next = menu()
            val o = watch(4_000) { at -> if (at == 0) swap(now, next) }
            assertClean("menú $i con pausa de 9 s", o, withinMs = 1_700, reads = 2, staleMs = 600)
            now = next
        }
    }

    /** Gris sobre gris: el cambio al irse el texto no llega ni de lejos al umbral fijo. */
    @Test fun `un texto con poco contraste que desaparece se lleva su traduccion`() {
        for (contrast in listOf(24, 40, 70, 100, 130)) for (light in listOf(false, true)) {
            game.background = if (light) Color.rgb(230, 228, 220) else Color.rgb(30, 32, 40)
            fun tone(k: Int) = (if (light) -1 else 1).let { s ->
                Color.rgb(Color.red(game.background) + s * k, Color.green(game.background) + s * k, Color.blue(game.background) + s * k)
            }
            val rows = List(3) { i -> LiveGame.Word(name(++made), Rect(120, 90 + i * 70, 380, 120 + i * 70), tone(contrast - i), game.background) }
            game.words.clear()
            if (contrast == 24 && !light) begin(rows) else { game.words += rows; game.run(5_000) }
            assertEquals("contraste $contrast", rows.map { it.text }.toSet(), seen().keys)
            game.words.remove(rows[1])
            val o = watch(3_000)
            assertTrue("contraste $contrast${if (light) " claro" else ""}: sigue ${o.stale} ms", o.stale <= 600)
            assertEquals(setOf(rows[0].text, rows[2].text), seen().keys)
        }
    }

    @Test fun `alternar el idioma relee la misma pantalla`() {
        val rows = menu()
        begin(rows)
        for (lang in listOf(SourceLangId.JA, SourceLangId.EN)) {
            val reads = game.reads.size
            game.choices.setSource(lang)
            game.run(4_000)
            assertTrue("con $lang se vuelve a leer", game.reads.size > reads)
            // Un juego en japonés no trae frases en alfabeto latino: no se traducen, y al volver al inglés, sí.
            assertEquals("$lang", if (lang == SourceLangId.JA) emptySet() else rows.map { it.text }.toSet(), seen().keys)
        }
    }
}
