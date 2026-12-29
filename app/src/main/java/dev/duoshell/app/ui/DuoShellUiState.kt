/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntRect
import dev.duoime.core.sketch.SketchMode
import dev.duoime.engine.lite.LiteEngineSnapshot
import dev.duoime.runtime.host.DuoImeSafPickKind
import dev.duoime.runtime.sketch.SketchBackgroundImporter
import dev.duoime.ui.sketch.SketchBoardState as DuoSketchBoardState
import dev.duoshell.app.deck.DeckLayoutConfig
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.feedback.KeyFeedbackController
import dev.duoshell.app.feedback.rememberKeyFeedbackController
import dev.duoshell.app.ime.duo.DuoShellDuoImeHost
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckBayModule
import dev.duoshell.app.settings.DeckHandMode
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.ssh.HostProfile
import dev.duoshell.app.ssh.ShellSession
import dev.duoshell.app.ssh.SshSessionManager
import dev.duoshell.app.ssh.UploadFileTooLargeException
import dev.duoshell.app.ssh.UploadSourcePermissionException
import dev.duoshell.app.ssh.UploadSourceReadException
import dev.duoshell.app.ssh.buildSafeUploadFileName
import dev.duoshell.app.ssh.resolvePickedFileMetadata
import dev.duoshell.app.ui.components.AuroraMotionState
import dev.duoshell.app.ui.components.BOOK_READER_DEFAULT_FONT_SP
import dev.duoshell.app.ui.components.BookDocument
import dev.duoshell.app.ui.components.EnglishBubbleUiState
import dev.duoshell.app.ui.components.FingerStrikeAnchor
import dev.duoshell.app.ui.components.FlickDirection
import dev.duoshell.app.ui.components.HerdrBoardPollingConfig
import dev.duoshell.app.ui.components.HerdrBoardPollingEffect
import dev.duoshell.app.ui.components.HerdrBoardState
import dev.duoshell.app.ui.components.HostTelemetryState
import dev.duoshell.app.ui.components.KeyStrikeAnchorReport
import dev.duoshell.app.ui.components.ModifierIndicatorState
import dev.duoshell.app.ui.components.MultiTouchKeySessionListener
import dev.duoshell.app.ui.components.QuickShelfEntry
import dev.duoshell.app.ui.components.SketchHostStatus
import dev.duoshell.app.ui.components.SketchStatusCode
import dev.duoshell.app.ui.components.TelemetryPollingEffect
import dev.duoshell.app.ui.components.TheaterSignalBus
import dev.duoshell.app.ui.components.buildPhysicsSceneFromDuoBoard
import dev.duoshell.app.ui.components.encodeSketchPhysicsScene
import dev.duoshell.app.ui.components.rememberAuroraMotionState
import dev.duoshell.app.ui.components.toHerdrBoardStrings
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.terminal.TerminalCursorAnchor
import dev.duoshell.terminal.TerminalPointerController
import dev.duoshell.terminal.TerminalPointerDragMode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val POINTER_IDLE_HIDE_DELAY_MS = 6_000L
private const val SELECTION_FLASH_HOLD_MS = 500L
private const val SKETCH_HOST_STATUS_HIDE_DELAY_MS = 2_600L

/**
 * Aggregated snapshot of ViewModel and session streams consumed by [DuoShellScreen].
 */
@Stable
data class DuoShellStreamSnapshot(
    val settings: AppSettings,
    val layoutConfig: DeckLayoutConfig?,
    val imeSnapshot: LiteEngineSnapshot,
    val modifiers: ModifierIndicatorState,
    val quickShelfEntries: List<QuickShelfEntry>,
    val sessions: List<ShellSession>,
    val activeSession: ShellSession?,
    val activeSessionIds: Set<String>,
    val savedProfiles: List<HostProfile>,
    val englishBubbleState: EnglishBubbleUiState = EnglishBubbleUiState(),
    val bookReaderDocument: BookDocument? = null,
    val bookReaderFontSizeSp: Float = BOOK_READER_DEFAULT_FONT_SP,
    val bookReaderHideProcess: Boolean = false,
    val bookReaderRefreshing: Boolean = false,
    val bookReaderOpenGeneration: Long = 0L,
    val remoteFileDownload: RemoteFileDownloadState? = null
)

