package com.renx86.gdlapp.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CompressionPreferences @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val prefs = context.getSharedPreferences("gdl_compression_prefs", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_AUTO_CONVERT = "auto_convert_webp"
        private const val KEY_WEBP_QUALITY = "webp_quality"
        private const val KEY_KEEP_ORIGINAL = "keep_original_files"
    }

    private val _autoConvert = MutableStateFlow(isAutoConvertEnabled())
    val autoConvertFlow: StateFlow<Boolean> = _autoConvert.asStateFlow()

    private val _keepOriginal = MutableStateFlow(isKeepOriginalEnabled())
    val keepOriginalFlow: StateFlow<Boolean> = _keepOriginal.asStateFlow()

    private val _webpQuality = MutableStateFlow(getWebpQuality())
    val webpQualityFlow: StateFlow<Int> = _webpQuality.asStateFlow()

    fun isAutoConvertEnabled(): Boolean {
        return prefs.getBoolean(KEY_AUTO_CONVERT, false)
    }

    fun setAutoConvertEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_CONVERT, enabled).apply()
        _autoConvert.value = enabled
    }

    fun isKeepOriginalEnabled(): Boolean {
        return prefs.getBoolean(KEY_KEEP_ORIGINAL, false)
    }

    fun setKeepOriginalEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_KEEP_ORIGINAL, enabled).apply()
        _keepOriginal.value = enabled
    }

    fun getWebpQuality(): Int {
        return prefs.getInt(KEY_WEBP_QUALITY, 85).coerceIn(1, 100)
    }

    fun setWebpQuality(quality: Int) {
        val q = quality.coerceIn(1, 100)
        prefs.edit().putInt(KEY_WEBP_QUALITY, q).apply()
        _webpQuality.value = q
    }

    /** Re-reads persisted values (e.g. after a backup restore). */
    fun refresh() {
        _autoConvert.value = isAutoConvertEnabled()
        _keepOriginal.value = isKeepOriginalEnabled()
        _webpQuality.value = getWebpQuality()
    }
}
