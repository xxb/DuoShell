/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoshell.app.input.GamepadTerminalAction
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalNeonGlassIntensity
import dev.duoshell.app.ui.theme.isEink
import dev.duoshell.terminal.SpecialKey

@Immutable
internal data class GamepadCompactPillPayload(
    val badge: String,
    val label: String,
    val persistent: Boolean = false
)

internal sealed interface GamepadFeedbackResolution {
    data class KeycapPulse(val keyAction: String) : GamepadFeedbackResolution
    data class CompactPill(val payload: GamepadCompactPillPayload) : GamepadFeedbackResolution
    data object ClearPersistentPill : GamepadFeedbackResolution
    data object None : GamepadFeedbackResolution
}

@Immutable
internal data class GamepadScrollPillLabels(
    val scrollUp: String,
    val scrollDown: String,
    val pageUp: String,
    val pageDown: String
)

private data class PillTextPair(
    val badge: String,
    val label: String
)

private val SPECIAL_KEY_TO_ACTION: Map<SpecialKey, String> = mapOf(
    SpecialKey.UP to "SPECIAL:UP",
    SpecialKey.DOWN to "SPECIAL:DOWN",
    SpecialKey.LEFT to "SPECIAL:LEFT",
    SpecialKey.RIGHT to "SPECIAL:RIGHT",
    SpecialKey.PAGE_UP to "SPECIAL:PAGE_UP",
    SpecialKey.PAGE_DOWN to "SPECIAL:PAGE_DOWN",
    SpecialKey.HOME to "SPECIAL:HOME",
    SpecialKey.END to "SPECIAL:END",
    SpecialKey.ENTER to "ENTER",
    SpecialKey.ESCAPE to "SPECIAL:ESCAPE",
    SpecialKey.BACKSPACE to "BACKSPACE"
)

private val SEQUENCE_TO_ACTION: Map<String, String> = mapOf(
    " " to "SPACE",
    "\u0002" to "CTRL_CHAR:b",
    "\u0003" to "CTRL_CHAR:c",
    "\u0004" to "CTRL_CHAR:d",
    "\u0017" to "CTRL_CHAR:w",
    "\u000c" to "CTRL_CHAR:l"
)

private val SPECIAL_KEY_PILL_LABELS: Map<SpecialKey, PillTextPair> = mapOf(
    SpecialKey.UP to PillTextPair("D↑", "↑"),
    SpecialKey.DOWN to PillTextPair("D↓", "↓"),
    SpecialKey.LEFT to PillTextPair("D←", "←"),
    SpecialKey.RIGHT to PillTextPair("D→", "→"),
    SpecialKey.PAGE_UP to PillTextPair("LB+↑", "PgUp"),
    SpecialKey.PAGE_DOWN to PillTextPair("LB+↓", "PgDn"),
    SpecialKey.HOME to PillTextPair("LB+←", "Home"),
    SpecialKey.END to PillTextPair("LB+→", "End"),
    SpecialKey.ENTER to PillTextPair("A", "⏎"),
    SpecialKey.ESCAPE to PillTextPair("B", "ESC"),
    SpecialKey.BACKSPACE to PillTextPair("X", "⌫")
)

private val SEQUENCE_PILL_LABELS: Map<String, PillTextPair> = mapOf(
    " " to PillTextPair("Y", "␣"),
    "\u0002" to PillTextPair("RB", "^b"),
    "\u0003" to PillTextPair("LB+B", "^C"),
    "\u0004" to PillTextPair("LB+A", "^D"),
    "\u0017" to PillTextPair("LB+X", "^W"),
    "\u000c" to PillTextPair("LB+Y", "^L")
)

internal fun resolveGamepadKeycapAction(action: GamepadTerminalAction): String? = when (action) {
    is GamepadTerminalAction.SendSpecialKey -> SPECIAL_KEY_TO_ACTION[action.key]
    is GamepadTerminalAction.SendSequence -> SEQUENCE_TO_ACTION[action.sequence]
    else -> null
}

private fun resolveScrollPillTextPair(
    scrollUp: Boolean,
    fastPage: Boolean,
    scrollLabels: GamepadScrollPillLabels
): PillTextPair = when {
    fastPage && scrollUp -> PillTextPair("LB+LT", scrollLabels.pageUp)
    fastPage -> PillTextPair("LB+RT", scrollLabels.pageDown)
    scrollUp -> PillTextPair("LT", scrollLabels.scrollUp)
    else -> PillTextPair("RT", scrollLabels.scrollDown)
}

private fun resolvePillTextPair(action: GamepadTerminalAction, scrollLabels: GamepadScrollPillLabels): PillTextPair? =
    when (action) {
        is GamepadTerminalAction.SendSpecialKey -> SPECIAL_KEY_PILL_LABELS[action.key]
        is GamepadTerminalAction.SendSequence -> SEQUENCE_PILL_LABELS[action.sequence]
        is GamepadTerminalAction.ScrollTerminal -> resolveScrollPillTextPair(
            scrollUp = action.scrollUp,
            fastPage = action.fastPage,
            scrollLabels = scrollLabels
        )
        else -> null
    }

/**
 * Resolves layered visual feedback for a physical gamepad action:
 * - Highlights/pulses an unobstructed visible virtual keycap when one exists on the deck.
 * - Falls back to a subtle top-edge translucent capsule when no matching keycap is visible or
 *   when it is currently occluded (e.g., Utility Board open, Deck hidden, or Pinyin strip overlay).
 */