@Composable
fun rememberDuoShellStreamSnapshot(viewModel: DuoShellViewModel): DuoShellStreamSnapshot {
    val settings by viewModel.settingsRepo.settings.collectAsState()
    val layoutConfig by viewModel.deckLayout.collectAsState()
    val imeSnapshot by viewModel.imeSnapshot.collectAsState()
    val modifiers by viewModel.modifierState.collectAsState()
    val englishBubbleState by viewModel.englishBubbleState.collectAsState()
    val quickShelfEntries by viewModel.quickShelfEntries.collectAsState()
    val bookReaderDocument by viewModel.bookReaderDocument.collectAsState()
    val bookReaderFontSizeSp by viewModel.bookReaderFontSizeSp.collectAsState()
    val bookReaderHideProcess by viewModel.bookReaderHideProcess.collectAsState()
    val bookReaderRefreshing by viewModel.bookReaderRefreshing.collectAsState()
    val bookReaderOpenGeneration by viewModel.bookReaderOpenGeneration.collectAsState()
    val remoteFileDownload by viewModel.remoteFileDownloadState.collectAsState()

    val sessions by SshSessionManager.sessions.collectAsState()
    val activeSessionId by SshSessionManager.activeSessionId.collectAsState()
    val savedProfiles by viewModel.credentialVault.profiles.collectAsState()

    val activeSession = sessions.find { it.id == activeSessionId } ?: sessions.firstOrNull()
    val activeSessionIds = remember(sessions) {
        sessions.mapTo(HashSet()) { it.id }
    }

    return remember(
        settings,
        layoutConfig,
        imeSnapshot,
        modifiers,
        englishBubbleState,
        quickShelfEntries,
        bookReaderDocument,
        bookReaderFontSizeSp,
        bookReaderHideProcess,
        bookReaderRefreshing,
        bookReaderOpenGeneration,
        remoteFileDownload,
        sessions,
        activeSession,
        activeSessionIds,
        savedProfiles
    ) {
        DuoShellStreamSnapshot(
            settings = settings,
            layoutConfig = layoutConfig,
            imeSnapshot = imeSnapshot,
            modifiers = modifiers,
            quickShelfEntries = quickShelfEntries,
            sessions = sessions,
            activeSession = activeSession,
            activeSessionIds = activeSessionIds,
            savedProfiles = savedProfiles,
            englishBubbleState = englishBubbleState,
            bookReaderDocument = bookReaderDocument,
            bookReaderFontSizeSp = bookReaderFontSizeSp,
            bookReaderHideProcess = bookReaderHideProcess,
            bookReaderRefreshing = bookReaderRefreshing,
            bookReaderOpenGeneration = bookReaderOpenGeneration,
            remoteFileDownload = remoteFileDownload
        )
    }
}

/**
 * Consolidates Aurora strike impulse sequencing with [rememberAuroraMotionState].
 */
@Stable
class AuroraStrikeState internal constructor(
    initialMotionState: AuroraMotionState = AuroraMotionState(),
    private val onMarkInteraction: () -> Unit = {}
) {
    var strikeSeq by mutableIntStateOf(0)
        internal set

    internal var motionState: AuroraMotionState = initialMotionState

    val phaseRad: Float
        get() = motionState.phaseRad

    val energy: Float
        get() = motionState.energy

    fun effectiveEnergy(suppressed: Boolean): Float = if (suppressed) 0f else motionState.energy

    fun strike() {
        onMarkInteraction()
        strikeSeq++
    }
}

@Composable
fun rememberAuroraStrikeState(visualTheme: DeckVisualTheme, onMarkInteraction: () -> Unit): AuroraStrikeState {
    val currentOnMarkInteraction by rememberUpdatedState(onMarkInteraction)
    val state = remember {
        AuroraStrikeState(
            onMarkInteraction = { currentOnMarkInteraction() }
        )
    }
    state.motionState = rememberAuroraMotionState(
        visualTheme = visualTheme,
        strikeSeq = state.strikeSeq
    )
    return state
}

/**
 * Holds terminal layout bounds, cursor anchor, finger strike anchor, and floating candidate bounds.
 */
