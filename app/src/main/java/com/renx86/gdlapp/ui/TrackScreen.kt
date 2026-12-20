package com.renx86.gdlapp.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.renx86.gdlapp.data.CreatorTrackingRepository
import com.renx86.gdlapp.data.db.TrackedCreatorEntity
import com.renx86.gdlapp.data.db.TrackedCreatorWithCounts
import com.renx86.gdlapp.ui.theme.*
import com.renx86.gdlapp.util.SupportedPlatform
import com.renx86.gdlapp.viewmodel.TrackViewModel
import java.util.Locale

private const val FILTER_ALL = "__ALL__"
private const val FILTER_NEW = "__NEW__"

@Composable
internal fun platformBadgeColor(platform: String): Color = when (platform.lowercase(Locale.US)) {
    "instagram" -> NeoPink
    "twitter" -> NeoBlue
    "pixiv" -> NeoYellow
    "tiktok" -> NeoPurple
    "reddit" -> NeoOrange
    "pinterest" -> NeoPink
    "bluesky" -> NeoBlue
    "artstation", "deviantart" -> NeoGreen
    else -> NeoYellow
}

internal fun formatRelativeTime(timestampMs: Long?, nowMs: Long = System.currentTimeMillis()): String {
    if (timestampMs == null || timestampMs <= 0L) return "never"
    val diffSec = ((nowMs - timestampMs).coerceAtLeast(0L)) / 1000L
    return when {
        diffSec < 60L -> "just now"
        diffSec < 3600L -> "${diffSec / 60L}m ago"
        diffSec < 86_400L -> "${diffSec / 3600L}h ago"
        diffSec < 604_800L -> "${diffSec / 86_400L}d ago"
        else -> "${diffSec / 604_800L}w ago"
    }
}

