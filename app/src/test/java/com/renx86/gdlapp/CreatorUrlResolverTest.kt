package com.renx86.gdlapp

import com.renx86.gdlapp.data.CreatorTrackingRepository
import com.renx86.gdlapp.util.CreatorUrlResolver
import com.renx86.gdlapp.util.SupportedPlatform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CreatorUrlResolverTest {

    @Test
    fun buildProfileUrl_handlesMajorPlatformsAndSanitizesHandles() {
        val ig = CreatorUrlResolver.buildProfileUrl(SupportedPlatform.INSTAGRAM, "@john_doe")
        assertNotNull(ig)
        assertEquals("instagram", ig!!.platform)
        assertEquals("john_doe", ig.username)
        assertEquals("https://www.instagram.com/john_doe/", ig.profileUrl)

        val bsky = CreatorUrlResolver.buildProfileUrl(SupportedPlatform.BLUESKY, "@artist")
        assertNotNull(bsky)
        assertEquals("artist.bsky.social", bsky!!.username)
        assertEquals("https://bsky.app/profile/artist.bsky.social", bsky.profileUrl)

        assertNull(CreatorUrlResolver.buildProfileUrl(SupportedPlatform.PIXIV, "not_numeric"))
        val pixiv = CreatorUrlResolver.buildProfileUrl(SupportedPlatform.PIXIV, "123456")
        assertNotNull(pixiv)
        assertEquals("https://www.pixiv.net/users/123456", pixiv!!.profileUrl)

        assertNull(CreatorUrlResolver.buildProfileUrl(SupportedPlatform.TWITTER, "bad handle"))
    }

    @Test
    fun resolveFromUrl_parsesProfilesAndUserScopedPostUrls() {
        val igProfile = CreatorUrlResolver.resolveFromUrl("https://www.instagram.com/_art_by_kai_/")
        assertEquals("instagram", igProfile?.platform)
        assertEquals("_art_by_kai_", igProfile?.username)

        val igStory = CreatorUrlResolver.resolveFromUrl("https://www.instagram.com/stories/john_doe/123456789/")
        assertEquals("instagram", igStory?.platform)
        assertEquals("john_doe", igStory?.username)
        assertEquals("https://www.instagram.com/john_doe/", igStory?.profileUrl)

        val xPost = CreatorUrlResolver.resolveFromUrl("https://x.com/artist_x/status/1849302948573920123")
        assertEquals("twitter", xPost?.platform)
        assertEquals("artist_x", xPost?.username)
        assertEquals("https://x.com/artist_x", xPost?.profileUrl)

        val ttVideo = CreatorUrlResolver.resolveFromUrl("https://www.tiktok.com/@creator_tt/video/7392817263544123456")
        assertEquals("tiktok", ttVideo?.platform)
        assertEquals("creator_tt", ttVideo?.username)
        assertEquals("https://www.tiktok.com/@creator_tt", ttVideo?.profileUrl)

        val pixiv = CreatorUrlResolver.resolveFromUrl("https://www.pixiv.net/en/users/987654/artworks")
        assertEquals("pixiv", pixiv?.platform)
        assertEquals("987654", pixiv?.username)
        assertEquals("https://www.pixiv.net/users/987654", pixiv?.profileUrl)

        val tumblr = CreatorUrlResolver.resolveFromUrl("https://coolblog.tumblr.com/post/12345")
        assertEquals("tumblr", tumblr?.platform)
        assertEquals("coolblog", tumblr?.username)
    }

    @Test
    fun resolveFromUrl_rejectsReservedNonCreatorPathsAndBadSchemes() {
        assertNull(CreatorUrlResolver.resolveFromUrl("https://www.instagram.com/p/C8xK9pQ2XyZ/"))
        assertNull(CreatorUrlResolver.resolveFromUrl("https://www.instagram.com/reel/D3mN7vX1AbC/"))
        assertNull(CreatorUrlResolver.resolveFromUrl("https://x.com/explore"))
        assertNull(CreatorUrlResolver.resolveFromUrl("https://www.pixiv.net/artworks/123456"))
        assertNull(CreatorUrlResolver.resolveFromUrl("javascript:alert(1)"))
        assertNull(CreatorUrlResolver.resolveFromUrl("file:///etc/passwd"))
    }

    @Test
    fun resolveKnownCreatorFromUrl_distinguishesKnownVsGenericSites() {
        assertNotNull(CreatorUrlResolver.resolveKnownCreatorFromUrl("https://x.com/artist_x/status/123"))
        assertNull(CreatorUrlResolver.resolveKnownCreatorFromUrl("https://example.org/gallery/123"))
        // Generic URL still allowed in resolveFromUrl so users can manually track any gallery-dl site
        assertNotNull(CreatorUrlResolver.resolveFromUrl("https://example.org/artist_page"))
    }

    @Test
    fun errorClassifiers_detectAuthAndRateLimitMessages() {
        assertTrue(CreatorTrackingRepository.isAuthError("Authentication required or failed"))
        assertTrue(CreatorTrackingRepository.isAuthError("HTTP 401 Unauthorized"))
        assertTrue(CreatorTrackingRepository.isAuthError("Site challenge or CAPTCHA required"))
        assertFalse(CreatorTrackingRepository.isAuthError("Network timeout"))

        assertTrue(CreatorTrackingRepository.isRateLimitError("429 Too Many Requests"))
        assertTrue(CreatorTrackingRepository.isRateLimitError("Rate limit exceeded"))
        assertFalse(CreatorTrackingRepository.isRateLimitError("Not found"))
    }
}