@Stable
class DeckOverlayAnchorState internal constructor(
    private val onMarkInteraction: () -> Unit = {}
) {
    var rootPosInRoot by mutableStateOf(Offset.Zero)
        internal set

    var rootWidthPx by mutableIntStateOf(0)
        internal set

    var lastStrikeRootXPx by mutableStateOf<Float?>(null)
        internal set

    var terminalPaneLeftPx by mutableIntStateOf(0)
        internal set

    var terminalPaneTopPx by mutableIntStateOf(0)
        internal set

    var terminalPaneWidthPx by mutableIntStateOf(0)
        internal set

    internal var terminalCursorAnchorState: MutableState<TerminalCursorAnchor?> = mutableStateOf(null)

    var terminalCursorAnchor: TerminalCursorAnchor?
        get() = terminalCursorAnchorState.value
        internal set(value) {
            terminalCursorAnchorState.value = value
        }

    var strikeCounter by mutableLongStateOf(0L)
        internal set

    internal var fingerStrikeAnchorState: MutableState<FingerStrikeAnchor?> = mutableStateOf(null)

    internal var fingerStrikeAnchor: FingerStrikeAnchor?
        get() = fingerStrikeAnchorState.value
        set(value) {
            fingerStrikeAnchorState.value = value
        }

    var floatingBarBounds by mutableStateOf<IntRect?>(null)
        internal set

    fun updateRootPosition(posInRoot: Offset, widthPx: Int = rootWidthPx) {
        rootPosInRoot = posInRoot
        rootWidthPx = widthPx
    }

    fun updateTerminalPaneBounds(posInRoot: Offset, widthPx: Int) {
        terminalPaneLeftPx = (posInRoot.x - rootPosInRoot.x).roundToInt()
        terminalPaneTopPx = (posInRoot.y - rootPosInRoot.y).roundToInt()
        terminalPaneWidthPx = widthPx
    }

    fun updateTerminalCursorAnchor(anchor: TerminalCursorAnchor) {
        terminalCursorAnchor = anchor
    }

    fun updateFloatingBarBounds(bounds: IntRect?) {
        floatingBarBounds = bounds
    }

    fun reportKeyStrikeAnchor(report: KeyStrikeAnchorReport) {
        onMarkInteraction()
        val nextSeq = strikeCounter + 1L
        strikeCounter = nextSeq
        lastStrikeRootXPx = report.anchorRootX
        fingerStrikeAnchor = FingerStrikeAnchor(
            anchorXPx = report.anchorRootX - rootPosInRoot.x,
            keyTopYPx = report.keyTopRootY - rootPosInRoot.y,
            keyBottomYPx = report.keyBottomRootY - rootPosInRoot.y,
            strikeSeq = nextSeq
        )
    }

    fun resolveNormalizedStrikeX(handMode: DeckHandMode): Float? {
        val strikeRootX = lastStrikeRootXPx ?: return null
        val localX = strikeRootX - rootPosInRoot.x
        return when (handMode) {
            DeckHandMode.SPLIT -> {
                if (rootWidthPx <= 0) null else (localX / rootWidthPx.toFloat()).coerceIn(0f, 1f)
            }
            DeckHandMode.LEFT_ONE_HANDED -> {
                if (terminalPaneLeftPx <= 0) null else (localX / terminalPaneLeftPx.toFloat()).coerceIn(0f, 1f)
            }
            DeckHandMode.RIGHT_ONE_HANDED -> {
                val deckStart = terminalPaneLeftPx + terminalPaneWidthPx
                val deckWidth = rootWidthPx - deckStart
                if (deckWidth <= 0) null else ((localX - deckStart) / deckWidth.toFloat()).coerceIn(0f, 1f)
            }
        }
    }
}

@Composable
fun rememberDeckOverlayAnchorState(
    activeSessionId: String?,
    handMode: DeckHandMode,
    onMarkInteraction: () -> Unit
): DeckOverlayAnchorState {
    val currentOnMarkInteraction by rememberUpdatedState(onMarkInteraction)
    val state = remember {
        DeckOverlayAnchorState(
            onMarkInteraction = { currentOnMarkInteraction() }
        )
    }
    state.terminalCursorAnchorState = remember(activeSessionId) {
        mutableStateOf<TerminalCursorAnchor?>(null)
    }
    state.fingerStrikeAnchorState = remember(handMode) {
        mutableStateOf<FingerStrikeAnchor?>(null)
    }
    return state
}

internal data class SketchControllerCallbacks(
    val activeSessionProvider: () -> ShellSession?,
    val onMarkInteraction: () -> Unit,
    val onExpandModal: () -> Unit,
    val onSketchUploaded: (ShellSession, String) -> Unit
)

internal data class SketchHostLaunchers(
    val onMarkInteraction: () -> Unit,
    val onExpandModal: () -> Unit,
    val onReassertImmersive: () -> Unit,
    val onPickUploadFile: (((Uri) -> Unit) -> Boolean)? = null
)

/**
 * Coordinates DuoIME whiteboard background loading, clipboard image paste, PNG SSH upload,
 * direct 100 MiB file transfer, and Theater physics scene export over a single shared board state.
 */
