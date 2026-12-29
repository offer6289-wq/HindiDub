package com.hindidub.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hindidub.app.ui.MainScreen
import com.hindidub.app.ui.MainViewModel
import com.hindidub.app.ui.theme.HindiDubTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )

        setContent {
            HindiDubTheme {
                val state by viewModel.uiState.collectAsStateWithLifecycle()
                val lifecycleOwner = LocalLifecycleOwner.current

                // Re-check Hindi TTS voice whenever the user returns from TTS Settings
                DisposableEffect(lifecycleOwner) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_RESUME) {
                            viewModel.checkHindiTts()
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                }

                val pickVideoLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument()
                ) { uri ->
                    if (uri != null) {
                        viewModel.onVideoSelected(uri)
                    }
                }

                val notificationPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) {
                    // Proceed regardless of grant so dubbing still works in-app
                    viewModel.startDubbing()
                }

                MainScreen(
                    state = state,
                    onSelectInputMode = viewModel::setInputMode,
                    onYouTubeUrlChanged = viewModel::updateYouTubeUrl,
                    onPickVideo = { pickVideoLauncher.launch(arrayOf("video/*")) },
                    onSelectLanguage = viewModel::selectLanguage,
                    onRetryDownload = viewModel::retryModelDownload,
                    onOpenTtsSettings = viewModel::openTtsSettings,
                    onStartDubbing = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            ContextCompat.checkSelfPermission(
                                this@MainActivity,
                                Manifest.permission.POST_NOTIFICATIONS
                            ) != PackageManager.PERMISSION_GRANTED
                        ) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            viewModel.startDubbing()
                        }
                    },
                    onCancelDubbing = viewModel::cancelDubbing,
                    onOpenSavedVideo = viewModel::openSavedVideo,
                    onShareSavedVideo = viewModel::shareSavedVideo,
                    onToggleSegment = viewModel::toggleSegmentExpanded,
                    onDismissError = viewModel::dismissError,
                    onShowLimitsDialog = viewModel::setLimitsDialogVisible
                )
            }
        }
    }
}
