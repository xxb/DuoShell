/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class VoiceHintKind {
    NONE,
    LISTENING,
    SPEAK_NOW,
    SERVICE_UNAVAILABLE
}

data class VoiceUiState(
    val isListening: Boolean = false,
    val partialText: String = "",
    val errorHint: String = "",
    val hintKind: VoiceHintKind = VoiceHintKind.NONE
)

/**
 * Wraps Android's native offline/online `SpeechRecognizer` so tablet users can dictate
 * natural-language instructions directly into Claude Code / `agy` over SSH.
 */
class VoiceInputHelper(
    private val context: Context,
    private val onCommittedSpeech: (String) -> Unit
) {
    private var recognizer: SpeechRecognizer? = null
    private val _state = MutableStateFlow(VoiceUiState())
    val state: StateFlow<VoiceUiState> = _state.asStateFlow()

    fun toggleListening() {
        if (_state.value.isListening) {
            stopListening()
        } else {
            startListening()
        }
    }

    fun startListening() {
        val available = runCatching { SpeechRecognizer.isRecognitionAvailable(context) }.getOrDefault(false)
        if (!available) {
            _state.value = VoiceUiState(
                isListening = false,
                errorHint = "Speech service unavailable",
                hintKind = VoiceHintKind.SERVICE_UNAVAILABLE
            )
            return
        }
        val activeRecognizer = runCatching {
            recognizer ?: SpeechRecognizer.createSpeechRecognizer(context).also { created ->
                created.setRecognitionListener(listener)
                recognizer = created
            }
        }.getOrElse {
            recognizer = null
            _state.value = VoiceUiState(
                isListening = false,
                errorHint = "Speech service unavailable",
                hintKind = VoiceHintKind.SERVICE_UNAVAILABLE
            )
            return
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        }
        _state.value = VoiceUiState(
            isListening = true,
            partialText = "Listening...",
            hintKind = VoiceHintKind.LISTENING
        )
        runCatching {
            activeRecognizer.startListening(intent)
        }.onFailure {
            runCatching { activeRecognizer.destroy() }
            recognizer = null
            _state.value = VoiceUiState(
                isListening = false,
                errorHint = "Speech service unavailable",
                hintKind = VoiceHintKind.SERVICE_UNAVAILABLE
            )
        }
    }

    fun stopListening() {
        runCatching { recognizer?.stopListening() }
        _state.value = _state.value.copy(
            isListening = false,
            partialText = "",
            hintKind = VoiceHintKind.NONE
        )
    }

    fun destroy() {
        runCatching { recognizer?.destroy() }
        recognizer = null
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            _state.value = VoiceUiState(
                isListening = true,
                partialText = "Speak now...",
                hintKind = VoiceHintKind.SPEAK_NOW
            )
        }

        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}

        override fun onEndOfSpeech() {
            _state.value = _state.value.copy(isListening = false)
        }

        override fun onError(error: Int) {
            _state.value = VoiceUiState(
                isListening = false,
                partialText = "",
                hintKind = VoiceHintKind.NONE
            )
        }

        override fun onResults(results: Bundle?) {
            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            val best = matches?.firstOrNull()?.trim().orEmpty()
            _state.value = VoiceUiState(
                isListening = false,
                partialText = "",
                hintKind = VoiceHintKind.NONE
            )
            if (best.isNotEmpty()) {
                onCommittedSpeech(best)
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val partial = partialResults
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            if (partial.isNotEmpty()) {
                _state.value = _state.value.copy(
                    partialText = partial,
                    hintKind = VoiceHintKind.NONE
                )
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }
}
