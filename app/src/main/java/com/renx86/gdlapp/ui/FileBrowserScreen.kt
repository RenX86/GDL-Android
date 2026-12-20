package com.renx86.gdlapp.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CropSquare
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.renx86.gdlapp.data.DownloadPreferences
import com.renx86.gdlapp.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

enum class ViewStyle {
    LIST,
    GRID,
    SINGLE
}

@Immutable
data class FileNode(
    val name: String,
    val isDirectory: Boolean,
    val uri: Uri,
    val lastModified: Long,
    val sizeBytes: Long,
    val documentId: String? = null,
    val javaPath: String? = null
) {
    val extension: String get() = name.substringAfterLast('.', "").lowercase()
}

@Immutable
private data class DirEntry(
    val name: String,
    val documentId: String? = null,
    val javaPath: String? = null
)

private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp")
private val VIDEO_EXTENSIONS = setOf("mp4", "webm", "mkv", "mov", "avi", "3gp", "flv", "m4v")
private val SUPPORTED_MEDIA_EXTENSIONS = IMAGE_EXTENSIONS + VIDEO_EXTENSIONS

@Composable
fun FileBrowserScreen(
    downloadPrefs: DownloadPreferences,
    completedDownloadCount: Int = 0,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val pathString by downloadPrefs.downloadPathFlow.collectAsStateWithLifecycle()
    val isSaf = pathString.startsWith("content://")
    val treeUri = remember(pathString) { if (isSaf) Uri.parse(pathString) else null }

    var dirStack by remember(pathString) {
        val root = if (isSaf && treeUri != null) {
            val rootDocId = try {
                DocumentsContract.getTreeDocumentId(treeUri)
            } catch (_: Exception) {
                null
            }
            DirEntry(name = "Downloads", documentId = rootDocId)
        } else {
            DirEntry(name = File(pathString).name.ifBlank { "Downloads" }, javaPath = pathString)
        }
        mutableStateOf(listOf(root))
    }

    var showGallery by remember { mutableStateOf(true) }
    var viewStyle by remember { mutableStateOf(ViewStyle.GRID) }
    var refreshTrigger by remember { mutableIntStateOf(0) }

    // Navigate up on system Back when inside a nested subfolder
    BackHandler(enabled = !showGallery && dirStack.size > 1) {
        dirStack = dirStack.dropLast(1)
    }

    fun toggleViewStyle() {
        viewStyle = when (viewStyle) {
            ViewStyle.LIST -> ViewStyle.GRID
            ViewStyle.GRID -> ViewStyle.SINGLE
            ViewStyle.SINGLE -> ViewStyle.LIST
        }
    }

    val currentDir = dirStack.last()
    var files by remember { mutableStateOf<List<FileNode>>(emptyList()) }
    var isLoadingFolder by remember { mutableStateOf(false) }

    // Load current folder completely off Dispatchers.Main using single-cursor SAF projection
    LaunchedEffect(pathString, currentDir, completedDownloadCount, refreshTrigger) {
        isLoadingFolder = true
        files = withContext(Dispatchers.IO) {
            if (isSaf && treeUri != null && currentDir.documentId != null) {
                querySafChildren(context, treeUri, currentDir.documentId)
                    .filter { !it.name.startsWith(".") }
                    .sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
            } else if (!isSaf && currentDir.javaPath != null) {
                val dir = File(currentDir.javaPath).apply { if (!exists()) mkdirs() }
                dir.listFiles()
                    ?.filter { !it.name.startsWith(".") }
                    ?.map {
                        FileNode(
                            name = it.name,
                            isDirectory = it.isDirectory,
                            uri = Uri.fromFile(it),
                            lastModified = it.lastModified(),
                            sizeBytes = if (it.isDirectory) 0L else it.length(),
                            javaPath = it.absolutePath
                        )
                    }
                    ?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
                    ?: emptyList()
            } else emptyList()
        }
        isLoadingFolder = false
    }

    // Gallery view: ALL media recursively from root (loaded asynchronously on IO dispatcher)
    var allImages by remember { mutableStateOf<List<FileNode>>(emptyList()) }
    var isLoadingGallery by remember { mutableStateOf(true) }

    LaunchedEffect(pathString, completedDownloadCount, refreshTrigger) {
        isLoadingGallery = true
        allImages = withContext(Dispatchers.IO) {
            val result = mutableListOf<FileNode>()
            if (isSaf && treeUri != null) {
                try {
                    val rootId = DocumentsContract.getTreeDocumentId(treeUri)
                    val queue = ArrayDeque<String>()
                    queue.add(rootId)
                    while (queue.isNotEmpty()) {
                        val parentId = queue.removeFirst()
                        for (child in querySafChildren(context, treeUri, parentId)) {
                            if (child.name.startsWith(".")) continue
                            if (child.isDirectory && child.documentId != null) {
                                queue.add(child.documentId)
                            } else if (!child.isDirectory && child.extension in SUPPORTED_MEDIA_EXTENSIONS) {
                                result.add(child)
                            }
                        }
                    }
                } catch (_: Exception) {
                }
            } else {
                try {
                    val rootDir = File(pathString)
                    if (rootDir.exists()) {
                        rootDir.walkTopDown()
                            .onEnter { it == rootDir || !it.name.startsWith(".") }
                            .filter { it.isFile && !it.name.startsWith(".") && it.extension.lowercase() in SUPPORTED_MEDIA_EXTENSIONS }
                            .forEach {
                                result.add(
                                    FileNode(
                                        name = it.name,
                                        isDirectory = false,
                                        uri = Uri.fromFile(it),
                                        lastModified = it.lastModified(),
                                        sizeBytes = it.length(),
                                        javaPath = it.absolutePath
                                    )
                                )
                            }
                    }
                } catch (_: Exception) {
                }
            }
            result.sortedByDescending { it.lastModified }
        }
        isLoadingGallery = false
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(NeoBackground)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        // Title & Refresh
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "FILES",
                style = MaterialTheme.typography.displayMedium.copy(
                    fontWeight = FontWeight.Black,
                    color = NeoText
                )
            )
            IconButton(onClick = { refreshTrigger++ }) {
                Icon(Icons.Default.Refresh, contentDescription = "Refresh files", tint = NeoText)
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // ---- GALLERY / FOLDERS Toggle ----
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            NeoTabButton(
                text = "GALLERY",
                isSelected = showGallery,
                onClick = { showGallery = true },
                modifier = Modifier.weight(1f)
            )
            NeoTabButton(
                text = "FOLDERS",
                isSelected = !showGallery,
                onClick = { showGallery = false },
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        Crossfade(targetState = showGallery, animationSpec = tween(200), label = "GalleryFolderToggle") { isGallery ->
            if (isGallery) {
                if (isLoadingGallery) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("LOADING GALLERY...", fontWeight = FontWeight.Black, color = NeoTextSecondary)
                    }
                } else {
                    GalleryView(
                        images = allImages,
                        context = context,
                        viewStyle = viewStyle,
                        onToggleView = ::toggleViewStyle
                    )
                }
            } else {
                FolderView(
                    files = files,
                    isLoading = isLoadingFolder,
                    isRoot = dirStack.size <= 1,
                    currentPathName = currentDir.name,
                    viewStyle = viewStyle,
                    onToggleView = ::toggleViewStyle,
                    onNavigate = { node ->
                        dirStack = dirStack + DirEntry(
                            name = node.name,
                            documentId = node.documentId,
                            javaPath = node.javaPath
                        )
                    },
                    onBack = {
                        if (dirStack.size > 1) dirStack = dirStack.dropLast(1)
                    },
                    context = context
                )
            }
        }
    }
}

