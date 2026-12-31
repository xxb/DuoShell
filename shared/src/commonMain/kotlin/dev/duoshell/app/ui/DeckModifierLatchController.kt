/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import dev.duoime.core.model.ChineseVariant
import dev.duoime.engine.lite.LiteEngineSnapshot
import dev.duoime.engine.lite.LiteSchemaMode
import dev.duoshell.app.deck.T9SubPanel
import dev.duoshell.app.deck.T9SymbolCategory
import dev.duoshell.app.ui.components.ModifierIndicatorState

private const val DOUBLE_TAP_LOCK_WINDOW_MS = 380L

internal data class ActiveModifierSnapshot(
    val isCtrl: Boolean,
    val isAlt: Boolean,
    val isShift: Boolean,
    val isSuper: Boolean
)

/**
 * Tracks a single modifier key's one-shot latch and double-tap lock state.
 */
internal class ModifierLatchSlot {
    var latched: Boolean = false
        private set
    var locked: Boolean = false
        private set
    private var lastTapMs: Long = 0L

    val isActive: Boolean
        get() = latched || locked

    fun toggle(nowMs: Long) {
        when {
            locked -> {
                latched = false
                locked = false
            }
            latched && nowMs - lastTapMs < DOUBLE_TAP_LOCK_WINDOW_MS -> {
                latched = false
                locked = true
            }
            else -> {
                latched = !latched
                locked = false
            }
        }
        lastTapMs = nowMs
    }

    fun consumeOneShot() {
        latched = false
    }

    fun reset() {
        latched = false
        locked = false
        lastTapMs = 0L
    }
}

/**
 * Manages one-shot modifier latches, double-tap locks, hardware Ctrl state, Fn layer, and T9 sub-panel state.
 */
internal class DeckModifierLatchController(
    private val clockMs: () -> Long
) {
    var fnToggled: Boolean = false
    var activeT9SubPanel: T9SubPanel = T9SubPanel.NONE
    var activeT9SymbolCategory: T9SymbolCategory = T9SymbolCategory.COMMON
    var hardwareCtrlHeld: Boolean = false
        private set

    val shift = ModifierLatchSlot()
    val ctrl = ModifierLatchSlot()
    val alt = ModifierLatchSlot()
    val superMod = ModifierLatchSlot()

    fun snapshotActiveModifiers(): ActiveModifierSnapshot = ActiveModifierSnapshot(
        isCtrl = ctrl.isActive || hardwareCtrlHeld,
        isAlt = alt.isActive,
        isShift = shift.isActive,
        isSuper = superMod.isActive
    )

    fun hasActiveNonShiftModifier(): Boolean = ctrl.isActive || hardwareCtrlHeld || alt.isActive || superMod.isActive

    fun setHardwareCtrl(held: Boolean): Boolean {
        if (hardwareCtrlHeld == held) return false
        hardwareCtrlHeld = held
        return true
    }

    fun toggleFn() {
        fnToggled = !fnToggled
        if (fnToggled) activeT9SubPanel = T9SubPanel.NONE
    }

    fun toggleSlot(slot: ModifierLatchSlot) {
        slot.toggle(clockMs())
    }

    fun consumeOneShot() {
        shift.consumeOneShot()
        ctrl.consumeOneShot()
        alt.consumeOneShot()
        superMod.consumeOneShot()
    }

    fun clearModifiersAndSubPanel() {
        activeT9SubPanel = T9SubPanel.NONE
        shift.reset()
        ctrl.reset()
        alt.reset()
        superMod.reset()
    }

    fun resetForLanguageChange() {
        fnToggled = false
        clearModifiersAndSubPanel()
    }

    fun buildIndicatorState(
        snap: LiteEngineSnapshot,
        preferredScheme: LiteSchemaMode,
        asciiBypassActive: Boolean
    ): ModifierIndicatorState = ModifierIndicatorState(
        fnActive = fnToggled,
        fnLocked = fnToggled,
        shiftActive = shift.isActive,
        shiftLocked = shift.locked,
        ctrlActive = ctrl.isActive || hardwareCtrlHeld,
        ctrlLocked = ctrl.locked,
        altActive = alt.isActive,
        altLocked = alt.locked,
        superActive = superMod.isActive,
        superLocked = superMod.locked,
        isChineseMode = snap.mode != LiteSchemaMode.ENGLISH,
        chineseBadge = buildImeChineseBadge(snap, preferredScheme, asciiBypassActive),
        asciiBypassActive = snap.mode != LiteSchemaMode.ENGLISH && asciiBypassActive,
        hasChinesePreEdit = snap.mode != LiteSchemaMode.ENGLISH && snap.hasPreEdit,
        t9SubPanel = activeT9SubPanel,
        t9SymbolCategory = activeT9SymbolCategory,
        isTraditionalChinese = snap.variant == ChineseVariant.TRADITIONAL
    )
}
