package com.renx86.gdlapp.ui

import android.net.http.SslError
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.renx86.gdlapp.data.CookieExporter
import com.renx86.gdlapp.data.CookiePreferences
import com.renx86.gdlapp.ui.theme.*
import com.renx86.gdlapp.util.OriginAndUrlValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun WebViewLoginScreen(
    initialUrl: String,
    cookiePrefs: CookiePreferences,
    onCookiesSaved: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val safeInitialUrl = remember(initialUrl) {
        OriginAndUrlValidator.normalizeHttpsLoginUrl(initialUrl) ?: "https://example.com"
    }

    var currentUrl by remember { mutableStateOf(safeInitialUrl) }
    var canGoBack by remember { mutableStateOf(false) }
    var isPageLoading by remember { mutableStateOf(true) }
    var hasSslError by remember { mutableStateOf(false) }
    var hasCertificate by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    fun handleCancel() {
        if (isSaving) return
        val existingSites = cookiePrefs.getLoggedSites()
        val protectedBases = buildSet {
            for (saved in existingSites) {
                val base = OriginAndUrlValidator.extractRegistrableDomain(saved) ?: continue
                add(base)
                OriginAndUrlValidator.aliasOf(base)?.let { add(it) }
            }
        }

        // Erase transient cookies/storage accumulated during an aborted login without touching saved sites/aliases
        if (protectedBases.isEmpty()) {
            val cm = CookieManager.getInstance()
            cm.removeAllCookies { cm.flush() }
            WebStorage.getInstance().deleteAllData()
        } else {
            val cm = CookieManager.getInstance()
            val expiry = "Expires=Thu, 01 Jan 1970 00:00:00 GMT; Max-Age=0; Path=/"
            val visitedUrls = setOf(currentUrl, safeInitialUrl)
            for (url in visitedUrls) {
                for (origin in OriginAndUrlValidator.candidateCookieOriginsForDomain(url)) {
                    val originHost = origin.removePrefix("https://")
                    val originBase = OriginAndUrlValidator.extractRegistrableDomain(originHost) ?: continue
                    if (originBase in protectedBases) continue
                    val raw = cm.getCookie(origin) ?: continue
                    raw.split(";").mapNotNull { it.trim().substringBefore("=", "").takeIf { n -> n.isNotEmpty() } }
                        .forEach { name ->
                            cm.setCookie(origin, "$name=; $expiry")
                            cm.setCookie(origin, "$name=; Domain=$originHost; $expiry")
                            cm.setCookie(origin, "$name=; Domain=.$originBase; $expiry")
                        }
                }
            }
            cm.flush()
        }
        onCancel()
    }

    BackHandler(enabled = true) {
        if (isSaving) return@BackHandler
        if (canGoBack) {
            webViewRef?.goBack()
        } else {
            handleCancel()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(NeoBackground)
    ) {
        // ---- TOP BAR (edge-to-edge safe with statusBarsPadding) ----
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(NeoTheme.colors.surface)
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { handleCancel() }, enabled = !isSaving) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Cancel login",
                    tint = NeoText
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            val isHttps = currentUrl.startsWith("https://", ignoreCase = true)
            val isSecure = isHttps && !hasSslError && (isPageLoading || hasCertificate)
            Icon(
                imageVector = if (isSecure) Icons.Default.Lock else Icons.Default.LockOpen,
                contentDescription = if (isSecure) "Secure HTTPS connection" else "Not secure",
                tint = if (isSecure) NeoText else NeoPink,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            val displayHost = remember(currentUrl) {
                OriginAndUrlValidator.extractHost(currentUrl) ?: currentUrl
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = displayHost,
                    color = NeoText,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Black,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = currentUrl,
                    color = NeoTextSecondary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        HorizontalDivider(thickness = 3.dp, color = NeoBorder)

        // ---- WEBVIEW ----
        AndroidView(
            factory = { ctx ->
                WebView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        allowFileAccess = false
                        allowContentAccess = false
                        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        loadWithOverviewMode = true
                        useWideViewPort = true
                        setSupportZoom(true)
                        builtInZoomControls = true
                        displayZoomControls = false
                    }

                    // Accept cookies
                    val cookieManager = CookieManager.getInstance()
                    cookieManager.setAcceptCookie(true)
                    cookieManager.setAcceptThirdPartyCookies(this, true)

                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?
                        ): Boolean {
                            val req = request ?: return false
                            if (!req.isForMainFrame) return false
                            val scheme = req.url?.scheme?.lowercase()
                            if (scheme != "https") {
                                Toast.makeText(ctx, "Blocked non-HTTPS navigation", Toast.LENGTH_SHORT).show()
                                return true
                            }
                            return false
                        }

                        override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                            url?.let { currentUrl = it }
                            isPageLoading = true
                            hasSslError = false
                            hasCertificate = false
                            canGoBack = view?.canGoBack() == true
                        }

                        override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                            url?.let { currentUrl = it }
                            canGoBack = view?.canGoBack() == true
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            url?.let { currentUrl = it }
                            isPageLoading = false
                            canGoBack = view?.canGoBack() == true
                            hasCertificate = view?.certificate != null
                        }

                        override fun onReceivedSslError(
                            view: WebView?,
                            handler: SslErrorHandler?,
                            error: SslError?
                        ) {
                            handler?.cancel()
                            val errHost = error?.url?.let { OriginAndUrlValidator.extractHost(it) }
                            val mainHost = OriginAndUrlValidator.extractHost(currentUrl)
                            if (errHost == null || errHost == mainHost) {
                                hasSslError = true
                                hasCertificate = false
                                Toast.makeText(ctx, "Blocked insecure TLS certificate", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                    webChromeClient = WebChromeClient()

                    loadUrl(safeInitialUrl)
                    webViewRef = this
                }
            },
            onRelease = { view ->
                view.webViewClient = WebViewClient()
                view.webChromeClient = null
                view.stopLoading()
                view.clearHistory()
                (view.parent as? ViewGroup)?.removeView(view)
                view.destroy()
                if (webViewRef === view) webViewRef = null
            },
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        )

        HorizontalDivider(thickness = 3.dp, color = NeoBorder)

        // ---- BOTTOM ACTION BAR (edge-to-edge + keyboard safe) ----
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(NeoBackground)
                .navigationBarsPadding()
                .imePadding()
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            NeoButton(
                text = "Cancel",
                onClick = { handleCancel() },
                color = NeoPink,
                enabled = !isSaving,
                modifier = Modifier.weight(1f)
            )

            NeoButton(
                text = if (isSaving) "Saving..." else "Save Cookies",
                onClick = {
                    val webView = webViewRef ?: return@NeoButton
                    val userAgent = webView.settings.userAgentString
                    val host = OriginAndUrlValidator.extractHost(currentUrl)
                    val baseDomain = OriginAndUrlValidator.extractRegistrableDomain(currentUrl)
                    if (baseDomain == null) {
                        Toast.makeText(context, "Invalid site URL. Navigate to a valid HTTPS site first.", Toast.LENGTH_SHORT).show()
                        return@NeoButton
                    }

                    isSaving = true
                    scope.launch {
                        val cookieFile = File(context.filesDir, CookiePreferences.COOKIE_FILENAME)
                        val queryDomains = cookiePrefs.getLoggedSites() + setOfNotNull(baseDomain, host)
                        val success = withContext(Dispatchers.IO) {
                            CookieExporter.exportForSite(baseDomain, queryDomains, cookieFile)
                        }
                        isSaving = false
                        if (success) {
                            cookiePrefs.addLoggedSite(baseDomain)
                            cookiePrefs.setUserAgent(userAgent)
                            Toast.makeText(context, "Cookies saved for $baseDomain", Toast.LENGTH_SHORT).show()
                            onCookiesSaved()
                        } else {
                            Toast.makeText(context, "No cookies found for $baseDomain. Try logging in first.", Toast.LENGTH_SHORT).show()
                        }
                    }
                },
                color = NeoGreen,
                enabled = !isSaving,
                modifier = Modifier.weight(1f)
            )
        }
    }
}
