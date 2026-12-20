package com.renx86.gdlapp.ui

import android.content.Intent
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.renx86.gdlapp.data.db.DownloadHistoryEntity
import com.renx86.gdlapp.data.db.DownloadStatus
import com.renx86.gdlapp.ui.theme.*
import com.renx86.gdlapp.util.CreatorUrlResolver
import com.renx86.gdlapp.util.OriginAndUrlValidator
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class HistoryFilter { ALL, ACTIVE, COMPLETED, FAILED, CANCELLED }

private const val HISTORY_DATE_PATTERN = "MMM dd, h:mm a"

private data class HistoryCounts(
    val total: Int,
    val active: Int,
    val completed: Int,
    val failed: Int,
    val cancelled: Int
)

@Composable
fun HistoryScreen(
    downloads: List<DownloadHistoryEntity>,
    onRetry: (String) -> Unit,
    onRemove: (String) -> Unit,
    onCancel: (String) -> Unit = {},
    onClearAll: () -> Unit,
    trackedCreatorKeys: Set<String> = emptySet(),
    onTrackCreatorUrl: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var selectedFilter by remember { mutableStateOf(HistoryFilter.ALL) }
    var showClearConfirm by remember { mutableStateOf(false) }

    val counts = remember(downloads) {
        var active = 0
        var completed = 0
        var failed = 0
        var cancelled = 0
        for (item in downloads) {
            when (item.status) {
                DownloadStatus.DOWNLOADING, DownloadStatus.QUEUED -> active++
                DownloadStatus.COMPLETED -> completed++
                DownloadStatus.CANCELLED -> cancelled++
                else -> failed++
            }
        }
        HistoryCounts(downloads.size, active, completed, failed, cancelled)
    }

    val filteredDownloads = remember(downloads, selectedFilter) {
        when (selectedFilter) {
            HistoryFilter.ALL -> downloads
            HistoryFilter.ACTIVE -> downloads.filter { DownloadStatus.isActiveOrQueued(it.status) }
            HistoryFilter.COMPLETED -> downloads.filter { it.status == DownloadStatus.COMPLETED }
            HistoryFilter.FAILED -> downloads.filter { it.status == DownloadStatus.FAILED }
            HistoryFilter.CANCELLED -> downloads.filter { it.status == DownloadStatus.CANCELLED }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            containerColor = NeoTheme.colors.surface,
            title = { Text("CLEAR HISTORY?", fontWeight = FontWeight.Black, color = NeoText) },
            text = {
                Text(
                    "Remove all completed, failed, and cancelled download records? Downloaded files on disk will not be deleted.",
                    color = NeoTextSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showClearConfirm = false
                    onClearAll()
                }) {
                    Text("CLEAR", fontWeight = FontWeight.Black, color = NeoText)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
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
        // Title Bar & Stats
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
                    "HISTORY",
                    style = MaterialTheme.typography.displayMedium.copy(
                        fontWeight = FontWeight.Black,
                        color = NeoText
                    )
                )

                if (downloads.isNotEmpty()) {
                    IconButton(onClick = { showClearConfirm = true }) {
                        Icon(Icons.Default.Delete, contentDescription = "Clear History", tint = NeoText)
                    }
                }
            }

            Text(
                "${counts.total} total • ${counts.active} active • ${counts.completed} done • ${counts.failed} failed • ${counts.cancelled} cancelled",
                style = MaterialTheme.typography.labelMedium,
                color = NeoTextSecondary,
                fontWeight = FontWeight.Bold
            )
        }

        // Filter Chips
        val filterEntries = remember { HistoryFilter.entries }
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(filterEntries, key = { it.name }) { filter ->
                val count = when (filter) {
                    HistoryFilter.ALL -> counts.total
                    HistoryFilter.ACTIVE -> counts.active
                    HistoryFilter.COMPLETED -> counts.completed
                    HistoryFilter.FAILED -> counts.failed
                    HistoryFilter.CANCELLED -> counts.cancelled
                }

                val isSelected = selectedFilter == filter
                val bgColor = if (isSelected) NeoYellow else NeoTheme.colors.surface

                Box(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .neoBrutalist(
                            backgroundColor = bgColor,
                            borderWidth = 2.dp,
                            shadowOffset = if (isSelected) 0.dp else 4.dp
                        )
                        .selectable(
                            selected = isSelected,
                            role = Role.RadioButton,
                            onClick = { selectedFilter = filter }
                        )
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "${filter.name} • $count",
                        fontWeight = if (isSelected) FontWeight.Black else FontWeight.Bold,
                        fontSize = 12.sp,
                        color = if (isSelected) NeoOnAccent else NeoText
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        Crossfade(targetState = filteredDownloads.isEmpty(), animationSpec = tween(200), label = "HistoryEmptyState") { isEmpty ->
            if (isEmpty) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        Icons.Default.History,
                        contentDescription = null,
                        modifier = Modifier.size(80.dp),
                        tint = NeoTextSecondary
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text("NO DOWNLOADS YET", fontWeight = FontWeight.Black, color = NeoTextSecondary)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        "Paste a URL on the Home tab to start",
                        style = MaterialTheme.typography.bodyMedium,
                        color = NeoTextSecondary
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    items(filteredDownloads, key = { it.id }) { item ->
                        Box(modifier = Modifier.animateItem()) {
                            NeoHistoryCard(
                                item = item,
                                onRetry = onRetry,
                                onRemove = onRemove,
                                onCancel = onCancel,
                                showRemoveButton = true,
                                trackedCreatorKeys = trackedCreatorKeys,
                                onTrackCreatorUrl = onTrackCreatorUrl
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun NeoHistoryCard(
    item: DownloadHistoryEntity,
    onRetry: (String) -> Unit,
    onRemove: (String) -> Unit,
    onCancel: (String) -> Unit = {},
    showRemoveButton: Boolean = false,
    trackedCreatorKeys: Set<String> = emptySet(),
    onTrackCreatorUrl: ((String) -> Unit)? = null
) {
    val context = LocalContext.current

    val (targetColor, statusText) = when (item.status) {
        DownloadStatus.QUEUED -> NeoBlue to "QUEUED"
        DownloadStatus.DOWNLOADING -> NeoYellow to "DOWNLOADING..."
        DownloadStatus.COMPLETED -> NeoGreen to "COMPLETED"
        DownloadStatus.CANCELLED -> NeoOrange to "CANCELLED"
        else -> NeoPink to "FAILED"
    }

    val statusColor by animateColorAsState(
        targetValue = targetColor,
        animationSpec = tween(300),
        label = "StatusColor"
    )

    val host = remember(item.url) {
        try {
            Uri.parse(item.url).host?.removePrefix("www.") ?: "URL"
        } catch (_: Exception) {
            "URL"
        }
    }

    val locale = Locale.getDefault()
    val dateString = remember(item.timestamp, locale) {
        DateTimeFormatter.ofPattern(HISTORY_DATE_PATTERN, locale).format(
            Instant.ofEpochMilli(item.timestamp).atZone(ZoneId.systemDefault())
        )
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                if (!OriginAndUrlValidator.isValidHttpOrHttpsUrl(item.url)) {
                    Toast.makeText(context, context.getString(com.renx86.gdlapp.R.string.error_cannot_open_url), Toast.LENGTH_SHORT).show()
                    return@clickable
                }
                try {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(item.url))
                    context.startActivity(intent)
                } catch (e: Exception) {
                    Log.w("HistoryScreen", "Failed to launch URL: ${item.url}", e)
                    Toast.makeText(context, context.getString(com.renx86.gdlapp.R.string.error_cannot_open_url), Toast.LENGTH_SHORT).show()
                }
            }
            .neoBrutalist(backgroundColor = NeoTheme.colors.surface, shadowOffset = 6.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            // Accent Strip
            Box(
                modifier = Modifier
                    .width(8.dp)
                    .fillMaxHeight()
                    .background(statusColor)
                    .border(1.dp, NeoBorder)
            )

            Row(
                modifier = Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = host,
                        fontWeight = FontWeight.Black,
                        fontSize = 16.sp,
                        color = NeoText
                    )
                    Text(
                        text = item.url,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = NeoTextSecondary
                    )
                    Text(
                        text = dateString,
                        style = MaterialTheme.typography.labelSmall,
                        color = NeoTextSecondary
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    // Progress bar / high-contrast status badge pill
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (item.status == DownloadStatus.DOWNLOADING) {
                            AnimatedProgressIndicator(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(12.dp)
                                    .border(2.dp, NeoBorder)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Box(
                            modifier = Modifier
                                .background(statusColor)
                                .border(1.5.dp, NeoBorder)
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = statusText,
                                fontWeight = FontWeight.Black,
                                fontSize = 11.sp,
                                color = NeoOnAccent
                            )
                        }

                        if (onTrackCreatorUrl != null && item.status == DownloadStatus.COMPLETED) {
                            val resolvedCreator = remember(item.url) {
                                CreatorUrlResolver.resolveKnownCreatorFromUrl(item.url)
                            }
                            if (resolvedCreator != null) {
                                val creatorKey = "${resolvedCreator.platform.lowercase()}:${resolvedCreator.username.lowercase()}"
                                val alreadyTracked = creatorKey in trackedCreatorKeys
                                Spacer(modifier = Modifier.width(8.dp))
                                Box(
                                    modifier = Modifier
                                        .background(if (alreadyTracked) NeoTheme.colors.surface else NeoBlue)
                                        .border(1.5.dp, NeoBorder)
                                        .then(
                                            if (!alreadyTracked) {
                                                Modifier.clickable(role = Role.Button) {
                                                    onTrackCreatorUrl(item.url)
                                                }
                                            } else Modifier
                                        )
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        text = if (alreadyTracked) "TRACKING" else "+ TRACK",
                                        fontWeight = FontWeight.Black,
                                        fontSize = 10.sp,
                                        color = if (alreadyTracked) NeoTextSecondary else NeoOnAccent
                                    )
                                }
                            }
                        }
                    }

                    if (!item.errorMessage.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = item.errorMessage,
                            color = NeoText,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.width(12.dp))

                // Action Buttons (48dp accessible touch targets)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (DownloadStatus.isActiveOrQueued(item.status)) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .neoBrutalist(backgroundColor = NeoPink, borderWidth = 2.dp, shadowOffset = 2.dp)
                                .clickable(role = Role.Button) { onCancel(item.id) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Cancel Download",
                                tint = NeoOnAccent
                            )
                        }
                    } else if (DownloadStatus.isTerminal(item.status)) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .neoBrutalist(backgroundColor = NeoYellow, borderWidth = 2.dp, shadowOffset = 2.dp)
                                .clickable(role = Role.Button) { onRetry(item.id) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Download Again",
                                tint = NeoOnAccent
                            )
                        }
                    }

                    if (showRemoveButton) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .neoBrutalist(backgroundColor = NeoTheme.colors.surface, borderWidth = 2.dp, shadowOffset = 2.dp)
                                .clickable(role = Role.Button) { onRemove(item.id) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Remove Record",
                                tint = NeoText
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AnimatedProgressIndicator(modifier: Modifier = Modifier) {
    val infiniteTransition = rememberInfiniteTransition(label = "infinite")
    val alphaState = infiniteTransition.animateFloat(
        initialValue = 0.6f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(800), RepeatMode.Reverse),
        label = "alpha"
    )
    LinearProgressIndicator(
        modifier = modifier.graphicsLayer { alpha = alphaState.value },
        color = NeoYellow,
        trackColor = NeoTheme.colors.surface
    )
}
