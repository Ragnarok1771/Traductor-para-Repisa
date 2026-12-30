package com.yumikata.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.children
import androidx.test.core.app.ApplicationProvider
import com.yumikata.app.diagnostics.LiveStats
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
 * Una partida de verdad y no solo menús: un paisaje que no para, un personaje, efectos, y encima lo que un juego escribe
 * mientras tanto. Mide cuánto se lee, cuánto tarda en verse cada texto, si alguno se pierde y si las traducciones
 * parpadean. El reloj es simulado (una pantalla entera, 470 ms de lectura, como en la consola): sirve para comparar
 * versiones con las mismas escenas.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-mdpi")
abstract class PlayScenes(private val name: String, protected val clean: Boolean) {

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun streams() = listOf(arrayOf<Any>("pantalla entera", false), arrayOf<Any>("una aplicacion", true))

        /** Colinas, árboles, piedras y hierba: bordes de todos los tamaños. */
        private val land: Bitmap by lazy {
            Bitmap.createBitmap(3_840, 700, Bitmap.Config.ARGB_8888).also { b ->
                val c = Canvas(b)
                val r = java.util.Random(7)
                val p = Paint(Paint.ANTI_ALIAS_FLAG)
                c.drawColor(Color.rgb(140, 180, 214))
                fun shade(red: Int, green: Int, blue: Int, by: Int) = r.nextInt(by * 2) .let { Color.rgb(red + it - by, green + it - by, blue + it - by) }
                repeat(60) {
                    p.color = shade(90, 130, 90, 30)
                    val x = r.nextInt(3_840).toFloat()
                    c.drawOval(x - 260, 220f + r.nextInt(160), x + 260, 760f, p)
                }
                repeat(500) {
                    p.color = shade(74, 100, 56, 40)
                    val x = r.nextInt(3_840).toFloat(); val y = 230f + r.nextInt(400); val h = 20f + r.nextInt(120)
                    c.drawPath(Path().apply { moveTo(x, y - h); lineTo(x - h / 3, y); lineTo(x + h / 3, y); close() }, p)
                }
                repeat(9_000) {
                    p.color = shade(100, 120, 70, 60)
                    val x = r.nextInt(3_840).toFloat(); val y = 330f + r.nextInt(370)
                    c.drawRect(x, y, x + 2 + r.nextInt(8), y + 3 + r.nextInt(16), p)
                }
            }
        }
    }

    protected val game = LiveGame(ApplicationProvider.getApplicationContext(), clean)

    @After fun stop() = game.close()

    private var tick = 0
    protected var x = 0f
    /** Píxeles por imagen (50 ms) que gira la cámara, y si hay combate. */
    protected var speed = 0f
    protected var fight = false

    private fun play() {
        val hero = Paint()
        game.scenery = { c ->
            tick++
            x = (x + speed + 2_880) % 2_880
            val bob = if (speed == 0f) 0f else 6f * kotlin.math.sin(tick * 0.6f)
            c.drawBitmap(land, -x, -80f + bob, null)
            hero.color = Color.rgb(70, 40, 50)
            c.drawOval(440f, 250f + bob * 2, 520f, 430f + bob * 2, hero)
            hero.color = Color.rgb(230, 200, 170)
            c.drawOval(455f, 215f + bob * 2, 505f, 265f + bob * 2, hero)
            if (fight) {
                val r = java.util.Random(tick / 2L)
                repeat(40) {
                    hero.color = Color.rgb(200 + r.nextInt(56), 120 + r.nextInt(100), r.nextInt(90))
                    val px = 250f + r.nextInt(460); val py = 150f + r.nextInt(260); val s = 4f + r.nextInt(26)
                    c.drawOval(px, py, px + s, py + s, hero)
                }
            }
        }
    }

    private var made = 0
    private fun ink() = Color.rgb(255 - made % 20, 250 - made * 7 % 60, 255 - made * 13 % 50)

    /** Texto en su propio cuadro opaco, o letras sueltas sobre la escena. */
    protected fun text(t: String, left: Int, top: Int, loose: Boolean = false, h: Int = 22): LiveGame.Word {
        made++
        return LiveGame.Word(t, Rect(left, top, left + t.length * 11, top + h), ink(), if (loose) Color.TRANSPARENT else Color.rgb(20, 24, 40))
    }

    protected fun seen(): Map<String, Rect> = (game.ui.translationOverlayForDisplay(0) as? ViewGroup)?.children.orEmpty()
        .filterIsInstance<TextView>().filter { it.visibility == View.VISIBLE && it.isLaidOut && it.text.isNotBlank() }
        .associate { it.text.toString().removePrefix("es:") to Rect(it.left, it.top, it.right, it.bottom) }

    /** Lo que se vio: por cada texto, cuándo salió desde que está y cuántas veces apareció; y lo que siguió a la vista sin su texto. */
    protected inner class Log {
        val since = HashMap<String, Int>()
        val shownAt = LinkedHashMap<String, Int>()
        val turns = HashMap<String, Int>()
        /** Lo último que se supo de cada texto: el que no llega a estar un segundo y medio, como una frase a medio escribir, no cuenta. */
        val until = HashMap<String, Int>()
        var stale = 0
        private var last = emptySet<String>()

        fun note(at: Int) {
            val there = game.words.map { it.text }.toSet()
            for (t in there) { since.putIfAbsent(t, at); until[t] = at }
            val now = seen().keys
            for (t in now - last) turns.merge(t, 1, Int::plus)
            for (t in now) if (t in there) shownAt.putIfAbsent(t, at - since.getValue(t))
            if (now.any { it !in there }) stale += 50
            last = now
        }
    }

    protected class Result(
        val reads: Int, val full: Int, val surface: Float, val work: Double, val log: Log2, val seconds: Int,
    ) {
        override fun toString() = "%d s · lecturas %d (enteras %d) · superficie media %d %% · trabajo %.1f enteras · %s".format(
            java.util.Locale.ROOT, seconds, reads, full, (surface * 100).toInt(), work, log,
        )
    }

    protected class Log2(val latency: List<Int>, val missed: List<String>, val blinks: Int, val stale: Int) {
        override fun toString() = "en verse ${latency.sorted()} ms · perdidos $missed · parpadeos $blinks · sin su texto $stale ms"
    }

    protected fun run(what: String, seconds: Int, step: (ms: Int) -> Unit): Result {
        val log = Log()
        val from = game.surfaces.size
        val work = game.work
        for (at in 0 until seconds * 1_000 step 50) {
            step(at)
            game.run(50)
            log.note(at + 50)
        }
        val surfaces = game.surfaces.drop(from)
        return Result(
            surfaces.size, surfaces.count { it > 0.9f }, if (surfaces.isEmpty()) 0f else surfaces.average().toFloat(), game.work - work,
            Log2(log.shownAt.values.toList(), log.since.keys.filter { it !in log.shownAt && log.until.getValue(it) - log.since.getValue(it) >= 1_500 && log.since.keys.none { l -> l != it && l.startsWith(it) } }, log.turns.values.sumOf { it - 1 }, log.stale), seconds,
        ).also { println("PARTIDA [$name] $what: $it") }
    }

    /**
     * Ningún texto se pierde, y el trabajo (en lecturas enteras), la espera en ver un texto y los parpadeos no pasan de aquí, con
     * holgura sobre lo medido en docs/0.4.9/INFORME_TECNICO.md. Los hilos de verdad hacen que algo varíe entre una vez y otra: un
     * texto, y solo uno, puede tardar más de [lateMs].
     */
    protected fun Result.within(work: Double, lateMs: Int, blinks: Int) {
        assertEquals("perdidos en: $this", emptyList<String>(), log.missed)
        assertTrue("trabajo en: $this", this.work <= work)
        assertTrue("espera en: $this", log.latency.count { it > lateMs } <= 1 && log.latency.all { it <= 2_500 })
        assertTrue("parpadeos en: $this", log.blinks <= blinks)
    }

    protected val hud get() = listOf(text("Harbor Town", 30, 24), text("Find the old lighthouse", 660, 24, loose = true))

    protected fun begin(words: List<LiveGame.Word> = hud, scene: () -> Unit = ::play) {
        scene()
        game.ocrMs = 470
        game.translateMs = 50
        game.ocrByArea = true
        game.words += words
        game.start()
        repeat(60) { if (seen().size < words.size) game.run(250) }
        assertEquals(words.map { it.text }.toSet(), seen().keys)
        game.run(1_500)
    }
}

