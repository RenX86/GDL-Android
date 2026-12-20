package com.renx86.gdlapp.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.renx86.gdlapp.data.ThemeMode
import com.renx86.gdlapp.data.ThemeStyle

@Composable
fun GDLAndroidTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    themeStyle: ThemeStyle = ThemeStyle.CLASSIC,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !isDark
            insetsController.isAppearanceLightNavigationBars = !isDark
        }
    }

    val neoColors = when (themeStyle) {
        ThemeStyle.CLASSIC -> if (isDark) ClassicDarkColors else ClassicLightColors
        ThemeStyle.MONOCHROME -> if (isDark) MonochromeDarkColors else MonochromeLightColors
    }

    val colorScheme = if (isDark) {
        darkColorScheme(
            primary = neoColors.primary,
            secondary = neoColors.secondary,
            background = neoColors.background,
            surface = neoColors.surface,
            onPrimary = neoColors.onAccent,
            onSecondary = neoColors.onAccent,
            onBackground = neoColors.text,
            onSurface = neoColors.text
        )
    } else {
        lightColorScheme(
            primary = neoColors.primary,
            secondary = neoColors.secondary,
            background = neoColors.background,
            surface = neoColors.surface,
            onPrimary = neoColors.onAccent,
            onSecondary = neoColors.onAccent,
            onBackground = neoColors.text,
            onSurface = neoColors.text
        )
    }

    CompositionLocalProvider(LocalNeoColors provides neoColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content
        )
    }
}
