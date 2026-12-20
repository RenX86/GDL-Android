package com.renx86.gdlapp.util

import java.net.URI
import java.util.Locale

data class ResolvedCreator(
    val platform: String,
    val username: String,
    val profileUrl: String
)

enum class SupportedPlatform(
    val id: String,
    val label: String,
    val shortBadge: String,
    val loginUrl: String,
    val handlePlaceholder: String
) {
    INSTAGRAM("instagram", "Instagram", "IG", "https://www.instagram.com/accounts/login/", "@username"),
    TWITTER("twitter", "X / Twitter", "X", "https://x.com/i/flow/login", "@handle"),
    PIXIV("pixiv", "Pixiv", "PX", "https://accounts.pixiv.net/login", "user ID (e.g. 12345)"),
    TIKTOK("tiktok", "TikTok", "TT", "https://www.tiktok.com/login", "@username"),
    REDDIT("reddit", "Reddit", "RD", "https://www.reddit.com/login/", "username"),
    BLUESKY("bluesky", "Bluesky", "BS", "https://bsky.app/", "handle.bsky.social"),
    PINTEREST("pinterest", "Pinterest", "PN", "https://www.pinterest.com/login/", "username"),
    TUMBLR("tumblr", "Tumblr", "TB", "https://www.tumblr.com/login", "blogname"),
    ARTSTATION("artstation", "ArtStation", "AS", "https://www.artstation.com/users/sign_in", "username"),
    DEVIANTART("deviantart", "DeviantArt", "DA", "https://www.deviantart.com/users/login", "username");

    companion object {
        fun fromId(id: String): SupportedPlatform? =
            entries.firstOrNull { it.id.equals(id.trim(), ignoreCase = true) }

        fun shortBadgeFor(platform: String): String =
            fromId(platform)?.shortBadge ?: platform.trim().take(2).uppercase(Locale.US).ifEmpty { "??" }

        fun labelFor(platform: String): String =
            fromId(platform)?.label ?: platform.replaceFirstChar { it.uppercase(Locale.US) }

        fun loginUrlFor(platform: String): String? = fromId(platform)?.loginUrl
    }
}

/**
 * Pure-JVM helper for resolving creator handles and profile URLs across major platforms.
 */
object CreatorUrlResolver {

    private val INSTAGRAM_RESERVED = setOf(
        "p", "reel", "reels", "tv", "stories", "explore", "accounts", "direct", "about", "developer", "legal"
    )
    private val TWITTER_RESERVED = setOf(
        "home", "explore", "notifications", "messages", "i", "search", "settings", "compose", "intent", "hashtag", "login"
    )
    private val PINTEREST_RESERVED = setOf(
        "pin", "ideas", "today", "search", "explore", "login", "settings", "business", "about"
    )
    private val ARTSTATION_RESERVED = setOf(
        "artwork", "projects", "blogs", "jobs", "learning", "marketplace", "prints", "channels", "users", "search"
    )

    fun buildProfileUrl(platform: SupportedPlatform, rawHandle: String): ResolvedCreator? {
        val cleaned = rawHandle.trim().removePrefix("@").trim().trimEnd('/')
        if (cleaned.isEmpty() || cleaned.any { it.isWhitespace() || it == '/' || it == '?' || it == '#' }) {
            return null
        }
        val url = when (platform) {
            SupportedPlatform.INSTAGRAM -> "https://www.instagram.com/$cleaned/"
            SupportedPlatform.TWITTER -> "https://x.com/$cleaned"
            SupportedPlatform.PIXIV -> {
                if (!cleaned.all { it.isDigit() }) return null
                "https://www.pixiv.net/users/$cleaned"
            }
            SupportedPlatform.TIKTOK -> "https://www.tiktok.com/@$cleaned"
            SupportedPlatform.REDDIT -> "https://www.reddit.com/user/${cleaned.removePrefix("u/")}/"
            SupportedPlatform.BLUESKY -> {
                val handle = if ('.' in cleaned) cleaned else "$cleaned.bsky.social"
                "https://bsky.app/profile/$handle"
            }
            SupportedPlatform.PINTEREST -> "https://www.pinterest.com/$cleaned/"
            SupportedPlatform.TUMBLR -> "https://$cleaned.tumblr.com/"
            SupportedPlatform.ARTSTATION -> "https://www.artstation.com/$cleaned"
            SupportedPlatform.DEVIANTART -> "https://www.deviantart.com/$cleaned"
        }
        val normalizedUser = when (platform) {
            SupportedPlatform.REDDIT -> cleaned.removePrefix("u/")
            SupportedPlatform.BLUESKY -> if ('.' in cleaned) cleaned else "$cleaned.bsky.social"
            else -> cleaned
        }
        return ResolvedCreator(platform.id, normalizedUser, url)
    }

