package com.yumikata.app

import com.yumikata.app.ocr.core.FlowGraphStrategy

/** Cómo se reparten en bloques los renglones que lee el OCR. */
enum class Grouping(internal val strategy: FlowGraphStrategy?) {
    AUTO(null),

    /** Cada renglón es un botón o una fila, salvo que siga la frase del anterior. */
    ROWS(FlowGraphStrategy(listAlways = true)),

    /** Los renglones seguidos son un mismo párrafo. */
    PARAGRAPHS(FlowGraphStrategy(listEnabled = false)),
}

/**
 * Juegos de ajustes para cada clase de pantalla, todos sobre el mismo sistema. Elegir uno es opcional:
 * [AUTO] vale para un juego desconocido. No tocan el rendimiento, que se elige aparte. El modo
 * activo se deduce de los ajustes, así que cambiar uno a mano es estar en «Personalizado».
 */
enum class ReadingMode(val title: String, val summary: String, private val set: Settings?) {
    AUTO("Automático", "Distingue menús, diálogos y datos por sí solo.", Settings()),
    MENUS("Menús e inventarios", "Cada renglón se traduce por separado, con el tamaño y el sitio del original.", Settings(Grouping.ROWS)),
    DIALOGUE("Diálogos y novelas visuales", "Une los renglones seguidos en una sola frase.", Settings(Grouping.PARAGRAPHS)),
    SUBTITLES(
        "Subtítulos", "Frases unidas, centradas y con más contorno sobre un fondo algo transparente.",
        Settings(Grouping.PARAGRAPHS, outline = 2, opacity = 70, align = "center"),
    ),
    RETRO("Retro", "Letra de píxeles sin contorno, para juegos antiguos.", Settings(font = "pixel", outline = 0)),
    CUSTOM("Personalizado", "Tus propios ajustes de letra, cuadro y agrupación.", null);

    private data class Settings(
        val grouping: Grouping = Grouping.AUTO, val font: String = "sans-serif", val outline: Int = 1,
        val opacity: Int = 100, val align: String = "auto",
    ) {
        fun write(p: Prefs) {
            p.grouping = grouping
            p.overlayFont = font
            p.overlayOutlineDp = outline
            p.overlayBgOpacityPercent = opacity
            p.overlayAlign = align
        }
    }

    fun apply(prefs: Prefs) {
        val now = read(prefs)
        // Los ajustes propios se guardan al salir de ellos, para poder volver.
        if (of(prefs) == CUSTOM) prefs.customMode = with(now) { "$grouping|$font|$outline|$opacity|$align" }
        val next = set ?: prefs.customMode.split("|").takeIf { it.size == 5 }?.let { (g, font, outline, opacity, align) ->
            Settings(Grouping.entries.firstOrNull { it.name == g } ?: Grouping.AUTO, font, outline.toIntOrNull() ?: 1, opacity.toIntOrNull() ?: 100, align)
        }
        next?.write(prefs)
    }

    companion object {
        private fun read(p: Prefs) = Settings(p.grouping, p.overlayFont, p.overlayOutlineDp, p.overlayBgOpacityPercent, p.overlayAlign)

        fun of(prefs: Prefs): ReadingMode = read(prefs).let { now -> entries.firstOrNull { it.set == now } ?: CUSTOM }
    }
}