class PlayTest(name: String, clean: Boolean) : PlayScenes(name, clean) {
    @Test fun `explorar girando la camara sin texto nuevo`() {
        begin()
        run("explorar sin texto nuevo", 60) { at -> speed = if (at / 1_000 % 12 < 10) 9f else 0f }.within(7.5, 0, 3)
    }

    @Test fun `andar despacio y a saltos`() {
        begin()
        run("andar despacio", 40) { at -> speed = listOf(2f, 4f, 0f, 6f, 1f)[at / 2_000 % 5] }.within(5.5, 0, 2)
    }
}

class PlayFightTest(name: String, clean: Boolean) : PlayScenes(name, clean) {
    @Test fun `recoger objetos mientras se camina`() {
        begin()
        speed = 7f
        val names = listOf("Ashen Sand", "Soft Clay", "Bright Feather", "Iron Nugget", "Sweet Berry", "Dry Branch", "Blue Flower", "Round Pebble", "Thick Hide", "Sea Salt")
        var notes = emptyList<LiveGame.Word>()
        run("recoger objetos", 40) { at ->
            if (at % 4_000 == 0) { game.press(); game.words -= notes.toSet(); notes = listOf(text(names[at / 4_000], 40, 300, loose = at % 8_000 == 0)); game.words += notes }
            if (at % 4_000 == 2_500) { game.words -= notes.toSet(); notes = emptyList() }
        }.within(5.5, 2000, 3)
    }

