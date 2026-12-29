/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.settings

import dev.duoime.engine.lite.LiteSchemaMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeckInputScenarioTest {

    @Test
    fun `resolveActiveInputScenario prioritizes dual screen then portrait then landscape hand mode`() {
        assertEquals(
            DeckInputScenario.DUAL_SCREEN,
            resolveActiveInputScenario(
                isDualScreenDeck = true,
                isPortraitLayout = true,
                handMode = DeckHandMode.SPLIT
            )
        )
        assertEquals(
            DeckInputScenario.PORTRAIT,
            resolveActiveInputScenario(
                isDualScreenDeck = false,
                isPortraitLayout = true,
                handMode = DeckHandMode.SPLIT
            )
        )
        assertEquals(
            DeckInputScenario.SPLIT,
            resolveActiveInputScenario(
                isDualScreenDeck = false,
                isPortraitLayout = false,
                handMode = DeckHandMode.SPLIT
            )
        )
        assertEquals(
            DeckInputScenario.LEFT_ONE_HANDED,
            resolveActiveInputScenario(
                isDualScreenDeck = false,
                isPortraitLayout = false,
                handMode = DeckHandMode.LEFT_ONE_HANDED
            )
        )
        assertEquals(
            DeckInputScenario.RIGHT_ONE_HANDED,
            resolveActiveInputScenario(
                isDualScreenDeck = false,
                isPortraitLayout = false,
                handMode = DeckHandMode.RIGHT_ONE_HANDED
            )
        )
    }

    @Test
    fun `T9 settings are independent per form factor shared for left-right and disabled in split`() {
        assertFalse(DeckInputScenario.SPLIT.supportsT9)
        assertTrue(DeckInputScenario.LEFT_ONE_HANDED.supportsT9)
        assertTrue(DeckInputScenario.RIGHT_ONE_HANDED.supportsT9)
        assertTrue(DeckInputScenario.PORTRAIT.supportsT9)
        assertTrue(DeckInputScenario.DUAL_SCREEN.supportsT9)

        val defaults = AppSettings.freshDefaults().copy(preferredChineseScheme = LiteSchemaMode.XIAOHE_SHUANGPIN)
        assertFalse(defaults.isT9EnabledForScenario(DeckInputScenario.SPLIT))
        assertTrue(defaults.isT9EnabledForScenario(DeckInputScenario.LEFT_ONE_HANDED))
        assertTrue(defaults.isT9EnabledForScenario(DeckInputScenario.RIGHT_ONE_HANDED))
        assertTrue(defaults.isT9EnabledForScenario(DeckInputScenario.PORTRAIT))
        assertFalse(defaults.isT9EnabledForScenario(DeckInputScenario.DUAL_SCREEN))

        // Enabling Dual-Screen T9 leaves Split in Xiaohe and toggles Dual-Screen independently
        val dualT9 = defaults.withT9EnabledForScenario(DeckInputScenario.DUAL_SCREEN, true)
        assertEquals(LiteSchemaMode.T9_PINYIN, dualT9.effectiveChineseInputMode(DeckInputScenario.DUAL_SCREEN))
        assertEquals(LiteSchemaMode.XIAOHE_SHUANGPIN, dualT9.effectiveChineseInputMode(DeckInputScenario.SPLIT))

        // Toggling Left updates Right identically, while keeping Portrait untouched
        val oneHandedOff = dualT9.withT9EnabledForScenario(DeckInputScenario.LEFT_ONE_HANDED, false)
        assertFalse(oneHandedOff.isT9EnabledForScenario(DeckInputScenario.LEFT_ONE_HANDED))
        assertFalse(oneHandedOff.isT9EnabledForScenario(DeckInputScenario.RIGHT_ONE_HANDED))
        assertTrue(oneHandedOff.isT9EnabledForScenario(DeckInputScenario.PORTRAIT))
        assertEquals(
            LiteSchemaMode.XIAOHE_SHUANGPIN,
            oneHandedOff.effectiveChineseInputMode(DeckInputScenario.RIGHT_ONE_HANDED)
        )

        // Attempt to turn on T9 in Split is ignored
        val splitIgnored = oneHandedOff.withT9EnabledForScenario(DeckInputScenario.SPLIT, true)
        assertFalse(splitIgnored.isT9EnabledForScenario(DeckInputScenario.SPLIT))
        assertEquals(LiteSchemaMode.XIAOHE_SHUANGPIN, splitIgnored.effectiveChineseInputMode(DeckInputScenario.SPLIT))
    }

    @Test
    fun `migratedScenarioT9 preserves legacy split vs one-handed T9 intent once`() {
        val legacySplit = SettingsJson.decodeFromString<AppSettings>(
            """{"handMode":"SPLIT","oneHandedChineseT9Enabled":true}"""
        ).migratedScenarioT9()
        assertTrue(legacySplit.scenarioT9Migrated)
        assertFalse(legacySplit.portraitChineseT9Enabled)
        assertFalse(legacySplit.dualScreenChineseT9Enabled)

        val legacyLeft = SettingsJson.decodeFromString<AppSettings>(
            """{"handMode":"LEFT_ONE_HANDED","oneHandedChineseT9Enabled":true}"""
        ).migratedScenarioT9()
        assertTrue(legacyLeft.scenarioT9Migrated)
        assertTrue(legacyLeft.portraitChineseT9Enabled)
        assertTrue(legacyLeft.dualScreenChineseT9Enabled)
    }
}
