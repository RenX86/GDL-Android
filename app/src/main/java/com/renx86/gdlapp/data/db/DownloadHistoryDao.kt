package com.renx86.gdlapp.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
@Dao
interface DownloadHistoryDao {

    @Query("SELECT * FROM download_history ORDER BY timestamp DESC LIMIT 500")
    fun getAllHistory(): Flow<List<DownloadHistoryEntity>>

    @Query("SELECT * FROM download_history WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): DownloadHistoryEntity?

    @Query("UPDATE download_history SET status = 'CANCELLED', errorMessage = :reason WHERE status IN ('DOWNLOADING', 'QUEUED')")
    suspend fun cancelAllActive(reason: String): Int

    @Query("UPDATE download_history SET status = 'FAILED', errorMessage = :reason WHERE status IN ('DOWNLOADING', 'QUEUED')")
    suspend fun failStaleActiveDownloads(reason: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(history: DownloadHistoryEntity)

    @Update
    suspend fun update(history: DownloadHistoryEntity)

    @Query("UPDATE download_history SET status = :status, errorMessage = :errorMessage WHERE id = :id")
    suspend fun updateStatus(id: String, status: String, errorMessage: String?): Int

    @Query("DELETE FROM download_history WHERE id = :id")
    suspend fun deleteById(id: String): Int

    @Query("DELETE FROM download_history")
    suspend fun clearAll(): Int

    @Query("DELETE FROM download_history WHERE status NOT IN ('DOWNLOADING', 'QUEUED')")
    suspend fun clearCompleted(): Int
}