    @Test fun `combate con efectos`() {
        begin(hud + listOf(text("Quick Strike", 760, 440), text("Guard Break", 760, 480)))
        speed = 5f
        fight = true
        var say: LiveGame.Word? = null
        run("combate", 40) { at ->
            speed = if (at / 700 % 2 == 0) 11f else 3f
            if (at % 8_000 == 3_000) say = text("Watch out behind you ${"abcde"[at / 8_000]}", 300, 90, loose = true).also { game.words += it }
            if (at % 8_000 == 6_000) say?.let { game.words -= it }
        }.within(6.5, 1600, 4)
    }
}

class PlayTalkTest(name: String, clean: Boolean) : PlayScenes(name, clean) {
    @Test fun `subtitulos sobre una escena que no para`() {
        begin(emptyList())
        speed = 6f
        val lines = listOf("We should leave before dawn", "Nobody knows that road", "Then we will be the first", "Stay close to the river", "I hear something out there", "Keep walking and be quiet")
        var now: LiveGame.Word? = null
        run("subtítulos", 36) { at ->
            if (at % 6_000 == 500) now = text(lines[at / 6_000], 300, 470, loose = true).also { game.words += it }
            if (at % 6_000 == 4_500) now?.let { game.words -= it }
        }.within(4.5, 1600, 1)
    }

    @Test fun `conversacion automatica con la camara en marcha`() {
        begin()
        speed = 3f
        val lines = listOf("The boat leaves at noon today", "You had better hurry then", "I packed your things already", "Thank you for everything", "Come back in one piece")
        val who = text("Old Sailor", 200, 400)
        var now: LiveGame.Word? = null
        run("conversación", 25) { at ->
            if (at == 0) game.words += who
            if (at % 5_000 == 0) { now?.let { game.words -= it }; now = text(lines[at / 5_000], 200, 440).also { game.words += it } }
        }.within(4.5, 1800, 5)
    }

    @Test fun `opciones con tiempo limitado`() {
        begin()
        speed = 3f
        var choice = emptyList<LiveGame.Word>()
        run("opciones con tiempo", 25) { at ->
            if (at % 5_000 == 1_000) { choice = listOf(text("Trust the stranger ${"abcde"[at / 5_000]}", 340, 200), text("Walk away now ${"abcde"[at / 5_000]}", 340, 260)); game.words += choice }
            if (at % 5_000 == 4_000) game.words -= choice.toSet()
        }.within(5.0, 1_300, 2)
    }

