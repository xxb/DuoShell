/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui

import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.ui.components.FlickDirection
import dev.duoshell.app.ui.components.MultiTouchKeySessionListener

/**
 * Creates a [MultiTouchKeySessionListener] forwarding multi-touch key events and press tokens to
 * [dispatcher] across Android and iOS deck hosts.
 */
fun createDeckKeySessionListener(
    dispatcher: DeckKeyActionDispatcher,
    onMarkInteraction: () -> Unit = {},
    onRecordKeyImpulse: (KeySpec) -> Unit = {}
): MultiTouchKeySessionListener = object : MultiTouchKeySessionListener {
    override fun onKeyDown(spec: KeySpec, pressToken: Any) {
        onMarkInteraction()
        onRecordKeyImpulse(spec)
        dispatcher.onKeyDown(spec, pressToken)
    }

    override fun onKeyUp(spec: KeySpec, cancelled: Boolean, pressToken: Any) {
        onMarkInteraction()
        dispatcher.onKeyUp(spec, cancelled, pressToken)
    }

    override fun onKeyRepeat(spec: KeySpec, pressToken: Any) {
        onMarkInteraction()
        dispatcher.onKeyRepeat(spec, pressToken)
    }

    override fun onKeySwipeUpAdjust(spec: KeySpec, pressToken: Any) {
        onMarkInteraction()
        dispatcher.onKeySwipeUpAdjust(spec, pressToken)
    }

    override fun onKeyFlickPreviewChanged(spec: KeySpec, direction: FlickDirection?, pressToken: Any) {
        dispatcher.onKeyFlickPreviewChanged(spec, direction, pressToken)
    }

    override fun onKeyFlick(spec: KeySpec, direction: FlickDirection, pressToken: Any) {
        onMarkInteraction()
        dispatcher.onKeyFlick(spec, direction, pressToken)
    }

    override fun cancelPendingDeferredKey(spec: KeySpec, pressToken: Any): Boolean =
        dispatcher.cancelPendingDeferredKey(spec, pressToken)
}
