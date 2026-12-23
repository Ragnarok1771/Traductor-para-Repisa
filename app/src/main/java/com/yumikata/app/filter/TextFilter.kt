package com.yumikata.app.filter

/**
 * Traductor 0.3.0: local context filters applied BEFORE sending text to the
 * translator and BEFORE painting a box.
 *
 * Rules are deliberately conservative: when a fragment is a stat label, a
 * time/date, a counter, a protected name or already Spanish, it is kept
 * untouched and no background is painted over it.
 */
object TextFilter {

    enum class Action { TRANSLATE, KEEP, REPLACE }

    data class Decision(
        val action: Action,
        val text: String,
        val reason: String,
    )

    data class GlossaryEntry(
        val source: String,
        val target: String,
        val keepOriginal: Boolean = false,
    )

    private val statsRegex = Regex(
        "^\\s*(HP|MP|ATK|ATQ|DEF|SPD|STR|DEX|INT|VIT|LV\\.?|Lv\\.?|Level|Nivel|Rango|Rank)\\s*[:.]?\\s*[-+]?\\d+(\\.\\d+)?(\\s*/\\s*\\d+)?\\s*$",
        RegexOption.IGNORE_CASE,
    )
    private val hpValueRegex = Regex(
        "^\\s*HP\\s*[:.]?\\s*(\\d+\\s*/\\s*\\d+)\\s*$",
        RegexOption.IGNORE_CASE,
    )
    private val fpsRegex = Regex("^\\s*\\d+(\\.\\d+)?\\s*FPS\\s*$", RegexOption.IGNORE_CASE)
    private val numericRegex = Regex("^\\s*[-+]?\\d+([.,]\\d+)?\\s*(%|％|/\\s*\\d+)?\\s*$")
    private val timeRegex = Regex(
        "^\\s*((A\\.?M\\.?|P\\.?M\\.?)\\s*\\d{1,2}(:\\d{2})?|\\d{1,2}(:\\d{2})?\\s*(A\\.?M\\.?|P\\.?M\\.?)|\\d{1,2}:\\d{2}(:\\d{2})?)\\s*$",
        RegexOption.IGNORE_CASE,
    )
    private val dateRegex = Regex(
        "^\\s*(\\d{1,4}[/.-]\\d{1,2}[/.-]\\d{1,4}|\\d{1,2}\\s+(Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)[a-z]*\\.?\\s*\\d{2,4})\\s*$",
        RegexOption.IGNORE_CASE,
    )
    private val punctuationOnly = Regex("^[\\p{Punct}\\p{S}\\s]+$")

    private val spanishAccents = Regex("[áéíóúüñ¿¡]")
    private val spanishWords = setOf(
        "el", "la", "los", "las", "un", "una", "unos", "unas", "de", "del", "que",
        "y", "en", "por", "para", "con", "sin", "se", "su", "sus", "no", "sí",
        "es", "son", "está", "están", "pero", "como", "más", "muy", "ya", "cuando",
        "hola", "gracias", "bienvenido", "bienvenida", "nuevo", "nueva", "nivel",
        "sígueme", "puedes", "quieres", "tienes", "voy", "vamos", "aquí", "ahora",
        "esto", "eso", "ese", "esa", "este", "esta", "soy", "eres", "somos",
    )
    private val englishWords = setOf(
        "the", "and", "you", "your", "are", "is", "am", "was", "were", "this", "that",
        "with", "for", "from", "have", "has", "not", "but", "will", "can", "ready",
        "level", "open", "close", "attack", "defend", "item", "quest", "save", "load",
        "player", "welcome", "hello", "thank", "thanks", "yes", "no", "start", "new",
        "game", "menu", "press", "talk", "use", "map", "shop", "help", "settings",
    )

    /** Parse editable glossary lines: `Source=Target`, `Source=Source` keeps the
     *  original, a bare `Name` keeps that name. Lines with `#` are comments. */
    fun parseGlossary(raw: String): List<GlossaryEntry> =
        raw.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .mapNotNull { line ->
                val eq = line.indexOf('=')
                if (eq > 0) {
                    val src = line.substring(0, eq).trim()
                    val dst = line.substring(eq + 1).trim()
                    if (src.isEmpty()) null
                    else GlossaryEntry(src, dst.ifEmpty { src }, keepOriginal = dst.isEmpty() || dst.equals(src, ignoreCase = true))
                } else {
                    GlossaryEntry(line, line, keepOriginal = true)
                }
            }
            .toList()

