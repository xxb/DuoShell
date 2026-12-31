/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import dev.duoime.engine.lite.LiteKeyResult
import dev.duoime.engine.lite.LiteLocalEngine
import dev.duoime.engine.lite.LiteSchemaMode
import dev.duoshell.terminal.SpecialKey

/**
 * Handles control, whitespace, navigation, and page-turn actions delegated from [DeckCharActionRouter].
 */
internal class DeckSpecialActionRouter(
    private val env: DeckCharRouterEnv,
    private val modifiedEncoder: DeckModifiedCharEncoder,
    private val engineChars: DeckEngineCharDispatcher
) {
    fun executeSpace(sink: DeckTerminalSink, mods: ActiveModifierSnapshot) {
        env.state.asciiBypass.clear()
        val hasNonShift = mods.isCtrl || mods.isAlt || mods.isSuper
        if (hasNonShift) {
            env.state.english.resetAssistState()
            env.providers.inputEngine()?.clearPreEdit()
            env.runtime.publishAll()
            modifiedEncoder.dispatchModifiedChar(sink, ' ', ' ', mods)
            env.runtime.consumeOneShot()
            return
        }
        env.runtime.consumeOneShot()
        val eng = env.providers.inputEngine()
        when {
            eng != null && eng.snapshot.hasPreEdit -> {
                val res = eng.onSpace()
                env.runtime.publishAll()
                if (res is LiteKeyResult.CommitText) env.runtime.sendAndRecordText(sink, res.text)
            }
            eng == null || eng.snapshot.mode == LiteSchemaMode.ENGLISH ->
                env.state.english.handleBoundaryChar(sink, ' ')
            else -> env.runtime.sendAndRecordText(sink, " ")
        }
    }

    fun executeBackspace(sink: DeckTerminalSink, mods: ActiveModifierSnapshot) {
        val hasNonShift = mods.isCtrl || mods.isAlt || mods.isSuper
        val eng = env.providers.inputEngine()
        val isPlainEnglish = !hasNonShift && (eng == null || eng.snapshot.mode == LiteSchemaMode.ENGLISH)
        when {
            !hasNonShift && eng != null && eng.onBackspace() -> {
                env.runtime.consumeOneShot()
                env.runtime.publishAll()
            }
            isPlainEnglish -> env.state.english.handleBackspaceAction(sink, mods.isShift)
            else -> {
                if (hasNonShift) {
                    eng?.clearPreEdit()
                    env.state.asciiBypass.clear()
                    env.state.lineTracker.markOpaque(sink.emulator)
                } else {
                    if (env.state.asciiBypass.charCount > 0) env.state.asciiBypass.decrementOrClear()
                    env.state.lineTracker.recordBackspace(sink.emulator, 1)
                }
                env.state.english.resetAssistState()
                sink.sendBytes(
                    sink.emulator.encodeSpecialKey(
                        SpecialKey.BACKSPACE,
                        mods.isShift,
                        mods.isAlt,
                        mods.isCtrl,
                        mods.isSuper
                    )
                )
                env.runtime.consumeOneShot()
            }
        }
    }

    fun executeEnter(sink: DeckTerminalSink, mods: ActiveModifierSnapshot) {
        env.state.asciiBypass.clear()
        env.state.english.clearPasswordPromptTaint()
        env.state.english.resetAssistState()
        val eng = env.providers.inputEngine()
        val unmodified = !mods.isCtrl && !mods.isAlt && !mods.isShift && !mods.isSuper
        if (unmodified && eng != null && eng.snapshot.hasPreEdit) {
            val res = eng.onEnter()
            env.runtime.publishAll()
            if (res is LiteKeyResult.CommitText) env.runtime.sendAndRecordText(sink, res.text)
            return
        }
        if (eng != null && eng.snapshot.hasPreEdit) engineChars.commitAllPrimaryCandidates(eng, sink)
        sink.sendBytes(
            sink.emulator.encodeSpecialKey(SpecialKey.ENTER, mods.isShift, mods.isAlt, mods.isCtrl, mods.isSuper)
        )
        env.state.lineTracker.resetToStart(sink.emulator)
        env.runtime.consumeOneShot()
    }

    fun executeSoftNewline(sink: DeckTerminalSink, mods: ActiveModifierSnapshot) {
        env.state.asciiBypass.clear()
        env.state.english.clearPasswordPromptTaint()
        env.state.english.resetAssistState()
        val eng = env.providers.inputEngine()
        if (eng != null && eng.snapshot.hasPreEdit) engineChars.commitAllPrimaryCandidates(eng, sink)
        val newlineBytes = when {
            mods.isSuper -> sink.emulator.encodeCsiUCodePoint(
                13,
                mods.isShift,
                mods.isAlt,
                mods.isCtrl,
                superMod = true
            )
            mods.isAlt && !mods.isCtrl && !mods.isShift -> byteArrayOf(0x1B, 0x0D)
            else -> byteArrayOf(0x0A)
        }
        sink.sendBytes(newlineBytes)
        env.state.lineTracker.resetToStart(sink.emulator)
        env.runtime.consumeOneShot()
    }

    fun executeCtrlChar(sink: DeckTerminalSink, raw: String) {
        val ch = raw.firstOrNull()?.lowercaseChar() ?: return
        if (ch == 'c' || ch == 'd') env.state.english.clearPasswordPromptTaint()
        env.runtime.switchToEnglishAndClearPreEdit()
        sink.sendBytes(byteArrayOf((ch.code and 0x1F).toByte()))
        if (ch in CTRL_LINE_RESET_CHARS) {
            env.state.lineTracker.resetToStart(sink.emulator)
        } else {
            env.state.lineTracker.markOpaque(sink.emulator)
        }
        env.runtime.consumeOneShot()
    }

    fun executeText(sink: DeckTerminalSink, payload: String) {
        env.state.asciiBypass.clear()
        env.state.english.resetAssistState()
        val eng = env.providers.inputEngine()
        if (eng != null && eng.snapshot.hasPreEdit) engineChars.commitAllPrimaryCandidates(eng, sink)
        env.runtime.sendAndRecordText(sink, payload)
        env.runtime.consumeOneShot()
    }

    fun executeSpecial(sink: DeckTerminalSink, keyName: String, mods: ActiveModifierSnapshot) {
        val special = runCatching { SpecialKey.valueOf(keyName) }.getOrNull() ?: return
        if (special == SpecialKey.PAGE_UP || special == SpecialKey.PAGE_DOWN) {
            dispatchPageTurnKey(sink, special == SpecialKey.PAGE_UP, mods)
            return
        }
        val eng = env.providers.inputEngine()
        val hadPreEdit = eng?.snapshot?.hasPreEdit == true
        val unmodified = !mods.isCtrl && !mods.isAlt && !mods.isSuper && !mods.isShift
        val handledByIme = unmodified && eng != null && hadPreEdit && handlePreEditArrowOrEsc(eng, special)
        if (!handledByIme) {
            env.state.asciiBypass.clear()
            env.state.english.resetAssistState()
            if ((special == SpecialKey.ESCAPE || isFunctionKey(special)) && !hadPreEdit) {
                env.runtime.switchToEnglishAndClearPreEdit()
            } else {
                eng?.clearPreEdit()
            }
            sink.sendBytes(sink.emulator.encodeSpecialKey(special, mods.isShift, mods.isAlt, mods.isCtrl, mods.isSuper))
            env.state.lineTracker.markOpaque(sink.emulator)
            env.runtime.consumeOneShot()
        }
    }

    fun dispatchPageTurnKey(sink: DeckTerminalSink, isPageUp: Boolean, mods: ActiveModifierSnapshot) {
        val hasModifier = mods.isShift || mods.isAlt || mods.isCtrl || mods.isSuper
        val eng = env.providers.inputEngine()
        if (!hasModifier && eng?.snapshot?.hasPreEdit == true) {
            if (isPageUp) eng.prevCandidatePage() else eng.nextCandidatePage()
            env.runtime.publishAll()
            return
        }
        if (!hasModifier && !sink.emulator.isTuiModeActive) {
            env.state.asciiBypass.clear()
            env.state.english.resetAssistState()
            env.runtime.publishAll()
            val pageLines = (sink.emulator.rows - 2).coerceAtLeast(1)
            sink.emulator.scrollBy(if (isPageUp) pageLines else -pageLines)
            return
        }
        sink.emulator.scrollToBottom()
        env.state.asciiBypass.clear()
        env.state.english.resetAssistState()
        eng?.clearPreEdit()
        val special = if (isPageUp) SpecialKey.PAGE_UP else SpecialKey.PAGE_DOWN
        sink.sendBytes(sink.emulator.encodeSpecialKey(special, mods.isShift, mods.isAlt, mods.isCtrl, mods.isSuper))
        env.state.lineTracker.markOpaque(sink.emulator)
        if (hasModifier) env.runtime.consumeOneShot() else env.runtime.publishAll()
    }

    private fun handlePreEditArrowOrEsc(eng: LiteLocalEngine, special: SpecialKey): Boolean = when (special) {
        SpecialKey.LEFT -> {
            eng.moveCandidateHighlightHorizontal(forward = false)
            env.runtime.publishAll()
            true
        }
        SpecialKey.RIGHT -> {
            eng.moveCandidateHighlightHorizontal(forward = true)
            env.runtime.publishAll()
            true
        }
        SpecialKey.UP -> {
            if (eng.snapshot.isExpandedWindow) eng.prevCandidatePage() else eng.moveCandidateHighlightVertical(false)
            env.runtime.publishAll()
            true
        }
        SpecialKey.DOWN -> {
            if (eng.snapshot.isExpandedWindow) eng.nextCandidatePage() else eng.moveCandidateHighlightVertical(true)
            env.runtime.publishAll()
            true
        }
        SpecialKey.ESCAPE -> {
            eng.clearPreEdit()
            env.state.asciiBypass.clear()
            env.runtime.publishAll()
            true
        }
        else -> false
    }
}