    @Test fun `abrir y cerrar el inventario en plena marcha`() {
        begin()
        var menu = emptyList<LiveGame.Word>()
        run("inventario en marcha", 30) { at ->
            val open = at / 5_000 % 2 == 1
            speed = if (open) 0f else 8f
            if (at % 10_000 == 5_000) { game.press(); menu = List(6) { text("Item number ${'a' + it}${at / 10_000}", 340, 90 + it * 52) }; game.words += menu }
            if (at % 10_000 == 0) { game.press(); game.words -= menu.toSet() }
        }.within(4.5, 1200, 2)
    }
}

class PlayLightTest(name: String, clean: Boolean) : PlayScenes(name, clean) {
    /** Lo que se pinta sobre el paisaje y bajo las letras. */
    private fun over(paint: (Canvas) -> Unit) = game.scenery.let { land -> game.scenery = { c -> land(c); paint(c) } }

    @Test fun `la luz de la escena sube y baja`() {
        begin()
        var dark = 0
        over { it.drawColor(Color.argb(dark, 0, 0, 20)) }
        val say = text("The storm is getting closer", 300, 440, loose = true)
        run("luz que cambia", 40) { at ->
            speed = if (at / 8_000 % 2 == 0) 0f else 4f
            dark = (70 + 70 * kotlin.math.sin(at / 900.0)).toInt()
            if (at == 4_000) game.words += say
        }.within(if (clean) 10.0 else 5.0, 1_600, 2)
    }

    @Test fun `avisos que aparecen y se van fundiendose`() {
        begin()
        speed = 5f
        val names = listOf("Received Sea Salt", "Received Thick Hide", "Gained 120 experience", "New area discovered", "Quest updated", "Received Dry Branch",
            "Level up", "Received Iron Nugget", "Bridge repaired", "Autosave complete", "Received Blue Flower", "The gate has opened")
        var note: LiveGame.Word? = null
        run("avisos fundidos", 72) { at ->
            speed = listOf(5f, 3f, 8f, 4f, 10f, 6f)[at / 6_000 % 6]
            val t = at % 6_000
            note?.let { game.words -= it }
            // A medio aparecer no hay quien lo lea; más allá ya se ve como entero.
            val alpha = when { t < 250 -> t * 255 / 400; t < 3_400 -> 255; t < 3_800 -> (3_800 - t) * 255 / 400; else -> 0 }
            note = if (alpha < 8) null else LiveGame.Word(names[at / 6_000], Rect(40, 300, 40 + names[at / 6_000].length * 11, 322), Color.argb(alpha, 250, 246, 251), Color.TRANSPARENT).also { game.words += it }
        }.within(8.0, 1_800, 3)
    }

    @Test fun `un cuadro transparente con la camara en marcha`() {
        begin()
        speed = 6f
        val glass = Paint().apply { color = Color.argb(150, 10, 12, 30) }
        over { it.drawRect(180f, 420f, 780f, 500f, glass) }
        val lines = listOf("Have you seen the captain", "He went down to the docks", "Then we have to hurry up", "Wait for me over there")
        var now: LiveGame.Word? = null
        run("cuadro transparente", 24) { at ->
            if (at % 6_000 == 0) { now?.let { game.words -= it }; now = text(lines[at / 6_000], 200, 445, loose = true).also { game.words += it } }
        }.within(5.0, 1_800, 3)
    }
}

class PlayTypingTest(name: String, clean: Boolean) : PlayScenes(name, clean) {
    /** Letra a letra a [perSecond], y cada frase se queda [rest] ms ya completa. */
    private fun typed(what: String, move: Float, perSecond: Int, rest: Int, lines: List<String>) {
        begin()
        speed = move
        var now: LiveGame.Word? = null
        var line = 0
        var from = 0
        run(what, lines.sumOf { it.length * 1_000 / perSecond + rest } / 1_000 + 1) { at ->
            if (line < lines.size) {
                val whole = lines[line]
                val letters = ((at - from) * perSecond / 1_000 + 1).coerceAtMost(whole.length)
                val text = whole.take(letters).trimEnd()
                if (now?.text != text) { now?.let { game.words -= it }; now = LiveGame.Word(text, Rect(200, 440, 200 + text.length * 11, 462), Color.WHITE, Color.rgb(20, 24, 40)).also { game.words += it } }
                if (at - from >= whole.length * 1_000 / perSecond + rest) { line++; from = at }
            }
        }.within(4.0, 1_300, 2)
    }

