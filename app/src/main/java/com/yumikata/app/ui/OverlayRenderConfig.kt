package com.yumikata.app.ui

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
 * @property bgOpacityPercent [Prefs.overlayBgOpacityPercent]: 100 keeps the
 *   sampled box color, lower values make the box more transparent.
 * @property textColorOverride manual text color (ARGB), or null to use the
 *   sampled/adapted color.
 * @property bgColorOverride manual box color (ARGB), or null to use the
 *   sampled/adapted color.
 */
data class OverlayRenderConfig(
    val verticalTextTarget: Boolean = false,
    val verticalTextStackable: Boolean = false,
    val verticalGrowEnabled: Boolean = false,
    val minTextSp: Int = Prefs.OVERLAY_MIN_TEXT_SP_DEFAULT,
    val bgOpacityPercent: Int = 100,
    val textColorOverride: Int? = null,
    val bgColorOverride: Int? = null,
) {
    companion object {
        /** A Latin-like target with every optional behaviour off. */
        val DEFAULT = OverlayRenderConfig()

        fun textColorFor(preset: String): Int? = when (preset) {
            "white" -> 0xFFFFFFFF.toInt()
            "yellow" -> 0xFFFFEB3B.toInt()
            "cyan" -> 0xFF00E5FF.toInt()
            else -> null
        }

        fun bgColorFor(preset: String): Int? = when (preset) {
            "black" -> 0xFF000000.toInt()
            "navy" -> 0xFF101840.toInt()
            "gray" -> 0xFF303030.toInt()
            else -> null
        }

        fun from(prefs: Prefs) = OverlayRenderConfig(
            verticalTextTarget = targetSupportsVerticalText(prefs.targetLang),
            verticalTextStackable = stackableTargetScript(prefs.targetLang),
            verticalGrowEnabled = prefs.verticalTextGrow,
            minTextSp = prefs.overlayMinTextSp,
            bgOpacityPercent = prefs.overlayBgOpacityPercent,
            textColorOverride = textColorFor(prefs.overlayTextColorPreset),
            bgColorOverride = bgColorFor(prefs.overlayBgColorPreset),
        )
    }
}
