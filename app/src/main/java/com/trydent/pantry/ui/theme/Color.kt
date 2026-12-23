package com.trydent.pantry.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

// Pantry's own scheme: the same lightness steps as Trydent Files and DeNotify, in the icon's colors.
// Primary = its green, secondary = its copper, tertiary = gold ("running low"), neutrals with a hint of green.
val LightScheme: ColorScheme = lightColorScheme(
    primary = Color(0xFF016E2C), onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFB6F1BD), onPrimaryContainer = Color(0xFF002607),
    secondary = Color(0xFF98501B), onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFEDCC7), onSecondaryContainer = Color(0xFF421E00),
    tertiary = Color(0xFF775A00), onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFDEA2), onTertiaryContainer = Color(0xFF2E2201),
    error = Color(0xFFBA1A1A), onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6), onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF5FBF6), onBackground = Color(0xFF181D19),
    surface = Color(0xFFF5FBF6), onSurface = Color(0xFF181D19),
    surfaceVariant = Color(0xFFDAE5DC), onSurfaceVariant = Color(0xFF404942),
    outline = Color(0xFF6D776F), outlineVariant = Color(0xFFBFC9C1),
    inverseSurface = Color(0xFF2C322D), inverseOnSurface = Color(0xFFEDF2EE),
    inversePrimary = Color(0xFF7BDB8C),
    surfaceDim = Color(0xFFD3DCD5), surfaceBright = Color(0xFFF5FBF6),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFEEF5EF),
    surfaceContainer = Color(0xFFE7F0E9), surfaceContainerHigh = Color(0xFFE1EAE3),
    surfaceContainerHighest = Color(0xFFDCE5DD),
)

val DarkScheme: ColorScheme = darkColorScheme(
    primary = Color(0xFF7BDB8C), onPrimary = Color(0xFF013914),
    primaryContainer = Color(0xFF085222), onPrimaryContainer = Color(0xFFB6F1BD),
    secondary = Color(0xFFFFB789), onSecondary = Color(0xFF562803),
    secondaryContainer = Color(0xFF733D18), onSecondaryContainer = Color(0xFFFEDCC7),
    tertiary = Color(0xFFEDC15E), onTertiary = Color(0xFF3E2E00),
    tertiaryContainer = Color(0xFF5A4403), onTertiaryContainer = Color(0xFFFFDEA2),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A), onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF0F1510), onBackground = Color(0xFFDAE1DC),
    surface = Color(0xFF0F1510), onSurface = Color(0xFFDAE1DC),
    surfaceVariant = Color(0xFF404942), onSurfaceVariant = Color(0xFFBFC9C1),
    outline = Color(0xFF89938B), outlineVariant = Color(0xFF404942),
    inverseSurface = Color(0xFFDAE1DC), inverseOnSurface = Color(0xFF2C322D),
    inversePrimary = Color(0xFF016E2C),
    surfaceDim = Color(0xFF0F1510), surfaceBright = Color(0xFF343B35),
    surfaceContainerLowest = Color(0xFF0A100B), surfaceContainerLow = Color(0xFF171D18),
    surfaceContainer = Color(0xFF1B211C), surfaceContainerHigh = Color(0xFF252C26),
    surfaceContainerHighest = Color(0xFF2F3631),
)

/** A container/content pair for the colorful icon tiles. */
@Immutable
data class Tone(val container: Color, val content: Color)

/** Fixed accent hues shared with Trydent Files and DeNotify, one pair per theme brightness. */
enum class Accent(private val light: Tone, private val dark: Tone) {
    Blue(Tone(Color(0xFFD6E3FF), Color(0xFF0B3D91)), Tone(Color(0xFF284777), Color(0xFFD6E3FF))),
    Green(Tone(Color(0xFFC3EFC4), Color(0xFF0B5224)), Tone(Color(0xFF1E5130), Color(0xFFC3EFC4))),
    Orange(Tone(Color(0xFFFFDBC9), Color(0xFF7A2E00)), Tone(Color(0xFF723610), Color(0xFFFFDBC9))),
    Purple(Tone(Color(0xFFEBDDFF), Color(0xFF4A1E9E)), Tone(Color(0xFF4F378B), Color(0xFFEBDDFF))),
    Teal(Tone(Color(0xFFBCEBE6), Color(0xFF00504A)), Tone(Color(0xFF00504A), Color(0xFFBCEBE6))),
    Red(Tone(Color(0xFFFFDAD6), Color(0xFF93000A)), Tone(Color(0xFF93000A), Color(0xFFFFDAD6))),
    Slate(Tone(Color(0xFFDDE3EA), Color(0xFF2F3A45)), Tone(Color(0xFF3A4550), Color(0xFFDDE3EA)));

    fun tone(dark: Boolean): Tone = if (dark) this.dark else light
}
