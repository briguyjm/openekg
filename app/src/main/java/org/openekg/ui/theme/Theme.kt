package org.openekg.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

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
    minor = Color(0xFFF6D3CF),
    major = Color(0xFFE8A39C),
    trace = Color(0xFF1B1B1F),
    marker = Color(0xFFC62828),
    good = Color(0xFF2E7D32),
    fair = Color(0xFFF9A825),
    none = Color(0xFF9E9E9E),
)

private val DarkEcg = EcgColors(
    paper = Color(0xFF17191C),
    minor = Color(0xFF262A2E),
    major = Color(0xFF3B4248),
    trace = Color(0xFF7CF29A),
    marker = Color(0xFFFF8A80),
    good = Color(0xFF66BB6A),
    fair = Color(0xFFFFD54F),
    none = Color(0xFF757575),
)

val LocalEcgColors = staticCompositionLocalOf { LightEcg }

@Composable
fun OpenEkgTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val ctx = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalEcgColors provides if (dark) DarkEcg else LightEcg) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
