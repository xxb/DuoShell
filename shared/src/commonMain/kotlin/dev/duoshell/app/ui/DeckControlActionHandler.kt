/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import dev.duoime.engine.lite.LiteSchemaMode
import dev.duoshell.app.deck.T9SubPanel

internal class DeckControlActionEnv(
    val providers: DeckDispatcherProviders,
    val state: DeckDispatcherState,
    val host: DeckDispatcherHostCallbacks,
    val runtime: DeckDispatcherRuntimeCallbacks,
    val router: DeckCharActionRouter
)

/**
 * Handles modifier toggles, layer switches, T9 sub-panel toggles, language cycling,
 * and clipboard paste actions delegated from [DeckKeyActionDispatcher].
 */
internal class DeckControlActionHandler(private val env: DeckControlActionEnv) {
    fun handleAction(action: String): Boolean = handleModifierOrLayerAction(action) || handleImeControlAction(action)

    private fun handleModifierOrLayerAction(action: String): Boolean = when (action) {
        "TOGGLE_FN", "TOGGLE_L1", "LAYER_L1" -> {
            env.state.modifiers.toggleFn()
            env.runtime.publishAll()
            true
        }
        "MOD_SHIFT" -> {
            env.state.modifiers.toggleSlot(env.state.modifiers.shift)
            env.runtime.publishAll()
            true
        }
        "MOD_CTRL" -> toggleNonShiftModifier(env.state.modifiers.ctrl)
        "MOD_ALT" -> toggleNonShiftModifier(env.state.modifiers.alt)
        "MOD_SUPER" -> toggleNonShiftModifier(env.state.modifiers.superMod)
        "OPEN_T9_SYMBOL_PANEL" -> {
            openT9SubPanel(T9SubPanel.SYMBOL)
            true
        }
        "OPEN_T9_NUMBER_PANEL" -> {
            openT9SubPanel(T9SubPanel.NUMBER)
            true
        }
        "CLOSE_T9_SUBPANEL" -> {
            env.state.modifiers.activeT9SubPanel = T9SubPanel.NONE
            env.runtime.publishAll()
            true
        }
        else -> false
    }

    private fun toggleNonShiftModifier(slot: ModifierLatchSlot): Boolean {
        env.state.modifiers.toggleSlot(slot)
        env.runtime.switchToEnglishAndClearPreEdit()
        env.runtime.publishAll()
        return true
    }

    private fun handleImeControlAction(action: String): Boolean = when (action) {
        "PASTE_CLIPBOARD" -> {
            performPasteAction()
            true
        }
        "TOGGLE_LANG" -> {
            performLanguageLayerResetAction {
                val eng = env.providers.inputEngine() ?: return@performLanguageLayerResetAction
                val nextMode = if (eng.snapshot.mode == LiteSchemaMode.ENGLISH) {
                    env.providers.preferredChineseScheme()
                } else {
                    LiteSchemaMode.ENGLISH
                }
                eng.setMode(nextMode)
            }
            true
        }
        "CYCLE_CN_SCHEME" -> {
            performLanguageLayerResetAction(env.host.onToggleChineseScheme)
            true
        }
        "TOGGLE_CN_VARIANT" -> {
            performLanguageLayerResetAction(env.host.onToggleChineseVariant)
            true
        }
        "CLEAR_PREEDIT" -> {
            env.state.asciiBypass.clear()
            env.state.english.resetAssistState()
            env.providers.inputEngine()?.clearPreEdit()
            env.runtime.consumeOneShot()
            true
        }
        else -> false
    }

    private fun performLanguageLayerResetAction(block: () -> Unit) {
        env.state.modifiers.resetForLanguageChange()
        env.state.asciiBypass.clear()
        env.state.english.resetAssistState()
        block()
        env.runtime.publishAll()
    }

    private fun openT9SubPanel(panel: T9SubPanel) {
        val eligible = env.providers.oneHandedT9Eligible() && !env.state.modifiers.fnToggled &&
            env.providers.inputEngine()?.snapshot?.mode == LiteSchemaMode.T9_PINYIN
        if (eligible) env.state.modifiers.activeT9SubPanel = panel
        env.runtime.publishAll()
    }

    private fun performPasteAction() {
        env.state.asciiBypass.clear()
        env.state.english.resetAssistState()
        val eng = env.providers.inputEngine()
        val sink = env.providers.activeSink()
        if (eng != null && eng.snapshot.hasPreEdit) {
            if (sink != null) env.router.commitAllPrimaryCandidates(eng, sink) else eng.clearPreEdit()
        }
        sink?.let { env.state.lineTracker.markOpaque(it.emulator) }
        env.runtime.consumeOneShot()
        env.host.onPasteClipboard()
    }
}
