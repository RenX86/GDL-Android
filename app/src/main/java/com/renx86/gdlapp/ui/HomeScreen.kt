package com.renx86.gdlapp.ui

import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Environment
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Update
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.renx86.gdlapp.data.DownloadPreferences
import com.renx86.gdlapp.data.db.DownloadHistoryEntity
import com.renx86.gdlapp.ui.theme.*
import com.renx86.gdlapp.viewmodel.UpdateState
import com.renx86.gdlapp.viewmodel.UpdateViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun HomeScreen(
    updateViewModel: UpdateViewModel,
    downloadPrefs: DownloadPreferences,
    initialUrl: String = "",
    onSharedUrlConsumed: () -> Unit = {},
    activeDownloads: List<DownloadHistoryEntity> = emptyList(),
    isDownloading: Boolean = false,
    onDownload: (String) -> Unit,
    onRetry: (String) -> Unit = {},
    onRemove: (String) -> Unit = {},
    onCancel: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var url by remember { mutableStateOf("") }
    LaunchedEffect(initialUrl) {
        if (initialUrl.isNotEmpty()) {
            url = initialUrl
            onSharedUrlConsumed()
        }
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val downloadPath by downloadPrefs.downloadPathFlow.collectAsStateWithLifecycle()
    var safGrantRevision by remember { mutableIntStateOf(0) }
    val needsSetup = remember(downloadPath, safGrantRevision) {
        !downloadPrefs.hasValidSafPermission(downloadPath)
    }

    val directoryPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
        onResult = { uri ->
            if (uri != null) {
                val rw = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                try {
                    context.contentResolver.takePersistableUriPermission(uri, rw)
                } catch (_: Exception) {
                }
                downloadPrefs.setDownloadPath(uri.toString())
                // Bump revision so re-granting the same restored URI immediately exits setup screen
                safGrantRevision++
            }
        }
    )

    Crossfade(targetState = needsSetup, animationSpec = tween(200), label = "HomeSetupCrossfade") { setupRequired ->
        if (setupRequired) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(NeoBackground)
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .neoBrutalist(backgroundColor = NeoTheme.colors.surface, borderWidth = 4.dp, shadowOffset = 8.dp)
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        "WELCOME TO GDL",
                        fontWeight = FontWeight.Black,
                        fontSize = 24.sp,
                        color = NeoText
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        "To start downloading, select a folder where downloaded media will be saved.",
                        color = NeoTextSecondary
                    )
                    Spacer(modifier = Modifier.height(24.dp))
                    NeoButton(
                        text = "SELECT FOLDER",
                        onClick = {
                            scope.launch {
                                val initialUri = withContext(Dispatchers.IO) {
                                    try {
                                        val publicDownloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                                        File(publicDownloads, "GDL").mkdirs()
                                        Uri.parse("content://com.android.externalstorage.documents/document/primary%3ADownload%2FGDL")
                                    } catch (_: Exception) {
                                        null
                                    }
                                }
                                directoryPickerLauncher.launch(initialUri)
                            }
                        },
                        color = NeoYellow,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            return@Crossfade
        }

        val updateState by updateViewModel.state.collectAsStateWithLifecycle()

        fun submitDownload() {
            val trimmed = url.trim()
            if (trimmed.isNotEmpty()) {
                onDownload(trimmed)
                url = ""
            }
        }

        // Keep pulse State<Float> un-dereferenced in composable scope so only graphicsLayer redraws
        val shouldPulse = url.isNotBlank() && !isDownloading
        val pulseState: State<Float>? = if (shouldPulse) {
            val infiniteTransition = rememberInfiniteTransition(label = "DownloadPulse")
            infiniteTransition.animateFloat(
                initialValue = 1.0f,
                targetValue = 1.02f,
                animationSpec = infiniteRepeatable(
                    animation = tween(800),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "PulseScale"
            )
        } else null

        LazyColumn(
            modifier = modifier
                .fillMaxSize()
                .background(NeoBackground)
                .padding(horizontal = 24.dp),
            contentPadding = PaddingValues(top = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (updateState is UpdateState.Available) {
                val info = (updateState as UpdateState.Available).info
                item(key = "update_banner") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .neoBrutalist(backgroundColor = NeoYellow, shadowOffset = 4.dp)
                            .clickable(role = Role.Button) { updateViewModel.openSheet() }
                            .padding(16.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Update, contentDescription = null, tint = NeoOnAccent, modifier = Modifier.size(32.dp))
                            Spacer(modifier = Modifier.width(16.dp))
                            Column {
                                Text("UPDATE AVAILABLE", fontWeight = FontWeight.Black, color = NeoOnAccent)
                                Text(info.version, fontWeight = FontWeight.Bold, color = NeoOnAccent.copy(alpha = 0.8f), fontSize = 12.sp)
                            }
                        }
                    }
                }
            }

            item(key = "hero_header") {
                Spacer(modifier = Modifier.height(if (updateState is UpdateState.Available) 8.dp else 48.dp))
                Column(horizontalAlignment = Alignment.Start) {
                    Text(
                        "GDL",
                        style = MaterialTheme.typography.displayMedium.copy(
                            fontWeight = FontWeight.Black,
                            fontSize = 48.sp,
                            color = NeoText
                        )
                    )
                    Text(
                        "ANDROID",
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontWeight = FontWeight.Black,
                            color = if (NeoTheme.colors.isMonochrome) NeoTextSecondary else NeoPink
                        )
                    )
                }
                Spacer(modifier = Modifier.height(24.dp))
            }

            item(key = "url_input") {
                NeoTextField(
                    value = url,
                    onValueChange = { url = it },
                    placeholder = "Paste Gallery-DL URL...",
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { submitDownload() }),
                    modifier = Modifier.fillMaxWidth(),
                    trailingIcon = {
                        IconButton(onClick = {
                            val cm = context.getSystemService(ClipboardManager::class.java)
                            val clipData = cm?.primaryClip
                            if (clipData != null && clipData.itemCount > 0) {
                                val clip = clipData.getItemAt(0)?.coerceToText(context)?.toString()
                                if (!clip.isNullOrBlank()) url = clip.trim()
                            }
                        }) {
                            Icon(Icons.Default.ContentPaste, contentDescription = "Paste URL")
                        }
                    }
                )
            }

            item(key = "download_button") {
                Spacer(modifier = Modifier.height(8.dp))
                NeoButton(
                    text = "Download",
                    onClick = ::submitDownload,
                    enabled = url.isNotBlank(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            val s = pulseState?.value ?: 1f
                            scaleX = s
                            scaleY = s
                        }
                )
            }

            if (activeDownloads.isNotEmpty()) {
                item(key = "active_header") {
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        "ACTIVE DOWNLOADS",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Black,
                            color = NeoTextSecondary
                        )
                    )
                }

                items(activeDownloads, key = { it.id }) { item ->
                    Box(modifier = Modifier.animateItem()) {
                        NeoHistoryCard(
                            item = item,
                            onRetry = onRetry,
                            onRemove = onRemove,
                            onCancel = onCancel
                        )
                    }
                }
            }
        }
    }
}
