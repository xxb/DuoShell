/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ime.duo

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import dev.duoime.embed.DuoImeState
import dev.duoime.embed.KeyboardController
import dev.duoime.embed.KeyboardControllerConfig
import dev.duoime.embed.KeyboardHostCallbacks
import dev.duoime.engine.lite.LiteInputEngine
import dev.duoshell.app.ios.SharedIosUserLearningStore
import dev.duoshell.app.ios.createIosVisionHandwritingRecognizer

/**
 * Single-entry iOS factory for DuoShell's embedded DuoIME [KeyboardController], enforcing the
 * same single-source controller boundary on iOS that `DuoImeRuntime.createKeyboardController(...)`
 * enforces on Android.
 *
 * Wires offline Apple `Vision.framework` handwriting (`IosVisionHandwritingRecognizer`) and the
 * process-wide persistent `SharedIosUserLearningStore` into [KeyboardController], and closes
 * both engine and handwriting recognizer deterministically via [DisposableEffect].
 */
@Composable
internal fun rememberIosDuoImeState(hostCallbacks: KeyboardHostCallbacks): DuoImeState {
    val scope = rememberCoroutineScope()
    val currentCallbacks = rememberUpdatedState(hostCallbacks)
    val state = remember(scope) {
        val learningStore = SharedIosUserLearningStore.store
        DuoImeState(
            controller = KeyboardController(
                scope = scope,
                config = KeyboardControllerConfig(
                    handwritingRecognizerFactory = { createIosVisionHandwritingRecognizer() }
                ),
                engineFactory = { LiteInputEngine.createDefault(learningStore = learningStore) },
                fallbackEngineFactory = { LiteInputEngine.createDefault(learningStore = learningStore) },
                hostCallbacks = KeyboardHostCallbacks(
                    onDismissRequested = { currentCallbacks.value.onDismissRequested() },
                    onFeedbackKey = { key -> currentCallbacks.value.onFeedbackKey(key) },
                    onRepeatFeedbackKey = { key -> currentCallbacks.value.onRepeatFeedbackKey(key) },
                    onFlickArmed = { key -> currentCallbacks.value.onFlickArmed(key) }
                )
            )
        )
    }
    DisposableEffect(state) {
        onDispose { state.close() }
    }
    return state
}
