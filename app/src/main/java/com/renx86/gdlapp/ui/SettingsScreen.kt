package com.renx86.gdlapp.ui

import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.renx86.gdlapp.ui.theme.NeoBackground
import com.renx86.gdlapp.ui.theme.NeoText
import com.renx86.gdlapp.viewmodel.SettingsViewModel
import com.renx86.gdlapp.viewmodel.UpdateViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

private val QUICK_LOGIN_SITES = listOf(
    "Twitter" to "https://twitter.com/i/flow/login",
    "Instagram" to "https://www.instagram.com/accounts/login/",
    "Pixiv" to "https://accounts.pixiv.net/login",
    "Reddit" to "https://www.reddit.com/login/"
)

@Composable
fun SettingsScreen(
    updateViewModel: UpdateViewModel,
    settingsViewModel: SettingsViewModel = hiltViewModel(),
    onLoginToSite: (String) -> Unit = {},
    onManageArchive: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val compressionState by settingsViewModel.compressionState.collectAsStateWithLifecycle()
    val engineUpdateState by settingsViewModel.engineUpdateState.collectAsStateWithLifecycle()
    val currentEngineVersion by settingsViewModel.currentEngineVersion.collectAsStateWithLifecycle()
    val isCustomEngine by settingsViewModel.isCustomEngine.collectAsStateWithLifecycle()
    val autoCheckEngineUpdates by settingsViewModel.autoCheckEngineUpdates.collectAsStateWithLifecycle()

    val currentMode by settingsViewModel.themeMode.collectAsStateWithLifecycle()
    val currentStyle by settingsViewModel.themeStyle.collectAsStateWithLifecycle()
    val downloadPath by settingsViewModel.downloadPath.collectAsStateWithLifecycle()
    val isHiddenFolderEnabled by settingsViewModel.hiddenFolderEnabled.collectAsStateWithLifecycle()
    val isDeduplicationEnabled by settingsViewModel.deduplicationEnabled.collectAsStateWithLifecycle()
    val autoConvertWebp by settingsViewModel.autoConvertWebp.collectAsStateWithLifecycle()
    val keepOriginalFiles by settingsViewModel.keepOriginalFiles.collectAsStateWithLifecycle()
    val webpQuality by settingsViewModel.webpQuality.collectAsStateWithLifecycle()
    val loggedSites by settingsViewModel.loggedSites.collectAsStateWithLifecycle()

    // Tracks pending hidden-folder toggle across activity recreation while SAF picker is open
    var pendingHiddenToggle by rememberSaveable { mutableStateOf<Boolean?>(null) }

    val versionName = remember {
        try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "Unknown"
        } catch (_: Exception) {
            "Unknown"
        }
    }

    val directoryPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
        onResult = { uri ->
            val pendingHidden = pendingHiddenToggle
            pendingHiddenToggle = null
            if (uri != null) {
                val granted = settingsViewModel.setDownloadFolder(uri)
                if (granted && pendingHidden != null) {
                    settingsViewModel.setHiddenFolderEnabled(pendingHidden)
                } else if (!granted) {
                    Toast.makeText(context, "Could not persist permission for selected folder", Toast.LENGTH_SHORT).show()
                }
            }
        }
    )

    val backupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream"),
        onResult = { uri ->
            if (uri != null) {
                settingsViewModel.exportBackup(uri) { success ->
                    Toast.makeText(context, if (success) "Backup Saved!" else "Backup Failed", Toast.LENGTH_SHORT).show()
                }
            }
        }
    )

    val restoreLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri ->
            if (uri != null) {
                settingsViewModel.importBackup(uri) { success ->
                    Toast.makeText(
                        context,
                        if (success) "Settings Restored!" else "Restore Failed",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    )

    var totalFiles by remember { mutableIntStateOf(0) }
    var totalSize by remember { mutableLongStateOf(0L) }
    var isCalculatingStats by remember { mutableStateOf(false) }

    // Reset cached folder statistics whenever the user changes the download directory
    LaunchedEffect(downloadPath) {
        totalFiles = 0
        totalSize = 0L
        isCalculatingStats = false
    }

    // Calculate stats asynchronously using fast DocumentsContract cursor queries
    LaunchedEffect(downloadPath, isCalculatingStats) {
        if (!isCalculatingStats) return@LaunchedEffect
        val (fCount, sSum) = withContext(Dispatchers.IO) {
            try {
                if (downloadPath.startsWith("content://")) {
                    val treeUri = Uri.parse(downloadPath)
                    val rootId = DocumentsContract.getTreeDocumentId(treeUri)
                    val projection = arrayOf(
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_MIME_TYPE,
                        DocumentsContract.Document.COLUMN_SIZE
                    )
                    var files = 0
                    var bytes = 0L
                    val queue = ArrayDeque<String>()
                    queue.add(rootId)
                    while (queue.isNotEmpty()) {
                        val parentId = queue.removeFirst()
                        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
                        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { c ->
                            while (c.moveToNext()) {
                                val id = c.getString(0) ?: continue
                                val mime = c.getString(1)
                                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                                    queue.add(id)
                                } else {
                                    files++
                                    if (!c.isNull(2)) bytes += c.getLong(2)
                                }
                            }
                        }
                    }
                    files to bytes
                } else {
                    val dir = File(downloadPath)
                    if (dir.exists()) {
                        var files = 0
                        var bytes = 0L
                        dir.walkTopDown().filter { it.isFile }.forEach {
                            files++
                            bytes += it.length()
                        }
                        files to bytes
                    } else 0 to 0L
                }
            } catch (_: Exception) {
                0 to 0L
            }
        }
        totalFiles = fCount
        totalSize = sSum
        isCalculatingStats = false
    }

    val totalSizeMB = totalSize / 1024 / 1024

    val displayPath = remember(downloadPath) {
        if (downloadPath.startsWith("content://")) {
            try {
                val uri = Uri.parse(downloadPath)
                Uri.decode(uri.path)?.removePrefix("/tree/")?.replace(":", " > ") ?: downloadPath
            } catch (_: Exception) {
                downloadPath
            }
        } else {
            downloadPath
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(NeoBackground)
            .padding(horizontal = 24.dp),
        contentPadding = PaddingValues(top = 16.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "SETTINGS",
                    style = MaterialTheme.typography.displayMedium.copy(
                        fontWeight = FontWeight.Black,
                        color = NeoText
                    )
                )
            }
        }

        item {
            SettingsHeroCard(
                versionName = versionName,
                updateViewModel = updateViewModel
            )
        }

        item {
            SettingsAppearanceSection(
                currentStyle = currentStyle,
                currentMode = currentMode,
                onStyleSelected = { settingsViewModel.setThemeStyle(it) },
                onModeSelected = { settingsViewModel.setThemeMode(it) }
            )
        }

        item {
            SettingsStorageSection(
                downloadPath = displayPath,
                totalFiles = totalFiles,
                totalSizeMB = totalSizeMB,
                isCalculating = isCalculatingStats,
                onCalculateRequest = { isCalculatingStats = true },
                onPickFolder = {
                    pendingHiddenToggle = null
                    scope.launch {
                        val initialUri = withContext(Dispatchers.IO) {
                            try {
                                val publicDownloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                                val folderName = if (isHiddenFolderEnabled) ".GDL" else "GDL"
                                File(publicDownloads, folderName).mkdirs()
                                Uri.parse("content://com.android.externalstorage.documents/document/primary%3ADownload%2F$folderName")
                            } catch (_: Exception) {
                                null
                            }
                        }
                        try {
                            directoryPickerLauncher.launch(initialUri)
                        } catch (_: Exception) {
                            Toast.makeText(context, "No folder picker available on this device", Toast.LENGTH_SHORT).show()
                        }
                    }
                },
                isHiddenEnabled = isHiddenFolderEnabled,
                onHiddenToggled = { enabled ->
                    if (enabled == isHiddenFolderEnabled) return@SettingsStorageSection
                    pendingHiddenToggle = enabled
                    scope.launch {
                        val initialUri = withContext(Dispatchers.IO) {
                            try {
                                val publicDownloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                                val folderName = if (enabled) ".GDL" else "GDL"
                                File(publicDownloads, folderName).mkdirs()
                                Uri.parse("content://com.android.externalstorage.documents/document/primary%3ADownload%2F$folderName")
                            } catch (_: Exception) {
                                null
                            }
                        }
                        try {
                            directoryPickerLauncher.launch(initialUri)
                        } catch (_: Exception) {
                            pendingHiddenToggle = null
                            Toast.makeText(context, "No folder picker available on this device", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            )
        }

        item {
            SettingsDeduplicationSection(
                isDeduplicationEnabled = isDeduplicationEnabled,
                onDeduplicationToggled = { settingsViewModel.setDeduplicationEnabled(it) },
                onManageArchive = onManageArchive
            )
        }

        item {
            SettingsAuthSection(
                loggedSites = loggedSites,
                quickSites = QUICK_LOGIN_SITES,
                onLoginToSite = onLoginToSite,
                onRemoveSite = { site -> settingsViewModel.removeSite(site) },
                onClearAllCookies = {
                    settingsViewModel.clearAllCookies {
                        Toast.makeText(context, "All cookies and WebView sessions cleared", Toast.LENGTH_SHORT).show()
                    }
                },
                onImportPastedCookies = { text, onResult ->
                    settingsViewModel.importPastedCookies(text, onResult)
                },
                context = context
            )
        }

        item {
            SettingsCompressionSection(
                autoConvert = autoConvertWebp,
                onAutoConvertChange = { settingsViewModel.setAutoConvertWebp(it) },
                quality = webpQuality.toFloat(),
                onQualityChange = { settingsViewModel.setWebpQuality(it.toInt()) },
                keepOriginal = keepOriginalFiles,
                onKeepOriginalChange = { settingsViewModel.setKeepOriginalFiles(it) },
                compressionState = compressionState,
                onCompressExistingClick = { settingsViewModel.compressExistingLibrary() }
            )
        }

        item {
            SettingsBackupSection(
                onBackupClick = {
                    val dateStr = LocalDate.now().toString()
                    backupLauncher.launch("GDL_Backup_$dateStr.gdl.bkp")
                },
                onRestoreClick = {
                    restoreLauncher.launch(arrayOf("*/*"))
                }
            )
        }

        item {
            SettingsEngineSection(
                currentVersion = currentEngineVersion,
                isCustomEngine = isCustomEngine,
                autoCheckEnabled = autoCheckEngineUpdates,
                onAutoCheckToggled = { settingsViewModel.setAutoCheckEngineUpdates(it) },
                updateState = engineUpdateState,
                onCheckUpdate = { settingsViewModel.checkEngineUpdate() },
                onInstallUpdate = { settingsViewModel.installEngineUpdate(it) },
                onResetToBundled = { settingsViewModel.resetEngineToBundled() }
            )
        }

        item {
            SettingsAboutSection(
                versionName = versionName,
                context = context
            )
        }
    }
}
