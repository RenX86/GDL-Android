package com.renx86.gdlapp.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

data class NeoColors(
    val background: Color,
    val surface: Color,
    val border: Color,
    val shadow: Color,
    val text: Color,
    val textSecondary: Color,
    val onAccent: Color,
    val yellow: Color,
    val pink: Color,
    val blue: Color,
    val green: Color,
    val orange: Color
)

val ClassicLightColors = NeoColors(
    background = Color(0xFFFFFDF5),
    surface = Color(0xFFFFFFFF),
    border = Color.Black,
    shadow = Color.Black,
    text = Color.Black,
    textSecondary = Color(0xFF3A3A3A),
    onAccent = Color.Black,
    yellow = Color(0xFFFFD800),
    pink = Color(0xFFFF8AE2),
    blue = Color(0xFF8AE2FF),
    green = Color(0xFF8AFF8A),
    orange = Color(0xFFFF9040)
)

val ClassicDarkColors = NeoColors(
    background = Color(0xFF1A1A2E),
    surface = Color(0xFF25253A),
    border = Color(0xFF7A7A90),      // medium slate — defines edges without glowing
    shadow = Color(0xFF0D0D1A),      // very dark, subtle depth
    text = Color(0xFFF2F2F7),        // high contrast on background/surface (>13:1)
    textSecondary = Color(0xFFB8B8C8),
    onAccent = Color(0xFF111118),    // high contrast on bright accent fills (>7:1)
    yellow = Color(0xFFF0CC00),      // bold gold
    pink = Color(0xFFF080D0),        // vibrant pink
    blue = Color(0xFF80D0F0),        // bright sky blue
    green = Color(0xFF80F080),       // vivid green
    orange = Color(0xFFF08535)       // punchy orange
)

val MonochromeLightColors = NeoColors(
    background = Color(0xFFE5E5E5),
    surface = Color(0xFFFFFFFF),
    border = Color.Black,
    shadow = Color.Black,
    text = Color.Black,
    textSecondary = Color(0xFF3A3A3A),
    onAccent = Color.Black,
    // Distinct neutral gray fill so active toggles, buttons, and badges stand out from white surfaces
    yellow = Color(0xFFD6D6D6),
    pink = Color(0xFFD6D6D6),
    blue = Color(0xFFD6D6D6),
    green = Color(0xFFD6D6D6),
    orange = Color(0xFFD6D6D6)
)

val MonochromeDarkColors = NeoColors(
    background = Color(0xFF111111),
    surface = Color(0xFF1E1E1E),
    border = Color(0xFF707070),      // crisp gray border
    shadow = Color(0xFF000000),
    text = Color(0xFFF2F2F2),
    textSecondary = Color(0xFFB0B0B0),
    onAccent = Color(0xFFF5F5F5),    // high contrast on #383838 accent fills (>9:1)
    yellow = Color(0xFF383838),
    pink = Color(0xFF383838),
    blue = Color(0xFF383838),
    green = Color(0xFF383838),
    orange = Color(0xFF383838)
)

val LocalNeoColors = staticCompositionLocalOf { ClassicLightColors }

val NeoColors.primary: Color get() = yellow
val NeoColors.secondary: Color get() = pink
val NeoColors.isDark: Boolean get() = background == ClassicDarkColors.background || background == MonochromeDarkColors.background
val NeoColors.isMonochrome: Boolean get() = background == MonochromeLightColors.background || background == MonochromeDarkColors.background

object NeoTheme {
    val colors: NeoColors
        @Composable
        get() = LocalNeoColors.current
}
