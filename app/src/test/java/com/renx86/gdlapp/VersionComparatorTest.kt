package com.renx86.gdlapp

import com.renx86.gdlapp.data.update.VersionComparator
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionComparatorTest {

    @Test
    fun testHigherMajorVersionIsNewer() {
        assertTrue(VersionComparator.isNewer("v1.0.0", "v0.9.9"))
        assertTrue(VersionComparator.isNewer("2.0.0", "1.99.99"))
        assertFalse(VersionComparator.isNewer("1.0.0", "2.0.0"))
    }

    @Test
    fun testHigherMinorVersionIsNewer() {
        assertTrue(VersionComparator.isNewer("v0.3.0", "v0.2.9"))
        assertFalse(VersionComparator.isNewer("v0.2.3", "v0.3.0"))
    }

    @Test
    fun testHigherPatchVersionIsNewer() {
        assertTrue(VersionComparator.isNewer("v0.2.4", "v0.2.3"))
        assertFalse(VersionComparator.isNewer("v0.2.3", "v0.2.4"))
    }

    @Test
    fun testEqualVersionsAreNotNewer() {
        assertFalse(VersionComparator.isNewer("v0.2.3", "v0.2.3"))
        assertFalse(VersionComparator.isNewer("1.0", "1.0"))
    }

    @Test
    fun testStableReleaseIsNewerThanPreReleaseOfSameVersion() {
        // When user is running v0.2.4-dev, the official v0.2.4 release MUST be considered newer!
        assertTrue(VersionComparator.isNewer("v0.2.4", "v0.2.4-dev"))
        assertTrue(VersionComparator.isNewer("0.2.4", "0.2.4-rc1"))
        assertFalse(VersionComparator.isNewer("v0.2.4-dev", "v0.2.4"))
    }

    @Test
    fun testPreReleaseOrdering() {
        assertTrue(VersionComparator.isNewer("v0.2.4-rc2", "v0.2.4-rc1"))
        assertFalse(VersionComparator.isNewer("v0.2.4-rc1", "v0.2.4-rc2"))
    }

    @Test
    fun testOlderCoreWithPreRelease() {
        // v0.2.3 is older than v0.2.4-dev
        assertTrue(VersionComparator.isNewer("v0.2.4-dev", "v0.2.3"))
        assertFalse(VersionComparator.isNewer("v0.2.3", "v0.2.4-dev"))
    }

    @Test
    fun testMultiDigitPreReleaseOrdering() {
        assertTrue(VersionComparator.isNewer("0.2.6-rc10", "0.2.6-rc2"))
        assertFalse(VersionComparator.isNewer("0.2.6-rc2", "0.2.6-rc10"))
    }

    @Test
    fun testPep440PostAndPreReleases() {
        assertTrue(VersionComparator.isNewer("1.28.5.post1", "1.28.5"))
        assertFalse(VersionComparator.isNewer("1.28.5", "1.28.5.post1"))
        assertTrue(VersionComparator.isNewer("1.28.0", "1.28.0rc1"))
        assertFalse(VersionComparator.isNewer("1.28.0rc1", "1.28.0"))
        assertTrue(VersionComparator.isNewer("1.28.0rc2", "1.28.0rc1"))
        assertTrue(VersionComparator.isNewer("1.28.0a1", "1.28.0.dev1"))
        assertFalse(VersionComparator.isNewer("1.28.0.dev1", "1.28.0a1"))
        assertTrue(VersionComparator.isNewer("1.28.0b1", "1.28.0a1"))
        assertTrue(VersionComparator.isNewer("1.28.0rc1", "1.28.0b1"))
    }

    @Test
    fun testBuildMetadataIsIgnored() {
        assertFalse(VersionComparator.isNewer("0.2.5+99", "0.2.5"))
        assertFalse(VersionComparator.isNewer("0.2.5", "0.2.5+99"))
        assertTrue(VersionComparator.isNewer("0.2.6+1", "0.2.5+99"))
    }

    @Test
    fun testNonVersionPlaceholdersNeverCompareAsNewer() {
        assertFalse(VersionComparator.isNewer("1.28.5", "Loading..."))
        assertFalse(VersionComparator.isNewer("1.28.5", "unknown"))
        assertFalse(VersionComparator.isNewer("1.28.5", "error: boom"))
        assertFalse(VersionComparator.isNewer("unknown", "1.0.0"))
        assertFalse(VersionComparator.isNewer("", "1.0.0"))
    }

    @Test
    fun testSafeVersionToken() {
        assertTrue(VersionComparator.isSafeVersionToken("1.28.5"))
        assertTrue(VersionComparator.isSafeVersionToken("v0.2.5-rc1"))
        assertFalse(VersionComparator.isSafeVersionToken("1.0/../../pwn"))
        assertFalse(VersionComparator.isSafeVersionToken("1.0..2"))
        assertFalse(VersionComparator.isSafeVersionToken("a\\b"))
        assertFalse(VersionComparator.isSafeVersionToken(""))
    }
}
