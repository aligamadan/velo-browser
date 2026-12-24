package com.velo.browser

import android.graphics.Color

data class VeloTheme(
    val id: String,
    val nameAr: String,
    val nameEn: String,
    val isLight: Boolean,
    val bg: Int,
    val bgAlt: Int,
    val surface: Int,
    val border: Int,
    val text: Int,
    val textMuted: Int,
    val accent: Int,
    val success: Int = Color.parseColor("#22C55E"),
    val danger: Int = Color.parseColor("#EF4444")
)

object ThemeManager {
    val presets = listOf(
        VeloTheme("Graphite", "جرافيت", "Graphite", false,
            Color.parseColor("#1C1C1E"), Color.parseColor("#141416"),
            Color.parseColor("#252528"), Color.parseColor("#323236"),
            Color.parseColor("#EDEDEF"), Color.parseColor("#94949B"),
            Color.parseColor("#3B82F6")),
        VeloTheme("Paper", "فاتح نقي", "Paper Light", true,
            Color.parseColor("#FFFFFF"), Color.parseColor("#F3F3F5"),
            Color.parseColor("#F7F7F9"), Color.parseColor("#DCDCE2"),
            Color.parseColor("#18181B"), Color.parseColor("#63636B"),
            Color.parseColor("#2563EB")),
        VeloTheme("Charcoal", "فحمي دافئ", "Warm Charcoal", false,
            Color.parseColor("#1A1918"), Color.parseColor("#121110"),
            Color.parseColor("#242220"), Color.parseColor("#332F2C"),
            Color.parseColor("#F0ECE8"), Color.parseColor("#9D958E"),
            Color.parseColor("#E07A5F")),
        VeloTheme("Slate", "رمادي أزرق", "Slate", false,
            Color.parseColor("#181B20"), Color.parseColor("#111418"),
            Color.parseColor("#21252C"), Color.parseColor("#2D333D"),
            Color.parseColor("#E6EAF0"), Color.parseColor("#8A94A3"),
            Color.parseColor("#38BDF8")),
        VeloTheme("Nord", "نورد", "Nord", false,
            Color.parseColor("#2E3440"), Color.parseColor("#242933"),
            Color.parseColor("#3B4252"), Color.parseColor("#434C5E"),
            Color.parseColor("#ECEFF4"), Color.parseColor("#A0A8B7"),
            Color.parseColor("#88C0D0")),
        VeloTheme("Forest", "أخضر هادئ", "Forest", false,
            Color.parseColor("#161B18"), Color.parseColor("#101412"),
            Color.parseColor("#1F2622"), Color.parseColor("#2C3630"),
            Color.parseColor("#E8F0EB"), Color.parseColor("#8FA196"),
            Color.parseColor("#4ADE80"))
    )

    fun byId(id: String?): VeloTheme = presets.firstOrNull { it.id == id } ?: presets[0]
}
