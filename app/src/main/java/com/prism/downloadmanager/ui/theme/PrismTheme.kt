package com.prism.downloadmanager.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.prism.downloadmanager.data.AccentColor
import com.prism.downloadmanager.data.ThemeMode

/**
 * Exact design tokens ported from Prism desktop app/src/design/tokens.css
 * (Obsidian dark theme, Porcelain light theme, 6 accent colors, 8-stop prism spectrum).
 */
@Immutable
data class PrismColors(
    val isDark: Boolean,
    val bgCanvas: Color,
    val surfaceSunken: Color,
    val surfaceBase: Color,
    val surfaceRaised: Color,
    val surfaceOverlay: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val borderSubtle: Color,
    val borderDefault: Color,
    val borderStrong: Color,
    val trackBg: Color,
    val accent: Color,
    val accentSolid: Color,
    val accent2: Color,
    val accentSoft: Color,
    val onAccent: Color,
    val success: Color,
    val warning: Color,
    val danger: Color,
    val info: Color,
    val neutral: Color,
    val spectrum: List<Color>,
    val typeVideo: Color,
    val typeAudio: Color,
    val typeImage: Color,
    val typeArchive: Color,
    val typeDocument: Color,
    val typeProgram: Color,
    val typeOther: Color
) {
    fun colorForCategory(categoryId: String): Color = when (categoryId) {
        "video" -> typeVideo
        "music" -> typeAudio
        "images" -> typeImage
        "compressed" -> typeArchive
        "documents" -> typeDocument
        "programs" -> typeProgram
        else -> typeOther
    }
}

private val darkSpectrum = listOf(
    Color(0xFF8B7BFF), // violet
    Color(0xFF6A8CFF), // indigo
    Color(0xFF46A8FF), // blue
    Color(0xFF2FCBE6), // cyan
    Color(0xFF2ED3A9), // teal
    Color(0xFF7AD66A), // green
    Color(0xFFF2C14E), // amber
    Color(0xFFFF7F8F)  // rose
)

private val lightSpectrum = listOf(
    Color(0xFF7A68F5),
    Color(0xFF5277F5),
    Color(0xFF2A8FF0),
    Color(0xFF12ACD0),
    Color(0xFF10B48D),
    Color(0xFF4CB43C),
    Color(0xFFE0A21C),
    Color(0xFFF05D72)
)

fun prismColorsFor(isDark: Boolean, accentColor: AccentColor): PrismColors {
    val accent = Color(if (isDark) accentColor.darkAccent else accentColor.lightAccent)
    val accentSolid = Color(if (isDark) accentColor.darkSolid else accentColor.lightSolid)
    val accent2 = Color(if (isDark) accentColor.darkAccent2 else accentColor.lightAccent2)
    val onAccent = if (isDark && accentColor in listOf(AccentColor.CYAN, AccentColor.EMERALD, AccentColor.AMBER, AccentColor.GRAPHITE)) {
        Color(0xFF0A0E12)
    } else {
        Color.White
    }

    return if (isDark) {
        PrismColors(
            isDark = true,
            bgCanvas = Color(0xFF07080B),
            surfaceSunken = Color(0xFF090A0E),
            surfaceBase = Color(0xFF0D0E13),
            surfaceRaised = Color(0xFF14151C),
            surfaceOverlay = Color(0xFF1A1B23),
            textPrimary = Color(0xFFECEEF4),
            textSecondary = Color(0xFFA3A7B5),
            textTertiary = Color(0xFF888DA1),
            borderSubtle = Color(0x12FFFFFF),
            borderDefault = Color(0x1AFFFFFF),
            borderStrong = Color(0x29FFFFFF),
            trackBg = Color(0x14FFFFFF),
            accent = accent,
            accentSolid = accentSolid,
            accent2 = accent2,
            accentSoft = accent.copy(alpha = 0.14f),
            onAccent = onAccent,
            success = Color(0xFF3DD68C),
            warning = Color(0xFFF5B544),
            danger = Color(0xFFFF6B6B),
            info = Color(0xFF5CC8F0),
            neutral = Color(0xFF8A8FA0),
            spectrum = darkSpectrum,
            typeVideo = Color(0xFF8B7BFF),
            typeAudio = Color(0xFFFF7F8F),
            typeImage = Color(0xFF2ED3A9),
            typeArchive = Color(0xFFF2C14E),
            typeDocument = Color(0xFF46A8FF),
            typeProgram = Color(0xFFA3A7B5),
            typeOther = Color(0xFF80859A)
        )
    } else {
        PrismColors(
            isDark = false,
            bgCanvas = Color(0xFFE6E8EE),
            surfaceSunken = Color(0xFFF0F1F5),
            surfaceBase = Color(0xFFFBFBFD),
            surfaceRaised = Color(0xFFFFFFFF),
            surfaceOverlay = Color(0xFFFFFFFF),
            textPrimary = Color(0xFF111318),
            textSecondary = Color(0xFF4A4F5C),
            textTertiary = Color(0xFF5E6373),
            borderSubtle = Color(0x0F101428),
            borderDefault = Color(0x1A101428),
            borderStrong = Color(0x2B101428),
            trackBg = Color(0x14101428),
            accent = accent,
            accentSolid = accentSolid,
            accent2 = accent2,
            accentSoft = accent.copy(alpha = 0.12f),
            onAccent = onAccent,
            success = Color(0xFF0A7D50),
            warning = Color(0xFF9A5800),
            danger = Color(0xFFC42F35),
            info = Color(0xFF0A70A0),
            neutral = Color(0xFF646979),
            spectrum = lightSpectrum,
            typeVideo = Color(0xFF6B5BF0),
            typeAudio = Color(0xFFE04866),
            typeImage = Color(0xFF0D9A78),
            typeArchive = Color(0xFFB77700),
            typeDocument = Color(0xFF1F7FE0),
            typeProgram = Color(0xFF5B6070),
            typeOther = Color(0xFF757A8A)
        )
    }
}

val LocalPrismColors = staticCompositionLocalOf { prismColorsFor(true, AccentColor.PRISM) }

private val PrismTypography = Typography(
    headlineSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 20.sp, letterSpacing = (-0.3).sp),
    titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, letterSpacing = (-0.15).sp),
    titleSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 13.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.sp),
    bodySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp),
    labelMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 11.sp),
    labelSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 10.sp)
)

@Composable
fun PrismTheme(
    themeMode: ThemeMode,
    accentColor: AccentColor,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val colors = prismColorsFor(isDark, accentColor)
    val m3Scheme = if (isDark) {
        darkColorScheme(
            primary = colors.accentSolid,
            onPrimary = colors.onAccent,
            secondary = colors.accent2,
            background = colors.bgCanvas,
            surface = colors.surfaceBase,
            surfaceVariant = colors.surfaceRaised,
            onBackground = colors.textPrimary,
            onSurface = colors.textPrimary,
            onSurfaceVariant = colors.textSecondary,
            outline = colors.borderDefault,
            error = colors.danger
        )
    } else {
        lightColorScheme(
            primary = colors.accentSolid,
            onPrimary = colors.onAccent,
            secondary = colors.accent2,
            background = colors.bgCanvas,
            surface = colors.surfaceBase,
            surfaceVariant = colors.surfaceRaised,
            onBackground = colors.textPrimary,
            onSurface = colors.textPrimary,
            onSurfaceVariant = colors.textSecondary,
            outline = colors.borderDefault,
            error = colors.danger
        )
    }

    CompositionLocalProvider(LocalPrismColors provides colors) {
        MaterialTheme(
            colorScheme = m3Scheme,
            typography = PrismTypography,
            content = content
        )
    }
}
