/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import dev.duoime.engine.lite.LiteLocalEngine
import dev.duoime.engine.lite.LiteSchemaMode

/**
 * Stateless router decomposing key action strings into focused handlers for terminal PTY emission,
 * IME pre-edit entry, candidate paging, and CSI-u / xterm modifier encoding.
 */
internal class DeckCharActionRouter(private val env: DeckCharRouterEnv) {
    private val modifiedEncoder = DeckModifiedCharEncoder(env)
    private val engineChars = DeckEngineCharDispatcher(env, modifiedEncoder)
    private val specialRouter = DeckSpecialActionRouter(env, modifiedEncoder, engineChars)

    fun commitAllPrimaryCandidates(eng: LiteLocalEngine, sink: DeckTerminalSink) {
        engineChars.commitAllPrimaryCandidates(eng, sink)
    }

    fun dispatchPageTurnKey(sink: DeckTerminalSink, isPageUp: Boolean, mods: ActiveModifierSnapshot) {
        specialRouter.dispatchPageTurnKey(sink, isPageUp, mods)
    }

    fun executeAction(sink: DeckTerminalSink, action: String, fromSwipeReplace: Boolean) {
        val isPageAction = action == "SPECIAL:PAGE_UP" || action == "SPECIAL:PAGE_DOWN"
        if (!isPageAction) sink.emulator.scrollToBottom()
        val mods = env.state.modifiers.snapshotActiveModifiers()
        when (action) {
            "SPACE" -> specialRouter.executeSpace(sink, mods)
            "BACKSPACE" -> specialRouter.executeBackspace(sink, mods)
            "ENTER" -> specialRouter.executeEnter(sink, mods)
            "SOFT_NEWLINE" -> specialRouter.executeSoftNewline(sink, mods)
            "T9_KEY_1" -> executeT9Key1(sink, mods, fromSwipeReplace)
            else -> executePrefixedAction(sink, action, mods, fromSwipeReplace)
        }
    }

    private fun executePrefixedAction(
        sink: DeckTerminalSink,
        action: String,
        mods: ActiveModifierSnapshot,
        fromSwipeReplace: Boolean
    ) {
        val hasNonShift = mods.isCtrl || mods.isAlt || mods.isSuper
        when {
            action.startsWith("CTRL_CHAR:") -> specialRouter.executeCtrlChar(sink, action.removePrefix("CTRL_CHAR:"))
            action.startsWith("TEXT:") -> specialRouter.executeText(sink, action.removePrefix("TEXT:"))
            action.startsWith("SPECIAL:") -> specialRouter.executeSpecial(sink, action.removePrefix("SPECIAL:"), mods)
            action.startsWith("RAW:") -> executeRaw(sink, action.removePrefix("RAW:"), mods, fromSwipeReplace)
            action.startsWith("T9_DIGIT:") -> action.removePrefix("T9_DIGIT:").firstOrNull()?.let { ch ->
                val adjustedMods = if (hasNonShift) mods else mods.copy(isShift = false)
                engineChars.dispatchSingleChar(CharDispatchRequest(sink, ch, adjustedMods, fromSwipeReplace))
            }
            else -> executeLiteralPrefixedAction(sink, action, mods, fromSwipeReplace)
        }
    }

    private fun executeLiteralPrefixedAction(
        sink: DeckTerminalSink,
        action: String,
        mods: ActiveModifierSnapshot,
        fromSwipeReplace: Boolean
    ) {
        when {
            action.startsWith("CHAR:") -> action.removePrefix("CHAR:").firstOrNull()?.let { ch ->
                engineChars.dispatchSingleChar(CharDispatchRequest(sink, ch, mods, fromSwipeReplace))
            }
            action.startsWith("T9_LITERAL:") ->
                executeT9Literal(sink, action.removePrefix("T9_LITERAL:"), mods, fromSwipeReplace)
            action.startsWith("ASCII_SYMBOL:") ->
                executeAsciiSymbol(sink, action.removePrefix("ASCII_SYMBOL:"), mods, fromSwipeReplace)
            action.startsWith("ASCII_LITERAL:") ->
                executeAsciiLiteral(sink, action.removePrefix("ASCII_LITERAL:"), mods)
            action.startsWith("T9_PUNCT:") -> action.removePrefix("T9_PUNCT:").firstOrNull()?.let { ch ->
                engineChars.dispatchSingleChar(CharDispatchRequest(sink, ch, mods, fromSwipeReplace))
            }
        }
    }

