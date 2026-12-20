package com.renx86.gdlapp.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.renx86.gdlapp.ui.theme.*
import com.renx86.gdlapp.viewmodel.ArchiveManagerViewModel

/**
 * Represents one row from gallery-dl's archive database.
 * gallery-dl stores a single 'entry' TEXT column with a formatted key
 * like "twitter_12345678" (prefix + archive_fmt). We parse the first
 * underscore to split into extractor vs id for display purposes.
 */
data class ArchiveEntry(val entry: String) {
    val extractor: String
        get() {
            val idx = entry.indexOf('_')
            return if (idx > 0) entry.substring(0, idx) else "unknown"
        }

    val id: String
        get() {
            val idx = entry.indexOf('_')
            return if (idx > 0 && idx < entry.length - 1) entry.substring(idx + 1) else entry
        }
}

@Composable
fun ArchiveManagerScreen(
    onNavigateBack: () -> Unit,
    viewModel: ArchiveManagerViewModel = hiltViewModel()
) {
    var searchQuery by remember { mutableStateOf("") }
    var showClearConfirm by remember { mutableStateOf(false) }
    val entries by viewModel.entries.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()

    val filteredEntries = remember(entries, searchQuery) {
        if (searchQuery.isBlank()) entries
        else entries.filter { it.entry.contains(searchQuery, ignoreCase = true) }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            containerColor = NeoTheme.colors.surface,
            title = {
                Text(
                    if (searchQuery.isBlank()) "CLEAR ENTIRE ARCHIVE?" else "CLEAR FILTERED ENTRIES?",
                    fontWeight = FontWeight.Black,
                    color = NeoText
                )
            },
            text = {
                Text(
                    if (searchQuery.isBlank()) {
                        "This deletes all ${entries.size} deduplication entries. Previously downloaded posts will be downloaded again if re-enqueued."
                    } else {
                        "Delete ${filteredEntries.size} matching archive entries?"
                    },
                    color = NeoTextSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showClearConfirm = false
                    if (searchQuery.isBlank()) {
                        viewModel.clearAll()
                    } else {
                        viewModel.deleteEntries(filteredEntries.map { it.entry })
                    }
                }) {
                    Text("DELETE", fontWeight = FontWeight.Black, color = NeoText)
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
        modifier = Modifier
            .fillMaxSize()
            .background(NeoBackground)
            .imePadding()
    ) {
        // App Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onNavigateBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = NeoText
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                "ARCHIVE MANAGER",
                fontWeight = FontWeight.Black,
                fontSize = 24.sp,
                color = NeoText
            )
        }

        // Search & Stats
        Column(modifier = Modifier.padding(horizontal = 16.dp)) {
            Text("SEARCH IDs OR EXTRACTORS", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = NeoTextSecondary)
            Spacer(modifier = Modifier.height(4.dp))
            NeoTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = "e.g. twitter, 123456",
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search)
            )
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "${filteredEntries.size} ENTRIES FOUND",
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    color = NeoTextSecondary
                )
                if (filteredEntries.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clickable(role = Role.Button) { showClearConfirm = true }
                            .padding(horizontal = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "CLEAR ALL",
                            fontWeight = FontWeight.Black,
                            fontSize = 12.sp,
                            color = if (NeoTheme.colors.isMonochrome) NeoText else NeoPink
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            HorizontalDivider(color = NeoBorder, thickness = 2.dp)
        }

        val state = if (isLoading) 0 else if (entries.isEmpty()) 1 else 2
        Crossfade(targetState = state, animationSpec = tween(200), label = "ArchiveState") { currentState ->
            when (currentState) {
                0 -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("LOADING DATABASE...", fontWeight = FontWeight.Black, color = NeoTextSecondary)
                    }
                }
                1 -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("ARCHIVE IS EMPTY", fontWeight = FontWeight.Black, color = NeoTextSecondary)
                    }
                }
                2 -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding(),
                        contentPadding = PaddingValues(bottom = 24.dp, top = 16.dp, start = 16.dp, end = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(filteredEntries, key = { it.entry }) { entry ->
                            Row(
                                modifier = Modifier
                                    .animateItem()
                                    .fillMaxWidth()
                                    .neoBrutalist(backgroundColor = NeoTheme.colors.surface)
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.extractor.uppercase(),
                                        fontWeight = FontWeight.Black,
                                        fontSize = 10.sp,
                                        color = NeoTextSecondary
                                    )
                                    Text(
                                        text = entry.id,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 16.sp,
                                        color = NeoText
                                    )
                                }

                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .neoBrutalist(backgroundColor = NeoPink, shadowOffset = 2.dp)
                                        .clickable(role = Role.Button) { viewModel.deleteEntry(entry.entry) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete entry", tint = NeoOnAccent)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