@Stable
class DeckSketchController internal constructor(
    private val context: Context,
    private val coroutineScope: CoroutineScope,
    private val callbacks: SketchControllerCallbacks,
    externalBoardState: DuoSketchBoardState? = null
) {
    val boardState: DuoSketchBoardState =
        externalBoardState ?: DuoSketchBoardState(pinnedMode = SketchMode.WHITEBOARD)

    var isBusy by mutableStateOf(false)
        internal set

    var hostStatus by mutableStateOf<SketchHostStatus?>(null)
        internal set

    private var hostStatusSeq: Long = 0L

    internal var onLaunchFilePicker: () -> Boolean = { false }
    internal var onLaunchPhotoPicker: () -> Boolean = { false }

    internal fun showHostStatus(code: SketchStatusCode, fallbackMessage: String, isError: Boolean) {
        // Clear DuoIME's in-canvas banner immediately so two status pills never stack simultaneously.
        boardState.clearStatus()
        hostStatusSeq += 1L
        hostStatus = SketchHostStatus(
            code = code,
            fallbackMessage = fallbackMessage,
            isError = isError,
            seq = hostStatusSeq
        )
    }

    internal fun clearHostStatus() {
        hostStatus = null
    }

    fun pasteImage() {
        callbacks.onMarkInteraction()
        if (isBusy) return
        val uri = SketchBackgroundImporter.readClipboardImageUri(context)
        if (uri == null) {
            showHostStatus(
                code = SketchStatusCode.CLIPBOARD_NO_IMAGE,
                fallbackMessage = "剪贴板中无可用图片",
                isError = true
            )
            return
        }
        coroutineScope.launch {
            isBusy = true
            try {
                val bitmap = withContext(Dispatchers.IO) {
                    SketchBackgroundImporter.decodeBoundedSoftwareBitmap(context, uri)
                }
                if (bitmap != null) {
                    boardState.setBackgroundBitmap(bitmap)
                    showHostStatus(
                        code = SketchStatusCode.BACKGROUND_LOADED,
                        fallbackMessage = "✓ 已加载底图",
                        isError = false
                    )
                } else {
                    showHostStatus(
                        code = SketchStatusCode.IMAGE_DECODE_FAILED,
                        fallbackMessage = "图片解码失败",
                        isError = true
                    )
                }
            } finally {
                isBusy = false
            }
        }
    }

    fun pickBackgroundPhoto() {
        callbacks.onMarkInteraction()
        if (isBusy) return
        if (!onLaunchPhotoPicker()) {
            showHostStatus(
                code = SketchStatusCode.FILE_PICKER_UNAVAILABLE,
                fallbackMessage = "无法打开系统文件选择器",
                isError = true
            )
        }
    }

    fun clearBackgroundImage() {
        callbacks.onMarkInteraction()
        if (isBusy || !boardState.hasBackgroundImage) return
        boardState.setBackgroundBitmap(null)
        showHostStatus(
            code = SketchStatusCode.CLEARED_BACKGROUND,
            fallbackMessage = "已清除底图",
            isError = false
        )
    }

    fun pickFile() {
        callbacks.onMarkInteraction()
        if (isBusy) return
        val targetSession = callbacks.activeSessionProvider()
        if (targetSession == null || !targetSession.canUploadFiles()) {
            showHostStatus(
                code = SketchStatusCode.NO_ACTIVE_SESSION,
                fallbackMessage = "当前会话未连接，无法上传",
                isError = true
            )
            return
        }
        if (!onLaunchFilePicker()) {
            showHostStatus(
                code = SketchStatusCode.FILE_PICKER_UNAVAILABLE,
                fallbackMessage = "无法打开系统文件选择器",
                isError = true
            )
        }
    }

    fun sendToTheater(onAppliedScene: (String) -> Unit): Boolean {
        callbacks.onMarkInteraction()
        if (isBusy) return false
        val scene = buildPhysicsSceneFromDuoBoard(boardState)
        if (scene == null) {
            showHostStatus(
                code = SketchStatusCode.THEATER_SCENE_EMPTY,
                fallbackMessage = "请先绘制笔迹再入戏",
                isError = true
            )
            return false
        }
        val sceneJson = encodeSketchPhysicsScene(scene)
        onAppliedScene(sceneJson)
        showHostStatus(
            code = SketchStatusCode.THEATER_SCENE_APPLIED,
            fallbackMessage = "🎭 涂鸦已导入物理剧场",
            isError = false
        )
        return true
    }

    fun expandModal() {
        callbacks.onMarkInteraction()
        callbacks.onExpandModal()
    }

    fun uploadPngBytes(pngBytes: ByteArray) {
        callbacks.onMarkInteraction()
        boardState.clearStatus()
        if (isBusy || pngBytes.isEmpty()) return
        val targetSession = callbacks.activeSessionProvider()
        if (targetSession == null) {
            showHostStatus(
                code = SketchStatusCode.NO_ACTIVE_SESSION,
                fallbackMessage = "当前会话未连接，无法上传",
                isError = true
            )
            return
        }
        coroutineScope.launch {
            performPngBytesUpload(targetSession, pngBytes)
        }
    }

    internal suspend fun handlePickedPhotoUri(uri: Uri) {
        callbacks.onMarkInteraction()
        if (isBusy) return
        isBusy = true
        try {
            val bitmap = withContext(Dispatchers.IO) {
                SketchBackgroundImporter.decodeBoundedSoftwareBitmap(context, uri)
            }
            if (bitmap != null) {
                boardState.setBackgroundBitmap(bitmap)
                showHostStatus(
                    code = SketchStatusCode.BACKGROUND_LOADED,
                    fallbackMessage = "✓ 已加载底图",
                    isError = false
                )
            } else {
                showHostStatus(
                    code = SketchStatusCode.IMAGE_DECODE_FAILED,
                    fallbackMessage = "图片解码失败",
                    isError = true
                )
            }
        } finally {
            isBusy = false
        }
    }

    internal suspend fun handlePickedFileUri(uri: Uri) {
        callbacks.onMarkInteraction()
        if (isBusy) return
        val targetSession = callbacks.activeSessionProvider()
        if (targetSession == null || !targetSession.canUploadFiles()) {
            showHostStatus(
                code = SketchStatusCode.NO_ACTIVE_SESSION,
                fallbackMessage = "当前会话未连接，无法上传",
                isError = true
            )
            return
        }
        isBusy = true
        showHostStatus(
            code = SketchStatusCode.FILE_UPLOADING,
            fallbackMessage = "⏳ 正在传输文件...",
            isError = false
        )
        try {
            val meta = resolvePickedFileMetadata(context, uri)
            val timestampSuffix = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
            val uploadFileName = buildSafeUploadFileName(
                rawDisplayName = meta.displayName,
                mimeType = meta.mimeType,
                timestampSuffix = timestampSuffix
            )
            targetSession.uploadFileStream(
                context = context,
                fileName = uploadFileName,
                openInputStream = { context.contentResolver.openInputStream(uri) },
                reportedSizeBytes = meta.reportedSizeBytes
            ).onSuccess { uploadedPath ->
                callbacks.onSketchUploaded(targetSession, uploadedPath)
                showHostStatus(SketchStatusCode.PATH_INSERTED, "✓ 已填入路径", isError = false)
            }.onFailure { err ->
                showFileUploadError(err)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            showFileUploadError(e)
        } finally {
            isBusy = false
        }
    }

    private fun showFileUploadError(err: Throwable) {
        when (err) {
            is UploadFileTooLargeException -> showHostStatus(
                SketchStatusCode.FILE_TOO_LARGE,
                "文件过大（上限 100 MiB）",
                isError = true
            )
            is UploadSourcePermissionException,
            is SecurityException -> showHostStatus(
                SketchStatusCode.FILE_NO_PERMISSION,
                "缺少文件读取权限",
                isError = true
            )
            is UploadSourceReadException -> showHostStatus(
                SketchStatusCode.FILE_READ_FAILED,
                err.message ?: "无法读取所选文件",
                isError = true
            )
            else -> showHostStatus(
                SketchStatusCode.UPLOAD_FAILED,
                err.message ?: "上传失败",
                isError = true
            )
        }
    }

    private suspend fun performPngBytesUpload(targetSession: ShellSession, pngBytes: ByteArray) {
        isBusy = true
        showHostStatus(
            code = SketchStatusCode.FILE_UPLOADING,
            fallbackMessage = "⏳ 正在传输文件...",
            isError = false
        )
        try {
            val fileStem = "sketch_${
                SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
            }"
            targetSession.uploadSketchPng(
                context = context,
                pngBytes = pngBytes,
                fileStem = fileStem
            ).onSuccess { uploadedPath ->
                callbacks.onSketchUploaded(targetSession, uploadedPath)
                showHostStatus(SketchStatusCode.PATH_INSERTED, "✓ 已填入路径", isError = false)
            }.onFailure { err ->
                showHostStatus(
                    SketchStatusCode.UPLOAD_FAILED,
                    err.message ?: "上传失败",
                    isError = true
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            showHostStatus(
                SketchStatusCode.UPLOAD_FAILED,
                e.message ?: "上传失败",
                isError = true
            )
        } finally {
            isBusy = false
        }
    }
}

@Composable
internal fun rememberDeckSketchController(
    viewModel: DuoShellViewModel,
    activeSession: ShellSession?,
    duoImeHost: DuoShellDuoImeHost?,
    launchers: SketchHostLaunchers
): DeckSketchController {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val currentActiveSession by rememberUpdatedState(activeSession)
    val currentLaunchers by rememberUpdatedState(launchers)
    val externalBoard = duoImeHost?.whiteboardBoardState

    val controller = remember(context, coroutineScope, viewModel, externalBoard) {
        DeckSketchController(
            context = context,
            coroutineScope = coroutineScope,
            callbacks = SketchControllerCallbacks(
                activeSessionProvider = { currentActiveSession },
                onMarkInteraction = { currentLaunchers.onMarkInteraction() },
                onExpandModal = { currentLaunchers.onExpandModal() },
                onSketchUploaded = viewModel::onSketchUploaded
            ),
            externalBoardState = externalBoard
        )
    }

    val fallbackFilePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        currentLaunchers.onReassertImmersive()
        if (uri == null) return@rememberLauncherForActivityResult
        coroutineScope.launch {
            controller.handlePickedFileUri(uri)
        }
    }
    val fallbackPhotoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        currentLaunchers.onReassertImmersive()
        if (uri == null) return@rememberLauncherForActivityResult
        coroutineScope.launch {
            controller.handlePickedPhotoUri(uri)
        }
    }

    controller.onLaunchFilePicker = {
        val activityPicker = currentLaunchers.onPickUploadFile
        if (activityPicker != null) {
            activityPicker { uri ->
                coroutineScope.launch {
                    controller.handlePickedFileUri(uri)
                }
            }
        } else {
            runCatching { fallbackFilePickerLauncher.launch("*/*") }.isSuccess
        }
    }
    controller.onLaunchPhotoPicker = {
        if (duoImeHost != null) {
            duoImeHost.runtime.requestSafPick(DuoImeSafPickKind.SKETCH_BACKGROUND_PHOTO)
        } else {
            runCatching { fallbackPhotoPickerLauncher.launch("image/*") }.isSuccess
        }
    }

    LaunchedEffect(controller.hostStatus?.seq, controller.isBusy) {
        if (controller.hostStatus != null && !controller.isBusy) {
            delay(SKETCH_HOST_STATUS_HIDE_DELAY_MS)
            controller.clearHostStatus()
        }
    }
    LaunchedEffect(controller.boardState.statusNonce) {
        if (controller.boardState.statusCode != null && !controller.isBusy) {
            controller.clearHostStatus()
        }
    }

    return controller
}

