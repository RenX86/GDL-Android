package com.renx86.gdlapp.data.db

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

data class TrackedCreatorWithCounts(
    @Embedded val creator: TrackedCreatorEntity,
    val newCount: Int,
    val totalDiscoveredCount: Int,
    val latestPostType: String?,
    val latestPostDate: Long?
)

@Dao
interface TrackedCreatorDao {

    @Query(
        """
        SELECT c.*,
               (SELECT COUNT(*) FROM discovered_posts p WHERE p.creatorId = c.id AND p.status = 'NEW') AS newCount,
               (SELECT COUNT(*) FROM discovered_posts p WHERE p.creatorId = c.id) AS totalDiscoveredCount,
               (SELECT p.contentType FROM discovered_posts p WHERE p.creatorId = c.id ORDER BY p.postDate DESC, p.id DESC LIMIT 1) AS latestPostType,
               (SELECT p.postDate FROM discovered_posts p WHERE p.creatorId = c.id ORDER BY p.postDate DESC, p.id DESC LIMIT 1) AS latestPostDate
        FROM tracked_creators c
        WHERE c.isTracked = 1
        ORDER BY newCount DESC, c.lastCheckedAt DESC, c.addedAt DESC
        """
    )
    fun observeTrackedCreators(): Flow<List<TrackedCreatorWithCounts>>

    @Query(
        """
        SELECT * FROM tracked_creators
        WHERE isTracked = 0 AND isDismissedSuggestion = 0
        ORDER BY addedAt DESC
        LIMIT 12
        """
    )
    fun observeSuggestedCreators(): Flow<List<TrackedCreatorEntity>>

    @Query("SELECT * FROM tracked_creators WHERE isTracked = 1 ORDER BY addedAt DESC")
    suspend fun getTrackedCreatorsList(): List<TrackedCreatorEntity>

    @Query("SELECT * FROM tracked_creators WHERE id = :creatorId LIMIT 1")
    suspend fun getCreatorById(creatorId: Long): TrackedCreatorEntity?

    @Query("SELECT * FROM tracked_creators WHERE id = :creatorId LIMIT 1")
    fun observeCreatorById(creatorId: Long): Flow<TrackedCreatorEntity?>

    @Query("SELECT * FROM tracked_creators WHERE LOWER(platform) = LOWER(:platform) AND LOWER(username) = LOWER(:username) LIMIT 1")
    suspend fun findByPlatformAndUsername(platform: String, username: String): TrackedCreatorEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCreator(creator: TrackedCreatorEntity): Long

    @Update
    suspend fun updateCreator(creator: TrackedCreatorEntity)

    @Query("DELETE FROM tracked_creators WHERE id = :creatorId")
    suspend fun deleteCreator(creatorId: Long)

    @Query("UPDATE tracked_creators SET isDismissedSuggestion = 1 WHERE id = :creatorId")
    suspend fun dismissSuggestion(creatorId: Long)

    @Query("UPDATE tracked_creators SET isTracked = 1, isDismissedSuggestion = 0, addedAt = :now WHERE id = :creatorId")
    suspend fun promoteToTracked(creatorId: Long, now: Long = System.currentTimeMillis())

    @Query(
        """
        UPDATE tracked_creators
        SET lastCheckedAt = :checkedAt,
            lastError = :error,
            lastSeenPostId = COALESCE(:lastSeenPostId, lastSeenPostId),
            lastSeenPostDate = COALESCE(:lastSeenPostDate, lastSeenPostDate)
        WHERE id = :creatorId
        """
    )
    suspend fun updateCheckResult(
        creatorId: Long,
        checkedAt: Long,
        error: String?,
        lastSeenPostId: String?,
        lastSeenPostDate: Long?
    )

    @Query("UPDATE tracked_creators SET lastCheckedAt = :checkedAt, lastError = :error WHERE id = :creatorId")
    suspend fun updateCheckError(creatorId: Long, checkedAt: Long, error: String?)

    // ---- Discovered Posts ----

    @Query(
        """
        SELECT COUNT(*) FROM discovered_posts p
        INNER JOIN tracked_creators c ON c.id = p.creatorId
        WHERE c.isTracked = 1 AND p.status = 'NEW'
        """
    )
    fun observeTotalUnreadCount(): Flow<Int>

    @Query(
        """
        SELECT * FROM discovered_posts
        WHERE creatorId = :creatorId
        ORDER BY isPinned DESC, postDate DESC, id DESC
        """
    )
    fun observePostsForCreator(creatorId: Long): Flow<List<DiscoveredPostEntity>>

    @Query("SELECT * FROM discovered_posts WHERE creatorId = :creatorId AND postId = :postId LIMIT 1")
    suspend fun findPost(creatorId: Long, postId: String): DiscoveredPostEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPost(post: DiscoveredPostEntity): Long

    @Update
    suspend fun updatePost(post: DiscoveredPostEntity)

    @Query("UPDATE discovered_posts SET status = :status WHERE id IN (:ids)")
    suspend fun updatePostsStatus(ids: List<Long>, status: String)

    @Query("UPDATE discovered_posts SET status = 'DISMISSED' WHERE creatorId = :creatorId AND status = 'NEW'")
    suspend fun markAllNewAsDismissed(creatorId: Long)

    @Query("UPDATE discovered_posts SET status = 'DOWNLOADED' WHERE creatorId = :creatorId AND postId = :postId")
    suspend fun markPostDownloadedByPostId(creatorId: Long, postId: String)

    @Query("SELECT * FROM discovered_posts WHERE id IN (:ids)")
    suspend fun getPostsByIds(ids: List<Long>): List<DiscoveredPostEntity>

    @Query(
        """
        DELETE FROM discovered_posts
        WHERE creatorId = :creatorId
          AND status != 'NEW'
          AND id NOT IN (
              SELECT id FROM discovered_posts
              WHERE creatorId = :creatorId
              ORDER BY postDate DESC, id DESC
              LIMIT :keepLimit
          )
        """
    )
    suspend fun pruneOldPosts(creatorId: Long, keepLimit: Int = 100)
}
