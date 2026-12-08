package com.wavechord.player.youtube

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.SurfaceView
import android.view.TextureView
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.webkit.WebViewAssetLoader
import org.json.JSONObject

private class YouTubeJsBridge(
    private val controller: YouTubePlayerController,
    private val mainHandler: Handler = Handler(Looper.getMainLooper()),
) {
    @JavascriptInterface
    fun onPlayerEvent(event: String, jsonPayload: String) {
        mainHandler.post {
            val payload = runCatching { JSONObject(jsonPayload) }.getOrNull() ?: JSONObject()
            val payloadVideoId = payload.optString("videoId")
                .replace(Regex("[^A-Za-z0-9_-]"), "")
                .takeIf { it.isNotBlank() }
                ?: controller.state.value.videoId
            logPlayerDiagnostic(
                "iframe_$event",
                payloadVideoId,
                "state" to payload.optInt("state", Int.MIN_VALUE).takeIf { it != Int.MIN_VALUE },
                "code" to payload.optInt("code", Int.MIN_VALUE).takeIf { it != Int.MIN_VALUE },
                "tag" to payload.optString("tag").takeIf { it.isNotBlank() },
                "apiReady" to payload.optBoolean("apiReady").takeIf { payload.has("apiReady") },
                "playerWidth" to payload.optInt("elW").takeIf { payload.has("elW") },
                "playerHeight" to payload.optInt("elH").takeIf { payload.has("elH") },
                "iframeCount" to payload.optInt("iframeCount").takeIf { payload.has("iframeCount") },
                "iframeWidth" to payload.optInt("iframeW").takeIf { payload.has("iframeW") },
                "iframeHeight" to payload.optInt("iframeH").takeIf { payload.has("iframeH") },
                "visibility" to payload.optString("visibility").takeIf { it.isNotBlank() },
                "iframeVisibility" to payload.optString("iframeVisibility").takeIf { it.isNotBlank() },
                "documentVisible" to payload.optBoolean("documentVisible").takeIf { payload.has("documentVisible") },
                "positionSeconds" to payload.optDouble("posSec").takeIf { payload.has("posSec") },
            )
            controller.onBridgeEvent(event, jsonPayload)
        }
    }
}