@Stable
internal class DuoShellCoreStates(
    val dialogs: DuoShellDialogState,
    val screensaver: OledScreensaverState,
    val voice: VoiceInputUiState,
    val deckVisibility: DeckVisibilityState = DeckVisibilityState(),
    val terminalPointer: TerminalPointerController = TerminalPointerController()
)

@Stable
internal class DuoShellBayStates(
    val telemetry: HostTelemetryState,
    val herdrBoard: HerdrBoardState
)

@Stable
internal class DuoShellEffectStates(
    val aurora: AuroraStrikeState,
    val anchors: DeckOverlayAnchorState,
    val sketch: DeckSketchController,
    val bay: DuoShellBayStates,
    val feedbackController: KeyFeedbackController,
    val theaterSignals: TheaterSignalBus = TheaterSignalBus()
)

/**
 * Top-level UI state holder bundling collected streams, modal/voice/OLED controllers, and deck effects.
 */
@Stable
class DuoShellUiState internal constructor(
    private val streamsState: State<DuoShellStreamSnapshot>,
    private val core: DuoShellCoreStates,
    private val effects: DuoShellEffectStates,
    val keySessionListener: MultiTouchKeySessionListener,
    val duoImeHost: DuoShellDuoImeHost? = null
) {
    val streams: DuoShellStreamSnapshot
        get() = streamsState.value

    val dialogs: DuoShellDialogState
        get() = core.dialogs

    val screensaver: OledScreensaverState
        get() = core.screensaver

    val voice: VoiceInputUiState
        get() = core.voice

    internal val deckVisibility: DeckVisibilityState
        get() = core.deckVisibility

    val terminalPointer: TerminalPointerController
        get() = core.terminalPointer

    val aurora: AuroraStrikeState
        get() = effects.aurora

    val anchors: DeckOverlayAnchorState
        get() = effects.anchors

    val sketch: DeckSketchController
        get() = effects.sketch

    val telemetry: HostTelemetryState
        get() = effects.bay.telemetry

    val feedbackController: KeyFeedbackController
        get() = effects.feedbackController

    val theaterSignals: TheaterSignalBus
        get() = effects.theaterSignals

    val herdrBoard: HerdrBoardState
        get() = effects.bay.herdrBoard

    var einkRefreshSeq by mutableLongStateOf(0L)
        private set

    var systemImeComposingText by mutableStateOf("")
        private set

    fun requestEinkFullRefresh() {
        einkRefreshSeq++
    }

    fun updateSystemImeComposingText(text: String) {
        if (systemImeComposingText != text) {
            systemImeComposingText = text
        }
    }

    fun enterScreensaver() {
        voice.stopListening()
        dialogs.dismissAllDialogs()
        screensaver.activateManualScreensaver()
    }
}

