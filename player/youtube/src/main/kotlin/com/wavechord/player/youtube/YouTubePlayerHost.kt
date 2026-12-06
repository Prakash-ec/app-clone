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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.webkit.WebViewAssetLoader

private class YouTubeJsBridge(
    private val controller: YouTubePlayerController,
    private val mainHandler: Handler = Handler(Looper.getMainLooper()),
) {
    @JavascriptInterface
    fun onPlayerEvent(event: String, jsonPayload: String) {
        mainHandler.post {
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
) {
    val context = LocalContext.current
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

            addOnLayoutChangeListener { v, left, top, right, bottom, _, _, _, _ ->
                Log.d(
                    "WaveChordWebView",
                    "Layout [${right - left}x${bottom - top}] hw=${v.isHardwareAccelerated} layer=${v.layerType} vis=${v.visibility} attached=${v.isAttachedToWindow}",
                )
            }

            addJavascriptInterface(YouTubeJsBridge(controller, mainHandler), "WaveChordYtBridge")

            webChromeClient = object : WebChromeClient() {
                private var customViewCallback: CustomViewCallback? = null

                override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                    if (consoleMessage != null) {
                        Log.d(
                            "WaveChordWebView",
                            "${consoleMessage.messageLevel()}: ${consoleMessage.message()} (${consoleMessage.lineNumber()})",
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
                }

                override fun onHideCustomView() {
                    removeFullscreenCustomView()
                    customViewCallback?.onCustomViewHidden()
                    customViewCallback = null
                    onFullscreenRequested?.invoke(false)
                }
            }

            webViewClient = object : WebViewClient() {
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
                    if (request?.isForMainFrame == true) {
                        Log.w(
                            "WaveChordWebView",
                            "Main frame error ${error?.errorCode}: ${error?.description}",
                        )
                    }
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
            removeFullscreenCustomView()
            controller.detachSink(commandSink)
            webView.stopLoading()
            webView.destroy()
        }
    }

    DisposableEffect(lifecycleOwner, webView, isInPipMode) {
        val observer = LifecycleEventObserver { _, event ->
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

    AndroidView(
        factory = { webView },
        modifier = modifier,
    )
}
