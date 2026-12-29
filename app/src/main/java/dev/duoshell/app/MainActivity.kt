/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.Display
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import dev.duoime.core.sketch.SketchMode
import dev.duoime.runtime.host.DuoImeHostBridges
import dev.duoime.runtime.host.DuoImeSafPickKind
import dev.duoime.runtime.host.DuoImeSafPickerHost
import dev.duoime.runtime.host.DuoImeVoicePermissionHost
import dev.duoime.runtime.voice.classifyVoicePermissionResult
import dev.duoime.ui.sketch.SketchBoardState
import dev.duoshell.app.ime.duo.DuoShellDuoImeHost
import dev.duoshell.app.ime.duo.DuoShellDuoImeHostCallbacks
import dev.duoshell.app.ime.duo.HardwareKeyboardHostBridge
import dev.duoshell.app.input.GamepadStickScrollBridge
import dev.duoshell.app.input.extractControllerMotionSample
import dev.duoshell.app.input.isJoystickInputSource
import dev.duoshell.app.settings.ScreenOrientationMode
import dev.duoshell.app.settings.toAndroidRequestedOrientation
import dev.duoshell.app.ssh.AntigravityMicBridge
import dev.duoshell.app.ui.CreateDocumentRequest
import dev.duoshell.app.ui.DuoShellActivityHost
import dev.duoshell.app.ui.DuoShellScreen
import dev.duoshell.app.ui.DuoShellViewModel
import dev.duoshell.app.ui.RemoteDownloadHostBridge
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.i18n.rememberAppStrings
import dev.duoshell.app.ui.theme.DuoShellTheme

class MainActivity : ComponentActivity() {

    private val viewModel: DuoShellViewModel by viewModels()
    private val gamepadStickBridge = GamepadStickScrollBridge()
    private val hardwareKeyboardBridge = HardwareKeyboardHostBridge()
    private val sharedWhiteboardBoard = SketchBoardState(pinnedMode = SketchMode.WHITEBOARD)
    private lateinit var duoImeHost: DuoShellDuoImeHost

    @Volatile
    private var allowSystemIme: Boolean = false
    private var hadPriorAudioPermissionPrompt: Boolean = false
    private var pendingSafPickKind: DuoImeSafPickKind? = null
    private var pendingUploadFileCallback: ((Uri) -> Unit)? = null
    private var pendingDownloadRequestId: Long? = null

