package com.renx86.gdlapp.data

import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

enum class ThemeMode {
    SYSTEM, LIGHT, DARK
}

enum class ThemeStyle {
    CLASSIC, MONOCHROME
}

@Singleton
class ThemePreferences @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val prefs: SharedPreferences = context.getSharedPreferences("theme_prefs", Context.MODE_PRIVATE)

    private val _themeMode = MutableStateFlow(getThemeMode())
    val themeModeFlow: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    private val _themeStyle = MutableStateFlow(getThemeStyle())
    val themeStyleFlow: StateFlow<ThemeStyle> = _themeStyle.asStateFlow()

    fun getThemeMode(): ThemeMode {
        val saved = prefs.getString("theme_mode", ThemeMode.SYSTEM.name) ?: ThemeMode.SYSTEM.name
        return try { ThemeMode.valueOf(saved) } catch (e: Exception) { ThemeMode.SYSTEM }
    }

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString("theme_mode", mode.name).apply()
        _themeMode.value = mode
    }

    fun getThemeStyle(): ThemeStyle {
        val saved = prefs.getString("theme_style", ThemeStyle.CLASSIC.name) ?: ThemeStyle.CLASSIC.name
        return try { ThemeStyle.valueOf(saved) } catch (e: Exception) { ThemeStyle.CLASSIC }
    }

    fun setThemeStyle(style: ThemeStyle) {
        prefs.edit().putString("theme_style", style.name).apply()
        _themeStyle.value = style
    }

    /** Re-reads persisted values (e.g. after a backup restore). */
    fun refresh() {
        _themeMode.value = getThemeMode()
        _themeStyle.value = getThemeStyle()
    }
}
