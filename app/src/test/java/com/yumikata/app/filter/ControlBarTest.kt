package com.yumikata.app.filter

import android.graphics.Rect
import com.yumikata.app.OcrManager.LineBox
import com.yumikata.app.OcrManager.OcrGroup
import com.yumikata.app.OcrManager.OcrResult
import com.yumikata.app.OcrManager.SymbolBox
import com.yumikata.app.filter.TextFilter.Action
import com.yumikata.app.ocr.core.OcrBox
import com.yumikata.app.ocr.paddle.PaddleOcrSession.DecodedChar
import com.yumikata.app.ocr.paddle.synthesizeCharBoxes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.math.abs

/** Barras de botones de cualquier juego: cada acción en su sitio, los botones intactos y las frases enteras. */
@RunWith(RobolectricTestRunner::class)
class ControlBarTest {

    private val h = 30

    /**
     * Un renglón con la geometría que dan los motores: `#` es un icono que no se leyó (solo queda su hueco) y lo demás
     * se lee tal cual. [exact]: cada letra con su caja, como ML Kit; si no, celdas a partir de su posición, como PaddleOCR.
     */
    private fun line(drawn: String, exact: Boolean, tilt: Float = 0f): Pair<LineBox, Map<Int, Float>> {
        val wide = drawn.any { it.code > 0x3000 && it.code < 0xa000 }
        var x = 0f
        val text = StringBuilder()
        val centers = ArrayList<Pair<Int, Float>>()
        for (c in drawn) when {
            c == '#' -> x += h * 1.4f
            c == ' ' -> { x += h * .3f; text.append(' ') }
            else -> {
                val w = h * if (c.code in 0x3000..0x9fff) 1f else if (c in "ilIjt1") .28f else if (c in "mwMW") .75f else .5f
                centers += text.length to x + w / 2
                text.append(c)
                x += w
            }
        }
        val bounds = Rect(0, 0, x.toInt(), h)
        val symbols = if (exact) centers.map { (at, c) ->
            val half = h * if (wide) .45f else .2f
            SymbolBox(text[at].toString(), Rect((c - half).toInt(), 0, (c + half).toInt(), h), at)
        } else synthesizeCharBoxes(centers.map { (at, c) -> DecodedChar(text[at].toString(), at, c / x) }, OcrBox.upright(bounds), false)
            .map { SymbolBox(it.text, it.box.bounds, it.charOffset) }
        return LineBox(text.toString(), bounds, 0, symbols = symbols, angleDeg = tilt) to centers.toMap()
    }

    private fun apply(vararg lines: LineBox, tilt: Float = 0f): OcrResult {
        val group = OcrGroup(lines.joinToString(" ") { it.text }, lines[0].bounds, lines = lines.toList(), angleDeg = tilt)
        return OcrFilter.apply(OcrResult(group.text, emptyList(), listOf(group))) { t -> if (t.none(Char::isLetter)) Action.KEEP else Action.TRANSLATE }!!
    }

    private fun bar(drawn: String, vararg labels: String, tilt: Float = 0f) {
        for (exact in listOf(true, false)) {
            val (line, centers) = line(drawn, exact, tilt)
            val out = apply(line, tilt = tilt)
            assertEquals("$drawn (letra a letra: $exact)", labels.toList(), out.groups.map { it.text })
            // Cada traducción cae sobre su acción, no repartida por la barra.
            var from = 0
            for (g in out.groups) {
                val at = line.text.indexOf(g.text, from)
                from = at + g.text.length
                val center = (centers.getValue(at) + centers.getValue(from - 1)) / 2
                assertTrue("$drawn: ${g.text} en ${g.bounds.exactCenterX()}, y va en $center", abs(g.bounds.exactCenterX() - center) <= h * .5f)
            }
            for (a in out.groups) for (k in out.keptBounds) assertTrue(
                "$drawn: ${a.text} ${a.bounds} tapa un botón $k", minOf(a.bounds.right, k.right) - maxOf(a.bounds.left, k.left) <= h * .35f,
            )
        }
    }

