package org.openekg.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import org.openekg.R

@Immutable
data class EcgColors(
    val paper: Color,
    val minor: Color,
    val major: Color,
    val trace: Color,
    val marker: Color,
    val good: Color,
    val fair: Color,
    val none: Color,
)

private val LightEcg = EcgColors(
    paper = Color(0xFFFFF7F6),
    minor = Color(0xFFF8E0DC),
    major = Color(0xFFEDB9B3),
    trace = Color(0xFF1B1B1F),
    marker = Color(0xFFC9342A),
    good = Color(0xFF2E6B4E),
    fair = Color(0xFFD08A00),
    none = Color(0xFF9E9E9E),
)

private val DarkEcg = EcgColors(
    paper = Color(0xFF17191C),
    minor = Color(0xFF23272B),
    major = Color(0xFF3B4248),
    trace = Color(0xFF7CF29A),
    marker = Color(0xFFFF6B5E),
    good = Color(0xFF6FCB98),
    fair = Color(0xFFF0B44C),
    none = Color(0xFF757575),
)

/** Design tokens from the OpenEKG redesign; names follow the design file's CSS variables. */
@Immutable
data class OekgColors(
    val ground: Color,
    val surface: Color,
    val ink: Color,
    val ink2: Color,
    val ink3: Color,
    val line: Color,
    val line2: Color,
    val primary: Color,
    val onPrimary: Color,
    val psoft: Color,
    val onPsoft: Color,
    val record: Color,
    val recordRing: Color,
    val onRecord: Color,
    val danger: Color,
    val good: Color,
    val goodBg: Color,
    val goodFg: Color,
    val warn: Color,
    val warnBg: Color,
    val warnFg: Color,
    val bad: Color,
    val badBg: Color,
    val badFg: Color,
    val neutralBg: Color,
    val barOff: Color,
    val invBg: Color,
    val invFg: Color,
    val paperLine: Color,
    val overlay: Color,
    val waitRing: Color,
)

private val LightTokens = OekgColors(
    ground = Color(0xFFF6F4F1), surface = Color(0xFFFFFFFF),
    ink = Color(0xFF16181B), ink2 = Color(0xFF50565C), ink3 = Color(0xFF3B4046),
    line = Color(0xFFE2DED8), line2 = Color(0xFFC7C2BB),
    primary = Color(0xFF1B4F72), onPrimary = Color(0xFFFFFFFF),
    psoft = Color(0xFFDCE8F2), onPsoft = Color(0xFF123A55),
    record = Color(0xFFC9342A), recordRing = Color(0xFFF2C9C5), onRecord = Color(0xFFFFFFFF),
    danger = Color(0xFFA8231B),
    good = Color(0xFF2E6B4E), goodBg = Color(0xFFDDEEE4), goodFg = Color(0xFF1F4D38),
    warn = Color(0xFFB97400), warnBg = Color(0xFFFBEBCF), warnFg = Color(0xFF6E4200),
    bad = Color(0xFF8E1D16), badBg = Color(0xFFF9E0DD), badFg = Color(0xFF8E1D16),
    neutralBg = Color(0xFFECE9E5), barOff = Color(0x2E16181B),
    invBg = Color(0xFF16181B), invFg = Color(0xFFFFFFFF),
    paperLine = Color(0xFFEBD3CF), overlay = Color(0xF0FFFFFF), waitRing = Color(0xFFB9C6D2),
)

