package com.trydent.pantry.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val Paprika = Color(0xFFC8553D)

private val Light = lightColorScheme(
    primary = Paprika, onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDAD1), onPrimaryContainer = Color(0xFF3E0600),
    secondary = Color(0xFF77574F), onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFDAD1), onSecondaryContainer = Color(0xFF2C1510),
    tertiary = Color(0xFF6C5D2F), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFF5E1A7), onTertiaryContainer = Color(0xFF231B00),
    background = Color(0xFFFFF8F1), onBackground = Color(0xFF231917),
    surface = Color(0xFFFFF8F1), onSurface = Color(0xFF231917),
    surfaceVariant = Color(0xFFF1E0D3), onSurfaceVariant = Color(0xFF534340),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFAF1E6),
    surfaceContainer = Color(0xFFF6EBDD),
    surfaceContainerHigh = Color(0xFFF0E4D5),
    surfaceContainerHighest = Color(0xFFEBDFCF),
    outline = Color(0xFF85736F), outlineVariant = Color(0xFFDCC8B8),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFFFB4A3), onPrimary = Color(0xFF600F00),
    primaryContainer = Color(0xFF8E3420), onPrimaryContainer = Color(0xFFFFDAD1),
    secondary = Color(0xFFE7BDB2), onSecondary = Color(0xFF442A22),
    secondaryContainer = Color(0xFF5D4037), onSecondaryContainer = Color(0xFFFFDAD1),
    tertiary = Color(0xFFD8C58D), onTertiary = Color(0xFF3B2F05),
    tertiaryContainer = Color(0xFF53461A), onTertiaryContainer = Color(0xFFF5E1A7),
    background = Color(0xFF1A1110), onBackground = Color(0xFFF1DFDA),
    surface = Color(0xFF1A1110), onSurface = Color(0xFFF1DFDA),
    surfaceVariant = Color(0xFF534340), onSurfaceVariant = Color(0xFFD8C2BC),
    surfaceContainerLowest = Color(0xFF140C0B),
    surfaceContainerLow = Color(0xFF231917),
    surfaceContainer = Color(0xFF271D1B),
    surfaceContainerHigh = Color(0xFF322825),
    surfaceContainerHighest = Color(0xFF3D322F),
    outline = Color(0xFFA08C87), outlineVariant = Color(0xFF534340),
)

@Composable
fun PantryTheme(dark: Boolean = isSystemInDarkTheme(), wallpaperColors: Boolean = false, content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val scheme = when {
        wallpaperColors && Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> Dark
        else -> Light
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
