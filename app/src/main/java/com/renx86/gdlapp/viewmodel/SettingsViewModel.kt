package com.renx86.gdlapp.viewmodel

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.renx86.gdlapp.data.CompressionPreferences
import com.renx86.gdlapp.data.CookieExporter
import com.renx86.gdlapp.data.CookiePreferences
import com.renx86.gdlapp.data.DownloadPreferences
import com.renx86.gdlapp.data.ThemeMode
import com.renx86.gdlapp.data.ThemePreferences
import com.renx86.gdlapp.data.ThemeStyle
import com.renx86.gdlapp.data.engine.EnginePreferences
import com.renx86.gdlapp.data.engine.EngineUpdateInfo
import com.renx86.gdlapp.data.engine.GalleryDlUpdateManager
import com.renx86.gdlapp.data.update.VersionComparator
import com.renx86.gdlapp.python.GalleryDlBridge
import com.renx86.gdlapp.util.BackupManager
import com.renx86.gdlapp.util.OriginAndUrlValidator
import com.renx86.gdlapp.util.WebPConverter
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import kotlin.coroutines.resume

sealed interface CompressionProgressState {
    object Idle : CompressionProgressState
    data class Running(val progress: Float, val statusText: String) : CompressionProgressState
    data class Finished(val message: String) : CompressionProgressState
}

