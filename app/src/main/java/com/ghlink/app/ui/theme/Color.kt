package com.ghlink.app.ui.theme

import androidx.compose.ui.graphics.Color
import com.ghlink.app.data.ThemePreset

/**
 * 每套配色的语义色板。
 * 默认黑白；其余为可选的彩色主题。
 */
data class Palette(
    val brand: Color,
    val brandSoft: Color,
    val accent: Color,
    val onAccent: Color,
    val bg: Color,
    val surface: Color,
    val surfaceAlt: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val border: Color,
    val success: Color,
    val warn: Color,
    val danger: Color,
    val good: Color,
    val bad: Color
)

val MonoDark = Palette(
    brand = Color(0xFFF2F2F2),
    brandSoft = Color(0xFF2A2A2A),
    accent = Color(0xFFFFFFFF),
    onAccent = Color(0xFF000000),
    bg = Color(0xFF09090B),
    surface = Color(0xFF141417),
    surfaceAlt = Color(0xFF1E1E22),
    textPrimary = Color(0xFFF2F2F2),
    textSecondary = Color(0xFF9E9EA7),
    border = Color(0xFF2C2C31),
    success = Color(0xFF8FE3A0),
    warn = Color(0xFFE5C07B),
    danger = Color(0xFFE06C75),
    good = Color(0xFFF2F2F2),
    bad = Color(0xFF55555A)
)

val MonoLight = MonoDark.copy(
    bg = Color(0xFFFAFAFA),
    surface = Color(0xFFFFFFFF),
    surfaceAlt = Color(0xFFF0F0F2),
    textPrimary = Color(0xFF141417),
    textSecondary = Color(0xFF6B6B72),
    border = Color(0xFFE4E4E8),
    accent = Color(0xFF000000),
    onAccent = Color(0xFFFFFFFF),
    brand = Color(0xFF141417),
    good = Color(0xFF141417),
    bad = Color(0xFFD0D0D4)
)

val MidnightDark = MonoDark.copy(
    brand = Color(0xFF6EA8FE),
    accent = Color(0xFF3B82F6),
    onAccent = Color.White,
    good = Color(0xFF6EA8FE)
)

val EmeraldDark = MonoDark.copy(
    brand = Color(0xFF34D399),
    accent = Color(0xFF10B981),
    onAccent = Color.White,
    good = Color(0xFF34D399)
)

val CoralDark = MonoDark.copy(
    brand = Color(0xFFFF8A65),
    accent = Color(0xFFFF7043),
    onAccent = Color.White,
    good = Color(0xFFFF8A65)
)

val VioletDark = MonoDark.copy(
    brand = Color(0xFFB39DDB),
    accent = Color(0xFF9575CD),
    onAccent = Color.White,
    good = Color(0xFFB39DDB)
)

val GoldDark = MonoDark.copy(
    brand = Color(0xFFE5C07B),
    accent = Color(0xFFD4A83C),
    onAccent = Color(0xFF1A1500),
    good = Color(0xFFE5C07B)
)

fun paletteFor(preset: ThemePreset, dark: Boolean): Palette {
    val base = when (preset) {
        ThemePreset.MONO -> if (dark) MonoDark else MonoLight
        ThemePreset.MIDNIGHT -> MidnightDark
        ThemePreset.EMERALD -> EmeraldDark
        ThemePreset.CORAL -> CoralDark
        ThemePreset.VIOLET -> VioletDark
        ThemePreset.GOLD -> GoldDark
    }
    // 彩色主题若处于浅色模式，改动少量底色
    if (!dark) {
        return base.copy(
            bg = Color(0xFFFAFAFA),
            surface = Color(0xFFFFFFFF),
            surfaceAlt = Color(0xFFF0F0F2),
            textPrimary = Color(0xFF141417),
            textSecondary = Color(0xFF6B6B72),
            border = Color(0xFFE4E4E8)
        )
    }
    return base
}