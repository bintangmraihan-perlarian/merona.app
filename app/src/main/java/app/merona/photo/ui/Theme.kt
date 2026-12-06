package app.merona.photo.ui

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

/** Light / dark / follow the system. */
enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark");

    companion object {
        fun from(name: String?): ThemeMode = entries.firstOrNull { it.name == name } ?: SYSTEM
    }
}

/**
 * Semantic colour tokens for Merona's matte-canvas + liquid-glass design system.
 */
data class Palette(
    val isDark: Boolean,
    val canvas: Color,
    val surface: Color,
    val surfaceRaised: Color,
    val text: Color,
    val muted: Color,
    val subtle: Color,
    val accent: Color,
    val onAccent: Color,
    val danger: Color,
    val glassFillTop: Color,
    val glassFillBottom: Color,
    val glassRimTop: Color,
    val glassRimBottom: Color,
    val glassActivePill: Color,
    val hairline: Color,
)

val DarkPalette = Palette(
    isDark = true,
    canvas = Color(0xFF0A0A0B),
    surface = Color(0xFF141417),
    surfaceRaised = Color(0xFF1E1E22),
    text = Color(0xFFF5F5F7),
    muted = Color(0xFFA0A0AC),
    subtle = Color(0xFF6B6B76),
    accent = Color(0xFFF5B962),
    onAccent = Color(0xFF140E05),
    danger = Color(0xFFFF5A5F),
    glassFillTop = Color(0x30FFFFFF),
    glassFillBottom = Color(0x16FFFFFF),
    glassRimTop = Color(0x70FFFFFF),
    glassRimBottom = Color(0x1CFFFFFF),
    glassActivePill = Color(0x36FFFFFF),
    hairline = Color(0x22FFFFFF),
)

val LightPalette = Palette(
    isDark = false,
    canvas = Color(0xFFF3F3F6),
    surface = Color(0xFFFFFFFF),
    surfaceRaised = Color(0xFFE7E7EE),
    text = Color(0xFF111115),
    muted = Color(0xFF565660),
    subtle = Color(0xFF8C8C98),
    accent = Color(0xFFB86E00),
    onAccent = Color(0xFFFFFFFF),
    danger = Color(0xFFD92D20),
    glassFillTop = Color(0xD6FFFFFF),
    glassFillBottom = Color(0xB4F5F5FA),
    glassRimTop = Color(0xFFFFFFFF),
    glassRimBottom = Color(0x2A000000),
    glassActivePill = Color(0x1E000000),
    hairline = Color(0x1A000000),
)

val LocalPalette = staticCompositionLocalOf { DarkPalette }

val MeronaColors: Palette
    @Composable get() = LocalPalette.current

val OnGlass: Color
    @Composable get() = LocalPalette.current.text

val OnGlassMuted: Color
    @Composable get() = LocalPalette.current.muted

val Accent: Color
    @Composable get() = LocalPalette.current.accent

val CanvasColor: Color
    @Composable get() = LocalPalette.current.canvas

object MeronaType {
    val screenTitle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.5).sp,
    )
    val sectionTitle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
    )
    val body = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    )
    val bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    )
    val label = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    )
    val labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
    )
    val numeric = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 16.sp,
        fontFeatureSettings = "tnum",
    )
    val numericSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontFeatureSettings = "tnum",
    )
}

private fun materialSchemeFor(palette: Palette) = if (palette.isDark) {
    darkColorScheme(
        primary = palette.accent,
        onPrimary = palette.onAccent,
        background = palette.canvas,
        onBackground = palette.text,
        surface = palette.surface,
        onSurface = palette.text,
        surfaceVariant = palette.surfaceRaised,
        onSurfaceVariant = palette.muted,
        outline = palette.hairline,
        error = palette.danger,
    )
} else {
    lightColorScheme(
        primary = palette.accent,
        onPrimary = palette.onAccent,
        background = palette.canvas,
        onBackground = palette.text,
        surface = palette.surface,
        onSurface = palette.text,
        surfaceVariant = palette.surfaceRaised,
        onSurfaceVariant = palette.muted,
        outline = palette.hairline,
        error = palette.danger,
    )
}

@Composable
fun MeronaTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val palette = if (dark) DarkPalette else LightPalette
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val insets = WindowCompat.getInsetsController(window, view)
            insets.isAppearanceLightStatusBars = !dark
            insets.isAppearanceLightNavigationBars = !dark
        }
    }
    MaterialTheme(colorScheme = materialSchemeFor(palette)) {
        CompositionLocalProvider(LocalPalette provides palette) {
            content()
        }
    }
}

/** Forces neutral darkroom palette + light system bar icons for Camera and Editor. */
@Composable
fun DarkroomSurface(content: @Composable () -> Unit) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val insets = WindowCompat.getInsetsController(window, view)
            insets.isAppearanceLightStatusBars = false
            insets.isAppearanceLightNavigationBars = false
        }
    }
    MaterialTheme(colorScheme = materialSchemeFor(DarkPalette)) {
        CompositionLocalProvider(LocalPalette provides DarkPalette) {
            content()
        }
    }
}
