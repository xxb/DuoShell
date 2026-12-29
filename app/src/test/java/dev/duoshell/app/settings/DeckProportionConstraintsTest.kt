/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.settings

import dev.duoshell.app.ui.components.resolveInterKeyGapDp
import dev.duoshell.app.ui.resolveNextCloseArmedSessionId
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeckProportionConstraintsTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `enforces center minimum 1-third screen width while allowing up to 2-thirds deck stretch`() {
        val screenWidthDp = 1506f // 11.2-inch Lenovo Xiaoxin Pad Pro landscape width in dp
        val splitterTotal = 24f

        val maxSymEach = DeckProportionConstraints.maxSymmetricDeckWidthDp(screenWidthDp, splitterTotal)
        // Expected: (1506 - 502 - 24) / 2 = 490dp per deck (> 270dp old limit!)
        assertEquals(490f, maxSymEach, 0.5f)

        // Symmetric clamp at extreme request (800dp) preserves exact >= 1/3 center width (502dp)
        val (symL, symR) = DeckProportionConstraints.resolveEffectiveWidths(
            leftWidthDp = 800f,
            rightWidthDp = 800f,
            symmetric = true,
            screenWidthDp = screenWidthDp,
            splitterTotalWidthDp = splitterTotal
        )
        val centerSym = screenWidthDp - symL - symR - splitterTotal
        assertTrue(
            "Center width ($centerSym) must be >= 1/3 screen (${screenWidthDp / 3f})",
            centerSym >= screenWidthDp / 3f - 0.5f
        )

        // Asymmetric stretch: if right deck stays 180dp, left deck can expand all the way to ~800dp!
        val maxLeftAsym = DeckProportionConstraints.maxLeftDeckWidthDp(
            screenWidthDp = screenWidthDp,
            currentRightWidthDp = 180f,
            symmetric = false,
            splitterTotalWidthDp = splitterTotal
        )
        assertEquals(800f, maxLeftAsym, 0.5f)

        // Vertical keypad height ceiling on 904dp tall tablet expands well past old 340dp cap while reserving dock + upper aux zone
        val maxKeypadH = DeckProportionConstraints.maxKeypadHeightDp(screenHeightDp = 904f, bottomPaddingDp = 24f)
        assertTrue("Expected maxKeypadH > 620dp on 904dp screen, got $maxKeypadH", maxKeypadH > 620f)
        assertTrue(
            "Expected >= 238dp reserved for 92dp Bottom Dock + 146dp Upper Aux Zone",
            904f - 24f - 12f - maxKeypadH >= 238f - 0.1f
        )

        // Asymmetric shrink scenario: 800/180dp in a 900dp window scales down proportionally and leaves room for slider adjustment
        val (shrunkL, shrunkR) = DeckProportionConstraints.resolveEffectiveWidths(
            leftWidthDp = 800f,
            rightWidthDp = 180f,
            symmetric = false,
            screenWidthDp = 900f,
            splitterTotalWidthDp = splitterTotal
        )
        val maxRightAfterShrink = DeckProportionConstraints.maxRightDeckWidthDp(
            screenWidthDp = 900f,
            currentLeftWidthDp = shrunkL,
            symmetric = false,
            splitterTotalWidthDp = splitterTotal
        )
        assertTrue(
            "Effective right max ($maxRightAfterShrink) must match or exceed effective right ($shrunkR)",
            maxRightAfterShrink >= shrunkR - 0.1f
        )
    }

    @Test
    fun `migrates legacy 4-row and 5-row default keypad heights once while preserving custom user heights`() {
        // Legacy persisted JSON with explicit 232dp 4-row default -> migrates to 336dp 6-row default
        val legacy4Row = json.decodeFromString<AppSettings>("""{"keypadHeightDp":232.0}""")
        val migrated4Row = legacy4Row.migratedToCurrentRowLayout()
        assertEquals(DeckProportionConstraints.DEFAULT_KEYPAD_HEIGHT_DP, migrated4Row.keypadHeightDp, 0.01f)
        assertEquals(AppSettings.CURRENT_DECK_ROW_LAYOUT_VERSION, migrated4Row.deckRowLayoutVersion)

        // Legacy v2 persisted JSON with 284dp 5-row default -> migrates to 336dp 6-row default
        val legacy5Row = json.decodeFromString<AppSettings>("""{"keypadHeightDp":284.0,"deckRowLayoutVersion":2}""")
        val migrated5Row = legacy5Row.migratedToCurrentRowLayout()
        assertEquals(DeckProportionConstraints.DEFAULT_KEYPAD_HEIGHT_DP, migrated5Row.keypadHeightDp, 0.01f)
        assertEquals(AppSettings.CURRENT_DECK_ROW_LAYOUT_VERSION, migrated5Row.deckRowLayoutVersion)

        // Legacy persisted JSON where keypadHeightDp was omitted
        val legacyOmitted = json.decodeFromString<AppSettings>("""{"hapticEnabled":false}""")
        val migratedOmitted = legacyOmitted.migratedToCurrentRowLayout()
        assertEquals(DeckProportionConstraints.DEFAULT_KEYPAD_HEIGHT_DP, migratedOmitted.keypadHeightDp, 0.01f)
        assertEquals(AppSettings.CURRENT_DECK_ROW_LAYOUT_VERSION, migratedOmitted.deckRowLayoutVersion)

        // Custom user height (e.g. 380dp) is preserved across migration
        val legacyCustom = json.decodeFromString<AppSettings>("""{"keypadHeightDp":380.0,"deckRowLayoutVersion":2}""")
        val migratedCustom = legacyCustom.migratedToCurrentRowLayout()
        assertEquals(380f, migratedCustom.keypadHeightDp, 0.01f)

        // Once on v3, even if user manually selects 284dp or 232dp, it is never overwritten again
        val v3Manual = AppSettings(
            keypadHeightDp = 284f,
            deckRowLayoutVersion = AppSettings.CURRENT_DECK_ROW_LAYOUT_VERSION
        ).migratedToCurrentRowLayout()
        assertEquals(284f, v3Manual.keypadHeightDp, 0.01f)
    }

    @Test
    fun `one-handed merged deck constraints preserve at least 1-third center width and cycle hand modes`() {
        assertEquals(DeckHandMode.LEFT_ONE_HANDED, DeckHandMode.SPLIT.nextCycle())
        assertEquals(DeckHandMode.RIGHT_ONE_HANDED, DeckHandMode.LEFT_ONE_HANDED.nextCycle())
        assertEquals(DeckHandMode.SPLIT, DeckHandMode.RIGHT_ONE_HANDED.nextCycle())

        val defaults = AppSettings.freshDefaults()
        assertEquals(DeckHandMode.SPLIT, defaults.handMode)
        assertEquals(DeckProportionConstraints.DEFAULT_ONE_HANDED_DECK_WIDTH_DP, defaults.oneHandedDeckWidthDp, 0.01f)
        assertTrue(defaults.trackpadEnabled)

        val screenWidthDp = 1506f
        val singleSplitterDp = 12f
        val maxOneHand = DeckProportionConstraints.maxOneHandedDeckWidthDp(screenWidthDp, singleSplitterDp)
        // Expected: 1506 - 502 - 12 = 992dp
        assertEquals(992f, maxOneHand, 0.5f)

        val clampedExtreme = DeckProportionConstraints.resolveOneHandedWidth(
            widthDp = 1400f,
            screenWidthDp = screenWidthDp,
            splitterWidthDp = singleSplitterDp
        )
        val centerRemaining = screenWidthDp - clampedExtreme - singleSplitterDp
        assertTrue(
            "Center width ($centerRemaining) must stay >= 1/3 screen (${screenWidthDp / 3f})",
            centerRemaining >= screenWidthDp / 3f - 0.5f
        )

        val clampedMin = DeckProportionConstraints.resolveOneHandedWidth(
            widthDp = 120f,
            screenWidthDp = screenWidthDp,
            splitterWidthDp = singleSplitterDp
        )
        assertEquals(DeckProportionConstraints.MIN_ONE_HANDED_DECK_WIDTH_DP, clampedMin, 0.01f)
    }

    @Test
    fun `bottom dock lift constraints 6dp inter-key gaps and long-press session close arming honor ergonomic bounds`() {
        assertEquals(92f, DeckProportionConstraints.BOTTOM_DOCK_HEIGHT_DP, 0.01f)
        assertEquals(6f, DeckProportionConstraints.MIN_BOTTOM_PADDING_DP, 0.01f)
        assertEquals(112f, DeckProportionConstraints.MAX_BOTTOM_PADDING_DP, 0.01f)
        assertEquals(24f, DeckProportionConstraints.DEFAULT_BOTTOM_PADDING_DP, 0.01f)

        // Default bottom lift elevates the keyboard 92dp (enlarged dock) + 24dp (cushion) = 116dp off bottom edge
        val defaultTotalLift = DeckProportionConstraints.BOTTOM_DOCK_HEIGHT_DP +
            DeckProportionConstraints.DEFAULT_BOTTOM_PADDING_DP
        assertEquals(116f, defaultTotalLift, 0.01f)

        // Clamping & NaN sanitization for bottomPaddingDp
        assertEquals(6f, DeckProportionConstraints.resolveBottomPaddingDp(-10f), 0.01f)
        assertEquals(112f, DeckProportionConstraints.resolveBottomPaddingDp(240f), 0.01f)
        assertEquals(24f, DeckProportionConstraints.resolveBottomPaddingDp(Float.NaN), 0.01f)

        // Max bottomPaddingDp (112dp) still preserves both 92dp Bottom Dock and >= 146dp Upper Aux Zone
        val maxKeypadAtHighLift = DeckProportionConstraints.maxKeypadHeightDp(
            screenHeightDp = 904f,
            bottomPaddingDp = DeckProportionConstraints.MAX_BOTTOM_PADDING_DP
        )
        val remainingVertical = 904f -
            DeckProportionConstraints.MAX_BOTTOM_PADDING_DP -
            DeckProportionConstraints.BOTTOM_DOCK_HEIGHT_DP -
            DeckProportionConstraints.HORIZONTAL_SPLITTER_ALLOWANCE_DP -
            maxKeypadAtHighLift
        assertTrue(
            "Expected >= ${DeckProportionConstraints.MIN_UPPER_AUX_HEIGHT_DP}dp reserved for upper aux, got $remainingVertical",
            remainingVertical >= DeckProportionConstraints.MIN_UPPER_AUX_HEIGHT_DP - 0.1f
        )

        // Migration sanitizes out-of-range persisted bottomPaddingDp
        val outOfRangeSettings = json.decodeFromString<AppSettings>(
            """{"bottomPaddingDp":200.0,"deckRowLayoutVersion":3}"""
        )
            .migratedToCurrentRowLayout()
        assertEquals(112f, outOfRangeSettings.bottomPaddingDp, 0.01f)

        // Compact 360dp landscape / multi-window height clamps effective bottom lift and keypad height
        // so the upper 2x3 / 2x6 auxiliary cluster (>= 112dp) never collapses
        val compactScreenH = 360f
        val effectiveCompactLift = DeckProportionConstraints.resolveEffectiveBottomPaddingDp(
            bottomPaddingDp = 112f,
            screenHeightDp = compactScreenH
        )
        assertEquals(6f, effectiveCompactLift, 0.01f)
        val compactMaxKeypad = DeckProportionConstraints.maxKeypadHeightDp(
            screenHeightDp = compactScreenH,
            bottomPaddingDp = 112f
        )
        val compactAuxRemaining = compactScreenH -
            effectiveCompactLift -
            DeckProportionConstraints.BOTTOM_DOCK_HEIGHT_DP -
            DeckProportionConstraints.HORIZONTAL_SPLITTER_ALLOWANCE_DP -
            compactMaxKeypad
        assertTrue(
            "Expected >= ${DeckProportionConstraints.MIN_COMPACT_AUX_HEIGHT_DP}dp aux space on 360dp window, got $compactAuxRemaining",
            compactAuxRemaining >= DeckProportionConstraints.MIN_COMPACT_AUX_HEIGHT_DP - 0.1f
        )

        // Exact 6.0dp inter-key gap across all visual themes
        for (theme in DeckVisualTheme.entries) {
            assertEquals(6.0f, resolveInterKeyGapDp(theme), 0.01f)
        }

        // Long-press session close badge state transitions: hidden on normal tap & sandbox, toggled on SSH long-press
        assertNull(resolveNextCloseArmedSessionId(null, "ssh-1", isSandbox = false, isLongPress = false))
        assertNull(resolveNextCloseArmedSessionId(null, "sandbox", isSandbox = true, isLongPress = true))
        val armed = resolveNextCloseArmedSessionId(null, "ssh-1", isSandbox = false, isLongPress = true)
        assertEquals("ssh-1", armed)
        // Normal tap on same or different session disarms the close badge
        assertNull(resolveNextCloseArmedSessionId(armed, "ssh-1", isSandbox = false, isLongPress = false))
        assertNull(resolveNextCloseArmedSessionId(armed, "ssh-2", isSandbox = false, isLongPress = false))
        // Long-pressing another SSH tab moves the close badge directly to that tab; long-pressing same tab disarms it
        assertEquals("ssh-2", resolveNextCloseArmedSessionId(armed, "ssh-2", isSandbox = false, isLongPress = true))
        assertNull(resolveNextCloseArmedSessionId(armed, "ssh-1", isSandbox = false, isLongPress = true))
    }

    @Test
    fun `one-handed stretchable opposite-edge side rail preserves 1-third center terminal width under dual splitters`() {
        val defaults = AppSettings.freshDefaults()
        assertTrue(defaults.oneHandedSideRailEnabled)
        assertFalse(defaults.oneHandedSideRailCollapsed)
        assertEquals(DeckProportionConstraints.SIDE_RAIL_EXPANDED_WIDTH_DP, defaults.oneHandedSideRailWidthDp, 0.01f)

        // Legacy JSON with obsolete oneHandedSideRailBottomAction deserializes cleanly to enabled + expanded + 48dp
        val legacy = json.decodeFromString<AppSettings>(
            """{"handMode":"LEFT_ONE_HANDED","oneHandedSideRailBottomAction":"CTRL_C"}"""
        )
        assertTrue(legacy.oneHandedSideRailEnabled)
        assertFalse(legacy.oneHandedSideRailCollapsed)
        assertEquals(DeckHandMode.LEFT_ONE_HANDED, legacy.handMode)
        assertEquals(DeckProportionConstraints.SIDE_RAIL_EXPANDED_WIDTH_DP, legacy.oneHandedSideRailWidthDp, 0.01f)

        // Migration sanitizes out-of-range and non-finite oneHandedSideRailWidthDp values; resetDialogDefaults restores 48dp
        assertEquals(
            DeckProportionConstraints.MIN_SIDE_RAIL_WIDTH_DP,
            defaults.copy(oneHandedSideRailWidthDp = 18f).migratedToCurrentRowLayout().oneHandedSideRailWidthDp,
            0.01f
        )
        assertEquals(
            DeckProportionConstraints.MAX_SIDE_RAIL_WIDTH_DP,
            defaults.copy(oneHandedSideRailWidthDp = 160f).migratedToCurrentRowLayout().oneHandedSideRailWidthDp,
            0.01f
        )
        assertEquals(
            DeckProportionConstraints.SIDE_RAIL_EXPANDED_WIDTH_DP,
            defaults.copy(oneHandedSideRailWidthDp = Float.NaN).migratedToCurrentRowLayout().oneHandedSideRailWidthDp,
            0.01f
        )
        assertEquals(
            DeckProportionConstraints.SIDE_RAIL_EXPANDED_WIDTH_DP,
            defaults.copy(oneHandedSideRailWidthDp = Float.POSITIVE_INFINITY)
                .migratedToCurrentRowLayout()
                .oneHandedSideRailWidthDp,
            0.01f
        )
        assertEquals(
            DeckProportionConstraints.SIDE_RAIL_EXPANDED_WIDTH_DP,
            defaults.copy(oneHandedSideRailWidthDp = 84f).resetDialogDefaults().oneHandedSideRailWidthDp,
            0.01f
        )

        val screenWidthDp = 1506f
        val dualUnlockedSplitterDp = 24f

        val expandedRailDp = DeckProportionConstraints.resolveOneHandedSideRailWidthDp(
            enabled = true,
            collapsed = false,
            screenWidthDp = screenWidthDp,
            splitterWidthDp = dualUnlockedSplitterDp
        )
        assertEquals(48f, expandedRailDp, 0.01f)

        val stretchedRailDp = DeckProportionConstraints.resolveOneHandedSideRailWidthDp(
            enabled = true,
            collapsed = false,
            screenWidthDp = screenWidthDp,
            splitterWidthDp = dualUnlockedSplitterDp,
            desiredWidthDp = 84f
        )
        assertEquals(84f, stretchedRailDp, 0.01f)

        val collapsedRailDp = DeckProportionConstraints.resolveOneHandedSideRailWidthDp(
            enabled = true,
            collapsed = true,
            screenWidthDp = screenWidthDp,
            splitterWidthDp = dualUnlockedSplitterDp,
            desiredWidthDp = 84f
        )
        assertEquals(16f, collapsedRailDp, 0.01f)

        val disabledRailDp = DeckProportionConstraints.resolveOneHandedSideRailWidthDp(
            enabled = false,
            collapsed = false,
            screenWidthDp = screenWidthDp,
            splitterWidthDp = dualUnlockedSplitterDp
        )
        assertEquals(0f, disabledRailDp, 0.01f)

        // Max one-handed deck width accounts for BOTH splitters (24dp) + 48dp Side Rail -> Center >= 1/3 (502dp)
        val maxWithExpandedRail = DeckProportionConstraints.maxOneHandedDeckWidthDp(
            screenWidthDp = screenWidthDp,
            splitterWidthDp = dualUnlockedSplitterDp,
            sideRailWidthDp = expandedRailDp
        )
        assertEquals(932f, maxWithExpandedRail, 0.5f)
        val clampedDeck = DeckProportionConstraints.resolveOneHandedWidth(
            widthDp = 1400f,
            screenWidthDp = screenWidthDp,
            splitterWidthDp = dualUnlockedSplitterDp,
            sideRailWidthDp = expandedRailDp
        )
        val centerTerminalDp = screenWidthDp - clampedDeck - dualUnlockedSplitterDp - expandedRailDp
        assertTrue(
            "Center terminal ($centerTerminalDp) must stay >= 1/3 screen (${screenWidthDp / 3f}) with dual splitters",
            centerTerminalDp >= screenWidthDp / 3f - 0.5f
        )

        // Adjusting rail width respects [44, 96] AND refuses to squeeze an already-wide deck past 1/3 center floor
        assertEquals(
            80f,
            DeckProportionConstraints.adjustOneHandedSideRailWidth(
                currentWidthDp = 48f,
                deltaDp = 60f,
                screenWidthDp = screenWidthDp,
                splitterWidthDp = dualUnlockedSplitterDp,
                currentOneHandedDeckWidthDp = 900f
            ),
            0.01f
        )
        assertEquals(
            44f,
            DeckProportionConstraints.adjustOneHandedSideRailWidth(
                currentWidthDp = 48f,
                deltaDp = -30f,
                screenWidthDp = screenWidthDp,
                splitterWidthDp = dualUnlockedSplitterDp,
                currentOneHandedDeckWidthDp = 356f
            ),
            0.01f
        )

        // Narrow multi-window auto-collapses or hides Side Rail strictly against minCenterWidthDp(screenWidthDp)
        // 1. 450dp locked (2 splitters = 2dp, collapsed = 1dp): 260 + 2 + 44 + 160 = 466 > 450 >= 437 -> collapses to 16dp
        assertFalse(DeckProportionConstraints.canExpandOneHandedSideRail(screenWidthDp = 450f, splitterWidthDp = 2f))
        assertEquals(
            16f,
            DeckProportionConstraints.resolveOneHandedSideRailWidthDp(
                enabled = true,
                collapsed = false,
                screenWidthDp = 450f,
                splitterWidthDp = 2f
            ),
            0.01f
        )
        // 2. 430dp locked (collapsed splitter 1dp): 430 < 437 -> hides (0dp) even if collapsed = true
        for (col in listOf(false, true)) {
            assertEquals(
                0f,
                DeckProportionConstraints.resolveOneHandedSideRailWidthDp(
                    enabled = true,
                    collapsed = col,
                    screenWidthDp = 430f,
                    splitterWidthDp = 2f
                ),
                0.01f
            )
        }
        // 3. Exact dual-splitter expansion thresholds:
        //    - Locked (2dp): 466dp fits 44dp min rail + 160dp center + 260dp deck; 470dp fits 48dp rail
        //    - Unlocked (24dp): 488dp cannot expand (260+24+44+163=491), 492dp expands to 44dp
        assertFalse(DeckProportionConstraints.canExpandOneHandedSideRail(screenWidthDp = 465f, splitterWidthDp = 2f))
        assertTrue(DeckProportionConstraints.canExpandOneHandedSideRail(screenWidthDp = 466f, splitterWidthDp = 2f))
        assertEquals(
            44f,
            DeckProportionConstraints.resolveOneHandedSideRailWidthDp(
                enabled = true,
                collapsed = false,
                screenWidthDp = 466f,
                splitterWidthDp = 2f,
                desiredWidthDp = 88f
            ),
            0.01f
        )
        assertEquals(
            48f,
            DeckProportionConstraints.resolveOneHandedSideRailWidthDp(
                enabled = true,
                collapsed = false,
                screenWidthDp = 470f,
                splitterWidthDp = 2f,
                desiredWidthDp = 48f
            ),
            0.01f
        )
        assertFalse(DeckProportionConstraints.canExpandOneHandedSideRail(screenWidthDp = 488f, splitterWidthDp = 24f))
        assertTrue(DeckProportionConstraints.canExpandOneHandedSideRail(screenWidthDp = 492f, splitterWidthDp = 24f))

        // 4. Exhaustive sweep across 300dp..1600dp: Side Rail NEVER reduces Center Terminal below minCenterWidthDp(w)
        for (unlocked in listOf(false, true)) {
            val singleSplitter = if (unlocked) 12f else 1f
            val expandedSplitter = singleSplitter * 2f
            for (collapsed in listOf(false, true)) {
                for (desiredRail in listOf(44f, 48f, 88f, 96f)) {
                    for (wInt in 300..1600 step 5) {
                        val w = wInt.toFloat()
                        val minCenter = DeckProportionConstraints.minCenterWidthDp(w)
                        val rail = DeckProportionConstraints.resolveOneHandedSideRailWidthDp(
                            enabled = true,
                            collapsed = collapsed,
                            screenWidthDp = w,
                            splitterWidthDp = expandedSplitter,
                            desiredWidthDp = desiredRail
                        )
                        val isExpanded = rail >= DeckProportionConstraints.MIN_SIDE_RAIL_WIDTH_DP
                        val actualSplitter = DeckProportionConstraints.oneHandedSplitterTotalDp(
                            layoutUnlocked = unlocked,
                            sideRailExpanded = isExpanded
                        )
                        val deck = DeckProportionConstraints.resolveOneHandedWidth(
                            widthDp = DeckProportionConstraints.DEFAULT_ONE_HANDED_DECK_WIDTH_DP,
                            screenWidthDp = w,
                            splitterWidthDp = actualSplitter,
                            sideRailWidthDp = rail
                        )
                        val baselineFitsMinCenter =
                            w >= DeckProportionConstraints.MIN_ONE_HANDED_DECK_WIDTH_DP + singleSplitter + minCenter
                        if (baselineFitsMinCenter) {
                            val center = w - deck - actualSplitter - rail
                            assertTrue(
                                "Window ${w}dp (unlocked=$unlocked, collapsed=$collapsed, desired=$desiredRail, rail=$rail) left center=${center}dp < minCenter=${minCenter}dp",
                                center >= minCenter - 0.05f
                            )
                        } else {
                            assertEquals(
                                "Rail must hide when window ${w}dp cannot even fit baseline minCenter",
                                0f,
                                rail,
                                0.01f
                            )
                        }
                    }
                }
            }
        }
    }

    @Test
    fun `resolveDualScreenRowWeights maps presets 1 to 5 monotonically with equal weights at 3`() {
        val equal = DeckProportionConstraints.resolveDualScreenRowWeights(3)
        assertEquals(1.0f, equal.auxRowWeight, 0.001f)
        assertEquals(1.0f, equal.mainRowWeight, 0.001f)
        assertEquals(1.0f, equal.spaceRowWeight, 0.001f)

        val compact = DeckProportionConstraints.resolveDualScreenRowWeights(0)
        assertEquals(DeckProportionConstraints.resolveDualScreenRowWeights(1), compact)

        val xl = DeckProportionConstraints.resolveDualScreenRowWeights(9)
        assertEquals(DeckProportionConstraints.resolveDualScreenRowWeights(5), xl)
        assertTrue(compact.auxRowWeight < equal.auxRowWeight)
        assertTrue(equal.auxRowWeight < xl.auxRowWeight)
        assertTrue(compact.spaceRowWeight < equal.spaceRowWeight)
    }
}
