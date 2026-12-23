package com.trydent.pantry.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val LocalDarkTheme = staticCompositionLocalOf { false }

// Shapes and type weights are the ones Trydent Files and DeNotify use.
private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

private fun appTypography(): Typography {
    val base = Typography()
    fun TextStyle.w(weight: FontWeight, tracking: Float? = null) =
        copy(fontWeight = weight, letterSpacing = tracking?.sp ?: letterSpacing)
    return base.copy(
        displaySmall = base.displaySmall.w(FontWeight.SemiBold, -0.5f),
        headlineLarge = base.headlineLarge.w(FontWeight.SemiBold, -0.5f),
        headlineMedium = base.headlineMedium.w(FontWeight.SemiBold, -0.25f),
        headlineSmall = base.headlineSmall.w(FontWeight.SemiBold),
        titleLarge = base.titleLarge.w(FontWeight.SemiBold),
        titleMedium = base.titleMedium.w(FontWeight.SemiBold),
        labelLarge = base.labelLarge.w(FontWeight.SemiBold),
    )
}

@Composable
fun PantryTheme(dark: Boolean = isSystemInDarkTheme(), wallpaperColors: Boolean = false, content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val scheme = when {
        wallpaperColors && Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> DarkScheme
        else -> LightScheme
    }
    CompositionLocalProvider(LocalDarkTheme provides dark) {
        MaterialTheme(colorScheme = scheme, typography = appTypography(), shapes = AppShapes, content = content)
    }
}
