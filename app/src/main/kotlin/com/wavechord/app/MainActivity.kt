package com.wavechord.app

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.wavechord.app.ui.ActiveEngineKind
import com.wavechord.app.ui.MainViewModel
import com.wavechord.app.ui.WaveChordApp
import com.wavechord.player.youtube.PictureInPictureHelper

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels {
        MainViewModel.Factory((application as WaveChordApplication).container)
    }

    private var hasAudioPermission by mutableStateOf(false)
    private var isInPipMode by mutableStateOf(false)
    private var isEnteringPip by mutableStateOf(false)
    private var pendingVideoId by mutableStateOf<String?>(null)

    private val audioPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasAudioPermission = granted
        if (granted) {
            viewModel.scanLocalMusic()
        }
    }

    private val safFolderLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            viewModel.scanSafFolder(uri)
        }
    }

    private val notificationPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }

    private val oauthLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        viewModel.handleYouTubeOAuthResult(result.data)
    }

    private val pipActionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == PictureInPictureHelper.ACTION_PIP_TOGGLE_PLAY) {
                viewModel.youTubePlayerController.togglePlayPause()
                PictureInPictureHelper.updateParams(
                    this@MainActivity,
                    isPlaying = !viewModel.youTubePlayerState.value.isPlaying,
                    autoEnter = viewModel.activeEngine.value == ActiveEngineKind.YOUTUBE_VIDEO,
                )
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        hasAudioPermission = checkAudioPermission()
        ContextCompat.registerReceiver(
            this,
            pipActionReceiver,
            IntentFilter(PictureInPictureHelper.ACTION_PIP_TOGGLE_PLAY),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )

        handleShareIntent(intent)

        setContent {
            WaveChordApp(
                viewModel = viewModel,
                hasAudioPermission = hasAudioPermission,
                isPipSupported = PictureInPictureHelper.isSupported(this),
                isInPipMode = isInPipMode || isEnteringPip,
                pendingVideoIdFromIntent = pendingVideoId,
                onConsumeIntentVideoId = { pendingVideoId = null },
                onRequestAudioPermission = {
                    val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        Manifest.permission.READ_MEDIA_AUDIO
                    } else {
                        Manifest.permission.READ_EXTERNAL_STORAGE
                    }
                    audioPermLauncher.launch(perm)
                },
                onPickSafFolder = { safFolderLauncher.launch(null) },
                onLaunchYouTubeOAuth = {
                    val intentRes = viewModel.authManager.buildYouTubeOAuthIntent()
                    intentRes.fold(
                        onSuccess = { oauthLauncher.launch(it) },
                        onFailure = { err ->
                            viewModel.reportAuthMessage(
                                err.message ?: "Configure an Android OAuth Client ID before connecting YouTube.",
                            )
                        },
                    )
                },
                onEnterPip = {
                    PictureInPictureHelper.enterPip(
                        this,
                        isPlaying = viewModel.youTubePlayerState.value.isPlaying,
                    )
                },
                onFullscreenChanged = { fs -> applyFullscreen(fs) },
            )
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShareIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        isEnteringPip = false
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (viewModel.activeEngine.value == ActiveEngineKind.YOUTUBE_VIDEO &&
            viewModel.youTubePlayerState.value.isPlaying &&
            PictureInPictureHelper.isSupported(this)
        ) {
            isEnteringPip = true
            PictureInPictureHelper.enterPip(this, isPlaying = true)
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPipMode = isInPictureInPictureMode
        isEnteringPip = false
    }

    override fun onStop() {
        super.onStop()
        if (!isInPipMode && !isInPictureInPictureMode) {
            viewModel.onAppBackgrounded()
        }
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(pipActionReceiver) }
        super.onDestroy()
    }

    private fun handleShareIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
            pendingVideoId = viewModel.handleIncomingSharedText(sharedText)
        }
    }

    private fun checkAudioPermission(): Boolean {
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED
    }

    private fun applyFullscreen(fullscreen: Boolean) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (fullscreen) {
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
}
