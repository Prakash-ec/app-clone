package com.wavechord.player.youtube

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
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

    val webView = remember {
        val assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
            .build()

        WebView(context).apply {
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
                    customViewCallback = callback
                    onFullscreenRequested?.invoke(true)
                }

                override fun onHideCustomView() {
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
        controller.attachSink(commandSink)
        onDispose {
            controller.detachSink(commandSink)
            webView.stopLoading()
            webView.destroy()
        }
    }

    DisposableEffect(lifecycleOwner, webView, isInPipMode) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> if (!isInPipMode) webView.onPause()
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
