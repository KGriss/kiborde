package dev.kiborde.feature.browser

import android.annotation.SuppressLint
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.net.http.SslError
import android.os.Handler
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import org.json.JSONTokener
import kotlin.math.abs

/** What a long press on the page found. */
data class PageTarget(val url: String, val isImage: Boolean)

/**
 * Owns the [WebView] of a panel and its observable state: one for the mini browser ([get]), another
 * for the image search ([forImages]), so that neither takes the page of the other.
 *
 * Lifecycle: the WebView is created lazily on first display and survives the panel being
 * closed (so the page is still there when the user comes back). Once the panel has been
 * hidden for [DESTROY_DELAY_MS], or when the system is low on memory, it is destroyed (and the
 * last URL remembered so the page reloads on demand). All calls are on the main thread.
 *
 * A page inside the keyboard's own window never gets the system keyboard: after each tap the
 * session looks whether a text field took the focus ([onFieldFocus]) and [PageEditor] then types
 * into it with [PageScript].
 */
class BrowserSession private constructor(private val appContext: Context) {

    var url by mutableStateOf("")
        private set
    var title by mutableStateOf("")
        private set
    var progress by mutableIntStateOf(100)
        private set
    var loading by mutableStateOf(false)
        private set
    var canGoBack by mutableStateOf(false)
        private set
    var canGoForward by mutableStateOf(false)
        private set
    var error: String? by mutableStateOf(null)
        private set

    /** Changes when the panel must ask for a new WebView, the one on screen being dead. */
    var generation by mutableIntStateOf(0)
        private set

    /** Image or link under the finger after a long press, waiting for the user's choice. */
    var target: PageTarget? by mutableStateOf(null)

    /** Receives short messages for the user (set by the panel while it is visible). */
    var onMessage: (String) -> Unit = {}

    /** Told whether the page's focused element accepts text, after a tap or a page change. */
    var onFieldFocus: (Boolean) -> Unit = {}

    /** Called each time the finger leaves the page. */
    var onTouchEnd: () -> Unit = {}

    private var webView: WebView? = null
    private var createdDark = false
    private var lastUrl: String? by mutableStateOf(null)
    /** Last page asked for: the address bar, a link or a redirection. */
    private var requested: String? = null
    private val handler = Handler(Looper.getMainLooper())
    private val destroyRunnable = Runnable { destroy() }
    private var attached = false
        set(value) {
            field = value
            if (value) onScreen += this else onScreen -= this
        }
    private val checkField = Runnable {
        webView?.evaluateJavascript(PageScript.call("check")) { if (attached) onFieldFocus(it == "true") }
    }

    private val memoryCallbacks = object : ComponentCallbacks2 {
        override fun onTrimMemory(level: Int) {
            if (!attached && level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) destroy()
        }

        override fun onConfigurationChanged(newConfig: Configuration) = Unit
        override fun onLowMemory() {
            if (!attached) destroy()
        }
    }

    init {
        appContext.registerComponentCallbacks(memoryCallbacks)
    }

    /** True when the page has nothing loaded yet (the panel then loads the home page). */
    val isBlank: Boolean get() = lastUrl.isNullOrBlank() && url.isBlank()

    /**
     * Returns the WebView (creating it if needed), detached from any parent and resumed. An empty
     * view when the system has none to give: Android System WebView is disabled, or being updated.
     */
    fun obtain(dark: Boolean): View {
        handler.removeCallbacks(destroyRunnable)
        if (webView != null && createdDark != dark) {
            // The WebView's color scheme is fixed at creation: recreate it, keeping the page.
            val keep = url.ifBlank { lastUrl.orEmpty() }
            destroy()
            lastUrl = keep
        }
        val wv = webView ?: createOrNull(dark)?.also { webView = it; createdDark = dark } ?: return View(appContext)
        (wv.parent as? ViewGroup)?.removeView(wv)
        wv.onResume()
        wv.resumeTimers()
        attached = true
        if (wv.url == null && !lastUrl.isNullOrBlank()) {
            wv.loadUrl(lastUrl!!)
        }
        return wv
    }

    /** The panel left the screen: park the WebView, destroy it later if nobody comes back. */
    fun detach() {
        attached = false
        handler.removeCallbacks(checkField)
        webView?.let {
            (it.parent as? ViewGroup)?.removeView(it)
            it.onPause()
            if (onScreen.isEmpty()) it.pauseTimers() // Of every WebView of the app.
        }
        target = null
        handler.removeCallbacks(destroyRunnable)
        handler.postDelayed(destroyRunnable, DESTROY_DELAY_MS)
    }

