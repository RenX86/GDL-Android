package com.renx86.gdlapp.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.SubcomposeAsyncImage
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.renx86.gdlapp.data.CreatorTrackingRepository
import com.renx86.gdlapp.data.db.DiscoveredPostEntity
import com.renx86.gdlapp.data.db.DiscoveredPostStatus
import com.renx86.gdlapp.ui.theme.*
import com.renx86.gdlapp.util.SupportedPlatform
import com.renx86.gdlapp.viewmodel.CreatorFeedViewModel
import java.util.Locale

private enum class FeedFilter { NEW, ALL_RECENT, DOWNLOADED }

@Composable
fun CreatorFeedScreen(
    onNavigateBack: () -> Unit,
    onLoginToSite: (String) -> Unit,
    viewModel: CreatorFeedViewModel = hiltViewModel()
) {
    val creator by viewModel.creator.collectAsStateWithLifecycle()
    val posts by viewModel.posts.collectAsStateWithLifecycle()
    val checkState by viewModel.checkState.collectAsStateWithLifecycle()
    val selectedIds by viewModel.selectedPostIds.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val isChecking = viewModel.creatorId in checkState.checkingCreatorIds
    var selectedFilter by remember { mutableStateOf(FeedFilter.NEW) }
    var menuExpanded by remember { mutableStateOf(false) }
    var showRemoveConfirm by remember { mutableStateOf(false) }
    var previewPost by remember { mutableStateOf<DiscoveredPostEntity?>(null) }

    val newPosts = remember(posts) { posts.filter { it.status == DiscoveredPostStatus.NEW } }
    val downloadedPosts = remember(posts) { posts.filter { it.status == DiscoveredPostStatus.DOWNLOADED } }
    val visiblePosts = remember(posts, selectedFilter) {
        when (selectedFilter) {
            FeedFilter.NEW -> posts.filter { it.status == DiscoveredPostStatus.NEW }
            FeedFilter.ALL_RECENT -> posts
            FeedFilter.DOWNLOADED -> posts.filter { it.status == DiscoveredPostStatus.DOWNLOADED }
        }
    }

    // Auto-switch to ALL_RECENT if there are no NEW posts yet but we have fetched posts
    var initialAutoSwitched by remember { mutableStateOf(false) }
    LaunchedEffect(posts) {
        if (!initialAutoSwitched && posts.isNotEmpty()) {
            initialAutoSwitched = true
            if (newPosts.isEmpty()) selectedFilter = FeedFilter.ALL_RECENT
        }
    }

    if (showRemoveConfirm && creator != null) {
        AlertDialog(
            onDismissRequest = { showRemoveConfirm = false },
            containerColor = NeoTheme.colors.surface,
            title = { Text("REMOVE TRACKER?", fontWeight = FontWeight.Black, color = NeoText) },
            text = {
                Text(
                    "Stop tracking @${creator!!.username} and clear their discovered posts?",
                    color = NeoTextSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showRemoveConfirm = false
                    viewModel.removeCreator(onRemoved = onNavigateBack)
                }) {
                    Text("REMOVE", fontWeight = FontWeight.Black, color = NeoText)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRemoveConfirm = false }) {
                    Text("CANCEL", fontWeight = FontWeight.Bold, color = NeoTextSecondary)
                }
            }
        )
    }

    previewPost?.let { post ->
        PostPreviewSheet(
            post = post,
            platform = creator?.platform.orEmpty(),
            onDismiss = { previewPost = null },
            onDownload = {
                previewPost = null
                viewModel.downloadSingle(post.id) { count ->
                    if (count > 0) {
                        Toast.makeText(context, "Queued post for download", Toast.LENGTH_SHORT).show()
                    }
                }
            },
            onSkip = {
                previewPost = null
                viewModel.dismissSingle(post.id)
            },
            onOpenInBrowser = {
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(post.postUrl)))
                } catch (_: Exception) {
                    Toast.makeText(context, "Could not open browser", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = NeoBackground,
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(NeoTheme.colors.surface)
                    .statusBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onNavigateBack, modifier = Modifier.size(48.dp)) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = NeoText
                        )
                    }

                    val currentCreator = creator
                    if (currentCreator != null) {
                        Box(
                            modifier = Modifier
                                .background(platformBadgeColor(currentCreator.platform))
                                .border(2.dp, NeoBorder)
                                .padding(horizontal = 6.dp, vertical = 3.dp)
                        ) {
                            Text(
                                SupportedPlatform.shortBadgeFor(currentCreator.platform),
                                fontWeight = FontWeight.Black,
                                fontSize = 11.sp,
                                color = NeoOnAccent
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "@${currentCreator.username}",
                                fontWeight = FontWeight.Black,
                                fontSize = 17.sp,
                                color = NeoText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "${newPosts.size} new • Checked ${formatRelativeTime(currentCreator.lastCheckedAt)}",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = NeoTextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    } else {
                        Spacer(modifier = Modifier.weight(1f))
                    }

                    IconButton(
                        onClick = {
                            if (isChecking) viewModel.cancelCheck() else viewModel.refresh(fullScan = false)
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        if (isChecking) {
                            Icon(Icons.Default.Stop, contentDescription = "Stop check", tint = NeoText)
                        } else {
                            Icon(Icons.Default.Refresh, contentDescription = "Check for new posts", tint = NeoText)
                        }
                    }

                    Box {
                        IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Default.MoreVert, contentDescription = "More options", tint = NeoText)
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                            containerColor = NeoTheme.colors.surface
                        ) {
                            DropdownMenuItem(
                                text = { Text("Scan Full Top 20", fontWeight = FontWeight.Bold, color = NeoText) },
                                leadingIcon = { Icon(Icons.Default.Refresh, null, tint = NeoText) },
                                onClick = {
                                    menuExpanded = false
                                    viewModel.refresh(fullScan = true)
                                }
                            )
                            if (newPosts.isNotEmpty()) {
                                DropdownMenuItem(
                                    text = { Text("Mark All Seen", fontWeight = FontWeight.Bold, color = NeoText) },
                                    leadingIcon = { Icon(Icons.Default.DoneAll, null, tint = NeoText) },
                                    onClick = {
                                        menuExpanded = false
                                        viewModel.markAllSeen()
                                    }
                                )
                            }
                            creator?.let { c ->
                                DropdownMenuItem(
                                    text = { Text("Open Profile", fontWeight = FontWeight.Bold, color = NeoText) },
                                    leadingIcon = { Icon(Icons.Default.OpenInBrowser, null, tint = NeoText) },
                                    onClick = {
                                        menuExpanded = false
                                        try {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(c.profileUrl)))
                                        } catch (_: Exception) {
                                            Toast.makeText(context, "Could not open browser", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Site Cookies / Login", fontWeight = FontWeight.Bold, color = NeoText) },
                                    leadingIcon = { Icon(Icons.Default.VpnKey, null, tint = NeoText) },
                                    onClick = {
                                        menuExpanded = false
                                        val loginUrl = SupportedPlatform.loginUrlFor(c.platform) ?: c.profileUrl
                                        onLoginToSite(loginUrl)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Remove Tracker", fontWeight = FontWeight.Black, color = NeoText) },
                                    leadingIcon = { Icon(Icons.Default.Delete, null, tint = NeoText) },
                                    onClick = {
                                        menuExpanded = false
                                        showRemoveConfirm = true
                                    }
                                )
                            }
                        }
                    }
                }

                if (isChecking) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(4.dp),
                        color = NeoYellow,
                        trackColor = NeoBackground
                    )
                }
                HorizontalDivider(thickness = 3.dp, color = NeoBorder)
            }
        },
        bottomBar = {
            AnimatedVisibility(
                visible = selectedIds.isNotEmpty(),
                enter = slideInVertically { it },
                exit = slideOutVertically { it }
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(NeoTheme.colors.surface)
                ) {
                    HorizontalDivider(thickness = 3.dp, color = NeoBorder)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "${selectedIds.size} SELECTED",
                                fontWeight = FontWeight.Black,
                                fontSize = 13.sp,
                                color = NeoText
                            )
                            Text(
                                "Clear",
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                                color = NeoTextSecondary,
                                modifier = Modifier.clickable { viewModel.clearSelection() }
                            )
                        }

                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .neoBrutalist(
                                    backgroundColor = NeoTheme.colors.surface,
                                    borderWidth = 2.dp,
                                    shadowOffset = 3.dp
                                )
                                .clickable(role = Role.Button) { viewModel.dismissSelected() }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("SKIP", fontWeight = FontWeight.Black, fontSize = 12.sp, color = NeoText)
                        }

                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .neoBrutalist(
                                    backgroundColor = NeoGreen,
                                    borderWidth = 2.dp,
                                    shadowOffset = 4.dp
                                )
                                .clickable(role = Role.Button) {
                                    viewModel.downloadSelected { count ->
                                        if (count > 0) {
                                            Toast.makeText(
                                                context,
                                                "Queued $count post${if (count == 1) "" else "s"} for download",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    }
                                }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    Icons.Default.Download,
                                    contentDescription = null,
                                    tint = NeoOnAccent,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    "DOWNLOAD (${selectedIds.size})",
                                    fontWeight = FontWeight.Black,
                                    fontSize = 12.sp,
                                    color = NeoOnAccent
                                )
                            }
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Error banner if last check failed
            val lastError = creator?.lastError
            if (!lastError.isNullOrBlank()) {
                val isAuth = CreatorTrackingRepository.isAuthError(lastError)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                        .neoBrutalist(backgroundColor = NeoPink, borderWidth = 2.dp, shadowOffset = 4.dp)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (isAuth) "Session expired or login required to check this creator." else lastError,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        color = NeoOnAccent,
                        modifier = Modifier.weight(1f)
                    )
                    if (isAuth && creator != null) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .background(NeoYellow)
                                .border(1.5.dp, NeoBorder)
                                .clickable(role = Role.Button) {
                                    val url = SupportedPlatform.loginUrlFor(creator!!.platform)
                                        ?: creator!!.profileUrl
                                    onLoginToSite(url)
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text("LOGIN", fontWeight = FontWeight.Black, fontSize = 11.sp, color = NeoOnAccent)
                        }
                    }
                }
            }

            // Filter tabs row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    Triple(FeedFilter.NEW, "NEW (${newPosts.size})", NeoYellow),
                    Triple(FeedFilter.ALL_RECENT, "ALL (${posts.size})", NeoYellow),
                    Triple(FeedFilter.DOWNLOADED, "SAVED (${downloadedPosts.size})", NeoGreen)
                ).forEach { (filter, label, activeColor) ->
                    val selected = selectedFilter == filter
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 38.dp)
                            .neoBrutalist(
                                backgroundColor = if (selected) activeColor else NeoTheme.colors.surface,
                                borderWidth = 2.dp,
                                shadowOffset = if (selected) 3.dp else 1.dp
                            )
                            .selectable(selected = selected, role = Role.Tab) { selectedFilter = filter }
                            .padding(vertical = 7.dp),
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

            // Quick select / mark seen toolbar
            if (newPosts.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (selectedIds.size == newPosts.size) "CLEAR SELECTION" else "SELECT ALL NEW",
                        fontWeight = FontWeight.Black,
                        fontSize = 11.sp,
                        color = NeoText,
                        modifier = Modifier
                            .clickable {
                                if (selectedIds.size == newPosts.size) viewModel.clearSelection()
                                else viewModel.selectAllNew()
                            }
                            .padding(vertical = 6.dp)
                    )
                    Text(
                        "MARK ALL SEEN",
                        fontWeight = FontWeight.Black,
                        fontSize = 11.sp,
                        color = NeoTextSecondary,
                        modifier = Modifier
                            .clickable { viewModel.markAllSeen() }
                            .padding(vertical = 6.dp)
                    )
                }
            }

            if (visiblePosts.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .fillMaxWidth()
                            .neoBrutalist(
                                backgroundColor = NeoTheme.colors.surface,
                                shadowOffset = 6.dp
                            )
                            .padding(24.dp)
                    ) {
                        Text(
                            text = when {
                                isChecking -> "SCANNING FEED..."
                                posts.isEmpty() -> "NO POSTS FETCHED YET"
                                selectedFilter == FeedFilter.NEW -> "ALL CAUGHT UP!"
                                else -> "NOTHING HERE YET"
                            },
                            fontWeight = FontWeight.Black,
                            fontSize = 16.sp,
                            color = NeoText
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = when {
                                isChecking -> "Fetching recent posts without downloading media..."
                                posts.isEmpty() -> "Tap Check Now to scan this creator's latest posts."
                                selectedFilter == FeedFilter.NEW -> "No unseen posts since the last check."
                                else -> "Downloaded posts from this creator will appear here."
                            },
                            fontSize = 13.sp,
                            color = NeoTextSecondary
                        )
                        if (!isChecking) {
                            Spacer(modifier = Modifier.height(16.dp))
                            NeoButton(
                                text = if (posts.isEmpty()) "CHECK NOW" else "CHECK FOR NEW POSTS",
                                color = NeoYellow,
                                onClick = { viewModel.refresh(fullScan = posts.isEmpty()) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 156.dp),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 8.dp,
                        bottom = if (selectedIds.isNotEmpty()) 24.dp else 32.dp
                    ),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(visiblePosts, key = { it.id }) { post ->
                        DiscoveredPostCard(
                            post = post,
                            platform = creator?.platform.orEmpty(),
                            isSelected = post.id in selectedIds,
                            onToggleSelect = { viewModel.toggleSelection(post.id) },
                            onPreview = { previewPost = post }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DiscoveredPostCard(
    post: DiscoveredPostEntity,
    platform: String,
    isSelected: Boolean,
    onToggleSelect: () -> Unit,
    onPreview: () -> Unit
) {
    val context = LocalContext.current
    val isSaved = post.status == DiscoveredPostStatus.DOWNLOADED
    val isVideo = post.contentType.equals("Reel", true) ||
        post.contentType.equals("Video", true) ||
        post.contentType.equals("Short", true)
    val typeBg = when (post.contentType.lowercase(Locale.US)) {
        "reel" -> NeoPink
        "video", "short" -> NeoBlue
        "story", "highlight" -> NeoPurple
        else -> NeoYellow
    }

    val cardBg = if (isSelected) NeoYellow else NeoTheme.colors.surface
    val fg = if (isSelected) NeoOnAccent else NeoText
    val subFg = if (isSelected) NeoOnAccent.copy(alpha = 0.78f) else NeoTextSecondary

    val imageRequest = remember(post.thumbnailUrl, platform) {
        post.thumbnailUrl?.let { url ->
            val headersBuilder = NetworkHeaders.Builder()
            if (platform.equals("pixiv", ignoreCase = true)) {
                headersBuilder["Referer"] = "https://www.pixiv.net/"
            }
            ImageRequest.Builder(context)
                .data(url)
                .httpHeaders(headersBuilder.build())
                .crossfade(true)
                .build()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .neoBrutalist(
                backgroundColor = cardBg,
                borderWidth = if (isSelected) 3.dp else 2.dp,
                shadowOffset = if (isSelected) 6.dp else 4.dp
            )
            .combinedClickable(
                onClick = onToggleSelect,
                onLongClick = onPreview
            )
    ) {
        // Thumbnail box (square 1:1)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .background(NeoBackground)
        ) {
            if (imageRequest != null) {
                SubcomposeAsyncImage(
                    model = imageRequest,
                    contentDescription = post.caption.ifBlank { "${post.contentType} ${post.shortId}" },
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                    loading = { ThumbnailFallback(isVideo = isVideo, label = post.contentType) },
                    error = { ThumbnailFallback(isVideo = isVideo, label = post.contentType) }
                )
            } else {
                ThumbnailFallback(isVideo = isVideo, label = post.contentType)
            }

            // Top-left checkbox or SAVED badge
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
            ) {
                if (isSelected) {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .background(NeoYellow)
                            .border(2.dp, NeoBorder),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.Check,
                            contentDescription = "Selected",
                            tint = NeoOnAccent,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                } else if (isSaved) {
                    Box(
                        modifier = Modifier
                            .background(NeoGreen)
                            .border(1.5.dp, NeoBorder)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text("SAVED", fontWeight = FontWeight.Black, fontSize = 9.sp, color = NeoOnAccent)
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .background(NeoTheme.colors.surface.copy(alpha = 0.9f))
                            .border(2.dp, NeoBorder)
                    )
                }
            }

            // Top-right type + media count badges
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (post.mediaCount > 1) {
                    Box(
                        modifier = Modifier
                            .background(NeoTheme.colors.surface)
                            .border(1.5.dp, NeoBorder)
                            .padding(horizontal = 5.dp, vertical = 2.dp)
                    ) {
                        Text("${post.mediaCount}x", fontWeight = FontWeight.Black, fontSize = 9.sp, color = NeoText)
                    }
                }
                Box(
                    modifier = Modifier
                        .background(typeBg)
                        .border(1.5.dp, NeoBorder)
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                ) {
                    Text(
                        post.contentType.uppercase(Locale.US),
                        fontWeight = FontWeight.Black,
                        fontSize = 9.sp,
                        color = NeoOnAccent
                    )
                }
            }

            // Bottom-left PINNED tag if pinned
            if (post.isPinned) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp)
                        .background(NeoTheme.colors.surface)
                        .border(1.5.dp, NeoBorder)
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                ) {
                    Text("PINNED", fontWeight = FontWeight.Black, fontSize = 8.sp, color = NeoText)
                }
            }

            // Bottom-right quick preview icon
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .size(28.dp)
                    .background(NeoTheme.colors.surface.copy(alpha = 0.92f))
                    .border(1.5.dp, NeoBorder)
                    .clickable(role = Role.Button, onClick = onPreview),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.Visibility,
                    contentDescription = "Preview post",
                    tint = NeoText,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        HorizontalDivider(thickness = 2.dp, color = NeoBorder)

        // Card footer metadata
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 7.dp)
        ) {
            val dateText = if (post.postDate > 0L) formatRelativeTime(post.postDate) else "Recent"
            Text(
                "$dateText • ${post.shortId}",
                fontWeight = FontWeight.Black,
                fontSize = 10.sp,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (post.caption.isNotBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    post.caption,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = subFg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ThumbnailFallback(isVideo: Boolean, label: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(NeoBackground),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                if (isVideo) Icons.Default.PlayCircle else Icons.Default.Image,
                contentDescription = null,
                tint = NeoTextSecondary,
                modifier = Modifier.size(34.dp)
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                label.uppercase(Locale.US),
                fontWeight = FontWeight.Black,
                fontSize = 10.sp,
                color = NeoTextSecondary
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PostPreviewSheet(
    post: DiscoveredPostEntity,
    platform: String,
    onDismiss: () -> Unit,
    onDownload: () -> Unit,
    onSkip: () -> Unit,
    onOpenInBrowser: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    val isVideo = post.contentType.equals("Reel", true) || post.contentType.equals("Video", true)

    val imageRequest = remember(post.thumbnailUrl, platform) {
        post.thumbnailUrl?.let { url ->
            val headersBuilder = NetworkHeaders.Builder()
            if (platform.equals("pixiv", ignoreCase = true)) {
                headersBuilder["Referer"] = "https://www.pixiv.net/"
            }
            ImageRequest.Builder(context)
                .data(url)
                .httpHeaders(headersBuilder.build())
                .crossfade(true)
                .build()
        }
    }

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
                .padding(20.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .background(NeoYellow)
                            .border(2.dp, NeoBorder)
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            post.contentType.uppercase(Locale.US),
                            fontWeight = FontWeight.Black,
                            fontSize = 11.sp,
                            color = NeoOnAccent
                        )
                    }
                    if (post.mediaCount > 1) {
                        Text(
                            "${post.mediaCount} items",
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            color = NeoTextSecondary
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = NeoText)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 260.dp)
                    .aspectRatio(1.4f)
                    .border(3.dp, NeoBorder)
                    .background(NeoBackground)
            ) {
                if (imageRequest != null) {
                    SubcomposeAsyncImage(
                        model = imageRequest,
                        contentDescription = post.caption,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                        loading = { ThumbnailFallback(isVideo = isVideo, label = post.contentType) },
                        error = { ThumbnailFallback(isVideo = isVideo, label = post.contentType) }
                    )
                } else {
                    ThumbnailFallback(isVideo = isVideo, label = post.contentType)
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Text(
                "${if (post.postDate > 0L) formatRelativeTime(post.postDate) else "Recent"} • ID: ${post.shortId}",
                fontWeight = FontWeight.Black,
                fontSize = 12.sp,
                color = NeoText
            )
            if (post.caption.isNotBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    post.caption,
                    fontSize = 13.sp,
                    color = NeoTextSecondary,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                NeoButton(
                    text = "OPEN",
                    color = NeoTheme.colors.surface,
                    onClick = onOpenInBrowser,
                    modifier = Modifier.weight(1f)
                )
                if (post.status == DiscoveredPostStatus.NEW) {
                    NeoButton(
                        text = "SKIP",
                        color = NeoTheme.colors.surface,
                        onClick = onSkip,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            NeoButton(
                text = if (post.status == DiscoveredPostStatus.DOWNLOADED) "DOWNLOAD AGAIN" else "DOWNLOAD THIS POST",
                color = NeoGreen,
                onClick = onDownload,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