    private fun executeRaw(
        sink: DeckTerminalSink,
        rawStr: String,
        mods: ActiveModifierSnapshot,
        fromSwipeReplace: Boolean
    ) {
        if (rawStr.isEmpty()) return
        if (rawStr.length == 1) {
            executeSingleRawChar(env, engineChars, sink, rawStr[0], mods, fromSwipeReplace)
            return
        }
        val hasNonShift = mods.isCtrl || mods.isAlt || mods.isSuper
        val eng = env.providers.inputEngine()
        env.state.asciiBypass.clear()
        env.state.english.resetAssistState()
        val shouldCommit = fromSwipeReplace && !hasNonShift && eng != null && eng.snapshot.hasPreEdit
        if (shouldCommit) engineChars.commitAllPrimaryCandidates(eng, sink) else eng?.clearPreEdit()
        env.runtime.sendAndRecordText(sink, rawStr)
        if (!fromSwipeReplace) env.state.undo.terminalCodePoints = countCodePoints(rawStr)
        env.runtime.consumeOneShot()
    }

    private fun executeT9Key1(sink: DeckTerminalSink, mods: ActiveModifierSnapshot, fromSwipeReplace: Boolean) {
        if (mods.isCtrl || mods.isAlt || mods.isSuper) {
            env.state.asciiBypass.clear()
            env.providers.inputEngine()?.clearPreEdit()
            val effective = if (mods.isShift && !fromSwipeReplace) shiftUsKey('1') else '1'
            modifiedEncoder.dispatchModifiedChar(
                sink,
                '1',
                effective,
                mods.copy(isShift = mods.isShift && !fromSwipeReplace)
            )
            env.runtime.consumeOneShot()
            return
        }
        val eng = env.providers.inputEngine()
        if (eng != null && eng.snapshot.hasPreEdit) {
            env.runtime.consumeOneShot()
            eng.onCharacter('\'')
            env.runtime.publishAll()
        } else {
            val plain = ActiveModifierSnapshot(isCtrl = false, isAlt = false, isShift = false, isSuper = false)
            engineChars.dispatchSingleChar(CharDispatchRequest(sink, '/', plain, fromSwipeReplace))
        }
    }

    private fun executeT9Literal(
        sink: DeckTerminalSink,
        literal: String,
        mods: ActiveModifierSnapshot,
        fromSwipeReplace: Boolean
    ) {
        if (literal.isEmpty()) return
        val hasNonShift = mods.isCtrl || mods.isAlt || mods.isSuper
        val eng = env.providers.inputEngine()
        val isEnglishSingle = literal.length == 1 && (eng == null || eng.snapshot.mode == LiteSchemaMode.ENGLISH)
        when {
            hasNonShift && literal.length == 1 ->
                modifiedEncoder.dispatchSingleModifiedLiteral(sink, literal[0], mods, fromSwipeReplace)
            isEnglishSingle -> {
                env.state.asciiBypass.clear()
                env.runtime.consumeOneShot()
                env.state.english.handleSingleChar(sink, literal[0], fromSwipeReplace) {
                    env.state.undo.terminalCodePoints = it
                }
            }
            else -> {
                env.state.asciiBypass.clear()
                env.state.english.resetAssistState()
                if (eng != null && eng.snapshot.hasPreEdit) engineChars.commitAllPrimaryCandidates(eng, sink)
                env.runtime.sendAndRecordText(sink, literal)
                if (!fromSwipeReplace) env.state.undo.terminalCodePoints = countCodePoints(literal)
                env.runtime.consumeOneShot()
            }
        }
    }