@Composable
fun TrackScreen(
    viewModel: TrackViewModel,
    onOpenCreator: (Long) -> Unit,
    onLoginToSite: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val tracked by viewModel.trackedCreators.collectAsStateWithLifecycle()
    val suggestions by viewModel.suggestedCreators.collectAsStateWithLifecycle()
    val checkState by viewModel.checkState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var selectedFilter by remember { mutableStateOf(FILTER_ALL) }
    var showAddSheet by remember { mutableStateOf(false) }
    var creatorPendingDelete by remember { mutableStateOf<TrackedCreatorEntity?>(null) }

    val totalNew = remember(tracked) { tracked.sumOf { it.newCount } }
    val trackedPlatforms = remember(tracked) {
        tracked.map { it.creator.platform.lowercase(Locale.US) }.distinct().sorted()
    }
    val filteredTracked = remember(tracked, selectedFilter) {
        when (selectedFilter) {
            FILTER_ALL -> tracked
            FILTER_NEW -> tracked.filter { it.newCount > 0 }
            else -> tracked.filter { it.creator.platform.equals(selectedFilter, ignoreCase = true) }
        }
    }

    // Reset filter if the selected platform no longer has any tracked creators
    LaunchedEffect(trackedPlatforms) {
        if (selectedFilter != FILTER_ALL && selectedFilter != FILTER_NEW && selectedFilter !in trackedPlatforms) {
            selectedFilter = FILTER_ALL
        }
    }

    if (showAddSheet) {
        AddCreatorSheet(
            onDismiss = { showAddSheet = false },
            onAddByUrl = { url, checkNow ->
                viewModel.addFromUrl(url, checkNow) { ok, msg ->
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    if (ok) showAddSheet = false
                }
            },
            onAddByHandle = { platform, handle, checkNow ->
                viewModel.addFromPlatformHandle(platform, handle, checkNow) { ok, msg ->
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    if (ok) showAddSheet = false
                }
            }
        )
    }

    creatorPendingDelete?.let { pending ->
        AlertDialog(
            onDismissRequest = { creatorPendingDelete = null },
            containerColor = NeoTheme.colors.surface,
            title = { Text("REMOVE TRACKER?", fontWeight = FontWeight.Black, color = NeoText) },
            text = {
                Text(
                    "Stop tracking @${pending.username} and clear their discovered post list? Already downloaded files on disk will not be deleted.",
                    color = NeoTextSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val id = pending.id
                    creatorPendingDelete = null
                    viewModel.removeCreator(id)
                }) {
                    Text("REMOVE", fontWeight = FontWeight.Black, color = NeoText)
                }
            },
            dismissButton = {
                TextButton(onClick = { creatorPendingDelete = null }) {
                    Text("CANCEL", fontWeight = FontWeight.Bold, color = NeoTextSecondary)
                }
            }
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(NeoTheme.colors.background)
    ) {
        // Header Bar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "TRACKED",
                    style = MaterialTheme.typography.displayMedium.copy(
                        fontWeight = FontWeight.Black,
                        color = NeoText
                    )
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (tracked.isNotEmpty()) {
                        val isBatch = checkState.isBatchChecking
                        Box(
                            modifier = Modifier
                                .heightIn(min = 44.dp)
                                .neoBrutalist(
                                    backgroundColor = if (isBatch) NeoPink else NeoTheme.colors.surface,
                                    borderWidth = 2.dp,
                                    shadowOffset = 3.dp
                                )
                                .clickable(role = Role.Button) {
                                    if (isBatch) viewModel.stopBatchCheck() else viewModel.checkAll()
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    if (isBatch) Icons.Default.Stop else Icons.Default.Refresh,
                                    contentDescription = if (isBatch) "Stop checking" else "Check all",
                                    tint = if (isBatch) NeoOnAccent else NeoText,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    if (isBatch) "STOP" else "CHECK ALL",
                                    fontWeight = FontWeight.Black,
                                    fontSize = 11.sp,
                                    color = if (isBatch) NeoOnAccent else NeoText
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .heightIn(min = 44.dp)
                            .neoBrutalist(
                                backgroundColor = NeoYellow,
                                borderWidth = 2.dp,
                                shadowOffset = 3.dp
                            )
                            .clickable(role = Role.Button) { showAddSheet = true }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                Icons.Default.Add,
                                contentDescription = "Add Creator",
                                tint = NeoOnAccent,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                "ADD",
                                fontWeight = FontWeight.Black,
                                fontSize = 11.sp,
                                color = NeoOnAccent
                            )
                        }
                    }
                }
            }

            Text(
                "${tracked.size} creator${if (tracked.size == 1) "" else "s"} • $totalNew new post${if (totalNew == 1) "" else "s"}",
                style = MaterialTheme.typography.labelMedium,
                color = NeoTextSecondary,
                fontWeight = FontWeight.Bold
            )

            // Batch check live progress strip
            if (checkState.isBatchChecking && checkState.batchTotalCount > 0) {
                Spacer(modifier = Modifier.height(10.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .neoBrutalist(
                            backgroundColor = NeoBlue,
                            borderWidth = 2.dp,
                            shadowOffset = 3.dp
                        )
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text(
                        "Checking ${checkState.batchCurrentIndex}/${checkState.batchTotalCount}: ${checkState.batchCurrentName ?: "..."}",
                        fontWeight = FontWeight.Black,
                        fontSize = 12.sp,
                        color = NeoOnAccent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = {
                            (checkState.batchCurrentIndex.toFloat() / checkState.batchTotalCount.coerceAtLeast(1))
                                .coerceIn(0f, 1f)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .border(1.dp, NeoBorder),
                        color = NeoOnAccent,
                        trackColor = NeoTheme.colors.surface
                    )
                }
            }
        }

        // Filter Chips
        if (tracked.isNotEmpty()) {
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                contentPadding = PaddingValues(horizontal = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    TrackFilterChip(
                        label = "ALL (${tracked.size})",
                        selected = selectedFilter == FILTER_ALL,
                        onClick = { selectedFilter = FILTER_ALL }
                    )
                }
                item {
                    TrackFilterChip(
                        label = "HAS NEW (${tracked.count { it.newCount > 0 }})",
                        selected = selectedFilter == FILTER_NEW,
                        onClick = { selectedFilter = FILTER_NEW }
                    )
                }
                items(trackedPlatforms) { platform ->
                    TrackFilterChip(
                        label = SupportedPlatform.labelFor(platform).uppercase(Locale.US),
                        selected = selectedFilter == platform,
                        onClick = { selectedFilter = platform }
                    )
                }
            }
        }

        // Content List
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Passive "Recently Downloaded Creators" suggestions card
            if (suggestions.isNotEmpty()) {
                item(key = "suggestions_card") {
                    NeoCollapsibleCard(
                        title = "RECENTLY DOWNLOADED (${suggestions.size})",
                        icon = {
                            Icon(
                                Icons.Default.People,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        backgroundColor = NeoTheme.colors.surface,
                        initiallyExpanded = tracked.isEmpty()
                    ) {
                        Text(
                            "Tap + to track creators you recently downloaded from.",
                            style = MaterialTheme.typography.bodySmall,
                            color = NeoTextSecondary,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(suggestions, key = { it.id }) { suggestion ->
                                SuggestionChipCard(
                                    suggestion = suggestion,
                                    onTrack = {
                                        viewModel.promoteSuggestion(suggestion.id)
                                        Toast.makeText(
                                            context,
                                            "Tracking @${suggestion.username}",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    },
                                    onDismiss = { viewModel.dismissSuggestion(suggestion.id) }
                                )
                            }
                        }
                    }
                }
            }

            if (tracked.isEmpty()) {
                item(key = "empty_state") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .neoBrutalist(
                                backgroundColor = NeoTheme.colors.surface,
                                shadowOffset = 6.dp
                            )
                            .padding(24.dp)
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                Icons.Default.People,
                                contentDescription = null,
                                tint = NeoText,
                                modifier = Modifier.size(48.dp)
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                "NO TRACKED CREATORS YET",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Black,
                                color = NeoText
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                "Track artists from Instagram, X, Pixiv, TikTok & more to check for new Reels and Posts and download only the ones you want.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = NeoTextSecondary
                            )
                            Spacer(modifier = Modifier.height(18.dp))
                            NeoButton(
                                text = "ADD CREATOR",
                                onClick = { showAddSheet = true },
                                color = NeoYellow,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            } else if (filteredTracked.isEmpty()) {
                item(key = "empty_filter") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .neoBrutalist(
                                backgroundColor = NeoTheme.colors.surface,
                                shadowOffset = 4.dp
                            )
                            .padding(20.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            if (selectedFilter == FILTER_NEW) "ALL CAUGHT UP — NO NEW POSTS"
                            else "NO CREATORS IN THIS FILTER",
                            fontWeight = FontWeight.Black,
                            color = NeoTextSecondary
                        )
                    }
                }
            } else {
                items(filteredTracked, key = { it.creator.id }) { item ->
                    val isChecking = item.creator.id in checkState.checkingCreatorIds
                    TrackedCreatorCard(
                        item = item,
                        isChecking = isChecking,
                        onOpen = { onOpenCreator(item.creator.id) },
                        onRefresh = { viewModel.checkCreator(item.creator.id) },
                        onMarkAllSeen = { viewModel.markAllSeen(item.creator.id) },
                        onOpenInBrowser = {
                            try {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(item.creator.profileUrl)))
                            } catch (_: Exception) {
                                Toast.makeText(context, "Could not open browser", Toast.LENGTH_SHORT).show()
                            }
                        },
                        onReLogin = {
                            val loginUrl = SupportedPlatform.loginUrlFor(item.creator.platform)
                                ?: item.creator.profileUrl
                            onLoginToSite(loginUrl)
                        },
                        onRemove = { creatorPendingDelete = item.creator }
                    )
                }
            }
        }
    }
}