/**
 * Hardened official YouTube IFrame Player API host using WebViewAssetLoader
 * (`https://appassets.androidplatform.net`) to ensure valid HTTPS Origin + Referer headers.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YouTubePlayerHost(
    videoId: String,
    controller: YouTubePlayerController,
    onBeforePlaybackStart: () -> Unit,
    modifier: Modifier = Modifier,
    isInPipMode: Boolean = false,
    onFullscreenRequested: ((Boolean) -> Unit)? = null,
    contentScaleMode: String = "fit",
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val initialSafeId = remember { videoId.replace(Regex("[^A-Za-z0-9_-]"), "") }
    val activeVideoId = remember { mutableStateOf(initialSafeId) }
    val pageLoaded = remember { mutableStateOf(false) }
    val pendingScripts = remember { mutableListOf<String>() }
    val customViewContainer = remember { mutableStateOf<FrameLayout?>(null) }

    fun findHostActivity(ctx: Context): Activity? {
        var cur: Context? = ctx
        while (cur is ContextWrapper) {
            if (cur is Activity) return cur
            cur = cur.baseContext
        }
        return null
    }

    fun removeFullscreenCustomView() {
        customViewContainer.value?.let { container ->
            (container.parent as? ViewGroup)?.removeView(container)
            container.removeAllViews()
        }
        customViewContainer.value = null
    }

    val webView = remember {
        val assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
            .build()

        if ((context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            runCatching { WebView.setWebContentsDebuggingEnabled(true) }
        }

        WebView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setBackgroundColor(Color.BLACK)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                isForceDarkAllowed = false
            }
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.setSupportMultipleWindows(false)
            settings.javaScriptCanOpenWindowsAutomatically = false
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true

            val webViewPackage = runCatching { WebView.getCurrentWebViewPackage() }.getOrNull()
            logPlayerDiagnostic(
                "webview_created",
                initialSafeId,
                "webViewPackage" to webViewPackage?.packageName,
                "webViewVersion" to webViewPackage?.versionName,
            )

            addOnLayoutChangeListener { v, left, top, right, bottom, _, _, _, _ ->
                val parent = v.parent as? View
                logPlayerDiagnostic(
                    "webview_layout",
                    activeVideoId.value,
                    "width" to (right - left),
                    "height" to (bottom - top),
                    "parentWidth" to parent?.width,
                    "parentHeight" to parent?.height,
                    "hardwareAccelerated" to v.isHardwareAccelerated,
                    "layerType" to v.layerType,
                    "visibility" to v.visibility,
                    "shown" to v.isShown,
                    "alpha" to v.alpha,
                    "attached" to v.isAttachedToWindow,
                    "surfaces" to findVideoSurfaces(v),
                )
            }
            addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {
                    logPlayerDiagnostic("webview_attached", activeVideoId.value, "width" to v.width, "height" to v.height)
                }

                override fun onViewDetachedFromWindow(v: View) {
                    logPlayerDiagnostic("webview_detached", activeVideoId.value, "width" to v.width, "height" to v.height)
                }
            })

            addJavascriptInterface(YouTubeJsBridge(controller, mainHandler), "WaveChordYtBridge")

            webChromeClient = object : WebChromeClient() {
                private var customViewCallback: CustomViewCallback? = null

                override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                    if (consoleMessage != null) {
                        logPlayerDiagnostic(
                            "console",
                            activeVideoId.value,
                            "level" to consoleMessage.messageLevel().name,
                            "message" to sanitizePlayerDiagnosticMessage(consoleMessage.message()),
                            "line" to consoleMessage.lineNumber(),
                            "source" to safeUrlLabel(consoleMessage.sourceId()),
                        )
                    }
                    return super.onConsoleMessage(consoleMessage)
                }

                override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                    if (view == null) {
                        callback?.onCustomViewHidden()
                        return
                    }
                    removeFullscreenCustomView()
                    customViewCallback = callback
                    val decor = findHostActivity(context)?.window?.decorView as? ViewGroup
                    if (decor != null) {
                        val container = FrameLayout(context).apply {
                            setBackgroundColor(Color.BLACK)
                            addView(
                                view,
                                ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                ),
                            )
                        }
                        decor.addView(
                            container,
                            ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                            ),
                        )
                        customViewContainer.value = container
                    }
                    onFullscreenRequested?.invoke(true)
                    logPlayerDiagnostic(
                        "fullscreen_enter",
                        activeVideoId.value,
                        "customViewWidth" to view.width,
                        "customViewHeight" to view.height,
                        "attached" to view.isAttachedToWindow,
                    )
                }

                override fun onHideCustomView() {
                    logPlayerDiagnostic("fullscreen_exit", activeVideoId.value)
                    removeFullscreenCustomView()
                    customViewCallback?.onCustomViewHidden()
                    customViewCallback = null
                    onFullscreenRequested?.invoke(false)
                }
            }

            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    logPlayerDiagnostic("page_started", activeVideoId.value, "url" to safeUrlLabel(url))
                }

                override fun shouldInterceptRequest(
                    view: WebView,
                    request: WebResourceRequest,
                ): WebResourceResponse? {
                    if (request.url.host == "appassets.androidplatform.net") {
                        return assetLoader.shouldInterceptRequest(request.url)
                    }
                    return null
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    logPlayerDiagnostic("page_finished", activeVideoId.value, "url" to safeUrlLabel(url))
                    mainHandler.post {
                        pageLoaded.value = true
                        val queued = pendingScripts.toList()
                        pendingScripts.clear()
                        queued.forEach { script ->
                            view?.evaluateJavascript(script, null)
                        }
                    }
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?,
                ) {
                    super.onReceivedError(view, request, error)
                    logPlayerDiagnostic(
                        "network_error",
                        activeVideoId.value,
                        "mainFrame" to (request?.isForMainFrame == true),
                        "code" to error?.errorCode,
                        "description" to error?.description?.toString()?.let(::sanitizePlayerDiagnosticMessage)?.take(180),
                        "host" to request?.url?.host,
                    )
                }

                override fun onReceivedHttpError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    errorResponse: WebResourceResponse?,
                ) {
                    super.onReceivedHttpError(view, request, errorResponse)
                    if (errorResponse != null && errorResponse.statusCode >= 400) {
                        logPlayerDiagnostic(
                            "http_error",
                            activeVideoId.value,
                            "mainFrame" to (request?.isForMainFrame == true),
                            "status" to errorResponse.statusCode,
                            "reason" to errorResponse.reasonPhrase,
                            "host" to request?.url?.host,
                        )
                    }
                }

                override fun onRenderProcessGone(
                    view: WebView?,
                    detail: android.webkit.RenderProcessGoneDetail,
                ): Boolean {
                    logPlayerDiagnostic(
                        "renderer_gone",
                        activeVideoId.value,
                        "didCrash" to detail.didCrash(),
                        "priorityAtExit" to detail.rendererPriorityAtExit(),
                    )
                    return true
                }

                override fun shouldOverrideUrlLoading(
                    view: WebView,
                    request: WebResourceRequest,
                ): Boolean {
                    val host = request.url.host?.lowercase().orEmpty()
                    val isInternalEmbed = host == "appassets.androidplatform.net" ||
                        host.endsWith("youtube.com") ||
                        host.endsWith("youtube-nocookie.com") ||
                        host.endsWith("googlevideo.com") ||
                        host.endsWith("google.com") ||
                        host.endsWith("ytimg.com")
                    if (!isInternalEmbed) {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(request.url.toString()))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                        return true
                    }
                    return false
                }
            }

            val targetUrl = if (initialSafeId.isNotBlank()) {
                "https://appassets.androidplatform.net/assets/youtube_embed.html?videoId=$initialSafeId"
            } else {
                "https://appassets.androidplatform.net/assets/youtube_embed.html"
            }
            loadUrl(targetUrl)
        }
    }

    val commandSink = remember(webView) {
        object : YouTubeCommandSink {
            override fun evaluateJs(script: String) {
                mainHandler.post {
                    if (pageLoaded.value) {
                        webView.evaluateJavascript(script, null)
                    } else {
                        pendingScripts.add(script)
                    }
                }
            }
        }
    }

    DisposableEffect(controller, webView) {
        controller.attachSink(commandSink, initialVideoId = initialSafeId)
        onDispose {
            logPlayerDiagnostic(
                "webview_destroyed",
                activeVideoId.value,
                "width" to webView.width,
                "height" to webView.height,
                "attached" to webView.isAttachedToWindow,
            )
            removeFullscreenCustomView()
            controller.detachSink(commandSink)
            webView.stopLoading()
            webView.destroy()
        }
    }

    DisposableEffect(
        lifecycleOwner,
        webView,
        isInPipMode,
        configuration.orientation,
        configuration.screenWidthDp,
        configuration.screenHeightDp,
    ) {
        logPlayerDiagnostic(
            "configuration",
            activeVideoId.value,
            "orientation" to configuration.orientation,
            "screenWidthDp" to configuration.screenWidthDp,
            "screenHeightDp" to configuration.screenHeightDp,
        )
        val observer = LifecycleEventObserver { _, event ->
            logPlayerDiagnostic(
                "activity_lifecycle",
                activeVideoId.value,
                "event" to event.name,
                "inPip" to isInPipMode,
                "width" to webView.width,
                "height" to webView.height,
                "attached" to webView.isAttachedToWindow,
            )
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    val activityInPip = findHostActivity(context)?.isInPictureInPictureMode == true
                    if (!isInPipMode && !activityInPip) {
                        webView.onPause()
                    }
                }
                Lifecycle.Event.ON_RESUME -> webView.onResume()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(videoId) {
        val safeId = videoId.replace(Regex("[^A-Za-z0-9_-]"), "")
        if (safeId.isNotBlank()) {
            onBeforePlaybackStart()
            if (safeId != activeVideoId.value) {
                activeVideoId.value = safeId
                controller.loadVideo(safeId)
            } else {
                controller.markInitialVideoLoading(safeId)
            }
        }
    }

    // Communicate the content scale mode (fit / fill) to the YouTube embed page.
    LaunchedEffect(contentScaleMode, pageLoaded.value) {
        if (!pageLoaded.value) return@LaunchedEffect
        val script = "setContentScaleMode('${contentScaleMode}');"
        mainHandler.post {
            if (pageLoaded.value) {
                webView.evaluateJavascript(script, null)
            } else {
                pendingScripts.add(script)
            }
        }
    }

    AndroidView(
        factory = { webView },
        modifier = modifier,
    )
}

private fun findVideoSurfaces(root: View): String {
    val matches = mutableListOf<String>()
    fun visit(view: View) {
        if (view is SurfaceView || view is TextureView) {
            matches += "${view.javaClass.simpleName}:${view.width}x${view.height}:vis=${view.visibility}:attached=${view.isAttachedToWindow}"
        }
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) visit(view.getChildAt(index))
        }
    }
    visit(root)
    return matches.joinToString(",").ifEmpty { "none_in_view_tree" }
}

private fun safeUrlLabel(rawUrl: String?): String? = runCatching {
    rawUrl?.let { Uri.parse(it).let { uri -> "${uri.scheme}://${uri.host}${uri.path.orEmpty()}" } }
}.getOrNull()

internal fun sanitizePlayerDiagnosticMessage(message: String): String = message
    .replace(
        Regex("(?i)([\"']?(?:access_token|refresh_token|id_token|client_secret|api[_-]?key)[\"']?\\s*[:=]\\s*[\"']?)[^\"'&\\s,}]+"),
        "$1[redacted]",
    )
    .replace(Regex("https?://[^\\s\"']+"), "[url]")
    .replace(Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}"), "[email]")
    .take(240)

private fun logPlayerDiagnostic(event: String, videoId: String?, vararg fields: Pair<String, Any?>) {
    val payload = JSONObject()
        .put("event", event)
        .put("videoId", videoId.orEmpty())
        .put("androidSdk", Build.VERSION.SDK_INT)
        .put("androidRelease", Build.VERSION.RELEASE)
    fields.forEach { (key, value) -> payload.put(key, value ?: JSONObject.NULL) }
    Log.i("WaveChordPlayer", payload.toString())
}