    private fun whole(text: String) {
        for (exact in listOf(true, false)) assertEquals(text, listOf(text.replace("#", "")), apply(line(text, exact).first).groups.map { it.text })
    }

    @Test fun `iconos separados`() {
        bar("# Menu   # Memo   # Photo Mode", "Menu", "Memo", "Photo Mode")
        bar("Ⓐ Confirm   Ⓑ Back   Ⓨ Sort", "Confirm", "Back", "Sort")
        bar("L1 Previous   R1 Next", "Previous", "Next")
        bar("B Back   A Confirm", "Back", "Confirm")
    }

    @Test fun `iconos pegados y palabras juntas`() {
        bar("#Menu#Memo#Photo Mode#Run On#Gathering Tools#Event Log", "Menu", "Memo", "Photo Mode", "Run On", "Gathering Tools", "Event Log")
        bar("△Details□Sort○Cancel✕Accept", "Details", "Sort", "Cancel", "Accept")
        bar("XGathering Tools#Event Log", "Gathering Tools", "Event Log")
    }

    @Test fun `etiquetas largas, todo en mayusculas y todo en minusculas`() {
        bar("Ⓐ Change Equipped Weapon Set   Ⓑ Back", "Change Equipped Weapon Set", "Back")
        bar("#Open the World Map#Close", "Open the World Map", "Close")
        bar("#MENU#PHOTO MODE#EVENT LOG", "MENU", "PHOTO MODE", "EVENT LOG")
        bar("#menu#photo mode#event log", "menu", "photo mode", "event log")
        bar("Ⓐ confirm   Ⓑ back", "confirm", "back")
    }

    @Test fun `japones, con botones leidos y sin leer`() {
        bar("Ⓐ決定 Ⓑ戻る", "決定", "戻る")
        bar("Aきめる Bもどる", "きめる", "もどる")
        bar("#メニュー#写真モード#採集道具", "メニュー", "写真モード", "採集道具")
        bar("○決定　×キャンセル　△詳細", "決定", "キャンセル", "詳細")
    }

    @Test fun `teclado, raton, gatillos y combinaciones`() {
        bar("Esc Close   Tab Inventory   F1 Help", "Close", "Inventory", "Help")
        bar("LMB Attack   RMB Block", "Attack", "Block")
        bar("ZL Aim   ZR Shoot", "Aim", "Shoot")
        bar("L + R Reset   ↑↓ Move", "Reset", "Move")
    }

    @Test fun `un poco inclinada, y en cualquier cantidad`() {
        bar("#Menu#Memo#Photo Mode", "Menu", "Memo", "Photo Mode", tilt = 2f)
        for (n in 2..8) (1..n).map { "Option" + "abcdefgh"[it - 1] }.let { bar(it.joinToString("") { o -> "#$o" }, *it.toTypedArray()) }
    }

    @Test fun `en vertical, cada renglon con su boton`() {
        val rows = listOf("Ⓐ Confirm", "Ⓑ Back", "Ⓧ Sort").mapIndexed { i, t ->
            line(t, true).first.let { l -> l.copy(bounds = Rect(l.bounds).apply { offset(0, i * 40) }, symbols = l.symbols.map { it.copy(bounds = Rect(it.bounds).apply { offset(0, i * 40) }) }) }
        }
        val out = apply(*rows.toTypedArray())
        assertEquals(listOf("Confirm", "Back", "Sort"), out.groups.map { it.text })
        assertEquals(listOf(0, 40, 80), out.groups.map { it.bounds.top })
    }

    @Test fun `una frase no se parte`() {
        for (t in listOf(
            "Press X to open the door", "Press # to jump over the wall", "I think A Rank hunters are here",
            "The McDonald farm is north of here", "A Knight rests by the old bridge", "Use L and R to turn the camera",
            "Talk to JoAnn about the missing sheep", "Xボタンで決定できます", "Aを押してください", "新しい武器を手に入れた",
            "Kurken Island Harbor District", "You found 3 potions and 12 gold coins",
        )) whole(t)
    }
}
