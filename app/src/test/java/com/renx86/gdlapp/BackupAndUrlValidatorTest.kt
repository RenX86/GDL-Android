package com.renx86.gdlapp

import com.renx86.gdlapp.util.BackupManager
import com.renx86.gdlapp.util.OriginAndUrlValidator
import com.renx86.gdlapp.util.WebPConverter
import org.junit.Assert.*
import org.junit.Test

class BackupAndUrlValidatorTest {

    @Test
    fun httpOrHttpsUrlValidation() {
        assertTrue(OriginAndUrlValidator.isValidHttpOrHttpsUrl("https://example.com/a?b=c"))
        assertTrue(OriginAndUrlValidator.isValidHttpOrHttpsUrl("  HTTP://example.com  "))
        assertTrue(OriginAndUrlValidator.isValidHttpOrHttpsUrl("https://[::1]:8443/path"))
        assertFalse(OriginAndUrlValidator.isValidHttpOrHttpsUrl("https://example.com trailing text"))
        assertFalse(OriginAndUrlValidator.isValidHttpOrHttpsUrl("https://["))
        assertFalse(OriginAndUrlValidator.isValidHttpOrHttpsUrl("javascript:alert(1)"))
        assertFalse(OriginAndUrlValidator.isValidHttpOrHttpsUrl("file:///etc/passwd"))
        assertFalse(OriginAndUrlValidator.isValidHttpOrHttpsUrl("recursive:https://example.com"))
        assertFalse(OriginAndUrlValidator.isValidHttpOrHttpsUrl("https://"))
        assertFalse(OriginAndUrlValidator.isValidHttpOrHttpsUrl("not a url"))
    }

    @Test
    fun loginUrlNormalization() {
        assertEquals("https://example.com", OriginAndUrlValidator.normalizeHttpsLoginUrl("example.com"))
        assertEquals(
            "https://example.com/login",
            OriginAndUrlValidator.normalizeHttpsLoginUrl("HTTPS://example.com/login")
        )
        assertEquals("https://example.com:8443/x", OriginAndUrlValidator.normalizeHttpsLoginUrl("example.com:8443/x"))
        assertNull(OriginAndUrlValidator.normalizeHttpsLoginUrl("http://example.com"))
        assertNull(OriginAndUrlValidator.normalizeHttpsLoginUrl("javascript:alert(1)"))
        assertNull(OriginAndUrlValidator.normalizeHttpsLoginUrl("file:///etc/passwd"))
        assertNull(OriginAndUrlValidator.normalizeHttpsLoginUrl("https://user:pass@example.com"))
        assertNull(OriginAndUrlValidator.normalizeHttpsLoginUrl("   "))
    }

    @Test
    fun registrableDomainExtraction() {
        assertEquals("pixiv.net", OriginAndUrlValidator.extractRegistrableDomain("https://accounts.pixiv.net/login"))
        assertEquals("pixiv.net", OriginAndUrlValidator.extractRegistrableDomain("https://accounts.pixiv.net/login?state=a|b[0]"))
        assertEquals("example.co.uk", OriginAndUrlValidator.extractRegistrableDomain("https://sub.example.co.uk/path"))
        assertEquals("example.com", OriginAndUrlValidator.extractRegistrableDomain("example.com:443/login"))
        assertEquals("x.com", OriginAndUrlValidator.extractRegistrableDomain("www.x.com"))
        assertNull(OriginAndUrlValidator.extractRegistrableDomain("co.uk"))
        assertNull(OriginAndUrlValidator.extractRegistrableDomain("about:blank"))
        assertNull(OriginAndUrlValidator.extractRegistrableDomain("192.168.0.1"))
        assertNull(OriginAndUrlValidator.extractRegistrableDomain("localhost"))
    }

    @Test
    fun cookieOriginsCoverSubdomainsAndAliases() {
        val origins = OriginAndUrlValidator.candidateCookieOriginsForDomain("accounts.pixiv.net")
        assertTrue(origins.contains("https://pixiv.net"))
        assertTrue(origins.contains("https://www.pixiv.net"))
        assertTrue(origins.contains("https://accounts.pixiv.net"))

        val xOrigins = OriginAndUrlValidator.candidateCookieOriginsForDomain("x.com")
        assertTrue(xOrigins.contains("https://twitter.com"))
        assertEquals(origins.size, origins.toSet().size)
    }

    @Test
    fun tallWebtoonStripsAreNotDownsampled() {
        assertEquals(1, WebPConverter.computeSampleSize(1200, 12000))
        // Odd dimension 32767 rounds up to 16384 at sample=2 (>16383 WebP limit), so must choose 4
        assertEquals(4, WebPConverter.computeSampleSize(32767, 100))
        // Over WebP's 16383 per-axis limit it must be downsampled
        assertTrue(WebPConverter.computeSampleSize(1200, 20000) > 1)
        // Over the 32MP decode budget it must be downsampled
        assertTrue(WebPConverter.computeSampleSize(8000, 8000) > 1)
    }

    @Test
    fun sqliteAndZipMagicDetection() {
        val sqlite = "SQLite format 3\u0000".toByteArray(Charsets.ISO_8859_1) + ByteArray(100)
        assertTrue(BackupManager.isValidSqliteHeader(sqlite))
        assertFalse(BackupManager.isValidSqliteHeader("not a database at all".toByteArray()))
        assertFalse(BackupManager.isValidSqliteHeader(ByteArray(3)))

        assertTrue(BackupManager.isZipMagic(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0)))
        assertFalse(BackupManager.isZipMagic("{\"version\":1}".toByteArray()))
    }
}