@Composable
fun rememberDuoShellUiState(
    viewModel: DuoShellViewModel,
    onReassertImmersive: () -> Unit,
    dualScreenActive: Boolean = false,
    duoImeHost: DuoShellDuoImeHost? = null,
    onPickUploadFile: (((Uri) -> Unit) -> Boolean)? = null
): DuoShellUiState {
    val streams = rememberDuoShellStreamSnapshot(viewModel)
    val streamsState = rememberUpdatedState(streams)
    val dialogs = rememberDuoShellDialogState(sessions = streams.sessions)
    val deckVisibility = remember { DeckVisibilityState() }
    val terminalPointer = rememberTerminalPointerController(streams.activeSession?.id)
    val screensaver = remember {
        OledScreensaverState(initialSettings = streams.settings)
    }
    val voice = rememberVoiceInputState { spoken ->
        screensaver.recordUserInteraction()
        viewModel.commitVoiceSpeech(spoken)
    }
    OledScreensaverEffects(
        state = screensaver,
        settings = streams.settings,
        modalOrVoiceActive = dialogs.hasOpenModal ||
            voice.isListening ||
            streams.bookReaderDocument != null ||
            streams.remoteFileDownload != null,
        activeSession = streams.activeSession
    )

    val aurora = rememberAuroraStrikeState(
        visualTheme = streams.settings.visualTheme,
        onMarkInteraction = screensaver::recordUserInteraction
    )
    val anchors = rememberDeckOverlayAnchorState(
        activeSessionId = streams.activeSession?.id,
        handMode = streams.settings.handMode,
        onMarkInteraction = screensaver::recordUserInteraction
    )
    val sketch = rememberDeckSketchController(
        viewModel = viewModel,
        activeSession = streams.activeSession,
        duoImeHost = duoImeHost,
        launchers = SketchHostLaunchers(
            onMarkInteraction = screensaver::recordUserInteraction,
            onExpandModal = dialogs::openExpandedWhiteboard,
            onReassertImmersive = onReassertImmersive,
            onPickUploadFile = onPickUploadFile
        )
    )
    val configuration = LocalConfiguration.current
    val isPortraitLayout = resolveIsPortraitLayout(
        screenWidthDp = configuration.screenWidthDp.toFloat(),
        screenHeightDp = configuration.screenHeightDp.toFloat()
    )
    val boardModeActive = when {
        dualScreenActive -> deckVisibility.dualScreenBoardActive
        isPortraitLayout -> deckVisibility.portraitBoardActive
        else -> true
    }
    val baySlotAllowed = deckVisibility.isDeckVisible(dualScreenActive) &&
        !deckVisibility.isSingleScreenOverlayActive(dualScreenActive) &&
        boardModeActive
    val bayStates = rememberDuoShellBayStates(
        streams = streams,
        screensaver = screensaver,
        isPortraitLayout = isPortraitLayout,
        dualScreenActive = dualScreenActive,
        baySlotAllowed = baySlotAllowed,
        showExpandedHerdrBoard = dialogs.showExpandedHerdrBoard
    )
    val feedbackController = rememberKeyFeedbackController()
    val theaterSignals = remember { TheaterSignalBus() }
    val latestHandMode = rememberUpdatedState(streams.settings.handMode)
    val keySessionListener = remember(viewModel, screensaver, theaterSignals, anchors) {
        createKeySessionListener(
            viewModel = viewModel,
            onMarkInteraction = screensaver::recordUserInteraction,
            onRecordKeyImpulse = { spec ->
                theaterSignals.recordKeySpec(spec, anchors.resolveNormalizedStrikeX(latestHandMode.value))
            }
        )
    }

    return remember(
        streamsState,
        dialogs,
        deckVisibility,
        terminalPointer,
        screensaver,
        voice,
        aurora,
        anchors,
        sketch,
        bayStates,
        feedbackController,
        keySessionListener,
        duoImeHost
    ) {
        DuoShellUiState(
            streamsState = streamsState,
            core = DuoShellCoreStates(
                dialogs = dialogs,
                screensaver = screensaver,
                voice = voice,
                deckVisibility = deckVisibility,
                terminalPointer = terminalPointer
            ),
            effects = DuoShellEffectStates(
                aurora = aurora,
                anchors = anchors,
                sketch = sketch,
                bay = bayStates,
                feedbackController = feedbackController,
                theaterSignals = theaterSignals
            ),
            keySessionListener = keySessionListener,
            duoImeHost = duoImeHost
        )
    }
}

