package com.renx86.gdlapp.viewmodel

import android.database.sqlite.SQLiteDatabase
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.renx86.gdlapp.python.GalleryDlBridge
import com.renx86.gdlapp.ui.ArchiveEntry
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

/**
 * Synchronizes all archive.sqlite3 access through [GalleryDlBridge.withArchiveLock]
 * on Dispatchers.IO so UI edits never race with Python's sqlite3 driver.
 */
@HiltViewModel
class ArchiveManagerViewModel @Inject constructor(
    private val bridge: GalleryDlBridge
) : ViewModel() {

    private val _entries = MutableStateFlow<List<ArchiveEntry>>(emptyList())
    val entries: StateFlow<List<ArchiveEntry>> = _entries.asStateFlow()

    private val _isLoading = MutableStateFlow(true)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    init {
        loadEntries()
    }

    fun loadEntries() {
        viewModelScope.launch {
            _isLoading.value = true
            _entries.value = bridge.withArchiveLock { dbFile ->
                if (!dbFile.exists()) return@withArchiveLock emptyList()
                val loaded = mutableListOf<ArchiveEntry>()
                var db: SQLiteDatabase? = null
                try {
                    // Open READWRITE (serialized under withArchiveLock) so WAL-mode archives can recover cleanly
                    db = SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READWRITE)
                    val tableExists = db.rawQuery(
                        "SELECT name FROM sqlite_master WHERE type='table' AND name='archive'",
                        null
                    ).use { it.moveToFirst() }
                    if (tableExists) {
                        db.rawQuery("SELECT entry FROM archive ORDER BY entry", null).use { rows ->
                            while (rows.moveToNext()) {
                                rows.getString(0)?.let { loaded.add(ArchiveEntry(it)) }
                            }
                        }
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                } finally {
                    try { db?.close() } catch (_: Exception) {}
                }
                loaded
            }
            _isLoading.value = false
        }
    }

    fun deleteEntry(entry: String) {
        _entries.value = _entries.value.filterNot { it.entry == entry }
        viewModelScope.launch {
            bridge.withArchiveLock { dbFile ->
                if (!dbFile.exists()) return@withArchiveLock
                var db: SQLiteDatabase? = null
                try {
                    db = SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READWRITE)
                    db.delete("archive", "entry = ?", arrayOf(entry))
                } catch (e: Exception) {
                    e.printStackTrace()
                } finally {
                    try { db?.close() } catch (_: Exception) {}
                }
            }
        }
    }

    fun deleteEntries(keys: List<String>) {
        if (keys.isEmpty()) return
        val keySet = keys.toHashSet()
        _entries.value = _entries.value.filterNot { it.entry in keySet }
        viewModelScope.launch {
            bridge.withArchiveLock { dbFile ->
                if (!dbFile.exists()) return@withArchiveLock
                var db: SQLiteDatabase? = null
                try {
                    db = SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READWRITE)
                    db.beginTransaction()
                    try {
                        // Batch in chunks of 500 to stay well below SQLite's bind parameter limit (999)
                        keys.chunked(500).forEach { chunk ->
                            val placeholders = chunk.joinToString(",") { "?" }
                            db.delete("archive", "entry IN ($placeholders)", chunk.toTypedArray())
                        }
                        db.setTransactionSuccessful()
                    } finally {
                        db.endTransaction()
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                } finally {
                    try { db?.close() } catch (_: Exception) {}
                }
            }
        }
    }

    fun clearAll() {
        _entries.value = emptyList()
        viewModelScope.launch {
            bridge.withArchiveLock { dbFile ->
                dbFile.delete()
                File(dbFile.parentFile, "archive.sqlite3-wal").delete()
                File(dbFile.parentFile, "archive.sqlite3-shm").delete()
            }
        }
    }
}