    fun destroy() {
        handler.removeCallbacks(destroyRunnable)
        val wv = webView ?: return
        lastUrl = url.ifBlank { lastUrl }
        webView = null
        attached = false
        onFieldFocus(false)
        (wv.parent as? ViewGroup)?.removeView(wv)
        wv.stopLoading()
        wv.webChromeClient = null
        wv.setOnLongClickListener(null)
        wv.removeAllViews()
        wv.destroy()
        loading = false
        progress = 100
        canGoBack = false
        canGoForward = false
    }

    fun load(url: String) {
        requested = url
        error = null
        lastUrl = url
        webView?.loadUrl(url) ?: generation++
    }

    fun reload() {
        error = null
        val wv = webView
        if (wv == null) generation++ else if (wv.url != null) wv.reload() else lastUrl?.let(wv::loadUrl)
    }

    fun stop() = webView?.stopLoading() ?: Unit
    fun goBack() { error = null; webView?.goBack() }
    fun goForward() { error = null; webView?.goForward() }

    /** Page text selection, or null when nothing is selected. */
    fun selection(callback: (String?) -> Unit) {
        val wv = webView ?: return callback(null)
        wv.evaluateJavascript("(function(){return window.getSelection().toString();})()") { raw ->
            callback(JsResult.decodeString(raw)?.trim()?.takeIf { it.isNotEmpty() })
        }
    }

    /** Result of [script], an expression whose value is a string; null when it has none. */
    fun evaluate(script: String, callback: (String?) -> Unit) {
        val wv = webView ?: return callback(null)
        wv.evaluateJavascript(script) { callback(JsResult.decodeString(it)) }
    }

    // ------------------------------------------------------------------ typing in the page

    /** Runs a [PageScript] operation on the focused field. */
    fun editField(operation: String, argument: Any? = null) {
        webView?.evaluateJavascript(PageScript.call(operation, argument), null)
    }

    /** Takes the focus away from the page's field and gives the keys back to the app. */
    fun leaveField() {
        editField("blur")
        onFieldFocus(false)
    }