    private val recordAudioPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val shouldShowRationale = ActivityCompat.shouldShowRequestPermissionRationale(
                this,
                Manifest.permission.RECORD_AUDIO
            )
            val outcome = classifyVoicePermissionResult(
                granted = granted,
                shouldShowRationaleBefore = hadPriorAudioPermissionPrompt,
                shouldShowRationaleAfter = shouldShowRationale,
                hadPriorPrompt = hadPriorAudioPermissionPrompt
            )
            if (::duoImeHost.isInitialized) {
                duoImeHost.runtime.voicePermissionChannel.deliver(outcome)
            }
            if (granted) {
                AntigravityMicBridge.notifyPermissionGranted()
            }
        }

    private val sketchPhotoPickerLauncher =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
            if (uri != null && ::duoImeHost.isInitialized) {
                duoImeHost.loadSketchBackgroundPhoto(uri)
            }
            applyImmersiveAndImePolicy()
        }

    private val directFileUploadLauncher =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
            val callback = pendingUploadFileCallback
            pendingUploadFileCallback = null
            if (uri != null) {
                callback?.invoke(uri)
            }
            applyImmersiveAndImePolicy()
        }

    private val safOpenDocumentLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            val kind = pendingSafPickKind
            pendingSafPickKind = null
            if (uri != null && ::duoImeHost.isInitialized) {
                handlePickedDocument(kind, uri)
            }
            applyImmersiveAndImePolicy()
        }

    private val safOpenTreeLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
            val kind = pendingSafPickKind
            pendingSafPickKind = null
            if (uri != null && ::duoImeHost.isInitialized) {
                handlePickedTree(kind, uri)
            }
            applyImmersiveAndImePolicy()
        }

    private val createDownloadDocumentLauncher =
        registerForActivityResult(DynamicCreateDocumentContract()) { uri: Uri? ->
            val requestId = pendingDownloadRequestId
            pendingDownloadRequestId = null
            if (requestId != null) {
                viewModel.onRemoteDownloadDestinationPicked(requestId, uri)
            } else if (uri != null) {
                viewModel.cleanupOrphanedDownloadUri(uri)
            }
            applyImmersiveAndImePolicy()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingDownloadRequestId = savedInstanceState
            ?.getLong(KEY_PENDING_DOWNLOAD_REQUEST_ID, -1L)
            ?.takeIf { it > 0L }

        // Keep screen comfortable during active SSH / AI Agent sessions & use full tablet cutout width
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        WindowCompat.setDecorFitsSystemWindows(window, false)
        duoImeHost = createDuoImeHost()
        AntigravityMicBridge.onPermissionRequired = ::requestAntigravityMicPermission
        applyImmersiveAndImePolicy()
        applyRequestedOrientation(viewModel.settingsRepo.settings.value.screenOrientationMode)

        setContent {
            val settings by viewModel.settingsRepo.settings.collectAsState()
            LaunchedEffect(settings.screenOrientationMode) {
                applyRequestedOrientation(settings.screenOrientationMode)
            }
            val appStrings = rememberAppStrings(settings.appLanguage)
            CompositionLocalProvider(LocalAppStrings provides appStrings) {
                DuoShellTheme(
                    visualTheme = settings.visualTheme,
                    neonGlassIntensity = settings.neonGlassIntensity
                ) {
                    DuoShellScreen(
                        viewModel = viewModel,
                        host = DuoShellActivityHost(
                            onReassertImmersive = ::applyImmersiveAndImePolicy,
                            gamepadStickBridge = gamepadStickBridge,
                            hardwareKeyboardBridge = hardwareKeyboardBridge,
                            duoImeHost = duoImeHost,
                            onAllowSystemImeChanged = ::updateAllowSystemIme,
                            onRelocateToDefaultDisplay = ::relocateToDefaultDisplay,
                            onPickUploadFile = ::launchDirectFileUploadPicker,
                            remoteDownloadHost = RemoteDownloadHostBridge(
                                onCreateDocument = ::launchCreateDownloadDocument,
                                onOpenDocument = ::openDownloadedDocument
                            )
                        )
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        startedActivityCount += 1
        viewModel.onAppForegroundChanged(true)
    }

    override fun onResume() {
        super.onResume()
        applyImmersiveAndImePolicy()
        if (::duoImeHost.isInitialized) {
            duoImeHost.onHostResume()
        }
    }

    override fun onPause() {
        gamepadStickBridge.reset()
        hardwareKeyboardBridge.onHostFocusLost()
        super.onPause()
    }

    override fun onStop() {
        gamepadStickBridge.reset()
        hardwareKeyboardBridge.onHostFocusLost()
        if (::duoImeHost.isInitialized) {
            duoImeHost.onHostStop()
        }
        startedActivityCount = (startedActivityCount - 1).coerceAtLeast(0)
        if (startedActivityCount == 0) {
            viewModel.onAppForegroundChanged(false)
        }
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        pendingDownloadRequestId?.let { outState.putLong(KEY_PENDING_DOWNLOAD_REQUEST_ID, it) }
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        AntigravityMicBridge.onPermissionRequired = null
        if (::duoImeHost.isInitialized) {
            duoImeHost.close()
        }
        super.onDestroy()
    }

    private fun requestAntigravityMicPermission() {
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            if (ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
            ) {
                AntigravityMicBridge.notifyPermissionGranted()
                return@runOnUiThread
            }
            hadPriorAudioPermissionPrompt = ActivityCompat.shouldShowRequestPermissionRationale(
                this,
                Manifest.permission.RECORD_AUDIO
            )
            runCatching {
                recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onLowMemory() {
        super.onLowMemory()
        if (::duoImeHost.isInitialized) {
            duoImeHost.onLowMemory()
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::duoImeHost.isInitialized) {
            duoImeHost.onTrimMemory(level)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            applyImmersiveAndImePolicy()
        } else {
            gamepadStickBridge.reset()
            hardwareKeyboardBridge.onHostFocusLost()
        }
    }

    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (hardwareKeyboardBridge.dispatchKeyEvent(event)) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_MOVE && isJoystickInputSource(ev.source)) {
            val sample = extractControllerMotionSample(ev)
            val triggerConsumed = dispatchAnalogTriggerScroll(
                lTrigger = sample.lTrigger,
                rTrigger = sample.rTrigger
            )
            val nowMs = SystemClock.uptimeMillis()
            val leftResult = gamepadStickBridge.stickState.onSample(
                sample = sample.left,
                enabled = gamepadStickBridge.enabled,
                nowMs = nowMs,
                imeCandidateMode = gamepadStickBridge.imeCandidateMode,
                horizontalCandidateNav = gamepadStickBridge.horizontalCandidateNav
            )
            val rightConsumed = gamepadStickBridge.rightStickState.onSample(
                sample = sample.right,
                enabled = gamepadStickBridge.enabled,
                allowHorizontalModuleSwitch = gamepadStickBridge.allowRightStickModuleSwitch,
                nowMs = nowMs
            )
            gamepadStickBridge.isScrolling =
                gamepadStickBridge.stickState.hasActiveMotion || gamepadStickBridge.rightStickState.hasActiveMotion
            gamepadStickBridge.refreshRadar(nowMs)
            leftResult.immediateStep?.let { step ->
                gamepadStickBridge.onRecordInteraction?.invoke()
                viewModel.onAnalogStickScroll(step.scrollUp, step.steps)
            }
            leftResult.candidateAction?.let { candidateAction ->
                gamepadStickBridge.onRecordInteraction?.invoke()
                gamepadStickBridge.onCandidateAction?.invoke(candidateAction)
            }
            if (triggerConsumed || leftResult.consumeEvent || rightConsumed) return true
        }
        return super.dispatchGenericMotionEvent(ev)
    }

    private fun dispatchAnalogTriggerScroll(lTrigger: Float, rTrigger: Float): Boolean {
        if (!gamepadStickBridge.enabled) return false
        val trig = gamepadStickBridge.modifierState.updateAnalogTriggers(
            lTrigger = lTrigger,
            rTrigger = rTrigger
        )
        val fastPage = gamepadStickBridge.l1Held || gamepadStickBridge.modifierState.l1Held
        var consumed = false
        if (trig.scrollUp) {
            gamepadStickBridge.onRecordInteraction?.invoke()
            gamepadStickBridge.onTriggerScroll?.invoke(true, fastPage)
            consumed = true
        }
        if (trig.scrollDown) {
            gamepadStickBridge.onRecordInteraction?.invoke()
            gamepadStickBridge.onTriggerScroll?.invoke(false, fastPage)
            consumed = true
        }
        return consumed
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyImmersiveAndImePolicy()
    }

    private fun createDuoImeHost(): DuoShellDuoImeHost {
        val bridges = DuoImeHostBridges(
            safPickerHost = object : DuoImeSafPickerHost {
                override fun requestPick(kind: DuoImeSafPickKind): Boolean = launchSafPick(kind)
            },
            openSettings = {
                if (::duoImeHost.isInitialized) {
                    duoImeHost.openHostSettings()
                }
            },
            voicePermissionHost = object : DuoImeVoicePermissionHost {
                override fun requestRecordAudioPermission(hadPriorPrompt: Boolean): Boolean {
                    hadPriorAudioPermissionPrompt = hadPriorPrompt ||
                        ActivityCompat.shouldShowRequestPermissionRationale(
                            this@MainActivity,
                            Manifest.permission.RECORD_AUDIO
                        )
                    return runCatching {
                        recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        true
                    }.getOrDefault(false)
                }

                override fun openAppPermissionSettings(): Boolean = runCatching {
                    val intent = Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", packageName, null)
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(intent)
                    true
                }.getOrDefault(false)
            }
        )
        return DuoShellDuoImeHost(
            context = this,
            hostBridges = bridges,
            callbacks = DuoShellDuoImeHostCallbacks(
                emulatorProvider = { viewModel.activeSession()?.emulator },
                sendTerminalBytes = { bytes ->
                    viewModel.activeSession()?.let { session ->
                        session.emulator.scrollToBottom()
                        viewModel.onTerminalDirectInput(session, bytes)
                    }
                },
                onFeedbackKey = { _, _ -> },
                onUserInteraction = {}
            ),
            externalWhiteboardBoard = sharedWhiteboardBoard,
            initialQuickInputs = viewModel.settingsRepo.settings.value.imeQuickInputs
        )
    }

    private fun launchDirectFileUploadPicker(onPicked: (Uri) -> Unit): Boolean {
        pendingUploadFileCallback = onPicked
        return runCatching {
            directFileUploadLauncher.launch("*/*")
            true
        }.getOrElse {
            pendingUploadFileCallback = null
            false
        }
    }

    private fun launchCreateDownloadDocument(requestId: Long, request: CreateDocumentRequest): Boolean {
        pendingDownloadRequestId = requestId
        return runCatching {
            createDownloadDocumentLauncher.launch(request)
            true
        }.getOrElse {
            pendingDownloadRequestId = null
            false
        }
    }

    private fun openDownloadedDocument(uri: Uri, fallbackMimeType: String): Boolean {
        val resolvedMime = runCatching { contentResolver.getType(uri) }
            .getOrNull()
            ?.trim()
            ?.takeIf { it.isNotEmpty() && it != "application/octet-stream" }
            ?: fallbackMimeType
        val viewIntent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, resolvedMime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return runCatching {
            startActivity(viewIntent)
            true
        }.getOrDefault(false)
    }

    private fun launchSafPick(kind: DuoImeSafPickKind): Boolean = runCatching {
        when (kind) {
            DuoImeSafPickKind.SKETCH_BACKGROUND_PHOTO -> {
                sketchPhotoPickerLauncher.launch("image/*")
                true
            }
            DuoImeSafPickKind.RIME_FOLDER -> {
                pendingSafPickKind = kind
                safOpenTreeLauncher.launch(null)
                true
            }
            DuoImeSafPickKind.RIME_ZIP -> {
                pendingSafPickKind = kind
                safOpenDocumentLauncher.launch(arrayOf("application/zip", "application/octet-stream"))
                true
            }
            DuoImeSafPickKind.HANDWRITING_MODEL,
            DuoImeSafPickKind.VOICE_MODEL -> {
                pendingSafPickKind = kind
                safOpenDocumentLauncher.launch(arrayOf("*/*"))
                true
            }
            DuoImeSafPickKind.RIME_USER_DICT_TEXT,
            DuoImeSafPickKind.BACKUP_IMPORT,
            DuoImeSafPickKind.BACKUP_EXPORT -> false
        }
    }.getOrDefault(false)

    private fun handlePickedDocument(kind: DuoImeSafPickKind?, uri: Uri) {
        when (kind) {
            DuoImeSafPickKind.RIME_ZIP -> duoImeHost.runtime.rimeWorkspace.importZip(uri)
            DuoImeSafPickKind.HANDWRITING_MODEL -> duoImeHost.runtime.handwritingWorkspace.importDocument(uri)
            DuoImeSafPickKind.VOICE_MODEL -> duoImeHost.runtime.voiceWorkspace.importDocuments(listOf(uri))
            else -> Unit
        }
    }

    private fun handlePickedTree(kind: DuoImeSafPickKind?, uri: Uri) {
        when (kind) {
            DuoImeSafPickKind.RIME_FOLDER -> duoImeHost.runtime.rimeWorkspace.importTree(uri)
            DuoImeSafPickKind.VOICE_MODEL -> duoImeHost.runtime.voiceWorkspace.importFolder(uri)
            else -> Unit
        }
    }

    private fun applyRequestedOrientation(mode: ScreenOrientationMode) {
        val target = mode.toAndroidRequestedOrientation()
        if (requestedOrientation != target) {
            requestedOrientation = target
        }
    }

    private fun updateAllowSystemIme(allow: Boolean) {
        if (allowSystemIme == allow) return
        allowSystemIme = allow
        applyImmersiveAndImePolicy()
    }

    private fun applyImmersiveAndImePolicy() {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (allowSystemIme) {
            window.setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_STATE_UNSPECIFIED or
                    WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            )
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            window.setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or
                    WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
            )
            controller.hide(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
        }
    }

    private fun currentActivityDisplayId(): Int? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        display?.displayId
    } else {
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay?.displayId
    }

    private fun relocateToDefaultDisplay(userInitiated: Boolean = false) {
        val currentDisplayId = currentActivityDisplayId() ?: return
        val canRelocate = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !isFinishing &&
            !isDestroyed &&
            currentDisplayId != Display.DEFAULT_DISPLAY
        val nowMs = SystemClock.uptimeMillis()
        val inAutoCooldown = !userInitiated &&
            lastAutoRelocateFromDisplayId == currentDisplayId &&
            (nowMs - lastAutoRelocateUptimeMs) < RELOCATE_TO_DEFAULT_COOLDOWN_MS
        if (!canRelocate || inAutoCooldown) return

        lastAutoRelocateFromDisplayId = currentDisplayId
        lastAutoRelocateUptimeMs = nowMs

        val relaunchIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        }
        val options = ActivityOptions.makeBasic()
            .setLaunchDisplayId(Display.DEFAULT_DISPLAY)
            .toBundle()
        finish()
        runCatching { startActivity(relaunchIntent, options) }
    }

    private companion object {
        private const val KEY_PENDING_DOWNLOAD_REQUEST_ID = "duoshell.pending_download_request_id"
        private const val RELOCATE_TO_DEFAULT_COOLDOWN_MS = 3_000L
        private var startedActivityCount: Int = 0
        private var lastAutoRelocateFromDisplayId: Int = Display.INVALID_DISPLAY
        private var lastAutoRelocateUptimeMs: Long = 0L
    }
}

private class DynamicCreateDocumentContract : ActivityResultContract<CreateDocumentRequest, Uri?>() {
    override fun createIntent(context: Context, input: CreateDocumentRequest): Intent =
        ActivityResultContracts.CreateDocument(input.mimeType)
            .createIntent(context, input.fileName)
            .addCategory(Intent.CATEGORY_OPENABLE)

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? =
        if (resultCode == Activity.RESULT_OK) intent?.data else null
}
