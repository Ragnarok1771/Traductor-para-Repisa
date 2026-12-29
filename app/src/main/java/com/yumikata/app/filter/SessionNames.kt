package com.yumikata.app.filter

import android.graphics.Rect
import com.yumikata.app.OcrManager.OcrGroup
import kotlin.math.max

/**
 * Nombres propios que el propio juego delata, sin conocer el juego: la palabra que encabeza una
 * barra de salud, o la que encabeza diálogos distintos o aparece dentro de ellos. Solo en memoria
 * y para la sesión y el juego actuales; el glosario de la persona manda sobre lo que se deduce aquí.
 *
 * shortcut: solo nombres de una palabra en alfabeto latino, ampliar si hay casos reales que lo
 * pidan. El kana y los kanji los transcribe el motor o el glosario.
 */
object SessionNames {

    private const val KEEP = 300
    private var session = ""
    private val names = LinkedHashSet<String>()
    private val prepared = HashMap<String, TextFilter.Term>()
    /** Palabras con mayúscula vistas a mitad de frase. */
    private val spoken = LinkedHashSet<String>()
    /** Comienzos de los párrafos que ha encabezado cada etiqueta. */
    private val headed = HashMap<String, MutableSet<String>>()

    /** Los nombres como términos protegidos, menos los que [glossary] ya resuelve. */
    @Synchronized fun terms(glossary: List<TextFilter.Term>): List<TextFilter.Term> =
        names.filter { n -> glossary.none { it.source.equals(n, ignoreCase = true) } }
            .map { prepared.getOrPut(it) { TextFilter.Term(it, it, contextual = true) } }

    /** Aprende de una lectura; cambiar de juego, de idioma o de sesión ([key]) empieza de cero. */
    @Synchronized fun learn(key: String, groups: List<OcrGroup>) {
        if (key != session) {
            session = key
            listOf(names, spoken).forEach { it.clear() }
            headed.clear()
            prepared.clear()
        }
        val rows = groups.filter { it.angleDeg == 0f }.flatMap { g -> g.lines.map { it.text.trim() to it.bounds } }
        names += inCards(rows)
        val paragraphs = groups.filter { it.text.split(' ').size >= 5 && it.text.any(Char::isLowerCase) }
        for (p in paragraphs) MID_SENTENCE.findAll(p.text).forEach { spoken += it.value }
        for (g in groups) {
            val label = name(g.text)?.takeIf { g.lines.size == 1 } ?: continue
            val said = paragraphs.firstOrNull { it !== g && heads(g.bounds, it) } ?: continue
            val openings = headed.getOrPut(label) { LinkedHashSet() }.also { it += said.text.take(12) }
            if (label in spoken || openings.size > 1) names += label
        }
        for (set in listOf(names, spoken)) while (set.size > KEEP) set.remove(set.first())
        if (headed.size > KEEP) headed.clear()
    }

    @Synchronized fun reset() { session = "" }

    /** Una palabra con pinta de nombre; el nivel pegado («SPARKY L5») no cuenta. */
    private fun name(text: String): String? = LEVEL.replace(text.trim(), "").takeIf { NAME.matches(it) && !GameTerms.isKnown(it) }

    /** [label] está justo encima del párrafo y arranca cerca de donde arranca él. */
    private fun heads(label: Rect, p: OcrGroup): Boolean {
        val h = label.height()
        return p.bounds.top - label.bottom in -h / 3..(2.5f * h).toInt() && label.left in p.bounds.left - 4 * h..p.bounds.left + 6 * h
    }

    internal fun inCards(rows: List<Pair<String, Rect>>): List<String> {
        fun sameRow(a: Rect, b: Rect) = minOf(a.bottom, b.bottom) - max(a.top, b.top) > minOf(a.height(), b.height()) / 2
        // La salud puede venir en una pieza («HP 97/97») o en dos («HP», «97/97»).
        val health = rows.mapNotNull { (text, r) ->
            when {
                HEALTH.matches(text) -> r
                HEALTH_LABEL.matches(text) -> rows.firstOrNull { (t, v) ->
                    GAUGE.matches(t) && sameRow(r, v) && v.left - r.right in -r.height()..4 * r.height()
                }?.let { Rect(r).apply { union(it.second) } }
                else -> null
            }
        }
        return health.mapNotNull { bar ->
            val h = bar.height()
            rows.filter { (text, r) ->
                bar.top - r.bottom in -h / 2..2 * h && r.centerX() in bar.left - h..bar.right + h && r.height() < 2.5f * h &&
                    name(text) != null && rows.none { (t, v) -> t.all(Char::isDigit) && sameRow(r, v) && v.left > r.right }
            }.maxByOrNull { it.second.bottom }?.let { name(it.first) }
        }
    }

    private val NAME = Regex("\\p{Lu}[\\p{L}'’-]{1,13}")
    private val LEVEL = Regex("\\s*\\b(lv|lvl|l|nv|level)\\.?\\s*\\d{1,3}$", RegexOption.IGNORE_CASE)
    private val HEALTH_LABEL = Regex("(hp|ps|pv|lp|life|health|体力|生命)[:.]?", RegexOption.IGNORE_CASE)
    private val GAUGE = Regex("\\d{1,6}\\s*/\\s*(\\d{1,6})?")
    private val HEALTH = Regex("${HEALTH_LABEL.pattern}\\s*${GAUGE.pattern}", RegexOption.IGNORE_CASE)
    private val MID_SENTENCE = Regex("(?<=[\\p{Ll},;:] )\\p{Lu}\\p{Ll}[\\p{L}'’-]*")
}
