package com.renx86.gdlapp.data.update

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

data class DownloadProgress(val readBytes: Long, val totalBytes: Long)

@Singleton
class UpdateRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val updatesDir = File(context.cacheDir, "updates")
    private val downloadMutex = Mutex()

    suspend fun fetchLatest(): UpdateInfo? = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        try {
            val url = URL("https://api.github.com/repos/RenX86/GDL-Android/releases/latest")
            connection = url.openConnection() as HttpURLConnection
            connection.requestMethod = "GET"
            connection.setRequestProperty("Accept", "application/vnd.github.v3+json")
            connection.setRequestProperty("User-Agent", "GDL-Android")
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000

            if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                val response = connection.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(response)

                val version = json.getString("tag_name")
                if (!VersionComparator.isSafeVersionToken(version)) return@withContext null
                val changelog = if (json.isNull("body")) "No changelog provided." else json.optString("body", "No changelog provided.")
                val htmlUrl = json.optString("html_url", "").takeIf { it.startsWith("https://") } ?: ""

                var apkUrl = ""
                var apkSizeBytes = 0L
                var sha256: String? = null

                val assets = json.optJSONArray("assets")
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.getJSONObject(i)
                        val name = asset.getString("name")
                        val candidate = asset.optString("browser_download_url", "")
                        if (name.endsWith(".apk") && candidate.startsWith("https://")) {
                            apkUrl = candidate
                            apkSizeBytes = asset.optLong("size", 0L)
                            val digest = asset.optString("digest", "")
                            if (digest.startsWith("sha256:")) {
                                sha256 = digest.removePrefix("sha256:").takeIf { it.length == 64 }
                            }
                            break
                        }
                    }
                }

                if (apkUrl.isNotEmpty()) {
                    return@withContext UpdateInfo(version, apkUrl, apkSizeBytes, changelog, htmlUrl, sha256)
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            e.printStackTrace()
        } finally {
            connection?.disconnect()
        }
        null
    }

    fun downloadApk(info: UpdateInfo): Flow<DownloadProgress> = flow {
        if (!info.apkUrl.startsWith("https://") || !VersionComparator.isSafeVersionToken(info.version)) {
            throw SecurityException("Refusing to download update from an untrusted URL")
        }
        updatesDir.mkdirs()

        downloadMutex.withLock {
            val apkFile = getApkFile(info.version)
            if (apkFile.exists() && apkFile.length() > 0) {
                // Already downloaded
                emit(DownloadProgress(apkFile.length(), apkFile.length()))
                return@withLock
            }

            val partFile = File(updatesDir, "GDL-${info.version}.part")
            var connection: HttpURLConnection? = null

            try {
                val url = URL(info.apkUrl)
                connection = url.openConnection() as HttpURLConnection
                connection.requestMethod = "GET"
                connection.setRequestProperty("User-Agent", "GDL-Android")
                connection.instanceFollowRedirects = true // GitHub redirects to objects.githubusercontent.com
                connection.connectTimeout = 15_000
                connection.readTimeout = 30_000
                connection.connect()

                if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                    throw Exception("HTTP Error ${connection.responseCode}")
                }

                // Content-Length may be missing (chunked); fall back to the size reported by GitHub
                val totalBytes = connection.contentLengthLong.takeIf { it > 0L } ?: info.apkSizeBytes
                if (totalBytes <= 0L) throw Exception("Unknown download size")

                var readBytes = 0L
                val buffer = ByteArray(8 * 1024)
                var lastEmitTime = 0L
                val digest = MessageDigest.getInstance("SHA-256")

                connection.inputStream.use { input ->
                    FileOutputStream(partFile).use { output ->
                        while (currentCoroutineContext().isActive) {
                            val bytes = input.read(buffer)
                            if (bytes == -1) break

                            output.write(buffer, 0, bytes)
                            digest.update(buffer, 0, bytes)
                            readBytes += bytes

                            val currentTime = System.currentTimeMillis()
                            if (currentTime - lastEmitTime > 100) {
                                // Never report "complete" until the file has been finalized below
                                emit(DownloadProgress(readBytes.coerceAtMost(totalBytes - 1), totalBytes))
                                lastEmitTime = currentTime
                            }
                        }
                    }
                }

                if (currentCoroutineContext().isActive && readBytes > 0) {
                    val actualLength = partFile.length()
                    if (actualLength != totalBytes) {
                        partFile.delete()
                        throw Exception("Downloaded file size mismatch ($actualLength != $totalBytes)")
                    }
                    if (info.sha256 != null) {
                        val actual = digest.digest().joinToString("") { "%02x".format(it) }
                        if (!actual.equals(info.sha256, ignoreCase = true)) {
                            partFile.delete()
                            throw SecurityException("Update checksum mismatch")
                        }
                    }
                    verifyArchive(partFile)
                    if (!partFile.renameTo(apkFile)) throw Exception("Could not save update file")
                    emit(DownloadProgress(apkFile.length(), apkFile.length()))
                } else {
                    partFile.delete()
                    if (currentCoroutineContext().isActive) {
                        throw Exception("Downloaded update file is empty")
                    }
                }
            } catch (e: Exception) {
                partFile.delete()
                throw e
            } finally {
                connection?.disconnect()
            }
        }
    }.flowOn(Dispatchers.IO)

    /** Verifies package name and that the APK is signed with the same certificate as this app. */
    @Suppress("DEPRECATION")
    private fun verifyArchive(partFile: File) {
        val pm = context.packageManager
        val useSigningInfo = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
        val flags = if (useSigningInfo) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES

        val archiveInfo = pm.getPackageArchiveInfo(partFile.absolutePath, flags)
        if (archiveInfo == null || archiveInfo.packageName != context.packageName) {
            partFile.delete()
            throw Exception("Downloaded file is not a valid APK for this app")
        }

        val installedInfo = try {
            pm.getPackageInfo(context.packageName, flags)
        } catch (_: Exception) {
            null
        }

        fun signers(info: android.content.pm.PackageInfo?): Set<String> {
            if (info == null) return emptySet()
            val sigs = if (useSigningInfo) {
                info.signingInfo?.apkContentsSigners
            } else {
                info.signatures
            }
            return sigs?.map { it.toCharsString() }?.toSet() ?: emptySet()
        }

        val installed = signers(installedInfo)
        if (installed.isNotEmpty()) {
            val archive = signers(archiveInfo)
            if (archive.isEmpty() || !archive.containsAll(installed)) {
                partFile.delete()
                throw SecurityException("Update is signed with a different certificate")
            }
        }
    }

    fun getApkFile(version: String): File {
        return File(updatesDir, "GDL-$version.apk")
    }

    suspend fun cleanupOldApks(currentVersion: String) = withContext(Dispatchers.IO) {
        downloadMutex.withLock {
            val files = updatesDir.listFiles() ?: return@withLock
            for (file in files) {
                if (file.name.startsWith("GDL-") && file.name.endsWith(".apk")) {
                    val fileVersion = file.name.removePrefix("GDL-").removeSuffix(".apk")
                    if (!VersionComparator.isNewer(fileVersion, currentVersion)) {
                        file.delete()
                    }
                } else if (file.name.endsWith(".part")) {
                    file.delete()
                }
            }
        }
    }
}
