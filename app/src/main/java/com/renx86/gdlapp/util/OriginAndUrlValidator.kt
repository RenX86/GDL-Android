package com.renx86.gdlapp.util

import java.net.URI

/**
 * Pure-JVM URL / origin helpers (no android.* dependencies so they are unit-testable).
 * Uses structured parsing instead of prefix / substring checks.
 */
object OriginAndUrlValidator {

    private val HTTP_URL_REGEX = Regex("^(https?)://([^\\s/?#]+)", RegexOption.IGNORE_CASE)
    private val SCHEME_LIKE_REGEX = Regex("^[A-Za-z][A-Za-z0-9+.-]*:(?!\\d+(/|$))")
    private val HOST_REGEX = Regex("^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)*$")
    private val IPV4_REGEX = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")

    /** Multi-label public suffixes that need three labels to form a registrable domain. */
    private val MULTI_LABEL_SUFFIXES = setOf(
        "co.uk", "org.uk", "ac.uk", "gov.uk", "me.uk", "ltd.uk", "plc.uk",
        "com.au", "net.au", "org.au", "edu.au", "gov.au",
        "co.jp", "ne.jp", "or.jp", "ac.jp", "go.jp",
        "com.br", "net.br", "org.br",
        "com.cn", "net.cn", "org.cn", "gov.cn",
        "co.kr", "or.kr", "ne.kr",
        "co.in", "net.in", "org.in",
        "com.tw", "org.tw", "net.tw",
        "com.hk", "org.hk",
        "co.nz", "net.nz", "org.nz",
        "co.za", "com.mx", "com.tr", "com.sg", "com.ar", "co.id", "co.th",
        "github.io", "gitlab.io", "blogspot.com", "herokuapp.com", "netlify.app", "pages.dev", "vercel.app"
    )

    private val DOMAIN_ALIASES = mapOf(
        "x.com" to "twitter.com",
        "twitter.com" to "x.com"
    )

    /** True for `http://` / `https://` URLs with no embedded whitespace and a valid non-blank host. */
    fun isValidHttpOrHttpsUrl(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return false
        val match = HTTP_URL_REGEX.find(trimmed) ?: return false
        val authority = match.groupValues[2].substringAfterLast('@')
        val host = if (authority.startsWith("[")) {
            val closeIdx = authority.indexOf(']')
            if (closeIdx <= 1) return false
            authority.substring(1, closeIdx)
        } else {
            authority.substringBefore(':')
        }
        return host.isNotBlank()
    }

    /**
     * Normalises user-typed login URLs: adds `https://` to bare hosts and rejects every scheme
     * except https (http, javascript:, file:, content:, data:, intent: ...), credentials in the URL
     * and blank hosts.
     */
    fun normalizeHttpsLoginUrl(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return null

        val candidate = when {
            trimmed.contains("://") -> trimmed
            SCHEME_LIKE_REGEX.containsMatchIn(trimmed) -> return null
            else -> "https://$trimmed"
        }
        val uri = try {
            URI(candidate)
        } catch (_: Exception) {
            return null
        }
        if (!"https".equals(uri.scheme, ignoreCase = true)) return null
        if (uri.host.isNullOrBlank() || uri.userInfo != null) return null
        return "https://" + candidate.substringAfter("://")
    }

    /**
     * Extracts the lowercase hostname from a URL or bare host.
     * Falls back to authority slicing if `java.net.URI` rejects unescaped query/fragment chars
     * (common in OAuth redirects containing `[`, `]`, `{`, `}`, `|`).
     */
    fun extractHost(urlOrHost: String): String? {
        val trimmed = urlOrHost.trim()
        if (trimmed.isEmpty()) return null
        val host = if (trimmed.contains("://")) {
            try {
                URI(trimmed).host
            } catch (_: Exception) {
                trimmed.substringAfter("://")
                    .substringBefore('/')
                    .substringBefore('?')
                    .substringBefore('#')
                    .substringAfterLast('@')
                    .substringBefore(':')
            }
        } else {
            if (SCHEME_LIKE_REGEX.containsMatchIn(trimmed)) return null
            trimmed.substringBefore('/')
                .substringBefore('?')
                .substringBefore('#')
                .substringAfterLast('@')
                .substringBefore(':')
        } ?: return null

        val cleaned = host.lowercase().trimStart('.').trimEnd('.')
        return cleaned.takeIf { it.isNotEmpty() && HOST_REGEX.matches(it) }
    }

    /** `accounts.pixiv.net` -> `pixiv.net`, `a.b.example.co.uk` -> `example.co.uk`, `co.uk` -> null. */
    fun extractRegistrableDomain(urlOrHost: String): String? {
        val host = extractHost(urlOrHost) ?: return null
        if (IPV4_REGEX.matches(host)) return null
        val labels = host.split('.')
        if (labels.size < 2) return null

        val lastTwo = labels.takeLast(2).joinToString(".")
        if (lastTwo in MULTI_LABEL_SUFFIXES) {
            return if (labels.size >= 3) labels.takeLast(3).joinToString(".") else null
        }
        return lastTwo
    }

    /** HTTPS origins to query the WebView CookieManager with for a saved site / login host. */
    fun candidateCookieOriginsForDomain(domainOrHost: String): List<String> {
        val host = extractHost(domainOrHost) ?: return emptyList()
        val base = extractRegistrableDomain(host) ?: return emptyList()
        val origins = linkedSetOf<String>()
        fun addBase(b: String, includeAuth: Boolean) {
            origins += "https://$b"
            origins += "https://www.$b"
            if (includeAuth) origins += "https://accounts.$b"
        }
        addBase(base, true)
        if (host != base) origins += "https://$host"
        DOMAIN_ALIASES[base]?.let { addBase(it, false) }
        return origins.toList()
    }

    /** Alias registrable domain (x.com <-> twitter.com), if any. */
    fun aliasOf(registrableDomain: String): String? = DOMAIN_ALIASES[registrableDomain]
}