    private val ended = listOf("The boat leaves at noon today.", "You had better hurry then!", "Have you packed your things?", "Thank you for everything.")
    private val open = listOf("The boat leaves at noon today", "You had better hurry then", "I packed your things already", "Thank you for everything")

    @Test fun `letra a letra con punto final y la escena quieta`() { typed("letra a letra, con punto", 0f, 30, 2_500, ended) }
    @Test fun `letra a letra sin punto final y la escena quieta`() { typed("letra a letra, sin punto", 0f, 30, 2_500, open) }
    @Test fun `letra a letra con la camara en marcha`() { typed("letra a letra, en marcha", 4f, 30, 2_500, open) }
    @Test fun `letra a letra despacio`() { typed("letra a letra lenta", 0f, 12, 2_500, open) }

    @Test fun `letra a letra con una pausa en la coma`() {
        begin()
        val whole = "Wait for me, I will be right back."
        var now: LiveGame.Word? = null
        val shown = ArrayList<String>()
        run("letra a letra, con pausa", 6) { at ->
            // 33 ms por letra y 700 ms parado tras la coma.
            val letters = if (at < 400) at / 33 + 1 else if (at < 1_100) 12 else (12 + (at - 1_100) / 33).coerceAtMost(whole.length)
            val text = whole.take(letters).trimEnd()
            if (now?.text != text) { now?.let { game.words -= it }; now = LiveGame.Word(text, Rect(200, 440, 200 + text.length * 11, 462), Color.WHITE, Color.rgb(20, 24, 40)).also { game.words += it } }
            seen().keys.filter { whole.startsWith(it) && it !in shown }.forEach { shown += it }
        }.within(2.0, 1_300, 1)
        // La mitad que se queda parada puede verse, pero nunca una palabra cortada, y al final está entera.
        assertTrue("$shown", shown.last() == whole && shown.all { it == whole || it == "Wait for me," })
    }
}

class PlayMenuTest(name: String, clean: Boolean) : PlayScenes(name, clean) {
    /** Filas centradas muy juntas, como en un menú de título: sueltas, dos de ellas parecen una etiqueta partida en dos. */
    private fun rows(names: List<String>, center: Int, step: Int) = names.mapIndexed { i, n ->
        val w = n.length * 12
        LiveGame.Word(n, Rect(center - w / 2, 70 + i * step, center + w / 2, 94 + i * step), Color.rgb(255 - i * 9 - center / 40, 250 - i * 7, 235 - i * 11), Color.rgb(20, 24, 40))
    }

    /** Mueve la selección cada [every] ms: la fila elegida cambia de color y se aparta [shift] px. Devuelve lo que estuvo a la vista en cada imagen. */
    private fun select(rows: List<LiveGame.Word>, order: List<Int>, every: Int, shift: Int): List<Set<String>> {
        val now = rows.toMutableList()
        val seen = ArrayList<Set<String>>()
        var before = -1
        for ((n, at) in order.withIndex()) {
            game.words.clear()
            if (before >= 0) now[before] = rows[before]
            now[at] = LiveGame.Word(rows[at].text, Rect(rows[at].at).apply { offset(shift, 0) }, Color.rgb(60 + n, 200 + n, 90 + n), Color.rgb(20, 24, 40))
            before = at
            game.words += now
            game.press()
            repeat(every / 50) { game.run(50); seen += seen().keys }
        }
        repeat(40) { game.run(50); seen += seen().keys }
        return seen
    }

