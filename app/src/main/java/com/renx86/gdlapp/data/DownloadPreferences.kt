package com.renx86.gdlapp.data

import android.content.Context
import android.os.Environment
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Stores and retrieves the user's chosen download directory.
 * Defaults to /storage/emulated/0/Download/GDL/
 */
@Singleton
class DownloadPreferences @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val prefs = context.getSharedPreferences("gdl_prefs", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_DOWNLOAD_PATH = "download_path"
        private const val KEY_HIDDEN_FOLDER = "hidden_folder"
        private const val KEY_DEDUPLICATION = "deduplication"

        fun getDefaultPath(isHidden: Boolean): String {
            return File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                if (isHidden) ".GDL" else "GDL"
            ).absolutePath
        }
    }

    private val _downloadPath = MutableStateFlow(getDownloadPath())
    val downloadPathFlow: StateFlow<String> = _downloadPath.asStateFlow()

    private val _hiddenFolder = MutableStateFlow(isHiddenFolderEnabled())
    val hiddenFolderFlow: StateFlow<Boolean> = _hiddenFolder.asStateFlow()

    private val _deduplication = MutableStateFlow(isDeduplicationEnabled())
    val deduplicationFlow: StateFlow<Boolean> = _deduplication.asStateFlow()

    fun isHiddenFolderEnabled(): Boolean {
        return prefs.getBoolean(KEY_HIDDEN_FOLDER, false)
    }

    fun setHiddenFolderEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_HIDDEN_FOLDER, enabled).apply()
        _hiddenFolder.value = enabled
        _downloadPath.value = getDownloadPath()
    }

    fun isDeduplicationEnabled(): Boolean {
        return prefs.getBoolean(KEY_DEDUPLICATION, true)
    }

    fun setDeduplicationEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DEDUPLICATION, enabled).apply()
        _deduplication.value = enabled
    }

    fun getDownloadPath(): String {
        val defaultPath = getDefaultPath(isHiddenFolderEnabled())
        val savedPath = prefs.getString(KEY_DOWNLOAD_PATH, null)

        // If the saved path matches the *other* default path (e.g. they toggled hidden but had the old default saved),
        // we should return the new default path.
        val otherDefault = getDefaultPath(!isHiddenFolderEnabled())
        if (savedPath == otherDefault) {
            return defaultPath
        }

        return savedPath ?: defaultPath
    }

    fun setDownloadPath(path: String?) {
        if (path == null) {
            prefs.edit().remove(KEY_DOWNLOAD_PATH).apply()
        } else {
            prefs.edit().putString(KEY_DOWNLOAD_PATH, path).apply()
        }
        _downloadPath.value = getDownloadPath()
    }

    /** True if the saved folder is a SAF tree URI that we still hold a persisted write grant for. */
    fun hasValidSafPermission(): Boolean = hasValidSafPermission(getDownloadPath())

    fun hasValidSafPermission(path: String): Boolean {
        if (!path.startsWith("content://")) return false
        return context.contentResolver.persistedUriPermissions.any {
            it.uri.toString() == path && it.isWritePermission
        }
    }

    /** Re-reads persisted values (e.g. after a backup restore). */
    fun refresh() {
        _hiddenFolder.value = isHiddenFolderEnabled()
        _deduplication.value = isDeduplicationEnabled()
        _downloadPath.value = getDownloadPath()
    }
}
