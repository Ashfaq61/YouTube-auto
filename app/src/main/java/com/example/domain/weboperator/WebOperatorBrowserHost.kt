package com.example.domain.weboperator

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.example.data.local.AppDao
import com.example.data.local.BrowserDownloadEntity
import com.example.data.local.BrowserHistoryEntity
import com.example.data.local.WebOperatorAuditEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.lang.ref.WeakReference
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/**
 * Integrated Smart Autonomous Browser Host wrapping Android WebView + CookieManager + Downloads + Screenshot/DOM/OCR bridge.
 */
class WebOperatorBrowserHost(
    private val context: Context,
    private val dao: AppDao,
    private val screenEngine: ScreenUnderstandingEngine = ScreenUnderstandingEngine(MlKitOcrRecognizer()),
    private val actionEngine: HumanActionEngine = HumanActionEngine(),
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var webViewRef: WeakReference<WebView>? = null
    private var defaultMobileUserAgent: String = ""
    private var pendingFileChooserCallback: ValueCallback<Array<Uri>>? = null
    private var queuedProgrammaticUploadUri: Uri? = null

    var onManualFilePickerRequested: ((ValueCallback<Array<Uri>>) -> Unit)? = null

    private val _tabs = MutableStateFlow(listOf(BrowserTabState(title = "Home", url = "https://duckduckgo.com")))
    val tabs: StateFlow<List<BrowserTabState>> = _tabs.asStateFlow()

    private val _activeTabId = MutableStateFlow(_tabs.value.first().tabId)
    val activeTabId: StateFlow<String> = _activeTabId.asStateFlow()

    private val _lastSnapshot = MutableStateFlow<ScreenUnderstandingSnapshot?>(null)
    val lastSnapshot: StateFlow<ScreenUnderstandingSnapshot?> = _lastSnapshot.asStateFlow()

    private val _cookieStatusSummary = MutableStateFlow("Session cookies active (per-domain isolated in CookieManager)")
    val cookieStatusSummary: StateFlow<String> = _cookieStatusSummary.asStateFlow()

    fun currentTab(): BrowserTabState {
        val current = _activeTabId.value
        return _tabs.value.firstOrNull { it.tabId == current } ?: _tabs.value.first()
    }

    fun openNewTab(initialUrl: String = "https://duckduckgo.com"): BrowserTabState {
        val safeUrl = WebOperatorPolicyFirewall.resolveNavigationUrl(initialUrl)
        val tab = BrowserTabState(title = "New Tab", url = safeUrl)
        _tabs.value = _tabs.value + tab
        _activeTabId.value = tab.tabId
        loadUrlInAttachedWebView(safeUrl)
        return tab
    }

    fun switchTab(tabId: String) {
        val target = _tabs.value.firstOrNull { it.tabId == tabId } ?: return
        _activeTabId.value = target.tabId
        loadUrlInAttachedWebView(target.url)
    }

    fun closeTab(tabId: String) {
        if (_tabs.value.size <= 1) return
        val remaining = _tabs.value.filterNot { it.tabId == tabId }
        _tabs.value = remaining
        if (_activeTabId.value == tabId) {
            val next = remaining.last()
            _activeTabId.value = next.tabId
            loadUrlInAttachedWebView(next.url)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun attachWebView(webView: WebView) {
        if (webViewRef?.get() === webView) return
        webViewRef = WeakReference(webView)

        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(webView, false)

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = false
            allowContentAccess = true
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            builtInZoomControls = true
            displayZoomControls = false
            if (defaultMobileUserAgent.isBlank()) {
                defaultMobileUserAgent = "$userAgentString ToonPilotWebBrowser/1.0"
            }
            applyViewportAndUserAgent(this, currentTab().isDesktopMode)
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val target = request?.url?.toString().orEmpty()
                val lower = target.lowercase()
                if (lower.startsWith("file:") || lower.startsWith("javascript:") || lower.startsWith("content:")) {
                    return true
                }
                return false
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                val u = url.orEmpty()
                updateActiveTab { it.copy(url = u, isLoading = true, canGoBack = view?.canGoBack() == true, canGoForward = view?.canGoForward() == true) }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                val u = url.orEmpty()
                val title = view?.title.orEmpty().ifBlank { WebOperatorPolicyFirewall.extractDomain(u) }
                updateActiveTab {
                    it.copy(
                        url = u,
                        title = title,
                        isLoading = false,
                        progressPercent = 100,
                        canGoBack = view?.canGoBack() == true,
                        canGoForward = view?.canGoForward() == true,
                        lastUpdatedAt = System.currentTimeMillis()
                    )
                }
                if (u.startsWith("http")) {
                    val tabId = _activeTabId.value
                    scope.launch {
                        dao.insertBrowserHistory(BrowserHistoryEntity(tabId = tabId, title = title, url = u))
                        refreshCookieSummary(u)
                    }
                }
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                updateActiveTab { it.copy(progressPercent = newProgress.coerceIn(0, 100), isLoading = newProgress < 100) }
            }

            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                if (filePathCallback == null) return false
                val queued = queuedProgrammaticUploadUri
                if (queued != null) {
                    queuedProgrammaticUploadUri = null
                    filePathCallback.onReceiveValue(arrayOf(queued))
                    return true
                }
                pendingFileChooserCallback?.onReceiveValue(null)
                pendingFileChooserCallback = filePathCallback
                val handler = onManualFilePickerRequested
                if (handler != null) {
                    handler.invoke(filePathCallback)
                } else {
                    filePathCallback.onReceiveValue(null)
                    pendingFileChooserCallback = null
                }
                return true
            }
        }

        webView.setDownloadListener(DownloadListener { url, userAgent, contentDisposition, mimetype, contentLength ->
            if (!url.isNullOrBlank()) {
                scope.launch {
                    downloadFileToAppStorage(
                        url = url,
                        suggestedFilename = deriveFilename(url, contentDisposition, mimetype),
                        mimeType = mimetype.orEmpty().ifBlank { "application/octet-stream" },
                        expectedBytes = contentLength
                    )
                }
            }
        })

        val initialUrl = currentTab().url
        if (webView.url.isNullOrBlank() && initialUrl.isNotBlank()) {
            webView.loadUrl(initialUrl)
        }
    }

    fun deliverManualFilePickerResult(uri: Uri?) {
        val cb = pendingFileChooserCallback
        pendingFileChooserCallback = null
        if (cb != null) {
            cb.onReceiveValue(if (uri != null) arrayOf(uri) else null)
        }
    }

    fun navigate(urlOrQuery: String, searchTemplate: String = "https://duckduckgo.com/?q=") {
        val resolved = WebOperatorPolicyFirewall.resolveNavigationUrl(urlOrQuery, searchTemplate)
        updateActiveTab { it.copy(url = resolved, isLoading = true) }
        loadUrlInAttachedWebView(resolved)
    }

    fun goBack() {
        mainHandler.post {
            val wv = webViewRef?.get()
            if (wv != null && wv.canGoBack()) wv.goBack()
        }
    }

    fun goForward() {
        mainHandler.post {
            val wv = webViewRef?.get()
            if (wv != null && wv.canGoForward()) wv.goForward()
        }
    }

    fun refresh() {
        mainHandler.post {
            webViewRef?.get()?.reload()
        }
    }

    fun setDesktopMode(enabled: Boolean) {
        updateActiveTab { it.copy(isDesktopMode = enabled, isLoading = true) }
        mainHandler.post {
            val wv = webViewRef?.get() ?: return@post
            applyViewportAndUserAgent(wv.settings, enabled)
            wv.reload()
        }
    }

    fun toggleDesktopMode(): Boolean {
        val next = !currentTab().isDesktopMode
        setDesktopMode(next)
        return next
    }

    private fun applyViewportAndUserAgent(settings: WebSettings, desktopMode: Boolean) {
        if (desktopMode) {
            settings.userAgentString = DESKTOP_USER_AGENT
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
        } else {
            if (defaultMobileUserAgent.isNotBlank()) {
                settings.userAgentString = defaultMobileUserAgent
            }
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = false
        }
    }

    fun clearAllCookies() {
        mainHandler.post {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
            _cookieStatusSummary.value = "All browser cookies cleared."
        }
    }

    fun refreshCookieSummary(url: String = currentTab().url) {
        val cookieStr = try {
            CookieManager.getInstance().getCookie(url).orEmpty()
        } catch (_: Exception) {
            ""
        }
        val count = if (cookieStr.isBlank()) 0 else cookieStr.split(";").count { it.contains("=") }
        val domain = WebOperatorPolicyFirewall.extractDomain(url)
        _cookieStatusSummary.value = if (domain.isBlank()) {
            "Session cookies active"
        } else {
            "Domain '$domain': $count active session cookie key(s)"
        }
    }

    suspend fun evaluateJs(script: String): String? = withContext(Dispatchers.Main) {
        val wv = webViewRef?.get() ?: return@withContext null
        suspendCancellableCoroutine { cont ->
            wv.evaluateJavascript(script) { value ->
                if (cont.isActive) cont.resume(value)
            }
        }
    }

    suspend fun captureScreenshotAndSave(label: String = "snap"): Pair<Bitmap?, File?> = withContext(Dispatchers.Main) {
        val wv = webViewRef?.get() ?: return@withContext (null to null)
        val w = wv.width.coerceAtLeast(1)
        val h = wv.height.coerceAtLeast(1)
        if (w <= 1 || h <= 1) return@withContext (null to null)
        return@withContext try {
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            wv.draw(canvas)
            val dir = File(context.filesDir, "web_screenshots").apply { mkdirs() }
            val file = File(dir, "${label}_${System.currentTimeMillis()}.png")
            withContext(Dispatchers.IO) {
                FileOutputStream(file).use { out ->
                    bmp.compress(Bitmap.CompressFormat.PNG, 90, out)
                }
            }
            updateActiveTab { it.copy(lastScreenshotPath = file.absolutePath) }
            bmp to file
        } catch (_: Throwable) {
            null to null
        }
    }

    suspend fun inspectCurrentScreen(forceOcr: Boolean = false): ScreenUnderstandingSnapshot? {
        val tab = currentTab()
        val domJson = evaluateJs(screenEngine.buildDomInspectionScript())
        val (bmp, file) = captureScreenshotAndSave("inspect")
        val hash = if (file != null && file.exists()) sha256File(file) else ""
        val a11yNodes = withContext(Dispatchers.Main) {
            try {
                ToonPilotAccessibilityService.activeInstance()?.readActiveWindowNodes().orEmpty()
            } catch (_: Throwable) {
                emptyList()
            }
        }
        val snapshot = screenEngine.analyzeScreen(
            domJson = domJson,
            screenshotBitmap = bmp,
            url = tab.url,
            fallbackTitle = tab.title,
            screenshotPath = file?.absolutePath.orEmpty(),
            screenshotHash = hash,
            forceOcr = forceOcr,
            accessibilityNodes = a11yNodes
        )
        _lastSnapshot.value = snapshot
        return snapshot
    }

    suspend fun executeCommandWithFirewall(
        command: WebActionCommand,
        autonomyLevel: AutonomyLevel,
        taskId: Long = 0L,
        spendingLimitUsd: Double = 0.0,
        ownerApprovedSensitiveAction: Boolean = false
    ): ActionExecutionResult {
        val beforeSnap = _lastSnapshot.value ?: inspectCurrentScreen()
        val verdict = WebOperatorPolicyFirewall.evaluateAction(
            autonomyLevel = autonomyLevel,
            command = command,
            snapshot = beforeSnap,
            spendingLimitUsd = spendingLimitUsd,
            ownerApprovedSensitiveAction = ownerApprovedSensitiveAction
        )
        val domain = beforeSnap?.domain ?: WebOperatorPolicyFirewall.extractDomain(currentTab().url)

        if (!verdict.allowed) {
            dao.appendWebOperatorAudit(
                WebOperatorAuditEntity(
                    taskId = taskId,
                    domain = domain,
                    actionType = command.actionName,
                    targetSelectorOrCoords = actionEngine.toPlaywrightJson(command),
                    policyDecision = verdict.decision.name,
                    detail = verdict.reason,
                    screenshotPath = beforeSnap?.screenshotPath.orEmpty()
                )
            )
            return ActionExecutionResult(
                command = command,
                success = false,
                policyDecision = verdict.decision,
                message = verdict.reason,
                screenshotPath = beforeSnap?.screenshotPath.orEmpty(),
                postSnapshot = beforeSnap
            )
        }

        var jsExecuted = ""
        when (command) {
            is WebActionCommand.Navigate -> {
                navigate(command.urlOrSearchQuery)
                delay(1200L)
            }
            is WebActionCommand.WaitForLoad -> {
                val steps = (command.timeoutMs / 500L).toInt().coerceIn(1, 30)
                repeat(steps) {
                    if (!currentTab().isLoading) return@repeat
                    delay(500L)
                }
            }
            is WebActionCommand.Swipe -> {
                val waypoints = actionEngine.buildHumanSwipeWaypoints(command)
                dispatchWebViewSwipe(waypoints, command.durationMs)
                delay(350L)
            }
            is WebActionCommand.SelectFile -> {
                val f = File(command.localFilePath)
                if (!f.exists()) {
                    return ActionExecutionResult(
                        command = command,
                        success = false,
                        policyDecision = PolicyDecision.ALLOWED,
                        message = "Local asset missing: ${command.localFilePath}"
                    )
                }
                queuedProgrammaticUploadUri = Uri.fromFile(f)
                jsExecuted = actionEngine.buildJsForCommand(WebActionCommand.Click(command.selectorOrLabel))
                evaluateJs(jsExecuted)
                delay(450L)
            }
            is WebActionCommand.Click -> {
                jsExecuted = actionEngine.buildJsForCommand(command)
                val evalOut = evaluateJs(jsExecuted).orEmpty()
                val selectorMissing = evalOut.contains("target_not_found", true) || evalOut.contains("missing", true)
                if (selectorMissing) {
                    val coords = if (command.xPx >= 0f && command.yPx >= 0f) {
                        command.xPx to command.yPx
                    } else {
                        screenEngine.findCoordinateFallback(beforeSnap, command.selectorOrLabel)
                    }
                    if (coords != null) {
                        dispatchWebViewTap(coords.first, coords.second)
                        evaluateJs("document.elementFromPoint(${coords.first.toInt()}, ${coords.second.toInt()})?.click();")
                    }
                }
                delay(450L)
            }
            is WebActionCommand.DoubleClick -> {
                jsExecuted = actionEngine.buildJsForCommand(command)
                val evalOut = evaluateJs(jsExecuted).orEmpty()
                val selectorMissing = evalOut.contains("target_not_found", true) || evalOut.contains("missing", true)
                if (selectorMissing) {
                    val coords = if (command.xPx >= 0f && command.yPx >= 0f) {
                        command.xPx to command.yPx
                    } else {
                        screenEngine.findCoordinateFallback(beforeSnap, command.selectorOrLabel)
                    }
                    if (coords != null) {
                        dispatchWebViewTap(coords.first, coords.second)
                        delay(80L)
                        dispatchWebViewTap(coords.first, coords.second)
                    }
                }
                delay(450L)
            }
            is WebActionCommand.DragAndDrop -> {
                jsExecuted = actionEngine.buildJsForCommand(command)
                val evalOut = evaluateJs(jsExecuted).orEmpty()
                if (evalOut.contains("target_not_found", true) &&
                    command.startX >= 0f && command.startY >= 0f && command.endX >= 0f && command.endY >= 0f
                ) {
                    dispatchWebViewSwipe(
                        listOf(
                            command.startX to command.startY,
                            ((command.startX + command.endX) / 2f) to ((command.startY + command.endY) / 2f),
                            command.endX to command.endY
                        ),
                        380L
                    )
                }
                delay(450L)
            }
            is WebActionCommand.VerifyScreenshot -> {
                // Capture handled below
            }
            else -> {
                jsExecuted = actionEngine.buildJsForCommand(command)
                if (jsExecuted.isNotBlank()) {
                    evaluateJs(jsExecuted)
                    delay(450L)
                }
            }
        }

        val afterSnap = inspectCurrentScreen()
        val (verified, verifyMsg) = if (afterSnap != null) {
            actionEngine.verifyActionOutcome(command, beforeSnap, afterSnap)
        } else {
            true to "Dispatched ${command.actionName} (headless/detached WebView)"
        }

        dao.appendWebOperatorAudit(
            WebOperatorAuditEntity(
                taskId = taskId,
                domain = afterSnap?.domain ?: domain,
                actionType = command.actionName,
                targetSelectorOrCoords = actionEngine.toPlaywrightJson(command),
                policyDecision = verdict.decision.name,
                detail = verifyMsg,
                screenshotPath = afterSnap?.screenshotPath.orEmpty()
            )
        )

        return ActionExecutionResult(
            command = command,
            success = verified,
            policyDecision = verdict.decision,
            jsScriptExecuted = jsExecuted,
            verifiedChanged = verified,
            message = verifyMsg,
            screenshotPath = afterSnap?.screenshotPath.orEmpty(),
            postSnapshot = afterSnap
        )
    }

    suspend fun downloadFileToAppStorage(
        url: String,
        suggestedFilename: String = "web_video_${System.currentTimeMillis()}.mp4",
        mimeType: String = "video/mp4",
        expectedBytes: Long = 0L
    ): BrowserDownloadEntity = withContext(Dispatchers.IO) {
        val safeName = suggestedFilename.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val domain = WebOperatorPolicyFirewall.extractDomain(url)
        val dir = File(context.filesDir, "web_downloads").apply { mkdirs() }
        val targetFile = File(dir, safeName)

        var entity = BrowserDownloadEntity(
            url = url,
            filename = safeName,
            localPath = targetFile.absolutePath,
            mimeType = mimeType,
            bytesDownloaded = 0L,
            totalBytes = expectedBytes.coerceAtLeast(0L),
            status = BrowserDownloadEntity.STATUS_DOWNLOADING,
            sourceDomain = domain
        )
        val rowId = dao.insertBrowserDownload(entity)
        entity = entity.copy(id = rowId)

        return@withContext try {
            val cookieHeader = try {
                CookieManager.getInstance().getCookie(url).orEmpty()
            } catch (_: Exception) {
                ""
            }
            val reqBuilder = Request.Builder().url(url)
            if (cookieHeader.isNotBlank()) {
                reqBuilder.addHeader("Cookie", cookieHeader)
            }
            httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Download HTTP ${resp.code}")
                }
                val body = resp.body ?: throw IllegalStateException("Empty download response")
                val total = body.contentLength().takeIf { it > 0L } ?: expectedBytes
                var written = 0L
                body.byteStream().use { input ->
                    FileOutputStream(targetFile).use { output ->
                        val buf = ByteArray(16_384)
                        var read: Int
                        while (input.read(buf).also { read = it } != -1) {
                            output.write(buf, 0, read)
                            written += read
                        }
                    }
                }
                val isMp4Valid = targetFile.length() > 1024L
                val updated = entity.copy(
                    bytesDownloaded = written,
                    totalBytes = if (total > 0L) total else written,
                    status = if (isMp4Valid && mimeType.contains("video", true)) {
                        BrowserDownloadEntity.STATUS_VERIFIED_VIDEO
                    } else {
                        BrowserDownloadEntity.STATUS_COMPLETED
                    },
                    updatedAt = System.currentTimeMillis()
                )
                dao.updateBrowserDownload(updated)
                updated
            }
        } catch (e: Exception) {
            val failed = entity.copy(
                status = BrowserDownloadEntity.STATUS_FAILED,
                errorMessage = e.localizedMessage ?: "Download error",
                updatedAt = System.currentTimeMillis()
            )
            dao.updateBrowserDownload(failed)
            failed
        }
    }

    private suspend fun dispatchWebViewSwipe(waypoints: List<Pair<Float, Float>>, durationMs: Long) = withContext(Dispatchers.Main) {
        val wv = webViewRef?.get() ?: return@withContext
        if (waypoints.size < 2) return@withContext
        val downTime = SystemClock.uptimeMillis()
        val first = waypoints.first()
        val downEvent = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, first.first, first.second, 0)
        wv.dispatchTouchEvent(downEvent)
        downEvent.recycle()

        val stepDelay = (durationMs / waypoints.size.coerceAtLeast(1)).coerceIn(12L, 80L)
        for (i in 1 until waypoints.size) {
            delay(stepDelay)
            val pt = waypoints[i]
            val moveTime = SystemClock.uptimeMillis()
            val moveEv = MotionEvent.obtain(downTime, moveTime, MotionEvent.ACTION_MOVE, pt.first, pt.second, 0)
            wv.dispatchTouchEvent(moveEv)
            moveEv.recycle()
        }
        val last = waypoints.last()
        val upEv = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, last.first, last.second, 0)
        wv.dispatchTouchEvent(upEv)
        upEv.recycle()
    }

    private suspend fun dispatchWebViewTap(xPx: Float, yPx: Float) = withContext(Dispatchers.Main) {
        val wv = webViewRef?.get() ?: return@withContext
        val downTime = SystemClock.uptimeMillis()
        val downEv = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, xPx.coerceAtLeast(1f), yPx.coerceAtLeast(1f), 0)
        wv.dispatchTouchEvent(downEv)
        downEv.recycle()
        delay(55L)
        val upEv = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, xPx.coerceAtLeast(1f), yPx.coerceAtLeast(1f), 0)
        wv.dispatchTouchEvent(upEv)
        upEv.recycle()
    }

    private fun loadUrlInAttachedWebView(url: String) {
        mainHandler.post {
            val wv = webViewRef?.get() ?: return@post
            applyViewportAndUserAgent(wv.settings, currentTab().isDesktopMode)
            wv.loadUrl(url)
        }
    }

    private fun updateActiveTab(transform: (BrowserTabState) -> BrowserTabState) {
        val activeId = _activeTabId.value
        _tabs.value = _tabs.value.map { if (it.tabId == activeId) transform(it) else it }
    }

    private fun deriveFilename(url: String, disposition: String?, mime: String?): String {
        val dispMatch = Regex("filename=\"?([^\";]+)\"?").find(disposition.orEmpty())?.groupValues?.getOrNull(1)
        if (!dispMatch.isNullOrBlank()) return dispMatch
        val pathSeg = url.substringBefore("?").substringAfterLast("/").takeIf { it.contains(".") }
        if (!pathSeg.isNullOrBlank()) return pathSeg
        val ext = if (mime?.contains("png", true) == true) "png" else "mp4"
        return "toon_web_${System.currentTimeMillis()}.$ext"
    }

    private fun sha256File(file: File): String {
        return try {
            val md = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { ins ->
                val buf = ByteArray(8192)
                var r: Int
                while (ins.read(buf).also { r = it } != -1) {
                    md.update(buf, 0, r)
                }
            }
            md.digest().joinToString("") { "%02x".format(it) }
        } catch (_: Exception) {
            ""
        }
    }

    companion object {
        const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36 ToonPilotDesktop/1.0"
    }
}
