package com.renx86.gdlapp.util

import android.content.Context
import android.net.Uri
import android.webkit.CookieManager
import com.renx86.gdlapp.data.CompressionPreferences
import com.renx86.gdlapp.data.CookieExporter
import com.renx86.gdlapp.data.CookiePreferences
import com.renx86.gdlapp.data.DownloadPreferences
import com.renx86.gdlapp.data.ThemeMode
import com.renx86.gdlapp.data.ThemePreferences
import com.renx86.gdlapp.data.ThemeStyle
import com.renx86.gdlapp.data.db.TrackedCreatorDao
import com.renx86.gdlapp.data.db.TrackedCreatorEntity
import com.renx86.gdlapp.python.GalleryDlBridge
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Settings, saved cookies, and dedup-archive backup.
 *  - v2 format: ZIP (`settings.json` + optional `cookies.txt` + optional `archive.sqlite3`), streamed.
 *  - v1 format (legacy JSON with Base64 archive and optional `cookies.cookie_data`) is still importable.
 */
@Singleton
class BackupManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val themePrefs: ThemePreferences,
    private val cookiePrefs: CookiePreferences,
    private val downloadPrefs: DownloadPreferences,
    private val compPrefs: CompressionPreferences,
    private val bridge: GalleryDlBridge,
    private val trackedCreatorDao: TrackedCreatorDao
) {

    companion object {
        const val CURRENT_BACKUP_VERSION = 2
        private const val SETTINGS_ENTRY = "settings.json"
        private const val COOKIES_ENTRY = "cookies.txt"
        private const val ARCHIVE_ENTRY = "archive.sqlite3"
        private const val MAX_SETTINGS_BYTES = 1024 * 1024
        private const val MAX_COOKIES_BYTES = 2 * 1024 * 1024
        private val SQLITE_MAGIC = "SQLite format 3\u0000".toByteArray(Charsets.ISO_8859_1)

        fun isValidSqliteHeader(bytes: ByteArray): Boolean {
            if (bytes.size < SQLITE_MAGIC.size) return false
            for (i in SQLITE_MAGIC.indices) if (bytes[i] != SQLITE_MAGIC[i]) return false
            return true
        }

        fun isZipMagic(bytes: ByteArray): Boolean =
            bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte() &&
                bytes[2] == 0x03.toByte() && bytes[3] == 0x04.toByte()
    }

    private suspend fun buildSettingsJson(): JSONObject {
        val root = JSONObject()
        root.put("version", CURRENT_BACKUP_VERSION)

        root.put("theme", JSONObject().apply {
            put("theme_mode", themePrefs.getThemeMode().name)
            put("theme_style", themePrefs.getThemeStyle().name)
        })
        root.put("cookies", JSONObject().apply {
            val sitesArray = JSONArray()
            cookiePrefs.getLoggedSites().sorted().forEach { sitesArray.put(it) }
            put("logged_sites", sitesArray)
            cookiePrefs.getUserAgent()?.takeIf { it.isNotBlank() }?.let {
                put("user_agent", it)
            }
        })
        root.put("downloads", JSONObject().apply {
            put("download_path", downloadPrefs.getDownloadPath())
            put("hidden_folder", downloadPrefs.isHiddenFolderEnabled())
            put("deduplication", downloadPrefs.isDeduplicationEnabled())
        })
        root.put("compression", JSONObject().apply {
            put("auto_convert_webp", compPrefs.isAutoConvertEnabled())
            put("webp_quality", compPrefs.getWebpQuality())
            put("keep_original_files", compPrefs.isKeepOriginalEnabled())
        })
        val creatorsArray = JSONArray()
        trackedCreatorDao.getTrackedCreatorsList().forEach { c ->
            creatorsArray.put(JSONObject().apply {
                put("platform", c.platform)
                put("username", c.username)
                put("profile_url", c.profileUrl)
                c.lastSeenPostId?.let { put("last_seen_post_id", it) }
                c.lastSeenPostDate?.let { put("last_seen_post_date", it) }
                put("added_at", c.addedAt)
            })
        }
        root.put("tracked_creators", creatorsArray)
        return root
    }

    private fun checkpointWal(archive: File) {
        var db: android.database.sqlite.SQLiteDatabase? = null
        try {
            db = android.database.sqlite.SQLiteDatabase.openDatabase(
                archive.absolutePath, null, android.database.sqlite.SQLiteDatabase.OPEN_READWRITE
            )
            db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }
        } catch (_: Exception) {
            /* DB might not use WAL, that's fine */
        } finally {
            try { db?.close() } catch (_: Exception) {}
        }
    }

    suspend fun exportBackup(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            val cookieFile = File(context.filesDir, CookiePreferences.COOKIE_FILENAME)
            val savedSites = cookiePrefs.getLoggedSites()
            // If logged sites exist in prefs/WebView but cookies.txt hasn't been materialized yet, export first
            if (savedSites.isNotEmpty() && (!cookieFile.exists() || cookieFile.length() == 0L)) {
                try {
                    CookieExporter.exportAll(savedSites, cookieFile)
                } catch (_: Exception) {
                }
            }

            val settings = buildSettingsJson().toString(2).toByteArray(Charsets.UTF_8)
            val out = context.contentResolver.openOutputStream(uri) ?: return@withContext false
            out.use { raw ->
                ZipOutputStream(BufferedOutputStream(raw)).use { zip ->
                    zip.putNextEntry(ZipEntry(SETTINGS_ENTRY))
                    zip.write(settings)
                    zip.closeEntry()

                    if (cookieFile.exists() && cookieFile.length() > 0L) {
                        zip.putNextEntry(ZipEntry(COOKIES_ENTRY))
                        cookieFile.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                    }

                    bridge.withArchiveLock { archive ->
                        if (archive.exists()) {
                            checkpointWal(archive)
                            zip.putNextEntry(ZipEntry(ARCHIVE_ENTRY))
                            archive.inputStream().use { it.copyTo(zip) }
                            zip.closeEntry()
                        }
                    }
                }
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    private fun readLimited(input: InputStream, limit: Int): ByteArray {
        val bos = ByteArrayOutputStream()
        val buf = ByteArray(8 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n == -1) break
            bos.write(buf, 0, n)
            if (bos.size() > limit) throw java.io.IOException("Backup entry too large")
        }
        return bos.toByteArray()
    }

    suspend fun importBackup(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        val stagedArchive = File.createTempFile("archive_restore_", ".tmp", context.filesDir)
        try {
            stagedArchive.delete()
            var root: JSONObject? = null
            var restoredCookiesTxt: String? = null

            val stream = context.contentResolver.openInputStream(uri) ?: return@withContext false
            stream.use { raw ->
                val input = BufferedInputStream(raw)
                input.mark(8)
                val magic = ByteArray(4)
                val n = input.read(magic)
                input.reset()

                if (n == 4 && isZipMagic(magic)) {
                    ZipInputStream(input).use { zip ->
                        var entry = zip.nextEntry
                        while (entry != null) {
                            when (entry.name) {
                                SETTINGS_ENTRY -> root = JSONObject(String(readLimited(zip, MAX_SETTINGS_BYTES), Charsets.UTF_8))
                                COOKIES_ENTRY -> restoredCookiesTxt = String(readLimited(zip, MAX_COOKIES_BYTES), Charsets.UTF_8)
                                ARCHIVE_ENTRY -> stagedArchive.outputStream().use { zip.copyTo(it) }
                            }
                            zip.closeEntry()
                            entry = zip.nextEntry
                        }
                    }
                } else {
                    // Legacy v1: JSON document with a Base64 encoded archive and optional cookie_data
                    val json = JSONObject(input.reader(Charsets.UTF_8).readText())
                    root = json
                    val archiveB64 = if (json.isNull("archive_sqlite3_base64")) "" else json.optString("archive_sqlite3_base64", "")
                    if (archiveB64.isNotEmpty()) {
                        stagedArchive.outputStream().use { fos ->
                            val chunkSize = 4 * 1024 // multiple of 4 -> valid Base64 chunks
                            var offset = 0
                            while (offset < archiveB64.length) {
                                val end = minOf(offset + chunkSize, archiveB64.length)
                                fos.write(android.util.Base64.decode(archiveB64.substring(offset, end), android.util.Base64.NO_WRAP))
                                offset = end
                            }
                        }
                    }
                }
            }

            val settings = root ?: return@withContext false
            val version = settings.optInt("version", -1)
            if (version !in 1..CURRENT_BACKUP_VERSION) {
                android.util.Log.w("BackupManager", "Unsupported backup version: $version")
                return@withContext false
            }

            // Validate the archive BEFORE touching anything
            if (stagedArchive.exists()) {
                val header = ByteArray(SQLITE_MAGIC.size)
                val read = stagedArchive.inputStream().use { it.read(header) }
                if (read < SQLITE_MAGIC.size || !isValidSqliteHeader(header)) {
                    android.util.Log.w("BackupManager", "Backup archive is not a valid SQLite database")
                    return@withContext false
                }
                bridge.withArchiveLock { live ->
                    File(context.filesDir, "archive.sqlite3-wal").delete()
                    File(context.filesDir, "archive.sqlite3-shm").delete()
                    if (!stagedArchive.renameTo(live)) {
                        stagedArchive.copyTo(live, overwrite = true)
                    }
                }
            }

            applySettings(settings, restoredCookiesTxt)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.printStackTrace()
            false
        } finally {
            stagedArchive.delete()
        }
    }

    private suspend fun applySettings(root: JSONObject, restoredCookiesTxt: String?) {
        root.optJSONObject("theme")?.let { theme ->
            try { themePrefs.setThemeMode(ThemeMode.valueOf(theme.optString("theme_mode", "SYSTEM"))) } catch (_: Exception) {}
            try { themePrefs.setThemeStyle(ThemeStyle.valueOf(theme.optString("theme_style", "CLASSIC"))) } catch (_: Exception) {}
        }

        restoreCookies(root.optJSONObject("cookies"), restoredCookiesTxt)

        root.optJSONObject("downloads")?.let { downloads ->
            downloadPrefs.setHiddenFolderEnabled(downloads.optBoolean("hidden_folder", downloadPrefs.isHiddenFolderEnabled()))
            downloadPrefs.setDeduplicationEnabled(downloads.optBoolean("deduplication", downloadPrefs.isDeduplicationEnabled()))

            val path = downloads.optString("download_path", "")
            val safe = when {
                path.isBlank() -> null
                // SAF folders are only usable if THIS install still holds a persisted write grant
                path.startsWith("content://") -> path.takeIf { downloadPrefs.hasValidSafPermission(it) }
                // Plain paths are only accepted for the public default download folders
                path == DownloadPreferences.getDefaultPath(false) ||
                    path == DownloadPreferences.getDefaultPath(true) -> path
                else -> null
            }
            // null resets to default/onboarding so the user can pick (and grant) a folder again
            downloadPrefs.setDownloadPath(safe)
        }

        root.optJSONObject("compression")?.let { c ->
            compPrefs.setAutoConvertEnabled(c.optBoolean("auto_convert_webp", compPrefs.isAutoConvertEnabled()))
            compPrefs.setWebpQuality(c.optInt("webp_quality", compPrefs.getWebpQuality()))
            compPrefs.setKeepOriginalEnabled(c.optBoolean("keep_original_files", compPrefs.isKeepOriginalEnabled()))
        }

        root.optJSONArray("tracked_creators")?.let { creators ->
            for (i in 0 until creators.length()) {
                val obj = creators.optJSONObject(i) ?: continue
                val platform = obj.optString("platform", "").trim().lowercase()
                val username = obj.optString("username", "").trim()
                val profileUrl = obj.optString("profile_url", "").trim()
                if (platform.isEmpty() || username.isEmpty() || !OriginAndUrlValidator.isValidHttpOrHttpsUrl(profileUrl)) {
                    continue
                }
                val lastSeenId = obj.takeIf { !it.isNull("last_seen_post_id") }
                    ?.optString("last_seen_post_id", "")?.ifBlank { null }
                val lastSeenDate = obj.optLong("last_seen_post_date", 0L).takeIf { it > 0L }
                val addedAt = obj.optLong("added_at", System.currentTimeMillis()).takeIf { it > 0L }
                    ?: System.currentTimeMillis()
                val existing = trackedCreatorDao.findByPlatformAndUsername(platform, username)
                if (existing == null) {
                    trackedCreatorDao.insertCreator(
                        TrackedCreatorEntity(
                            platform = platform,
                            username = username,
                            profileUrl = profileUrl,
                            isTracked = true,
                            isDismissedSuggestion = false,
                            lastSeenPostId = lastSeenId,
                            lastSeenPostDate = lastSeenDate,
                            addedAt = addedAt
                        )
                    )
                } else {
                    trackedCreatorDao.updateCreator(
                        existing.copy(
                            profileUrl = profileUrl,
                            isTracked = true,
                            isDismissedSuggestion = false,
                            lastSeenPostId = existing.lastSeenPostId ?: lastSeenId,
                            lastSeenPostDate = existing.lastSeenPostDate ?: lastSeenDate
                        )
                    )
                }
            }
        }

        themePrefs.refresh()
        downloadPrefs.refresh()
        compPrefs.refresh()
        cookiePrefs.refresh()
    }

    /**
     * Restores saved cookies from either:
     * 1. v2 ZIP `cookies.txt` entry (preferred — preserves WebView & pasted `#HttpOnly_` / `__Host-` cookies),
     * 2. Legacy v1 `cookies.cookie_data` JSON map (`site -> "name=value; ..."`), or
     * 3. Legacy v1 `cookies.logged_sites` (only if the local WebView CookieManager holds cookies for those sites).
     */
    private suspend fun restoreCookies(cookiesJson: JSONObject?, restoredCookiesTxt: String?) {
        val cookieFile = File(context.filesDir, CookiePreferences.COOKIE_FILENAME)
        val jsonSites = linkedSetOf<String>()

        if (cookiesJson != null) {
            val ua = if (cookiesJson.isNull("user_agent")) "" else cookiesJson.optString("user_agent", "")
            if (ua.isNotBlank()) {
                cookiePrefs.setUserAgent(ua)
            }
            val sitesArray = cookiesJson.optJSONArray("logged_sites")
            if (sitesArray != null) {
                for (i in 0 until sitesArray.length()) {
                    val site = sitesArray.optString(i, "").trim()
                    val base = OriginAndUrlValidator.extractRegistrableDomain(site)
                    if (base != null) jsonSites += base
                }
            }
        }

        // 1. v2 ZIP cookies.txt (or inline cookies_txt if present)
        val cookiesText = restoredCookiesTxt
            ?: cookiesJson?.takeIf { !it.isNull("cookies_txt") }?.optString("cookies_txt", "")?.ifBlank { null }
        if (!cookiesText.isNullOrBlank()) {
            val saved = CookieExporter.exportFromPaste(cookiesText, cookieFile)
            if (saved) {
                val domainsFromFile = CookieExporter.extractDomainsFromNetscape(cookiesText)
                val restoredSites = (cookiePrefs.getLoggedSites() + domainsFromFile + jsonSites).toSet()
                if (restoredSites.isNotEmpty()) {
                    cookiePrefs.setLoggedSites(restoredSites)
                }
                seedWebViewFromNetscape(cookiesText)
            }
            return
        }

        // 2. Legacy v1 JSON with `cookie_data` map
        val cookieDataObj = cookiesJson?.optJSONObject("cookie_data")
        if (cookieDataObj != null && cookieDataObj.length() > 0) {
            val legacyMap = linkedMapOf<String, String>()
            val keys = cookieDataObj.keys()
            while (keys.hasNext()) {
                val site = keys.next()
                val raw = if (cookieDataObj.isNull(site)) "" else cookieDataObj.optString(site, "")
                if (raw.isNotBlank()) legacyMap[site] = raw
            }
            if (legacyMap.isNotEmpty()) {
                val exportedBases = CookieExporter.exportFromLegacyCookieMap(legacyMap, cookieFile)
                if (exportedBases.isNotEmpty()) {
                    cookiePrefs.setLoggedSites(cookiePrefs.getLoggedSites() + exportedBases)
                    if (cookieFile.exists()) {
                        seedWebViewFromNetscape(cookieFile.readText())
                    }
                }
            }
            return
        }

        // 3. Legacy v1 JSON with only `logged_sites` (same-device restore where WebView still holds cookies)
        if (jsonSites.isNotEmpty()) {
            val exported = try {
                CookieExporter.exportAll(jsonSites, cookieFile)
            } catch (_: Exception) {
                false
            }
            if (exported) {
                val actualDomains = if (cookieFile.exists()) {
                    CookieExporter.extractDomainsFromNetscape(cookieFile.readText())
                } else jsonSites
                cookiePrefs.setLoggedSites(cookiePrefs.getLoggedSites() + actualDomains)
            }
        }
    }

    /** Seeds WebView's CookieManager from restored Netscape rows so in-app sessions stay signed in too. */
    private suspend fun seedWebViewFromNetscape(netscapeContent: String) {
        val rows = CookieExporter.parseNetscapeRows(netscapeContent)
        if (rows.isEmpty()) return
        withContext(Dispatchers.Main) {
            try {
                val cm = CookieManager.getInstance()
                cm.setAcceptCookie(true)
                val nowSec = System.currentTimeMillis() / 1000L
                for (row in rows) {
                    val host = row.domain.trimStart('.')
                    if (host.isBlank()) continue
                    val url = "https://$host"
                    val sb = StringBuilder("${row.name}=${row.value}; Path=${row.path}")
                    if (row.includeSubdomains && row.domain.startsWith(".")) {
                        sb.append("; Domain=${row.domain}")
                    }
                    val expSec = row.expires.toLongOrNull() ?: 0L
                    if (expSec > nowSec) {
                        val maxAge = (expSec - nowSec).coerceAtMost(34_560_000L)
                        sb.append("; Max-Age=$maxAge")
                    }
                    if (row.secure) sb.append("; Secure")
                    if (row.httpOnly) sb.append("; HttpOnly")
                    cm.setCookie(url, sb.toString())
                }
                cm.flush()
            } catch (e: Exception) {
                android.util.Log.w("BackupManager", "Could not seed WebView cookies on restore", e)
            }
        }
    }
}