@Composable
private fun rememberTerminalPointerController(activeSessionId: String?): TerminalPointerController {
    val terminalPointer = remember { TerminalPointerController() }
    LaunchedEffect(activeSessionId) {
        terminalPointer.onSessionChanged(activeSessionId)
    }
    LaunchedEffect(terminalPointer.lastPointerInteractionSeq, terminalPointer.dragMode) {
        if (terminalPointer.visible && terminalPointer.dragMode == TerminalPointerDragMode.NONE) {
            delay(POINTER_IDLE_HIDE_DELAY_MS)
            terminalPointer.hidePointerIfIdle()
        }
    }
    LaunchedEffect(terminalPointer.selectionFlashSeq) {
        if (terminalPointer.selectionFlashSeq > 0L && terminalPointer.dragMode == TerminalPointerDragMode.NONE) {
            delay(SELECTION_FLASH_HOLD_MS)
            terminalPointer.clearLocalSelection()
        }
    }
    return terminalPointer
}

@Suppress("LongParameterList")
@Composable
private fun rememberDuoShellBayStates(
    streams: DuoShellStreamSnapshot,
    screensaver: OledScreensaverState,
    isPortraitLayout: Boolean,
    dualScreenActive: Boolean,
    baySlotAllowed: Boolean,
    showExpandedHerdrBoard: Boolean
): DuoShellBayStates {
    val telemetry = remember { HostTelemetryState() }
    TelemetryPollingEffect(
        telemetryState = telemetry,
        activeSession = streams.activeSession,
        activeSessionIds = streams.activeSessionIds,
        isTelemetrySlotVisible = isTelemetrySlotVisible(
            settings = streams.settings,
            isPortraitLayout = isPortraitLayout,
            dualScreenActive = dualScreenActive,
            deckVisible = baySlotAllowed,
            boardActive = baySlotAllowed
        ),
        protectionStage = screensaver.protectionStage
    )
    val herdrBoard = remember { HerdrBoardState() }
    val herdrStrings = LocalAppStrings.current.overlays.toHerdrBoardStrings()
    HerdrBoardPollingEffect(
        boardState = herdrBoard,
        activeSession = streams.activeSession,
        activeSessionIds = streams.activeSessionIds,
        config = HerdrBoardPollingConfig(
            isLiveBoardSlotVisible =
            isLiveBoardSlotVisible(
                settings = streams.settings,
                isPortraitLayout = isPortraitLayout,
                dualScreenActive = dualScreenActive,
                deckVisible = baySlotAllowed,
                boardActive = baySlotAllowed
            ) || showExpandedHerdrBoard,
            protectionStage = screensaver.protectionStage,
            configuredTarget = streams.settings.herdrBoardTarget,
            configuredHint = streams.settings.herdrBoardHint,
            isEinkTheme = streams.settings.visualTheme == DeckVisualTheme.EINK_MONOCHROME,
            strings = herdrStrings,
            terminalPaletteSpec = dev.duoshell.terminal.TerminalPaletteRegistry.specFor(
                streams.settings.effectiveTerminalPaletteId()
            )
        )
    )
    return remember(telemetry, herdrBoard) {
        DuoShellBayStates(telemetry = telemetry, herdrBoard = herdrBoard)
    }
}

