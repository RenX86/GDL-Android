package com.renx86.gdlapp.data

import com.renx86.gdlapp.data.db.DiscoveredPostEntity
import com.renx86.gdlapp.data.db.DiscoveredPostStatus
import com.renx86.gdlapp.data.db.TrackedCreatorDao
import com.renx86.gdlapp.data.db.TrackedCreatorEntity
import com.renx86.gdlapp.data.db.TrackedCreatorWithCounts
import com.renx86.gdlapp.python.GalleryDlBridge
import com.renx86.gdlapp.util.OriginAndUrlValidator
import com.renx86.gdlapp.util.ResolvedCreator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

data class CreatorCheckState(
    val checkingCreatorIds: Set<Long> = emptySet(),
    val isBatchChecking: Boolean = false,
    val batchCurrentIndex: Int = 0,
    val batchTotalCount: Int = 0,
    val batchCurrentName: String? = null
)

data class CheckCreatorOutcome(
    val success: Boolean,
    val newPostsFound: Int = 0,
    val errorMessage: String? = null
)

@Singleton
class CreatorTrackingRepository @Inject constructor(
    private val dao: TrackedCreatorDao,
    private val bridge: GalleryDlBridge,
    private val downloadCoordinator: DownloadCoordinator
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeCheckJobs = ConcurrentHashMap<Long, Pair<String, Job>>()
    @Volatile
    private var batchJob: Job? = null
    @Volatile
    private var currentBatchBridgeJobId: String? = null

    private val _checkState = MutableStateFlow(CreatorCheckState())
    val checkState: StateFlow<CreatorCheckState> = _checkState.asStateFlow()

    companion object {
        private const val BATCH_DELAY_MS = 3_500L
        private const val DEFAULT_SCAN_CAP = 15
        private const val FULL_SCAN_CAP = 20

        fun isAuthError(error: String?): Boolean {
            if (error.isNullOrBlank()) return false
            val lower = error.lowercase()
            return "auth" in lower || "login" in lower || "cookie" in lower ||
                "401" in lower || "403" in lower || "challenge" in lower || "captcha" in lower
        }

        fun isRateLimitError(error: String?): Boolean {
            if (error.isNullOrBlank()) return false
            val lower = error.lowercase()
            return "429" in lower || "rate limit" in lower || "too many requests" in lower
        }
    }

    fun observeTrackedCreators(): Flow<List<TrackedCreatorWithCounts>> = dao.observeTrackedCreators()
    fun observeSuggestedCreators(): Flow<List<TrackedCreatorEntity>> = dao.observeSuggestedCreators()
    fun observeTotalUnreadCount(): Flow<Int> = dao.observeTotalUnreadCount()
    fun observeCreator(creatorId: Long): Flow<TrackedCreatorEntity?> = dao.observeCreatorById(creatorId)
    fun observePosts(creatorId: Long): Flow<List<DiscoveredPostEntity>> = dao.observePostsForCreator(creatorId)

    /**
     * Adds (or promotes an existing suggestion) to actively tracked creators.
     * Returns the creator's database ID, or null if the URL is invalid.
     */
    suspend fun addOrPromoteCreator(
        resolved: ResolvedCreator,
        checkImmediately: Boolean = false
    ): Long? = withContext(Dispatchers.IO) {
        if (!OriginAndUrlValidator.isValidHttpOrHttpsUrl(resolved.profileUrl)) return@withContext null

        val platform = resolved.platform.trim().lowercase()
        val username = resolved.username.trim()
        if (platform.isEmpty() || username.isEmpty()) return@withContext null

        val existing = dao.findByPlatformAndUsername(platform, username)
        val creatorId = if (existing != null) {
            dao.updateCreator(
                existing.copy(
                    profileUrl = resolved.profileUrl,
                    isTracked = true,
                    isDismissedSuggestion = false,
                    lastError = null
                )
            )
            existing.id
        } else {
            val inserted = dao.insertCreator(
                TrackedCreatorEntity(
                    platform = platform,
                    username = username,
                    profileUrl = resolved.profileUrl,
                    isTracked = true,
                    isDismissedSuggestion = false,
                    addedAt = System.currentTimeMillis()
                )
            )
            if (inserted > 0L) inserted
            else dao.findByPlatformAndUsername(platform, username)?.id ?: return@withContext null
        }

        if (checkImmediately) {
            launchSingleCheck(creatorId, fullScan = false)
        }
        creatorId
    }

    suspend fun promoteSuggestion(creatorId: Long, checkImmediately: Boolean = true) {
        withContext(Dispatchers.IO) {
            dao.promoteToTracked(creatorId)
        }
        if (checkImmediately) {
            launchSingleCheck(creatorId, fullScan = false)
        }
    }

    suspend fun dismissSuggestion(creatorId: Long) = withContext(Dispatchers.IO) {
        dao.dismissSuggestion(creatorId)
    }

    suspend fun removeCreator(creatorId: Long) {
        cancelSingleCheck(creatorId)
        withContext(Dispatchers.IO) {
            dao.deleteCreator(creatorId)
        }
    }

    fun launchSingleCheck(creatorId: Long, fullScan: Boolean = false) {
        if (activeCheckJobs.containsKey(creatorId)) return
        val bridgeJobId = "scan_${creatorId}_${UUID.randomUUID()}"
        val job = scope.launch {
            try {
                checkCreatorInternal(creatorId, fullScan, bridgeJobId)
            } finally {
                activeCheckJobs.remove(creatorId)
                _checkState.update { it.copy(checkingCreatorIds = it.checkingCreatorIds - creatorId) }
            }
        }
        activeCheckJobs[creatorId] = bridgeJobId to job
        _checkState.update { it.copy(checkingCreatorIds = it.checkingCreatorIds + creatorId) }
    }

    fun cancelSingleCheck(creatorId: Long) {
        activeCheckJobs.remove(creatorId)?.let { (bridgeJobId, job) ->
            bridge.requestCancel(bridgeJobId)
            job.cancel()
        }
        _checkState.update { it.copy(checkingCreatorIds = it.checkingCreatorIds - creatorId) }
    }

    fun startBatchCheckAll() {
        if (batchJob?.isActive == true) return
        batchJob = scope.launch {
            val creators = dao.getTrackedCreatorsList()
            if (creators.isEmpty()) return@launch

            _checkState.update {
                it.copy(
                    isBatchChecking = true,
                    batchCurrentIndex = 0,
                    batchTotalCount = creators.size,
                    batchCurrentName = null
                )
            }
            try {
                creators.forEachIndexed { idx, creator ->
                    val bridgeJobId = "batch_${creator.id}_${UUID.randomUUID()}"
                    currentBatchBridgeJobId = bridgeJobId
                    _checkState.update {
                        it.copy(
                            checkingCreatorIds = it.checkingCreatorIds + creator.id,
                            batchCurrentIndex = idx + 1,
                            batchCurrentName = "@${creator.username}"
                        )
                    }
                    try {
                        checkCreatorInternal(creator.id, fullScan = false, bridgeJobId = bridgeJobId)
                    } finally {
                        currentBatchBridgeJobId = null
                        _checkState.update { it.copy(checkingCreatorIds = it.checkingCreatorIds - creator.id) }
                    }
                    if (idx < creators.lastIndex) {
                        delay(BATCH_DELAY_MS)
                    }
                }
            } finally {
                currentBatchBridgeJobId = null
                _checkState.update {
                    it.copy(
                        isBatchChecking = false,
                        batchCurrentIndex = 0,
                        batchTotalCount = 0,
                        batchCurrentName = null
                    )
                }
            }
        }
    }

    fun stopBatchCheck() {
        currentBatchBridgeJobId?.let { bridge.requestCancel(it) }
        batchJob?.cancel()
        batchJob = null
    }

    private suspend fun checkCreatorInternal(
        creatorId: Long,
        fullScan: Boolean,
        bridgeJobId: String
    ): CheckCreatorOutcome {
        val creator = dao.getCreatorById(creatorId)
            ?: return CheckCreatorOutcome(false, errorMessage = "Creator not found")
        val now = System.currentTimeMillis()
        val stopAt = if (fullScan) null else creator.lastSeenPostId
        val maxPosts = if (fullScan) FULL_SCAN_CAP else DEFAULT_SCAN_CAP

        return try {
            val result = bridge.fetchRecentPosts(
                profileUrl = creator.profileUrl,
                stopAtId = stopAt,
                maxPosts = maxPosts,
                jobId = bridgeJobId
            )

            if (result.status != "ok") {
                val msg = result.message ?: "Failed to check creator"
                dao.updateCheckError(creatorId, now, msg)
                return CheckCreatorOutcome(false, errorMessage = msg)
            }

            var newCount = 0
            for (post in result.posts) {
                val existing = dao.findPost(creatorId, post.postId)
                if (existing == null) {
                    val status = if (post.alreadyDownloaded) {
                        DiscoveredPostStatus.DOWNLOADED
                    } else {
                        newCount++
                        DiscoveredPostStatus.NEW
                    }
                    dao.insertPost(
                        DiscoveredPostEntity(
                            creatorId = creatorId,
                            postId = post.postId,
                            shortId = post.shortId,
                            postUrl = post.postUrl,
                            contentType = post.contentType,
                            thumbnailUrl = post.thumbnailUrl,
                            caption = post.caption,
                            mediaCount = post.mediaCount,
                            postDate = post.postDate,
                            isPinned = post.isPinned,
                            status = status,
                            discoveredAt = now
                        )
                    )
                } else {
                    // Refresh expiring thumbnail URL & upgrade status if archive now has it
                    val updatedStatus = if (post.alreadyDownloaded && existing.status == DiscoveredPostStatus.NEW) {
                        DiscoveredPostStatus.DOWNLOADED
                    } else {
                        existing.status
                    }
                    dao.updatePost(
                        existing.copy(
                            thumbnailUrl = post.thumbnailUrl ?: existing.thumbnailUrl,
                            caption = post.caption.ifBlank { existing.caption },
                            mediaCount = maxOf(existing.mediaCount, post.mediaCount),
                            isPinned = post.isPinned,
                            status = updatedStatus
                        )
                    )
                }
            }

            // Advance lastSeenPostId to the newest non-pinned post so the next check stops right here
            val newestNonPinned = result.posts.firstOrNull { !it.isPinned }
            dao.updateCheckResult(
                creatorId = creatorId,
                checkedAt = now,
                error = null,
                lastSeenPostId = newestNonPinned?.postId,
                lastSeenPostDate = newestNonPinned?.postDate?.takeIf { it > 0L }
            )
            dao.pruneOldPosts(creatorId)
            CheckCreatorOutcome(true, newPostsFound = newCount)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val msg = e.message ?: "Check failed"
            dao.updateCheckError(creatorId, now, msg)
            CheckCreatorOutcome(false, errorMessage = msg)
        }
    }

    suspend fun downloadSelectedPosts(postIds: Set<Long>): Int = withContext(Dispatchers.IO) {
        if (postIds.isEmpty()) return@withContext 0
        val posts = dao.getPostsByIds(postIds.toList())
        if (posts.isEmpty()) return@withContext 0

        val validIds = mutableListOf<Long>()
        for (post in posts) {
            if (OriginAndUrlValidator.isValidHttpOrHttpsUrl(post.postUrl)) {
                downloadCoordinator.enqueue(post.postUrl)
                validIds.add(post.id)
            }
        }
        if (validIds.isNotEmpty()) {
            dao.updatePostsStatus(validIds, DiscoveredPostStatus.DOWNLOADED)
        }
        validIds.size
    }

    suspend fun dismissSelectedPosts(postIds: Set<Long>) = withContext(Dispatchers.IO) {
        if (postIds.isEmpty()) return@withContext
        dao.updatePostsStatus(postIds.toList(), DiscoveredPostStatus.DISMISSED)
    }

    suspend fun markAllSeen(creatorId: Long) = withContext(Dispatchers.IO) {
        dao.markAllNewAsDismissed(creatorId)
    }
}