    private fun executeAsciiSymbol(
        sink: DeckTerminalSink,
        symStr: String,
        mods: ActiveModifierSnapshot,
        fromSwipeReplace: Boolean
    ) {
        if (symStr.isEmpty()) return
        val hasNonShift = mods.isCtrl || mods.isAlt || mods.isSuper
        val eng = env.providers.inputEngine()
        val hadPreEdit = eng?.snapshot?.hasPreEdit == true
        val plainEnglishSingle = !hadPreEdit && symStr.length == 1 &&
            (eng == null || eng.snapshot.mode == LiteSchemaMode.ENGLISH)
        when {
            hasNonShift && symStr.length == 1 ->
                modifiedEncoder.dispatchSingleModifiedLiteral(sink, symStr[0], mods, fromSwipeReplace)
            plainEnglishSingle -> {
                env.state.asciiBypass.clear()
                env.runtime.consumeOneShot()
                env.state.english.handleSingleChar(sink, symStr[0], fromSwipeReplace) {
                    env.state.undo.terminalCodePoints = it
                }
            }
            else -> emitNonEnglishAsciiSymbol(env, engineChars, sink, eng, symStr, hadPreEdit, fromSwipeReplace)
        }
    }

    private fun executeAsciiLiteral(sink: DeckTerminalSink, lit: String, mods: ActiveModifierSnapshot) {
        val baseCh = lit.firstOrNull() ?: return
        if (mods.isCtrl || mods.isAlt || mods.isSuper) {
            modifiedEncoder.dispatchSingleModifiedLiteral(sink, baseCh, mods, fromSwipeReplace = false)
            return
        }
        val outCh = if (mods.isShift) baseCh.uppercaseChar() else baseCh.lowercaseChar()
        env.state.asciiBypass.clear()
        env.state.english.resetAssistState()
        val eng = env.providers.inputEngine()
        if (eng != null && eng.snapshot.hasPreEdit) engineChars.commitAllPrimaryCandidates(eng, sink)
        env.runtime.sendAndRecordText(sink, outCh.toString())
        env.runtime.consumeOneShot()
        env.runtime.publishAll()
    }
}

@Suppress("LongParameterList")
private fun executeSingleRawChar(
    env: DeckCharRouterEnv,
    engineChars: DeckEngineCharDispatcher,
    sink: DeckTerminalSink,
    ch: Char,
    mods: ActiveModifierSnapshot,
    fromSwipeReplace: Boolean
) {
    val hasNonShift = mods.isCtrl || mods.isAlt || mods.isSuper
    val eng = env.providers.inputEngine()
    val isPlainDigit = !hasNonShift && ch in '0'..'9'
    val isT9OrFlick = eng != null &&
        (eng.snapshot.mode == LiteSchemaMode.T9_PINYIN || (fromSwipeReplace && eng.snapshot.hasPreEdit))
    if (isPlainDigit && isT9OrFlick) {
        val outCh = if (mods.isShift && !fromSwipeReplace) shiftUsKey(ch) else ch
        env.state.asciiBypass.clear()
        if (eng.snapshot.hasPreEdit) engineChars.commitAllPrimaryCandidates(eng, sink)
        env.runtime.sendAndRecordText(sink, outCh.toString())
        if (!fromSwipeReplace) env.state.undo.terminalCodePoints = 1
        env.runtime.consumeOneShot()
    } else {
        engineChars.dispatchSingleChar(CharDispatchRequest(sink, ch, mods, fromSwipeReplace))
    }
}

@Suppress("LongParameterList")
private fun emitNonEnglishAsciiSymbol(
    env: DeckCharRouterEnv,
    engineChars: DeckEngineCharDispatcher,
    sink: DeckTerminalSink,
    eng: LiteLocalEngine?,
    symStr: String,
    hadPreEdit: Boolean,
    fromSwipeReplace: Boolean
) {
    val context = LiteralLineContext(
        hadPreEdit = hadPreEdit,
        atLineStart = !hadPreEdit && env.state.lineTracker.lineVisibleCharCount == 0,
        afterWhitespace = !hadPreEdit && env.state.lineTracker.isLastEmittedWhitespace
    )
    env.state.english.resetAssistState()
    if (hadPreEdit && eng != null) {
        env.state.asciiBypass.clear()
        engineChars.commitAllPrimaryCandidates(eng, sink)
    }
    env.runtime.sendAndRecordText(sink, symStr)
    if (!fromSwipeReplace) env.state.undo.terminalCodePoints = countCodePoints(symStr)
    symStr.singleOrNull()?.let { ch -> env.state.asciiBypass.updateAfterLiteral(sink, eng, ch, context) }
        ?: env.state.asciiBypass.clear()
    env.runtime.consumeOneShot()
}