    @Test fun `mover la seleccion no junta opciones ni borra las vecinas`() {
        game.grouped = true
        var first = emptySet<String>()
        for ((short, step) in listOf("Sound" to 34, "Sound Volume" to 34, "Sound" to 40)) {
            val rows = rows(listOf("New Game", "Load Game", "Graphics Settings", short, "Key Configuration", "Quit to Desktop"), 480, step)
            if (step == 34 && short == "Sound") begin(rows) { game.scenery = { it.drawColor(Color.rgb(20, 24, 40)) } } else { game.words.clear(); game.words += rows }
            game.run(4_000)
            val names = rows.map { it.text }.toSet()
            if (first.isEmpty()) first = names
            for (shift in listOf(0, 5)) {
                val reads = game.reads.size
                val seen = select(rows, listOf(0, 1, 2, 3, 4, 3, 2), 900, shift)
                val read = game.reads.drop(reads).filter { it.isNotEmpty() }
                println("SELECCION $short $step $shift: lecturas $read · faltan ${names - seen.last()} · de más ${seen.flatten().toSet() - names}")
                assertEquals("de más con $short a $step", emptySet<String>(), seen.flatten().toSet() - names)
                assertEquals("al final con $short a $step", names, seen.last())
                // Si solo cambia el color no hay nada que volver a leer (después, lo que se apartó bajo su caja se lee una vez, por trozos).
                assertTrue("$read", read.size <= if (shift != 0) 9 else if (names === first) 0 else 4)
            }
        }
    }
}

class PlayLongTest(name: String, clean: Boolean) : PlayScenes(name, clean) {
    /** Dos vueltas de lo que es jugar un rato: andar, recoger, hablar, pelear y abrir el inventario. */
    @Test fun `una partida de cuatro minutos`() {
        begin()
        var now = emptyList<LiveGame.Word>()
        fun put(vararg words: LiveGame.Word) { game.words -= now.toSet(); now = words.toList(); game.words += now }
        val result = run("partida de cuatro minutos", 240) { at ->
            val t = at % 120_000
            val lap = at / 120_000
            fight = t in 75_000 until 95_000
            speed = when {
                t < 60_000 -> if (t / 1_000 % 12 < 9) 8f else 0f
                t < 75_000 -> 3f
                t < 95_000 -> if (t / 700 % 2 == 0) 10f else 3f
                t < 105_000 -> 0f
                else -> 6f
            }
            when {
                t in 30_000 until 60_000 && t % 6_000 == 0 -> put(text("Received item ${'a' + t / 6_000}$lap", 40, 300, loose = t % 12_000 == 0))
                t in 30_000 until 60_000 && t % 6_000 == 3_000 -> put()
                t in 60_000 until 75_000 && t % 5_000 == 0 -> put(text("Old Sailor", 200, 400), text("The boat number ${'a' + t / 5_000}$lap leaves today", 200, 440))
                t == 75_000 -> put(text("Quick Strike", 760, 440), text("Guard Break", 760, 480))
                t == 95_000 -> { game.press(); put(*Array(6) { text("Item number ${'a' + it}$lap", 340, 90 + it * 52) }) }
                t == 105_000 -> put()
            }
        }
        println("PARTIDA por minuto: enteras ${result.full / 4f} · lecturas ${result.reads / 4f}")
        result.within(28.0, 2_000, 7)
        assertTrue("$result", result.full <= 23 * 4)
    }
}

/**
 * Lo que la consola tenía y las partidas de arriba no: rótulos pegados al mundo, cifras de daño que saltan, piedras y ramas que el
 * lector toma por letras, un contador en el HUD y andar a tirones. Una mide el gasto; la otra, que los textos de verdad salgan igual.
 */
class PlayWildTest(name: String, clean: Boolean) : PlayScenes(name, clean) {
    private val random = java.util.Random(11)
    /** Lo que va pegado al mundo: el texto y dónde está en él. */
    private val world = listOf("Old Miller", "Herb Seller", "Gate Guard", "Fisherman", "Il1vI rl", "vVlI l1", "l1I1 vl", "rlvI1", "IlI1l", "vlr1I v")
        .mapIndexed { i, t -> Triple(text(t, 0, 0, loose = true), 150f + i * 290f, 180 + i * 67 % 230) }
    private val hits = ArrayList<Pair<LiveGame.Word, Int>>()

