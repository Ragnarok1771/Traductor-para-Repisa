package com.yumikata.app.ui

import androidx.annotation.ColorRes
import androidx.annotation.StyleRes
import com.yumikata.app.R

enum class ThemeMode(val storageKey: String) {
    SYSTEM("system"),
    DARK("dark"),
    LIGHT("light");

    companion object {
        // Yumikata: tema oscuro por defecto.
        val Default = DARK
        fun fromKey(key: String?): ThemeMode =
            values().firstOrNull { it.storageKey == key } ?: Default
    }
}

enum class AccentColor(
    @ColorRes val color: Int,
    @ColorRes val tint: Int,
    @StyleRes val overlay: Int,
) {
    Coral(R.color.pt_accent_coral, R.color.pt_accent_coral_tint,
        R.style.ThemeOverlay_PT_Accent_Coral),
    Amber(R.color.pt_accent_amber, R.color.pt_accent_amber_tint,
        R.style.ThemeOverlay_PT_Accent_Amber),
    Lime(R.color.pt_accent_lime, R.color.pt_accent_lime_tint,
        R.style.ThemeOverlay_PT_Accent_Lime),
    Mint(R.color.pt_accent_mint, R.color.pt_accent_mint_tint,
        R.style.ThemeOverlay_PT_Accent_Mint),
    Teal(R.color.pt_accent_teal, R.color.pt_accent_teal_tint,
        R.style.ThemeOverlay_PT_Accent_Teal),
    Aqua(R.color.pt_accent_aqua, R.color.pt_accent_aqua_tint,
        R.style.ThemeOverlay_PT_Accent_Aqua),
    Sky(R.color.pt_accent_sky, R.color.pt_accent_sky_tint,
        R.style.ThemeOverlay_PT_Accent_Sky),
    Steel(R.color.pt_accent_steel, R.color.pt_accent_steel_tint,
        R.style.ThemeOverlay_PT_Accent_Steel),
    Violet(R.color.pt_accent_violet, R.color.pt_accent_violet_tint,
        R.style.ThemeOverlay_PT_Accent_Violet),
    Orchid(R.color.pt_accent_orchid, R.color.pt_accent_orchid_tint,
        R.style.ThemeOverlay_PT_Accent_Orchid),
    Rose(R.color.pt_accent_rose, R.color.pt_accent_rose_tint,
        R.style.ThemeOverlay_PT_Accent_Rose);

    companion object {
        val Default = Violet

        /** Resolves a stored accent name back to an enum, falling back to [Default]. */
        fun byName(name: String?): AccentColor =
            values().firstOrNull { it.name.equals(name, ignoreCase = true) } ?: Default
    }
}