    /**
     * Resolves a profile URL (or a user-scoped post URL such as x.com/user/status/123 or
     * tiktok.com/@user/video/123) into a canonical [ResolvedCreator].
     * For unknown platforms with a valid HTTP(S) URL, returns a generic creator entry so any
     * gallery-dl-supported creator URL can still be tracked.
     */
    fun resolveFromUrl(rawUrl: String): ResolvedCreator? {
        val trimmed = rawUrl.trim()
        if (!OriginAndUrlValidator.isValidHttpOrHttpsUrl(trimmed)) return null

        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return null
        }
        val host = uri.host?.lowercase(Locale.US)?.removePrefix("www.")?.removePrefix("m.")?.removePrefix("mobile.")
            ?: return null
        val segments = (uri.path ?: "")
            .split('/')
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        when {
            host == "instagram.com" -> {
                val first = segments.firstOrNull() ?: return null
                if (first.equals("stories", ignoreCase = true) && segments.size >= 2) {
                    val user = segments[1]
                    if (user.isNotEmpty() && !user.equals("highlights", ignoreCase = true)) {
                        return ResolvedCreator("instagram", user, "https://www.instagram.com/$user/")
                    }
                    return null
                }
                if (first.lowercase(Locale.US) in INSTAGRAM_RESERVED) return null
                return ResolvedCreator("instagram", first, "https://www.instagram.com/$first/")
            }

            host == "x.com" || host == "twitter.com" || host == "fxtwitter.com" || host == "vxtwitter.com" || host == "fixupx.com" -> {
                val first = segments.firstOrNull() ?: return null
                if (first.lowercase(Locale.US) in TWITTER_RESERVED) return null
                return ResolvedCreator("twitter", first, "https://x.com/$first")
            }

            host == "tiktok.com" -> {
                val first = segments.firstOrNull() ?: return null
                if (!first.startsWith("@") || first.length <= 1) return null
                val user = first.removePrefix("@")
                return ResolvedCreator("tiktok", user, "https://www.tiktok.com/@$user")
            }

            host == "pixiv.net" -> {
                // /users/12345 or /en/users/12345
                val usersIdx = segments.indexOfFirst { it.equals("users", ignoreCase = true) }
                if (usersIdx >= 0 && usersIdx + 1 < segments.size) {
                    val uid = segments[usersIdx + 1]
                    if (uid.all { it.isDigit() } && uid.isNotEmpty()) {
                        return ResolvedCreator("pixiv", uid, "https://www.pixiv.net/users/$uid")
                    }
                }
                return null
            }

            host == "reddit.com" || host == "old.reddit.com" -> {
                if (segments.size >= 2 && (segments[0].equals("user", true) || segments[0].equals("u", true))) {
                    val user = segments[1]
                    return ResolvedCreator("reddit", user, "https://www.reddit.com/user/$user/")
                }
                return null
            }

            host == "bsky.app" -> {
                if (segments.size >= 2 && segments[0].equals("profile", true)) {
                    val handle = segments[1]
                    return ResolvedCreator("bluesky", handle, "https://bsky.app/profile/$handle")
                }
                return null
            }

            host == "pinterest.com" || host.startsWith("pinterest.") -> {
                val first = segments.firstOrNull() ?: return null
                if (first.lowercase(Locale.US) in PINTEREST_RESERVED) return null
                return ResolvedCreator("pinterest", first, "https://www.pinterest.com/$first/")
            }

            host.endsWith(".tumblr.com") -> {
                val blog = host.removeSuffix(".tumblr.com")
                if (blog.isNotEmpty() && blog != "www" && '.' !in blog) {
                    return ResolvedCreator("tumblr", blog, "https://$blog.tumblr.com/")
                }
                return null
            }

            host == "tumblr.com" -> {
                val first = segments.firstOrNull() ?: return null
                if (first.lowercase(Locale.US) !in setOf("blog", "tagged", "search", "explore", "login", "dashboard")) {
                    return ResolvedCreator("tumblr", first, "https://$first.tumblr.com/")
                }
                return null
            }

            host == "artstation.com" -> {
                val first = segments.firstOrNull() ?: return null
                if (first.lowercase(Locale.US) in ARTSTATION_RESERVED) return null
                return ResolvedCreator("artstation", first, "https://www.artstation.com/$first")
            }

            host == "deviantart.com" -> {
                val first = segments.firstOrNull() ?: return null
                if (first.lowercase(Locale.US) in setOf("tag", "search", "topic", "users", "popular", "watch")) return null
                return ResolvedCreator("deviantart", first, "https://www.deviantart.com/$first")
            }

            else -> {
                val platform = OriginAndUrlValidator.extractRegistrableDomain(host)
                    ?.substringBefore('.')
                    ?.ifBlank { host }
                    ?: host
                val username = segments.lastOrNull()?.removePrefix("@")?.take(40) ?: host
                return ResolvedCreator(platform, username, trimmed)
            }
        }
    }

    /**
     * Stricter version used by HistoryScreen: only returns a [ResolvedCreator] when the URL
     * belongs to a known platform AND unmistakably identifies a creator (not e.g. instagram.com/p/ABC).
     */
    fun resolveKnownCreatorFromUrl(rawUrl: String): ResolvedCreator? {
        val resolved = resolveFromUrl(rawUrl) ?: return null
        return if (SupportedPlatform.fromId(resolved.platform) != null) resolved else null
    }
}
