package com.renx86.gdlapp.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Stores cookie profile metadata: which domain the cookies are for,
 * the WebView User-Agent (must match during downloads!), and whether
 * cookies are enabled.
 */
@Singleton
class CookiePreferences @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val prefs = context.getSharedPreferences("gdl_cookie_prefs", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_LOGGED_SITES = "logged_sites"
        private const val KEY_COOKIE_USER_AGENT = "cookie_user_agent"
        const val COOKIE_FILENAME = "cookies.txt"
    }

    private val _loggedSites = MutableStateFlow(getLoggedSites())
    val loggedSitesFlow: StateFlow<Set<String>> = _loggedSites.asStateFlow()

    /** Defensive copy: never hands out SharedPreferences' internal set instance. */
    fun getLoggedSites(): Set<String> {
        return (prefs.getStringSet(KEY_LOGGED_SITES, emptySet()) ?: emptySet()).toSet()
    }

    fun addLoggedSite(domain: String) {
        setLoggedSites(getLoggedSites() + domain)
    }

    fun removeLoggedSite(domain: String) {
        setLoggedSites(getLoggedSites() - domain)
    }

    fun setLoggedSites(sites: Set<String>) {
        val copy = sites.toSet()
        prefs.edit().putStringSet(KEY_LOGGED_SITES, copy.toMutableSet()).apply()
        _loggedSites.value = copy
    }

    fun getUserAgent(): String? = prefs.getString(KEY_COOKIE_USER_AGENT, null)

    fun setUserAgent(userAgent: String) {
        prefs.edit().putString(KEY_COOKIE_USER_AGENT, userAgent).apply()
    }

    fun clearAll() {
        prefs.edit().clear().apply()
        _loggedSites.value = emptySet()
    }

    /** Returns the path where cookies.txt should be stored */
    fun getCookieFilePath(): String {
        return java.io.File(context.filesDir, COOKIE_FILENAME).absolutePath
    }

    fun refresh() {
        _loggedSites.value = getLoggedSites()
    }
}