private val DarkTokens = OekgColors(
    ground = Color(0xFF111315), surface = Color(0xFF1B1E21),
    ink = Color(0xFFECEDEE), ink2 = Color(0xFFA3A9AF), ink3 = Color(0xFFC4C8CC),
    line = Color(0xFF2C3135), line2 = Color(0xFF474D53),
    primary = Color(0xFF8CC0E6), onPrimary = Color(0xFF0B2233),
    psoft = Color(0xFF1F3647), onPsoft = Color(0xFFCFE4F4),
    record = Color(0xFFFF6B5E), recordRing = Color(0xFF5A2622), onRecord = Color(0xFF1B0A08),
    danger = Color(0xFFFF9B90),
    good = Color(0xFF6FCB98), goodBg = Color(0xFF173226), goodFg = Color(0xFFA6E3C0),
    warn = Color(0xFFF0B44C), warnBg = Color(0xFF3A2C12), warnFg = Color(0xFFF5CF8A),
    bad = Color(0xFFFF8A80), badBg = Color(0xFF3D1B18), badFg = Color(0xFFFFB0A8),
    neutralBg = Color(0xFF26292D), barOff = Color(0x33ECEDEE),
    invBg = Color(0xFFECEDEE), invFg = Color(0xFF111315),
    paperLine = Color(0xFF2C3135), overlay = Color(0xF01B1E21), waitRing = Color(0xFF4A5866),
)

/** IBM Plex Sans (variable font, one file for all weights) — the design's UI face. */
@OptIn(ExperimentalTextApi::class)
val SansFamily: FontFamily = FontFamily(
    listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map { w ->
        Font(R.font.ibm_plex_sans, w, variationSettings = FontVariation.Settings(FontVariation.weight(w.weight)))
    }
)

/** Numerals (heart rate, timers, stats) use IBM Plex Mono, as in the design. */
val MonoFamily: FontFamily = FontFamily(
    Font(R.font.ibm_plex_mono_regular, FontWeight.Normal),
    Font(R.font.ibm_plex_mono_medium, FontWeight.Medium),
    Font(R.font.ibm_plex_mono_semibold, FontWeight.SemiBold),
)

private val PlexTypography = Typography().run {
    fun TextStyle.plex() = copy(fontFamily = SansFamily)
    copy(
        displayLarge = displayLarge.plex(), displayMedium = displayMedium.plex(), displaySmall = displaySmall.plex(),
        headlineLarge = headlineLarge.plex(), headlineMedium = headlineMedium.plex(), headlineSmall = headlineSmall.plex(),
        titleLarge = titleLarge.plex(), titleMedium = titleMedium.plex(), titleSmall = titleSmall.plex(),
        bodyLarge = bodyLarge.plex(), bodyMedium = bodyMedium.plex(), bodySmall = bodySmall.plex(),
        labelLarge = labelLarge.plex(), labelMedium = labelMedium.plex(), labelSmall = labelSmall.plex(),
    )
}

val LocalEcgColors = staticCompositionLocalOf { LightEcg }
val LocalOekg = staticCompositionLocalOf { LightTokens }

private fun OekgColors.scheme(dark: Boolean) = (if (dark) darkColorScheme() else lightColorScheme()).copy(
    primary = primary, onPrimary = onPrimary,
    primaryContainer = psoft, onPrimaryContainer = onPsoft,
    secondary = primary, onSecondary = onPrimary,
    secondaryContainer = psoft, onSecondaryContainer = onPsoft,
    tertiary = good, onTertiary = surface,
    tertiaryContainer = goodBg, onTertiaryContainer = goodFg,
    background = ground, onBackground = ink,
    surface = ground, onSurface = ink,
    surfaceVariant = neutralBg, onSurfaceVariant = ink2,
    surfaceContainerLowest = surface, surfaceContainerLow = surface, surfaceContainer = surface,
    surfaceContainerHigh = surface, surfaceContainerHighest = surface,
    outline = line2, outlineVariant = line,
    error = danger, onError = onRecord,
    errorContainer = badBg, onErrorContainer = badFg,
)

@Composable
fun OpenEkgTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val tokens = if (dark) DarkTokens else LightTokens
    CompositionLocalProvider(
        LocalEcgColors provides if (dark) DarkEcg else LightEcg,
        LocalOekg provides tokens,
    ) {
        MaterialTheme(colorScheme = tokens.scheme(dark), typography = PlexTypography, content = content)
    }
}