    /** After a tap (not a scroll), once the page had time to move its focus. */
    @SuppressLint("ClickableViewAccessibility")
    private fun watchTaps(wv: WebView) {
        val slop = ViewConfiguration.get(appContext).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        wv.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y }
                MotionEvent.ACTION_UP -> {
                    onTouchEnd()
                    if (abs(e.x - downX) <= slop && abs(e.y - downY) <= slop) {
                        handler.removeCallbacks(checkField)
                        for (delay in FIELD_CHECK_DELAYS_MS) handler.postDelayed(checkField, delay)
                    }
                }
            }
            false
        }
    }

    // ------------------------------------------------------------------ creation

    private fun createOrNull(dark: Boolean): WebView? = try {
        create(dark)
    } catch (e: RuntimeException) {
        error = "Le navigateur du système (Android System WebView) est indisponible."
        null
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun create(dark: Boolean): WebView {
        val themed = ContextThemeWrapper(
            appContext,
            if (dark) android.R.style.Theme_Material else android.R.style.Theme_Material_Light,
        )
        val wv = WebView(themed)
        configure(wv.settings, dark)
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(wv, false)
        }
        wv.webViewClient = client
        wv.webChromeClient = chrome
        watchTaps(wv)
        wv.setDownloadListener { _, _, _, _, _ -> onMessage("Les téléchargements ne sont pas pris en charge ici.") }
        wv.setOnLongClickListener {
            val hit = wv.hitTestResult
            val extra = hit.extra
            when (hit.type) {
                WebView.HitTestResult.IMAGE_TYPE, WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE ->
                    if (extra != null && (extra.startsWith("http") || extra.startsWith("data:image/"))) {
                        target = PageTarget(extra, isImage = true); true
                    } else false
                WebView.HitTestResult.SRC_ANCHOR_TYPE ->
                    if (extra != null && extra.startsWith("http")) {
                        target = PageTarget(extra, isImage = false); true
                    } else false
                else -> false
            }
        }
        return wv
    }

    @Suppress("DEPRECATION")
    private fun configure(s: WebSettings, dark: Boolean) {
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.allowFileAccess = false
        s.allowContentAccess = false
        s.allowFileAccessFromFileURLs = false
        s.allowUniversalAccessFromFileURLs = false
        s.setSupportMultipleWindows(false)
        s.setGeolocationEnabled(false)
        s.javaScriptCanOpenWindowsAutomatically = false
        s.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        s.mediaPlaybackRequiresUserGesture = true
        s.builtInZoomControls = true
        s.displayZoomControls = false
        s.useWideViewPort = true
        s.loadWithOverviewMode = true
        // Sites such as Google refuse embedded WebViews: drop the "; wv" marker like Chrome does.
        s.userAgentString = s.userAgentString.replace("; wv", "")
        if (WebViewFeature.isFeatureSupported(WebViewFeature.SAFE_BROWSING_ENABLE)) {
            WebSettingsCompat.setSafeBrowsingEnabled(s, true)
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(s, dark)
        } else if (WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK)) {
            WebSettingsCompat.setForceDark(
                s,
                if (dark) WebSettingsCompat.FORCE_DARK_ON else WebSettingsCompat.FORCE_DARK_OFF,
            )
        }
    }

    private val client = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (request.isForMainFrame) requested = request.url.toString()
            val scheme = request.url.scheme?.lowercase()
            // http(s) stays in the page; intent:, market:, tel:, file:... are refused.
            val refused = scheme != "http" && scheme != "https"
            if (refused && request.hasGesture()) onMessage("Ce lien ouvre une autre application : touchez « Ouvrir » pour continuer dans votre navigateur.")
            return refused
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            this@BrowserSession.url = url
            loading = true
            error = null
            target = null
            onFieldFocus(false)
            sync(view)
        }

        override fun onPageFinished(view: WebView, url: String) {
            this@BrowserSession.url = url
            lastUrl = url
            loading = false
            sync(view)
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            this@BrowserSession.url = url
            sync(view)
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, err: WebResourceError) {
            if (request.isForMainFrame) {
                error = when (err.errorCode) {
                    ERROR_HOST_LOOKUP -> "Site introuvable, ou pas de connexion Internet."
                    ERROR_CONNECT, ERROR_IO -> "Le site ne répond pas."
                    ERROR_TIMEOUT -> "Le site met trop de temps à répondre."
                    else -> "Impossible de charger la page."
                }
                loading = false
            }
        }

        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, e: SslError) {
            handler.cancel()
            // Of an image or an advert: the page itself is fine.
            if (e.url != requested && e.url != url) return
            error = "Connexion non sécurisée : certificat invalide."
            loading = false
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            val keep = url
            destroy()
            lastUrl = keep
            error = "La page a rencontré un problème. Touchez Réessayer."
            return true
        }

        private fun sync(view: WebView) {
            canGoBack = view.canGoBack()
            canGoForward = view.canGoForward()
        }
    }

    private val chrome = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) {
            progress = newProgress
            loading = newProgress < 100
        }

        override fun onReceivedTitle(view: WebView, t: String?) {
            title = t.orEmpty()
        }

        override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
            callback.invoke(origin, false, false)
        }
    }

    private fun forgetPage() {
        destroy()
        lastUrl = null
        url = ""
        title = ""
    }

    /** The cookies and what the sites stored. */
    private fun clearSiteData() {
        // Fails without a WebView on the phone: then nothing was ever stored.
        runCatching {
            CookieManager.getInstance().run { removeAllCookies(null); flush() }
            WebStorage.getInstance().deleteAllData()
            create(dark = false).run { clearCache(true); destroy() }
        }
    }

    companion object {
        /** A field focused by a script (search button that opens a box) can take a moment. */
        private val FIELD_CHECK_DELAYS_MS = longArrayOf(120, 500)
        const val DESTROY_DELAY_MS = 3L * 60 * 1000

        /** Sessions shown by a panel right now: when one panel replaces another, for a moment both. */
        private val onScreen = HashSet<BrowserSession>()

        // Main thread only, like the WebViews.
        private var browser: BrowserSession? = null
        private var images: BrowserSession? = null

        fun get(context: Context): BrowserSession =
            browser ?: BrowserSession(context.applicationContext).also { browser = it }

        fun forImages(context: Context): BrowserSession =
            images ?: BrowserSession(context.applicationContext).also { images = it }

        /** Closes the pages and forgets them, with their cookies and what the sites stored. */
        fun clearAll(context: Context) {
            images?.forgetPage()
            get(context).run { forgetPage(); clearSiteData() }
        }
    }
}

/** Decoding of `evaluateJavascript` results (pure, unit tested). */
object JsResult {
    /** The callback receives a JSON value: `"text with \n escapes"`, `null`, or the literal `null` string. */
    fun decodeString(raw: String?): String? {
        if (raw == null || raw == "null") return null
        return try {
            JSONTokener(raw).nextValue() as? String
        } catch (e: Exception) {
            null
        }
    }
}
