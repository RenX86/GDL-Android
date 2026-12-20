package com.renx86.gdlapp.data.engine

import android.content.Context
import com.renx86.gdlapp.data.update.VersionComparator
import com.renx86.gdlapp.python.GalleryDlBridge
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class GalleryDlUpdateManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val enginePrefs: EnginePreferences,
    private val bridge: GalleryDlBridge
) {

    private val updateMutex = Mutex()

    companion object {
        private const val PYPI_URL = "https://pypi.org/pypi/gallery-dl/json"
        const val TRUSTED_WHEEL_HOST_PREFIX = "https://files.pythonhosted.org/"
        const val MAX_WHEEL_ENTRIES = 2500
        const val MAX_WHEEL_UNCOMPRESSED_BYTES = 30L * 1024 * 1024

        fun parsePyPiJson(jsonString: String): EngineUpdateInfo? {
            return try {
                val json = Json.parseToJsonElement(jsonString).jsonObject
                val infoObj = json["info"]?.jsonObject ?: return null
                val latestVersion = infoObj["version"]?.jsonPrimitive?.content ?: return null
                if (!VersionComparator.isSafeVersionToken(latestVersion)) return null

                val urlsArray = json["urls"]?.jsonArray ?: return null

                for (element in urlsArray) {
                    val item = element.jsonObject
                    if (item["yanked"]?.jsonPrimitive?.booleanOrNull == true) continue
                    val packageType = item["packagetype"]?.jsonPrimitive?.content
                    val filename = item["filename"]?.jsonPrimitive?.content ?: ""
                    val isWheel = packageType == "bdist_wheel" || filename.endsWith(".whl")
                    if (!isWheel || !filename.endsWith("py3-none-any.whl")) continue

                    val wheelUrl = item["url"]?.jsonPrimitive?.content ?: continue
                    if (!wheelUrl.startsWith(TRUSTED_WHEEL_HOST_PREFIX)) continue
                    val sha256 = item["digests"]?.jsonObject?.get("sha256")?.jsonPrimitive?.content ?: continue

                    return EngineUpdateInfo(
                        version = latestVersion,
                        wheelUrl = wheelUrl,
                        sizeBytes = item["size"]?.jsonPrimitive?.longOrNull ?: 0L,
                        sha256 = sha256,
                        releaseDate = item["upload_time"]?.jsonPrimitive?.content ?: ""
                    )
                }
                null
            } catch (e: Exception) {
                null
            }
        }

        fun unzipWithSlipProtection(
            inputStream: InputStream,
            destinationDir: File,
            maxEntries: Int = MAX_WHEEL_ENTRIES,
            maxTotalBytes: Long = MAX_WHEEL_UNCOMPRESSED_BYTES
        ) {
            val canonicalDest = destinationDir.canonicalPath
            var entryCount = 0
            var totalBytes = 0L
            val buffer = ByteArray(16 * 1024)
            ZipInputStream(inputStream).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (++entryCount > maxEntries) {
                        throw SecurityException("Wheel contains too many entries (> $maxEntries)")
                    }
                    val targetFile = File(destinationDir, entry.name)
                    val canonicalTarget = targetFile.canonicalPath

                    if (!canonicalTarget.startsWith(canonicalDest + File.separator) && canonicalTarget != canonicalDest) {
                        throw SecurityException("Zip Slip path traversal attempt: ${entry.name}")
                    }

                    if (entry.isDirectory) {
                        targetFile.mkdirs()
                    } else {
                        targetFile.parentFile?.mkdirs()
                        FileOutputStream(targetFile).use { out ->
                            while (true) {
                                val read = zip.read(buffer)
                                if (read == -1) break
                                totalBytes += read
                                if (totalBytes > maxTotalBytes) {
                                    throw SecurityException("Wheel exceeds maximum uncompressed size")
                                }
                                out.write(buffer, 0, read)
                            }
                        }
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
        }
    }

    suspend fun checkLatest(): Result<EngineUpdateInfo?> = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        try {
            val url = URL(PYPI_URL)
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("Accept", "application/json")
                connectTimeout = 10_000
                readTimeout = 15_000
            }

            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                return@withContext Result.failure(Exception("HTTP error ${connection.responseCode} querying PyPI"))
            }

            val body = connection.inputStream.bufferedReader().use { it.readText() }
            val info = parsePyPiJson(body)
            enginePrefs.setLastCheckTime(System.currentTimeMillis())
            Result.success(info)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            connection?.disconnect()
        }
    }

    suspend fun downloadAndInstall(
        info: EngineUpdateInfo,
        onProgress: (Float) -> Unit = {}
    ): Result<String> = withContext(Dispatchers.IO) {
        if (!VersionComparator.isSafeVersionToken(info.version)) {
            return@withContext Result.failure(SecurityException("Unsafe engine version string"))
        }
        if (!info.wheelUrl.startsWith(TRUSTED_WHEEL_HOST_PREFIX)) {
            return@withContext Result.failure(SecurityException("Untrusted wheel download host"))
        }

        updateMutex.withLock {
            val tempWheelFile = File(context.cacheDir, "gallery_dl_${info.version}.whl.part")
            val stagingDir = File(context.filesDir, "gdl_engine_staging_${System.currentTimeMillis()}")
            var connection: HttpURLConnection? = null

            try {
                // 1. Download .whl file with SHA-256 calculation
                val url = URL(info.wheelUrl)
                connection = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    instanceFollowRedirects = true
                    connectTimeout = 15_000
                    readTimeout = 30_000
                }

                if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                    return@withLock Result.failure(Exception("HTTP error ${connection.responseCode} downloading wheel"))
                }

                val totalBytes = connection.contentLengthLong.takeIf { it > 0 } ?: info.sizeBytes
                val digest = MessageDigest.getInstance("SHA-256")
                var downloadedBytes = 0L

                connection.inputStream.use { input ->
                    FileOutputStream(tempWheelFile).use { output ->
                        val buffer = ByteArray(8 * 1024)
                        var read: Int
                        var lastProgressUpdate = 0L

                        while (input.read(buffer).also { read = it } != -1) {
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            downloadedBytes += read

                            val now = System.currentTimeMillis()
                            if (now - lastProgressUpdate > 100 && totalBytes > 0) {
                                onProgress(downloadedBytes.toFloat() / totalBytes.toFloat())
                                lastProgressUpdate = now
                            }
                        }
                    }
                }

                // 2. Verify SHA-256 checksum
                val calculatedHash = digest.digest().joinToString("") { "%02x".format(it) }
                if (!calculatedHash.equals(info.sha256, ignoreCase = true)) {
                    return@withLock Result.failure(
                        SecurityException("Checksum mismatch: expected ${info.sha256}, got $calculatedHash")
                    )
                }

                // 3. Extract into a staging directory (Zip-Slip + size limits enforced)
                stagingDir.mkdirs()
                tempWheelFile.inputStream().use { unzipWithSlipProtection(it, stagingDir) }

                // 4. Validate unpacked python module structure
                if (!File(stagingDir, "gallery_dl/__init__.py").exists()) {
                    return@withLock Result.failure(
                        IllegalStateException("Extracted files missing gallery_dl/__init__.py")
                    )
                }

                // 5. Activate: move staging into its final directory
                val targetDir = File(context.filesDir, "gdl_engine_${info.version}")
                val activePath = enginePrefs.getCustomEnginePath()
                if (activePath != null && File(activePath).canonicalPath == targetDir.canonicalPath) {
                    // Same version is already the active engine; do not replace files under it.
                    return@withLock Result.success(enginePrefs.getCustomEngineVersion() ?: info.version)
                }
                if (targetDir.exists()) targetDir.deleteRecursively()
                if (!stagingDir.renameTo(targetDir)) {
                    stagingDir.copyRecursively(targetDir, overwrite = true)
                    stagingDir.deleteRecursively()
                }

                // 6. Reload Python bridge (restores the previous engine itself on failure)
                val reloadResult = bridge.reloadEngine(targetDir.absolutePath)
                if (reloadResult.isFailure) {
                    targetDir.deleteRecursively()
                    return@withLock Result.failure(
                        reloadResult.exceptionOrNull() ?: Exception("Failed to reload Python engine")
                    )
                }

                // 7. Persist settings and clean up old versions
                val activeVersion = reloadResult.getOrNull() ?: info.version
                enginePrefs.setCustomEnginePath(targetDir.absolutePath)
                enginePrefs.setCustomEngineVersion(activeVersion)

                cleanupOldEngineDirs(keepDirName = targetDir.name)

                Result.success(activeVersion)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            } finally {
                connection?.disconnect()
                tempWheelFile.delete()
                if (stagingDir.exists()) stagingDir.deleteRecursively()
            }
        }
    }

    suspend fun resetToBundled(): Result<String> = withContext(Dispatchers.IO) {
        updateMutex.withLock {
            try {
                // Switch Python to the bundled engine FIRST (waits for any running download),
                // and only clear preferences and delete old engine files after reload succeeds.
                val reloadResult = bridge.reloadEngine(null)
                if (reloadResult.isSuccess) {
                    enginePrefs.clearCustomEngine()
                    cleanupOldEngineDirs(keepDirName = null)
                }
                reloadResult
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }

    private fun cleanupOldEngineDirs(keepDirName: String?) {
        val files = context.filesDir.listFiles() ?: return
        for (file in files) {
            if (file.isDirectory && file.name.startsWith("gdl_engine_")) {
                if (keepDirName == null || file.name != keepDirName) {
                    file.deleteRecursively()
                }
            }
        }
    }
}