internal fun isTelemetrySlotVisible(
    settings: AppSettings,
    isPortraitLayout: Boolean = false,
    dualScreenActive: Boolean = false,
    deckVisible: Boolean = true,
    boardActive: Boolean = false
): Boolean {
    if (!deckVisible) return false
    if (dualScreenActive) {
        return boardActive && settings.dualScreenBayModule == DeckBayModule.TELEMETRY
    }
    if (isPortraitLayout) {
        return boardActive && settings.portraitBayModule == DeckBayModule.TELEMETRY
    }
    return when (settings.handMode) {
        DeckHandMode.SPLIT ->
            settings.effectiveLeftSplitBayModule() == DeckBayModule.TELEMETRY ||
                settings.primaryBayModule == DeckBayModule.TELEMETRY
        DeckHandMode.LEFT_ONE_HANDED,
        DeckHandMode.RIGHT_ONE_HANDED ->
            settings.primaryBayModule == DeckBayModule.TELEMETRY
    }
}

internal fun isLiveBoardSlotVisible(
    settings: AppSettings,
    isPortraitLayout: Boolean = false,
    dualScreenActive: Boolean = false,
    deckVisible: Boolean = true,
    boardActive: Boolean = false
): Boolean {
    if (!deckVisible) return false
    if (dualScreenActive) {
        return boardActive && settings.dualScreenBayModule == DeckBayModule.LIVE_BOARD
    }
    if (isPortraitLayout) {
        return boardActive && settings.portraitBayModule == DeckBayModule.LIVE_BOARD
    }
    return when (settings.handMode) {
        DeckHandMode.SPLIT ->
            settings.effectiveLeftSplitBayModule() == DeckBayModule.LIVE_BOARD ||
                settings.primaryBayModule == DeckBayModule.LIVE_BOARD
        DeckHandMode.LEFT_ONE_HANDED,
        DeckHandMode.RIGHT_ONE_HANDED ->
            settings.primaryBayModule == DeckBayModule.LIVE_BOARD
    }
}

private fun createKeySessionListener(
    viewModel: DuoShellViewModel,
    onMarkInteraction: () -> Unit,
    onRecordKeyImpulse: (KeySpec) -> Unit = {}
): MultiTouchKeySessionListener = object : MultiTouchKeySessionListener {
    override fun onKeyDown(spec: KeySpec, pressToken: Any) {
        onMarkInteraction()
        onRecordKeyImpulse(spec)
        viewModel.onKeyDown(spec, pressToken)
    }

    override fun onKeyUp(spec: KeySpec, cancelled: Boolean, pressToken: Any) {
        onMarkInteraction()
        viewModel.onKeyUp(spec, cancelled, pressToken)
    }

    override fun onKeyRepeat(spec: KeySpec, pressToken: Any) {
        onMarkInteraction()
        viewModel.onKeyRepeat(spec, pressToken)
    }

    override fun onKeySwipeUpAdjust(spec: KeySpec, pressToken: Any) {
        onMarkInteraction()
        viewModel.onKeySwipeUpAdjust(spec, pressToken)
    }

    override fun onKeyFlickPreviewChanged(spec: KeySpec, direction: FlickDirection?, pressToken: Any) {
        viewModel.onKeyFlickPreviewChanged(spec, direction, pressToken)
    }

    override fun onKeyFlick(spec: KeySpec, direction: FlickDirection, pressToken: Any) {
        onMarkInteraction()
        viewModel.onKeyFlick(spec, direction, pressToken)
    }

    override fun cancelPendingDeferredKey(spec: KeySpec, pressToken: Any): Boolean =
        viewModel.cancelPendingDeferredKey(spec, pressToken)
}
