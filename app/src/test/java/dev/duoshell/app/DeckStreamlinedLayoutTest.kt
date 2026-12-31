/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app

import dev.duoime.engine.lite.LiteSchemaMode
import dev.duoshell.app.deck.DeckLayoutConfig
import dev.duoshell.app.deck.T9SubPanel
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckBayModule
import dev.duoshell.app.settings.DeckHandMode
import dev.duoshell.app.settings.DeckLayoutStyle
import dev.duoshell.app.settings.DeckVisualTheme
import dev.duoshell.app.settings.DockToolAction
import dev.duoshell.app.settings.SettingsJson
import dev.duoshell.app.ui.DeckDockToolCallbacks
import dev.duoshell.app.ui.DeckDockToolState
import dev.duoshell.app.ui.buildStreamlinedDockButtonSpecs
import dev.duoshell.app.ui.dock.DockButtonStyleEnv
import dev.duoshell.app.ui.i18n.AppStringsEn
import dev.duoshell.app.ui.theme.themeSurfaceTokens
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeckStreamlinedLayoutTest {

    private fun loadDefaultDeckConfig(): DeckLayoutConfig {
        val projectRoot = sequenceOf(File("."), File(".."))
            .map { it.canonicalFile }
            .first { File(it, "shared/src/commonMain/assets/layouts/default_deck.json").exists() }
        val raw = File(projectRoot, "shared/src/commonMain/assets/layouts/default_deck.json").readText(Charsets.UTF_8)
        return SettingsJson.decodeFromString<DeckLayoutConfig>(raw)
    }

    @Test
    fun `streamlined keycap layers enforce 5x5 matrices 1x5 aux strips and shifted number row flicks`() {
        val config = loadDefaultDeckConfig()

        assertEquals(5, config.streamlinedLeftBase.size)
        assertEquals(5, config.streamlinedRightBase.size)
        assertEquals(5, config.streamlinedLeftFn.size)
        assertEquals(5, config.streamlinedRightFn.size)
        config.streamlinedLeftBase.forEach { row -> assertEquals(5, row.sumOf { it.span }) }
        config.streamlinedRightBase.forEach { row -> assertEquals(5, row.sumOf { it.span }) }
        config.streamlinedLeftFn.forEach { row -> assertEquals(5, row.sumOf { it.span }) }
        config.streamlinedRightFn.forEach { row -> assertEquals(5, row.sumOf { it.span }) }
        assertEquals(5, config.streamlinedMergedBase.size)
        assertEquals(5, config.streamlinedMergedFn.size)
        config.streamlinedMergedBase.forEach { row -> assertEquals(10, row.sumOf { it.span }) }
        config.streamlinedMergedFn.forEach { row -> assertEquals(10, row.sumOf { it.span }) }

        assertEquals(1, config.streamlinedLeftAux.size)
        assertEquals(5, config.streamlinedLeftAux[0].size)
        assertEquals(1, config.streamlinedRightAux.size)
        assertEquals(5, config.streamlinedRightAux[0].size)
        assertEquals(1, config.streamlinedMergedAux.size)
        assertEquals(10, config.streamlinedMergedAux[0].size)
        assertEquals(2, config.dualScreenStreamlinedAux.size)
        assertEquals(10, config.dualScreenStreamlinedAux[0].size)
        assertEquals(10, config.dualScreenStreamlinedAux[1].size)
        assertEquals(
            listOf("^A", "^E", "^W", "^D", "^L", "Home", "PgUp", "\uf0ea", "↑", "NL"),
            config.dualScreenStreamlinedAux[0].map { it.label }
        )
        assertEquals(
            listOf("ESC", "Tab", "^C", "^B", "中/英", "End", "PgDn", "←", "↓", "→"),
            config.dualScreenStreamlinedAux[1].map { it.label }
        )
        assertEquals("SPECIAL:UP", config.dualScreenStreamlinedAux[0][8].action)
        assertEquals("SPECIAL:DOWN", config.dualScreenStreamlinedAux[1][8].action)
        assertEquals("SPECIAL:LEFT", config.dualScreenStreamlinedAux[1][7].action)
        assertEquals("SPECIAL:RIGHT", config.dualScreenStreamlinedAux[1][9].action)
        assertEquals(
            setOf("CTRL_CHAR:a", "CTRL_CHAR:e", "CTRL_CHAR:w", "CTRL_CHAR:d", "CTRL_CHAR:l", "SPECIAL:HOME", "SPECIAL:END", "SPECIAL:PAGE_UP", "SPECIAL:PAGE_DOWN", "SOFT_NEWLINE") +
                config.streamlinedMergedAux[0].map { it.action }.toSet(),
            config.dualScreenStreamlinedAux.flatten().map { it.action }.toSet()
        )

        val digitKeys = config.streamlinedLeftBase[0] + config.streamlinedRightBase[0]
        val expectedDigits = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")
        val expectedShifted = listOf("!", "@", "#", "$", "%", "^", "&", "*", "(", ")")
        assertEquals(expectedDigits, digitKeys.map { it.label })
        assertEquals(expectedShifted, digitKeys.map { it.swipeUpLabel })
        assertEquals(expectedShifted.map { "RAW:$it" }, digitKeys.map { it.swipeUpAction })

        val greekOrCircled = Regex("[①②③④⑤⑥⑦⑧⑨⑩α-ωΑ-Ω]")
        val baseRow0Texts = digitKeys.flatMap { listOf(it.label, it.subLabel, it.swipeUpLabel, it.swipeDownLabel) }
        assertTrue(
            "Streamlined Row 0 digits must not retain Greek or circled-digit labels",
            baseRow0Texts.none { greekOrCircled.containsMatchIn(it) }
        )
    }

    @Test
    fun `streamlined one handed layout reaches all 95 printable ASCII characters and preserves T9`() {
        val config = loadDefaultDeckConfig()
        val all95PrintableAscii = (0x20..0x7E).map { it.toChar() }.toSet()
        val hasShift = config.streamlinedMergedBase.flatten().any { it.action == "MOD_SHIFT" }
        val reachableAscii = buildSet {
            for (spec in config.streamlinedMergedBase.flatten() + config.streamlinedMergedFn.flatten()) {
                if (spec.action == "SPACE") add(' ')
                for (act in listOf(spec.action, spec.swipeUpAction, spec.swipeDownAction)) {
                    when {
                        act.startsWith("CHAR:") -> {
                            val ch = act.removePrefix("CHAR:").singleOrNull()
                            if (ch != null && ch.code in 0x20..0x7E) {
                                add(ch)
                                if (hasShift && ch.isLetter()) add(ch.uppercaseChar())
                            }
                        }
                        act.startsWith("RAW:") -> {
                            val payload = act.removePrefix("RAW:")
                            if (payload.length == 1 && payload[0].code in 0x20..0x7E) {
                                add(payload[0])
                            }
                        }
                    }
                }
            }
        }
        assertEquals(
            "Streamlined mergedBase + mergedFn must cover all 95 printable ASCII characters",
            all95PrintableAscii,
            reachableAscii
        )

        assertEquals(
            config.streamlinedMergedBase,
            config.resolveOneHandedKeypadRows(
                fnActive = false,
                imeMode = LiteSchemaMode.ENGLISH,
                oneHandedChineseT9Enabled = true,
                streamlined = true
            )
        )
        assertEquals(
            config.streamlinedMergedFn,
            config.resolveOneHandedKeypadRows(
                fnActive = true,
                imeMode = LiteSchemaMode.ENGLISH,
                oneHandedChineseT9Enabled = true,
                streamlined = true
            )
        )
        assertEquals(
            config.oneHandedChineseT9,
            config.resolveOneHandedKeypadRows(
                fnActive = true,
                imeMode = LiteSchemaMode.T9_PINYIN,
                oneHandedChineseT9Enabled = true,
                t9SubPanel = T9SubPanel.NONE,
                streamlined = true
            )
        )
        assertEquals(
            config.oneHandedChineseT9,
            config.resolveOneHandedKeypadRows(
                fnActive = false,
                imeMode = LiteSchemaMode.T9_PINYIN,
                oneHandedChineseT9Enabled = true,
                t9SubPanel = T9SubPanel.NONE,
                streamlined = true
            )
        )
        assertEquals(
            config.oneHandedT9Number,
            config.resolveOneHandedKeypadRows(
                fnActive = false,
                imeMode = LiteSchemaMode.T9_PINYIN,
                oneHandedChineseT9Enabled = true,
                t9SubPanel = T9SubPanel.NUMBER,
                streamlined = true
            )
        )
    }

    @Test
    fun `streamlined settings defaults dual bay visibility dock pinning and resetDialogDefaults behave cleanly`() {
        val fresh = AppSettings.freshDefaults()
        assertEquals(DeckLayoutStyle.STREAMLINED, fresh.deckLayoutStyle)
        assertTrue(fresh.isStreamlinedLayout)
        assertFalse(fresh.streamlinedAuxCollapsed)
        assertFalse(fresh.streamlinedDualBayEnabled)
        assertEquals(emptyList<DockToolAction>(), fresh.pinnedDockTools)
        assertEquals(DeckBayModule.NONE, fresh.effectiveLeftSplitBayModule())

        assertEquals(
            DeckBayModule.TELEMETRY,
            fresh.copy(streamlinedDualBayEnabled = true).effectiveLeftSplitBayModule()
        )
        assertEquals(
            DeckBayModule.TELEMETRY,
            fresh.copy(deckLayoutStyle = DeckLayoutStyle.CLASSIC).effectiveLeftSplitBayModule()
        )

        val pinned1 = fresh.togglePinnedDockTool(DockToolAction.SETTINGS)
        val pinned2 = pinned1.togglePinnedDockTool(DockToolAction.HAND_MODE)
        assertEquals(listOf(DockToolAction.SETTINGS, DockToolAction.HAND_MODE), pinned2.pinnedDockTools)
        val unpinned = pinned2.togglePinnedDockTool(DockToolAction.SETTINGS)
        assertEquals(listOf(DockToolAction.HAND_MODE), unpinned.pinnedDockTools)
        val deduped = fresh.copy(
            pinnedDockTools = listOf(DockToolAction.HAND_MODE, DockToolAction.HAND_MODE, DockToolAction.SETTINGS)
        ).togglePinnedDockTool(DockToolAction.SSH_SYNC)
        assertEquals(
            listOf(DockToolAction.HAND_MODE, DockToolAction.SETTINGS, DockToolAction.SSH_SYNC),
            deduped.pinnedDockTools
        )

        val legacy = SettingsJson.decodeFromString<AppSettings>("""{"visualTheme":"CLASSIC_CHARCOAL"}""")
        assertEquals(DeckLayoutStyle.STREAMLINED, legacy.deckLayoutStyle)
        assertFalse(legacy.streamlinedAuxCollapsed)
        assertFalse(legacy.streamlinedDualBayEnabled)
        assertEquals(emptyList<DockToolAction>(), legacy.pinnedDockTools)

        val reset = AppSettings(
            deckLayoutStyle = DeckLayoutStyle.CLASSIC,
            streamlinedAuxCollapsed = true,
            streamlinedDualBayEnabled = true,
            pinnedDockTools = listOf(DockToolAction.LAYOUT_LOCK, DockToolAction.SETTINGS)
        ).resetDialogDefaults()
        assertEquals(DeckLayoutStyle.CLASSIC, reset.deckLayoutStyle)
        assertFalse(reset.streamlinedAuxCollapsed)
        assertFalse(reset.streamlinedDualBayEnabled)
        assertEquals(emptyList<DockToolAction>(), reset.pinnedDockTools)
    }

    @Test
    fun `buildStreamlinedDockButtonSpecs renders Tier 1 conditional unlock and ordered pinned tools`() {
        val callbacks = DeckDockToolCallbacks(
            onOpenHosts = {},
            onOpenSettings = {},
            onToggleVoice = {},
            onOpenBookReader = {},
            onCycleHandMode = {},
            onToggleLayoutLock = {},
            onEnterScreensaver = {},
            onOpenQuickMenu = {},
            onOpenSshSync = {}
        )
        val env = DockButtonStyleEnv(
            tokens = themeSurfaceTokens(DeckVisualTheme.CLASSIC_CHARCOAL),
            strings = AppStringsEn,
            sshSyncConnected = false
        )

        val defaultLabels = buildStreamlinedDockButtonSpecs(
            isCompactWidth = false,
            dockState = DeckDockToolState(
                layoutUnlocked = false,
                voiceListening = false,
                voicePartial = "",
                isStreamlinedLayout = true,
                pinnedDockTools = emptyList(),
                handMode = DeckHandMode.SPLIT
            ),
            callbacks = callbacks,
            env = env
        ).map { it.label }
        assertEquals(listOf("📖", "🎙", "≡"), defaultLabels)

        val compactLabels = buildStreamlinedDockButtonSpecs(
            isCompactWidth = true,
            dockState = DeckDockToolState(
                layoutUnlocked = false,
                voiceListening = false,
                voicePartial = "",
                isStreamlinedLayout = true,
                pinnedDockTools = emptyList(),
                handMode = DeckHandMode.SPLIT
            ),
            callbacks = callbacks,
            env = env
        ).map { it.label }
        assertEquals(listOf("📖", "🎙", "≡"), compactLabels)

        val unlockedLabels = buildStreamlinedDockButtonSpecs(
            isCompactWidth = false,
            dockState = DeckDockToolState(
                layoutUnlocked = true,
                voiceListening = false,
                voicePartial = "",
                isStreamlinedLayout = true,
                pinnedDockTools = listOf(DockToolAction.SETTINGS, DockToolAction.SCREENSAVER),
                handMode = DeckHandMode.SPLIT
            ),
            callbacks = callbacks,
            env = env
        ).map { it.label }
        assertEquals(listOf("📖", "🎙", "🔓", "⚙", "🌙", "≡"), unlockedLabels)

        val unlockedWithPinnedLockLabels = buildStreamlinedDockButtonSpecs(
            isCompactWidth = false,
            dockState = DeckDockToolState(
                layoutUnlocked = true,
                voiceListening = false,
                voicePartial = "",
                isStreamlinedLayout = true,
                pinnedDockTools = listOf(DockToolAction.LAYOUT_LOCK, DockToolAction.SETTINGS),
                handMode = DeckHandMode.SPLIT
            ),
            callbacks = callbacks,
            env = env
        ).map { it.label }
        assertEquals(listOf("📖", "🎙", "🔓", "⚙", "≡"), unlockedWithPinnedLockLabels)

        DeckVisualTheme.entries.forEach { theme ->
            val themeTokens = themeSurfaceTokens(theme)
            val themeButtons = buildStreamlinedDockButtonSpecs(
                isCompactWidth = false,
                dockState = DeckDockToolState(
                    layoutUnlocked = false,
                    voiceListening = false,
                    voicePartial = "",
                    isStreamlinedLayout = true,
                    pinnedDockTools = emptyList(),
                    handMode = DeckHandMode.SPLIT
                ),
                callbacks = callbacks,
                env = DockButtonStyleEnv(
                    tokens = themeTokens,
                    strings = AppStringsEn,
                    sshSyncConnected = false
                )
            )
            val quickMenuSpec = themeButtons.last()
            assertEquals("≡", quickMenuSpec.label)
            assertEquals(themeTokens.primaryAccent, quickMenuSpec.accent)
        }
        val withHideCallbacks = callbacks.copy(onHideKeyboard = {})
        val labelsWithHide = buildStreamlinedDockButtonSpecs(
            isCompactWidth = false,
            dockState = DeckDockToolState(
                layoutUnlocked = false,
                voiceListening = false,
                voicePartial = "",
                isStreamlinedLayout = true,
                pinnedDockTools = emptyList(),
                handMode = DeckHandMode.SPLIT
            ),
            callbacks = withHideCallbacks,
            env = env
        ).map { it.label }
        assertEquals(listOf("📖", "🎙", "⌄", "≡"), labelsWithHide)

        val labelsWithoutHandMode = buildStreamlinedDockButtonSpecs(
            isCompactWidth = false,
            dockState = DeckDockToolState(
                layoutUnlocked = false,
                voiceListening = false,
                voicePartial = "",
                isStreamlinedLayout = true,
                pinnedDockTools = listOf(DockToolAction.HAND_MODE, DockToolAction.SETTINGS),
                handMode = DeckHandMode.SPLIT,
                hideHandModeControls = true
            ),
            callbacks = callbacks,
            env = env
        ).map { it.label }
        assertEquals(listOf("📖", "🎙", "⚙", "≡"), labelsWithoutHandMode)
    }
}