    private fun wholeWordMatches(text: String, term: String): Boolean {
        if (term.isBlank()) return false
        return Regex("(?<![\\p{L}\\p{N}_])" + Regex.escape(term) + "(?![\\p{L}\\p{N}_])", RegexOption.IGNORE_CASE)
            .containsMatchIn(text)
    }

    /** True when the text reads as Spanish with enough confidence to leave it
     *  untouched. Short words or a single name are not enough. */
    fun isProbablySpanish(text: String): Boolean {
        val words = Regex("[\\p{L}]+").findAll(text.lowercase()).map { it.value }.toList()
        if (words.isEmpty()) return false
        if (spanishAccents.containsMatchIn(text) && words.size >= 2) return true
        val es = words.count { it in spanishWords }
        val en = words.count { it in englishWords }
        val letters = text.count { it.isLetter() }
        if (letters < 4) return false
        return es >= 2 && es > en || (words.size >= 4 && es >= 1 && en == 0)
    }

    fun filter(
        raw: String,
        sourceLang: String,
        glossaryRaw: String = "",
        enabled: Boolean = true,
    ): Decision {
        val text = raw.trim()
        if (text.isEmpty()) return Decision(Action.KEEP, raw, "empty")
        if (punctuationOnly.matches(text)) return Decision(Action.KEEP, raw, "punctuation")
        if (!enabled) return Decision(Action.TRANSLATE, raw, "filter_off")

        val glossary = parseGlossary(glossaryRaw)
        // Protected name alone on the line -> keep exactly as-is, no box.
        val soloGlossary = glossary.firstOrNull {
            it.keepOriginal && it.source.equals(text, ignoreCase = true)
        }
        if (soloGlossary != null) return Decision(Action.KEEP, raw, "glossary_name")

        if (numericRegex.matches(text)) return Decision(Action.KEEP, raw, "number")
        if (fpsRegex.matches(text)) return Decision(Action.KEEP, raw, "fps")
        if (timeRegex.matches(text)) return Decision(Action.KEEP, raw, "time")
        if (dateRegex.matches(text)) return Decision(Action.KEEP, raw, "date")

        // HP 120/120 -> PS 120/120 (never CV). If the label survives as HP the
        // requirement allows keeping it; PS is the deterministic localization.
        val hp = hpValueRegex.matchEntire(text)
        if (hp != null) return Decision(Action.REPLACE, "PS " + hp.groupValues[1].replace(" ", ""), "hp_label")
        if (statsRegex.matches(text)) return Decision(Action.KEEP, raw, "stat_label")

        // Lines made only of glossary keep-names and punctuation/digits.
        if (glossary.any { it.keepOriginal } ) {
            var remainder = text
            for (g in glossary.filter { it.keepOriginal }) {
                remainder = remainder.replace(Regex(Regex.escape(g.source), RegexOption.IGNORE_CASE), " ")
            }
            if (remainder.replace(Regex("[\\p{Punct}\\s]+"), "").isEmpty()) {
                return Decision(Action.KEEP, raw, "glossary_only")
            }
        }

        if (sourceLang != "es" && isProbablySpanish(text)) {
            return Decision(Action.KEEP, raw, "already_spanish")
        }

        // A very short all-caps token with no lowercase or space is usually a
        // HUD label/acronym; translating individual letters produces garbage.
        if (text.length <= 4 && text.none { it.isLowerCase() } && text.any { it.isLetter() }) {
            return Decision(Action.TRANSLATE, raw, "short_label")
        }
        return Decision(Action.TRANSLATE, raw, "translate")
    }

    /** Restore glossary terms the engine may have altered. When the source
     *  line uses a glossary term and the engine left that term (or its target)
     *  out of the output, every whole-word occurrence of the source term in
     *  the output is replaced with the glossary target. Output that already
     *  contains the target is not touched. */
    fun applyGlossary(sourceRaw: String, translated: String, glossaryRaw: String): String {
        var out = translated
        val glossary = parseGlossary(glossaryRaw)
        for (g in glossary) {
            if (g.keepOriginal) continue
            if (!wholeWordMatches(sourceRaw, g.source)) continue
            if (out.contains(g.target, ignoreCase = true)) continue
            val pattern = Regex(
                "(?<![\\p{L}\\p{N}_])" + Regex.escape(g.source) + "(?![\\p{L}\\p{N}_])",
                RegexOption.IGNORE_CASE,
            )
            out = pattern.replace(out, g.target)
        }
        return out
    }
}