private fun querySafChildren(context: Context, treeUri: Uri, parentDocId: String): List<FileNode> {
    val result = mutableListOf<FileNode>()
    val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
    val projection = arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE,
        DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        DocumentsContract.Document.COLUMN_SIZE
    )
    try {
        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                val docId = cursor.getString(0) ?: continue
                val name = cursor.getString(1) ?: "Unknown"
                val mime = cursor.getString(2)
                val lastMod = if (cursor.isNull(3)) 0L else cursor.getLong(3)
                val size = if (cursor.isNull(4)) 0L else cursor.getLong(4)
                val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                result.add(
                    FileNode(
                        name = name,
                        isDirectory = isDir,
                        uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId),
                        lastModified = lastMod,
                        sizeBytes = if (isDir) 0L else size,
                        documentId = docId
                    )
                )
            }
        }
    } catch (_: Exception) {
    }
    return result
}

@Composable
private fun NeoTabButton(
    text: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bgColor = if (isSelected) NeoYellow else NeoTheme.colors.surface

    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .neoBrutalist(
                backgroundColor = bgColor,
                borderWidth = 3.dp,
                shadowOffset = if (isSelected) 0.dp else 4.dp
            )
            .selectable(
                selected = isSelected,
                role = Role.Tab,
                onClick = onClick
            )
            .padding(vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            fontWeight = FontWeight.Black,
            fontSize = 16.sp,
            color = if (isSelected) NeoOnAccent else NeoText
        )
    }
}

