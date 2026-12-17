package com.yotomaker.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val YotoOrange = Color(0xFFF45436)
private val YotoOrangeDark = Color(0xFFFF8A65)
private val YotoTeal = Color(0xFF006A6A)
private val YotoTealLight = Color(0xFF4DB6AC)
private val WarmBackground = Color(0xFFFFFBF8)
private val WarmSurfaceVariant = Color(0xFFF5ECE6)
private val DarkBackground = Color(0xFF161311)
private val DarkSurface = Color(0xFF201B18)

private val LightColorScheme = lightColorScheme(
    primary = YotoOrange,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDAD2),
    onPrimaryContainer = Color(0xFF3D0700),
    secondary = YotoTeal,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFB2DFDB),
    onSecondaryContainer = Color(0xFF002020),
    background = WarmBackground,
    onBackground = Color(0xFF201A18),
    surface = WarmBackground,
    onSurface = Color(0xFF201A18),
    surfaceVariant = WarmSurfaceVariant,
    onSurfaceVariant = Color(0xFF52443D),
)

private val DarkColorScheme = darkColorScheme(
    primary = YotoOrangeDark,
    onPrimary = Color(0xFF5F1400),
    primaryContainer = Color(0xFF8C2108),
    onPrimaryContainer = Color(0xFFFFDAD2),
    secondary = YotoTealLight,
    onSecondary = Color(0xFF003737),
    secondaryContainer = Color(0xFF004F4F),
    onSecondaryContainer = Color(0xFFB2DFDB),
    background = DarkBackground,
    onBackground = Color(0xFFEDE0DA),
    surface = DarkSurface,
    onSurface = Color(0xFFEDE0DA),
    surfaceVariant = Color(0xFF362E29),
    onSurfaceVariant = Color(0xFFD7C2B8),
)

/**
 * Material 3 theme for Yoto Maker.
 */
@Composable
fun YotoMakerTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography(),
        content = content,
    )
}
