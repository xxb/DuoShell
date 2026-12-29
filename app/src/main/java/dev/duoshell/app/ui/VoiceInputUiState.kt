/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import dev.duoshell.app.ui.voice.VoiceHintKind
import dev.duoshell.app.ui.voice.VoiceInputHelper
import dev.duoshell.app.ui.voice.VoiceUiState

/**
 * Holds speech-recognition lifecycle, microphone permission trigger, and live dictation state.
 */
@Stable
class VoiceInputUiState internal constructor(
    private val voiceUiState: State<VoiceUiState>,
    private val hasAudioPermission: () -> Boolean,
    private val onStartListening: () -> Unit,
    private val onStopListening: () -> Unit,
    private val onRequestPermission: () -> Unit
) {
    val uiState: VoiceUiState
        get() = voiceUiState.value

    val isListening: Boolean
        get() = uiState.isListening

    val partialText: String
        get() = uiState.partialText

    val errorHint: String
        get() = uiState.errorHint

    val hintKind: VoiceHintKind
        get() = uiState.hintKind

    fun toggleOrRequestPermission() {
        if (!hasAudioPermission()) {
            onRequestPermission()
            return
        }
        if (uiState.isListening) {
            onStopListening()
        } else {
            onStartListening()
        }
    }

    fun startOrRequestPermission() {
        if (!hasAudioPermission()) {
            onRequestPermission()
            return
        }
        onStartListening()
    }

    fun stopListening() {
        if (uiState.isListening) {
            onStopListening()
        }
    }

    internal fun onPermissionResult(granted: Boolean) {
        if (granted) {
            onStartListening()
        }
    }
}

@Composable
fun rememberVoiceInputState(onSpeechCommitted: (String) -> Unit): VoiceInputUiState {
    val context = LocalContext.current
    val currentOnSpeechCommitted by rememberUpdatedState(onSpeechCommitted)
    val voiceHelper = remember(context) {
        VoiceInputHelper(context) { spoken ->
            currentOnSpeechCommitted(spoken)
        }
    }
    val voiceUiState = voiceHelper.state.collectAsState()
    DisposableEffect(voiceHelper) {
        onDispose { voiceHelper.destroy() }
    }

    val micPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            voiceHelper.startListening()
        }
    }

    return remember(context, voiceHelper, micPermLauncher) {
        VoiceInputUiState(
            voiceUiState = voiceUiState,
            hasAudioPermission = {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
            },
            onStartListening = voiceHelper::startListening,
            onStopListening = voiceHelper::stopListening,
            onRequestPermission = {
                runCatching { micPermLauncher.launch(Manifest.permission.RECORD_AUDIO) }
            }
        )
    }
}
