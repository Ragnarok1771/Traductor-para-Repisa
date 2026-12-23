package com.yumikata.app.ui

import android.graphics.Typeface
import com.yumikata.app.Prefs
import com.yumikata.app.language.stackableTargetScript
import com.yumikata.app.language.targetSupportsVerticalText

/**
 * The user settings a [TranslationOverlayView] renders with, fixed when the
 * view is built. One value instead of loose constructor flags so every place
 * that builds an overlay derives it the same way ([from]), and so the live
 * overlay's reuse guard compares all of it at once: a setting added here can't
 * be forgotten at a construction site or silently reused from a stale view.
 *
 * @property verticalTextTarget the target language is written vertically
 *   ([targetSupportsVerticalText]): its vertical boxes stack upright.
 * @property verticalTextStackable the target script can stack as upright cells
 *   ([stackableTargetScript]); gates STACK_UPRIGHT for non-CJK targets.
 * @property verticalGrowEnabled [Prefs.verticalTextGrow].
 * @property minTextSp [Prefs.overlayMinTextSp]; at
 *   [Prefs.OVERLAY_MIN_TEXT_SP_DEFAULT] the layout is exactly the historical one.
 * @property maxTextSp techo del tamaño; con tamaño manual es el elegido.
 * @property bgOpacityPercent opacidad de la caja. Sin efecto en modo pinhole,
 *   que distingue el juego de la caja gracias a que esta es opaca.
 * @property textColorOverride color fijo del texto, o nulo para el del juego.
 * @property bgColorOverride color fijo de la caja, o nulo para el del juego.
 * @property offsetXDp desplazamiento del texto; la caja crece hacia ese lado y
 *   sigue tapando el original.
 */
data class OverlayRenderConfig(
    val verticalTextTarget: Boolean = false,
    val verticalTextStackable: Boolean = false,
    val verticalGrowEnabled: Boolean = false,
    val minTextSp: Int = Prefs.OVERLAY_MIN_TEXT_SP_DEFAULT,
    val maxTextSp: Int = 200,
    val bgOpacityPercent: Int = 100,
    val textColorOverride: Int? = null,
    val bgColorOverride: Int? = null,
    val font: String = "sans-serif",
    val bold: Boolean = true,
    val outlineDp: Int = 1,
    val shadow: Boolean = false,
    val marginDp: Int = 3,
    val cornerDp: Int = 0,
    val align: String = "auto",
    val offsetXDp: Int = 0,
    val offsetYDp: Int = 0,
) {
    val typeface: Typeface
        get() = Typeface.create(font, if (bold) Typeface.BOLD else Typeface.NORMAL)

    companion object {
        /** A Latin-like target with every optional behaviour off. */
        val DEFAULT = OverlayRenderConfig()

        /** Colores fijos que ofrecen los ajustes; «auto» no está: no fija ninguno. */
        val COLORS: Map<String, Int> = mapOf(
            "white" to 0xFFFFFFFF.toInt(),
            "yellow" to 0xFFFFEB3B.toInt(),
            "cyan" to 0xFF00E5FF.toInt(),
            "green" to 0xFF7CFC8A.toInt(),
            "black" to 0xFF000000.toInt(),
            "gray" to 0xFF303030.toInt(),
            "navy" to 0xFF101840.toInt(),
            "purple" to 0xFF2A1840.toInt(),
        )

        fun from(prefs: Prefs) = OverlayRenderConfig(
            verticalTextTarget = targetSupportsVerticalText(prefs.targetLang),
            verticalTextStackable = stackableTargetScript(prefs.targetLang),
            verticalGrowEnabled = prefs.verticalTextGrow,
            // Un tamaño manual pide sitio como lo pediría un mínimo, y además es el techo.
            minTextSp = prefs.overlayTextSizeSp.takeIf { it > 0 } ?: prefs.overlayMinTextSp,
            maxTextSp = prefs.overlayTextSizeSp.takeIf { it > 0 } ?: 200,
            bgOpacityPercent = prefs.overlayBgOpacityPercent,
            textColorOverride = COLORS[prefs.overlayTextColorPreset],
            bgColorOverride = COLORS[prefs.overlayBgColorPreset],
            font = prefs.overlayFont,
            bold = prefs.overlayBold,
            outlineDp = prefs.overlayOutlineDp,
            shadow = prefs.overlayShadow,
            marginDp = prefs.overlayMarginDp,
            cornerDp = prefs.overlayCornerDp,
            align = prefs.overlayAlign,
            offsetXDp = prefs.overlayOffsetXDp,
            offsetYDp = prefs.overlayOffsetYDp,
        )
    }
}
