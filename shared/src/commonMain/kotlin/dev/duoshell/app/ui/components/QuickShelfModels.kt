/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
@file:Suppress("MatchingDeclarationName")

package dev.duoshell.app.ui.components

import androidx.compose.runtime.Immutable

enum class QuickShelfEntryKind {
    PATH,
    CLIPBOARD
}

@Immutable
data class QuickShelfEntry(
    val text: String,
    val kind: QuickShelfEntryKind
)

@Immutable
data class QuickShelfCallbacks(
    val onTriggerTextCommand: (text: String, pressEnter: Boolean) -> Unit = { _, _ -> },
    val onSendControlBytes: (bytes: ByteArray) -> Unit = {},
    val onClearScreen: () -> Unit = {},
    val onInsertShelfText: (text: String) -> Unit = {},
    val onMarkInteraction: () -> Unit = {}
)

sealed interface QuickShelfCapsuleAction {
    data class TextCommand(val text: String) : QuickShelfCapsuleAction
    data class ControlBytes(val bytes: ByteArray) : QuickShelfCapsuleAction
    data object ClearScreen : QuickShelfCapsuleAction
}

data class QuickShelfCapsule(
    val id: String,
    val label: String,
    val action: QuickShelfCapsuleAction
)

object QuickShelfLogic {
    const val MAX_SHELF_ENTRIES = 5

    val DEFAULT_CAPSULES: List<QuickShelfCapsule> = listOf(
        QuickShelfCapsule(
            id = "cmd_compact",
            label = "/compact",
            action = QuickShelfCapsuleAction.TextCommand("/compact")
        ),
        QuickShelfCapsule(
            id = "cmd_clear",
            label = "/clear",
            action = QuickShelfCapsuleAction.TextCommand("/clear")
        ),
        QuickShelfCapsule(
            id = "cmd_git_status",
            label = "git status",
            action = QuickShelfCapsuleAction.TextCommand("git status")
        ),
        QuickShelfCapsule(
            id = "ctrl_shift_tab",
            label = "⇧Tab",
            action = QuickShelfCapsuleAction.ControlBytes("\u001B[Z".encodeToByteArray())
        ),
        QuickShelfCapsule(
            id = "ctrl_esc_twice",
            label = "Esc×2",
            action = QuickShelfCapsuleAction.ControlBytes("\u001B\u001B".encodeToByteArray())
        ),
        QuickShelfCapsule(
            id = "ctrl_r_history",
            label = "^R 历史",
            action = QuickShelfCapsuleAction.ControlBytes("\u0012".encodeToByteArray())
        ),
        QuickShelfCapsule(
            id = "ctrl_clear_screen",
            label = "清屏",
            action = QuickShelfCapsuleAction.ClearScreen
        )
    )

    fun shouldRecordClipboardText(text: String, isPasswordPromptActive: Boolean): Boolean =
        !isPasswordPromptActive && text.isNotBlank() && text.none { it == '\u0000' }

    fun recordClipboardText(
        existing: List<String>,
        text: String,
        isPasswordPromptActive: Boolean = false,
        maxCount: Int = MAX_SHELF_ENTRIES
    ): List<String> {
        if (!shouldRecordClipboardText(text, isPasswordPromptActive)) return existing
        val cap = maxCount.coerceAtLeast(1)
        return buildList(cap) {
            add(text)
            for (item in existing) {
                if (item != text && size < cap) {
                    add(item)
                }
            }
        }
    }

    fun recordShelfEntry(
        existing: List<QuickShelfEntry>,
        text: String,
        kind: QuickShelfEntryKind,
        isPasswordPromptActive: Boolean = false,
        maxCount: Int = MAX_SHELF_ENTRIES
    ): List<QuickShelfEntry> {
        val candidate = if (kind == QuickShelfEntryKind.PATH) text.trim() else text
        val blocked = if (kind == QuickShelfEntryKind.CLIPBOARD) {
            !shouldRecordClipboardText(candidate, isPasswordPromptActive)
        } else {
            candidate.isBlank() || candidate.any { it == '\u0000' }
        }
        if (blocked) return existing
        val cap = maxCount.coerceAtLeast(1)
        return buildList(cap) {
            add(QuickShelfEntry(text = candidate, kind = kind))
            for (entry in existing) {
                if (entry.text != candidate && size < cap) {
                    add(entry)
                }
            }
        }
    }

    fun formatEntryPreview(text: String, kind: QuickShelfEntryKind, maxChars: Int = 34): String {
        val compact = text.replace('\r', ' ').replace('\n', ' ').trim()
        val fileName = if (kind == QuickShelfEntryKind.PATH && compact.contains('/')) {
            compact.substringAfterLast('/')
        } else {
            ""
        }
        return when {
            compact.length <= maxChars -> compact
            fileName.isNotEmpty() && fileName.length + 2 < maxChars -> "…/$fileName"
            else -> compact.take((maxChars - 1).coerceAtLeast(1)) + "…"
        }
    }
}
