package com.renx86.gdlapp.data

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.renx86.gdlapp.data.db.DownloadHistoryDao
import com.renx86.gdlapp.data.db.DownloadHistoryEntity
import com.renx86.gdlapp.data.db.DownloadStatus
import com.renx86.gdlapp.data.db.TrackedCreatorDao
import com.renx86.gdlapp.data.db.TrackedCreatorEntity
import com.renx86.gdlapp.python.GalleryDlBridge
import com.renx86.gdlapp.service.DownloadService
import com.renx86.gdlapp.util.OriginAndUrlValidator
import org.json.JSONArray
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Application-scoped owner of the download queue. Downloads keep running when the Activity
 * (and its ViewModels) are destroyed; [DownloadService] only keeps the process in the foreground.
 */
@Singleton
class DownloadCoordinator @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val bridge: GalleryDlBridge,
    private val dao: DownloadHistoryDao,
    private val trackedCreatorDao: TrackedCreatorDao
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val executionMutex = Mutex()
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val pendingRetries = ConcurrentHashMap.newKeySet<String>()
    private val recoveryDone = CompletableDeferred<Unit>()

    // Single synchronized source of truth for foreground service & notification state
    private val serviceLock = Any()
    private val inFlightStates = LinkedHashMap<String, String>()

    @Volatile
    private var runningId: String? = null

    val downloads: StateFlow<List<DownloadHistoryEntity>> = dao.getAllHistory()
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())

    companion object {
        internal fun formatActiveNotificationText(active: Int, queued: Int): String? = when {
            active > 0 && queued > 0 -> "Downloading $active item(s), $queued queued"
            active > 0 -> if (active == 1) "Downloading 1 item..." else "Downloading $active items..."
            queued > 0 -> if (queued == 1) "1 item queued" else "$queued items queued"
            else -> null
        }
    }

    init {
        scope.launch {
            // Recover from a previous process that died mid-download BEFORE accepting new jobs.
            try {
                bridge.sweepStaleTempDirs()
                dao.failStaleActiveDownloads("Download interrupted")
            } catch (e: Exception) {
                Log.e("GDL_COORD", "Startup recovery failed", e)
            } finally {
                recoveryDone.complete(Unit)
            }
        }
    }

    fun hasActiveWork(): Boolean = synchronized(serviceLock) { inFlightStates.isNotEmpty() }

    /**
     * Returns the current live progress text for [DownloadService.onStartCommand], or null if
     * all downloads already finished before the service started.
     */
    fun currentNotificationText(): String? = synchronized(serviceLock) {
        val active = inFlightStates.values.count { it == DownloadStatus.DOWNLOADING }
        val queued = inFlightStates.values.count { it == DownloadStatus.QUEUED }
        formatActiveNotificationText(active, queued)
    }

    /**
     * Called by [DownloadService.onStartCommand] right after `startForeground()` completes.
     * Returns true if work is still active (service should keep running) or false if the queue
     * already emptied (service should immediately remove its foreground notification and stop).
     */
    fun onServiceForegroundStarted(): Boolean = synchronized(serviceLock) {
        DownloadService.startPending = false
        if (inFlightStates.isEmpty()) {
            DownloadService.foregroundStarted = false
            false
        } else {
            DownloadService.foregroundStarted = true
            val active = inFlightStates.values.count { it == DownloadStatus.DOWNLOADING }
            val queued = inFlightStates.values.count { it == DownloadStatus.QUEUED }
            formatActiveNotificationText(active, queued)?.let { notifyProgressLocked(it) }
            true
        }
    }

    /** Called by [DownloadService.onDestroy] if work was enqueued during an async stopService() window. */
    fun onServiceDestroyed() = synchronized(serviceLock) {
        DownloadService.foregroundStarted = false
        DownloadService.startPending = false
        if (inFlightStates.isNotEmpty()) {
            val active = inFlightStates.values.count { it == DownloadStatus.DOWNLOADING }
            val queued = inFlightStates.values.count { it == DownloadStatus.QUEUED }
            formatActiveNotificationText(active, queued)?.let { startServiceIfNeededLocked(it) }
        }
    }

    fun enqueue(url: String) {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return

        val item = DownloadHistoryEntity(
            id = UUID.randomUUID().toString(),
            url = trimmed,
            timestamp = System.currentTimeMillis(),
            status = DownloadStatus.QUEUED
        )

        if (!OriginAndUrlValidator.isValidHttpOrHttpsUrl(trimmed)) {
            scope.launch {
                recoveryDone.await()
                dao.insert(
                    item.copy(
                        status = DownloadStatus.FAILED,
                        errorMessage = "Invalid URL: only http:// and https:// URLs are supported"
                    )
                )
            }
            return
        }
        launchJob(item, isNew = true)
    }

    fun retry(itemId: String) {
        if (activeJobs.containsKey(itemId) || !pendingRetries.add(itemId)) return
        scope.launch {
            try {
                recoveryDone.await()
                if (activeJobs.containsKey(itemId)) return@launch
                val item = dao.getById(itemId) ?: return@launch
                val updated = item.copy(
                    timestamp = System.currentTimeMillis(),
                    status = DownloadStatus.QUEUED,
                    errorMessage = null
                )
                launchJob(updated, isNew = false)
            } finally {
                pendingRetries.remove(itemId)
            }
        }
    }

    private fun launchJob(item: DownloadHistoryEntity, isNew: Boolean) {
        lateinit var job: Job
        job = scope.launch(start = CoroutineStart.LAZY) {
            recoveryDone.await()
            if (isNew) dao.insert(item) else dao.update(item)
            processDownload(item)
        }
        val previous = activeJobs.put(item.id, job)
        previous?.cancel()

        synchronized(serviceLock) {
            inFlightStates[item.id] = DownloadStatus.QUEUED
            syncServiceLocked()
        }

        job.invokeOnCompletion {
            // 2-arg remove prevents a finishing cancelled job from removing a newer retry job
            val removed = activeJobs.remove(item.id, job)
            if (removed) {
                synchronized(serviceLock) {
                    if (inFlightStates.remove(item.id) != null) {
                        syncServiceLocked()
                    }
                }
            }
        }
        job.start()
    }

    private suspend fun processDownload(item: DownloadHistoryEntity) {
        executionMutex.withLock {
            runningId = item.id
            try {
                dao.updateStatus(item.id, DownloadStatus.DOWNLOADING, null)
                synchronized(serviceLock) {
                    if (item.id in inFlightStates) {
                        inFlightStates[item.id] = DownloadStatus.DOWNLOADING
                        syncServiceLocked()
                    }
                }

                val result = bridge.download(item.url, item.id)
                recordObservedCreators(result.optJSONArray("creators"))
                if (result.optString("status", "error") == "ok") {
                    dao.updateStatus(item.id, DownloadStatus.COMPLETED, null)
                } else {
                    val msg = result.optString("message", "Unknown error")
                    dao.updateStatus(item.id, DownloadStatus.FAILED, msg)
                }
            } catch (e: CancellationException) {
                // Status (CANCELLED) is written by whoever cancelled us.
                throw e
            } catch (e: Exception) {
                dao.updateStatus(item.id, DownloadStatus.FAILED, e.message ?: "Unknown error")
            } finally {
                runningId = null
                synchronized(serviceLock) {
                    if (inFlightStates.remove(item.id) != null) {
                        syncServiceLocked()
                    }
                }
            }
        }
    }

    private suspend fun recordObservedCreators(creators: JSONArray?) {
        if (creators == null || creators.length() == 0) return
        try {
            val now = System.currentTimeMillis()
            for (i in 0 until creators.length()) {
                val obj = creators.optJSONObject(i) ?: continue
                val platform = obj.optString("platform", "").trim().lowercase()
                val username = obj.optString("username", "").trim()
                val profileUrl = obj.optString("profile_url", "").trim()
                if (platform.isEmpty() || username.isEmpty() || !OriginAndUrlValidator.isValidHttpOrHttpsUrl(profileUrl)) {
                    continue
                }
                val latestPostId = obj.optString("latest_post_id", "").ifBlank { null }
                val latestPostDate = obj.optLong("latest_post_date", 0L).takeIf { it > 0L }

                val existing = trackedCreatorDao.findByPlatformAndUsername(platform, username)
                if (existing == null) {
                    trackedCreatorDao.insertCreator(
                        TrackedCreatorEntity(
                            platform = platform,
                            username = username,
                            profileUrl = profileUrl,
                            isTracked = false,
                            isDismissedSuggestion = false,
                            lastSeenPostId = latestPostId,
                            lastSeenPostDate = latestPostDate,
                            addedAt = now
                        )
                    )
                } else {
                    if (latestPostId != null) {
                        trackedCreatorDao.markPostDownloadedByPostId(existing.id, latestPostId)
                        val shouldAdvance = existing.lastSeenPostId == null ||
                            (latestPostDate != null && (existing.lastSeenPostDate == null || latestPostDate >= existing.lastSeenPostDate))
                        if (shouldAdvance) {
                            trackedCreatorDao.updateCreator(
                                existing.copy(
                                    lastSeenPostId = latestPostId,
                                    lastSeenPostDate = latestPostDate ?: existing.lastSeenPostDate
                                )
                            )
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.w("GDL_COORD", "Could not record observed creators", e)
        }
    }

    fun cancelDownload(itemId: String) {
        activeJobs.remove(itemId)?.cancel()
        synchronized(serviceLock) {
            inFlightStates.remove(itemId)
            syncServiceLocked()
        }
        scope.launch {
            if (runningId == itemId) bridge.requestCancel(itemId)
            withContext(NonCancellable) {
                dao.updateStatus(itemId, DownloadStatus.CANCELLED, "Cancelled by user")
            }
        }
    }

    /** Cancels everything (notification action, Android 15+ FGS timeout). */
    fun cancelAll(reason: String = "Cancelled by user") {
        val jobs = activeJobs.values.toList()
        activeJobs.clear()
        synchronized(serviceLock) {
            inFlightStates.clear()
            syncServiceLocked()
        }
        jobs.forEach { it.cancel() }
        scope.launch {
            runningId?.let { bridge.requestCancel(it) }
            withContext(NonCancellable) { dao.cancelAllActive(reason) }
        }
    }

    fun removeItem(itemId: String) {
        activeJobs.remove(itemId)?.cancel()
        synchronized(serviceLock) {
            inFlightStates.remove(itemId)
            syncServiceLocked()
        }
        scope.launch {
            if (runningId == itemId) bridge.requestCancel(itemId)
            withContext(NonCancellable) { dao.deleteById(itemId) }
        }
    }

    fun clearAllHistory() {
        scope.launch { dao.clearCompleted() }
    }

    // ---- foreground service & notification coordination (always called under serviceLock) ----

    private fun syncServiceLocked() {
        val active = inFlightStates.values.count { it == DownloadStatus.DOWNLOADING }
        val queued = inFlightStates.values.count { it == DownloadStatus.QUEUED }
        val text = formatActiveNotificationText(active, queued)

        if (text != null) {
            if (DownloadService.foregroundStarted) {
                notifyProgressLocked(text)
            } else {
                startServiceIfNeededLocked(text)
            }
            return
        }

        // Queue is completely empty: stop foreground service and clear ongoing notification
        if (DownloadService.foregroundStarted) {
            DownloadService.foregroundStarted = false
            try {
                appContext.stopService(Intent(appContext, DownloadService::class.java))
            } catch (e: Exception) {
                Log.e("GDL_COORD", "Failed to stop service", e)
            }
            cancelProgressNotification()
        }
        // Note: if DownloadService.startPending is true (startForegroundService was just called and
        // onStartCommand hasn't executed yet), DownloadService.onStartCommand will call startForeground()
        // and immediately see onServiceForegroundStarted() == false -> stopForeground + stopSelf.
    }

    private fun startServiceIfNeededLocked(text: String) {
        if (DownloadService.foregroundStarted || DownloadService.startPending) return
        DownloadService.startPending = true
        try {
            ContextCompat.startForegroundService(appContext, DownloadService.startIntent(appContext, text))
        } catch (e: Exception) {
            // e.g. ForegroundServiceStartNotAllowedException while backgrounded; downloads still run.
            DownloadService.startPending = false
            Log.e("GDL_COORD", "Could not start foreground service", e)
        }
    }

    private fun hasNotificationPermission(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun notifyProgressLocked(text: String) {
        if (!DownloadService.foregroundStarted || inFlightStates.isEmpty()) return
        if (!hasNotificationPermission()) return
        try {
            val manager = appContext.getSystemService(NotificationManager::class.java)
            manager.notify(DownloadService.NOTIFICATION_ID, DownloadService.buildNotification(appContext, text))
        } catch (e: Exception) {
            Log.e("GDL_COORD", "Failed to update notification", e)
        }
    }

    private fun cancelProgressNotification() {
        try {
            val manager = appContext.getSystemService(NotificationManager::class.java)
            manager.cancel(DownloadService.NOTIFICATION_ID)
        } catch (_: Exception) {
        }
    }
}
