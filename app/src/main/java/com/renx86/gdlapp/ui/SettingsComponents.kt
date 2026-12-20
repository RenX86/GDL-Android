package com.renx86.gdlapp.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cookie
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SdStorage
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.renx86.gdlapp.data.ThemeMode
import com.renx86.gdlapp.data.ThemeStyle
import com.renx86.gdlapp.data.engine.EngineUpdateInfo
import com.renx86.gdlapp.ui.theme.*
import com.renx86.gdlapp.util.OriginAndUrlValidator
import com.renx86.gdlapp.viewmodel.CompressionProgressState
import com.renx86.gdlapp.viewmodel.EngineUpdateState
import com.renx86.gdlapp.viewmodel.UpdateState
import com.renx86.gdlapp.viewmodel.UpdateViewModel
import java.util.Locale

@Composable
fun SettingsHeroCard(
    versionName: String,
    updateViewModel: UpdateViewModel
) {
    val updateState by updateViewModel.state.collectAsStateWithLifecycle()

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .neoBrutalist(backgroundColor = NeoTheme.colors.surface, shadowOffset = 8.dp)
            .padding(20.dp)
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .background(NeoYellow, shape = CircleShape)
                        .border(3.dp, NeoBorder, shape = CircleShape)
                        .padding(8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    androidx.compose.ui.viewinterop.AndroidView(
                        factory = { ctx ->
                            android.widget.ImageView(ctx).apply {
                                setImageResource(com.renx86.gdlapp.R.mipmap.ic_launcher)
                                scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Spacer(modifier = Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "GDL ANDROID",
                        fontWeight = FontWeight.Black,
                        fontSize = 20.sp,
                        color = NeoText
                    )
                    Text(
                        "v$versionName",
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = NeoTextSecondary
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            val statusText = when (updateState) {
                is UpdateState.Checking -> "Checking..."
                is UpdateState.UpToDate -> "You are on the latest version!"
                is UpdateState.Available -> "Update available: ${(updateState as UpdateState.Available).info.version}!"
                is UpdateState.Downloading -> "Downloading update..."
                is UpdateState.ReadyToInstall -> "Update ready to install!"
                is UpdateState.Error -> (updateState as UpdateState.Error).message
                else -> null
            }

            if (statusText != null) {
                val isPositive = updateState is UpdateState.Available || updateState is UpdateState.ReadyToInstall
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (isPositive) Modifier.background(NeoGreen).border(1.5.dp, NeoBorder).padding(6.dp)
                            else Modifier
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = statusText,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        color = if (isPositive) NeoOnAccent else NeoText,
                        textAlign = TextAlign.Center
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
            }

            val buttonText = when (updateState) {
                is UpdateState.Checking -> "Checking..."
                is UpdateState.Available -> "View Update"
                is UpdateState.Downloading -> "Downloading..."
                is UpdateState.ReadyToInstall -> "Install Update"
                else -> "Check for Updates"
            }

            NeoButton(
                text = buttonText,
                onClick = {
                    if (updateState is UpdateState.Available ||
                        updateState is UpdateState.ReadyToInstall ||
                        updateState is UpdateState.Downloading
                    ) {
                        updateViewModel.openSheet()
                    } else if (updateState !is UpdateState.Checking) {
                        updateViewModel.checkNow()
                    }
                },
                color = if (updateState is UpdateState.Available || updateState is UpdateState.ReadyToInstall) NeoGreen else NeoYellow,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
fun SettingsAppearanceSection(
    currentStyle: ThemeStyle,
    currentMode: ThemeMode,
    onStyleSelected: (ThemeStyle) -> Unit,
    onModeSelected: (ThemeMode) -> Unit
) {
    NeoCollapsibleCard(
        title = "APPEARANCE",
        icon = { Icon(Icons.Default.Palette, contentDescription = null) },
        backgroundColor = NeoPink,
        initiallyExpanded = false
    ) {
        Text("THEME STYLE", fontWeight = FontWeight.Black, fontSize = 14.sp, color = NeoOnAccent)
        Spacer(modifier = Modifier.height(8.dp))
        NeoSegmentedToggle(
            options = ThemeStyle.entries,
            selectedOption = currentStyle,
            onOptionSelected = onStyleSelected,
            label = { it.name }
        )

        Spacer(modifier = Modifier.height(16.dp))

        Text("MODE", fontWeight = FontWeight.Black, fontSize = 14.sp, color = NeoOnAccent)
        Spacer(modifier = Modifier.height(8.dp))
        NeoSegmentedToggle(
            options = ThemeMode.entries,
            selectedOption = currentMode,
            onOptionSelected = onModeSelected,
            label = { it.name }
        )
    }
}

@Composable
fun SettingsStorageSection(
    downloadPath: String,
    totalFiles: Int,
    totalSizeMB: Long,
    isCalculating: Boolean = false,
    onCalculateRequest: () -> Unit = {},
    onPickFolder: () -> Unit,
    isHiddenEnabled: Boolean,
    onHiddenToggled: (Boolean) -> Unit
) {
    NeoCollapsibleCard(
        title = "STORAGE",
        icon = { Icon(Icons.Default.SdStorage, contentDescription = null) },
        backgroundColor = NeoBlue,
        initiallyExpanded = false
    ) {
        Text("DOWNLOAD LOCATION", fontWeight = FontWeight.Black, fontSize = 14.sp, color = NeoOnAccent)
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            downloadPath,
            style = MaterialTheme.typography.bodySmall,
            color = NeoOnAccent.copy(alpha = 0.85f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(modifier = Modifier.height(16.dp))

        Text("FOLDER VISIBILITY", fontWeight = FontWeight.Black, fontSize = 14.sp, color = NeoOnAccent)
        Spacer(modifier = Modifier.height(8.dp))
        NeoSegmentedToggle(
            options = listOf(false, true),
            selectedOption = isHiddenEnabled,
            onOptionSelected = onHiddenToggled,
            label = { if (it) "HIDDEN (.GDL)" else "NORMAL (GDL)" }
        )

        Spacer(modifier = Modifier.height(16.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("FILES", fontWeight = FontWeight.Bold, fontSize = 11.sp, color = NeoOnAccent.copy(alpha = 0.8f))
                if (isCalculating) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp).padding(top = 4.dp), color = NeoOnAccent, strokeWidth = 3.dp)
                } else if (totalFiles == 0 && totalSizeMB == 0L) {
                    Text("---", fontWeight = FontWeight.Black, fontSize = 24.sp, color = NeoOnAccent)
                } else {
                    Text("$totalFiles", fontWeight = FontWeight.Black, fontSize = 24.sp, color = NeoOnAccent)
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("SIZE", fontWeight = FontWeight.Bold, fontSize = 11.sp, color = NeoOnAccent.copy(alpha = 0.8f))
                if (isCalculating) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp).padding(top = 4.dp), color = NeoOnAccent, strokeWidth = 3.dp)
                } else if (totalFiles == 0 && totalSizeMB == 0L) {
                    Text("---", fontWeight = FontWeight.Black, fontSize = 24.sp, color = NeoOnAccent)
                } else {
                    Text("$totalSizeMB MB", fontWeight = FontWeight.Black, fontSize = 24.sp, color = NeoOnAccent)
                }
            }
        }

        if (totalFiles == 0 && totalSizeMB == 0L && !isCalculating) {
            Spacer(modifier = Modifier.height(8.dp))
            NeoButton(
                text = "Calculate Usage",
                onClick = onCalculateRequest,
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (totalSizeMB > 0) {
            Spacer(modifier = Modifier.height(8.dp))

            val storageFraction = (totalSizeMB.toFloat() / 1024f).coerceIn(0f, 1f)
            val animatedProgress by animateFloatAsState(
                targetValue = storageFraction,
                animationSpec = tween(1000),
                label = "StorageProgress"
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(20.dp)
                    .border(3.dp, NeoBorder)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(NeoTheme.colors.surface)
                )
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(fraction = animatedProgress.coerceAtLeast(0.02f))
                        .background(NeoYellow)
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        NeoButton(
            text = "Change Folder",
            onClick = onPickFolder,
            color = NeoYellow,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
fun SettingsDeduplicationSection(
    isDeduplicationEnabled: Boolean,
    onDeduplicationToggled: (Boolean) -> Unit,
    onManageArchive: () -> Unit
) {
    NeoCollapsibleCard(
        title = "DEDUPLICATION",
        icon = { Icon(Icons.Default.List, contentDescription = null) },
        backgroundColor = NeoOrange,
        initiallyExpanded = false
    ) {
        Text("SKIP EXISTS", fontWeight = FontWeight.Black, fontSize = 14.sp, color = NeoOnAccent)
        Text(
            "Uses a fast SQLite database to track what you've downloaded to skip duplicates.",
            fontSize = 11.sp,
            color = NeoOnAccent.copy(alpha = 0.85f)
        )
        Spacer(modifier = Modifier.height(8.dp))

        NeoSegmentedToggle(
            options = listOf(true, false),
            selectedOption = isDeduplicationEnabled,
            onOptionSelected = onDeduplicationToggled,
            label = { if (it) "ON (SKIP)" else "OFF (DOWNLOAD ALL)" }
        )

        Spacer(modifier = Modifier.height(16.dp))
        NeoButton(
            text = "Manage Download History",
            onClick = onManageArchive,
            color = NeoTheme.colors.surface,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
fun SettingsAuthSection(
    loggedSites: Set<String>,
    quickSites: List<Pair<String, String>>,
    onLoginToSite: (String) -> Unit,
    onRemoveSite: (String) -> Unit,
    onClearAllCookies: () -> Unit,
    onImportPastedCookies: (String, (Boolean) -> Unit) -> Unit,
    context: Context
) {
    var showAdvancedAuth by remember { mutableStateOf(false) }
    var customUrl by remember { mutableStateOf("") }
    var showPasteDialog by remember { mutableStateOf(false) }
    var pasteText by remember { mutableStateOf("") }
    var showClearConfirm by remember { mutableStateOf(false) }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            containerColor = NeoTheme.colors.surface,
            title = { Text("CLEAR ALL COOKIES?", fontWeight = FontWeight.Black, color = NeoText) },
            text = {
                Text(
                    "This deletes cookies.txt and signs you out of all WebView sessions and Web Storage.",
                    color = NeoTextSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showClearConfirm = false
                    onClearAllCookies()
                }) {
                    Text("CLEAR ALL", fontWeight = FontWeight.Black, color = NeoText)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("CANCEL", fontWeight = FontWeight.Bold, color = NeoTextSecondary)
                }
            }
        )
    }

    fun launchCustomLogin() {
        val normalized = OriginAndUrlValidator.normalizeHttpsLoginUrl(customUrl)
        if (normalized == null) {
            Toast.makeText(context, "Enter a valid HTTPS site URL (e.g. example.com/login)", Toast.LENGTH_SHORT).show()
        } else {
            onLoginToSite(normalized)
        }
    }

    NeoCollapsibleCard(
        title = "AUTH",
        icon = { Icon(Icons.Default.Cookie, contentDescription = null) },
        backgroundColor = NeoOrange,
        initiallyExpanded = false,
        titleTrailing = {
            if (loggedSites.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .background(NeoGreen)
                        .border(2.dp, NeoBorder)
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = NeoOnAccent,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            "${loggedSites.size} Active",
                            fontWeight = FontWeight.Black,
                            fontSize = 10.sp,
                            color = NeoOnAccent
                        )
                    }
                }
            }
        }
    ) {
        if (loggedSites.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(NeoTheme.colors.surface)
                    .border(2.dp, NeoBorder)
                    .padding(12.dp)
            ) {
                Text(
                    "No cookies saved. Log in to a site below.",
                    fontWeight = FontWeight.Bold,
                    color = NeoTextSecondary
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                loggedSites.sorted().forEach { site ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .neoBrutalist(backgroundColor = NeoTheme.colors.surface, shadowOffset = 3.dp)
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null, tint = NeoGreen, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                site,
                                fontWeight = FontWeight.Black,
                                color = NeoText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clickable(role = Role.Button) { onRemoveSite(site) }
                                .padding(horizontal = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "REMOVE",
                                color = if (NeoTheme.colors.isMonochrome) NeoText else NeoPink,
                                fontWeight = FontWeight.Black,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
        Text("ADD ACCOUNT", fontWeight = FontWeight.Black, fontSize = 14.sp, color = NeoOnAccent)
        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            quickSites.take(2).forEach { (name, url) ->
                NeoButton(
                    text = name,
                    onClick = { onLoginToSite(url) },
                    color = NeoYellow,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            quickSites.drop(2).forEach { (name, url) ->
                NeoButton(
                    text = name,
                    onClick = { onLoginToSite(url) },
                    color = NeoYellow,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .neoBrutalist(
                    backgroundColor = NeoTheme.colors.surface,
                    borderWidth = 2.dp,
                    shadowOffset = 3.dp
                )
                .clickable(role = Role.Button) { showAdvancedAuth = !showAdvancedAuth }
                .semantics {
                    stateDescription = if (showAdvancedAuth) "Expanded" else "Collapsed"
                }
                .padding(12.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("ADVANCED", fontWeight = FontWeight.Black, fontSize = 14.sp, color = NeoText)
                Text(
                    if (showAdvancedAuth) "▲" else "▼",
                    fontWeight = FontWeight.Black,
                    color = NeoText,
                    modifier = Modifier.clearAndSetSemantics { }
                )
            }
        }

        AnimatedVisibility(visible = showAdvancedAuth, enter = expandVertically(), exit = shrinkVertically()) {
            Column {
                Spacer(modifier = Modifier.height(12.dp))
                Text("CUSTOM SITE (HTTPS)", fontWeight = FontWeight.Black, fontSize = 14.sp, color = NeoOnAccent)
                Spacer(modifier = Modifier.height(8.dp))
                NeoTextField(
                    value = customUrl,
                    onValueChange = { customUrl = it },
                    placeholder = "https://example.com/login",
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { launchCustomLogin() }),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                NeoButton(
                    text = "Open Login",
                    onClick = ::launchCustomLogin,
                    color = NeoBlue,
                    enabled = customUrl.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    NeoButton(
                        text = "Paste Cookies",
                        onClick = { showPasteDialog = true },
                        color = NeoBlue,
                        modifier = Modifier.weight(1f)
                    )
                    NeoButton(
                        text = "Clear All",
                        onClick = { showClearConfirm = true },
                        color = NeoPink,
                        modifier = Modifier.weight(1f)
                    )
                }

                if (showPasteDialog) {
                    Spacer(modifier = Modifier.height(16.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .neoBrutalist(backgroundColor = NeoTheme.colors.surface, shadowOffset = 4.dp)
                            .padding(16.dp)
                    ) {
                        Column {
                            Text("PASTE NETSCAPE COOKIES", fontWeight = FontWeight.Black, fontSize = 14.sp, color = NeoText)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text("Paste a cookies.txt in Netscape format (supports #HttpOnly_ rows).", fontSize = 11.sp, color = NeoTextSecondary)
                            Spacer(modifier = Modifier.height(8.dp))
                            NeoTextField(
                                value = pasteText,
                                onValueChange = { pasteText = it },
                                placeholder = "# Netscape HTTP Cookie File...",
                                singleLine = false,
                                maxLines = 8,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 180.dp)
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                NeoButton(
                                    text = "Import",
                                    onClick = {
                                        onImportPastedCookies(pasteText) { success ->
                                            if (success) {
                                                Toast.makeText(context, "Cookies imported!", Toast.LENGTH_SHORT).show()
                                                showPasteDialog = false
                                                pasteText = ""
                                            } else {
                                                Toast.makeText(context, "Invalid Netscape cookie format", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    },
                                    color = NeoGreen,
                                    modifier = Modifier.weight(1f)
                                )
                                NeoButton(
                                    text = "Cancel",
                                    onClick = { showPasteDialog = false },
                                    color = NeoTheme.colors.surface,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsBackupSection(
    onBackupClick: () -> Unit,
    onRestoreClick: () -> Unit
) {
    NeoCollapsibleCard(
        title = "BACKUP & RESTORE",
        icon = { Icon(Icons.Default.Save, contentDescription = null) },
        backgroundColor = NeoOrange,
        initiallyExpanded = false
    ) {
        Text(
            "Exports settings, saved cookies, and deduplication archive (.gdl.bkp). Keep backup files private.",
            fontSize = 11.sp,
            color = NeoOnAccent.copy(alpha = 0.85f)
        )
        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            NeoButton(
                text = "Export Settings",
                onClick = onBackupClick,
                color = NeoBlue,
                modifier = Modifier.weight(1f)
            )
            NeoButton(
                text = "Import Settings",
                onClick = onRestoreClick,
                color = NeoYellow,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
fun SettingsCompressionSection(
    autoConvert: Boolean,
    onAutoConvertChange: (Boolean) -> Unit,
    quality: Float,
    onQualityChange: (Float) -> Unit,
    keepOriginal: Boolean,
    onKeepOriginalChange: (Boolean) -> Unit,
    compressionState: CompressionProgressState = CompressionProgressState.Idle,
    onCompressExistingClick: () -> Unit = {}
) {
    NeoCollapsibleCard(
        title = "COMPRESSION",
        icon = { Icon(Icons.Default.Image, contentDescription = null) },
        backgroundColor = NeoPink,
        initiallyExpanded = false
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .toggleable(
                    value = autoConvert,
                    role = Role.Switch,
                    onValueChange = onAutoConvertChange
                ),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text("AUTO-CONVERT", fontWeight = FontWeight.Black, fontSize = 14.sp, color = NeoOnAccent)
                Text("Convert new downloads to WebP", fontSize = 11.sp, color = NeoOnAccent.copy(alpha = 0.85f))
            }
            Switch(
                checked = autoConvert,
                onCheckedChange = null,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = NeoYellow,
                    checkedTrackColor = NeoOnAccent,
                    uncheckedThumbColor = NeoTheme.colors.surface,
                    uncheckedTrackColor = NeoBorder
                )
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .toggleable(
                    value = keepOriginal,
                    role = Role.Switch,
                    onValueChange = onKeepOriginalChange
                ),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text("KEEP ORIGINALS", fontWeight = FontWeight.Black, fontSize = 14.sp, color = NeoOnAccent)
                Text("Don't delete original JPG/PNG", fontSize = 11.sp, color = NeoOnAccent.copy(alpha = 0.85f))
            }
            Switch(
                checked = keepOriginal,
                onCheckedChange = null,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = NeoYellow,
                    checkedTrackColor = NeoOnAccent,
                    uncheckedThumbColor = NeoTheme.colors.surface,
                    uncheckedTrackColor = NeoBorder
                )
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        Text("WEBP QUALITY: ${quality.toInt()}%", fontWeight = FontWeight.Black, fontSize = 14.sp, color = NeoOnAccent)
        Slider(
            value = quality,
            onValueChange = onQualityChange,
            valueRange = 10f..100f,
            steps = 8,
            colors = SliderDefaults.colors(
                thumbColor = NeoYellow,
                activeTrackColor = NeoOnAccent,
                inactiveTrackColor = NeoOnAccent.copy(alpha = 0.35f)
            )
        )

        Spacer(modifier = Modifier.height(16.dp))

        when (compressionState) {
            is CompressionProgressState.Running -> {
                Text(compressionState.statusText, fontWeight = FontWeight.Bold, fontSize = 12.sp, color = NeoOnAccent)
                Spacer(modifier = Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { compressionState.progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(12.dp)
                        .border(2.dp, NeoBorder),
                    color = NeoYellow,
                    trackColor = NeoTheme.colors.surface,
                )
            }
            is CompressionProgressState.Finished -> {
                Text(compressionState.message, fontWeight = FontWeight.Bold, fontSize = 12.sp, color = NeoOnAccent)
                Spacer(modifier = Modifier.height(8.dp))
                NeoButton(
                    text = "Compress Existing Library",
                    onClick = onCompressExistingClick,
                    color = NeoYellow,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            is CompressionProgressState.Idle -> {
                NeoButton(
                    text = "Compress Existing Library",
                    onClick = onCompressExistingClick,
                    color = NeoYellow,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
fun SettingsAboutSection(
    versionName: String,
    context: Context
) {
    NeoCollapsibleCard(
        title = "ABOUT",
        icon = { Icon(Icons.Default.Info, contentDescription = null) },
        backgroundColor = NeoPurple,
        initiallyExpanded = false
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("VERSION", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = NeoOnAccent.copy(alpha = 0.8f))
            Text("v$versionName", fontWeight = FontWeight.Black, fontSize = 14.sp, color = NeoOnAccent)
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(role = Role.Button) {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/RenX86/GDL-Android"))
                    try {
                        context.startActivity(intent)
                    } catch (_: Exception) {
                    }
                },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("GITHUB", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = NeoOnAccent.copy(alpha = 0.8f))
            Text(
                "RenX86/GDL-Android",
                fontWeight = FontWeight.Black,
                fontSize = 14.sp,
                color = NeoOnAccent,
                textDecoration = TextDecoration.Underline
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("LICENSE", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = NeoOnAccent.copy(alpha = 0.8f))
            Text("GNU GPLv3", fontWeight = FontWeight.Black, fontSize = 14.sp, color = NeoOnAccent)
        }
    }
}

@Composable
fun SettingsEngineSection(
    currentVersion: String,
    isCustomEngine: Boolean,
    autoCheckEnabled: Boolean,
    onAutoCheckToggled: (Boolean) -> Unit,
    updateState: EngineUpdateState,
    onCheckUpdate: () -> Unit,
    onInstallUpdate: (EngineUpdateInfo) -> Unit,
    onResetToBundled: () -> Unit
) {
    NeoCollapsibleCard(
        title = "CORE ENGINE (GALLERY-DL)",
        icon = { Icon(Icons.Default.Terminal, contentDescription = null) },
        backgroundColor = NeoTheme.colors.surface,
        initiallyExpanded = true
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("ENGINE VERSION", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = NeoTextSecondary)

            Box(
                modifier = Modifier
                    .neoBrutalist(
                        backgroundColor = if (isCustomEngine) NeoGreen else NeoYellow,
                        borderWidth = 1.5.dp,
                        shadowOffset = 2.dp
                    )
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "v$currentVersion" + (if (isCustomEngine) " (CUSTOM)" else " (BUNDLED)"),
                    fontWeight = FontWeight.Black,
                    fontSize = 12.sp,
                    color = NeoOnAccent
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        when (updateState) {
            is EngineUpdateState.Checking -> {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = NeoText)
                    Text("Checking PyPI for engine updates...", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = NeoText)
                }
                Spacer(modifier = Modifier.height(8.dp))
            }

            is EngineUpdateState.UpdateAvailable -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .neoBrutalist(backgroundColor = NeoTheme.colors.background, borderWidth = 2.dp, shadowOffset = 3.dp)
                        .padding(12.dp)
                ) {
                    Column {
                        Text(
                            text = "NEW VERSION: v${updateState.info.version}",
                            fontWeight = FontWeight.Black,
                            fontSize = 14.sp,
                            color = NeoText
                        )
                        Text(
                            text = "${String.format(Locale.US, "%.1f", updateState.info.sizeBytes / 1024f / 1024f)} MB • Released ${updateState.info.releaseDate.take(10)}",
                            fontSize = 12.sp,
                            color = NeoTextSecondary,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        NeoButton(
                            text = "UPDATE ENGINE NOW",
                            onClick = { onInstallUpdate(updateState.info) },
                            color = NeoGreen,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }

            is EngineUpdateState.Downloading -> {
                Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    val percent = (updateState.progress * 100).toInt()
                    Text(
                        text = "DOWNLOADING & EXTRACTING: $percent%",
                        fontWeight = FontWeight.Black,
                        fontSize = 12.sp,
                        color = NeoText
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { updateState.progress },
                        modifier = Modifier.fillMaxWidth().height(10.dp).border(1.5.dp, NeoBorder),
                        color = NeoGreen,
                        trackColor = NeoTheme.colors.background
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
            }

            is EngineUpdateState.Success -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(NeoGreen)
                        .border(1.5.dp, NeoBorder)
                        .padding(8.dp)
                ) {
                    Text(
                        text = updateState.message,
                        color = NeoOnAccent,
                        fontWeight = FontWeight.Black,
                        fontSize = 13.sp
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
            }

            is EngineUpdateState.Error -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(NeoPink)
                        .border(1.5.dp, NeoBorder)
                        .padding(8.dp)
                ) {
                    Text(
                        text = updateState.message,
                        color = NeoOnAccent,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
            }

            is EngineUpdateState.UpToDate -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(NeoGreen)
                        .border(1.5.dp, NeoBorder)
                        .padding(8.dp)
                ) {
                    Text(
                        text = "gallery-dl is up to date!",
                        color = NeoOnAccent,
                        fontWeight = FontWeight.Black,
                        fontSize = 13.sp
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
            }

            is EngineUpdateState.Idle -> {}
        }

        NeoButton(
            text = "CHECK FOR ENGINE UPDATE",
            onClick = onCheckUpdate,
            color = NeoBlue,
            enabled = updateState !is EngineUpdateState.Checking && updateState !is EngineUpdateState.Downloading,
            modifier = Modifier.fillMaxWidth()
        )

        if (isCustomEngine) {
            Spacer(modifier = Modifier.height(8.dp))
            NeoButton(
                text = "RESET TO BUNDLED ENGINE",
                onClick = onResetToBundled,
                color = NeoPink,
                enabled = updateState !is EngineUpdateState.Downloading,
                modifier = Modifier.fillMaxWidth()
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .toggleable(
                    value = autoCheckEnabled,
                    role = Role.Switch,
                    onValueChange = onAutoCheckToggled
                ),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text("AUTO-CHECK ENGINE", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = NeoText)
                Text("Check PyPI automatically on app launch", fontSize = 11.sp, color = NeoTextSecondary)
            }
            Switch(
                checked = autoCheckEnabled,
                onCheckedChange = null,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = NeoYellow,
                    checkedTrackColor = NeoBorder,
                    uncheckedThumbColor = NeoTheme.colors.surface,
                    uncheckedTrackColor = NeoTextSecondary
                )
            )
        }
    }
}