internal fun resolveGamepadVisualFeedback(
    action: GamepadTerminalAction,
    isActionVisible: (String) -> Boolean,
    scrollLabels: GamepadScrollPillLabels
): GamepadFeedbackResolution {
    if (action is GamepadTerminalAction.SetHardwareCtrl) {
        return if (action.held && !isActionVisible("MOD_CTRL")) {
            GamepadFeedbackResolution.CompactPill(
                GamepadCompactPillPayload(badge = "LB", label = "CTRL", persistent = true)
            )
        } else if (!action.held) {
            GamepadFeedbackResolution.ClearPersistentPill
        } else {
            GamepadFeedbackResolution.None
        }
    }
    val keyAction = resolveGamepadKeycapAction(action)
    if (keyAction != null && isActionVisible(keyAction)) {
        return GamepadFeedbackResolution.KeycapPulse(keyAction)
    }
    val pair = resolvePillTextPair(action, scrollLabels) ?: return GamepadFeedbackResolution.None
    return GamepadFeedbackResolution.CompactPill(
        GamepadCompactPillPayload(badge = pair.badge, label = pair.label, persistent = false)
    )
}

@Stable
internal class GamepadKeyFeedbackState {
    private val mountedGridActions = LinkedHashMap<Any, Set<String>>()

    var pulsedAction: String? by mutableStateOf(null)
        private set
    var pulseSeq: Long by mutableLongStateOf(0L)
        private set
    var transientPill: GamepadCompactPillPayload? by mutableStateOf(null)
        private set
    var transientSeq: Long by mutableLongStateOf(0L)
        private set
    var persistentPill: GamepadCompactPillPayload? by mutableStateOf(null)
        private set

    val activePill: GamepadCompactPillPayload?
        get() = transientPill ?: persistentPill

    fun registerGrid(token: Any, actions: Set<String>) {
        mountedGridActions[token] = actions
    }

    fun unregisterGrid(token: Any) {
        mountedGridActions.remove(token)
    }

    fun isActionVisible(action: String): Boolean = mountedGridActions.values.any { action in it }

    fun apply(resolution: GamepadFeedbackResolution) {
        when (resolution) {
            is GamepadFeedbackResolution.KeycapPulse -> {
                pulsedAction = resolution.keyAction
                pulseSeq++
            }
            is GamepadFeedbackResolution.CompactPill -> {
                if (resolution.payload.persistent) {
                    persistentPill = resolution.payload
                } else {
                    transientPill = resolution.payload
                    transientSeq++
                }
            }
            GamepadFeedbackResolution.ClearPersistentPill -> {
                persistentPill = null
            }
            GamepadFeedbackResolution.None -> Unit
        }
    }

    fun clearTransientPill() {
        transientPill = null
    }

    fun clearAll() {
        pulsedAction = null
        transientPill = null
        persistentPill = null
    }
}

internal val LocalGamepadKeyFeedback = staticCompositionLocalOf<GamepadKeyFeedbackState?> { null }

/**
 * Compact, strictly non-interactive top-edge translucent capsule shown for gamepad actions that do
 * not currently have an unobstructed keycap on screen (e.g., `LT/RT` scroll or Utility Board active).
 */
@Composable
internal fun GamepadCompactPillOverlay(payload: GamepadCompactPillPayload?, modifier: Modifier = Modifier) {
    var displayed by remember { mutableStateOf(payload) }
    if (payload != null) {
        displayed = payload
    }
    val visualTheme = LocalDeckVisualTheme.current
    val intensity = LocalNeonGlassIntensity.current
    val enter = if (visualTheme.isEink) {
        EnterTransition.None
    } else {
        fadeIn(tween(80)) + scaleIn(initialScale = 0.94f, animationSpec = tween(80))
    }
    val exit = if (visualTheme.isEink) {
        ExitTransition.None
    } else {
        fadeOut(tween(110))
    }
    AnimatedVisibility(
        visible = payload != null,
        enter = enter,
        exit = exit,
        modifier = modifier
    ) {
        val active = displayed ?: return@AnimatedVisibility
        val style = resolveGamepadHudStyle(visualTheme, intensity, GamepadHudKind.INFO)
        val capsuleCorner = 12.dp
        val badgeCorner = 6.dp
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 8.dp),
            contentAlignment = Alignment.TopCenter
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(capsuleCorner))
                    .liquidGlassPanel(
                        visualTheme = visualTheme,
                        intensity = intensity,
                        cornerRadius = capsuleCorner,
                        classicFill = style.classicFill,
                        classicBorder = style.classicBorder,
                        glassFill = style.glassFill,
                        topLeftRim = style.topLeftRim,
                        bottomRightRim = style.bottomRightRim,
                        topSheenAlpha = style.topSheenAlpha,
                        ambientAuroraOverlay = false,
                        strokeWidthDp = style.strokeWidthDp.dp
                    )
                    .padding(horizontal = 12.dp, vertical = 5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(badgeCorner))
                        .background(style.badgeBg)
                        .border(1.dp, style.badgeBorder, RoundedCornerShape(badgeCorner))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = active.badge,
                        color = style.badgeText,
                        fontSize = 11.sp,
                        lineHeight = 13.sp,
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = LocalCyberMonoFont.current
                    )
                }
                Text(
                    text = active.label,
                    color = style.messageColor,
                    fontSize = 13.sp,
                    lineHeight = 15.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = LocalCyberMonoFont.current,
                    maxLines = 1
                )
            }
        }
    }
}
