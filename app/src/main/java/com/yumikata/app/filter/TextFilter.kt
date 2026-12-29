package com.yumikata.app.filter

import java.text.Normalizer
import kotlin.math.abs

/**
 * Filtro de contexto: decide, línea a línea y sin red, qué textos del juego no
 * deben traducirse (cifras, horas, estadísticas del emulador, nombres
 * protegidos, texto que ya está en español) y cuáles se resuelven con el
 * glosario sin preguntar a ningún motor.
 */
object TextFilter {

    enum class Action { TRANSLATE, KEEP, REPLACE }

    data class Decision(val action: Action, val text: String)

    /** Qué familias de texto se dejan intactas. */
    data class Rules(
        val numbers: Boolean = true,
        val times: Boolean = true,
        val spanish: Boolean = true,
        /** El juego está en inglés: ahí una o dos letras que no son palabra son un icono o un resto. */
        val english: Boolean = false,
    )

    /** [aliases]: traducciones erróneas conocidas que se cambian por [target].
     *  [contextual]: nombre deducido por [SessionNames], que puede ser también una
     *  palabra corriente («Hope»), así que solo cuenta donde se usa como nombre. */
    data class Term(
        val source: String, val target: String, val aliases: List<String> = emptyList(), val contextual: Boolean = false,
    ) {
        val isName: Boolean get() = source.equals(target, ignoreCase = true)
        internal val regex: Regex by lazy {
            val word = Regex.escape(source)
            if (contextual) Regex("(?<=[\\p{L}\\p{N},;:] )$word(?![\\p{L}_])|^\\s*$word(?=\\s*(?:[,.!?…'’\\d]|\\w{1,3}\\.?\\s?\\d|$))")
            else wordRegex(source)
        }
        private val targetRegex: Regex by lazy { wordRegex(target) }

        /** Buscar las letras cuesta mucho menos que la expresión, y casi ningún término está en casi ningún texto. */
        internal fun isIn(text: String, lowercase: String = text.lowercase()) = sought in lowercase && regex.containsMatchIn(text)
        internal fun isAnsweredIn(text: String) = targetRegex.containsMatchIn(text)
        private val sought = source.lowercase()
    }

    /** El último glosario, ya preparado. La llave es su texto entero: editarlo o cambiar de juego lo prepara de nuevo. */
    @Volatile private var prepared: Pair<String, List<Term>> = "" to emptyList()

    /** `HP=PS`, `HP=PS|CV|PV` (si el motor escribe CV o PV, se corrige a PS) o
     *  `Ryza` (nombre protegido). Las líneas con `#` son comentarios. */
    fun parseGlossary(raw: String): List<Term> {
        prepared.let { (text, terms) -> if (text == raw) return terms }
        return parse(raw).also { prepared = raw to it }
    }

    private fun parse(raw: String): List<Term> = raw.lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") }
        .mapNotNull { line ->
            val source = line.substringBefore('=').trim()
            val targets = line.substringAfter('=', source).split('|').map { it.trim() }.filter { it.isNotEmpty() }
            if (source.isEmpty()) null
            else Term(source, targets.firstOrNull() ?: source, targets.drop(1))
        }
        .distinctBy { it.source.lowercase() }
        .sortedByDescending { it.source.length }
        .toList()

    private const val CJK = "々\\u3040-\\u30ff\\u3400-\\u9fff\\uff66-\\uff9f"

    private val CJK_CHAR = Regex("[$CJK]")

    /** Límites de palabra solo donde el término empieza o acaba en alfabeto
     *  con espacios: el japonés no los tiene. */
    private fun wordRegex(term: String): Regex {
        fun spaced(c: Char) = c.isLetterOrDigit() && !CJK_CHAR.matches(c.toString())
        val before = if (spaced(term.first())) "(?<![\\p{L}_&&[^$CJK]])" else ""
        val after = if (spaced(term.last())) "(?![\\p{L}_&&[^$CJK]])" else ""
        return Regex(before + Regex.escape(term) + after, RegexOption.IGNORE_CASE)
    }

