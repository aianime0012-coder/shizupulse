package com.shizu.power.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

object ShizuThemePrefs {
    const val KEY_DARK_THEME = "shizu_dark_theme"
}

object ShizuColors {
    val Bg = Color(0xFF06090F)
    val Surface = Color(0xFF0E1522)
    val SurfaceElevated = Color(0xFF162033)
    val SurfaceGlass = Color(0xCC111928)
    val ConsoleBg = Color(0xFF070B12)
    val Border = Color(0xFF223049)
    val BorderSubtle = Color(0xFF1A2538)

    val Emerald = Color(0xFF00E5A3)
    val Cyan = Color(0xFF38BDF8)
    val Amber = Color(0xFFF59E0B)
    val Rose = Color(0xFFFB7185)
    val Violet = Color(0xFFA78BFA)

    val TextPrimary = Color(0xFFF8FAFC)
    val TextSecondary = Color(0xFF8FA3BF)
    val TextMuted = Color(0xFF5E718D)
}

private val ShizuDarkScheme = darkColorScheme(
    primary = ShizuColors.Emerald,
    onPrimary = Color(0xFF042219),
    primaryContainer = Color(0xFF0D382C),
    onPrimaryContainer = ShizuColors.Emerald,
    secondary = ShizuColors.Cyan,
    onSecondary = Color(0xFF051E2E),
    secondaryContainer = Color(0xFF102A40),
    onSecondaryContainer = ShizuColors.Cyan,
    tertiary = ShizuColors.Amber,
    onTertiary = Color(0xFF291800),
    background = ShizuColors.Bg,
    onBackground = ShizuColors.TextPrimary,
    surface = ShizuColors.Surface,
    onSurface = ShizuColors.TextPrimary,
    surfaceVariant = ShizuColors.SurfaceElevated,
    onSurfaceVariant = ShizuColors.TextSecondary,
    surfaceContainerLowest = ShizuColors.ConsoleBg,
    surfaceContainerLow = ShizuColors.Surface,
    surfaceContainer = ShizuColors.Surface,
    surfaceContainerHigh = ShizuColors.SurfaceElevated,
    surfaceContainerHighest = Color(0xFF1D293F),
    outline = ShizuColors.Border,
    outlineVariant = ShizuColors.BorderSubtle,
    error = ShizuColors.Rose,
    onError = Color(0xFF3B0814),
)

private val ShizuLightFallbackScheme = lightColorScheme(
    primary = Color(0xFF006B54),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF8DF8D8),
    onPrimaryContainer = Color(0xFF002018),
    secondary = Color(0xFF00658E),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFC7E7FF),
    onSecondaryContainer = Color(0xFF001E2E),
    tertiary = Color(0xFF8C5000),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFDCBE),
    onTertiaryContainer = Color(0xFF2D1600),
    background = Color(0xFFF6FAF8),
    onBackground = Color(0xFF171D1B),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF171D1B),
    surfaceVariant = Color(0xFFE7EFEA),
    onSurfaceVariant = Color(0xFF3F4945),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF0F5F2),
    surfaceContainer = Color(0xFFEAEFEA),
    surfaceContainerHigh = Color(0xFFE3EAE5),
    surfaceContainerHighest = Color(0xFFDCE4DF),
    outline = Color(0xFF6F7975),
    outlineVariant = Color(0xFFBFC9C4),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
)

private val ShizuTypography = Typography(
    headlineSmall = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        letterSpacing = (-0.4).sp,
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 19.sp,
        letterSpacing = (-0.3).sp,
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        letterSpacing = (-0.1).sp,
    ),
    bodyMedium = TextStyle(
        fontSize = 13.5.sp,
        lineHeight = 19.sp,
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        letterSpacing = 0.2.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontSize = 11.sp,
        letterSpacing = 0.1.sp,
    ),
)

@Composable
fun ShizuTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = when {
        darkTheme -> ShizuDarkScheme
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> dynamicLightColorScheme(context)
        else -> ShizuLightFallbackScheme
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !darkTheme
            insetsController.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = ShizuTypography,
        content = content,
    )
}
