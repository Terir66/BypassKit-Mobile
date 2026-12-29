package com.terir66.bypasskit.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

data class BkColors(
    val bg: Color, val card: Color, val cardBorder: Color, val shadow: Color,
    val text: Color, val text2: Color, val text3: Color,
    val accent: Color, val accentDark: Color, val accentSoft: Color, val accentLight: Color,
    val gradA: Color, val gradB: Color, val green: Color, val amber: Color, val red: Color, val grayDot: Color,
    val inputBg: Color, val softBg: Color, val okBg: Color, val okBorder: Color,
    val errBg: Color, val errBorder: Color, val warnBg: Color, val warnBorder: Color, val amberText: Color,
    val divider: Color, val toggleOff: Color, val btnDisabledBg: Color, val btnDisabledBorder: Color,
    val selBg: Color, val sidebarTop: Color, val sidebarBottom: Color, val onAccent: Color = Color.White,
)

val LightBkColors = BkColors(
    bg = Color(0xFFF0F1F4), card = Color(0xFFFFFFFF), cardBorder = Color(0xFFE7E8EF), shadow = Color(0xFFE4E5EC),
    text = Color(0xFF17181E), text2 = Color(0xFF7E818D), text3 = Color(0xFFA6A8B4),
    accent = Color(0xFF6063AA), accentDark = Color(0xFF4C4F92), accentSoft = Color(0xFFF4F5FC), accentLight = Color(0xFFECEDF8),
    gradA = Color(0xFF6A6DBD), gradB = Color(0xFF8A8DE3), green = Color(0xFF25AE68), amber = Color(0xFFE39A36),
    red = Color(0xFFD64B50), grayDot = Color(0xFFB9BCC8), inputBg = Color(0xFFFAFAFC), softBg = Color(0xFFFBFBFD),
    okBg = Color(0xFFEAF7F0), okBorder = Color(0xFFBFE5D1), errBg = Color(0xFFFDF1F1), errBorder = Color(0xFFF3D2D3),
    warnBg = Color(0xFFFFF7EA), warnBorder = Color(0xFFF2DDBC), amberText = Color(0xFFB9761E),
    divider = Color(0xFFEFF0F4), toggleOff = Color(0xFFD5D7E1), btnDisabledBg = Color(0xFFF7F8FA),
    btnDisabledBorder = Color(0xFFEEF0F4), selBg = Color(0xFFDCE0F8),
    sidebarTop = Color(0xFF17162A), sidebarBottom = Color(0xFF2B2A55),
)

val DarkBkColors = BkColors(
    bg = Color(0xFF0E0F18), card = Color(0xFF191B2A), cardBorder = Color(0xFF2B2E44), shadow = Color(0xFF08080E),
    text = Color(0xFFF1F2F8), text2 = Color(0xFF9FA3B8), text3 = Color(0xFF70748C),
    accent = Color(0xFF6266CC), accentDark = Color(0xFF9A9EF5), accentSoft = Color(0xFF232645), accentLight = Color(0xFF3C3F6B),
    gradA = Color(0xFF6669C8), gradB = Color(0xFF8E91EC), green = Color(0xFF3CD38A), amber = Color(0xFFF0AE4E),
    red = Color(0xFFF26A70), grayDot = Color(0xFF5A5E78), inputBg = Color(0xFF12131F), softBg = Color(0xFF1E2033),
    okBg = Color(0xFF143327), okBorder = Color(0xFF1F5C44), errBg = Color(0xFF3A1E25), errBorder = Color(0xFF6E3039),
    warnBg = Color(0xFF372B16), warnBorder = Color(0xFF614A24), amberText = Color(0xFFF2B75C),
    divider = Color(0xFF272A3E), toggleOff = Color(0xFF3E4159), btnDisabledBg = Color(0xFF1D1F30),
    btnDisabledBorder = Color(0xFF272A3E), selBg = Color(0xFF303461),
    sidebarTop = Color(0xFF090A12), sidebarBottom = Color(0xFF17183A),
)

val LocalBkColors = staticCompositionLocalOf { LightBkColors }

object BkTheme {
    val colors: BkColors
        @Composable get() = LocalBkColors.current
}

@Composable
fun BypassKitTheme(dark: Boolean, content: @Composable () -> Unit) {
    val c = if (dark) DarkBkColors else LightBkColors
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = c.accent, onPrimary = Color.White, secondary = c.accent, onSecondary = Color.White,
        background = c.bg, onBackground = c.text, surface = c.card, onSurface = c.text,
        surfaceVariant = c.softBg, onSurfaceVariant = c.text2, outline = c.cardBorder, outlineVariant = c.cardBorder,
        error = c.red, onError = Color.White, surfaceContainer = c.card, surfaceContainerHigh = c.card,
        surfaceContainerLow = c.softBg, surfaceContainerHighest = c.softBg, primaryContainer = c.accentSoft,
        onPrimaryContainer = c.text,
    )
    CompositionLocalProvider(LocalBkColors provides c) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
