package com.renx86.gdlapp

import com.renx86.gdlapp.data.CookieExporter
import com.renx86.gdlapp.data.CookieSource
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CookieExporterTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun rows(file: File): List<List<String>> =
        file.readLines()
            .filter { it.isNotBlank() && (!it.startsWith("#") || it.startsWith("#HttpOnly_")) }
            .map { it.removePrefix("#HttpOnly_").split("\t") }

    @Test
    fun pasteStartingWithHttpOnlyRowGetsHeaderAndIsAccepted() {
        val file = File(tempFolder.root, "cookies.txt")
        val pasted = "#HttpOnly_.x.com\tTRUE\t/\tTRUE\t2147483647\tauth_token\tabc"
        assertTrue(CookieExporter.exportFromPaste(pasted, file))

        val text = file.readText()
        assertTrue(text.startsWith("# Netscape HTTP Cookie File"))
        assertTrue(text.contains("#HttpOnly_.x.com\tTRUE\t/\tTRUE\t2147483647\tauth_token\tabc"))
    }

    @Test
    fun pasteNormalizesCrLfAndRejectsMalformedRows() {
        val file = File(tempFolder.root, "cookies.txt")
        val crlf = "# Netscape HTTP Cookie File\r\n.example.com\tTRUE\t/\tFALSE\t2147483647\ta\tb\r\n"
        assertTrue(CookieExporter.exportFromPaste(crlf, file))
        assertFalse(file.readText().contains("\r"))

        val bad = File(tempFolder.root, "bad.txt")
        assertFalse(CookieExporter.exportFromPaste(".example.com\tTRUE\t/\tFALSE\ta\tb", bad))
        assertFalse(bad.exists())
        assertFalse(CookieExporter.exportFromPaste("   ", bad))
    }

    @Test
    fun authSubdomainLoginIsScopedToRegistrableDomainAndHostOnlyCookiesStayHostOnly() {
        val file = File(tempFolder.root, "cookies.txt")
        val source = CookieSource { url ->
            when (url) {
                "https://pixiv.net" -> "PHPSESSID=sess1; __Host-token=h1"
                else -> null
            }
        }
        assertTrue(CookieExporter.exportAll(setOf("accounts.pixiv.net"), file, source))

        val parsed = rows(file)
        val session = parsed.first { it[5] == "PHPSESSID" }
        assertEquals(".pixiv.net", session[0])
        assertEquals("TRUE", session[1])

        val hostOnly = parsed.first { it[5] == "__Host-token" }
        assertEquals("pixiv.net", hostOnly[0])
        assertEquals("FALSE", hostOnly[1])
    }

    @Test
    fun emptyExportDoesNotClobberExistingFile() {
        val file = File(tempFolder.root, "cookies.txt")
        val original = "# Netscape HTTP Cookie File\n.keep.com\tTRUE\t/\tTRUE\t2147483647\tk\tv\n"
        file.writeText(original)

        assertFalse(CookieExporter.exportAll(setOf("example.com"), file, CookieSource { null }))
        assertEquals(original, file.readText())
    }

    @Test
    fun webViewExportPreservesPastedCookiesOfOtherDomains() {
        val file = File(tempFolder.root, "cookies.txt")
        file.writeText("# Netscape HTTP Cookie File\n.pasted.org\tTRUE\t/\tTRUE\t2147483647\tp\t1\n")

        val source = CookieSource { url -> if (url == "https://example.com") "sid=abc" else null }
        assertTrue(CookieExporter.exportAll(setOf("example.com"), file, source))

        val parsed = rows(file)
        assertTrue(parsed.any { it[0] == ".pasted.org" && it[5] == "p" })
        assertTrue(parsed.any { it[0] == ".example.com" && it[5] == "sid" })
    }

    @Test
    fun removeDomainRowsDropsAliasDomainsOnly() {
        val file = File(tempFolder.root, "cookies.txt")
        file.writeText(
            "# Netscape HTTP Cookie File\n" +
                ".x.com\tTRUE\t/\tTRUE\t2147483647\ta\t1\n" +
                "#HttpOnly_.twitter.com\tTRUE\t/\tTRUE\t2147483647\tb\t2\n" +
                ".other.com\tTRUE\t/\tTRUE\t2147483647\tc\t3\n"
        )

        assertTrue(CookieExporter.removeDomainRows(file, "x.com"))
        val parsed = rows(file)
        assertEquals(1, parsed.size)
        assertEquals(".other.com", parsed[0][0])
    }

    @Test
    fun exportForSiteReturnsFalseWhenOnlyOtherSitesHaveCookies() {
        val file = File(tempFolder.root, "cookies.txt")
        val source = CookieSource { url ->
            if (url == "https://pixiv.net") "PHPSESSID=existing" else null
        }
        assertFalse(
            CookieExporter.exportForSite(
                requiredDomain = "reddit.com",
                allDomains = setOf("pixiv.net", "reddit.com"),
                outputFile = file,
                cookieSource = source
            )
        )
        assertFalse(file.exists())
    }

    @Test
    fun expiredSiteInWebViewDoesNotWipeItsPersistedCookiesWhenSavingAnotherSite() {
        val file = File(tempFolder.root, "cookies.txt")
        file.writeText("# Netscape HTTP Cookie File\n.pixiv.net\tTRUE\t/\tTRUE\t2147483647\tPHPSESSID\told\n")

        val source = CookieSource { url ->
            if (url == "https://reddit.com") "reddit_session=new" else null
        }
        assertTrue(
            CookieExporter.exportForSite(
                requiredDomain = "reddit.com",
                allDomains = setOf("pixiv.net", "reddit.com"),
                outputFile = file,
                cookieSource = source
            )
        )
        val parsed = rows(file)
        assertTrue("Expired WebView site must retain its persisted rows", parsed.any { it[0] == ".pixiv.net" && it[5] == "PHPSESSID" })
        assertTrue(parsed.any { it[0] == ".reddit.com" && it[5] == "reddit_session" })
    }

    @Test
    fun legacyBackupCookieMapExportsToNetscapeAndParsesBack() {
        val file = File(tempFolder.root, "cookies.txt")
        val legacyMap = mapOf(
            "accounts.pixiv.net" to "PHPSESSID=abc123; __Host-csrf=tok",
            "x.com" to "auth_token=xyz789"
        )
        val domains = CookieExporter.exportFromLegacyCookieMap(legacyMap, file)
        assertEquals(setOf("pixiv.net", "x.com"), domains)

        val rows = CookieExporter.parseNetscapeRows(file.readText())
        assertTrue(rows.any { it.domain == ".pixiv.net" && it.name == "PHPSESSID" && it.value == "abc123" && it.includeSubdomains })
        assertTrue(rows.any { it.domain == "accounts.pixiv.net" && it.name == "__Host-csrf" && !it.includeSubdomains })
        assertTrue(rows.any { it.domain == ".x.com" && it.name == "auth_token" && it.value == "xyz789" })
    }
}
