/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.settings

import dev.duoshell.app.feedback.KeySoundStyle
import dev.duoshell.app.ui.ActiveVisibleBaySlot
import dev.duoshell.app.ui.CYCLABLE_BAY_MODULES
import dev.duoshell.app.ui.DeckViewportMetrics
import dev.duoshell.app.ui.DeckVisibilityState
import dev.duoshell.app.ui.cycleDeckBayModule
import dev.duoshell.app.ui.resolveActiveVisibleBaySlot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeckBayModuleTest {

    @Test
    fun enumProvidesExpectedIconsAndLabels() {
        assertEquals(
            listOf(
                DeckBayModule.WHITEBOARD,
                DeckBayModule.TELEMETRY,
                DeckBayModule.LIVE_BOARD,
                DeckBayModule.TRACKPAD,
                DeckBayModule.QUICK_SHELF,
                DeckBayModule.THEATER,
                DeckBayModule.NONE
            ),
            DeckBayModule.entries
        )

        assertEquals("🎨", DeckBayModule.WHITEBOARD.icon)
        assertEquals("白板", DeckBayModule.WHITEBOARD.shortLabel)
        assertEquals("🎨 白板", DeckBayModule.WHITEBOARD.switcherChipLabel)

        assertEquals("📊", DeckBayModule.TELEMETRY.icon)
        assertEquals("监控", DeckBayModule.TELEMETRY.shortLabel)
        assertEquals("📊 监控 (Telemetry)", DeckBayModule.TELEMETRY.settingsLabel)
        assertEquals("📊 监控", DeckBayModule.TELEMETRY.switcherChipLabel)

        assertEquals("📡", DeckBayModule.LIVE_BOARD.icon)
        assertEquals("看板", DeckBayModule.LIVE_BOARD.shortLabel)
        assertEquals("📡 看板 (Live Board)", DeckBayModule.LIVE_BOARD.settingsLabel)
        assertEquals("📡 看板", DeckBayModule.LIVE_BOARD.switcherChipLabel)

        assertEquals("⇅", DeckBayModule.TRACKPAD.icon)
        assertEquals("触控", DeckBayModule.TRACKPAD.shortLabel)
        assertEquals("⇅ 触控", DeckBayModule.TRACKPAD.switcherChipLabel)

        assertEquals("⚡", DeckBayModule.QUICK_SHELF.icon)
        assertEquals("快捷", DeckBayModule.QUICK_SHELF.shortLabel)
        assertEquals("⚡ 快捷", DeckBayModule.QUICK_SHELF.switcherChipLabel)
        assertEquals("⚡ 快捷 (Quick Shelf)", DeckBayModule.QUICK_SHELF.settingsLabel)

        assertEquals("🎭", DeckBayModule.THEATER.icon)
        assertEquals("剧场", DeckBayModule.THEATER.shortLabel)
        assertEquals("🎭 剧场", DeckBayModule.THEATER.switcherChipLabel)
        assertEquals("🎭 剧场 (Theater)", DeckBayModule.THEATER.settingsLabel)

        assertEquals("✕", DeckBayModule.NONE.icon)
        assertEquals("关闭", DeckBayModule.NONE.shortLabel)
        assertEquals("✕", DeckBayModule.NONE.switcherChipLabel)
    }

    @Test
    fun freshAndResetDefaultsEnableTelemetryLeftSplitAndWhiteboardPrimary() {
        val fresh = AppSettings.freshDefaults()
        assertEquals(DeckBayModule.WHITEBOARD, fresh.primaryBayModule)
        assertEquals(DeckBayModule.TELEMETRY, fresh.leftSplitBayModule)
        assertEquals(TheaterMatchup.GUAN_YU_VS_QIN_QIONG, fresh.theaterMatchup)
        assertTrue(fresh.trackpadEnabled)
        assertTrue(fresh.deckBayMigrated)
        assertTrue(fresh.telemetryDefaultApplied)
        assertTrue(fresh.spacebarCursorScrubEnabled)

        val reset = AppSettings(
            primaryBayModule = DeckBayModule.NONE,
            leftSplitBayModule = DeckBayModule.NONE,
            theaterMatchup = TheaterMatchup.WUKONG_VS_SUPERMAN,
            trackpadEnabled = false,
            deckBayMigrated = false,
            telemetryDefaultApplied = false,
            spacebarCursorScrubEnabled = false,
            terminalFontSizeSp = 15f
        ).resetDialogDefaults()
        assertEquals(DeckBayModule.WHITEBOARD, reset.primaryBayModule)
        assertEquals(DeckBayModule.TELEMETRY, reset.leftSplitBayModule)
        assertEquals(TheaterMatchup.GUAN_YU_VS_QIN_QIONG, reset.theaterMatchup)
        assertTrue(reset.trackpadEnabled)
        assertTrue(reset.deckBayMigrated)
        assertTrue(reset.telemetryDefaultApplied)
        assertTrue(reset.spacebarCursorScrubEnabled)
    }

    @Test
    fun migratesLegacyV3TrackpadDisabledToNoneAndAppliesLeftTelemetryDefaultOnce() {
        val legacyJson = """
            {
              "trackpadEnabled": false,
              "deckRowLayoutVersion": 3
            }
        """.trimIndent()
        val decoded = SettingsJson.decodeFromString<AppSettings>(legacyJson)
        assertFalse(decoded.deckBayMigrated)
        assertFalse(decoded.telemetryDefaultApplied)

        val migrated = decoded.migratedToCurrentRowLayout()
        assertEquals(DeckBayModule.NONE, migrated.primaryBayModule)
        assertEquals(DeckBayModule.TELEMETRY, migrated.leftSplitBayModule)
        assertFalse(migrated.trackpadEnabled)
        assertTrue(migrated.deckBayMigrated)
        assertTrue(migrated.telemetryDefaultApplied)
    }

    @Test
    fun migratesLegacyUnversionedTrackpadEnabledToWhiteboardAndLeftTelemetry() {
        val legacyJson = """
            {
              "trackpadEnabled": true
            }
        """.trimIndent()
        val migrated = SettingsJson.decodeFromString<AppSettings>(legacyJson)
            .migratedToCurrentRowLayout()

        assertEquals(DeckBayModule.WHITEBOARD, migrated.primaryBayModule)
        assertEquals(DeckBayModule.TELEMETRY, migrated.leftSplitBayModule)
        assertTrue(migrated.trackpadEnabled)
        assertTrue(migrated.deckBayMigrated)
        assertTrue(migrated.telemetryDefaultApplied)
    }

    @Test
    fun doesNotOverwriteUserDisabledLeftSplitBayAfterTelemetryMigrationApplied() {
        val userDisabledJson = """
            {
              "primaryBayModule": "WHITEBOARD",
              "leftSplitBayModule": "NONE",
              "deckBayMigrated": true,
              "telemetryDefaultApplied": true,
              "deckRowLayoutVersion": 3
            }
        """.trimIndent()
        val decoded = SettingsJson.decodeFromString<AppSettings>(userDisabledJson)
        val migrated = decoded.migratedToCurrentRowLayout()

        assertEquals(DeckBayModule.NONE, migrated.leftSplitBayModule)
        assertTrue(migrated.telemetryDefaultApplied)
        assertEquals(decoded, migrated)
    }

    @Test
    fun preservesExistingNonNoneLeftSplitBayAndMarksTelemetryDefaultApplied() {
        val v10CustomizedJson = """
            {
              "primaryBayModule": "WHITEBOARD",
              "leftSplitBayModule": "TRACKPAD",
              "deckBayMigrated": true,
              "deckRowLayoutVersion": 3
            }
        """.trimIndent()
        val decoded = SettingsJson.decodeFromString<AppSettings>(v10CustomizedJson)
        assertFalse(decoded.telemetryDefaultApplied)

        val migrated = decoded.migratedToCurrentRowLayout()
        assertEquals(DeckBayModule.TRACKPAD, migrated.leftSplitBayModule)
        assertTrue(migrated.telemetryDefaultApplied)

        // Subsequent manual disable of left split bay must remain NONE.
        val disabledLater = migrated.copy(leftSplitBayModule = DeckBayModule.NONE)
            .migratedToCurrentRowLayout()
        assertEquals(DeckBayModule.NONE, disabledLater.leftSplitBayModule)
        assertTrue(disabledLater.telemetryDefaultApplied)
    }

    @Test
    fun keepsTrackpadEnabledSynchronizedWithPrimaryBayModuleAfterMigration() {
        val noneButDesynced = AppSettings(
            primaryBayModule = DeckBayModule.NONE,
            trackpadEnabled = true,
            deckBayMigrated = true,
            telemetryDefaultApplied = true
        ).migratedToCurrentRowLayout()
        assertFalse(noneButDesynced.trackpadEnabled)

        val trackpadButDesynced = AppSettings(
            primaryBayModule = DeckBayModule.TRACKPAD,
            trackpadEnabled = false,
            deckBayMigrated = true,
            telemetryDefaultApplied = true
        ).migratedToCurrentRowLayout()
        assertTrue(trackpadButDesynced.trackpadEnabled)
    }

    @Test
    fun coercesUnknownFutureEnumValuesSafelyToDefaults() {
        val futureJson = """
            {
              "primaryBayModule": "FUTURE_PRIMARY_BAY",
              "leftSplitBayModule": "FUTURE_LEFT_BAY",
              "theaterMatchup": "FUTURE_MATCHUP",
              "theaterRotationMode": "FUTURE_ROTATION",
              "theaterRotationSeconds": 9999,
              "deckBayMigrated": true,
              "telemetryDefaultApplied": true,
              "handMode": "FUTURE_HOLOGRAPHIC"
            }
        """.trimIndent()

        val decoded = SettingsJson.decodeFromString<AppSettings>(futureJson)
        assertEquals(DeckBayModule.WHITEBOARD, decoded.primaryBayModule)
        assertEquals(DeckBayModule.NONE, decoded.leftSplitBayModule)
        assertEquals(TheaterMatchup.GUAN_YU_VS_QIN_QIONG, decoded.theaterMatchup)
        assertEquals(TheaterRotationMode.OFF, decoded.theaterRotationMode)
        assertEquals(DEFAULT_THEATER_ROTATION_SECONDS, sanitizeTheaterRotationSeconds(decoded.theaterRotationSeconds))
        assertEquals(DeckHandMode.SPLIT, decoded.handMode)
        assertTrue(decoded.deckBayMigrated)
        assertTrue(decoded.telemetryDefaultApplied)
    }

    @Test
    fun migratesLegacySingleRowCandidateSettingToFixedTwoRowLayout() {
        val defaultSettings = AppSettings()
        assertFalse(defaultSettings.candidateCompactSingleRow)
        assertFalse(AppSettings.freshDefaults().candidateCompactSingleRow)

        val legacyV1SingleRow = """
            {
              "candidateCompactSingleRow": true,
              "deckRowLayoutVersion": 1,
              "unknownFutureToggle": true
            }
        """.trimIndent()
        val migratedV1 = SettingsJson.decodeFromString<AppSettings>(legacyV1SingleRow)
            .migratedToCurrentRowLayout()
        assertFalse(migratedV1.candidateCompactSingleRow)
        assertEquals(AppSettings.CURRENT_DECK_ROW_LAYOUT_VERSION, migratedV1.deckRowLayoutVersion)

        val legacyV3SingleRow = """
            {
              "candidateCompactSingleRow": true,
              "deckBayMigrated": true,
              "telemetryDefaultApplied": true,
              "deckRowLayoutVersion": 3
            }
        """.trimIndent()
        val migratedV3 = SettingsJson.decodeFromString<AppSettings>(legacyV3SingleRow)
            .migratedToCurrentRowLayout()
        assertFalse(migratedV3.candidateCompactSingleRow)

        val reset = AppSettings(candidateCompactSingleRow = true).resetDialogDefaults()
        assertFalse(reset.candidateCompactSingleRow)
    }

    @Test
    fun roundTripSerializationPreservesDeckBayModules() {
        val original = AppSettings.freshDefaults().copy(
            primaryBayModule = DeckBayModule.THEATER,
            leftSplitBayModule = DeckBayModule.LIVE_BOARD,
            herdrBoardTarget = "t4m",
            herdrBoardHint = "watch-progress",
            herdrBoardLockedFontSizeSp = 10.5f,
            theaterMatchup = TheaterMatchup.WUKONG_VS_SUPERMAN,
            theaterRotationMode = TheaterRotationMode.COZY_ANIME,
            theaterRotationSeconds = 45,
            spacebarCursorScrubEnabled = false
        )
        val encoded = SettingsJson.encodeToString(AppSettings.serializer(), original)
        val decoded = SettingsJson.decodeFromString<AppSettings>(encoded)
        assertEquals(DeckBayModule.THEATER, decoded.primaryBayModule)
        assertEquals(DeckBayModule.LIVE_BOARD, decoded.leftSplitBayModule)
        assertEquals("t4m", decoded.herdrBoardTarget)
        assertEquals("watch-progress", decoded.herdrBoardHint)
        assertEquals(10.5f, decoded.herdrBoardLockedFontSizeSp, 0.001f)
        assertEquals(TheaterMatchup.WUKONG_VS_SUPERMAN, decoded.theaterMatchup)
        assertEquals(TheaterRotationMode.COZY_ANIME, decoded.theaterRotationMode)
        assertEquals(45, decoded.theaterRotationSeconds)
        assertFalse(decoded.spacebarCursorScrubEnabled)
        assertTrue(decoded.deckBayMigrated)
        assertTrue(decoded.telemetryDefaultApplied)

        val reset = decoded.resetDialogDefaults()
        assertEquals(TheaterRotationMode.OFF, reset.theaterRotationMode)
        assertEquals(DEFAULT_THEATER_ROTATION_SECONDS, reset.theaterRotationSeconds)
        assertEquals("", reset.herdrBoardTarget)
        assertEquals("", reset.herdrBoardHint)
        assertEquals(0f, reset.herdrBoardLockedFontSizeSp, 0.001f)

        assertEquals(0f, sanitizeHerdrBoardLockedFontSizeSp(0f), 0.001f)
        assertEquals(0f, sanitizeHerdrBoardLockedFontSizeSp(-5f), 0.001f)
        assertEquals(0f, sanitizeHerdrBoardLockedFontSizeSp(Float.NaN), 0.001f)
        assertEquals(10f, sanitizeHerdrBoardLockedFontSizeSp(8f), 0.001f)
        assertEquals(24f, sanitizeHerdrBoardLockedFontSizeSp(30f), 0.001f)

        for (matchup in TheaterMatchup.entries) {
            val encodedMatchup = SettingsJson.encodeToString(
                AppSettings.serializer(),
                original.copy(theaterMatchup = matchup)
            )
            val decodedMatchup = SettingsJson.decodeFromString<AppSettings>(encodedMatchup)
            assertEquals(matchup, decodedMatchup.theaterMatchup)
        }

        for (mode in TheaterRotationMode.entries) {
            val encodedMode = SettingsJson.encodeToString(
                AppSettings.serializer(),
                original.copy(theaterRotationMode = mode)
            )
            val decodedMode = SettingsJson.decodeFromString<AppSettings>(encodedMode)
            assertEquals(mode, decodedMode.theaterRotationMode)
        }
    }

    @Test
    fun einkTheaterGroupAndRotationModeExposeExpectedMetadataAndPools() {
        val einkMatchups = TheaterMatchup.entries.filter { it.styleGroup == TheaterStyleGroup.EINK_INK }
        assertEquals(
            listOf(
                TheaterMatchup.EINK_POETRY_SCROLL,
                TheaterMatchup.EINK_ZEN_BAMBOO,
                TheaterMatchup.EINK_FLIP_HOURGLASS,
                TheaterMatchup.EINK_BONSAI_GROWTH
            ),
            einkMatchups
        )
        assertTrue(einkMatchups.all { it.isEinkInk && !it.isCozyAnime && !it.isArcadeFighter })

        assertEquals("🖋️", TheaterRotationMode.EINK_INK.compactBadge)
        assertEquals("🖋️ 墨水", TheaterRotationMode.EINK_INK.chipLabel)
        assertEquals("🖋️ 墨水极简轮换 (E-Ink)", TheaterRotationMode.EINK_INK.settingsLabel)
        assertEquals(einkMatchups, TheaterRotationMode.EINK_INK.pool())
        assertTrue(TheaterRotationMode.CYBER_ARCADE.pool().none { it.isEinkInk })
        assertTrue(TheaterRotationMode.COZY_ANIME.pool().none { it.isEinkInk })
    }

    @Test
    fun roundTripAndLegacyFallbackForSoundStyle() {
        val legacyJson = """{"handMode":"LEFT_ONE_HANDED","soundEnabled":true}"""
        val decodedLegacy = SettingsJson.decodeFromString<AppSettings>(legacyJson)
        assertEquals(KeySoundStyle.MECHANICAL, decodedLegacy.soundStyle)
        assertEquals(KeySoundStyle.GRAND_PIANO, decodedLegacy.bandLetterInstrument)
        assertEquals(KeySoundStyle.KALIMBA_MUSIC_BOX, decodedLegacy.bandNumberInstrument)
        assertEquals(KeySoundStyle.GUZHENG, decodedLegacy.bandSymbolInstrument)
        assertEquals(KeySoundStyle.ACOUSTIC_DRUM_KIT, decodedLegacy.bandFunctionInstrument)

        for (style in KeySoundStyle.entries) {
            val original = AppSettings.freshDefaults().copy(soundStyle = style)
            val encoded = SettingsJson.encodeToString(AppSettings.serializer(), original)
            val decoded = SettingsJson.decodeFromString<AppSettings>(encoded)
            assertEquals(style, decoded.soundStyle)
            assertEquals(style, decoded.resetDialogDefaults().soundStyle)
        }
    }

    @Test
    fun roundTripAndSanitizationForBandEnsembleSettings() {
        val custom = AppSettings.freshDefaults().copy(
            soundStyle = KeySoundStyle.BAND_ENSEMBLE,
            bandLetterInstrument = KeySoundStyle.JAZZ_RHODES,
            bandNumberInstrument = KeySoundStyle.BRONZE_CHIME_JADE,
            bandSymbolInstrument = KeySoundStyle.HARP_NYLON,
            bandFunctionInstrument = KeySoundStyle.MARIMBA_HANDPAN
        )
        val encoded = SettingsJson.encodeToString(AppSettings.serializer(), custom)
        val decoded = SettingsJson.decodeFromString<AppSettings>(encoded).migratedToCurrentRowLayout()
        assertEquals(KeySoundStyle.BAND_ENSEMBLE, decoded.soundStyle)
        assertEquals(KeySoundStyle.JAZZ_RHODES, decoded.bandLetterInstrument)
        assertEquals(KeySoundStyle.BRONZE_CHIME_JADE, decoded.bandNumberInstrument)
        assertEquals(KeySoundStyle.HARP_NYLON, decoded.bandSymbolInstrument)
        assertEquals(KeySoundStyle.MARIMBA_HANDPAN, decoded.bandFunctionInstrument)

        // Persisted BAND_ENSEMBLE in any zone field must be sanitized on load/migration
        val poisonedJson = """
            {
              "soundStyle": "BAND_ENSEMBLE",
              "bandLetterInstrument": "BAND_ENSEMBLE",
              "bandNumberInstrument": "BAND_ENSEMBLE",
              "bandSymbolInstrument": "BAND_ENSEMBLE",
              "bandFunctionInstrument": "BAND_ENSEMBLE",
              "deckBayMigrated": true,
              "telemetryDefaultApplied": true,
              "deckRowLayoutVersion": 3
            }
        """.trimIndent()
        val sanitized = SettingsJson.decodeFromString<AppSettings>(poisonedJson).migratedToCurrentRowLayout()
        assertEquals(KeySoundStyle.BAND_ENSEMBLE, sanitized.soundStyle)
        assertEquals(KeySoundStyle.GRAND_PIANO, sanitized.bandLetterInstrument)
        assertEquals(KeySoundStyle.KALIMBA_MUSIC_BOX, sanitized.bandNumberInstrument)
        assertEquals(KeySoundStyle.GUZHENG, sanitized.bandSymbolInstrument)
        assertEquals(KeySoundStyle.ACOUSTIC_DRUM_KIT, sanitized.bandFunctionInstrument)

        // resetDialogDefaults restores default band instruments while preserving selected soundStyle
        val reset = decoded.resetDialogDefaults()
        assertEquals(KeySoundStyle.BAND_ENSEMBLE, reset.soundStyle)
        assertEquals(KeySoundStyle.GRAND_PIANO, reset.bandLetterInstrument)
        assertEquals(KeySoundStyle.KALIMBA_MUSIC_BOX, reset.bandNumberInstrument)
        assertEquals(KeySoundStyle.GUZHENG, reset.bandSymbolInstrument)
        assertEquals(KeySoundStyle.ACOUSTIC_DRUM_KIT, reset.bandFunctionInstrument)
    }

    @Test
    fun cyclesNonNoneBayModulesAndResolvesActiveVisibleSlotAcrossModes() {
        assertEquals(
            listOf(
                DeckBayModule.WHITEBOARD,
                DeckBayModule.TELEMETRY,
                DeckBayModule.LIVE_BOARD,
                DeckBayModule.TRACKPAD,
                DeckBayModule.QUICK_SHELF,
                DeckBayModule.THEATER
            ),
            CYCLABLE_BAY_MODULES
        )
        assertFalse(DeckBayModule.NONE in CYCLABLE_BAY_MODULES)

        assertEquals(DeckBayModule.TELEMETRY, cycleDeckBayModule(DeckBayModule.WHITEBOARD, 1))
        assertEquals(DeckBayModule.WHITEBOARD, cycleDeckBayModule(DeckBayModule.THEATER, 1))
        assertEquals(DeckBayModule.THEATER, cycleDeckBayModule(DeckBayModule.WHITEBOARD, -1))
        assertEquals(DeckBayModule.WHITEBOARD, cycleDeckBayModule(DeckBayModule.TELEMETRY, -1))
        assertEquals(DeckBayModule.WHITEBOARD, cycleDeckBayModule(DeckBayModule.NONE, 1))
        assertEquals(DeckBayModule.THEATER, cycleDeckBayModule(DeckBayModule.NONE, -1))

        val baseMetrics = DeckViewportMetrics(
            screenWidthDp = 1280f,
            screenHeightDp = 720f,
            containerWidthPx = 2560,
            containerHeightPx = 1440,
            splitterTotalDp = 2f,
            singleSplitterDp = 1f,
            effectiveLeftWidthDp = 220f,
            effectiveRightWidthDp = 220f,
            effectiveSideRailWidthDp = 48f,
            canExpandSideRail = true,
            effectiveOneHandedWidthDp = 260f,
            effectiveBottomDockHeightDp = 104f,
            effectiveBottomPaddingDp = 0f,
            effectiveKeypadHeightDp = 300f
        )

        val splitSettings = AppSettings.freshDefaults().copy(
            handMode = DeckHandMode.SPLIT,
            primaryBayModule = DeckBayModule.WHITEBOARD,
            leftSplitBayModule = DeckBayModule.TELEMETRY
        )
        val visibility = DeckVisibilityState()

        // Split: prefers PRIMARY when != NONE, falls back to LEFT_SPLIT when streamlined dual-bay / classic enabled
        assertEquals(
            ActiveVisibleBaySlot.PRIMARY,
            resolveActiveVisibleBaySlot(splitSettings, baseMetrics, visibility)
        )
        val primaryNoneStreamlined = splitSettings.copy(primaryBayModule = DeckBayModule.NONE)
        assertNull(resolveActiveVisibleBaySlot(primaryNoneStreamlined, baseMetrics, visibility))
        val leftFallbackEnabled = primaryNoneStreamlined.copy(streamlinedDualBayEnabled = true)
        assertEquals(
            ActiveVisibleBaySlot.LEFT_SPLIT,
            resolveActiveVisibleBaySlot(leftFallbackEnabled, baseMetrics, visibility)
        )
        assertNull(
            resolveActiveVisibleBaySlot(
                leftFallbackEnabled.copy(leftSplitBayModule = DeckBayModule.NONE),
                baseMetrics,
                visibility
            )
        )

        // One-handed: PRIMARY != NONE else null
        val oneHanded = splitSettings.copy(handMode = DeckHandMode.LEFT_ONE_HANDED)
        assertEquals(ActiveVisibleBaySlot.PRIMARY, resolveActiveVisibleBaySlot(oneHanded, baseMetrics, visibility))
        assertNull(
            resolveActiveVisibleBaySlot(
                oneHanded.copy(primaryBayModule = DeckBayModule.NONE),
                baseMetrics,
                visibility
            )
        )

        // Single-screen overlay hides all bays
        visibility.hideDeck(dualScreenActive = false)
        visibility.showDeck(dualScreenActive = false)
        assertNull(resolveActiveVisibleBaySlot(splitSettings, baseMetrics, visibility))
        visibility.dockSingleScreenDeck()

        // Portrait: requires portraitBoardActive
        val portraitMetrics = baseMetrics.copy(isPortraitLayout = true)
        assertNull(resolveActiveVisibleBaySlot(splitSettings, portraitMetrics, visibility))
        visibility.portraitBoardActive = true
        assertEquals(
            ActiveVisibleBaySlot.PORTRAIT,
            resolveActiveVisibleBaySlot(splitSettings, portraitMetrics, visibility)
        )

        // Dual-screen: requires dualScreenBoardActive && deck visible
        val dualMetrics = baseMetrics.copy(isDualScreenDeckOnly = true)
        assertNull(resolveActiveVisibleBaySlot(splitSettings, dualMetrics, visibility))
        visibility.dualScreenBoardActive = true
        assertEquals(
            ActiveVisibleBaySlot.DUAL_SCREEN,
            resolveActiveVisibleBaySlot(splitSettings, dualMetrics, visibility)
        )
        visibility.dualScreenDeckHidden = true
        assertNull(resolveActiveVisibleBaySlot(splitSettings, dualMetrics, visibility))

        // TERMINAL_ON_PRIMARY: SecondaryDisplayPresentationHost renders the bay on secondary
        // display while primary MainActivity retains gamepad focus
        val secondaryDeckMetrics = baseMetrics.copy(isDualScreenTerminalOnly = true)
        visibility.dualScreenDeckHidden = false
        visibility.dualScreenBoardActive = false
        assertNull(resolveActiveVisibleBaySlot(splitSettings, secondaryDeckMetrics, visibility))
        visibility.dualScreenBoardActive = true
        assertEquals(
            ActiveVisibleBaySlot.DUAL_SCREEN,
            resolveActiveVisibleBaySlot(splitSettings, secondaryDeckMetrics, visibility)
        )
        visibility.dualScreenDeckHidden = true
        assertNull(resolveActiveVisibleBaySlot(splitSettings, secondaryDeckMetrics, visibility))
    }
}