@Composable
private fun TrackFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .heightIn(min = 38.dp)
            .neoBrutalist(
                backgroundColor = if (selected) NeoYellow else NeoTheme.colors.surface,
                borderWidth = 2.dp,
                shadowOffset = if (selected) 3.dp else 2.dp
            )
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontWeight = FontWeight.Black,
            fontSize = 11.sp,
            color = if (selected) NeoOnAccent else NeoText
        )
    }
}

@Composable
private fun SuggestionChipCard(
    suggestion: TrackedCreatorEntity,
    onTrack: () -> Unit,
    onDismiss: () -> Unit
) {
    Row(
        modifier = Modifier
            .neoBrutalist(
                backgroundColor = NeoBackground,
                borderWidth = 2.dp,
                shadowOffset = 3.dp
            )
            .padding(start = 8.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .background(platformBadgeColor(suggestion.platform))
                .border(1.5.dp, NeoBorder)
                .padding(horizontal = 5.dp, vertical = 2.dp)
        ) {
            Text(
                SupportedPlatform.shortBadgeFor(suggestion.platform),
                fontWeight = FontWeight.Black,
                fontSize = 10.sp,
                color = NeoOnAccent
            )
        }
        Text(
            "@${suggestion.username}",
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
            color = NeoText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 120.dp)
        )
        Box(
            modifier = Modifier
                .background(NeoGreen)
                .border(1.5.dp, NeoBorder)
                .clickable(role = Role.Button, onClick = onTrack)
                .padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Text("+ TRACK", fontWeight = FontWeight.Black, fontSize = 10.sp, color = NeoOnAccent)
        }
        IconButton(
            onClick = onDismiss,
            modifier = Modifier.size(32.dp)
        ) {
            Icon(
                Icons.Default.Close,
                contentDescription = "Dismiss suggestion",
                tint = NeoTextSecondary,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun TrackedCreatorCard(
    item: TrackedCreatorWithCounts,
    isChecking: Boolean,
    onOpen: () -> Unit,
    onRefresh: () -> Unit,
    onMarkAllSeen: () -> Unit,
    onOpenInBrowser: () -> Unit,
    onReLogin: () -> Unit,
    onRemove: () -> Unit
) {
    val creator = item.creator
    val hasNew = item.newCount > 0
    val hasError = !creator.lastError.isNullOrBlank()
    val isAuthError = CreatorTrackingRepository.isAuthError(creator.lastError)
    val isRateLimited = CreatorTrackingRepository.isRateLimitError(creator.lastError)
    val cardBg = if (hasNew) NeoYellow else NeoTheme.colors.surface
    val fg = if (hasNew) NeoOnAccent else NeoText
    val subFg = if (hasNew) NeoOnAccent.copy(alpha = 0.78f) else NeoTextSecondary

    var menuExpanded by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .neoBrutalist(
                backgroundColor = cardBg,
                borderWidth = 3.dp,
                shadowOffset = 6.dp
            )
            .clickable(onClick = onOpen)
            .padding(14.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Platform square badge
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .background(platformBadgeColor(creator.platform))
                        .border(2.dp, NeoBorder),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        SupportedPlatform.shortBadgeFor(creator.platform),
                        fontWeight = FontWeight.Black,
                        fontSize = 14.sp,
                        color = NeoOnAccent
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            "@${creator.username}",
                            fontWeight = FontWeight.Black,
                            fontSize = 16.sp,
                            color = fg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (hasNew) {
                            Box(
                                modifier = Modifier
                                    .background(NeoPink)
                                    .border(1.5.dp, NeoBorder)
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    "${item.newCount} NEW",
                                    fontWeight = FontWeight.Black,
                                    fontSize = 10.sp,
                                    color = NeoOnAccent
                                )
                            }
                        } else if (!hasError && creator.lastCheckedAt != null) {
                            Box(
                                modifier = Modifier
                                    .background(NeoGreen)
                                    .border(1.5.dp, NeoBorder)
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    "UP TO DATE",
                                    fontWeight = FontWeight.Black,
                                    fontSize = 9.sp,
                                    color = NeoOnAccent
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(3.dp))
                    val checkedLabel = if (creator.lastCheckedAt != null) {
                        "Checked ${formatRelativeTime(creator.lastCheckedAt)}"
                    } else {
                        "Not checked yet"
                    }
                    val latestLabel = if (item.latestPostType != null && (item.latestPostDate ?: 0L) > 0L) {
                        " • Latest: ${item.latestPostType} (${formatRelativeTime(item.latestPostDate)})"
                    } else if (item.totalDiscoveredCount > 0) {
                        " • ${item.totalDiscoveredCount} tracked"
                    } else ""

                    Text(
                        checkedLabel + latestLabel,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = subFg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Per-creator check button (48dp touch target)
                IconButton(
                    onClick = onRefresh,
                    enabled = !isChecking,
                    modifier = Modifier.size(48.dp)
                ) {
                    if (isChecking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.5.dp,
                            color = fg
                        )
                    } else {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = "Check @${creator.username}",
                            tint = fg
                        )
                    }
                }

                // Overflow menu
                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            Icons.Default.MoreVert,
                            contentDescription = "More options",
                            tint = fg
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                        containerColor = NeoTheme.colors.surface
                    ) {
                        if (hasNew) {
                            DropdownMenuItem(
                                text = { Text("Mark All Seen", fontWeight = FontWeight.Bold, color = NeoText) },
                                leadingIcon = { Icon(Icons.Default.DoneAll, null, tint = NeoText) },
                                onClick = {
                                    menuExpanded = false
                                    onMarkAllSeen()
                                }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Open Profile", fontWeight = FontWeight.Bold, color = NeoText) },
                            leadingIcon = { Icon(Icons.Default.OpenInBrowser, null, tint = NeoText) },
                            onClick = {
                                menuExpanded = false
                                onOpenInBrowser()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Site Cookies / Login", fontWeight = FontWeight.Bold, color = NeoText) },
                            leadingIcon = { Icon(Icons.Default.VpnKey, null, tint = NeoText) },
                            onClick = {
                                menuExpanded = false
                                onReLogin()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Remove Tracker", fontWeight = FontWeight.Black, color = NeoText) },
                            leadingIcon = { Icon(Icons.Default.Delete, null, tint = NeoText) },
                            onClick = {
                                menuExpanded = false
                                onRemove()
                            }
                        )
                    }
                }
            }

            if (hasError) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(NeoPink)
                        .border(2.dp, NeoBorder)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = when {
                            isAuthError -> "Login/cookies required — refresh session"
                            isRateLimited -> "Rate limited — wait a few minutes and retry"
                            else -> creator.lastError ?: "Check failed"
                        },
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = NeoOnAccent,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (isAuthError) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .background(NeoYellow)
                                .border(1.5.dp, NeoBorder)
                                .clickable(role = Role.Button, onClick = onReLogin)
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text("LOGIN", fontWeight = FontWeight.Black, fontSize = 10.sp, color = NeoOnAccent)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddCreatorSheet(
    onDismiss: () -> Unit,
    onAddByUrl: (String, Boolean) -> Unit,
    onAddByHandle: (SupportedPlatform, String, Boolean) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val clipboard = LocalClipboardManager.current

    var modeIndex by remember { mutableIntStateOf(0) } // 0 = URL, 1 = Platform + Handle
    var urlInput by remember { mutableStateOf("") }
    var selectedPlatform by remember { mutableStateOf(SupportedPlatform.INSTAGRAM) }
    var handleInput by remember { mutableStateOf("") }
    var checkImmediately by remember { mutableStateOf(true) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = NeoTheme.colors.surface,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 24.dp, vertical = 20.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "ADD CREATOR",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Black,
                    color = NeoText
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = NeoText)
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Mode toggle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(2.dp, NeoBorder)
            ) {
                listOf("PROFILE URL", "PLATFORM + HANDLE").forEachIndexed { idx, label ->
                    val selected = modeIndex == idx
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .background(if (selected) NeoYellow else NeoBackground)
                            .selectable(selected = selected, role = Role.Tab) { modeIndex = idx }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            label,
                            fontWeight = FontWeight.Black,
                            fontSize = 11.sp,
                            color = if (selected) NeoOnAccent else NeoText
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            if (modeIndex == 0) {
                NeoTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    placeholder = "https://www.instagram.com/artist/",
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = {
                        if (urlInput.isNotBlank()) onAddByUrl(urlInput, checkImmediately)
                    }),
                    trailingIcon = {
                        IconButton(onClick = {
                            val clip = try {
                                clipboard.getText()?.text
                            } catch (_: Exception) {
                                null
                            }
                            if (!clip.isNullOrBlank()) urlInput = clip.trim()
                        }) {
                            Icon(Icons.Default.ContentPaste, contentDescription = "Paste URL")
                        }
                    }
                )
            } else {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(SupportedPlatform.entries) { platform ->
                        val selected = selectedPlatform == platform
                        Box(
                            modifier = Modifier
                                .neoBrutalist(
                                    backgroundColor = if (selected) platformBadgeColor(platform.id) else NeoBackground,
                                    borderWidth = 2.dp,
                                    shadowOffset = if (selected) 3.dp else 1.dp
                                )
                                .selectable(selected = selected, role = Role.Tab) {
                                    selectedPlatform = platform
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Text(
                                platform.label.uppercase(Locale.US),
                                fontWeight = FontWeight.Black,
                                fontSize = 11.sp,
                                color = if (selected) NeoOnAccent else NeoText
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                NeoTextField(
                    value = handleInput,
                    onValueChange = { handleInput = it },
                    placeholder = selectedPlatform.handlePlaceholder,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = {
                        if (handleInput.isNotBlank()) {
                            onAddByHandle(selectedPlatform, handleInput, checkImmediately)
                        }
                    })
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .toggleable(
                        value = checkImmediately,
                        role = Role.Checkbox,
                        onValueChange = { checkImmediately = it }
                    )
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .background(if (checkImmediately) NeoGreen else NeoBackground)
                        .border(2.dp, NeoBorder),
                    contentAlignment = Alignment.Center
                ) {
                    if (checkImmediately) {
                        Icon(
                            Icons.Default.Check,
                            contentDescription = null,
                            tint = NeoOnAccent,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                Text(
                    "Check for recent posts right after adding",
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    color = NeoText
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            val canSubmit = if (modeIndex == 0) urlInput.isNotBlank() else handleInput.isNotBlank()
            NeoButton(
                text = "TRACK CREATOR",
                enabled = canSubmit,
                color = NeoYellow,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    if (modeIndex == 0) onAddByUrl(urlInput, checkImmediately)
                    else onAddByHandle(selectedPlatform, handleInput, checkImmediately)
                }
            )
        }
    }
}
