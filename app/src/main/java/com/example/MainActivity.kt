package com.example

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import coil.Coil
import coil.ImageLoader
import coil.decode.VideoFrameDecoder
import com.example.data.AppCaptureSaveCoordinator
import com.example.data.CaptureSaveForegroundService
import com.example.model.CameraUiState
import com.example.ui.CameraScreen
import com.example.ui.theme.StuDOBlack
import com.example.ui.theme.StuDOTheme
import com.example.viewmodel.CameraViewModel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

internal fun extractIncomingImageUri(intent: Intent?): Uri? {
    if (intent == null) return null
    return when (intent.action) {
        Intent.ACTION_EDIT, Intent.ACTION_VIEW -> {
            intent.data ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
        }
        Intent.ACTION_SEND -> {
            IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
                ?: intent.data
        }
        else -> null
    }
}

class MainActivity : ComponentActivity() {

    private val cameraViewModel: CameraViewModel by viewModels()
    private var isInterruptionReceiverRegistered = false

    private val recordingInterruptionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            if (action in VIDEO_INTERRUPTION_ACTIONS) {
                cameraViewModel.stopActiveRecordingForInterruption(action)
                if (AppCaptureSaveCoordinator.hasPendingSaves()) {
                    CaptureSaveForegroundService.startIfSavesPending(applicationContext)
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            splashScreen.setOnExitAnimationListener { splashScreenView ->
                splashScreenView.remove()
            }
        }
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
        enableEdgeToEdge()

        registerRecordingInterruptionReceiver()

        // Register VideoFrameDecoder in Coil so all video URIs generate video thumbnails seamlessly
        val imageLoader = ImageLoader.Builder(this)
            .components {
                add(VideoFrameDecoder.Factory())
            }
            .crossfade(true)
            .build()
        Coil.setImageLoader(imageLoader)

        // Guarantee zero leftover drafts on fresh cold launch before ViewModel initialization
        if (savedInstanceState == null) {
            com.example.editor.EditorDraftManager.clearDraftFilesOnExit(applicationContext)
        }
        com.example.mode.OpenCvRuntime.ensureInitialized()

        // Handle cold-launch external gallery/share intents cleanly once
        if (savedInstanceState == null) {
            extractIncomingImageUri(intent)?.let { incomingUri ->
                cameraViewModel.handleExternalImageIntent(incomingUri)
            }
        }

        // Keep screen awake whenever setting is enabled OR Video/Slow-Mo/Timelapse/Dual/SpotColor recording is active
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                cameraViewModel.uiState
                    .map { shouldKeepScreenOn(it) }
                    .distinctUntilChanged()
                    .collect { keepAwake ->
                        if (keepAwake) {
                            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        } else {
                            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        }
                    }
            }
        }

        // Return smoothly to the calling gallery app after external editor save or close
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                cameraViewModel.uiState
                    .map { it.shouldFinishToCaller }
                    .distinctUntilChanged()
                    .collect { shouldFinish ->
                        if (shouldFinish) {
                            cameraViewModel.consumeFinishToCaller()
                            finish()
                        }
                    }
            }
        }

        setContent {
            StuDOTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = StuDOBlack
                ) {
                    CameraScreen(viewModel = cameraViewModel)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractIncomingImageUri(intent)?.let { incomingUri ->
            cameraViewModel.handleExternalImageIntent(incomingUri)
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            val handled = cameraViewModel.handleVolumeKey(
                isVolumeUp = (keyCode == KeyEvent.KEYCODE_VOLUME_UP),
                mediaCaptureManager = cameraViewModel.mediaCaptureManager,
                isRepeat = (event?.repeatCount ?: 0) > 0
            )
            if (handled) return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            val handled = cameraViewModel.handleVolumeKeyUp(
                isVolumeUp = (keyCode == KeyEvent.KEYCODE_VOLUME_UP)
            )
            if (handled) return true
        }
        return super.onKeyUp(keyCode, event)
    }

    override fun onStart() {
        super.onStart()
        if (!AppCaptureSaveCoordinator.hasPendingSaves()) {
            CaptureSaveForegroundService.stop(applicationContext)
        }
    }

    override fun onStop() {
        if (!isChangingConfigurations) {
            // Gracefully stop & flush active video recordings (writes MP4 moov header cleanly)
            // BEFORE checking pending saves so the foreground service stays alive while finalizing.
            cameraViewModel.stopActiveRecordingForInterruption("lifecycle_on_stop")
            if (AppCaptureSaveCoordinator.hasPendingSaves()) {
                CaptureSaveForegroundService.startIfSavesPending(applicationContext)
            }
        }
        super.onStop()
    }

    override fun onDestroy() {
        unregisterRecordingInterruptionReceiver()
        if (!isChangingConfigurations) {
            cameraViewModel.clearEditorDraft(deleteExternalTemp = true)
            com.example.editor.EditorDraftManager.clearDraftFilesOnExit(applicationContext)
        }
        super.onDestroy()
    }

    private fun registerRecordingInterruptionReceiver() {
        if (isInterruptionReceiverRegistered) return
        val filter = IntentFilter().apply {
            VIDEO_INTERRUPTION_ACTIONS.forEach { addAction(it) }
        }
        try {
            ContextCompat.registerReceiver(
                this,
                recordingInterruptionReceiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED
            )
            isInterruptionReceiverRegistered = true
        } catch (_: Throwable) {}
    }

    private fun unregisterRecordingInterruptionReceiver() {
        if (!isInterruptionReceiverRegistered) return
        isInterruptionReceiverRegistered = false
        try {
            unregisterReceiver(recordingInterruptionReceiver)
        } catch (_: Throwable) {}
    }

    companion object {
        val VIDEO_INTERRUPTION_ACTIONS: Set<String> = setOf(
            Intent.ACTION_SCREEN_OFF,
            Intent.ACTION_SHUTDOWN,
            Intent.ACTION_BATTERY_LOW
        )

        fun shouldKeepScreenOn(state: CameraUiState): Boolean {
            return state.isKeepScreenAwakeEnabled ||
                state.isRecordingVideo ||
                state.isTimelapseRecording
        }
    }
}
