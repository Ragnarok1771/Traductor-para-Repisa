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
abstract class PlayScenes(private val name: String, clean: Boolean) {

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
        val until = HashMap<String, Int>()
        var stale = 0
        private var last = emptySet<String>()

        fun note(at: Int) {
            val there = game.words.map { it.text }.toSet()
            for (t in there) since.putIfAbsent(t, at)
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
            Log2(log.shownAt.values.toList(), log.since.keys.filter { it !in log.shownAt }, log.turns.values.sumOf { it - 1 }, log.stale), seconds,
        ).also { println("PARTIDA [$name] $what: $it") }
    }

    protected val hud get() = listOf(text("Harbor Town", 30, 24), text("Find the old lighthouse", 660, 24, loose = true))

    protected fun begin(words: List<LiveGame.Word> = hud) {
        play()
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
        val r = run("explorar sin texto nuevo", 60) { at -> speed = if (at / 1_000 % 12 < 10) 9f else 0f }
    }

    @Test fun `andar despacio y a saltos`() {
        begin()
        val r = run("andar despacio", 40) { at -> speed = listOf(2f, 4f, 0f, 6f, 1f)[at / 2_000 % 5] }
    }
}

class PlayFightTest(name: String, clean: Boolean) : PlayScenes(name, clean) {
    @Test fun `recoger objetos mientras se camina`() {
        begin()
        speed = 7f
        val names = listOf("Ashen Sand", "Soft Clay", "Bright Feather", "Iron Nugget", "Sweet Berry", "Dry Branch", "Blue Flower", "Round Pebble", "Thick Hide", "Sea Salt")
        var notes = emptyList<LiveGame.Word>()
        val r = run("recoger objetos", 40) { at ->
            if (at % 4_000 == 0) { game.press(); game.words -= notes.toSet(); notes = listOf(text(names[at / 4_000], 40, 300, loose = at % 8_000 == 0)); game.words += notes }
            if (at % 4_000 == 2_500) { game.words -= notes.toSet(); notes = emptyList() }
        }
    }

    @Test fun `combate con efectos`() {
        begin(hud + listOf(text("Quick Strike", 760, 440), text("Guard Break", 760, 480)))
        speed = 5f
        fight = true
        var say: LiveGame.Word? = null
        val r = run("combate", 40) { at ->
            speed = if (at / 700 % 2 == 0) 11f else 3f
            if (at % 8_000 == 3_000) say = text("Watch out behind you ${"abcde"[at / 8_000]}", 300, 90, loose = true).also { game.words += it }
            if (at % 8_000 == 6_000) say?.let { game.words -= it }
        }
    }
}

class PlayTalkTest(name: String, clean: Boolean) : PlayScenes(name, clean) {
    @Test fun `subtitulos sobre una escena que no para`() {
        begin(emptyList())
        speed = 6f
        val lines = listOf("We should leave before dawn", "Nobody knows that road", "Then we will be the first", "Stay close to the river", "I hear something out there", "Keep walking and be quiet")
        var now: LiveGame.Word? = null
        val r = run("subtítulos", 36) { at ->
            if (at % 6_000 == 500) now = text(lines[at / 6_000], 300, 470, loose = true).also { game.words += it }
            if (at % 6_000 == 4_500) now?.let { game.words -= it }
        }
    }

    @Test fun `conversacion automatica con la camara en marcha`() {
        begin()
        speed = 3f
        val lines = listOf("The boat leaves at noon today", "You had better hurry then", "I packed your things already", "Thank you for everything", "Come back in one piece")
        val who = text("Old Sailor", 200, 400)
        var now: LiveGame.Word? = null
        val r = run("conversación", 25) { at ->
            if (at == 0) game.words += who
            if (at % 5_000 == 0) { now?.let { game.words -= it }; now = text(lines[at / 5_000], 200, 440).also { game.words += it } }
        }
    }

    @Test fun `abrir y cerrar el inventario en plena marcha`() {
        begin()
        var menu = emptyList<LiveGame.Word>()
        val r = run("inventario en marcha", 30) { at ->
            val open = at / 5_000 % 2 == 1
            speed = if (open) 0f else 8f
            if (at % 10_000 == 5_000) { game.press(); menu = List(6) { text("Item number ${'a' + it}${at / 10_000}", 340, 90 + it * 52) }; game.words += menu }
            if (at % 10_000 == 0) { game.press(); game.words -= menu.toSet() }
        }
    }
}