@Composable
private fun GalleryView(
    images: List<FileNode>,
    context: Context,
    viewStyle: ViewStyle,
    onToggleView: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "ALL MEDIA (${images.size})",
                fontWeight = FontWeight.Bold,
                color = if (NeoTheme.colors.isMonochrome) NeoText else NeoPink,
                modifier = Modifier.weight(1f)
            )
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .neoBrutalist(backgroundColor = NeoYellow, borderWidth = 2.dp, shadowOffset = 2.dp)
                    .clickable(role = Role.Button) { onToggleView() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = when (viewStyle) {
                        ViewStyle.LIST -> Icons.Default.ViewList
                        ViewStyle.GRID -> Icons.Default.GridView
                        ViewStyle.SINGLE -> Icons.Default.CropSquare
                    },
                    contentDescription = "Toggle View Style",
                    tint = NeoOnAccent,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (images.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().weight(1f), contentAlignment = Alignment.Center) {
                Text(
                    "NO MEDIA YET",
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontWeight = FontWeight.Black,
                        color = NeoTextSecondary
                    )
                )
            }
            return@Column
        }

        when (viewStyle) {
            ViewStyle.GRID, ViewStyle.SINGLE -> {
                LazyVerticalGrid(
                    columns = if (viewStyle == ViewStyle.SINGLE) GridCells.Fixed(1) else GridCells.Adaptive(160.dp),
                    contentPadding = PaddingValues(bottom = 24.dp, start = 8.dp, end = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    items(images, key = { it.uri }) { file ->
                        val isVideo = file.extension in VIDEO_EXTENSIONS
                        Box(
                            modifier = Modifier
                                .then(
                                    if (viewStyle == ViewStyle.GRID) Modifier.aspectRatio(1f)
                                    else Modifier.fillMaxWidth().heightIn(min = 200.dp, max = 560.dp)
                                )
                                .animateItem()
                                .clickable { openFile(context, file) }
                                .neoBrutalist(backgroundColor = NeoTheme.colors.surface, borderWidth = 2.dp, shadowOffset = 3.dp)
                        ) {
                            AsyncImage(
                                model = file.uri,
                                contentDescription = file.name,
                                contentScale = if (viewStyle == ViewStyle.SINGLE) ContentScale.Fit else ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(
                                        if (viewStyle == ViewStyle.GRID) Modifier.fillMaxHeight()
                                        else Modifier.heightIn(min = 200.dp, max = 560.dp)
                                    )
                            )
                            if (isVideo) {
                                Box(modifier = Modifier.matchParentSize(), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Default.PlayCircle, contentDescription = "Video", tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(40.dp))
                                }
                            }
                        }
                    }
                }
            }
            ViewStyle.LIST -> {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 24.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    items(images, key = { it.uri }) { file ->
                        val isVideo = file.extension in VIDEO_EXTENSIONS
                        Box(
                            modifier = Modifier
                                .animateItem()
                                .padding(horizontal = 8.dp, vertical = 8.dp)
                                .fillMaxWidth()
                                .clickable { openFile(context, file) }
                                .neoBrutalist(backgroundColor = NeoTheme.colors.surface, shadowOffset = 4.dp)
                                .padding(16.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier.size(48.dp).background(NeoGreen).border(2.dp, NeoBorder),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        if (isVideo) Icons.Default.VideoFile else Icons.Default.Image,
                                        contentDescription = null,
                                        tint = NeoOnAccent,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(16.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(file.name, fontWeight = FontWeight.Black, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = NeoText)
                                    Text("${file.sizeBytes / 1024} KB", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = NeoTextSecondary)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FolderView(
    files: List<FileNode>,
    isLoading: Boolean,
    isRoot: Boolean,
    currentPathName: String,
    viewStyle: ViewStyle,
    onToggleView: () -> Unit,
    onNavigate: (FileNode) -> Unit,
    onBack: () -> Unit,
    context: Context
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "DOWNLOADS / ${if (isRoot) "" else currentPathName.uppercase()}",
                fontWeight = FontWeight.Bold,
                color = if (NeoTheme.colors.isMonochrome) NeoText else NeoPink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .neoBrutalist(backgroundColor = NeoYellow, borderWidth = 2.dp, shadowOffset = 2.dp)
                    .clickable(role = Role.Button) { onToggleView() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = when (viewStyle) {
                        ViewStyle.LIST -> Icons.Default.ViewList
                        ViewStyle.GRID -> Icons.Default.GridView
                        ViewStyle.SINGLE -> Icons.Default.CropSquare
                    },
                    contentDescription = "Toggle View Style",
                    tint = NeoOnAccent,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (!isRoot) {
            Box(
                modifier = Modifier
                    .padding(horizontal = 8.dp, vertical = 4.dp)
                    .heightIn(min = 48.dp)
                    .neoBrutalist(backgroundColor = NeoBlue, borderWidth = 2.dp, shadowOffset = 4.dp)
                    .clickable(role = Role.Button) { onBack() }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "← BACK",
                    fontWeight = FontWeight.Black,
                    color = NeoOnAccent
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("LOADING FOLDER...", fontWeight = FontWeight.Black, color = NeoTextSecondary)
            }
        } else if (files.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "FOLDER IS EMPTY",
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontWeight = FontWeight.Black,
                        color = NeoTextSecondary
                    )
                )
            }
        } else {
            when (viewStyle) {
                ViewStyle.GRID, ViewStyle.SINGLE -> {
                    LazyVerticalGrid(
                        columns = if (viewStyle == ViewStyle.SINGLE) GridCells.Fixed(1) else GridCells.Adaptive(110.dp),
                        contentPadding = PaddingValues(bottom = 24.dp, start = 8.dp, end = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(files, key = { it.uri }) { file ->
                            val isDir = file.isDirectory
                            val bgColor = if (isDir) NeoYellow else NeoTheme.colors.surface

                            Box(
                                modifier = Modifier
                                    .then(
                                        if (viewStyle == ViewStyle.GRID) Modifier.aspectRatio(1f)
                                        else if (isDir || file.extension !in SUPPORTED_MEDIA_EXTENSIONS) Modifier.fillMaxWidth().height(96.dp)
                                        else Modifier.fillMaxWidth().heightIn(min = 200.dp, max = 560.dp)
                                    )
                                    .animateItem()
                                    .clickable {
                                        if (isDir) onNavigate(file)
                                        else openFile(context, file)
                                    }
                                    .neoBrutalist(backgroundColor = bgColor, shadowOffset = 3.dp)
                            ) {
                                if (isDir) {
                                    Column(
                                        modifier = Modifier.fillMaxSize().padding(8.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center
                                    ) {
                                        Icon(Icons.Default.Folder, contentDescription = null, tint = NeoOnAccent, modifier = Modifier.size(48.dp))
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Text(
                                            text = file.name,
                                            fontWeight = FontWeight.Black,
                                            fontSize = 12.sp,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            color = NeoOnAccent,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                } else {
                                    val isMedia = file.extension in SUPPORTED_MEDIA_EXTENSIONS
                                    if (isMedia) {
                                        AsyncImage(
                                            model = file.uri,
                                            contentDescription = file.name,
                                            contentScale = if (viewStyle == ViewStyle.SINGLE) ContentScale.Fit else ContentScale.Crop,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .then(
                                                    if (viewStyle == ViewStyle.GRID) Modifier.fillMaxHeight()
                                                    else Modifier.heightIn(min = 200.dp, max = 560.dp)
                                                )
                                        )
                                        if (file.extension in VIDEO_EXTENSIONS) {
                                            Box(modifier = Modifier.matchParentSize(), contentAlignment = Alignment.Center) {
                                                Icon(Icons.Default.PlayCircle, contentDescription = null, tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(32.dp))
                                            }
                                        }
                                        Box(
                                            modifier = Modifier.matchParentSize().padding(4.dp),
                                            contentAlignment = Alignment.BottomCenter
                                        ) {
                                            Text(
                                                text = file.name,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 10.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                color = Color.White,
                                                modifier = Modifier.background(Color.Black.copy(alpha = 0.7f)).padding(horizontal = 4.dp, vertical = 2.dp)
                                            )
                                        }
                                    } else {
                                        Column(
                                            modifier = Modifier.fillMaxSize().padding(8.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.Center
                                        ) {
                                            Icon(Icons.Default.Description, contentDescription = null, tint = NeoText, modifier = Modifier.size(44.dp))
                                            Spacer(modifier = Modifier.height(8.dp))
                                            Text(
                                                text = file.name,
                                                fontWeight = FontWeight.Black,
                                                fontSize = 10.sp,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                color = NeoText,
                                                textAlign = TextAlign.Center
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                ViewStyle.LIST -> {
                    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                        items(files, key = { it.uri }) { file ->
                            val isDir = file.isDirectory
                            val bgColor = if (isDir) NeoYellow else NeoTheme.colors.surface
                            val fgColor = if (isDir) NeoOnAccent else NeoText

                            Box(
                                modifier = Modifier
                                    .animateItem()
                                    .padding(horizontal = 8.dp, vertical = 8.dp)
                                    .fillMaxWidth()
                                    .clickable {
                                        if (isDir) onNavigate(file)
                                        else openFile(context, file)
                                    }
                                    .neoBrutalist(backgroundColor = bgColor, shadowOffset = 4.dp)
                                    .padding(16.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .size(48.dp)
                                            .background(if (isDir) NeoBackground else NeoGreen)
                                            .border(2.dp, NeoBorder),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        val icon = when {
                                            isDir -> Icons.Default.Folder
                                            file.extension in VIDEO_EXTENSIONS -> Icons.Default.VideoFile
                                            file.extension in IMAGE_EXTENSIONS -> Icons.Default.Image
                                            else -> Icons.Default.Description
                                        }
                                        Icon(
                                            imageVector = icon,
                                            contentDescription = null,
                                            tint = if (isDir) NeoText else NeoOnAccent,
                                            modifier = Modifier.size(24.dp)
                                        )
                                    }

                                    Spacer(modifier = Modifier.width(16.dp))

                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = file.name,
                                            fontWeight = FontWeight.Black,
                                            fontSize = 16.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            color = fgColor
                                        )
                                        if (!isDir) {
                                            Text(
                                                text = "${file.sizeBytes / 1024} KB",
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 12.sp,
                                                color = NeoTextSecondary
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun openFile(context: Context, fileNode: FileNode) {
    try {
        val uri = if (fileNode.javaPath != null) {
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                File(fileNode.javaPath)
            )
        } else {
            fileNode.uri
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            val extensionMimeType = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(fileNode.extension)
            val finalMimeType = extensionMimeType ?: context.contentResolver.getType(uri) ?: "*/*"
            setDataAndType(uri, finalMimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Open with"))
    } catch (e: Exception) {
        android.util.Log.w("FileBrowser", "No application found to open file: ${fileNode.name}", e)
        android.widget.Toast.makeText(context, context.getString(com.renx86.gdlapp.R.string.error_no_app_open_file), android.widget.Toast.LENGTH_SHORT).show()
    }
}
