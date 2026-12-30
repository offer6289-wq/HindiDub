package com.hindidub.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hindidub.app.ui.MainScreen
import com.hindidub.app.ui.MainViewModel
import com.hindidub.app.ui.SettingsScreen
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
                    if (uri != null) viewModel.onVideoSelected(uri)
                }

                val pickFolderLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocumentTree()
                ) { uri ->
                    if (uri != null) viewModel.onSaveFolderPicked(uri)
                }

                val notificationPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) {
                    viewModel.startDubbing()
                }

                if (state.showSettingsScreen) {
                    BackHandler(onBack = viewModel::closeSettings)
                    SettingsScreen(
                        state = state,
                        onBack = viewModel::closeSettings,
                        onSelectAsrEngine = viewModel::selectAsrEngine,
                        onSelectTranslationMode = viewModel::selectTranslationMode,
                        onSelectOnlineProvider = viewModel::selectOnlineProvider,
                        onSelectOnlineStyle = viewModel::selectOnlineStyle,
                        onSaveDefaultStyleOrder = viewModel::saveDefaultCustomStyleOrder,
                        onClearStyleOrderHistory = viewModel::clearStyleOrderHistory,
                        onPreviewStyleOrder = viewModel::previewStyleOrder,
                        onSaveOnlineApiKey = viewModel::saveOnlineApiKey,
                        onClearOnlineApiKey = viewModel::clearOnlineApiKey,
                        onDownloadOptionalModel = { id -> viewModel.downloadOptionalModel(id, autoSelectOnComplete = true) },
                        onPauseOptionalModel = viewModel::pauseOptionalDownload,
                        onDeleteOptionalModel = viewModel::deleteOptionalModel,
                        onDownloadMtBundle = { id -> viewModel.downloadMtBundle(id, autoSelectOnComplete = true) },
                        onPauseMtBundle = viewModel::pauseMtDownload,
                        onDeleteMtBundle = viewModel::deleteMtBundle,
                        onDismissInfo = viewModel::dismissInfo,
                        onSelectTtsModel = viewModel::selectTtsModel,
                        onDownloadModel = viewModel::downloadTtsModel,
                        onDownloadAllModels = viewModel::downloadAllTtsModels,
                        onCancelModelDownload = viewModel::cancelTtsDownload,
                        onDeleteModel = viewModel::deleteTtsModel,
                        onPreviewVoice = viewModel::previewVoice,
                        onDownloadThenPreview = viewModel::downloadThenPreview,
                        onStopPreview = viewModel::stopVoicePreview,
                        onSelectKokoroSpeaker = viewModel::selectKokoroSpeaker,
                        onSelectSupertonicSpeaker = viewModel::selectSupertonicSpeaker,
                        onSelectOutputMode = viewModel::selectOutputMode,
                        onSelectAudioFormat = viewModel::selectAudioFormat,
                        onChooseSaveFolder = { pickFolderLauncher.launch(null) },
                        onResetSaveFolder = viewModel::resetSaveFolder,
                        onClearCache = viewModel::clearTranscriptCache
                    )
                } else {
                    MainScreen(
                        state = state,
                        onOpenSettings = viewModel::openSettings,
                        onDownloadNllbNow = viewModel::downloadNllbAndSwitchFromBanner,
                        onApplyVideoStyleOrder = viewModel::applyVideoOnlyStyleOrder,
                        onSaveDefaultStyleOrder = viewModel::saveDefaultCustomStyleOrder,
                        onClearVideoStyleOrder = viewModel::clearVideoOnlyStyleOrder,
                        onClearStyleOrderHistory = viewModel::clearStyleOrderHistory,
                        onPreviewStyleOrder = viewModel::previewStyleOrder,
                        onSelectInputMode = viewModel::setInputMode,
                        onYouTubeUrlChanged = viewModel::updateYouTubeUrl,
                        onPickVideo = { pickVideoLauncher.launch(arrayOf("video/*")) },
                        onSelectLanguage = viewModel::selectLanguage,
                        onRetryDownload = viewModel::retryAsrModelDownload,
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
                        onToggleInAppPlayer = viewModel::toggleInAppPlayer,
                        onCloseInAppPlayer = viewModel::closeInAppPlayer,
                        onOpenSavedResult = viewModel::openSavedResult,
                        onShareSavedResult = viewModel::shareSavedResult,
                        onToggleSegment = viewModel::toggleSegmentExpanded,
                        onDismissError = viewModel::dismissError,
                        onDismissInfo = viewModel::dismissInfo,
                        onShowLimitsDialog = viewModel::setLimitsDialogVisible
                    )
                }
            }
        }
    }
}
