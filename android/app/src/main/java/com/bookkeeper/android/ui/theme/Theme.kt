package com.bookkeeper.android.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

data class ThemePreference(val isDark: Boolean, val toggle: () -> Unit)

val LocalThemePreference = staticCompositionLocalOf { ThemePreference(isDark = true, toggle = {}) }

/** Default dark matches the website. Explicit overrides remain available to previews and tests. */
@Composable
fun BookKeeperTheme(darkTheme: Boolean? = null, content: @Composable () -> Unit) {
    val applicationContext = LocalContext.current.applicationContext
    val preferences = remember(applicationContext) {
        applicationContext.getSharedPreferences("bookkeeper_preferences", Context.MODE_PRIVATE)
    }
    var storedDark by remember(preferences) { mutableStateOf(preferences.getBoolean("dark_theme", true)) }
    val isDark = darkTheme ?: storedDark
    val colors = if (isDark) DarkBookKeeperColors else LightBookKeeperColors
    val preference = ThemePreference(isDark) {
        if (darkTheme == null) {
            storedDark = !storedDark
            preferences.edit().putBoolean("dark_theme", storedDark).apply()
        }
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            view.context.findActivity()?.window?.let { window ->
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !isDark
                    isAppearanceLightNavigationBars = !isDark
                }
            }
        }
    }
    CompositionLocalProvider(LocalBookKeeperColors provides colors, LocalThemePreference provides preference) {
        MaterialTheme(
            colorScheme = remember(colors, isDark) { materialColors(colors, isDark) },
            typography = BookKeeperMaterialTypography,
            shapes = BookKeeperMaterialShapes,
            content = content,
        )
    }
}

private fun materialColors(colors: BookKeeperColors, dark: Boolean): ColorScheme {
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = colors.primary,
        onPrimary = colors.primaryForeground,
        primaryContainer = colors.muted,
        onPrimaryContainer = colors.foreground,
        inversePrimary = colors.primaryForeground,
        secondary = colors.mutedForeground,
        onSecondary = colors.background,
        secondaryContainer = colors.accent,
        onSecondaryContainer = colors.foreground,
        tertiary = colors.brand,
        onTertiary = colors.background,
        tertiaryContainer = colors.muted,
        onTertiaryContainer = colors.foreground,
        background = colors.background,
        onBackground = colors.foreground,
        surface = colors.card,
        onSurface = colors.foreground,
        surfaceVariant = colors.muted,
        onSurfaceVariant = colors.mutedForeground,
        surfaceTint = Color.Transparent,
        inverseSurface = colors.foreground,
        inverseOnSurface = colors.background,
        error = colors.destructive,
        onError = colors.background,
        errorContainer = colors.destructive.copy(alpha = 0.1f),
        onErrorContainer = colors.destructive,
        outline = colors.input,
        outlineVariant = colors.border,
        scrim = Color.Black,
        surfaceBright = colors.card,
        surfaceDim = colors.background,
        surfaceContainerLowest = colors.background,
        surfaceContainerLow = colors.card,
        surfaceContainer = colors.card,
        surfaceContainerHigh = colors.muted,
        surfaceContainerHighest = colors.popover,
        primaryFixed = colors.muted,
        primaryFixedDim = colors.accent,
        onPrimaryFixed = colors.foreground,
        onPrimaryFixedVariant = colors.mutedForeground,
        secondaryFixed = colors.muted,
        secondaryFixedDim = colors.accent,
        onSecondaryFixed = colors.foreground,
        onSecondaryFixedVariant = colors.mutedForeground,
        tertiaryFixed = colors.muted,
        tertiaryFixedDim = colors.accent,
        onTertiaryFixed = colors.foreground,
        onTertiaryFixedVariant = colors.mutedForeground,
    )
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