    private fun carry(at: Int) {
        for ((w, there, top) in world) {
            val left = ((there - x + 2_880) % 2_880).toInt()
            w.at = Rect(left, top, left + w.text.length * 11, top + 22)
            if (left in 0..940 - w.at.width()) { if (w !in game.words) game.words += w } else game.words -= w
        }
        hits.removeAll { (w, born) -> (at - born > 700).also { if (it) game.words -= w else w.at = Rect(w.at).apply { offset(0, -3) } } }
        if (fight && at % 350 == 0) text("${100 + random.nextInt(900)}", 300 + random.nextInt(360), 200 + random.nextInt(140), loose = true).let { hits += it to at; game.words += it }
    }

    private fun report(what: String) = println("SALVAJE $what: retiradas ${LiveStats.lifted} (${LiveStats.liftedWrong} de más) · nada nuevo ${LiveStats.readsNothingNew} · sin texto ${LiveStats.readsEmpty} · en marcha ${LiveStats.partialInMotion}+${LiveStats.fullInMotion} · por ${LiveStats.fullReasons}")

    @Test fun `andar a tirones por un mundo con rotulos`() {
        begin()
        val from = game.words.toList()
        run("mundo con rótulos", 90) { at ->
            val t = at % 9_000
            speed = when { t < 2_200 -> 8f; t < 3_000 -> 0f; t < 4_600 -> 11f; t < 5_200 -> 0f; t < 7_600 -> 5f; else -> 0f }
            fight = at in 45_000 until 65_000
            carry(at)
        }
        report("mundo con rótulos")
        assertTrue(game.words.containsAll(from))
    }

    @Test fun `los avisos y dialogos salen entre rotulos y golpes`() {
        begin()
        val says = listOf("The bridge is out again", "Take the forest path", "Mind the wolves tonight", "We rest at the old mill", "Something is moving there")
        val shown = ArrayList<Int>()
        var now: LiveGame.Word? = null
        var since = 0
        var first = -1
        run("avisos entre golpes", 60) { at ->
            speed = if (at % 3_000 < 2_100) 7f else 0f
            fight = at / 12_000 % 2 == 1
            carry(at)
            if (at % 6_000 == 1_000) { now = text(says[at / 6_000 % 5] + " " + "abcdefghij"[at / 6_000], 260, 440, loose = at / 6_000 % 2 == 0).also { game.words += it }; since = at; first = -1 }
            if (at % 6_000 == 4_800) { now?.let { game.words -= it }; shown += first; now = null }
            now?.let { if (first < 0 && it.text in seen()) first = at - since }
        }
        report("avisos entre golpes")
        println("SALVAJE avisos: $shown")
        assertTrue("$shown", shown.none { it < 0 } && shown.count { it > 1_800 } <= 1)
    }

    @Test fun `hablar con alguien nada mas pararse`() {
        begin()
        val says = listOf("Welcome back to the harbor", "The ferry sank last night", "Nobody saw it happen", "Ask the lighthouse keeper", "Safe travels my friend", "Bring me some dry wood", "It will snow before dawn")
        val waits = ArrayList<Int>()
        var now: LiveGame.Word? = null
        var since = 0
        var first = -1
        run("hablar al pararse", 56) { at ->
            val t = at % 8_000
            speed = if (t < 3_000) 8f else 0f
            carry(at)
            // La mitad, con su cuadro; la otra, letras sueltas. Entre medias hay paradas en las que nadie dice nada.
            if (t == 3_000 && at / 8_000 % 3 != 2) { now = text(says[at / 8_000], 240, 430, loose = at / 8_000 % 2 == 1).also { game.words += it }; since = at; first = -1 }
            if (t == 7_000 && now != null) { game.words -= now!!; waits += first; now = null }
            now?.let { if (first < 0 && it.text in seen()) first = at - since }
        }
        report("hablar al pararse")
        println("SALVAJE al pararse: $waits")
        assertTrue("$waits", waits.none { it < 0 } && waits.count { it > 1_800 } <= 1)
    }
}
