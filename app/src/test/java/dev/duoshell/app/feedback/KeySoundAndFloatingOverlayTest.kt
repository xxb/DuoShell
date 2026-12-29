/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.feedback

import androidx.compose.ui.unit.IntRect
import dev.duoime.core.model.ChineseVariant
import dev.duoime.engine.lite.LiteCandidate
import dev.duoime.engine.lite.LiteEngineSnapshot
import dev.duoshell.app.deck.DeckLayoutConfig
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.ui.components.CandidatePageGrid
import dev.duoshell.app.ui.components.FloatingCandidatePlacement
import dev.duoshell.app.ui.components.resolveCandidateCellLayoutSpec
import dev.duoshell.terminal.TerminalCursorAnchor
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeySoundAndFloatingOverlayTest {

    @Test
    fun `synthesizes valid 44-1kHz 16-bit mono RIFF WAVE buffers with distinct non-clipping mechanical profiles`() {
        val peaks = mutableMapOf<KeyFeedbackProfile, Int>()
        val sizes = mutableMapOf<KeyFeedbackProfile, Int>()

        for (profile in KeyFeedbackProfile.entries) {
            val wav = KeySoundSynthesizer.generateWavBytes(profile)
            assertTrue("WAV must be larger than 44-byte RIFF header", wav.size > 200)

            val buf = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
            val riff = ByteArray(4).also { buf.get(it) }.toString(Charsets.US_ASCII)
            val chunkSize = buf.int
            val wave = ByteArray(4).also { buf.get(it) }.toString(Charsets.US_ASCII)
            val fmt = ByteArray(4).also { buf.get(it) }.toString(Charsets.US_ASCII)
            val fmtLen = buf.int
            val audioFormat = buf.short.toInt()
            val channels = buf.short.toInt()
            val sampleRate = buf.int
            val byteRate = buf.int
            val blockAlign = buf.short.toInt()
            val bitsPerSample = buf.short.toInt()
            val dataTag = ByteArray(4).also { buf.get(it) }.toString(Charsets.US_ASCII)
            val dataSize = buf.int

            assertEquals("RIFF", riff)
            assertEquals(wav.size - 8, chunkSize)
            assertEquals("WAVE", wave)
            assertEquals("fmt ", fmt)
            assertEquals(16, fmtLen)
            assertEquals(1, audioFormat)
            assertEquals(1, channels)
            assertEquals(KeySoundSynthesizer.SAMPLE_RATE_HZ, sampleRate)
            assertEquals(KeySoundSynthesizer.SAMPLE_RATE_HZ * 2, byteRate)
            assertEquals(2, blockAlign)
            assertEquals(16, bitsPerSample)
            assertEquals("data", dataTag)
            assertEquals(wav.size - 44, dataSize)

            var peak = 0
            val sampleCount = dataSize / 2
            repeat(sampleCount) {
                val s = abs(buf.short.toInt())
                if (s > peak) peak = s
            }
            assertTrue("Expected audible non-zero peak for $profile, got $peak", peak > 4000)
            assertTrue("Expected headroom without digital clipping for $profile, got $peak", peak < Short.MAX_VALUE)
            peaks[profile] = peak
            sizes[profile] = sampleCount
        }

        // Stabilized keys (Space/Enter/Backspace) have longer low-end thock decay than Modifier micro-ticks
        assertTrue(sizes.getValue(KeyFeedbackProfile.STABILIZED) > sizes.getValue(KeyFeedbackProfile.ALPHA))
        assertTrue(sizes.getValue(KeyFeedbackProfile.ALPHA) > sizes.getValue(KeyFeedbackProfile.MODIFIER))
        assertNotEquals(peaks[KeyFeedbackProfile.ALPHA], peaks[KeyFeedbackProfile.MODIFIER])

        assertEquals(KeyFeedbackProfile.STABILIZED, KeySoundSynthesizer.classifyKey(KeySpec("⌫", action = "BACKSPACE")))
        assertEquals(KeyFeedbackProfile.STABILIZED, KeySoundSynthesizer.classifyKey(KeySpec("SPACE", action = "SPACE")))
        assertEquals(
            KeyFeedbackProfile.STABILIZED,
            KeySoundSynthesizer.classifyKey(KeySpec("NL", action = "SOFT_NEWLINE"))
        )
        assertEquals(
            KeyFeedbackProfile.MODIFIER,
            KeySoundSynthesizer.classifyKey(KeySpec("Shift", action = "MOD_SHIFT"))
        )
        assertEquals(KeyFeedbackProfile.ALPHA, KeySoundSynthesizer.classifyKey(KeySpec("Q", action = "CHAR:q")))
    }

    @Test
    fun `floating candidate overlay clamps within container bounds and round-trips normalized drag coordinates`() {
        val containerW = 2400
        val containerH = 1500
        val pillW = 600
        val pillH = 120
        val margin = 20

        // Center-horizontal, 80% vertical default
        val defaultPos = FloatingCandidatePlacement.resolveOffsetPx(
            normX = 0.50f,
            normY = 0.80f,
            containerWidthPx = containerW,
            containerHeightPx = containerH,
            pillWidthPx = pillW,
            pillHeightPx = pillH,
            marginPx = margin
        )
        assertEquals(900, defaultPos.x) // (2400 - 600) / 2 = 900 -> exact horizontal center!
        assertTrue(defaultPos.y in margin..(containerH - pillH - margin))

        // Round-trip back to normalized coordinates
        val (nx, ny) = FloatingCandidatePlacement.normalizeOffset(
            xPx = defaultPos.x.toFloat(),
            yPx = defaultPos.y.toFloat(),
            containerWidthPx = containerW,
            containerHeightPx = containerH,
            pillWidthPx = pillW,
            pillHeightPx = pillH,
            marginPx = margin
        )
        assertEquals(0.50f, nx, 0.002f)
        assertEquals(0.80f, ny, 0.002f)

        // Out-of-bounds drag coordinates clamp strictly inside [margin, container - pill - margin]
        val clampedHigh = FloatingCandidatePlacement.resolveOffsetPx(
            normX = 5.0f,
            normY = -2.0f,
            containerWidthPx = containerW,
            containerHeightPx = containerH,
            pillWidthPx = pillW,
            pillHeightPx = pillH,
            marginPx = margin
        )
        assertEquals(containerW - pillW - margin, clampedHigh.x)
        assertEquals(margin, clampedHigh.y)
    }

    @Test
    fun `1-row and 4-row candidate grids enforce fixed 5 columns and keep 1-to-5 badges synchronized`() {
        val candidates = (1..24).map { i ->
            val word = if (i == 11) "请帮我修复代码" else "字$i"
            LiteCandidate(
                text = word,
                simplifiedText = word,
                consumedRawLength = 3,
                matchedSyllables = 1,
                score = (1000 - i).toLong(),
                isFullSentence = true
            )
        }

        // Default 1-row mode: fixed 5 equal-weight slots per row with badges 1..5
        val snapRow0 = LiteEngineSnapshot(
            rawBuffer = "shi",
            formattedPreEdit = "shi",
            candidates = candidates,
            candidatePage = 0,
            windowRows = 1,
            pageSize = 5
        )
        val row0Slots = CandidatePageGrid.buildSingleRowSlots(snapRow0)
        assertEquals(listOf("1", "2", "3", "4", "5"), row0Slots.map { it.badge })
        assertEquals(listOf(0, 1, 2, 3, 4), row0Slots.map { it.globalIndex })
        assertTrue(row0Slots.all { it.widthWeight == 1f })
        assertTrue(row0Slots[0].isPagePrimary)

        // Highlight moving to index 6 shows row 1 (indices 5..9) with badges 1..5 and highlights col 1
        val snapRow1 = snapRow0.copy(candidatePage = 1, highlightedIndex = 6)
        val row1Slots = CandidatePageGrid.buildSingleRowSlots(snapRow1)
        assertEquals(listOf("1", "2", "3", "4", "5"), row1Slots.map { it.badge })
        assertEquals(listOf(5, 6, 7, 8, 9), row1Slots.map { it.globalIndex })
        assertTrue(row1Slots[1].isPagePrimary)
        assertTrue(row1Slots.none { it !== row1Slots[1] && it.isPagePrimary })

        // Expanded 4-row mode (20 slots): badges 1..5 appear ONLY on the active highlighted row, widthWeight stays fixed 1f
        val snapExpanded = snapRow0.copy(highlightedIndex = 12, windowRows = 4, pageSize = 20)
        val fourRows = CandidatePageGrid.buildExpandedFourRowSlots(snapExpanded)
        assertEquals(4, fourRows.size)
        assertTrue(fourRows.flatten().all { it.widthWeight == 1f })
        assertEquals(listOf("", "", "", "", ""), fourRows[0].map { it.badge })
        assertEquals(listOf("", "", "", "", ""), fourRows[1].map { it.badge })
        assertEquals(listOf("1", "2", "3", "4", "5"), fourRows[2].map { it.badge })
        assertEquals(listOf("", "", "", "", ""), fourRows[3].map { it.badge })
        assertTrue(fourRows[2][2].isPagePrimary)
        assertEquals(listOf(10, 11, 12, 13, 14), fourRows[2].map { it.globalIndex })

        // Expanded Page 1 (indices 20..23): remaining 4 candidates + trailing empty aligned slots
        val snapExpandedPage1 = snapRow0.copy(candidatePage = 1, highlightedIndex = 20, windowRows = 4, pageSize = 20)
        val page1Rows = CandidatePageGrid.buildExpandedFourRowSlots(snapExpandedPage1)
        assertEquals(listOf(20, 21, 22, 23, null), page1Rows[0].map { it.globalIndex })
        assertTrue(page1Rows[1].all { it.candidate == null && it.globalIndex == null })
        assertNull(page1Rows[0][4].candidate)

        // Compact selector mirrors active single row (badges 1..5)
        assertEquals(
            listOf("1", "2", "3", "4", "5"),
            CandidatePageGrid.selectCompactVisibleRow(snapRow0).map { it.badge }
        )
        assertEquals(
            listOf(5, 6, 7, 8, 9),
            CandidatePageGrid.selectCompactVisibleRow(snapRow1).map { it.globalIndex }
        )

        // Symmetric lightweight floating bubble selects up to 3 synchronized candidates from active row
        assertEquals(
            listOf("1", "2", "3"),
            CandidatePageGrid.selectBubbleSlots(snapRow0).map { it.badge }
        )
        assertTrue(CandidatePageGrid.selectBubbleSlots(snapRow0)[0].isPagePrimary)
        assertEquals(
            listOf("1", "2", "3"),
            CandidatePageGrid.selectBubbleSlots(snapRow0.copy(highlightedIndex = 2)).map { it.badge }
        )
        assertEquals(
            listOf("2", "3", "4"),
            CandidatePageGrid.selectBubbleSlots(snapRow0.copy(highlightedIndex = 3)).map { it.badge }
        )
        assertEquals(
            listOf("3", "4", "5"),
            CandidatePageGrid.selectBubbleSlots(snapRow0.copy(highlightedIndex = 4)).map { it.badge }
        )
        // Row 1 (indices 5..9) keeps active badges [1, 2, 3] for indices 5..7
        assertEquals(
            listOf(5, 6, 7),
            CandidatePageGrid.selectBubbleSlots(snapRow1).map { it.globalIndex }
        )
        // Compact 2-slot cloud bubble (CLOUD_BUBBLE_MAX_SLOTS = 2) keeps footprint minimal while sliding smoothly
        assertEquals(2, CandidatePageGrid.CLOUD_BUBBLE_MAX_SLOTS)
        assertEquals(
            listOf("1", "2"),
            CandidatePageGrid.selectBubbleSlots(
                snapRow0,
                maxCount = CandidatePageGrid.CLOUD_BUBBLE_MAX_SLOTS
            ).map { it.badge }
        )
        assertEquals(
            listOf("2", "3"),
            CandidatePageGrid.selectBubbleSlots(
                snapRow0.copy(highlightedIndex = 2),
                maxCount = CandidatePageGrid.CLOUD_BUBBLE_MAX_SLOTS
            ).map { it.badge }
        )
        assertEquals(
            listOf("4", "5"),
            CandidatePageGrid.selectBubbleSlots(
                snapRow0.copy(highlightedIndex = 4),
                maxCount = CandidatePageGrid.CLOUD_BUBBLE_MAX_SLOTS
            ).map { it.badge }
        )
        // Tail Pinyin compaction preserves active trailing syllables when long sentences are typed
        assertEquals("ni'hao", CandidatePageGrid.compactTailPreEdit("ni'hao", maxChars = 9))
        assertEquals("…wo'xiu'fu", CandidatePageGrid.compactTailPreEdit("qing'bang'wo'xiu'fu", maxChars = 10))

        // T9 multi-syllable filter chips enforce enlarged touch ergonomics (38dp height, >=48dp width, 15sp bold, 14dp pad, 8dp gap)
        assertEquals(38f, CandidatePageGrid.T9_SYLLABLE_CHIP_HEIGHT_DP, 0.001f)
        assertEquals(48f, CandidatePageGrid.T9_SYLLABLE_CHIP_MIN_WIDTH_DP, 0.001f)
        assertEquals(15f, CandidatePageGrid.T9_SYLLABLE_CHIP_FONT_SP, 0.001f)
        assertEquals(14f, CandidatePageGrid.T9_SYLLABLE_CHIP_HORIZ_PADDING_DP, 0.001f)
        assertEquals(8f, CandidatePageGrid.T9_SYLLABLE_CHIP_SPACING_DP, 0.001f)
    }

    @Test
    fun `cursor-anchored floating candidate bar snaps below cursor and flips above near bottom without covering cursor line`() {
        val containerW = 2400
        val containerH = 1500
        val paneLeft = 360
        val paneTop = 0
        val paneWidth = 1680
        val pillW = 760
        val pillH = 150
        val margin = 16
        val gap = 10

        // 1. Cursor in upper/middle terminal rows -> snaps right below cursorBottomPx + gap
        val posUpper = FloatingCandidatePlacement.resolveCursorAnchoredOffsetPx(
            paneLeftPx = paneLeft,
            paneTopPx = paneTop,
            paneWidthPx = paneWidth,
            cursorLeftPx = 120f,
            cursorTopPx = 300f,
            cursorBottomPx = 332f,
            containerWidthPx = containerW,
            containerHeightPx = containerH,
            pillWidthPx = pillW,
            pillHeightPx = pillH,
            marginPx = margin,
            verticalGapPx = gap
        )
        assertEquals(paneLeft + 120, posUpper.x)
        assertEquals(332 + gap, posUpper.y)

        // 2. Cursor on bottom shell prompt row -> flips cleanly ABOVE cursorTopPx - gap - pillH so prompt is never covered!
        val posBottom = FloatingCandidatePlacement.resolveCursorAnchoredOffsetPx(
            paneLeftPx = paneLeft,
            paneTopPx = paneTop,
            paneWidthPx = paneWidth,
            cursorLeftPx = 1500f,
            cursorTopPx = 1430f,
            cursorBottomPx = 1464f,
            containerWidthPx = containerW,
            containerHeightPx = containerH,
            pillWidthPx = pillW,
            pillHeightPx = pillH,
            marginPx = margin,
            verticalGapPx = gap
        )
        // Clamped horizontally inside CenterTerminalPane right edge: paneLeft + paneWidth - pillW - margin
        assertEquals(paneLeft + paneWidth - pillW - margin, posBottom.x)
        assertEquals(1430 - gap - pillH, posBottom.y)
        assertTrue("Pill bottom must stay strictly above cursorTopPx", posBottom.y + pillH <= 1430)

        // 3. Manual drag pins cursor-follow whenever cursorFollowEnabled is true (even when cursor anchor is hidden/scrolled)
        assertTrue(FloatingCandidatePlacement.shouldPinOnManualDrag(cursorFollowEnabled = true))
        assertFalse(FloatingCandidatePlacement.shouldPinOnManualDrag(cursorFollowEnabled = false))

        // 3b. Dynamic T9SyllableFilterRow expansion (+44dp = 132px) near bottom cursor row or pinned bottom edge
        // lifts displayOffset synchronously in the same layout frame without covering cursorTopPx or overflowing maxY
        val bottomCursorAnchor = TerminalCursorAnchor(
            cursorLeftPx = 420f,
            cursorTopPx = 1100f,
            cursorBottomPx = 1132f,
            viewportWidthPx = paneWidth,
            viewportHeightPx = 1200,
            cursorCol = 10,
            cursorRow = 34,
            cols = 120,
            rows = 36,
            cursorVisible = true,
            scrolledUp = false
        )
        val withoutSyllableFilterH = 432 // 144dp @ 3x
        val withSyllableFilterH = 564 // (144 + 38 + 6)dp @ 3x
        val liveCursorBefore = FloatingCandidatePlacement.resolveDisplayOffsetPx(
            isDragging = false,
            dragX = 0f,
            dragY = 0f,
            activeCursorAnchor = bottomCursorAnchor,
            paneLeftPx = paneLeft,
            paneTopPx = paneTop,
            paneWidthPx = paneWidth,
            savedNormX = 0.5f,
            savedNormY = 1.0f,
            containerWidthPx = containerW,
            containerHeightPx = 1200,
            pillWidthPx = pillW,
            pillHeightPx = withoutSyllableFilterH,
            marginPx = margin,
            verticalGapPx = gap
        )
        val liveCursorExpanded = FloatingCandidatePlacement.resolveDisplayOffsetPx(
            isDragging = false,
            dragX = 0f,
            dragY = 0f,
            activeCursorAnchor = bottomCursorAnchor,
            paneLeftPx = paneLeft,
            paneTopPx = paneTop,
            paneWidthPx = paneWidth,
            savedNormX = 0.5f,
            savedNormY = 1.0f,
            containerWidthPx = containerW,
            containerHeightPx = 1200,
            pillWidthPx = pillW,
            pillHeightPx = withSyllableFilterH,
            marginPx = margin,
            verticalGapPx = gap
        )
        assertEquals(1100 - gap - withoutSyllableFilterH, liveCursorBefore.y)
        assertEquals(1100 - gap - withSyllableFilterH, liveCursorExpanded.y)
        assertTrue(
            "Expanded T9 syllable bar must lift immediately above cursorTopPx without 1-frame overlap",
            liveCursorExpanded.y + withSyllableFilterH <= 1100
        )

        val livePinnedBottomExpanded = FloatingCandidatePlacement.resolveDisplayOffsetPx(
            isDragging = false,
            dragX = 0f,
            dragY = 0f,
            activeCursorAnchor = null,
            paneLeftPx = paneLeft,
            paneTopPx = paneTop,
            paneWidthPx = paneWidth,
            savedNormX = 0.5f,
            savedNormY = 1.0f,
            containerWidthPx = containerW,
            containerHeightPx = 1200,
            pillWidthPx = pillW,
            pillHeightPx = withSyllableFilterH,
            marginPx = margin,
            verticalGapPx = gap
        )
        assertEquals(1200 - withSyllableFilterH - margin, livePinnedBottomExpanded.y)

        // Enlarged >=48dp syllable chips keep locked off-right chip visible inside horizontal scroll viewport
        assertEquals(
            260,
            FloatingCandidatePlacement.resolveEnsureVisibleScrollPx(
                currentScrollPx = 120,
                viewportWidthPx = 300,
                itemLeftPx = 340,
                itemRightPx = 560
            )
        )

        // 4. Finger-following cloud speech bubble: centers above key, tilts tail at screen edges, and flips near top edge
        val centerCloud = FloatingCandidatePlacement.resolveFingerCloudPlacement(
            anchorXPx = 600f,
            keyTopYPx = 900f,
            keyBottomYPx = 980f,
            containerWidthPx = 2400,
            containerHeightPx = 1500,
            bubbleWidthPx = 300,
            bubbleHeightPx = 120,
            marginPx = 12,
            verticalGapPx = 8,
            tailEdgeInsetPx = 24f,
            tailBaseInsetPx = 40f
        )
        assertEquals(450, centerCloud.leftPx)
        assertEquals(900 - 8 - 120, centerCloud.topPx)
        assertFalse(centerCloud.tailPointsUp)
        assertEquals(150f, centerCloud.tailTipLocalXPx, 0.01f)
        assertEquals(150f, centerCloud.tailBaseCenterLocalXPx, 0.01f)

        // Left-edge key (`Q` at x = 28px): cloud clamps at left margin while tail tip slides left and base leans inward
        val leftEdgeCloud = FloatingCandidatePlacement.resolveFingerCloudPlacement(
            anchorXPx = 28f,
            keyTopYPx = 900f,
            keyBottomYPx = 980f,
            containerWidthPx = 2400,
            containerHeightPx = 1500,
            bubbleWidthPx = 300,
            bubbleHeightPx = 120,
            marginPx = 12,
            verticalGapPx = 8,
            tailEdgeInsetPx = 24f,
            tailBaseInsetPx = 40f
        )
        assertEquals(12, leftEdgeCloud.leftPx)
        assertEquals(24f, leftEdgeCloud.tailTipLocalXPx, 0.01f)
        assertTrue(
            "Comic tail base leans inward toward cloud center when clamped at left edge",
            leftEdgeCloud.tailBaseCenterLocalXPx > leftEdgeCloud.tailTipLocalXPx
        )

        // Right-edge key (`Backspace` at x = 2376px): cloud clamps at right margin while tail reaches right
        val rightEdgeCloud = FloatingCandidatePlacement.resolveFingerCloudPlacement(
            anchorXPx = 2376f,
            keyTopYPx = 900f,
            keyBottomYPx = 980f,
            containerWidthPx = 2400,
            containerHeightPx = 1500,
            bubbleWidthPx = 300,
            bubbleHeightPx = 120,
            marginPx = 12,
            verticalGapPx = 8,
            tailEdgeInsetPx = 24f,
            tailBaseInsetPx = 40f
        )
        assertEquals(2400 - 300 - 12, rightEdgeCloud.leftPx)
        assertEquals(276f, rightEdgeCloud.tailTipLocalXPx, 0.01f)
        assertTrue(
            "Comic tail base leans inward toward cloud center when clamped at right edge",
            rightEdgeCloud.tailBaseCenterLocalXPx < rightEdgeCloud.tailTipLocalXPx
        )

        // Top-edge key (`ESC` near y = 40px): flips cleanly below key with upward-pointing tail
        val topFlipCloud = FloatingCandidatePlacement.resolveFingerCloudPlacement(
            anchorXPx = 320f,
            keyTopYPx = 40f,
            keyBottomYPx = 120f,
            containerWidthPx = 2400,
            containerHeightPx = 1500,
            bubbleWidthPx = 300,
            bubbleHeightPx = 120,
            marginPx = 12,
            verticalGapPx = 116,
            tailEdgeInsetPx = 24f,
            tailBaseInsetPx = 40f
        )
        assertTrue(topFlipCloud.tailPointsUp)
        assertEquals(120 + 116, topFlipCloud.topPx)

        // Idle auto-hide predicate: hides after DEFAULT_CLOUD_AUTO_HIDE_MS idle unless actively touching the cloud
        assertFalse(
            FloatingCandidatePlacement.shouldAutoHideCloud(
                hasPreEdit = true,
                isInteractingWithCloud = false,
                idleElapsedMs = FloatingCandidatePlacement.DEFAULT_CLOUD_AUTO_HIDE_MS - 1L
            )
        )
        assertTrue(
            FloatingCandidatePlacement.shouldAutoHideCloud(
                hasPreEdit = true,
                isInteractingWithCloud = false,
                idleElapsedMs = FloatingCandidatePlacement.DEFAULT_CLOUD_AUTO_HIDE_MS
            )
        )
        assertFalse(
            "Cloud must never auto-hide while finger is touching or scrolling candidates inside it",
            FloatingCandidatePlacement.shouldAutoHideCloud(
                hasPreEdit = true,
                isInteractingWithCloud = true,
                idleElapsedMs = 9000L
            )
        )
        // Toggling Simplified/Traditional or candidate list without keystrike produces a distinct activity key
        val simpSnap = LiteEngineSnapshot(
            rawBuffer = "han",
            formattedPreEdit = "han",
            variant = ChineseVariant.SIMPLIFIED
        )
        val tradSnap = simpSnap.copy(variant = ChineseVariant.TRADITIONAL)
        assertNotEquals(
            FloatingCandidatePlacement.buildCloudActivityKey(simpSnap, strikeSeq = 5L, cloudInteractionSeq = 0L),
            FloatingCandidatePlacement.buildCloudActivityKey(tradSnap, strikeSeq = 5L, cloudInteractionSeq = 0L)
        )

        // 5. Horizontal ensure-visible scroll brings highlighted 2nd/3rd phrase candidate into view
        assertEquals(
            0,
            FloatingCandidatePlacement.resolveEnsureVisibleScrollPx(
                currentScrollPx = 0,
                viewportWidthPx = 180,
                itemLeftPx = 60,
                itemRightPx = 150
            )
        )
        assertEquals(
            90,
            FloatingCandidatePlacement.resolveEnsureVisibleScrollPx(
                currentScrollPx = 0,
                viewportWidthPx = 180,
                itemLeftPx = 190,
                itemRightPx = 270
            )
        )
        assertEquals(
            20,
            FloatingCandidatePlacement.resolveEnsureVisibleScrollPx(
                currentScrollPx = 90,
                viewportWidthPx = 180,
                itemLeftPx = 20,
                itemRightPx = 110
            )
        )
    }

    @Test
    fun `finger-emergence cloud sprouts at struck key and floats into non-blocking terminal inner margin`() {
        // Landscape split layout: Left Deck [0..720), Center Terminal [720..1680], Right Deck (1680..2400]
        val containerW = 2400
        val containerH = 1080
        val termLeft = 720
        val termWidth = 960
        val termRight = termLeft + termWidth
        val keypadTopY = 340
        val bottomClearance = 110
        val bubbleW = 360
        val bubbleH = 190
        val margin = 16
        val dockGap = 28
        val dockLift = 48
        val arcPeak = 32
        val sproutOverlap = 20

        // Side fraction maps Left Deck -> 0f (left terminal inner margin), Right Deck -> 1f (right terminal inner margin)
        assertEquals(0f, FloatingCandidatePlacement.resolveTargetDockSideFraction(240f, termLeft, termWidth), 0.001f)
        assertEquals(1f, FloatingCandidatePlacement.resolveTargetDockSideFraction(2050f, termLeft, termWidth), 0.001f)
        // Also handles RIGHT_ONE_HANDED (terminal at [0..1000], deck at [1000..2400]) cleanly
        assertEquals(1f, FloatingCandidatePlacement.resolveTargetDockSideFraction(1500f, 0, 1000), 0.001f)

        // A. Left Deck strike (`D` at x = 260, y = 620..710):
        // At p = 0f, sprouts directly over the struck finger so user sees candidate immediately (overlapsKeypad = true)
        val leftSpawn = FloatingCandidatePlacement.resolveEmergenceDockPlacement(
            originAnchorXPx = 260f,
            originKeyTopYPx = 620f,
            originKeyBottomYPx = 710f,
            currentAnchorXPx = 260f,
            currentKeyTopYPx = 620f,
            currentKeyBottomYPx = 710f,
            dockSideFraction = 0f,
            emergeProgress = 0f,
            terminalPaneLeftPx = termLeft,
            terminalPaneWidthPx = termWidth,
            keypadTopYPx = keypadTopY,
            bottomClearancePx = bottomClearance,
            containerWidthPx = containerW,
            containerHeightPx = containerH,
            bubbleWidthPx = bubbleW,
            bubbleHeightPx = bubbleH,
            marginPx = margin,
            dockGapPx = dockGap,
            dockLiftPx = dockLift,
            arcPeakPx = arcPeak,
            sproutOverlapPx = sproutOverlap,
            tailEdgeInsetPx = 32f,
            tailBaseInsetPx = 64f
        )
        assertEquals(260 - bubbleW / 2, leftSpawn.leftPx)
        assertEquals(620 - bubbleH + sproutOverlap, leftSpawn.topPx)
        assertTrue(
            "While sprouting over keypad, touch overlap flag must protect underlying keys",
            leftSpawn.overlapsKeypad
        )

        // At p = 0.45f, buoyant upward-inward float is partway toward terminal and lifted higher along the arc
        val leftMidFlight = FloatingCandidatePlacement.resolveEmergenceDockPlacement(
            originAnchorXPx = 260f,
            originKeyTopYPx = 620f,
            originKeyBottomYPx = 710f,
            currentAnchorXPx = 260f,
            currentKeyTopYPx = 620f,
            currentKeyBottomYPx = 710f,
            dockSideFraction = 0f,
            emergeProgress = 0.45f,
            terminalPaneLeftPx = termLeft,
            terminalPaneWidthPx = termWidth,
            keypadTopYPx = keypadTopY,
            bottomClearancePx = bottomClearance,
            containerWidthPx = containerW,
            containerHeightPx = containerH,
            bubbleWidthPx = bubbleW,
            bubbleHeightPx = bubbleH,
            marginPx = margin,
            dockGapPx = dockGap,
            dockLiftPx = dockLift,
            arcPeakPx = arcPeak,
            sproutOverlapPx = sproutOverlap,
            tailEdgeInsetPx = 32f,
            tailBaseInsetPx = 64f
        )
        assertTrue(leftMidFlight.leftPx > leftSpawn.leftPx)
        assertTrue("Buoyant float lifts bubble upward away from thumb pad", leftMidFlight.topPx < leftSpawn.topPx)

        // At p = 1f, parks cleanly inside Center Terminal left inner margin — 0% overlap with Left or Right Deck!
        val leftDocked = FloatingCandidatePlacement.resolveEmergenceDockPlacement(
            originAnchorXPx = 260f,
            originKeyTopYPx = 620f,
            originKeyBottomYPx = 710f,
            currentAnchorXPx = 260f,
            currentKeyTopYPx = 620f,
            currentKeyBottomYPx = 710f,
            dockSideFraction = 0f,
            emergeProgress = 1f,
            terminalPaneLeftPx = termLeft,
            terminalPaneWidthPx = termWidth,
            keypadTopYPx = keypadTopY,
            bottomClearancePx = bottomClearance,
            containerWidthPx = containerW,
            containerHeightPx = containerH,
            bubbleWidthPx = bubbleW,
            bubbleHeightPx = bubbleH,
            marginPx = margin,
            dockGapPx = dockGap,
            dockLiftPx = dockLift,
            arcPeakPx = arcPeak,
            sproutOverlapPx = sproutOverlap,
            tailEdgeInsetPx = 32f,
            tailBaseInsetPx = 64f
        )
        assertEquals(termLeft + dockGap, leftDocked.leftPx)
        assertTrue(leftDocked.leftPx >= termLeft)
        assertTrue(leftDocked.leftPx + bubbleW <= termRight)
        assertFalse("Docked inside terminal margin must never overlap keypad", leftDocked.overlapsKeypad)
        assertEquals(32f, leftDocked.tailTipLocalXPx, 0.01f)
        assertTrue(
            "Speech tail angles leftward back toward Left Deck",
            leftDocked.tailBaseCenterLocalXPx > leftDocked.tailTipLocalXPx
        )

        // B. Right Deck strike (`K` at x = 2040): parks inside Center Terminal right inner margin with right-angled tail
        val rightDocked = FloatingCandidatePlacement.resolveEmergenceDockPlacement(
            originAnchorXPx = 2040f,
            originKeyTopYPx = 620f,
            originKeyBottomYPx = 710f,
            currentAnchorXPx = 2040f,
            currentKeyTopYPx = 620f,
            currentKeyBottomYPx = 710f,
            dockSideFraction = 1f,
            emergeProgress = 1f,
            terminalPaneLeftPx = termLeft,
            terminalPaneWidthPx = termWidth,
            keypadTopYPx = keypadTopY,
            bottomClearancePx = bottomClearance,
            containerWidthPx = containerW,
            containerHeightPx = containerH,
            bubbleWidthPx = bubbleW,
            bubbleHeightPx = bubbleH,
            marginPx = margin,
            dockGapPx = dockGap,
            dockLiftPx = dockLift,
            arcPeakPx = arcPeak,
            sproutOverlapPx = sproutOverlap,
            tailEdgeInsetPx = 32f,
            tailBaseInsetPx = 64f
        )
        assertEquals(termRight - dockGap - bubbleW, rightDocked.leftPx)
        assertFalse(rightDocked.overlapsKeypad)
        assertEquals(bubbleW - 32f, rightDocked.tailTipLocalXPx, 0.01f)
        assertTrue(
            "Speech tail angles rightward back toward Right Deck",
            rightDocked.tailBaseCenterLocalXPx < rightDocked.tailTipLocalXPx
        )

        // C. Top-row key (`1` near top of keypad, y = 345): stays inside terminal margin without flipping onto Q/A/Z keys
        val topRowDocked = FloatingCandidatePlacement.resolveEmergenceDockPlacement(
            originAnchorXPx = 120f,
            originKeyTopYPx = 120f,
            originKeyBottomYPx = 200f,
            currentAnchorXPx = 120f,
            currentKeyTopYPx = 120f,
            currentKeyBottomYPx = 200f,
            dockSideFraction = 0f,
            emergeProgress = 1f,
            terminalPaneLeftPx = termLeft,
            terminalPaneWidthPx = termWidth,
            keypadTopYPx = keypadTopY,
            bottomClearancePx = bottomClearance,
            containerWidthPx = containerW,
            containerHeightPx = containerH,
            bubbleWidthPx = bubbleW,
            bubbleHeightPx = bubbleH,
            marginPx = margin,
            dockGapPx = dockGap,
            dockLiftPx = dockLift,
            arcPeakPx = arcPeak,
            sproutOverlapPx = sproutOverlap,
            tailEdgeInsetPx = 32f,
            tailBaseInsetPx = 64f
        )
        assertEquals(termLeft + dockGap, topRowDocked.leftPx)
        assertEquals(margin, topRowDocked.topPx)
        assertFalse(topRowDocked.overlapsKeypad)

        // D. Collision avoidance with FloatingCandidateBar inside Center Terminal: shifts cleanly above/below bar
        val barRect = IntRect(left = 740, top = 360, right = 1520, bottom = 500)
        val avoidedDock = FloatingCandidatePlacement.resolveEmergenceDockPlacement(
            originAnchorXPx = 260f,
            originKeyTopYPx = 620f,
            originKeyBottomYPx = 710f,
            currentAnchorXPx = 260f,
            currentKeyTopYPx = 620f,
            currentKeyBottomYPx = 710f,
            dockSideFraction = 0f,
            emergeProgress = 1f,
            terminalPaneLeftPx = termLeft,
            terminalPaneWidthPx = termWidth,
            keypadTopYPx = keypadTopY,
            bottomClearancePx = bottomClearance,
            containerWidthPx = containerW,
            containerHeightPx = containerH,
            bubbleWidthPx = bubbleW,
            bubbleHeightPx = bubbleH,
            marginPx = margin,
            dockGapPx = dockGap,
            dockLiftPx = dockLift,
            arcPeakPx = arcPeak,
            sproutOverlapPx = sproutOverlap,
            tailEdgeInsetPx = 32f,
            tailBaseInsetPx = 64f,
            avoidBounds = barRect
        )
        assertTrue(
            "Docked cloud must step cleanly above or below FloatingCandidateBar without overlapping",
            avoidedDock.topPx + bubbleH <= barRect.top - dockGap || avoidedDock.topPx >= barRect.bottom + dockGap
        )
        assertFalse(avoidedDock.overlapsKeypad)
    }

    @Test
    fun `two-row candidate bar clamps row height on compact screens and avoids cursor line occlusion`() {
        // 1. Spacious tablet viewport keeps 48dp rows & 6dp gaps even with T9 filter row visible
        val spacious = FloatingCandidatePlacement.resolveCandidateBarLayoutMetrics(
            containerHeightPx = 2700,
            density = 3f,
            activeCursorAnchor = null,
            paneTopPx = 0,
            marginPx = 30,
            verticalGapPx = 18,
            hasT9Syllables = true
        )
        assertEquals(FloatingCandidatePlacement.DEFAULT_CANDIDATE_ROW_HEIGHT_DP, spacious.rowHeightDp, 0.01f)
        assertEquals(FloatingCandidatePlacement.DEFAULT_CANDIDATE_GAP_DP, spacious.rowGapDp, 0.01f)
        assertEquals(1f, spacious.typographyScale, 0.01f)

        // 2. Compact 360dp phone landscape: 1-row stays spacious (48dp), while temporary 4-row clamps cleanly
        val compactSingleRow = FloatingCandidatePlacement.resolveCandidateBarLayoutMetrics(
            containerHeightPx = 1080,
            density = 3f,
            activeCursorAnchor = null,
            paneTopPx = 0,
            marginPx = 30,
            verticalGapPx = 18,
            hasT9Syllables = true,
            rowCount = 1
        )
        assertEquals(FloatingCandidatePlacement.DEFAULT_CANDIDATE_ROW_HEIGHT_DP, compactSingleRow.rowHeightDp, 0.01f)
        assertTrue(compactSingleRow.estimatedTotalHeightDp <= 360f * 0.44f + 0.01f)

        val compactLandscape = FloatingCandidatePlacement.resolveCandidateBarLayoutMetrics(
            containerHeightPx = 1080,
            density = 3f,
            activeCursorAnchor = null,
            paneTopPx = 0,
            marginPx = 30,
            verticalGapPx = 18,
            hasT9Syllables = true,
            rowCount = 4
        )
        assertTrue(
            "Compact 4-row height (${compactLandscape.rowHeightDp}) must shrink below 48dp",
            compactLandscape.rowHeightDp < FloatingCandidatePlacement.DEFAULT_CANDIDATE_ROW_HEIGHT_DP
        )
        assertTrue(
            "Compact 4-row height (${compactLandscape.rowHeightDp}) stays >= emergency floor",
            compactLandscape.rowHeightDp >= FloatingCandidatePlacement.MIN_EMERGENCY_CANDIDATE_ROW_HEIGHT_DP
        )
        assertTrue(compactLandscape.typographyScale < 1f)

        // 3. Cursor near middle of a tight 900px pane where full verticalGapPx fails on both sides:
        // picks the larger-clearance side and avoids covering the cursor line [480..512]
        val tightUpperSide = FloatingCandidatePlacement.resolveCursorAnchoredOffsetPx(
            paneLeftPx = 200,
            paneTopPx = 0,
            paneWidthPx = 1400,
            cursorLeftPx = 100f,
            cursorTopPx = 480f,
            cursorBottomPx = 512f,
            containerWidthPx = 1800,
            containerHeightPx = 900,
            pillWidthPx = 680,
            pillHeightPx = 460,
            marginPx = 16,
            verticalGapPx = 10
        )
        assertTrue(
            "Bar bottom (${tightUpperSide.y + 460}) must stay strictly above cursorTop (480) instead of falling to globalMaxY",
            tightUpperSide.y + 460 <= 480
        )

        // Even when pillHeightPx exceeds both sides even at 0 gap, picks larger-clearance upper side (marginPx)
        // rather than blindly pinning at globalMaxY over the cursor
        val extremeUpperClearance = FloatingCandidatePlacement.resolveCursorAnchoredOffsetPx(
            paneLeftPx = 200,
            paneTopPx = 0,
            paneWidthPx = 1400,
            cursorLeftPx = 100f,
            cursorTopPx = 520f,
            cursorBottomPx = 552f,
            containerWidthPx = 1800,
            containerHeightPx = 900,
            pillWidthPx = 680,
            pillHeightPx = 520,
            marginPx = 16,
            verticalGapPx = 10
        )
        assertEquals(16, extremeUpperClearance.y)

        // When spaceBelow > spaceAbove and full gap overflows, reduced-gap fit below avoids cursor [340..372]
        val tightLowerSide = FloatingCandidatePlacement.resolveCursorAnchoredOffsetPx(
            paneLeftPx = 200,
            paneTopPx = 0,
            paneWidthPx = 1400,
            cursorLeftPx = 100f,
            cursorTopPx = 340f,
            cursorBottomPx = 372f,
            containerWidthPx = 1800,
            containerHeightPx = 900,
            pillWidthPx = 680,
            pillHeightPx = 510,
            marginPx = 16,
            verticalGapPx = 10
        )
        assertTrue(
            "Bar top (${tightLowerSide.y}) must stay >= cursorBottom (372) for zero occlusion",
            tightLowerSide.y >= 372
        )

        // Conversely when spaceBelow > spaceAbove and neither fits even at 0 gap, picks lower side (globalMaxY)
        val extremeLowerClearance = FloatingCandidatePlacement.resolveCursorAnchoredOffsetPx(
            paneLeftPx = 200,
            paneTopPx = 0,
            paneWidthPx = 1400,
            cursorLeftPx = 100f,
            cursorTopPx = 360f,
            cursorBottomPx = 392f,
            containerWidthPx = 1800,
            containerHeightPx = 900,
            pillWidthPx = 680,
            pillHeightPx = 520,
            marginPx = 16,
            verticalGapPx = 10
        )
        assertEquals(900 - 520 - 16, extremeLowerClearance.y)
    }

    @Test
    fun `finger cloud relocates horizontally inside terminal pane when tall 2-row bar blocks both above and below`() {
        val termLeft = 720
        val termWidth = 960
        val termRight = termLeft + termWidth
        val bubbleW = 300
        val bubbleH = 180
        val dockGap = 24
        // Tall 2-row bar occupies left side of Center Terminal vertically blocking both above and below
        val tallLeftBar = IntRect(left = 736, top = 120, right = 1320, bottom = 780)
        val relocated = FloatingCandidatePlacement.resolveEmergenceDockPlacement(
            originAnchorXPx = 260f,
            originKeyTopYPx = 500f,
            originKeyBottomYPx = 590f,
            currentAnchorXPx = 260f,
            currentKeyTopYPx = 500f,
            currentKeyBottomYPx = 590f,
            dockSideFraction = 0f,
            emergeProgress = 1f,
            terminalPaneLeftPx = termLeft,
            terminalPaneWidthPx = termWidth,
            keypadTopYPx = 340,
            bottomClearancePx = 110,
            containerWidthPx = 2400,
            containerHeightPx = 1080,
            bubbleWidthPx = bubbleW,
            bubbleHeightPx = bubbleH,
            marginPx = 16,
            dockGapPx = dockGap,
            dockLiftPx = 48,
            arcPeakPx = 32,
            sproutOverlapPx = 20,
            tailEdgeInsetPx = 32f,
            tailBaseInsetPx = 64f,
            avoidBounds = tallLeftBar
        )
        assertTrue("Cloud must stay inside center terminal right edge", relocated.leftPx + bubbleW <= termRight)
        assertTrue(
            "Cloud must relocate horizontally clear of tall 2-row bar (${relocated.leftPx} vs ${tallLeftBar.right})",
            relocated.leftPx >= tallLeftBar.right + dockGap
        )
        assertFalse(relocated.overlapsKeypad)
    }

    @Test
    fun `T9 progressive locked chip auto-scroll keeps latest locked syllable and first next option visible`() {
        // Simulates T9SyllableFilterRow scroll target spanning [tailLockedLeftPx .. firstNextRightPx]
        // Locked chain ["dan", "gao"] pushes tailLockedLeft=180, tailLockedRight=300, firstNextRight=410 in a 300px viewport
        val scrollToTailAndNext = FloatingCandidatePlacement.resolveEnsureVisibleScrollPx(
            currentScrollPx = 0,
            viewportWidthPx = 300,
            itemLeftPx = 180,
            itemRightPx = 410
        )
        assertEquals(110, scrollToTailAndNext)
        assertTrue("Tail locked chip left must remain visible", 180 >= scrollToTailAndNext)
        assertTrue("First next option right must fit inside viewport", 410 <= scrollToTailAndNext + 300)

        // When locked chain tail + first next option exceeds viewport width, snaps left edge to latest locked chip
        val scrollOversizedSpan = FloatingCandidatePlacement.resolveEnsureVisibleScrollPx(
            currentScrollPx = 0,
            viewportWidthPx = 200,
            itemLeftPx = 180,
            itemRightPx = 430
        )
        assertEquals(180, scrollOversizedSpan)

        // Filter row stays eligible whenever lockedT9Syllables is non-empty even if next options are empty
        val finalLockedSnap = LiteEngineSnapshot(
            rawBuffer = "326426",
            formattedPreEdit = "dan'gao",
            lockedT9Syllables = listOf("dan", "gao"),
            t9SyllableOptions = emptyList()
        )
        assertTrue(finalLockedSnap.lockedT9Syllables.isNotEmpty() || finalLockedSnap.t9SyllableOptions.isNotEmpty())
    }

    @Test
    fun `synthesizes valid 45ms non-clipping multi-style WAVs across all tactile styles and slots with heavy Enter distinction`() {
        val maxSamples45Ms = KeySoundSynthesizer.SAMPLE_RATE_HZ * KeySoundSynthesizer.MAX_DURATION_MS / 1000
        val tactileStyles = KeySoundStyle.entries.filter { it.isTactile }
        assertEquals(
            listOf(
                KeySoundStyle.MECHANICAL,
                KeySoundStyle.ARCADE_COMBO,
                KeySoundStyle.RETRO_8BIT,
                KeySoundStyle.SCIFI_SYNTH
            ),
            tactileStyles
        )
        val alphaHashes = mutableSetOf<Int>()

        for (style in KeySoundStyle.entries) {
            assertTrue("Display label must not be blank for $style", style.displayLabel.isNotBlank())
            val encoded = Json.encodeToString(style)
            assertEquals(style, Json.decodeFromString<KeySoundStyle>(encoded))
        }

        for (style in tactileStyles) {
            val slots = KeySoundSynthesizer.slotsForStyle(style)
            assertEquals(4, slots.size)
            for (slot in slots) {
                val wav = KeySoundSynthesizer.generateWavBytes(slot, style)
                val normalized = KeySoundSynthesizer.synthesizeNormalizedSamples(slot, style)
                assertValidMonoWav(wav, expectedSampleCount = normalized.size, label = "$style/$slot")
                assertTrue(
                    "Duration for $style/$slot must be <= 45ms ($maxSamples45Ms samples), got ${normalized.size}",
                    normalized.size in 200..maxSamples45Ms
                )
                assertTrue("Anti-pop start sample must be near zero", abs(normalized.first()) < 0.02)
                assertTrue("Anti-pop end sample must be near zero", abs(normalized.last()) < 0.02)

                val rawPeak = normalized.maxOf { abs(it) }
                assertTrue(
                    "Raw peak for $style/$slot ($rawPeak) must stay < 0.95 to avoid digital clipping",
                    rawPeak < 0.95
                )

                val pcmPeak = readPcmPeak(wav)
                assertTrue("Expected audible PCM peak > 4000 for $style/$slot, got $pcmPeak", pcmPeak > 4000)
                assertTrue("Expected headroom < Short.MAX_VALUE for $style/$slot", pcmPeak < Short.MAX_VALUE)

                if (slot == KeySoundSlot.ALPHA) {
                    alphaHashes.add(wav.contentHashCode())
                }
            }
        }

        assertEquals(
            "All 4 tactile styles must synthesize distinct ALPHA waveforms",
            tactileStyles.size,
            alphaHashes.size
        )

        // Slot classification separates ENTER_HEAVY from SPACE/BACKSPACE/SOFT_NEWLINE while keeping classifyKey unchanged
        assertEquals(KeySoundSlot.ENTER_HEAVY, KeySoundSynthesizer.classifySoundSlot(KeySpec("⏎", action = "ENTER")))
        assertEquals(KeySoundSlot.STABILIZED, KeySoundSynthesizer.classifySoundSlot(KeySpec("␣", action = "SPACE")))
        assertEquals(
            KeySoundSlot.STABILIZED,
            KeySoundSynthesizer.classifySoundSlot(KeySpec("NL", action = "SOFT_NEWLINE"))
        )
        assertEquals(KeySoundSlot.MODIFIER, KeySoundSynthesizer.classifySoundSlot(KeySpec("Fn", action = "TOGGLE_FN")))
        assertEquals(KeySoundSlot.ALPHA, KeySoundSynthesizer.classifySoundSlot(KeySpec("Q", action = "CHAR:q")))
        assertEquals(KeyFeedbackProfile.STABILIZED, KeySoundSynthesizer.classifyKey(KeySpec("⏎", action = "ENTER")))

        // ARCADE_COMBO ENTER_HEAVY must clearly outperform ALPHA in duration, peak, and low-frequency (<350Hz) energy
        val arcadeAlpha = KeySoundSynthesizer.synthesizeNormalizedSamples(
            KeySoundSlot.ALPHA,
            KeySoundStyle.ARCADE_COMBO
        )
        val arcadeEnter = KeySoundSynthesizer.synthesizeNormalizedSamples(
            KeySoundSlot.ENTER_HEAVY,
            KeySoundStyle.ARCADE_COMBO
        )
        assertTrue(arcadeEnter.size > arcadeAlpha.size)
        assertTrue(arcadeEnter.maxOf { abs(it) } > arcadeAlpha.maxOf { abs(it) })
        assertTrue(
            "ARCADE_COMBO ENTER must have substantially stronger sub-350Hz impact energy than ALPHA",
            computeLowBandEnergy(arcadeEnter, maxFreqHz = 350.0) >
                computeLowBandEnergy(arcadeAlpha, maxFreqHz = 350.0) * 4.0
        )
    }

    @Test
    fun `synthesizes valid 160-to-360ms non-clipping natural-decay WAVs across all musical instruments`() {
        val minMusicalSamples = KeySoundSynthesizer.SAMPLE_RATE_HZ * KeySoundSynthesizer.MIN_MUSICAL_DURATION_MS / 1000
        val maxMusicalSamples = KeySoundSynthesizer.SAMPLE_RATE_HZ * KeySoundSynthesizer.MAX_MUSICAL_DURATION_MS / 1000
        val directMusicalStyles = KeySoundStyle.entries.filter { it.isMusical && !it.isBandMode }
        assertEquals(8, directMusicalStyles.size)
        assertTrue(KeySoundSynthesizer.slotsForStyle(KeySoundStyle.BAND_ENSEMBLE).isEmpty())

        val signatureHashes = mutableSetOf<Int>()
        for (style in directMusicalStyles) {
            val slots = KeySoundSynthesizer.slotsForStyle(style)
            assertTrue("Musical style $style must preload its dedicated slot set", slots.isNotEmpty())
            if (style.isMelodyInstrument) {
                assertEquals(7, slots.size)
                assertTrue(KeySoundSlot.ENTER_CHORD in slots)
                assertTrue(KeySoundSlot.MODIFIER_LIGHT in slots)
            } else {
                assertEquals(5, slots.size)
            }

            for (slot in slots) {
                val wav = KeySoundSynthesizer.generateWavBytes(slot, style)
                val normalized = KeySoundSynthesizer.synthesizeNormalizedSamples(slot, style)
                assertValidMonoWav(wav, expectedSampleCount = normalized.size, label = "$style/$slot")
                assertTrue(
                    "Duration for $style/$slot must stay in 160..360ms ($minMusicalSamples..$maxMusicalSamples), got ${normalized.size}",
                    normalized.size in minMusicalSamples..maxMusicalSamples
                )
                assertTrue("Anti-pop start sample must be near zero for $style/$slot", abs(normalized.first()) < 0.02)
                assertTrue("Anti-pop end sample must be near zero for $style/$slot", abs(normalized.last()) < 0.02)

                val rawPeak = normalized.maxOf { abs(it) }
                assertTrue("Raw peak < 0.95 required for $style/$slot, got $rawPeak", rawPeak < 0.95)
                val pcmPeak = readPcmPeak(wav)
                assertTrue("Audible PCM peak > 4000 required for $style/$slot, got $pcmPeak", pcmPeak > 4000)
                assertTrue("No Int16 clipping allowed for $style/$slot", pcmPeak < Short.MAX_VALUE)

                // Verify smooth natural decay (last 35ms tail RMS is substantially softer than initial 60ms)
                val headLen = (KeySoundSynthesizer.SAMPLE_RATE_HZ * 60) / 1000
                val tailLen = (KeySoundSynthesizer.SAMPLE_RATE_HZ * 35) / 1000
                val headRms = computeRms(normalized, start = 0, end = headLen)
                val tailRms = computeRms(normalized, start = normalized.size - tailLen, end = normalized.size)
                assertTrue(
                    "Expected natural decay envelope for $style/$slot (headRms=$headRms, tailRms=$tailRms)",
                    tailRms < headRms * 0.75
                )

                if (slot == KeySoundSlot.NOTE_D4 || slot == KeySoundSlot.ALPHA) {
                    signatureHashes.add(wav.contentHashCode())
                }
            }
        }
        assertEquals(
            "All 8 direct musical instruments must synthesize distinct signature waveforms",
            directMusicalStyles.size,
            signatureHashes.size
        )
    }

    @Test
    fun `maps QWERTY letters digits T9 and side rail symbols across multiple octaves within pentatonic and major scales`() {
        val pentatonicSemitones = setOf(0, 2, 4, 7, 9)
        val majorSemitones = setOf(0, 2, 4, 5, 7, 9, 11)
        val letters = ('a'..'z').map { "CHAR:$it" }
        val numberRow = ('0'..'9').map { "RAW:$it" }
        val t9GridActions = listOf(
            "T9_DIGIT:7", "T9_DIGIT:8", "T9_DIGIT:9",
            "T9_DIGIT:4", "T9_DIGIT:5", "T9_DIGIT:6",
            "T9_KEY_1", "T9_DIGIT:2", "T9_DIGIT:3"
        )
        val sideRailActions = (
            DeckLayoutConfig.SIDE_RAIL_PRIMARY_SYMBOLS + DeckLayoutConfig.SIDE_RAIL_EXTENDED_SYMBOLS
            ).map { "ASCII_SYMBOL:$it" }

        for (style in KeySoundStyle.entries.filter { it.isMelodyInstrument }) {
            val expectedMod12 = if (KeySoundSynthesizer.scaleForStyle(style) == KeyMusicalScale.PENTATONIC) {
                pentatonicSemitones
            } else {
                majorSemitones
            }

            fun checkGroup(actions: List<String>, minDistinct: Int, minSemitoneSpan: Int): List<Int> {
                val notes = actions.map { action ->
                    val pitch = KeySoundSynthesizer.resolvePitchSelection(action, style)
                    assertTrue(
                        "Scale mod-12 violation for $style / $action: midi=${pitch.midiNote}",
                        (pitch.midiNote % 12) in expectedMod12
                    )
                    assertTrue(
                        "Playback rate out of 0.84..1.19 window for $style / $action: ${pitch.rate}",
                        pitch.rate in 0.84f..1.19f
                    )
                    pitch.midiNote
                }
                assertTrue(
                    "Expected >= $minDistinct distinct pitches for $style, got ${notes.toSet().size}",
                    notes.toSet().size >= minDistinct
                )
                assertTrue(
                    "Expected >= $minSemitoneSpan semitone span for $style, got ${notes.max() - notes.min()}",
                    (notes.max() - notes.min()) >= minSemitoneSpan
                )
                return notes
            }

            val letterNotes = checkGroup(letters, minDistinct = 11, minSemitoneSpan = 24)
            assertTrue(
                "Bottom-row QWERTY pitch must start >= G3 (MIDI 55) for $style, got ${letterNotes.min()}",
                letterNotes.min() >= 55
            )
            val zMidi = KeySoundSynthesizer.resolvePitchSelection("CHAR:z", style).midiNote
            val aMidi = KeySoundSynthesizer.resolvePitchSelection("CHAR:a", style).midiNote
            val qMidi = KeySoundSynthesizer.resolvePitchSelection("CHAR:q", style).midiNote
            assertTrue("Expected z ($zMidi) < a ($aMidi) < q ($qMidi) for $style", zMidi < aMidi && aMidi < qMidi)

            checkGroup(numberRow, minDistinct = 10, minSemitoneSpan = 18)

            val t9Notes = checkGroup(t9GridActions, minDistinct = 9, minSemitoneSpan = 15)
            assertTrue("T9 PQRS must start >= C4 (MIDI 60) for $style, got ${t9Notes.first()}", t9Notes.first() >= 60)
            for ((low, high) in t9Notes.zipWithNext()) {
                assertTrue("T9 3x3 grid must ascend smoothly for $style ($low -> $high)", high > low)
                assertTrue(
                    "T9 row transition must avoid >= 7 semitone cliffs for $style ($low -> $high)",
                    (high - low) < 7
                )
            }

            checkGroup(sideRailActions, minDistinct = 12, minSemitoneSpan = 24)
        }

        val pqrsDrumTrigger = KeySoundSynthesizer.resolveSoundTrigger(
            spec = KeySpec("PQRS", action = "T9_DIGIT:7"),
            soundStyle = KeySoundStyle.ACOUSTIC_DRUM_KIT
        )
        assertTrue(
            "ACOUSTIC_DRUM_KIT rate for T9_DIGIT:7 must be >= 0.96f, got ${pqrsDrumTrigger.rate}",
            pqrsDrumTrigger.rate >= 0.96f
        )
    }

    @Test
    fun `band ensemble classifies 4 zones accurately handles flick target routing and guards against recursion`() {
        assertEquals(
            KeyInstrumentZone.LETTER,
            KeySoundSynthesizer.classifyInstrumentZone(KeySpec("Q", action = "CHAR:q"))
        )
        assertEquals(
            KeyInstrumentZone.LETTER,
            KeySoundSynthesizer.classifyInstrumentZone(KeySpec("ABC", action = "T9_DIGIT:2"))
        )
        assertEquals(
            KeyInstrumentZone.NUMBER,
            KeySoundSynthesizer.classifyInstrumentZone(KeySpec("5", action = "RAW:5"))
        )
        assertEquals(
            KeyInstrumentZone.NUMBER,
            KeySoundSynthesizer.classifyInstrumentZone(KeySpec("0", action = "T9_LITERAL:0"))
        )
        assertEquals(
            KeyInstrumentZone.SYMBOL,
            KeySoundSynthesizer.classifyInstrumentZone(KeySpec("/", action = "ASCII_SYMBOL:/"))
        )
        assertEquals(
            KeyInstrumentZone.SYMBOL,
            KeySoundSynthesizer.classifyInstrumentZone(KeySpec(",", action = "CHAR:,"))
        )
        assertEquals(
            KeyInstrumentZone.SYMBOL,
            KeySoundSynthesizer.classifyInstrumentZone(KeySpec("：", action = "T9_PUNCT::"))
        )
        assertEquals(
            KeyInstrumentZone.SYMBOL,
            KeySoundSynthesizer.classifyInstrumentZone(KeySpec("分词", action = "T9_KEY_1"))
        )
        assertEquals(
            KeyInstrumentZone.SYMBOL,
            KeySoundSynthesizer.classifyInstrumentZone(KeySpec("~", action = "RAW:~"))
        )
        assertEquals(
            KeyInstrumentZone.FUNCTION,
            KeySoundSynthesizer.classifyInstrumentZone(KeySpec("␣", action = "SPACE"))
        )
        assertEquals(
            KeyInstrumentZone.FUNCTION,
            KeySoundSynthesizer.classifyInstrumentZone(KeySpec("⏎", action = "ENTER"))
        )
        assertEquals(
            KeyInstrumentZone.FUNCTION,
            KeySoundSynthesizer.classifyInstrumentZone(KeySpec("⌫", action = "BACKSPACE"))
        )
        assertEquals(
            KeyInstrumentZone.FUNCTION,
            KeySoundSynthesizer.classifyInstrumentZone(KeySpec("ESC", action = "SPECIAL:ESCAPE"))
        )
        assertEquals(
            KeyInstrumentZone.FUNCTION,
            KeySoundSynthesizer.classifyInstrumentZone(KeySpec("^C", action = "CTRL_CHAR:c"))
        )
        for (panelAction in listOf("OPEN_T9_SYMBOL_PANEL", "OPEN_T9_NUMBER_PANEL", "CLOSE_T9_SUBPANEL")) {
            val panelSpec = KeySpec(label = "Panel", action = panelAction, style = "layer")
            assertEquals(KeyFeedbackProfile.MODIFIER, KeySoundSynthesizer.classifyKey(panelSpec))
            assertEquals(KeySoundSlot.MODIFIER, KeySoundSynthesizer.classifySoundSlot(panelSpec))
            assertEquals(KeyInstrumentZone.FUNCTION, KeySoundSynthesizer.classifyInstrumentZone(panelSpec))
        }
        assertEquals(
            KeyInstrumentZone.NUMBER,
            KeySoundSynthesizer.classifyInstrumentZone(KeySpec("5", action = "ASCII_SYMBOL:5"))
        )
        assertEquals(
            KeyInstrumentZone.SYMBOL,
            KeySoundSynthesizer.classifyInstrumentZone(KeySpec("【】", action = "ASCII_SYMBOL:【】"))
        )

        val config = BandInstrumentConfig(
            letterInstrument = KeySoundStyle.GRAND_PIANO,
            numberInstrument = KeySoundStyle.KALIMBA_MUSIC_BOX,
            symbolInstrument = KeySoundStyle.GUZHENG,
            functionInstrument = KeySoundStyle.ACOUSTIC_DRUM_KIT
        )

        val letterTrigger = KeySoundSynthesizer.resolveSoundTrigger(
            spec = KeySpec("Q", action = "CHAR:q", swipeUpAction = "RAW:!"),
            soundStyle = KeySoundStyle.BAND_ENSEMBLE,
            bandConfig = config
        )
        assertEquals(KeyInstrumentZone.LETTER, letterTrigger.zone)
        assertEquals(KeySoundStyle.GRAND_PIANO, letterTrigger.style)

        // Flicking Q up to RAW:! must route to SYMBOL zone (GUZHENG), not LETTER zone!
        val flickSymbolTrigger = KeySoundSynthesizer.resolveSoundTrigger(
            spec = KeySpec("Q", action = "CHAR:q", swipeUpAction = "RAW:!"),
            soundStyle = KeySoundStyle.BAND_ENSEMBLE,
            bandConfig = config,
            effectiveAction = "RAW:!",
            isFlick = true
        )
        assertEquals(KeyInstrumentZone.SYMBOL, flickSymbolTrigger.zone)
        assertEquals(KeySoundStyle.GUZHENG, flickSymbolTrigger.style)

        // Flicking SPACE up to T9_LITERAL:0 must route to NUMBER zone (KALIMBA_MUSIC_BOX), not FUNCTION!
        val flickNumberTrigger = KeySoundSynthesizer.resolveSoundTrigger(
            spec = KeySpec("␣", action = "SPACE", swipeUpAction = "T9_LITERAL:0"),
            soundStyle = KeySoundStyle.BAND_ENSEMBLE,
            bandConfig = config,
            effectiveAction = "T9_LITERAL:0",
            isFlick = true
        )
        assertEquals(KeyInstrumentZone.NUMBER, flickNumberTrigger.zone)
        assertEquals(KeySoundStyle.KALIMBA_MUSIC_BOX, flickNumberTrigger.style)

        // Function zone drum kit routes SPACE -> Kick (STABILIZED), ENTER -> Snare+Crash (ENTER_HEAVY), BACKSPACE -> DRUM_RIMSHOT
        val spaceDrum = KeySoundSynthesizer.resolveSoundTrigger(
            spec = KeySpec("␣", action = "SPACE"),
            soundStyle = KeySoundStyle.BAND_ENSEMBLE,
            bandConfig = config
        )
        assertEquals(KeySoundStyle.ACOUSTIC_DRUM_KIT, spaceDrum.style)
        assertEquals(KeySoundSlot.STABILIZED, spaceDrum.slot)

        val enterDrum = KeySoundSynthesizer.resolveSoundTrigger(
            spec = KeySpec("⏎", action = "ENTER"),
            soundStyle = KeySoundStyle.BAND_ENSEMBLE,
            bandConfig = config
        )
        assertEquals(KeySoundSlot.ENTER_HEAVY, enterDrum.slot)

        val backspaceDrum = KeySoundSynthesizer.resolveSoundTrigger(
            spec = KeySpec("⌫", action = "BACKSPACE"),
            soundStyle = KeySoundStyle.BAND_ENSEMBLE,
            bandConfig = config
        )
        assertEquals(KeySoundSlot.DRUM_RIMSHOT, backspaceDrum.slot)

        // LiteCandidate/un-specced onFlickOrSelect safely routes to FUNCTION without recursion
        val nullSpecTrigger = KeySoundSynthesizer.resolveSoundTrigger(
            spec = null,
            soundStyle = KeySoundStyle.BAND_ENSEMBLE,
            bandConfig = config,
            isFlick = true
        )
        assertEquals(KeyInstrumentZone.FUNCTION, nullSpecTrigger.zone)
        assertEquals(KeySoundStyle.ACOUSTIC_DRUM_KIT, nullSpecTrigger.style)

        // Self-referential BandInstrumentConfig is sanitized away from BAND_ENSEMBLE
        val poisonedConfig = BandInstrumentConfig(
            letterInstrument = KeySoundStyle.BAND_ENSEMBLE,
            numberInstrument = KeySoundStyle.BAND_ENSEMBLE,
            symbolInstrument = KeySoundStyle.BAND_ENSEMBLE,
            functionInstrument = KeySoundStyle.BAND_ENSEMBLE
        ).sanitized()
        assertFalse(poisonedConfig.letterInstrument.isBandMode)
        assertFalse(poisonedConfig.numberInstrument.isBandMode)
        assertFalse(poisonedConfig.symbolInstrument.isBandMode)
        assertFalse(poisonedConfig.functionInstrument.isBandMode)
    }

    @Test
    fun `cached WAV validation rejects truncated files and atomic writer leaves zero temp artifacts`() {
        val tempDir = Files.createTempDirectory("duoshell_wav_cache_test").toFile()
        try {
            val validBytes = KeySoundSynthesizer.generateWavBytes(KeySoundSlot.NOTE_D4, KeySoundStyle.GRAND_PIANO)
            val target = File(tempDir, "grand_piano_note_d4.wav")
            assertFalse(KeySoundSynthesizer.isValidCachedWavFile(target))

            // Truncated >44-byte file (e.g. crash mid-write) must fail validation
            target.writeBytes(validBytes.copyOf(512))
            assertFalse(KeySoundSynthesizer.isValidCachedWavFile(target))

            // Header-only 44-byte file must fail validation
            target.writeBytes(validBytes.copyOf(44))
            assertFalse(KeySoundSynthesizer.isValidCachedWavFile(target))

            // Corrupt RIFF magic with matching length must fail validation
            val badMagic = validBytes.copyOf()
            badMagic[0] = 'X'.code.toByte()
            target.writeBytes(badMagic)
            assertFalse(KeySoundSynthesizer.isValidCachedWavFile(target))

            // Atomic write replaces corrupted target and leaves no .tmp files behind
            KeySoundSynthesizer.writeWavAtomically(target, validBytes)
            assertTrue(KeySoundSynthesizer.isValidCachedWavFile(target))
            assertTrue(target.readBytes().contentEquals(validBytes))
            assertTrue(tempDir.listFiles()?.none { it.name.endsWith(".tmp") } == true)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `renderKarplusSweep safely skips out-of-bounds note offsets and short tail slices`() {
        val samples = MusicalInstrumentDsp.renderKarplusSweep(
            durationSec = 0.200,
            freqs = doubleArrayOf(261.63, 392.00, 523.25, 659.25),
            offsetsSec = doubleArrayOf(0.0, 0.1999, 0.200, 0.500),
            seed = 0x1234
        )
        assertEquals((KeySoundSynthesizer.SAMPLE_RATE_HZ * 0.200).toInt(), samples.size)
        assertTrue(samples.maxOf { abs(it) } < 0.95)
        assertTrue(abs(samples.first()) < 0.02)
        assertTrue(abs(samples.last()) < 0.02)
    }

    @Test
    fun `ComboPitchEscalator ramps within 220ms clamps at 1-18f resets on idle gap ENTER and non-combo styles`() {
        val escalator = ComboPitchEscalator()
        val t0 = 1_000_000_000L

        assertEquals(1.00f, escalator.nextRate(t0, KeySoundStyle.ARCADE_COMBO, KeySoundSlot.ALPHA), 0.0001f)
        assertEquals(0, escalator.currentStep)

        // Rapid strikes within <= 220ms step up smoothly by 0.02f per strike up to 1.18f
        assertEquals(
            1.02f,
            escalator.nextRate(t0 + 100_000_000L, KeySoundStyle.ARCADE_COMBO, KeySoundSlot.ALPHA),
            0.0001f
        )
        assertEquals(
            1.04f,
            escalator.nextRate(t0 + 320_000_000L, KeySoundStyle.ARCADE_COMBO, KeySoundSlot.ALPHA),
            0.0001f
        )
        var lastRate = 1.04f
        var cursorNs = t0 + 320_000_000L
        repeat(10) {
            cursorNs += 80_000_000L
            lastRate = escalator.nextRate(cursorNs, KeySoundStyle.ARCADE_COMBO, KeySoundSlot.ALPHA)
        }
        assertEquals(1.18f, lastRate, 0.0001f)
        assertEquals(ComboPitchEscalator.DEFAULT_MAX_STEPS, escalator.currentStep)

        // ENTER_HEAVY plays at 1.00f and resets the streak for subsequent strikes
        assertEquals(
            1.00f,
            escalator.nextRate(cursorNs + 50_000_000L, KeySoundStyle.ARCADE_COMBO, KeySoundSlot.ENTER_HEAVY),
            0.0001f
        )
        assertEquals(0, escalator.currentStep)
        assertEquals(
            1.00f,
            escalator.nextRate(cursorNs + 100_000_000L, KeySoundStyle.ARCADE_COMBO, KeySoundSlot.ALPHA),
            0.0001f
        )

        // Escalate one step then exceed the 220ms combo window -> resets back to 1.00f
        assertEquals(
            1.02f,
            escalator.nextRate(cursorNs + 200_000_000L, KeySoundStyle.ARCADE_COMBO, KeySoundSlot.MODIFIER),
            0.0001f
        )
        assertEquals(
            1.00f,
            escalator.nextRate(cursorNs + 420_000_001L, KeySoundStyle.ARCADE_COMBO, KeySoundSlot.ALPHA),
            0.0001f
        )

        // Non-combo styles never escalate and reset active combo state
        escalator.nextRate(cursorNs + 500_000_000L, KeySoundStyle.ARCADE_COMBO, KeySoundSlot.ALPHA)
        assertEquals(1, escalator.currentStep)
        assertEquals(
            1.00f,
            escalator.nextRate(cursorNs + 550_000_000L, KeySoundStyle.RETRO_8BIT, KeySoundSlot.ALPHA),
            0.0001f
        )
        assertEquals(0, escalator.currentStep)
        assertEquals(
            1.00f,
            escalator.nextRate(cursorNs + 600_000_000L, KeySoundStyle.SCIFI_SYNTH, KeySoundSlot.ALPHA),
            0.0001f
        )
        assertEquals(
            1.00f,
            escalator.nextRate(cursorNs + 650_000_000L, KeySoundStyle.MECHANICAL, KeySoundSlot.ALPHA),
            0.0001f
        )
    }

    @Test
    fun `polyphonicVoiceEngine mixes overlapping notes across 44_1kHz to 48kHz without clipping and steals oldest voice`() {
        val engine = PolyphonicVoiceEngine(
            outputSampleRateHz = 48_000,
            sourceSampleRateHz = 44_100,
            maxVoices = 8
        )
        assertFalse(engine.hasActiveVoices)

        val srcLen = 2_205 // 50ms @ 44.1 kHz
        val loudTone = ShortArray(srcLen) { i ->
            (26_000.0 * sin(2.0 * PI * 440.0 * i / 44_100.0)).toInt().toShort()
        }

        // Fire 10 overlapping pitched notes (> maxVoices = 8) to exercise stealing + soft-knee limiting.
        for (n in 0 until 10) {
            val pitchRate = 0.85f + n * 0.05f
            engine.noteOn(loudTone, gain = 1.0f, rate = pitchRate)
        }
        assertTrue(engine.hasActiveVoices)

        val chunk = ShortArray(192)
        var maxPeak = 0
        var nonZeroSamples = 0
        var iterations = 0
        var stillActive = true
        while (stillActive && iterations < 100) {
            stillActive = engine.mixFrames(chunk, chunk.size)
            for (sample in chunk) {
                val magnitude = abs(sample.toInt())
                assertTrue("Mixed sample $sample must stay below Short.MAX_VALUE clipping", magnitude < Short.MAX_VALUE)
                if (magnitude > 0) nonZeroSamples++
                if (magnitude > maxPeak) maxPeak = magnitude
            }
            iterations++
        }

        assertFalse("Expected all voices to finish draining cleanly", engine.hasActiveVoices)
        assertTrue("Expected multiple resampled output chunks, got $iterations", iterations in 5..40)
        assertTrue(
            "Expected audible energy, got peak=$maxPeak nonZero=$nonZeroSamples",
            maxPeak > 20_000 && nonZeroSamples > 500
        )

        // Trailing mix after drain must output clean zeros.
        assertFalse(engine.mixFrames(chunk, chunk.size))
        assertTrue("Idle output buffer must be silent", chunk.all { it == 0.toShort() })

        // Verify clear() aborts active voices immediately.
        engine.noteOn(loudTone, gain = 1.0f, rate = 1.0f)
        assertTrue(engine.hasActiveVoices)
        engine.clear()
        assertFalse(engine.hasActiveVoices)
        assertFalse(engine.mixFrames(chunk, chunk.size))
        assertTrue(chunk.all { it == 0.toShort() })
    }

    @Test
    fun `resolveEffectiveQueuedLimit satisfies AudioTrack start threshold during initial priming`() {
        assertEquals(
            1152,
            resolveEffectiveQueuedLimit(
                targetLeadFrames = 576,
                startThresholdFrames = 1152,
                awaitingPlaybackStart = true
            )
        )
        assertEquals(
            576,
            resolveEffectiveQueuedLimit(
                targetLeadFrames = 576,
                startThresholdFrames = 1152,
                awaitingPlaybackStart = false
            )
        )
        assertEquals(
            576,
            resolveEffectiveQueuedLimit(
                targetLeadFrames = 576,
                startThresholdFrames = 384,
                awaitingPlaybackStart = true
            )
        )
    }

    @Test
    fun `dynamic candidate slots preserve long full-sentence width and never truncate with ellipsis`() {
        val longSentence = "这是一句特别长用来确认不会出现省略号的完整中文候选词"
        val candidates = listOf(
            LiteCandidate(longSentence, longSentence, 24, 18, 9000L, true),
            LiteCandidate("你好", "你好", 6, 2, 8000L, false),
            LiteCandidate("世界", "世界", 6, 2, 7000L, false),
            LiteCandidate("测试", "测试", 6, 2, 6000L, false),
            LiteCandidate("好", "好", 3, 1, 5000L, false)
        )
        val snap = LiteEngineSnapshot(
            rawBuffer = "zheshiyiju...",
            formattedPreEdit = "zhe'shi",
            candidates = candidates,
            windowRows = 1,
            pageSize = 5
        )
        // With 320dp row budget (~18 units), long 25-char sentence claims Row 0 alone -> full weight, zero hidden overflow
        val row0 = CandidatePageGrid.buildSingleRowSlots(
            snapshot = snap,
            availableWidthDp = 320f,
            typographyScale = 0.88f,
            fontScale = 1f,
            showBadges = true
        )
        val realSlots = row0.filter { it.candidate != null }
        assertEquals(1, realSlots.size)
        assertEquals(longSentence, realSlots[0].candidate?.text)

        // Expanded 4-row packing keeps Row 1 aligned right after Row 0 without dropping candidate #1 ("你好")
        val expanded = CandidatePageGrid.buildExpandedFourRowSlots(
            snapshot = snap.copy(windowRows = 4, pageSize = 20),
            availableWidthDp = 360f,
            typographyScale = 0.92f,
            fontScale = 1f,
            showBadges = true
        )
        assertEquals(listOf(0), expanded[0].mapNotNull { it.globalIndex })
        assertEquals(1, expanded[1].firstOrNull()?.globalIndex)

        // Normal phrase keeps full 1-line layout; extreme solo sentence wraps softly onto 2 lines cleanly
        val normalSpec = resolveCandidateCellLayoutSpec(
            text = "你好",
            isPrimary = true,
            showBadge = true,
            typographyScale = 0.88f,
            cellWidthDp = 96f,
            fontScale = 1f
        )
        assertEquals(1, normalSpec.maxLines)

        val megaSpec = resolveCandidateCellLayoutSpec(
            text = "这是一句非常长非常长哪怕降到最小字号在单行宽度里也放不下必须自动换行完整展示的超级长句",
            isPrimary = true,
            showBadge = true,
            typographyScale = 0.88f,
            cellWidthDp = 320f,
            fontScale = 1f
        )
        assertEquals(2, megaSpec.maxLines)
        assertTrue(megaSpec.fontSizeSp >= 9.5f)
    }

    private fun assertValidMonoWav(wav: ByteArray, expectedSampleCount: Int, label: String) {
        assertTrue("WAV $label must exceed 44 bytes", wav.size > 44)
        val buf = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF", ByteArray(4).also { buf.get(it) }.toString(Charsets.US_ASCII))
        assertEquals(wav.size - 8, buf.int)
        assertEquals("WAVE", ByteArray(4).also { buf.get(it) }.toString(Charsets.US_ASCII))
        assertEquals("fmt ", ByteArray(4).also { buf.get(it) }.toString(Charsets.US_ASCII))
        assertEquals(16, buf.int)
        assertEquals(1, buf.short.toInt())
        assertEquals(1, buf.short.toInt())
        assertEquals(KeySoundSynthesizer.SAMPLE_RATE_HZ, buf.int)
        assertEquals(KeySoundSynthesizer.SAMPLE_RATE_HZ * 2, buf.int)
        assertEquals(2, buf.short.toInt())
        assertEquals(16, buf.short.toInt())
        assertEquals("data", ByteArray(4).also { buf.get(it) }.toString(Charsets.US_ASCII))
        val dataSize = buf.int
        assertEquals(wav.size - 44, dataSize)
        assertEquals(expectedSampleCount * 2, dataSize)
    }

    private fun readPcmPeak(wav: ByteArray): Int {
        val buf = ByteBuffer.wrap(wav, 44, wav.size - 44).order(ByteOrder.LITTLE_ENDIAN)
        var peak = 0
        while (buf.remaining() >= 2) {
            val s = abs(buf.short.toInt())
            if (s > peak) peak = s
        }
        return peak
    }

    private fun computeLowBandEnergy(samples: DoubleArray, maxFreqHz: Double): Double {
        var total = 0.0
        var freq = 80.0
        while (freq <= maxFreqHz) {
            var re = 0.0
            var im = 0.0
            for (i in samples.indices) {
                val angle = 2.0 * PI * freq * i / KeySoundSynthesizer.SAMPLE_RATE_HZ
                re += samples[i] * cos(angle)
                im -= samples[i] * sin(angle)
            }
            total += re * re + im * im
            freq += 30.0
        }
        return total
    }

    private fun computeRms(samples: DoubleArray, start: Int, end: Int): Double {
        val lo = start.coerceIn(0, samples.size)
        val hi = end.coerceIn(lo, samples.size)
        if (hi <= lo) return 0.0
        var sumSq = 0.0
        for (i in lo until hi) {
            sumSq += samples[i] * samples[i]
        }
        return sqrt(sumSq / (hi - lo))
    }
}
