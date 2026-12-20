package com.renx86.gdlapp.data.update

/**
 * Pure-Kotlin version comparison supporting SemVer (`1.2.3-rc10`, `+build`) and the
 * common PEP 440 spellings used by PyPI (`1.28.0rc1`, `1.28.0.post1`).
 * Non-version strings ("Loading...", "unknown", "error: ...") never compare as newer.
 */
object VersionComparator {

    private enum class Kind { PRE, STABLE, POST }

    private class Parsed(
        val core: List<Int>,
        val kind: Kind,
        val post: Int,
        val pre: List<Any>
    )

    private val VERSION_REGEX = Regex("^(\\d+(?:\\.\\d+)*)(.*)$")
    private val POST_REGEX = Regex("^[._-]?post[._-]?(\\d*)$")
    private val TOKEN_REGEX = Regex("\\d+|[a-z]+")

    private fun parse(raw: String): Parsed? {
        var s = raw.trim().lowercase()
        if (s.startsWith("v")) s = s.substring(1)
        s = s.substringBefore("+").trim()
        val match = VERSION_REGEX.matchEntire(s) ?: return null
        val core = match.groupValues[1].split(".").map { it.toIntOrNull() ?: return null }
        val rest = match.groupValues[2]
        if (rest.isEmpty()) return Parsed(core, Kind.STABLE, 0, emptyList())

        POST_REGEX.matchEntire(rest)?.let {
            return Parsed(core, Kind.POST, it.groupValues[1].toIntOrNull() ?: 0, emptyList())
        }

        val tokens = TOKEN_REGEX.findAll(rest).map { m ->
            m.value.toIntOrNull() ?: m.value
        }.toList()
        if (tokens.isEmpty()) return null
        return Parsed(core, Kind.PRE, 0, tokens)
    }

    private fun preLabelRank(label: String): Int = when (label) {
        "dev" -> 0
        "a", "alpha" -> 1
        "b", "beta" -> 2
        "c", "rc" -> 3
        else -> 4
    }

    private fun comparePre(a: List<Any>, b: List<Any>): Int {
        val n = minOf(a.size, b.size)
        for (i in 0 until n) {
            val x = a[i]
            val y = b[i]
            val c = when {
                x is Int && y is Int -> x.compareTo(y)
                x is Int -> -1 // numeric identifiers sort lower than alphabetic ones
                y is Int -> 1
                else -> {
                    val rx = preLabelRank(x as String)
                    val ry = preLabelRank(y as String)
                    if (rx != ry) rx.compareTo(ry) else x.compareTo(y as String)
                }
            }
            if (c != 0) return c
        }
        return a.size.compareTo(b.size)
    }

    private fun compare(a: Parsed, b: Parsed): Int {
        val maxLen = maxOf(a.core.size, b.core.size)
        for (i in 0 until maxLen) {
            val c = a.core.getOrElse(i) { 0 }.compareTo(b.core.getOrElse(i) { 0 })
            if (c != 0) return c
        }
        if (a.kind != b.kind) return a.kind.compareTo(b.kind)
        return when (a.kind) {
            Kind.STABLE -> 0
            Kind.POST -> a.post.compareTo(b.post)
            Kind.PRE -> comparePre(a.pre, b.pre)
        }
    }

    private val SAFE_TOKEN_REGEX = Regex("^[A-Za-z0-9._+-]{1,64}$")

    /** True if [version] is safe to embed in a file name (no separators / traversal). */
    fun isSafeVersionToken(version: String): Boolean =
        SAFE_TOKEN_REGEX.matches(version) && !version.contains("..")

    fun isNewer(latest: String, current: String): Boolean {
        val l = parse(latest) ?: return false
        val c = parse(current) ?: return false
        return compare(l, c) > 0
    }
}