sealed interface EngineUpdateState {
    object Idle : EngineUpdateState
    object Checking : EngineUpdateState
    data class UpdateAvailable(val info: EngineUpdateInfo) : EngineUpdateState
    data class Downloading(val progress: Float) : EngineUpdateState
    object UpToDate : EngineUpdateState
    data class Success(val message: String) : EngineUpdateState
    data class Error(val message: String) : EngineUpdateState
}

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val downloadPrefs: DownloadPreferences,
    private val compressionPrefs: CompressionPreferences,
    private val themePrefs: ThemePreferences,
    private val cookiePrefs: CookiePreferences,
    private val enginePrefs: EnginePreferences,
    private val engineUpdateManager: GalleryDlUpdateManager,
    private val backupManager: BackupManager,
    private val bridge: GalleryDlBridge
) : ViewModel() {

    // ---- reactive preferences (single source of truth, no Activity.recreate() needed) ----
    val themeMode: StateFlow<ThemeMode> = themePrefs.themeModeFlow
    val themeStyle: StateFlow<ThemeStyle> = themePrefs.themeStyleFlow
    val downloadPath: StateFlow<String> = downloadPrefs.downloadPathFlow
    val hiddenFolderEnabled: StateFlow<Boolean> = downloadPrefs.hiddenFolderFlow
    val deduplicationEnabled: StateFlow<Boolean> = downloadPrefs.deduplicationFlow
    val autoConvertWebp: StateFlow<Boolean> = compressionPrefs.autoConvertFlow
    val keepOriginalFiles: StateFlow<Boolean> = compressionPrefs.keepOriginalFlow
    val webpQuality: StateFlow<Int> = compressionPrefs.webpQualityFlow
    val loggedSites: StateFlow<Set<String>> = cookiePrefs.loggedSitesFlow

    fun setThemeMode(mode: ThemeMode) = themePrefs.setThemeMode(mode)
    fun setThemeStyle(style: ThemeStyle) = themePrefs.setThemeStyle(style)
    fun setDeduplicationEnabled(enabled: Boolean) = downloadPrefs.setDeduplicationEnabled(enabled)
    fun setHiddenFolderEnabled(enabled: Boolean) = downloadPrefs.setHiddenFolderEnabled(enabled)
    fun setAutoConvertWebp(enabled: Boolean) = compressionPrefs.setAutoConvertEnabled(enabled)
    fun setKeepOriginalFiles(enabled: Boolean) = compressionPrefs.setKeepOriginalEnabled(enabled)
    fun setWebpQuality(quality: Int) = compressionPrefs.setWebpQuality(quality)

    /** Persists the new SAF folder grant and releases the previously granted one only if taking succeeds. */
    fun setDownloadFolder(uri: Uri): Boolean {
        val rw = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val old = downloadPrefs.getDownloadPath()
        try {
            context.contentResolver.takePersistableUriPermission(uri, rw)
        } catch (e: Exception) {
            e.printStackTrace()
            return false
        }
        if (old.startsWith("content://") && old != uri.toString()) {
            try {
                context.contentResolver.releasePersistableUriPermission(Uri.parse(old), rw)
            } catch (_: Exception) {
            }
        }
        downloadPrefs.setDownloadPath(uri.toString())
        return true
    }

    // ---- backup / restore (off the main thread) ----
    fun exportBackup(uri: Uri, onResult: (Boolean) -> Unit) {
        viewModelScope.launch { onResult(backupManager.exportBackup(uri)) }
    }

    fun importBackup(uri: Uri, onResult: (Boolean) -> Unit) {
        viewModelScope.launch { onResult(backupManager.importBackup(uri)) }
    }

    // ---- cookies / sessions ----
    private val cookieFile: File get() = File(context.filesDir, CookiePreferences.COOKIE_FILENAME)

    /** Clears saved cookies AND the live WebView session (cookies + web storage). */
    fun clearAllCookies(onDone: () -> Unit = {}) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                cookieFile.delete()
                cookiePrefs.clearAll()
            }
            withContext(Dispatchers.Main) {
                val cm = CookieManager.getInstance()
                suspendCancellableCoroutine<Unit> { cont ->
                    cm.removeAllCookies {
                        cm.flush()
                        if (cont.isActive) cont.resume(Unit)
                    }
                }
                WebStorage.getInstance().deleteAllData()
            }
            onDone()
        }
    }

    /** Removes one site: expires WebView cookies (host-only and Domain=) and drops its cookies.txt rows. */
    fun removeSite(site: String, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            withContext(Dispatchers.Main) { expireWebViewCookies(site) }
            withContext(Dispatchers.IO) {
                CookieExporter.removeDomainRows(cookieFile, site)
                cookiePrefs.removeLoggedSite(site)
            }
            onDone()
        }
    }

    private fun expireWebViewCookies(site: String) {
        val cm = CookieManager.getInstance()
        val base = OriginAndUrlValidator.extractRegistrableDomain(site)
        val expiry = "Expires=Thu, 01 Jan 1970 00:00:00 GMT; Max-Age=0; Path=/"
        for (origin in OriginAndUrlValidator.candidateCookieOriginsForDomain(site)) {
            val raw = cm.getCookie(origin) ?: continue
            val originHost = origin.removePrefix("https://")
            val originBase = OriginAndUrlValidator.extractRegistrableDomain(originHost)
            raw.split(";").mapNotNull { it.trim().substringBefore("=", "").takeIf { n -> n.isNotEmpty() } }
                .forEach { name ->
                    cm.setCookie(origin, "$name=; $expiry")                              // host-only
                    cm.setCookie(origin, "$name=; Domain=$originHost; $expiry")
                    if (originBase != null) cm.setCookie(origin, "$name=; Domain=.$originBase; $expiry")
                    if (base != null) cm.setCookie(origin, "$name=; Domain=.$base; $expiry")
                }
        }
        cm.flush()
    }

    /** Saves manually pasted Netscape cookie text and registers its domains in CookiePreferences. */
    fun importPastedCookies(text: String, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                val saved = CookieExporter.exportFromPaste(text, cookieFile)
                if (saved) {
                    val pastedDomains = CookieExporter.extractDomainsFromNetscape(text)
                    if (pastedDomains.isNotEmpty()) {
                        cookiePrefs.setLoggedSites(cookiePrefs.getLoggedSites() + pastedDomains)
                    }
                }
                saved
            }
            onResult(ok)
        }
    }

    // ---- compression ----
    private val _compressionState = MutableStateFlow<CompressionProgressState>(CompressionProgressState.Idle)
    val compressionState: StateFlow<CompressionProgressState> = _compressionState.asStateFlow()

    private val _engineUpdateState = MutableStateFlow<EngineUpdateState>(EngineUpdateState.Idle)
    val engineUpdateState: StateFlow<EngineUpdateState> = _engineUpdateState.asStateFlow()

    private val _currentEngineVersion = MutableStateFlow("Loading...")
    val currentEngineVersion: StateFlow<String> = _currentEngineVersion.asStateFlow()

    private val _isCustomEngine = MutableStateFlow(false)
    val isCustomEngine: StateFlow<Boolean> = _isCustomEngine.asStateFlow()

    private val _autoCheckEngineUpdates = MutableStateFlow(enginePrefs.isAutoCheckEnabled())
    val autoCheckEngineUpdates: StateFlow<Boolean> = _autoCheckEngineUpdates.asStateFlow()

    init {
        refreshEngineInfo()
    }

    fun refreshEngineInfo() {
        viewModelScope.launch(Dispatchers.IO) {
            val version = bridge.getEngineVersion()
            _currentEngineVersion.value = version
            _isCustomEngine.value = enginePrefs.getCustomEnginePath() != null

            if (enginePrefs.isAutoCheckEnabled()) {
                val lastCheck = enginePrefs.getLastCheckTime()
                // Check if more than 24 hours have passed since last check
                if (System.currentTimeMillis() - lastCheck > 24 * 60 * 60 * 1000) {
                    checkEngineUpdate(silent = true)
                }
            }
        }
    }

    fun checkEngineUpdate(silent: Boolean = false) {
        if (_engineUpdateState.value is EngineUpdateState.Checking ||
            _engineUpdateState.value is EngineUpdateState.Downloading
        ) return

        if (!silent) {
            _engineUpdateState.value = EngineUpdateState.Checking
        }

        viewModelScope.launch(Dispatchers.IO) {
            val current = bridge.getEngineVersion()
            _currentEngineVersion.value = current
            val result = engineUpdateManager.checkLatest()
            if (result.isSuccess) {
                val info = result.getOrNull()
                if (info != null) {
                    if (VersionComparator.isNewer(info.version, current)) {
                        _engineUpdateState.value = EngineUpdateState.UpdateAvailable(info)
                    } else {
                        if (!silent) {
                            _engineUpdateState.value = EngineUpdateState.UpToDate
                            delay(2500)
                            _engineUpdateState.value = EngineUpdateState.Idle
                        }
                    }
                } else if (!silent) {
                    _engineUpdateState.value = EngineUpdateState.Error("No wheel package found on PyPI")
                    delay(3000)
                    _engineUpdateState.value = EngineUpdateState.Idle
                }
            } else if (!silent) {
                val errorMsg = result.exceptionOrNull()?.message ?: "Check failed"
                _engineUpdateState.value = EngineUpdateState.Error(errorMsg)
                delay(3000)
                _engineUpdateState.value = EngineUpdateState.Idle
            }
        }
    }

    fun installEngineUpdate(info: EngineUpdateInfo) {
        if (_engineUpdateState.value is EngineUpdateState.Downloading) return
        _engineUpdateState.value = EngineUpdateState.Downloading(0f)

        viewModelScope.launch(Dispatchers.IO) {
            val result = engineUpdateManager.downloadAndInstall(info) { progress ->
                _engineUpdateState.value = EngineUpdateState.Downloading(progress)
            }

            if (result.isSuccess) {
                val newVer = result.getOrNull() ?: info.version
                _currentEngineVersion.value = newVer
                _isCustomEngine.value = true
                _engineUpdateState.value = EngineUpdateState.Success("gallery-dl updated to v$newVer!")
                delay(3000)
                _engineUpdateState.value = EngineUpdateState.Idle
            } else {
                val err = result.exceptionOrNull()?.message ?: "Installation failed"
                _engineUpdateState.value = EngineUpdateState.Error(err)
                delay(4000)
                _engineUpdateState.value = EngineUpdateState.Idle
            }
        }
    }

    fun resetEngineToBundled() {
        viewModelScope.launch(Dispatchers.IO) {
            val result = engineUpdateManager.resetToBundled()
            if (result.isSuccess) {
                val bundledVer = result.getOrNull() ?: bridge.getEngineVersion()
                _currentEngineVersion.value = bundledVer
                _isCustomEngine.value = false
                _engineUpdateState.value = EngineUpdateState.Success("Reset to bundled v$bundledVer")
                delay(2500)
                _engineUpdateState.value = EngineUpdateState.Idle
            } else {
                val err = result.exceptionOrNull()?.message ?: "Reset failed"
                _engineUpdateState.value = EngineUpdateState.Error(err)
                delay(3000)
                _engineUpdateState.value = EngineUpdateState.Idle
            }
        }
    }

    fun setAutoCheckEngineUpdates(enabled: Boolean) {
        enginePrefs.setAutoCheckEnabled(enabled)
        _autoCheckEngineUpdates.value = enabled
    }

    fun resetCompressionState() {
        _compressionState.value = CompressionProgressState.Idle
    }

    private class SafImage(val docUri: Uri, val name: String, val parentDocId: String, val hasWebpSibling: Boolean)

    private val imageExtensions = setOf("jpg", "jpeg", "png")

    /** Lists images below a SAF tree with one cursor query per directory (instead of per-file IPC). */
    private fun listSafImages(treeUri: Uri): List<SafImage> {
        val result = mutableListOf<SafImage>()
        val resolver = context.contentResolver
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        val pending = ArrayDeque<String>()
        pending.add(DocumentsContract.getTreeDocumentId(treeUri))
        while (pending.isNotEmpty()) {
            val parentId = pending.removeFirst()
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
            val dirEntries = mutableListOf<Triple<String, String, String?>>()
            val existingNames = HashSet<String>()
            resolver.query(childrenUri, projection, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0) ?: continue
                    val name = c.getString(1) ?: continue
                    val mime = c.getString(2)
                    existingNames += name.lowercase()
                    dirEntries.add(Triple(id, name, mime))
                }
            }
            for ((id, name, mime) in dirEntries) {
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    pending.add(id)
                } else if (name.substringAfterLast('.', "").lowercase() in imageExtensions) {
                    val webpSibling = "${name.substringBeforeLast('.')}.webp".lowercase()
                    result.add(
                        SafImage(
                            docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, id),
                            name = name,
                            parentDocId = parentId,
                            hasWebpSibling = webpSibling in existingNames
                        )
                    )
                }
            }
        }
        return result
    }

    fun compressExistingLibrary() {
        if (_compressionState.value is CompressionProgressState.Running) return

        viewModelScope.launch(Dispatchers.IO) {
            _compressionState.value = CompressionProgressState.Running(0f, "Scanning library...")
            val downloadPath = downloadPrefs.getDownloadPath()
            val quality = compressionPrefs.getWebpQuality()
            val keepOriginal = compressionPrefs.isKeepOriginalEnabled()

            try {
                if (downloadPath.startsWith("content://")) {
                    val treeUri = Uri.parse(downloadPath)
                    val pickedDir = DocumentFile.fromTreeUri(context, treeUri)
                    if (pickedDir == null || !pickedDir.exists()) {
                        _compressionState.value = CompressionProgressState.Finished("Selected folder is not accessible.")
                        return@launch
                    }

                    val images = listSafImages(treeUri)
                    if (images.isEmpty()) {
                        _compressionState.value = CompressionProgressState.Finished("No JPG/PNG files found.")
                        delay(2500)
                        _compressionState.value = CompressionProgressState.Idle
                        return@launch
                    }

                    var converted = 0
                    for ((index, image) in images.withIndex()) {
                        if (keepOriginal && image.hasWebpSibling) continue
                        _compressionState.value = CompressionProgressState.Running(
                            index.toFloat() / images.size,
                            "Converting ${image.name}..."
                        )
                        val workDir = File(context.cacheDir, "gdl_compress_$index").apply { mkdirs() }
                        var createdUri: Uri? = null
                        try {
                            val tempFile = File(workDir, image.name)
                            context.contentResolver.openInputStream(image.docUri)?.use { inStream ->
                                tempFile.outputStream().use { outStream -> inStream.copyTo(outStream) }
                            } ?: continue

                            // Keep the temp original: the SAF original is only deleted after the copy is verified
                            val webpFile = WebPConverter.convertFileToWebp(tempFile, quality, keepOriginal = true)
                            if (webpFile == tempFile || !webpFile.exists() || webpFile.length() <= 0L) continue

                            val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, image.parentDocId)
                            val newUri = DocumentsContract.createDocument(
                                context.contentResolver, parentDocUri, "image/webp", webpFile.nameWithoutExtension
                            ) ?: continue
                            createdUri = newUri

                            context.contentResolver.openOutputStream(newUri)?.use { out ->
                                webpFile.inputStream().use { it.copyTo(out) }
                            } ?: throw java.io.IOException("Failed to open SAF output stream")

                            val written = DocumentFile.fromSingleUri(context, newUri)?.length() ?: 0L
                            if (written > 0L && written == webpFile.length()) {
                                createdUri = null // Committed successfully; do not delete in catch
                                if (!keepOriginal) {
                                    try {
                                        DocumentsContract.deleteDocument(context.contentResolver, image.docUri)
                                    } catch (_: Exception) {
                                    }
                                }
                                converted++
                            } else {
                                // Incomplete copy: remove the broken output and keep the original
                                try {
                                    DocumentsContract.deleteDocument(context.contentResolver, newUri)
                                } catch (_: Exception) {
                                }
                                createdUri = null
                            }
                        } catch (e: CancellationException) {
                            createdUri?.let { try { DocumentsContract.deleteDocument(context.contentResolver, it) } catch (_: Exception) {} }
                            throw e
                        } catch (e: Exception) {
                            createdUri?.let { try { DocumentsContract.deleteDocument(context.contentResolver, it) } catch (_: Exception) {} }
                            e.printStackTrace()
                        } finally {
                            workDir.deleteRecursively()
                        }
                    }

                    _compressionState.value = CompressionProgressState.Finished("Done! Converted $converted files.")
                    delay(3000)
                    _compressionState.value = CompressionProgressState.Idle
                } else {
                    val dir = File(downloadPath)
                    if (!dir.exists()) {
                        _compressionState.value = CompressionProgressState.Finished("Directory does not exist.")
                        return@launch
                    }

                    val javaFiles = dir.walkTopDown().filter {
                        it.isFile && it.extension.lowercase() in imageExtensions
                    }.toList()

                    if (javaFiles.isEmpty()) {
                        _compressionState.value = CompressionProgressState.Finished("No JPG/PNG files found.")
                        delay(2500)
                        _compressionState.value = CompressionProgressState.Idle
                        return@launch
                    }

                    var converted = 0
                    for ((index, file) in javaFiles.withIndex()) {
                        _compressionState.value = CompressionProgressState.Running(
                            index.toFloat() / javaFiles.size,
                            "Converting ${file.name}..."
                        )
                        val out = WebPConverter.convertFileToWebp(file, quality, keepOriginal)
                        if (out.extension.equals("webp", ignoreCase = true)) converted++
                    }

                    _compressionState.value = CompressionProgressState.Finished("Done! Converted $converted files.")
                    delay(3000)
                    _compressionState.value = CompressionProgressState.Idle
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _compressionState.value = CompressionProgressState.Finished("Error: ${e.message}")
                delay(3000)
                _compressionState.value = CompressionProgressState.Idle
            }
        }
    }
}
