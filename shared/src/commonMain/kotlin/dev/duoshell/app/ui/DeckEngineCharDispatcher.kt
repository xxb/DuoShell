/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import dev.duoime.engine.lite.LiteEngineSnapshot
import dev.duoime.engine.lite.LiteKeyResult
import dev.duoime.engine.lite.LiteLocalEngine
import dev.duoime.engine.lite.LiteSchemaMode

private data class EngineCharOutcome(
    val sink: DeckTerminalSink,
    val eng: LiteLocalEngine,
    val prevSnapshot: LiteEngineSnapshot,
    val effectiveChar: Char,
    val hadPreEdit: Boolean,
    val selectedByDigit: Boolean,
    val fromSwipeReplace: Boolean,
    val result: LiteKeyResult
)

/**
 * Dispatches single characters through English shadow tracking, ASCII token bypass,
 * or the active Chinese IME engine while recording undo metadata for flick replacements.
 */
internal class DeckEngineCharDispatcher(
    private val env: DeckCharRouterEnv,
    private val modifiedEncoder: DeckModifiedCharEncoder
) {
    fun commitAllPrimaryCandidates(eng: LiteLocalEngine, sink: DeckTerminalSink) {
        val committed = StringBuilder()
        var guard = 0
        while (eng.snapshot.hasPreEdit && guard++ < 16) {
            val res = eng.selectCandidate(eng.snapshot.highlightedIndex) ?: eng.selectCandidate(0)
            if (res is LiteKeyResult.CommitText) {
                committed.append(res.text)
            } else {
                val fallback = eng.onEnter()
                if (fallback is LiteKeyResult.CommitText) committed.append(fallback.text)
                eng.clearPreEdit()
                break
            }
        }
        env.runtime.publishAll()
        if (committed.isNotEmpty()) env.runtime.sendAndRecordText(sink, committed.toString())
    }

    fun dispatchSingleChar(req: CharDispatchRequest) {
        val mods = req.mods
        if (mods.isCtrl || mods.isAlt || mods.isSuper) {
            modifiedEncoder.dispatchSingleModifiedLiteral(req.sink, req.baseCh, mods, req.fromSwipeReplace)
            return
        }
        val effectiveChar = if (mods.isShift && !req.fromSwipeReplace) shiftUsKey(req.baseCh) else req.baseCh
        env.runtime.consumeOneShot()
        val eng = env.providers.inputEngine()
        if (eng == null || eng.snapshot.mode == LiteSchemaMode.ENGLISH) {
            env.state.english.handleSingleChar(req.sink, effectiveChar, req.fromSwipeReplace) {
                env.state.undo.terminalCodePoints = it
            }
            return
        }
        dispatchChineseChar(req.sink, eng, effectiveChar, req.fromSwipeReplace)
    }

    private fun dispatchChineseChar(
        sink: DeckTerminalSink,
        eng: LiteLocalEngine,
        effectiveChar: Char,
        fromSwipeReplace: Boolean
    ) {
        if (handleActiveAsciiBypassChar(sink, eng, effectiveChar, fromSwipeReplace)) return
        val hadPreEdit = eng.snapshot.hasPreEdit
        val context = LiteralLineContext(
            hadPreEdit = hadPreEdit,
            atLineStart = !hadPreEdit && env.state.lineTracker.lineVisibleCharCount == 0,
            afterWhitespace = !hadPreEdit && env.state.lineTracker.isLastEmittedWhitespace
        )
        val commitBeforeSymbol = fromSwipeReplace && hadPreEdit && shouldCommitBeforeFlickSymbol(eng, effectiveChar)
        if (commitBeforeSymbol) commitAllPrimaryCandidates(eng, sink)

        val prevSnapshot = eng.snapshot
        val selectedByDigit = isCandidateDigitSelection(prevSnapshot, hadPreEdit, effectiveChar)
        val res = eng.onCharacter(effectiveChar)
        recordEngineCharOutcome(
            EngineCharOutcome(
                sink,
                eng,
                prevSnapshot,
                effectiveChar,
                hadPreEdit,
                selectedByDigit,
                fromSwipeReplace,
                res
            )
        )
        env.state.asciiBypass.updateAfterLiteral(sink, eng, effectiveChar, context)
        env.runtime.publishAll()
    }

    private fun shouldCommitBeforeFlickSymbol(eng: LiteLocalEngine, ch: Char): Boolean =
        ch == '-' || ch == '=' || (ch == '\'' && eng.snapshot.mode == LiteSchemaMode.T9_PINYIN)

    private fun handleActiveAsciiBypassChar(
        sink: DeckTerminalSink,
        eng: LiteLocalEngine,
        ch: Char,
        fromSwipeReplace: Boolean
    ): Boolean {
        val activeBypass = env.state.asciiBypass.charCount > 0 && !eng.snapshot.hasPreEdit
        return when {
            !activeBypass -> false
            !isAsciiTokenContinuationChar(ch) -> {
                env.state.asciiBypass.clear()
                false
            }
            else -> {
                val outText = ch.toString()
                env.runtime.sendAndRecordText(sink, outText)
                env.state.asciiBypass.restore(sink.emulator, env.state.asciiBypass.charCount + 1)
                if (!fromSwipeReplace) env.state.undo.terminalCodePoints = countCodePoints(outText)
                env.runtime.publishAll()
                true
            }
        }
    }

    private fun isCandidateDigitSelection(snap: LiteEngineSnapshot, hadPreEdit: Boolean, ch: Char): Boolean {
        val slot = when (ch) {
            in '1'..'9' -> ch - '1'
            '0' -> 9
            else -> -1
        }
        return hadPreEdit && snap.mode != LiteSchemaMode.T9_PINYIN && slot >= 0 &&
            (snap.pageStartIndex + slot) < snap.candidates.size
    }

    private fun recordEngineCharOutcome(outcome: EngineCharOutcome) {
        when (val res = outcome.result) {
            LiteKeyResult.Consumed -> if (!outcome.fromSwipeReplace) recordConsumedPreEditUndo(outcome)
            is LiteKeyResult.CommitText -> recordCommitTextUndo(outcome, res.text)
            is LiteKeyResult.PassThrough -> {
                env.runtime.sendAndRecordText(outcome.sink, res.text)
                if (!outcome.fromSwipeReplace && !outcome.hadPreEdit) {
                    env.state.undo.terminalCodePoints = countCodePoints(res.text)
                }
            }
        }
    }

    private fun recordConsumedPreEditUndo(outcome: EngineCharOutcome) {
        val nextSnap = outcome.eng.snapshot
        val prevSnap = outcome.prevSnapshot
        val undo = env.state.undo
        undo.prevHadPreEdit = outcome.hadPreEdit
        undo.prevHighlightedIndex = prevSnap.highlightedIndex
        val pageChanged = nextSnap.candidatePage != prevSnap.candidatePage ||
            nextSnap.candidateSubPage != prevSnap.candidateSubPage
        when {
            nextSnap.rawBuffer.length > prevSnap.rawBuffer.length -> undo.wentToPreEdit = true
            outcome.hadPreEdit -> {
                undo.preEditNoAppend = true
                if ((outcome.effectiveChar == '-' || outcome.effectiveChar == '=') && pageChanged) {
                    undo.flippedPageChar = outcome.effectiveChar
                }
            }
        }
    }

    private fun recordCommitTextUndo(outcome: EngineCharOutcome, text: String) {
        env.runtime.sendAndRecordText(outcome.sink, text)
        if (outcome.fromSwipeReplace) return
        val undo = env.state.undo
        if (outcome.selectedByDigit) {
            undo.consumedCandidatePick = true
            undo.terminalCodePoints = 0
        } else {
            undo.terminalCodePoints = if (!outcome.hadPreEdit) countCodePoints(text) else 1
        }
    }
}