    private val TOKEN = Regex("\\d+(?:[.,:/]\\d+)*|[$CJK]+|\\p{L}[\\p{L}'’]*")
    private val STAT_WORDS = setOf(
        "hp", "mp", "sp", "tp", "ap", "cp", "xp", "exp", "atk", "atq", "def", "spd", "str", "dex", "int", "vit", "agi",
        "luk", "mag", "lv", "lvl", "level", "nivel", "niv", "rank", "rango", "no", "x", "l", "nv", "レベル",
        "fps", "vps", "ms", "cpu", "gpu", "ram", "mb", "gb", "mhz", "ghz", "hz", "p", "speed", "frame", "frametime", "vulkan",
        "opengl", "k", "m", "kg", "pt", "pts", "g", "円",
    )
    /** Siglas que valen igual en español aunque el OCR lea la cifra aparte. */
    private val LONE_LABELS = setOf("lv", "lvl", "exp", "xp", "atk", "spd", "fps", "vps")
    /** Las palabras inglesas de una o dos letras que sí pueden ir solas en una etiqueta. */
    private val SHORT_WORDS = setOf(
        "am", "an", "as", "at", "be", "by", "do", "go", "he", "hi", "if", "in", "is", "it", "me", "my", "no", "of", "oh", "ok",
        "on", "or", "so", "to", "up", "us", "we",
    )
    /** De ellas, las que un menú sí pone solas. Las demás («We», «Us», «In») solas son un icono mal leído. */
    private val SHORT_LABELS = setOf("ok", "no", "go", "on", "up", "hi", "do", "oh")

    /**
     * Si [text], que está solo en su sitio de la pantalla, es un icono que se leyó como palabra. [confidence]: la del lector, o negativa si
     * no la da. [ratio]: el alto entre el ancho; dos letras no son nunca mucho más altas que anchas. Con un signo es una frase cortada.
     */
    fun isGhost(text: String, confidence: Float, ratio: Float): Boolean {
        val word = text.trim().lowercase()
        if (word.length > 2 || word !in SHORT_WORDS) return false
        return word !in SHORT_LABELS || confidence in 0f..GHOST_CONFIDENCE || ratio > 1.6f
    }

    private const val GHOST_CONFIDENCE = 0.75f
    private val TIME_WORDS = setOf(
        "am", "pm", "a", "h", "s", "min", "sec", "hrs", "utc", "at",
        "jan", "january", "feb", "february", "mar", "march", "apr", "april", "may", "jun", "june", "jul", "july",
        "aug", "august", "sep", "sept", "september", "oct", "october", "nov", "november", "dec", "december",
        "mon", "monday", "tue", "tuesday", "wed", "wednesday", "thu", "thursday", "fri", "friday", "sat", "saturday",
        "sun", "sunday", "st", "nd", "rd", "th", "年", "月", "日", "時", "分", "秒", "午前", "午後",
    )

    fun decide(raw: String, glossary: List<Term>, rules: Rules, targetLang: String = "es"): Decision {
        val text = Normalizer.normalize(raw, Normalizer.Form.NFKC).trim()
        if (text.none { it.isLetterOrDigit() }) return Decision(Action.KEEP, raw)

        // Los términos del glosario salen primero; lo que quede decide.
        var rest = text
        var lowercase = rest.lowercase()
        var replaced = text
        var hasName = false
        var hasTerm = false
        for (term in glossary) {
            if (!term.isIn(rest, lowercase)) continue
            val regex = term.regex
            rest = regex.replace(rest, " ")
            lowercase = rest.lowercase()
            if (term.isName) hasName = true
            else {
                hasTerm = true
                val before = replaced
                // El japonés pega la cifra al término («攻撃力35»); el español no.
                replaced = regex.replace(before) { m ->
                    val left = if (before.getOrNull(m.range.first - 1)?.isLetterOrDigit() == true) " " else ""
                    val right = if (before.getOrNull(m.range.last + 1)?.isLetterOrDigit() == true) " " else ""
                    left + term.target + right
                }
            }
        }
        val tokens = TOKEN.findAll(rest).map { it.value.lowercase() }.toList()
        val hasDigit = rest.any { it.isDigit() }
        val isTime = tokens.any { it in TIME_WORDS && it.length > 1 || ':' in it || it.count { c -> c == '/' } == 2 }
        // «Rank S»: tras la palabra de rango, una letra suelta vale como cifra.
        val ranked = tokens.size == 2 && tokens[0] in setOf("rank", "rango") && tokens[1].length == 1
        val onlyData = tokens.all { it[0].isDigit() || it in STAT_WORDS || it in TIME_WORDS } || ranked
        val dataAllowed = if (isTime) rules.times else rules.numbers

        if (onlyData) {
            if (hasTerm && (tokens.isEmpty() || dataAllowed)) return Decision(Action.REPLACE, replaced)
            if (hasName && tokens.isEmpty()) return Decision(Action.KEEP, raw)
            val lone = tokens.singleOrNull()?.let { it in LONE_LABELS || it == "am" || it == "pm" } ?: false
            if ((hasDigit || ranked || lone) && dataAllowed) {
                return Decision(Action.KEEP, raw)
            }
        }
        val letters = text.filter { it.isLetterOrDigit() }
        val lone = letters.length == 1 && letters[0].code < 0x3000
        val remains = rules.english && !hasTerm && letters.length <= 5 &&
            tokens.all { it[0].isDigit() || it.length <= 2 && it[0].code < 0x250 && it !in SHORT_WORDS }
        if (lone || remains) return Decision(Action.KEEP, raw)
        if (rules.spanish && targetLang == "es" && isProbablySpanish(text)) return Decision(Action.KEEP, raw)
        return Decision(Action.TRANSLATE, raw)
    }

