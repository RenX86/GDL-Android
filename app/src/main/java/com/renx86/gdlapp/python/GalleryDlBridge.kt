package com.renx86.gdlapp.python

import android.content.Context
import androidx.core.content.pm.PackageInfoCompat
import androidx.documentfile.provider.DocumentFile
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import com.renx86.gdlapp.data.CompressionPreferences
import com.renx86.gdlapp.data.CookiePreferences
import com.renx86.gdlapp.data.DownloadPreferences
import com.renx86.gdlapp.data.engine.EnginePreferences
import com.renx86.gdlapp.data.update.VersionComparator
import com.renx86.gdlapp.util.WebPConverter
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class ScannedPost(
    val postId: String,
    val shortId: String,
    val postUrl: String,
    val contentType: String,
    val thumbnailUrl: String?,
    val caption: String,
    val mediaCount: Int,
    val postDate: Long,
    val isPinned: Boolean,
    val alreadyDownloaded: Boolean
)

data class RecentPostsResult(
    val status: String,
    val message: String? = null,
    val detectedPlatform: String = "",
    val detectedUsername: String = "",
    val detectedProfileUrl: String = "",
    val posts: List<ScannedPost> = emptyList()
)

@Singleton
class GalleryDlBridge @Inject constructor(
    @ApplicationContext private val context: Context,
    private val prefs: DownloadPreferences,
    private val cookiePrefs: CookiePreferences,
    private val compressionPrefs: CompressionPreferences,
    private val enginePrefs: EnginePreferences
) {
    /** Serializes ALL access to the Python interpreter and to archive.sqlite3. */
    private val bridgeMutex = Mutex()

    @Volatile
    private var cachedEngineVersion: String? = null

    private val module by lazy {
        if (!Python.isStarted()) {
            Python.start(AndroidPlatform(context))
        }
        Python.getInstance().getModule("gallery_dl_wrapper")
    }

    private val archiveFile: File get() = File(context.filesDir, "archive.sqlite3")

    /** Removes leftovers from interrupted runs. Safe to call at startup. */
    fun sweepStaleTempDirs() {
        context.cacheDir.listFiles()?.forEach {
            if (it.name.startsWith("gdl_temp_") || it.name == "gdl_dummy") {
                it.deleteRecursively()
            }
        }
    }

    /**
     * Requests cooperative cancellation of a running Python job. Deliberately does NOT take
     * [bridgeMutex]: the running job holds it, and the Python side uses a thread-safe set.
     */
    fun requestCancel(downloadId: String) {
        try {
            if (Python.isStarted()) {
                Python.getInstance().getModule("gallery_dl_wrapper").callAttr("cancel_job", downloadId)
            }
        } catch (_: Exception) {
        }
    }

    /** Runs [block] with exclusive access to archive.sqlite3 (no download/Python job in flight). */
    suspend fun <T> withArchiveLock(block: suspend (File) -> T): T = withContext(Dispatchers.IO) {
        bridgeMutex.withLock { block(archiveFile) }
    }

    private fun ensureInitialized(downloadDir: String, archive: File?) {
        reconcileCustomEngineAfterAppUpgrade()
        val filesDir = context.filesDir.absolutePath
        module.callAttr("initialize", filesDir, downloadDir, enginePrefs.getCustomEnginePath())

        applyCookies()
        if (archive != null) {
            module.callAttr("set_archive", archive.absolutePath)
        } else {
            // Explicitly clear archive so gallery-dl doesn't retain a stale setting
            module.callAttr("clear_archive")
        }
    }

    private fun applyCookies() {
        val cookieFile = File(context.filesDir, CookiePreferences.COOKIE_FILENAME)
        if (cookieFile.exists() && cookieFile.length() > 0) {
            module.callAttr("set_cookies", cookieFile.absolutePath)

            val userAgent = cookiePrefs.getUserAgent()
            if (!userAgent.isNullOrBlank()) {
                module.callAttr("set_user_agent", userAgent)
            }
        }
    }

    suspend fun getInfo(url: String): JSONObject = withContext(Dispatchers.IO) {
        bridgeMutex.withLock {
            val dummyCache = File(context.cacheDir, "gdl_dummy")
            dummyCache.mkdirs()
            ensureInitialized(dummyCache.absolutePath, null)

            val result = module.callAttr("get_info", url).toString()
            JSONObject(result)
        }
    }

    /**
     * Scans a creator's feed newest-first via gallery-dl DataJob without downloading media.
     * Serialized under [bridgeMutex] so it safely shares the Python interpreter and reads
     * archive.sqlite3 without colliding with active downloads.
     */
    suspend fun fetchRecentPosts(
        profileUrl: String,
        stopAtId: String? = null,
        maxPosts: Int = 15,
        jobId: String
    ): RecentPostsResult = withContext(Dispatchers.IO) {
        bridgeMutex.withLock {
            currentCoroutineContext().ensureActive()
            val dummyCache = File(context.cacheDir, "gdl_dummy")
            dummyCache.mkdirs()
            ensureInitialized(dummyCache.absolutePath, null)
            module.callAttr("clear_cancel", jobId)
            currentCoroutineContext().ensureActive()

            val archivePath = if (archiveFile.exists()) archiveFile.absolutePath else ""
            val raw = module.callAttr(
                "fetch_recent_posts",
                profileUrl,
                stopAtId.orEmpty(),
                maxPosts,
                archivePath,
                jobId
            ).toString()
            val json = JSONObject(raw)
            val status = json.optString("status", "error")
            if (status == "cancelled") {
                throw CancellationException("Cancelled by user")
            }
            if (status != "ok") {
                return@withLock RecentPostsResult(
                    status = "error",
                    message = json.optString("message", "Could not fetch posts")
                )
            }

            val creatorObj = json.optJSONObject("creator")
            val postsArr = json.optJSONArray("posts") ?: JSONArray()
            val posts = buildList(postsArr.length()) {
                for (i in 0 until postsArr.length()) {
                    val p = postsArr.optJSONObject(i) ?: continue
                    val pid = p.optString("post_id", "").trim()
                    val purl = p.optString("post_url", "").trim()
                    if (pid.isEmpty() || purl.isEmpty()) continue
                    add(
                        ScannedPost(
                            postId = pid,
                            shortId = p.optString("short_id", pid.take(10)),
                            postUrl = purl,
                            contentType = p.optString("content_type", "Post"),
                            thumbnailUrl = p.optString("thumbnail_url", "").ifBlank { null },
                            caption = p.optString("caption", ""),
                            mediaCount = p.optInt("media_count", 1).coerceAtLeast(1),
                            postDate = p.optLong("post_date", 0L),
                            isPinned = p.optBoolean("pinned", false),
                            alreadyDownloaded = p.optBoolean("already_downloaded", false)
                        )
                    )
                }
            }

            RecentPostsResult(
                status = "ok",
                detectedPlatform = creatorObj?.optString("platform", "") ?: "",
                detectedUsername = creatorObj?.optString("username", "") ?: "",
                detectedProfileUrl = creatorObj?.optString("profile_url", profileUrl) ?: profileUrl,
                posts = posts
            )
        }
    }

    suspend fun download(url: String, downloadId: String): JSONObject = withContext(Dispatchers.IO) {
        bridgeMutex.withLock {
            currentCoroutineContext().ensureActive()

            val tempCacheDir = File(context.cacheDir, "gdl_temp_$downloadId")
            try {
                val mediaDir = File(tempCacheDir, "media").apply { mkdirs() }

                // Deduplication writes go to a staged COPY of the archive. It is only committed
                // after the files reached the user's folder, so a failed copy can be retried.
                val stagedArchive: File? = if (prefs.isDeduplicationEnabled()) {
                    File(tempCacheDir, "archive.sqlite3").also { staged ->
                        if (archiveFile.exists()) archiveFile.copyTo(staged, overwrite = true)
                        val wal = File(context.filesDir, "archive.sqlite3-wal")
                        if (wal.exists()) wal.copyTo(File(tempCacheDir, "archive.sqlite3-wal"), overwrite = true)
                    }
                } else null

                ensureInitialized(mediaDir.absolutePath, stagedArchive)
                // Drop any stale cancel flag from an earlier attempt that reused this id (retry)
                module.callAttr("clear_cancel", downloadId)
                currentCoroutineContext().ensureActive()
                val result = module.callAttr("download", url, downloadId).toString()
                val jsonResult = JSONObject(result)
                currentCoroutineContext().ensureActive()

                when (jsonResult.optString("status")) {
                    "cancelled" -> throw CancellationException("Cancelled by user")
                    "ok" -> {
                        transferMediaAndCommit(mediaDir, stagedArchive)?.let { return@withLock it }
                        jsonResult
                    }
                    else -> {
                        // Preserve any files that succeeded in a partial gallery failure (e.g. 1 of 100 items 404'd)
                        val hasPartialFiles = mediaDir.walkTopDown().any { it.isFile }
                        if (hasPartialFiles) {
                            transferMediaAndCommit(mediaDir, stagedArchive)
                        }
                        jsonResult
                    }
                }
            } finally {
                tempCacheDir.deleteRecursively()
            }
        }
    }

    private suspend fun transferMediaAndCommit(mediaDir: File, stagedArchive: File?): JSONObject? {
        if (compressionPrefs.isAutoConvertEnabled()) {
            val quality = compressionPrefs.getWebpQuality()
            val keepOriginal = compressionPrefs.isKeepOriginalEnabled()
            mediaDir.walkTopDown().filter { it.isFile }.toList().forEach { file ->
                currentCoroutineContext().ensureActive()
                WebPConverter.convertFileToWebp(file, quality, keepOriginal)
            }
        }

        try {
            copyCacheToSafDestination(mediaDir)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return JSONObject().apply {
                put("status", "error")
                put("message", "Failed to move files to destination: ${e.message}")
            }
        }

        if (stagedArchive != null) commitArchive(stagedArchive)
        return null
    }

    private fun commitArchive(staged: File) {
        if (!staged.exists()) return
        // Checkpoint WAL inside the staged DB so all rows live in the main file before atomic swap
        var db: android.database.sqlite.SQLiteDatabase? = null
        try {
            db = android.database.sqlite.SQLiteDatabase.openDatabase(
                staged.absolutePath, null, android.database.sqlite.SQLiteDatabase.OPEN_READWRITE
            )
            db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }
        } catch (_: Exception) {
            /* DB might not use WAL */
        } finally {
            try { db?.close() } catch (_: Exception) {}
        }

        val tmp = File(context.filesDir, "archive.sqlite3.commit")
        staged.copyTo(tmp, overwrite = true)
        if (!tmp.renameTo(archiveFile)) {
            tmp.copyTo(archiveFile, overwrite = true)
            tmp.delete()
        }
        File(context.filesDir, "archive.sqlite3-wal").delete()
        File(context.filesDir, "archive.sqlite3-shm").delete()
    }

    private suspend fun copyCacheToSafDestination(mediaDir: File) {
        val targetUriString = prefs.getDownloadPath()

        // If the user hasn't set a SAF folder yet (still absolute path or default)
        if (!targetUriString.startsWith("content://")) {
            val destDir = File(targetUriString)
            destDir.mkdirs()
            mediaDir.walkTopDown().filter { it.isFile }.toList().forEach { file ->
                currentCoroutineContext().ensureActive()
                val target = File(destDir, file.relativeTo(mediaDir).path)
                target.parentFile?.mkdirs()
                file.copyTo(target, overwrite = true)
            }
            return
        }

        val targetTreeUri = android.net.Uri.parse(targetUriString)
        val pickedDir = DocumentFile.fromTreeUri(context, targetTreeUri)
            ?: throw IllegalStateException("Could not access selected folder")

        // Cache directory children to eliminate O(n^2) SAF ContentProvider lookups
        val dirChildrenCache = mutableMapOf<String, MutableMap<String, DocumentFile>>()
        fun getChildrenMap(dir: DocumentFile): MutableMap<String, DocumentFile> {
            return dirChildrenCache.getOrPut(dir.uri.toString()) {
                dir.listFiles().associateByTo(mutableMapOf()) { it.name.orEmpty() }
            }
        }

        // Recursively walk the staging dir and copy every file
        for (file in mediaDir.walkTopDown().filter { it.isFile }.toList()) {
            currentCoroutineContext().ensureActive()

            val relativePath = file.relativeTo(mediaDir).parent
            var currentDir = pickedDir

            if (relativePath != null && relativePath != "") {
                val segments = relativePath.split(File.separatorChar)
                for (segment in segments) {
                    val children = getChildrenMap(currentDir)
                    val nextDir = children[segment] ?: currentDir.createDirectory(segment)?.also {
                        children[segment] = it
                    }
                    currentDir = nextDir ?: throw IllegalStateException("Failed to create subfolder $segment")
                }
            }

            // Check if file already exists in SAF, if so delete to overwrite
            val children = getChildrenMap(currentDir)
            children[file.name]?.delete()
            children.remove(file.name)

            val extension = file.extension.lowercase()
            val mimeType = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
                ?: when (extension) {
                    "mp4", "m4v" -> "video/mp4"
                    "webm" -> "video/webm"
                    "mkv" -> "video/x-matroska"
                    "mov" -> "video/quicktime"
                    "jpg", "jpeg" -> "image/jpeg"
                    "png" -> "image/png"
                    "gif" -> "image/gif"
                    "webp" -> "image/webp"
                    else -> "application/octet-stream"
                }

            val newDocFile = currentDir.createFile(mimeType, file.name)
                ?: throw IllegalStateException("Failed to create file ${file.name}")
            children[file.name] = newDocFile

            val outStream = context.contentResolver.openOutputStream(newDocFile.uri)
                ?: throw java.io.IOException("Could not open destination output stream for ${file.name}")
            outStream.use { stream ->
                file.inputStream().use { inStream ->
                    inStream.copyTo(stream)
                }
            }
        }
    }

    private fun currentVersionCode(): Long = try {
        PackageInfoCompat.getLongVersionCode(context.packageManager.getPackageInfo(context.packageName, 0))
    } catch (_: Exception) {
        0L
    }

    /**
     * After an APK upgrade the bundled gallery-dl may be newer than a previously installed
     * custom wheel. In that case drop the stale override. Must be called under [bridgeMutex].
     */
    private fun reconcileCustomEngineAfterAppUpgrade() {
        val code = currentVersionCode()
        if (enginePrefs.getInstalledAppVersionCode() == code) return
        val customVersion = enginePrefs.getCustomEngineVersion()
        if (enginePrefs.getCustomEnginePath() != null && customVersion != null) {
            val none: String? = null
            val bundled = module.callAttr("set_engine_path", none).toString()
            if (!bundled.startsWith("error:") && !VersionComparator.isNewer(customVersion, bundled)) {
                enginePrefs.clearCustomEngine()
                context.filesDir.listFiles()?.forEach {
                    if (it.isDirectory && it.name.startsWith("gdl_engine_")) it.deleteRecursively()
                }
            }
        }
        enginePrefs.setInstalledAppVersionCode(code)
    }

    suspend fun getEngineVersion(): String {
        cachedEngineVersion?.let { return it }
        return withContext(Dispatchers.IO) {
            bridgeMutex.withLock {
                cachedEngineVersion?.let { return@withLock it }
                try {
                    reconcileCustomEngineAfterAppUpgrade()
                    val customPath = enginePrefs.getCustomEnginePath()
                    if (customPath != null && File(customPath).exists()) {
                        module.callAttr("set_engine_path", customPath)
                    }
                    val version = module.callAttr("get_engine_version").toString()
                    if (!version.startsWith("error:")) cachedEngineVersion = version
                    version
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    "unknown"
                }
            }
        }
    }

    suspend fun reloadEngine(customPath: String?): Result<String> = withContext(Dispatchers.IO) {
        bridgeMutex.withLock {
            try {
                val newVersion = module.callAttr("set_engine_path", customPath).toString()
                if (newVersion.startsWith("error:")) {
                    Result.failure(Exception(newVersion))
                } else {
                    cachedEngineVersion = newVersion
                    Result.success(newVersion)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }
}
