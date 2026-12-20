package com.renx86.gdlapp.data.engine

import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class EnginePreferences @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("gdl_engine_prefs", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_CUSTOM_ENGINE_PATH = "custom_engine_path" // legacy absolute path
        private const val KEY_CUSTOM_ENGINE_DIR_NAME = "custom_engine_dir_name"
        private const val KEY_CUSTOM_ENGINE_VERSION = "custom_engine_version"
        private const val KEY_AUTO_CHECK_UPDATES = "auto_check_engine_updates"
        private const val KEY_LAST_CHECK_TIME = "last_engine_check_time"
        private const val KEY_INSTALLED_APP_VERSION_CODE = "installed_app_version_code"
    }

    /**
     * Resolves the custom engine directory inside [Context.getFilesDir].
     * Stores only the directory name so restored/moved data never points outside app storage.
     */
    fun getCustomEnginePath(): String? {
        val dirName = prefs.getString(KEY_CUSTOM_ENGINE_DIR_NAME, null)
            ?: prefs.getString(KEY_CUSTOM_ENGINE_PATH, null)?.let { File(it).name }
            ?: return null
        if (!dirName.startsWith("gdl_engine_") || dirName.contains('/') || dirName.contains('\\')) {
            clearCustomEngine()
            return null
        }
        val dir = File(context.filesDir, dirName)
        if (!dir.isDirectory) {
            clearCustomEngine()
            return null
        }
        return dir.absolutePath
    }

    fun setCustomEnginePath(path: String?) {
        val editor = prefs.edit().remove(KEY_CUSTOM_ENGINE_PATH)
        if (path == null) {
            editor.remove(KEY_CUSTOM_ENGINE_DIR_NAME)
        } else {
            editor.putString(KEY_CUSTOM_ENGINE_DIR_NAME, File(path).name)
        }
        editor.apply()
    }

    fun getCustomEngineVersion(): String? {
        return prefs.getString(KEY_CUSTOM_ENGINE_VERSION, null)
    }

    fun setCustomEngineVersion(version: String?) {
        prefs.edit().putString(KEY_CUSTOM_ENGINE_VERSION, version).apply()
    }

    fun getInstalledAppVersionCode(): Long = prefs.getLong(KEY_INSTALLED_APP_VERSION_CODE, 0L)

    fun setInstalledAppVersionCode(code: Long) {
        prefs.edit().putLong(KEY_INSTALLED_APP_VERSION_CODE, code).apply()
    }

    fun isAutoCheckEnabled(): Boolean {
        return prefs.getBoolean(KEY_AUTO_CHECK_UPDATES, true)
    }

    fun setAutoCheckEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_CHECK_UPDATES, enabled).apply()
    }

    fun getLastCheckTime(): Long {
        return prefs.getLong(KEY_LAST_CHECK_TIME, 0L)
    }

    fun setLastCheckTime(time: Long) {
        prefs.edit().putLong(KEY_LAST_CHECK_TIME, time).apply()
    }

    fun clearCustomEngine() {
        prefs.edit()
            .remove(KEY_CUSTOM_ENGINE_PATH)
            .remove(KEY_CUSTOM_ENGINE_DIR_NAME)
            .remove(KEY_CUSTOM_ENGINE_VERSION)
            .apply()
    }
}