    /** La traducción que no necesita motor: el glosario o, en español, la terminología común. */
    fun direct(text: String, glossary: List<Term>, targetLang: String): String? {
        val decision = decide(text, glossary, Rules(), targetLang)
        val out = when {
            decision.action == Action.REPLACE -> decision.text
            // Una corrección de la persona sobre parte de la etiqueta también manda.
            targetLang == "es" -> GameTerms.find(text)?.takeIf { known ->
                glossary.none { it.isIn(text) && !it.isAnsweredIn(known) }
            }
            else -> null
        } ?: return null
        val letters = text.filter { it.isLetter() }
        return if (letters.length > 3 && letters.all { it.isUpperCase() }) out.uppercase() else out
    }

    private val SPANISH = setOf(
        "el", "la", "los", "las", "un", "una", "unos", "unas", "de", "del", "que", "y", "en", "por", "para", "con", "sin",
        "se", "su", "sus", "sí", "es", "son", "está", "están", "pero", "como", "más", "muy", "ya", "cuando", "hola",
        "gracias", "nuevo", "nueva", "puedes", "quieres", "tienes", "voy", "vamos", "aquí", "ahora", "esto", "eso",
        "ese", "esa", "este", "esta", "soy", "eres", "somos", "al", "lo", "te", "me", "tu", "mi",
    )
    private val ENGLISH = setOf(
        "the", "and", "you", "your", "are", "is", "am", "was", "were", "this", "that", "with", "for", "from", "have",
        "has", "not", "but", "will", "can", "to", "of", "in", "it", "i", "we", "they", "he", "she", "my", "do", "be",
    )

    private val WORD = Regex("\\p{L}+")

    /** Un nombre propio o una palabra suelta nunca bastan para darlo por español. */
    fun isProbablySpanish(text: String): Boolean {
        val words = WORD.findAll(text.lowercase()).map { it.value }.toList()
        if (words.size < 2) return false
        val es = words.count { it in SPANISH }
        val en = words.count { it in ENGLISH }
        if (text.any { it in "¿¡ñ" }) return en <= es
        return es >= 2 && es > en || es == 1 && en == 0 && text.any { it in "áéíóú" }
    }

    /** Nombres protegidos de [source] que no aparecen en [translated]. */
    fun lostNames(source: String, translated: String, glossary: List<Term>): List<String> = glossary.filter {
        it.isName && it.isIn(source) && !it.isAnsweredIn(translated)
    }.map { it.source }

    /** Corrige la salida del motor: términos del glosario sin traducir o mal
     *  traducidos, y nombres protegidos que el motor deformó («Ryza» → «Riza»). */
    fun applyGlossary(source: String, translated: String, glossary: List<Term>): String {
        var out = translated
        for (term in glossary) {
            if (!term.isIn(source) || term.isAnsweredIn(out)) continue
            if (term.isName) {
                val close = Regex("\\p{Lu}[\\p{L}'’]*").findAll(out)
                    .firstOrNull { isNearMiss(it.value, term.source) && !source.contains(it.value) }
                if (close != null) out = out.replaceRange(close.range, term.target)
                else term.aliases.forEach { out = wordRegex(it).replace(out, Regex.escapeReplacement(term.target)) }
            } else {
                for (wrong in listOf(term.source) + term.aliases) {
                    out = wordRegex(wrong).replace(out) { m ->
                        // «¿Quieres ahorrar?» → «guardar», sin mayúscula; las siglas (PS) no se tocan.
                        val lower = m.value[0].isLowerCase() && term.target.drop(1).any { it.isLowerCase() }
                        if (lower) term.target.replaceFirstChar { it.lowercase() } else term.target
                    }
                }
            }
        }
        return out
    }

    /** Como mucho una letra distinta en nombres cortos y dos en largos. */
    private fun isNearMiss(a: String, b: String): Boolean {
        val limit = if (b.length < 7) 1 else 2
        if (b.length < 3 || abs(a.length - b.length) > limit) return false
        var row = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val next = IntArray(b.length + 1)
            next[0] = i
            for (j in 1..b.length) {
                val same = a[i - 1].equals(b[j - 1], ignoreCase = true)
                next[j] = minOf(row[j] + 1, next[j - 1] + 1, row[j - 1] + if (same) 0 else 1)
            }
            row = next
        }
        return row[b.length] <= limit
    }
}
