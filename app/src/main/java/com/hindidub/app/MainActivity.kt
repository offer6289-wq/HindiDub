package com.hindidub.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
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
                val pickVideoLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument()
                ) { uri ->
                    if (uri != null) {
                        viewModel.onVideoSelected(uri)
                    }
                }

                MainScreen(
                    state = state,
                    onPickVideo = {
                        pickVideoLauncher.launch(arrayOf("video/*"))
                    },
                    onSelectLanguage = viewModel::selectLanguage,
                    onRetryDownload = viewModel::retryModelDownload,
                    onStartTranscription = viewModel::startTranscription,
                    onCancelTranscription = viewModel::cancelTranscription,
                    onToggleSegment = viewModel::toggleSegmentExpanded,
                    onDismissError = viewModel::dismissError,
                    onShowLimitsDialog = viewModel::setLimitsDialogVisible
                )
            }
        }
    }
}
