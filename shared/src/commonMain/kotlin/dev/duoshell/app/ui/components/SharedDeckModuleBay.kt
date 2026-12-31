/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.duoshell.app.platform.LocalPlatformCapabilities
import dev.duoshell.app.settings.DeckBayModule
import dev.duoshell.app.ui.i18n.LocalAppStrings

@Composable
fun SharedDeckModuleBay(
    module: DeckBayModule,
    onSelectModule: (DeckBayModule) -> Unit,
    bindings: SharedDeckModuleBayBindings,
    extraSlots: DeckModuleBayExtraSlotRenderers = DeckModuleBayExtraSlotRenderers(),
    modifier: Modifier = Modifier
) {
    val capabilities = LocalPlatformCapabilities.current
    val allowNone = LocalBayAllowsNone.current
    val effectiveModule = resolveSupportedBayModule(
        requested = module,
        capabilities = capabilities,
        allowNone = allowNone,
        fallback = bindings.defaultFallbackModule
    )
    val initialRestore = if (bindings.defaultFallbackModule != DeckBayModule.NONE) {
        bindings.defaultFallbackModule
    } else {
        DeckBayModule.TRACKPAD
    }
    var lastActiveModule by remember { mutableStateOf(initialRestore) }
    if (effectiveModule != DeckBayModule.NONE) {
        lastActiveModule = effectiveModule
    }

    BoxWithConstraints(modifier = modifier) {
        when (resolveDeckBayRenderMode(maxHeight.value, maxWidth.value)) {
            DeckBayRenderMode.SPACER -> Spacer(modifier = Modifier.fillMaxSize())
            DeckBayRenderMode.COMPACT_ROW -> DeckBayCompactRow(
                effectiveModule,
                lastActiveModule,
                onSelectModule,
                bindings,
                extraSlots
            )
            DeckBayRenderMode.FULL -> DeckBayFullContent(
                effectiveModule,
                lastActiveModule,
                onSelectModule,
                bindings,
                extraSlots
            )
        }
    }
}

@Composable
private fun DeckBayCompactRow(
    module: DeckBayModule,
    lastActiveModule: DeckBayModule,
    onSelectModule: (DeckBayModule) -> Unit,
    bindings: SharedDeckModuleBayBindings,
    extraSlots: DeckModuleBayExtraSlotRenderers
) {
    if (module == DeckBayModule.NONE) {
        Box(modifier = Modifier.fillMaxSize()) {
            RestoreModulePill(
                onClick = {
                    bindings.onMarkInteraction()
                    onSelectModule(lastActiveModule)
                },
                modifier = Modifier.align(Alignment.TopEnd)
            )
        }
        return
    }
    Row(
        modifier = Modifier.fillMaxSize().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BayModuleSwitcherChips(
            selected = module,
            onSelect = { target ->
                bindings.onMarkInteraction()
                onSelectModule(target)
            },
            pillHeightDp = 22.dp
        )
        if (module == DeckBayModule.QUICK_SHELF) {
            DeckBayCompactQuickShelfExtras(bindings)
        } else {
            extraSlots.renderCompactExtras?.invoke(module)
        }
    }
}

@Composable
private fun DeckBayCompactQuickShelfExtras(bindings: SharedDeckModuleBayBindings) {
    val strings = LocalAppStrings.current
    val cb = bindings.quickShelfCallbacks
    for (capsule in QuickShelfLogic.DEFAULT_CAPSULES) {
        CompactBayPill(
            label = strings.quickShelfCapsuleLabel(capsule.id, capsule.label),
            selected = false,
            onClick = {
                bindings.onMarkInteraction()
                when (val act = capsule.action) {
                    is QuickShelfCapsuleAction.TextCommand -> cb.onTriggerTextCommand(act.text, false)
                    is QuickShelfCapsuleAction.ControlBytes -> cb.onSendControlBytes(act.bytes)
                    QuickShelfCapsuleAction.ClearScreen -> cb.onClearScreen()
                }
            }
        )
    }
}

@Composable
private fun DeckBayFullContent(
    module: DeckBayModule,
    lastActiveModule: DeckBayModule,
    onSelectModule: (DeckBayModule) -> Unit,
    bindings: SharedDeckModuleBayBindings,
    extraSlots: DeckModuleBayExtraSlotRenderers
) {
    if (module == DeckBayModule.NONE) {
        Box(modifier = Modifier.fillMaxSize()) {
            RestoreModulePill(
                onClick = {
                    bindings.onMarkInteraction()
                    onSelectModule(lastActiveModule)
                },
                modifier = Modifier.align(Alignment.TopEnd)
            )
        }
        return
    }
    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        BayHeaderBar(
            selected = module,
            onSelectModule = { target ->
                bindings.onMarkInteraction()
                onSelectModule(target)
            }
        )
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            DeckBayModuleSlotBody(module, bindings, extraSlots)
        }
    }
}

@Composable
private fun DeckBayModuleSlotBody(
    module: DeckBayModule,
    bindings: SharedDeckModuleBayBindings,
    extraSlots: DeckModuleBayExtraSlotRenderers
) {
    val fill = Modifier.fillMaxSize()
    when (module) {
        DeckBayModule.TRACKPAD -> TrackpadStrip(
            hapticEnabled = bindings.hapticEnabled,
            onVerticalScrollStep = bindings.onTrackpadVerticalStep,
            onHorizontalStep = bindings.onTrackpadHorizontalStep,
            hapticStrength = bindings.hapticStrength,
            feedbackController = bindings.feedbackPort,
            modifier = fill
        )
        DeckBayModule.QUICK_SHELF -> QuickShelfPanel(
            entries = bindings.quickShelfEntries,
            callbacks = bindings.quickShelfCallbacks,
            modifier = fill
        )
        DeckBayModule.WHITEBOARD -> extraSlots.renderWhiteboard?.invoke(fill)
        DeckBayModule.TELEMETRY -> extraSlots.renderTelemetry?.invoke(fill)
        DeckBayModule.LIVE_BOARD -> extraSlots.renderLiveBoard?.invoke(fill)
        DeckBayModule.THEATER -> extraSlots.renderTheater?.invoke(fill)
        DeckBayModule.NONE -> Unit
    }
}

@Composable
private fun BayHeaderBar(selected: DeckBayModule, onSelectModule: (DeckBayModule) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().height(30.dp).horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BayModuleSwitcherChips(selected = selected, onSelect = onSelectModule, pillHeightDp = 30.dp)
    }
}

@Composable
private fun BayModuleSwitcherChips(
    selected: DeckBayModule,
    onSelect: (DeckBayModule) -> Unit,
    pillHeightDp: Dp = 22.dp
) {
    val strings = LocalAppStrings.current
    val modules = supportedDeckBayModules(LocalPlatformCapabilities.current, LocalBayAllowsNone.current)
    modules.forEach { mod ->
        CompactBayPill(
            label = strings.deckBayModuleSwitcherChipLabel(mod),
            selected = selected == mod,
            onClick = { onSelect(mod) },
            pillHeightDp = pillHeightDp
        )
    }
}
