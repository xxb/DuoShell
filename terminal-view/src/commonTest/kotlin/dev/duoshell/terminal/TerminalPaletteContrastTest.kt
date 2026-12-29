/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.terminal

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TerminalPaletteContrastTest {

    @Test
    fun `all 15 palettes are registered with distinct specs and default is gruvbox dark`() {
        assertEquals(15, TerminalPaletteId.entries.size)
        assertEquals(15, TerminalPaletteRegistry.allSpecs.size)
        assertEquals(TerminalPaletteId.GRUVBOX_DARK, TerminalPaletteRegistry.defaultSpec.id)
        for (id in TerminalPaletteId.entries) {
            assertEquals(id, TerminalPaletteRegistry.specFor(id).id)
        }
        assertTrue(TerminalPaletteRegistry.BOOK_PAPER_WARM.isLight)
        assertTrue(TerminalPaletteRegistry.BOOK_PAPER_IVORY.isLight)
        assertTrue(TerminalPaletteRegistry.GRUVBOX_LIGHT.isLight)
        assertTrue(TerminalPaletteRegistry.SOLARIZED_LIGHT.isLight)
        assertTrue(TerminalPaletteRegistry.EVERFOREST_LIGHT.isLight)
        assertTrue(TerminalPaletteRegistry.CATPPUCCIN_LATTE.isLight)
        assertTrue(TerminalPaletteRegistry.ROSE_PINE_DAWN.isLight)
        assertTrue(TerminalPaletteRegistry.GITHUB_LIGHT.isLight)
        assertTrue(TerminalPaletteRegistry.EINK_MONOCHROME.isLight)
        assertTrue(TerminalPaletteRegistry.EINK_MONOCHROME.isMonochrome)
        assertFalse(TerminalPaletteRegistry.GITHUB_LIGHT.isMonochrome)
        assertFalse(TerminalPaletteRegistry.CYBERDECK_DARK.isLight)
        assertFalse(TerminalPaletteRegistry.NORD_FROST.isLight)
        assertFalse(TerminalPaletteRegistry.GRUVBOX_DARK.isLight)
        assertFalse(TerminalPaletteRegistry.TOKYO_NIGHT.isLight)
        assertFalse(TerminalPaletteRegistry.AMBER_PHOSPHOR.isLight)
    }

    @Test
    fun `eink monochrome enforces strict neutral grays and legible truecolor contrast`() {
        val eink = TerminalPaletteRegistry.EINK_MONOCHROME

        fun assertStrictGray(label: String, argb: Int) {
            val a = (argb ushr 24) and 0xFF
            val r = (argb ushr 16) and 0xFF
            val g = (argb ushr 8) and 0xFF
            val b = argb and 0xFF
            assertEquals(0xFF, a, "$label must be opaque")
            assertEquals(r, g, "$label must have R == G")
            assertEquals(g, b, "$label must have G == B")
        }

        assertStrictGray("defaultBg", eink.defaultBg)
        assertStrictGray("defaultFg", eink.defaultFg)
        assertStrictGray("cursorColor", eink.cursorColor)
        assertStrictGray("cursorTextColor", eink.cursorTextColor)
        assertStrictGray("scrollbarColor", eink.scrollbarColor)
        assertEquals(0xFFFFFFFF.toInt(), eink.defaultBg)
        assertEquals(0xFF000000.toInt(), eink.defaultFg)
        assertEquals(255, eink.cursorAlpha)

        assertStrictGray("ime.bg", eink.imePreview.background)
        assertStrictGray("ime.border", eink.imePreview.border)
        assertStrictGray("ime.underline", eink.imePreview.underline)
        assertStrictGray("ime.primary", eink.imePreview.primaryText)
        assertStrictGray("ime.secondary", eink.imePreview.secondaryText)

        for (idx in 0 until 256) {
            assertStrictGray("colors256[$idx]", eink.colors256[idx])
            if (idx < 16) {
                assertTrue(
                    AnsiPalette.contrastRatio(eink.ansi16[idx], eink.defaultBg) >= 7.0,
                    "EINK ansi[$idx] contrast < 7.0"
                )
            } else {
                assertEquals(
                    AnsiPalette.toMonochromeArgb(AnsiPalette.COLORS_256[idx]),
                    eink.colors256[idx],
                    "EINK colors256[$idx] must keep unclamped neutral grayscale"
                )
            }
        }

        val indexedRow = TerminalRow(256)
        for (idx in 16 until 256) {
            indexedRow.codePoints[idx] = 'A'.code
            indexedRow.fgColors[idx] = AnsiPalette.indexedColorToken(idx)
            indexedRow.bgColors[idx] = AnsiPalette.SEMANTIC_DEFAULT_BG
            val resolvedText = AnsiPalette.resolveRenderedCellForeground(
                indexedRow,
                idx,
                isAtCursor = false,
                palette = eink
            )
            assertStrictGray("resolvedText[$idx]", resolvedText)
            assertTrue(
                AnsiPalette.contrastRatio(resolvedText, eink.defaultBg) >= 4.5,
                "EINK rendered text colors256[$idx] contrast < 4.5"
            )
        }

        val blockRampRow = TerminalRow(24)
        for (step in 0 until 24) {
            blockRampRow.codePoints[step] = 0x2588
            blockRampRow.fgColors[step] = AnsiPalette.indexedColorToken(232 + step)
            blockRampRow.bgColors[step] = AnsiPalette.SEMANTIC_DEFAULT_BG
        }
        val renderedRamp = (0 until 24).map { step ->
            AnsiPalette.resolveRenderedCellForeground(blockRampRow, step, isAtCursor = false, palette = eink)
        }
        assertEquals(24, renderedRamp.distinct().size, "U+2588 grayscale ramp must preserve all 24 light/dark shades")
        assertEquals(
            AnsiPalette.packRgb(228, 228, 228),
            AnsiPalette.resolveBackgroundColor(AnsiPalette.indexedColorToken(254), eink)
        )

        val row = TerminalRow(4)
        // Pale yellow TrueColor foreground on default white bg gets clamped to >= 4.5:1 neutral gray
        row.codePoints[0] = 'A'.code
        row.fgColors[0] = AnsiPalette.packRgb(250, 240, 150)
        row.bgColors[0] = AnsiPalette.SEMANTIC_DEFAULT_BG
        val clampedLightFg = AnsiPalette.resolveRenderedCellForeground(row, 0, isAtCursor = false, palette = eink)
        assertStrictGray("clampedLightFg", clampedLightFg)
        assertTrue(AnsiPalette.contrastRatio(clampedLightFg, eink.defaultBg) >= 4.5)

        // Dark TrueColor foreground on dark TrueColor explicit bg lifts to light gray/white >= 4.5:1
        row.codePoints[1] = 'B'.code
        row.fgColors[1] = AnsiPalette.packRgb(24, 24, 32)
        row.bgColors[1] = AnsiPalette.packRgb(18, 22, 26)
        val monoBg = AnsiPalette.resolveCellBackgroundColor(row.fgColors[1], row.bgColors[1], 0, eink)
        assertStrictGray("monoBg", monoBg)
        val liftedFg = AnsiPalette.resolveRenderedCellForeground(row, 1, isAtCursor = false, palette = eink)
        assertStrictGray("liftedFg", liftedFg)
        assertTrue(AnsiPalette.contrastRatio(liftedFg, monoBg) >= 4.5)

        // Dimmed pale fg stays >= 4.5:1 in monochrome mode
        row.codePoints[2] = 'C'.code
        row.fgColors[2] = AnsiPalette.indexedColorToken(8)
        row.bgColors[2] = AnsiPalette.SEMANTIC_DEFAULT_BG
        row.flags[2] = AnsiPalette.FLAG_DIM.toShort()
        val dimFg = AnsiPalette.resolveRenderedCellForeground(row, 2, isAtCursor = false, palette = eink)
        assertStrictGray("dimFg", dimFg)
        assertTrue(AnsiPalette.contrastRatio(dimFg, eink.defaultBg) >= 4.5)

        // Block element keeps raw monochrome luminance without contrast clamping
        row.codePoints[3] = 0x2588
        row.fgColors[3] = AnsiPalette.packRgb(220, 220, 220)
        row.bgColors[3] = AnsiPalette.SEMANTIC_DEFAULT_BG
        val blockFg = AnsiPalette.resolveRenderedCellForeground(row, 3, isAtCursor = false, palette = eink)
        assertStrictGray("blockFg", blockFg)
        assertEquals(AnsiPalette.packRgb(220, 220, 220), blockFg)
    }

    @Test
    fun `warm paper and aged parchment map have rich yellow warmth clear separation and adaptive ime capsules`() {
        val warm = TerminalPaletteRegistry.BOOK_PAPER_WARM
        val ivory = TerminalPaletteRegistry.BOOK_PAPER_IVORY

        assertEquals("Daolin Cream Paper", warm.displayName)
        assertEquals("Aged Parchment Map", ivory.displayName)

        fun rgb(argb: Int): Triple<Int, Int, Int> = Triple(
            (argb ushr 16) and 0xFF,
            (argb ushr 8) and 0xFF,
            argb and 0xFF
        )

        val (wr, wg, wb) = rgb(warm.defaultBg)
        val (ir, ig, ib) = rgb(ivory.defaultBg)
        assertTrue(wr > wg && wg > wb, "Warm paper must satisfy R > G > B ($wr,$wg,$wb)")
        assertTrue(wr - wb >= 38, "Warm paper must have yellow warmth R - B >= 38 (was ${wr - wb})")
        assertTrue(ir > ig && ig > ib, "Aged parchment must satisfy R > G > B ($ir,$ig,$ib)")
        assertTrue(ir - ib >= 38, "Aged parchment must have yellow warmth R - B >= 38 (was ${ir - ib})")

        val rgbDistance = abs(wr - ir) + abs(wg - ig) + abs(wb - ib)
        val lumDelta = AnsiPalette.relativeLuminance(warm.defaultBg) - AnsiPalette.relativeLuminance(ivory.defaultBg)
        assertTrue(rgbDistance >= 40, "Paper backgrounds must be clearly separated (RGB distance $rgbDistance)")
        assertTrue(lumDelta >= 0.08, "Warm paper must be distinctly brighter than aged parchment (delta $lumDelta)")

        val sharedAnsiSlots = (0 until 16).count { idx -> warm.ansi16[idx] == ivory.ansi16[idx] }
        assertEquals(0, sharedAnsiSlots, "Paper palettes must use distinct custom ANSI-16 colors")

        val legacyWhiteCapsule = 0xF5FAF6EC.toInt()
        assertNotEquals(legacyWhiteCapsule, warm.imePreview.background)
        assertNotEquals(legacyWhiteCapsule, ivory.imePreview.background)
        assertNotEquals(warm.imePreview.background, ivory.imePreview.background)

        val warmImeSurface = AnsiPalette.compositeOver(
            warm.imePreview.background,
            warm.defaultBg,
            (warm.imePreview.background ushr 24) and 0xFF
        )
        val ivoryImeSurface = AnsiPalette.compositeOver(
            ivory.imePreview.background,
            ivory.defaultBg,
            (ivory.imePreview.background ushr 24) and 0xFF
        )
        val (wir, wig, wib) = rgb(warmImeSurface)
        val (iir, iig, iib) = rgb(ivoryImeSurface)
        assertTrue(wir > wig && wig > wib, "Warm IME capsule surface must retain warm yellow tint")
        assertTrue(iir > iig && iig > iib, "Parchment IME capsule surface must retain warm yellow tint")
    }

    @Test
    fun `all palettes satisfy wcag contrast thresholds for fg bg cursor and ansi colors`() {
        for (spec in TerminalPaletteRegistry.allSpecs) {
            val fgBgRatio = AnsiPalette.contrastRatio(spec.defaultFg, spec.defaultBg)
            assertTrue(fgBgRatio >= 7.0, "${spec.id} fg/bg contrast $fgBgRatio < 7.0")

            if (spec.id == TerminalPaletteId.BOOK_PAPER_WARM) {
                assertTrue(fgBgRatio >= 10.0, "BOOK_PAPER_WARM fg/bg $fgBgRatio < 10.0")
            }
            if (spec.id == TerminalPaletteId.BOOK_PAPER_IVORY) {
                assertTrue(fgBgRatio >= 9.0, "BOOK_PAPER_IVORY fg/bg $fgBgRatio < 9.0")
            }

            val compositedCursor = AnsiPalette.compositeOver(spec.cursorColor, spec.defaultBg, spec.cursorAlpha)
            val cursorBgRatio = AnsiPalette.contrastRatio(compositedCursor, spec.defaultBg)
            val cursorTextRatio = AnsiPalette.contrastRatio(spec.cursorTextColor, compositedCursor)
            assertTrue(cursorBgRatio >= 4.5, "${spec.id} cursor/bg contrast $cursorBgRatio < 4.5")
            assertTrue(cursorTextRatio >= 4.5, "${spec.id} cursorText/cursor contrast $cursorTextRatio < 4.5")

            for (idx in 0 until 16) {
                assertEquals(spec.ansi16[idx], spec.colors256[idx])
                if (spec.isLight || (idx != 0 && idx != 8)) {
                    val ansiRatio = AnsiPalette.contrastRatio(spec.ansi16[idx], spec.defaultBg)
                    assertTrue(ansiRatio >= 4.5, "${spec.id} ansi[$idx] contrast $ansiRatio < 4.5")
                }
            }

            if (spec.isLight && !spec.isMonochrome) {
                for (idx in 16 until 256) {
                    val ratio = AnsiPalette.contrastRatio(spec.colors256[idx], spec.defaultBg)
                    assertTrue(ratio >= 3.0, "${spec.id} colors256[$idx] contrast $ratio < 3.0")
                }
            } else if (spec.isMonochrome) {
                val monoRow = TerminalRow(256)
                for (idx in 16 until 256) {
                    monoRow.codePoints[idx] = 'A'.code
                    monoRow.fgColors[idx] = AnsiPalette.indexedColorToken(idx)
                    monoRow.bgColors[idx] = AnsiPalette.SEMANTIC_DEFAULT_BG
                    val resolved = AnsiPalette.resolveRenderedCellForeground(
                        monoRow,
                        idx,
                        isAtCursor = false,
                        palette = spec
                    )
                    val ratio = AnsiPalette.contrastRatio(resolved, spec.defaultBg)
                    assertTrue(ratio >= 4.5, "${spec.id} rendered colors256[$idx] contrast $ratio < 4.5")
                }
            }

            val imeAlpha = (spec.imePreview.background ushr 24) and 0xFF
            val imeSurface = AnsiPalette.compositeOver(spec.imePreview.background, spec.defaultBg, imeAlpha)
            val imePrimaryRatio = AnsiPalette.contrastRatio(spec.imePreview.primaryText, imeSurface)
            val imeSubRatio = AnsiPalette.contrastRatio(spec.imePreview.secondaryText, imeSurface)
            assertTrue(imePrimaryRatio >= 7.0, "${spec.id} IME primary contrast $imePrimaryRatio < 7.0")
            assertTrue(imeSubRatio >= 4.5, "${spec.id} IME sub contrast $imeSubRatio < 4.5")
        }
    }

    @Test
    fun `flag inverse dim and explicit background contrast protection resolve cleanly`() {
        val warm = TerminalPaletteRegistry.BOOK_PAPER_WARM
        val dark = TerminalPaletteRegistry.CYBERDECK_DARK

        // 1. FLAG_INVERSE swaps default fg/bg tokens
        val invBgIsDefault = AnsiPalette.isCellBackgroundDefault(
            bgToken = AnsiPalette.SEMANTIC_DEFAULT_BG,
            fgToken = AnsiPalette.SEMANTIC_DEFAULT_FG,
            flags = AnsiPalette.FLAG_INVERSE
        )
        assertFalse(invBgIsDefault)
        assertEquals(
            warm.defaultFg,
            AnsiPalette.resolveCellBackgroundColor(
                fgToken = AnsiPalette.SEMANTIC_DEFAULT_FG,
                bgToken = AnsiPalette.SEMANTIC_DEFAULT_BG,
                flags = AnsiPalette.FLAG_INVERSE,
                palette = warm
            )
        )
        assertEquals(
            warm.defaultBg,
            AnsiPalette.resolveCellForegroundColor(
                fgToken = AnsiPalette.SEMANTIC_DEFAULT_FG,
                bgToken = AnsiPalette.SEMANTIC_DEFAULT_BG,
                flags = AnsiPalette.FLAG_INVERSE,
                isAtCursor = false,
                palette = warm
            )
        )

        // 2. FLAG_DIM blends against palette defaultBg on both light and dark palettes with >= 4.5:1 contrast
        for (spec in TerminalPaletteRegistry.allSpecs) {
            val dimmed = AnsiPalette.resolveCellForegroundColor(
                fgToken = AnsiPalette.SEMANTIC_DEFAULT_FG,
                bgToken = AnsiPalette.SEMANTIC_DEFAULT_BG,
                flags = AnsiPalette.FLAG_DIM,
                isAtCursor = false,
                palette = spec
            )
            assertNotEquals(spec.defaultFg, dimmed)
            val dimRatio = AnsiPalette.contrastRatio(dimmed, spec.defaultBg)
            assertTrue(dimRatio >= 4.5, "${spec.id} dimmed fg contrast $dimRatio < 4.5")
        }

        // 3. Explicit htop-like dark-on-dark semantic pair on light paper (\e[30;46m) auto-contrasts
        val row = TerminalRow(4)
        row.codePoints[0] = 'F'.code
        row.fgColors[0] = AnsiPalette.indexedColorToken(0)
        row.bgColors[0] = AnsiPalette.indexedColorToken(6)
        val resolvedFg = AnsiPalette.resolveRenderedCellForeground(
            row = row,
            col = 0,
            isAtCursor = false,
            palette = warm
        )
        val resolvedBg = AnsiPalette.resolveCellBackgroundColor(row.fgColors[0], row.bgColors[0], 0, warm)
        assertTrue(AnsiPalette.contrastRatio(resolvedFg, resolvedBg) >= 4.5)

        // 4. Block-element pixel art and TrueColor stay exact without auto-flip
        row.codePoints[1] = 0x2584 // LOWER HALF BLOCK
        row.fgColors[1] = AnsiPalette.indexedColorToken(0)
        row.bgColors[1] = AnsiPalette.indexedColorToken(6)
        val blockFg = AnsiPalette.resolveRenderedCellForeground(
            row = row,
            col = 1,
            isAtCursor = false,
            palette = warm
        )
        assertEquals(warm.ansi16[0], blockFg)

        val customTrueColor = AnsiPalette.packRgb(13, 17, 23)
        row.codePoints[2] = 'X'.code
        row.fgColors[2] = customTrueColor
        row.bgColors[2] = AnsiPalette.indexedColorToken(0)
        val trueFg = AnsiPalette.resolveRenderedCellForeground(
            row = row,
            col = 2,
            isAtCursor = false,
            palette = dark
        )
        assertEquals(customTrueColor, trueFg)
    }

    @Test
    fun `live palette hot swap re themes active screen and scrollback without black artifacts`() {
        val term = TerminalEmulator(initialCols = 40, initialRows = 4, maxScrollback = 50)

        // Push styled lines into scrollback (rows = 4 -> 7 lines push 3 lines into scrollback)
        term.processText("\u001B[31mSB_RED\u001B[0m plain\r\n")
        term.processText("\u001B[38;5;226mSB_256\u001B[0m \u001B[7mINV\u001B[0m\r\n")
        term.processText("\u001B[38;2;0;245;155mSB_TC\u001B[0m\r\n")
        term.processText("PAD_1\r\n")
        term.processText("PAD_2\r\n")
        term.processText("\u001B[48;2;13;17;23m\u001B[39mEXPLICIT_BG\u001B[0m\r\n")
        term.processText("\u001B[32mLIVE_GREEN\u001B[0m")

        assertEquals(3, term.activeBuffer.scrollbackSize)

        val dark = TerminalPaletteRegistry.CYBERDECK_DARK
        val warm = TerminalPaletteRegistry.BOOK_PAPER_WARM
        val ivory = TerminalPaletteRegistry.BOOK_PAPER_IVORY
        val gruvboxLight = TerminalPaletteRegistry.GRUVBOX_LIGHT
        val amber = TerminalPaletteRegistry.AMBER_PHOSPHOR

        // Scrollback row 0: "\u001B[31mSB_RED\u001B[0m plain"
        val sbRow0 = term.activeBuffer.getVisibleRow(0, term.activeBuffer.scrollbackSize)
        assertEquals("SB_RED plain", sbRow0.toPlainString())
        assertTrue(AnsiPalette.isDefaultBgToken(sbRow0.bgColors[0]))
        assertEquals(dark.ansi16[1], AnsiPalette.resolveForegroundColor(sbRow0.fgColors[0], dark))
        assertEquals(warm.ansi16[1], AnsiPalette.resolveForegroundColor(sbRow0.fgColors[0], warm))
        assertEquals(ivory.ansi16[1], AnsiPalette.resolveForegroundColor(sbRow0.fgColors[0], ivory))
        assertEquals(gruvboxLight.ansi16[1], AnsiPalette.resolveForegroundColor(sbRow0.fgColors[0], gruvboxLight))
        assertEquals(amber.ansi16[1], AnsiPalette.resolveForegroundColor(sbRow0.fgColors[0], amber))
        // Default background resolves to warm paper (#F0DFB8), never #0D1117
        val warmRowBg = AnsiPalette.resolveCellBackgroundColor(
            fgToken = sbRow0.fgColors[0],
            bgToken = sbRow0.bgColors[0],
            flags = 0,
            palette = warm
        )
        assertEquals(warm.defaultBg, warmRowBg)
        assertEquals(warm.defaultFg, AnsiPalette.resolveForegroundColor(sbRow0.fgColors[7], warm))

        // Scrollback row 1: 256-color index 226 + FLAG_INVERSE
        val sbRow1 = term.activeBuffer.getVisibleRow(1, term.activeBuffer.scrollbackSize)
        assertTrue(sbRow1.toPlainString().contains("SB_256"))
        val resolved226 = AnsiPalette.resolveForegroundColor(sbRow1.fgColors[0], warm)
        assertTrue(AnsiPalette.contrastRatio(resolved226, warm.defaultBg) >= 3.0)
        val invCol = sbRow1.toPlainString().indexOf("INV")
        val invBg = AnsiPalette.resolveCellBackgroundColor(
            fgToken = sbRow1.fgColors[invCol],
            bgToken = sbRow1.bgColors[invCol],
            flags = sbRow1.flags[invCol].toInt(),
            palette = warm
        )
        val invFg = AnsiPalette.resolveCellForegroundColor(
            fgToken = sbRow1.fgColors[invCol],
            bgToken = sbRow1.bgColors[invCol],
            flags = sbRow1.flags[invCol].toInt(),
            isAtCursor = false,
            palette = warm
        )
        assertEquals(warm.defaultFg, invBg)
        assertEquals(warm.defaultBg, invFg)

        // Scrollback row 2: TrueColor foreground 38;2;0;245;155 stays exact across hot swaps
        val sbRow2 = term.activeBuffer.getVisibleRow(2, term.activeBuffer.scrollbackSize)
        val expectedTrueFg = AnsiPalette.packRgb(0, 245, 155)
        assertEquals(expectedTrueFg, AnsiPalette.resolveForegroundColor(sbRow2.fgColors[0], dark))
        assertEquals(expectedTrueFg, AnsiPalette.resolveForegroundColor(sbRow2.fgColors[0], warm))

        // Live screen: explicit TrueColor #0D1117 bg (48;2;13;17;23) stays distinct from SEMANTIC_DEFAULT_BG
        val liveExplicitRow = term.activeBuffer.getVisibleRow(2, 0)
        assertEquals("EXPLICIT_BG", liveExplicitRow.toPlainString())
        assertFalse(AnsiPalette.isSemanticToken(liveExplicitRow.bgColors[0]))
        val explicitBgResolved = AnsiPalette.resolveBackgroundColor(liveExplicitRow.bgColors[0], warm)
        assertEquals(AnsiPalette.packRgb(13, 17, 23), explicitBgResolved)

        val liveGreenRow = term.activeBuffer.getVisibleRow(3, 0)
        assertEquals("LIVE_GREEN", liveGreenRow.toPlainString())
        assertEquals(warm.ansi16[2], AnsiPalette.resolveForegroundColor(liveGreenRow.fgColors[0], warm))
        assertEquals(ivory.ansi16[2], AnsiPalette.resolveForegroundColor(liveGreenRow.fgColors[0], ivory))
    }

    @Test
    fun `eink monochrome glyph render spec enforces 3 tier stroke and weight grading without breaking graphics`() {
        val mono = TerminalPaletteRegistry.EINK_MONOCHROME
        val textSizePx = 30f

        // Tier 1: Muted process text (#666666 TrueColor, SGR 2 DIM, Idx 8, gray ramp 244) -> thin FILL, no stroke
        val mutedHct = resolveEinkGlyphRenderSpec(
            codePoint = 's'.code,
            fgToken = AnsiPalette.packRgb(102, 102, 102),
            resolvedFgArgb = 0xFF666666.toInt(),
            effectiveFlags = 0,
            textSizePx = textSizePx
        )
        assertEquals(EinkGlyphTier.PROCESS_MUTED, mutedHct.tier)
        assertFalse(mutedHct.useFillAndStroke)
        assertEquals(0f, mutedHct.strokeWidthPx, 0.001f)
        assertFalse(mutedHct.useBoldTypeface)

        val mutedDim = resolveEinkGlyphRenderSpec(
            codePoint = 'd'.code,
            fgToken = AnsiPalette.SEMANTIC_DEFAULT_FG,
            resolvedFgArgb = 0xFF474747.toInt(),
            effectiveFlags = AnsiPalette.FLAG_DIM,
            textSizePx = textSizePx
        )
        assertEquals(EinkGlyphTier.PROCESS_MUTED, mutedDim.tier)
        assertEquals(0f, mutedDim.strokeWidthPx, 0.001f)

        val mutedIdx8 = resolveEinkGlyphRenderSpec(
            codePoint = 'c'.code,
            fgToken = AnsiPalette.indexedColorToken(8),
            resolvedFgArgb = mono.ansi16[8],
            effectiveFlags = 0,
            textSizePx = textSizePx
        )
        assertEquals(EinkGlyphTier.PROCESS_MUTED, mutedIdx8.tier)

        val mutedIdx244 = resolveEinkGlyphRenderSpec(
            codePoint = 'g'.code,
            fgToken = AnsiPalette.indexedColorToken(244),
            resolvedFgArgb = mono.colors256[244],
            effectiveFlags = 0,
            textSizePx = textSizePx
        )
        assertEquals(EinkGlyphTier.PROCESS_MUTED, mutedIdx244.tier)

        // Tier 2: Pure black body text & ANSI 7 standard foreground -> solid lead-type FILL_AND_STROKE
        val bodySpec = resolveEinkGlyphRenderSpec(
            codePoint = 'b'.code,
            fgToken = AnsiPalette.SEMANTIC_DEFAULT_FG,
            resolvedFgArgb = mono.defaultFg,
            effectiveFlags = 0,
            textSizePx = textSizePx
        )
        assertEquals(EinkGlyphTier.BODY_INK, bodySpec.tier)
        assertTrue(bodySpec.useFillAndStroke)
        assertFalse(bodySpec.useBoldTypeface)
        assertTrue(bodySpec.strokeWidthPx in 0.75f..1.15f)

        val ansi15Body = resolveEinkGlyphRenderSpec(
            codePoint = 'w'.code,
            fgToken = AnsiPalette.indexedColorToken(15),
            resolvedFgArgb = mono.ansi16[15],
            effectiveFlags = 0,
            textSizePx = textSizePx,
            palette = mono
        )
        assertEquals(EinkGlyphTier.BODY_INK, ansi15Body.tier)

        val ansi7Muted = resolveEinkGlyphRenderSpec(
            codePoint = 'w'.code,
            fgToken = AnsiPalette.indexedColorToken(7),
            resolvedFgArgb = mono.ansi16[7],
            effectiveFlags = 0,
            textSizePx = textSizePx,
            palette = mono
        )
        assertEquals(EinkGlyphTier.PROCESS_MUTED, ansi7Muted.tier)

        val ansi7Bold = resolveEinkGlyphRenderSpec(
            codePoint = 'H'.code,
            fgToken = AnsiPalette.indexedColorToken(7),
            resolvedFgArgb = mono.ansi16[7],
            effectiveFlags = AnsiPalette.FLAG_BOLD,
            textSizePx = textSizePx,
            palette = mono
        )
        assertEquals(EinkGlyphTier.BOLD_HEADING, ansi7Bold.tier)

        // Tier 3: Bold heading / emphasis -> BOLD typeface + fakeBold + heavier stroke than body text
        val boldSpec = resolveEinkGlyphRenderSpec(
            codePoint = 'H'.code,
            fgToken = AnsiPalette.SEMANTIC_DEFAULT_FG,
            resolvedFgArgb = mono.defaultFg,
            effectiveFlags = AnsiPalette.FLAG_BOLD,
            textSizePx = textSizePx
        )
        assertEquals(EinkGlyphTier.BOLD_HEADING, boldSpec.tier)
        assertTrue(boldSpec.useBoldTypeface)
        assertTrue(boldSpec.useFakeBold)
        assertTrue(boldSpec.useFillAndStroke)
        assertTrue(boldSpec.strokeWidthPx >= 1.12f)
        assertTrue(boldSpec.strokeWidthPx > bodySpec.strokeWidthPx)

        // Tier 0: Box-drawing, block elements, Braille, inverse, and cursor stay crisp FILL (0f stroke)
        for (cp in listOf('─'.code, '█'.code, '⠋'.code)) {
            val gfxSpec = resolveEinkGlyphRenderSpec(
                codePoint = cp,
                fgToken = AnsiPalette.SEMANTIC_DEFAULT_FG,
                resolvedFgArgb = mono.defaultFg,
                effectiveFlags = 0,
                textSizePx = textSizePx
            )
            assertEquals(EinkGlyphTier.INVERSE_OR_DECORATION, gfxSpec.tier)
            assertFalse(gfxSpec.useFillAndStroke)
            assertEquals(0f, gfxSpec.strokeWidthPx, 0.001f)
        }
        val inverseSpec = resolveEinkGlyphRenderSpec(
            codePoint = 'C'.code,
            fgToken = AnsiPalette.SEMANTIC_DEFAULT_FG,
            resolvedFgArgb = mono.cursorTextColor,
            effectiveFlags = AnsiPalette.FLAG_INVERSE or AnsiPalette.FLAG_BOLD,
            textSizePx = textSizePx
        )
        assertEquals(EinkGlyphTier.INVERSE_OR_DECORATION, inverseSpec.tier)
        assertFalse(inverseSpec.useFillAndStroke)
        assertFalse(inverseSpec.useBoldTypeface)

        // Bright TrueColor white (#FFFFFF), light gray (#E5E7EB), and colored heading (#58A6FF) from dark-mode CLIs
        // resolve to crisp dark ink (>= 9:1 contrast) and retain BODY_INK / BOLD_HEADING tiers rather than PROCESS_MUTED.
        val darkCliRow = TerminalRow(4)
        darkCliRow.codePoints[0] = 'W'.code
        darkCliRow.fgColors[0] = AnsiPalette.packRgb(255, 255, 255)
        darkCliRow.bgColors[0] = AnsiPalette.SEMANTIC_DEFAULT_BG
        val resolvedWhite = AnsiPalette.resolveRenderedCellForeground(darkCliRow, 0, isAtCursor = false, palette = mono)
        assertTrue(AnsiPalette.contrastRatio(resolvedWhite, mono.defaultBg) >= 9.0)
        val whiteBodySpec = resolveEinkGlyphRenderSpec(
            codePoint = 'W'.code,
            fgToken = darkCliRow.fgColors[0],
            resolvedFgArgb = resolvedWhite,
            effectiveFlags = 0,
            textSizePx = textSizePx
        )
        assertEquals(EinkGlyphTier.BODY_INK, whiteBodySpec.tier)
        assertTrue(whiteBodySpec.useFillAndStroke)

        darkCliRow.codePoints[1] = 'H'.code
        darkCliRow.fgColors[1] = AnsiPalette.packRgb(88, 166, 255)
        darkCliRow.bgColors[1] = AnsiPalette.SEMANTIC_DEFAULT_BG
        darkCliRow.flags[1] = AnsiPalette.FLAG_BOLD.toShort()
        val resolvedBlueHeading = AnsiPalette.resolveRenderedCellForeground(
            darkCliRow,
            1,
            isAtCursor = false,
            palette = mono
        )
        assertTrue(AnsiPalette.contrastRatio(resolvedBlueHeading, mono.defaultBg) >= 9.0)
        val blueBoldSpec = resolveEinkGlyphRenderSpec(
            codePoint = 'H'.code,
            fgToken = darkCliRow.fgColors[1],
            resolvedFgArgb = resolvedBlueHeading,
            effectiveFlags = AnsiPalette.FLAG_BOLD,
            textSizePx = textSizePx
        )
        assertEquals(EinkGlyphTier.BOLD_HEADING, blueBoldSpec.tier)
        assertTrue(blueBoldSpec.useBoldTypeface)
        assertTrue(blueBoldSpec.useFillAndStroke)

        // Slate cool-gray muted (#94A3B8) stays PROCESS_MUTED (0f stroke)
        val slateMutedSpec = resolveEinkGlyphRenderSpec(
            codePoint = 's'.code,
            fgToken = AnsiPalette.packRgb(148, 163, 184),
            resolvedFgArgb = 0xFF767676.toInt(),
            effectiveFlags = 0,
            textSizePx = textSizePx
        )
        assertEquals(EinkGlyphTier.PROCESS_MUTED, slateMutedSpec.tier)
        assertFalse(slateMutedSpec.useFillAndStroke)

        // Bold light text on an explicit dark background stays FILL (0f stroke) while preserving BOLD typeface
        val darkBgBoldSpec = resolveEinkGlyphRenderSpec(
            codePoint = 'B'.code,
            fgToken = AnsiPalette.packRgb(255, 255, 255),
            resolvedFgArgb = 0xFFFFFFFF.toInt(),
            effectiveFlags = AnsiPalette.FLAG_BOLD,
            textSizePx = textSizePx,
            resolvedBgArgb = 0xFF141414.toInt()
        )
        assertEquals(EinkGlyphTier.INVERSE_OR_DECORATION, darkBgBoldSpec.tier)
        assertFalse(darkBgBoldSpec.useFillAndStroke)
        assertTrue(darkBgBoldSpec.useBoldTypeface)
    }

    @Test
    fun `eink muted classification preserves non dim bold mid gray headings and cube color fidelity`() {
        val mono = TerminalPaletteRegistry.EINK_MONOCHROME
        val textSizePx = 30f

        // 1. Non-DIM bold slate (#94A3B8) stays BOLD_HEADING and clamps to >= 9:1 dark ink
        val slateBoldRow = TerminalRow(4)
        slateBoldRow.codePoints[0] = 'H'.code
        slateBoldRow.fgColors[0] = AnsiPalette.packRgb(148, 163, 184)
        slateBoldRow.bgColors[0] = AnsiPalette.SEMANTIC_DEFAULT_BG
        slateBoldRow.flags[0] = AnsiPalette.FLAG_BOLD.toShort()
        val resolvedBoldSlate = AnsiPalette.resolveRenderedCellForeground(
            row = slateBoldRow,
            col = 0,
            isAtCursor = false,
            palette = mono
        )
        assertTrue(AnsiPalette.contrastRatio(resolvedBoldSlate, mono.defaultBg) >= 9.0)
        assertFalse(
            AnsiPalette.isEinkMutedForeground(
                fgToken = slateBoldRow.fgColors[0],
                flags = AnsiPalette.FLAG_BOLD,
                palette = mono
            )
        )
        val boldSlateSpec = resolveEinkGlyphRenderSpec(
            codePoint = 'H'.code,
            fgToken = slateBoldRow.fgColors[0],
            resolvedFgArgb = resolvedBoldSlate,
            effectiveFlags = AnsiPalette.FLAG_BOLD,
            textSizePx = textSizePx,
            palette = mono
        )
        assertEquals(EinkGlyphTier.BOLD_HEADING, boldSlateSpec.tier)
        assertTrue(boldSlateSpec.useBoldTypeface)
        assertTrue(boldSlateSpec.useFillAndStroke)

        // 2. Bold + DIM slate (#94A3B8) remains PROCESS_MUTED
        assertTrue(
            AnsiPalette.isEinkMutedForeground(
                fgToken = slateBoldRow.fgColors[0],
                flags = AnsiPalette.FLAG_BOLD or AnsiPalette.FLAG_DIM,
                palette = mono
            )
        )
        val dimBoldSlateSpec = resolveEinkGlyphRenderSpec(
            codePoint = 's'.code,
            fgToken = slateBoldRow.fgColors[0],
            resolvedFgArgb = 0xFF666666.toInt(),
            effectiveFlags = AnsiPalette.FLAG_BOLD or AnsiPalette.FLAG_DIM,
            textSizePx = textSizePx,
            palette = mono
        )
        assertEquals(EinkGlyphTier.PROCESS_MUTED, dimBoldSlateSpec.tier)
        assertFalse(dimBoldSlateSpec.useFillAndStroke)

        // 3. EINK_MONOCHROME classifies indexed tokens via active palette.colors256:
        //    - ANSI 7 (0xFF4D4D4D) and mid-gray grayscale cube indices (e.g. 102 #878787, 67 -> #818181)
        //      keep the muted contrast floor (4.5 <= ratio < 9.0) instead of being clamped to 9:1
        //    - Bright/dark cube indices (e.g. 231 #FFFFFF, 46 -> #DCDCDC, 16 #000000) and bold cells
        //      clamp to >= 9:1 BODY_INK / BOLD_HEADING
        val cubeRow = TerminalRow(4)
        cubeRow.codePoints[0] = 'M'.code
        cubeRow.fgColors[0] = AnsiPalette.indexedColorToken(102)
        cubeRow.bgColors[0] = AnsiPalette.SEMANTIC_DEFAULT_BG
        val resolvedCubeMuted = AnsiPalette.resolveRenderedCellForeground(
            cubeRow,
            0,
            isAtCursor = false,
            palette = mono
        )
        val mutedRatio = AnsiPalette.contrastRatio(resolvedCubeMuted, mono.defaultBg)
        assertTrue(mutedRatio in 4.5..7.5, "Muted cube 102 should keep 4.5..7.5 contrast, got $mutedRatio")
        assertTrue(AnsiPalette.isEinkMutedForeground(cubeRow.fgColors[0], 0, mono))

        cubeRow.codePoints[1] = 'A'.code
        cubeRow.fgColors[1] = AnsiPalette.indexedColorToken(7)
        cubeRow.bgColors[1] = AnsiPalette.SEMANTIC_DEFAULT_BG
        val resolvedAnsi7 = AnsiPalette.resolveRenderedCellForeground(
            cubeRow,
            1,
            isAtCursor = false,
            palette = mono
        )
        assertEquals(mono.ansi16[7], resolvedAnsi7)
        assertTrue(AnsiPalette.isEinkMutedForeground(cubeRow.fgColors[1], 0, mono))
        assertFalse(AnsiPalette.isEinkMutedForeground(cubeRow.fgColors[1], AnsiPalette.FLAG_BOLD, mono))

        cubeRow.codePoints[2] = 'G'.code
        cubeRow.fgColors[2] = AnsiPalette.indexedColorToken(67)
        cubeRow.bgColors[2] = AnsiPalette.SEMANTIC_DEFAULT_BG
        val resolvedCube67 = AnsiPalette.resolveRenderedCellForeground(
            cubeRow,
            2,
            isAtCursor = false,
            palette = mono
        )
        val cube67Ratio = AnsiPalette.contrastRatio(resolvedCube67, mono.defaultBg)
        assertTrue(
            cube67Ratio >= 4.5 && cube67Ratio < 9.0,
            "Mid-gray cube 67 in EINK_MONOCHROME should keep muted contrast < 9:1, got $cube67Ratio"
        )
        assertTrue(AnsiPalette.isEinkMutedForeground(cubeRow.fgColors[2], 0, mono))

        cubeRow.codePoints[3] = 'B'.code
        cubeRow.fgColors[3] = AnsiPalette.indexedColorToken(231)
        cubeRow.bgColors[3] = AnsiPalette.SEMANTIC_DEFAULT_BG
        val resolvedCubeWhite = AnsiPalette.resolveRenderedCellForeground(
            cubeRow,
            3,
            isAtCursor = false,
            palette = mono
        )
        assertTrue(AnsiPalette.contrastRatio(resolvedCubeWhite, mono.defaultBg) >= 9.0)
        assertFalse(AnsiPalette.isEinkMutedForeground(cubeRow.fgColors[3], 0, mono))

        // 4. Non-monochrome palettes inspect palette.colors256[idx]
        val idx231 = AnsiPalette.indexedColorToken(231)
        assertFalse(AnsiPalette.isEinkMutedForeground(idx231, 0, TerminalPaletteRegistry.CYBERDECK_DARK))
        assertTrue(AnsiPalette.isEinkMutedForeground(idx231, 0, TerminalPaletteRegistry.GRUVBOX_LIGHT))
    }

    @Test
    fun `kaleido overprint palette stays 95 percent grayscale with high contrast semantic accents`() {
        val kaleido = TerminalPaletteRegistry.EINK_KALEIDO
        assertTrue(kaleido.isMonochrome)
        assertTrue(kaleido.isKaleidoAccent)
        assertEquals(0xFFFFFFFF.toInt(), kaleido.defaultBg)
        assertEquals(0xFF000000.toInt(), kaleido.defaultFg)
        assertFalse(TerminalPaletteRegistry.EINK_MONOCHROME.isKaleidoAccent)

        // Palette colors remain strictly neutral grayscale (R == G == B)
        for (idx in 0 until 256) {
            val c = kaleido.colors256[idx]
            val r = (c ushr 16) and 0xFF
            val g = (c ushr 8) and 0xFF
            val b = c and 0xFF
            assertEquals(r, g, "index $idx must stay neutral gray")
            assertEquals(g, b, "index $idx must stay neutral gray")
        }

        // Non-diff body cells stay crisp black on white even with colorful TrueColor foreground
        val row = TerminalRow(8)
        row.codePoints[0] = 'h'.code
        row.fgColors[0] = 0xFF1E90FF.toInt()
        val fg = AnsiPalette.resolveRenderedCellForeground(row, 0, isAtCursor = false, palette = kaleido)
        val r = (fg ushr 16) and 0xFF
        val g = (fg ushr 8) and 0xFF
        val b = fg and 0xFF
        assertTrue(r == g && g == b, "Non-diff body fg must stay monochrome gray")

        // All 3 Kaleido overprint inks satisfy >= 8.5:1 WCAG contrast on #FFFFFF white paper
        val white = 0xFFFFFFFF.toInt()
        assertTrue(AnsiPalette.contrastRatio(AnsiPalette.EINK_KALEIDO_RED, white) >= 8.5)
        assertTrue(AnsiPalette.contrastRatio(AnsiPalette.EINK_KALEIDO_GREEN, white) >= 8.5)
        assertTrue(AnsiPalette.contrastRatio(AnsiPalette.EINK_KALEIDO_BLUE, white) >= 8.5)
    }

    @Test
    fun `kaleido diff detector marks diff headers sidebars wrapped lines and skips non diffs`() {
        fun makeRow(text: String, fg: Int = AnsiPalette.SEMANTIC_DEFAULT_FG, wrapped: Boolean = false): TerminalRow {
            val row = TerminalRow(maxOf(text.length, 40))
            row.wrapped = wrapped
            text.forEachIndexed { idx, ch ->
                row.codePoints[idx] = ch.code
                row.fgColors[idx] = fg
            }
            return row
        }

        val greenIdx = AnsiPalette.indexedColorToken(2)
        val redIdx = AnsiPalette.indexedColorToken(1)
        val cyanIdx = AnsiPalette.indexedColorToken(6)

        val rows = listOf(
            makeRow("--- a/file.kt", redIdx),
            makeRow("+++ b/file.kt", greenIdx),
            makeRow("@@ -10,2 +10,3 @@ fun demo()", cyanIdx),
            makeRow("+val added = 1", greenIdx, wrapped = true),
            makeRow("wrapped_continuation_of_added()"),
            makeRow("-val removed = 0", redIdx),
            makeRow("  42 + boxed_add()", greenIdx),
            makeRow("  41 - boxed_del()", redIdx),
            makeRow("▎ bar_add()", greenIdx),
            makeRow("++i;"),
            makeRow("- plain markdown list item")
        )

        val detected = EinkDiffMarkerDetector.detectRows(rows)

        // Row 0: --- header
        assertEquals(EinkDiffKind.REMOVE, detected[0]?.kind)
        assertEquals(0, detected[0]?.markerStartCol)
        assertEquals(3, detected[0]?.markerEndColExcl)
        assertFalse(detected[0]!!.isMarkerCol(4))

        // Row 1: +++ header
        assertEquals(EinkDiffKind.ADD, detected[1]?.kind)
        assertEquals(3, detected[1]?.markerEndColExcl)

        // Row 2: @@ -10,2 +10,3 @@ hunk
        assertEquals(EinkDiffKind.HUNK, detected[2]?.kind)
        assertTrue(detected[2]!!.isMarkerCol(0))
        assertTrue(detected[2]!!.isMarkerCol(16))
        assertFalse(detected[2]!!.isMarkerCol(18)) // 'f' in "fun demo()" stays black

        // Row 3 & 4: + added and wrapped continuation
        assertEquals(EinkDiffKind.ADD, detected[3]?.kind)
        assertTrue(detected[3]!!.isMarkerCol(0))
        assertFalse(detected[3]!!.isMarkerCol(1))
        assertEquals(EinkDiffKind.ADD, detected[4]?.kind)
        assertTrue(detected[4]!!.drawSideBorder)
        assertFalse(detected[4]!!.isMarkerCol(0))

        // Row 5: - removed
        assertEquals(EinkDiffKind.REMOVE, detected[5]?.kind)
        assertTrue(detected[5]!!.isMarkerCol(0))

        // Row 6 & 7: agent numbered diffs
        assertEquals(EinkDiffKind.ADD, detected[6]?.kind)
        assertEquals(5, detected[6]?.markerStartCol)
        assertEquals(EinkDiffKind.REMOVE, detected[7]?.kind)
        assertEquals(5, detected[7]?.markerStartCol)

        // Row 8: thick bar ▎
        assertEquals(EinkDiffKind.ADD, detected[8]?.kind)
        assertTrue(detected[8]!!.isMarkerCol(0))
        assertFalse(detected[8]!!.isMarkerCol(2))

        // Row 9 & 10: C ++i and markdown list not misclassified as diff
        assertNull(detected[9])
        assertNull(detected[10])
    }

    @Test
    fun `kaleido palette preserves exact overprint inks for composited hct ui while clamping arbitrary truecolor`() {
        val kaleido = TerminalPaletteRegistry.EINK_KALEIDO
        val mono = TerminalPaletteRegistry.EINK_MONOCHROME
        val paper = AnsiPalette.SEMANTIC_DEFAULT_BG
        val surface = AnsiPalette.packRgb(238, 238, 238)

        fun testRow(cp: Int, fg: Int, bg: Int = paper, flags: Int = 0): TerminalRow {
            val row = TerminalRow(4)
            row.codePoints[0] = cp
            row.fgColors[0] = fg
            row.bgColors[0] = bg
            row.flags[0] = flags.toShort()
            return row
        }

        // Exact Kaleido overprint inks (tab badges & quota bar blocks) survive on light paper/surface
        assertEquals(
            AnsiPalette.EINK_KALEIDO_RED,
            AnsiPalette.resolveRenderedCellForeground(
                testRow('!'.code, AnsiPalette.EINK_KALEIDO_RED, flags = AnsiPalette.FLAG_BOLD),
                0,
                isAtCursor = false,
                palette = kaleido
            )
        )
        assertEquals(
            AnsiPalette.EINK_KALEIDO_GREEN,
            AnsiPalette.resolveRenderedCellForeground(
                testRow('✓'.code, AnsiPalette.EINK_KALEIDO_GREEN, bg = surface),
                0,
                isAtCursor = false,
                palette = kaleido
            )
        )
        assertEquals(
            AnsiPalette.EINK_KALEIDO_BLUE,
            AnsiPalette.resolveRenderedCellForeground(
                testRow('*'.code, AnsiPalette.EINK_KALEIDO_BLUE),
                0,
                isAtCursor = false,
                palette = kaleido
            )
        )
        assertEquals(
            AnsiPalette.EINK_KALEIDO_RED,
            AnsiPalette.resolveRenderedCellForeground(
                testRow('█'.code, AnsiPalette.EINK_KALEIDO_RED),
                0,
                isAtCursor = false,
                palette = kaleido
            )
        )

        // Monochrome palette still clamps those exact RGBs to neutral grayscale
        val monoRed = AnsiPalette.resolveRenderedCellForeground(
            testRow('!'.code, AnsiPalette.EINK_KALEIDO_RED),
            0,
            isAtCursor = false,
            palette = mono
        )
        assertEquals((monoRed ushr 16) and 0xFF, (monoRed ushr 8) and 0xFF)
        assertEquals((monoRed ushr 8) and 0xFF, monoRed and 0xFF)

        // Inverse / DIM / dark-bg / arbitrary TrueColor still clamp to grayscale in EINK_KALEIDO
        val invFg = AnsiPalette.resolveRenderedCellForeground(
            testRow('!'.code, AnsiPalette.EINK_KALEIDO_RED, flags = AnsiPalette.FLAG_INVERSE),
            0,
            isAtCursor = false,
            palette = kaleido
        )
        assertEquals((invFg ushr 16) and 0xFF, (invFg ushr 8) and 0xFF)

        val arbitraryFg = AnsiPalette.resolveRenderedCellForeground(
            testRow('x'.code, AnsiPalette.packRgb(255, 0, 0)),
            0,
            isAtCursor = false,
            palette = kaleido
        )
        assertEquals((arbitraryFg ushr 16) and 0xFF, (arbitraryFg ushr 8) and 0xFF)
        assertEquals((arbitraryFg ushr 8) and 0xFF, arbitraryFg and 0xFF)
    }

    @Test
    fun `kaleido diff detector handles uncolored doubles spaced line nums dark rgb bgs and wrapped hunks`() {
        fun makeRow(
            text: String,
            fg: Int = AnsiPalette.SEMANTIC_DEFAULT_FG,
            bg: Int = AnsiPalette.SEMANTIC_DEFAULT_BG,
            wrapped: Boolean = false
        ): TerminalRow {
            val row = TerminalRow(maxOf(text.length, 48))
            row.wrapped = wrapped
            text.forEachIndexed { idx, ch ->
                row.codePoints[idx] = ch.code
                row.fgColors[idx] = fg
                row.bgColors[idx] = bg
            }
            return row
        }

        val darkGreenBg = AnsiPalette.packRgb(18, 38, 30)
        val darkRedBg = AnsiPalette.packRgb(44, 22, 24)
        val cyanIdx = AnsiPalette.indexedColorToken(6)

        val rows = listOf(
            makeRow("--- old.txt"),
            makeRow("+++ new.txt"),
            makeRow("@@ -1,4 +1,4 @@ wrapped_hunk_hdr", fg = cyanIdx, wrapped = true),
            makeRow("continued_signature()"),
            makeRow("++counter;"),
            makeRow("--sql_comment"),
            makeRow("+tail_add"),
            makeRow("  42 │ + spaced_num_add()", bg = darkGreenBg),
            makeRow("  10  11 │ - dual_num_del()", bg = darkRedBg)
        )

        val detected = EinkDiffMarkerDetector.detectRows(rows)

        assertEquals(EinkDiffKind.REMOVE, detected[0]?.kind)
        assertEquals(3, detected[0]?.markerEndColExcl)
        assertEquals(EinkDiffKind.ADD, detected[1]?.kind)
        assertEquals(3, detected[1]?.markerEndColExcl)

        // Wrapped hunk continuation clears bg wash without adding gutter bar
        assertEquals(EinkDiffKind.HUNK, detected[2]?.kind)
        assertEquals(EinkDiffKind.HUNK, detected[3]?.kind)
        assertFalse(detected[3]!!.drawSideBorder)

        // Uncolored ++ / -- / +tail inside active hunk
        assertEquals(EinkDiffKind.ADD, detected[4]?.kind)
        assertTrue(detected[4]!!.isMarkerCol(0))
        assertFalse(detected[4]!!.isMarkerCol(1))
        assertEquals(EinkDiffKind.REMOVE, detected[5]?.kind)
        assertTrue(detected[5]!!.isMarkerCol(0))
        assertEquals(EinkDiffKind.ADD, detected[6]?.kind)

        // Spaced line numbers + dark RGB diff backgrounds (#12261E / #2C1618)
        assertEquals(EinkDiffKind.ADD, detected[7]?.kind)
        assertEquals(7, detected[7]?.markerStartCol)
        assertEquals(EinkDiffKind.REMOVE, detected[8]?.kind)
        assertEquals(11, detected[8]?.markerStartCol)
    }

    @Test
    fun `kaleido diff detector resets context after diff so banners stay monochrome`() {
        fun makeRow(text: String, fg: Int = AnsiPalette.SEMANTIC_DEFAULT_FG): TerminalRow {
            val row = TerminalRow(maxOf(text.length, 40))
            text.forEachIndexed { idx, ch ->
                row.codePoints[idx] = ch.code
                row.fgColors[idx] = fg
            }
            return row
        }

        val greenIdx = AnsiPalette.indexedColorToken(2)
        val rows = listOf(
            makeRow("+added_code()", fg = greenIdx),
            makeRow(""),
            makeRow("--- Results ---"),
            makeRow("+++ Summary +++")
        )
        val detected = EinkDiffMarkerDetector.detectRows(rows)
        assertEquals(EinkDiffKind.ADD, detected[0]?.kind)
        assertNull(detected[2])
        assertNull(detected[3])
    }

    @Test
    fun `light themes enforce hue preserving truecolor minimum contrast floor without breaking graphics or dark themes`() {
        fun renderCell(
            fg: Int,
            palette: TerminalPaletteSpec,
            bg: Int = AnsiPalette.SEMANTIC_DEFAULT_BG,
            flags: Int = 0,
            cp: Int = 'A'.code
        ): Int {
            val row = TerminalRow(1)
            row.codePoints[0] = cp
            row.fgColors[0] = fg
            row.bgColors[0] = bg
            row.flags[0] = flags.toShort()
            return AnsiPalette.resolveRenderedCellForeground(row, 0, isAtCursor = false, palette = palette)
        }

        fun rgb(argb: Int): Triple<Int, Int, Int> = Triple(
            (argb ushr 16) and 0xFF,
            (argb ushr 8) and 0xFF,
            argb and 0xFF
        )

        val coloredLightPalettes = TerminalPaletteRegistry.allSpecs.filter { it.isLight && !it.isMonochrome }
        assertEquals(8, coloredLightPalettes.size)

        val tnBody = AnsiPalette.packRgb(0xC0, 0xCA, 0xF5)
        val pureWhite = AnsiPalette.packRgb(0xFF, 0xFF, 0xFF)
        val tnSub = AnsiPalette.packRgb(0xA9, 0xB1, 0xD6)
        val tnMuted = AnsiPalette.packRgb(0x56, 0x5F, 0x89)

        // 1. All 8 colored light palettes clamp Tokyo Night body (#C0CAF5) and pure white (#FFFFFF)
        //    to crisp high-contrast ink while keeping #C0CAF5's blue tint intact.
        for (palette in coloredLightPalettes) {
            val resolvedBody = renderCell(tnBody, palette)
            val bodyRatio = AnsiPalette.contrastRatio(resolvedBody, palette.defaultBg)
            assertTrue(bodyRatio >= 6.5, "${palette.id} #C0CAF5 contrast $bodyRatio < 6.5")
            val (br, bgC, bb) = rgb(resolvedBody)
            assertTrue(bb > br && bb > bgC, "${palette.id} #C0CAF5 lost blue hue ($br,$bgC,$bb)")
            assertFalse(br == bgC && bgC == bb, "${palette.id} #C0CAF5 collapsed to gray")

            val resolvedWhite = renderCell(pureWhite, palette)
            val whiteRatio = AnsiPalette.contrastRatio(resolvedWhite, palette.defaultBg)
            assertTrue(whiteRatio >= 7.5, "${palette.id} #FFFFFF contrast $whiteRatio < 7.5")
        }

        val githubLight = TerminalPaletteRegistry.GITHUB_LIGHT
        val warmPaper = TerminalPaletteRegistry.BOOK_PAPER_WARM
        assertTrue(
            AnsiPalette.contrastRatio(renderCell(tnBody, githubLight), githubLight.defaultBg) >
                AnsiPalette.contrastRatio(renderCell(tnMuted, githubLight), githubLight.defaultBg)
        )
        assertTrue(
            AnsiPalette.contrastRatio(renderCell(tnBody, githubLight), githubLight.defaultBg) >
                AnsiPalette.contrastRatio(renderCell(tnSub, githubLight), githubLight.defaultBg)
        )

        // 2. Tokyo Night chromatic accents reach >= 4.5:1 while preserving dominant channel ordering
        val accents = listOf(
            AnsiPalette.packRgb(0x7A, 0xA2, 0xF7) to "blue",
            AnsiPalette.packRgb(0x7D, 0xCF, 0xFF) to "cyan",
            AnsiPalette.packRgb(0x9E, 0xCE, 0x6A) to "green",
            AnsiPalette.packRgb(0xE0, 0xAF, 0x68) to "yellow",
            AnsiPalette.packRgb(0xF7, 0x76, 0x8E) to "red",
            AnsiPalette.packRgb(0xBB, 0x9A, 0xF7) to "purple",
            AnsiPalette.packRgb(0xFF, 0x9E, 0x64) to "orange"
        )
        for (palette in listOf(warmPaper, githubLight)) {
            for ((accent, name) in accents) {
                val resolved = renderCell(accent, palette)
                val ratio = AnsiPalette.contrastRatio(resolved, palette.defaultBg)
                assertTrue(ratio >= 4.5, "${palette.id} $name contrast $ratio < 4.5")
                val (r, g, b) = rgb(resolved)
                when (name) {
                    "blue", "cyan" -> assertTrue(b > r && b > g, "${palette.id} $name hue broken ($r,$g,$b)")
                    "green" -> assertTrue(g > r && g > b, "${palette.id} $name hue broken ($r,$g,$b)")
                    "yellow", "orange" -> assertTrue(r > g && g > b, "${palette.id} $name hue broken ($r,$g,$b)")
                    "red" -> assertTrue(r > b && r > g, "${palette.id} $name hue broken ($r,$g,$b)")
                    "purple" -> assertTrue(b > r && r > g, "${palette.id} $name hue broken ($r,$g,$b)")
                }
            }
        }

        // 3. Already-legible GitHub Light TrueColor values on GITHUB_LIGHT remain 100% untouched
        val legibleGitHubColors = listOf(
            0xFF24292F.toInt(),
            0xFF0550AE.toInt(),
            0xFFCF222E.toInt(),
            0xFF116329.toInt(),
            0xFF8250DF.toInt(),
            0xFF953800.toInt(),
            0xFF57606A.toInt()
        )
        for (color in legibleGitHubColors) {
            assertEquals(color, renderCell(color, githubLight))
        }

        // 4. Explicit dark TrueColor background (#1E2030) on light paper keeps light fg and lifts dark fg
        val explicitDarkBg = AnsiPalette.packRgb(0x1E, 0x20, 0x30)
        assertEquals(tnBody, renderCell(tnBody, warmPaper, bg = explicitDarkBg))
        val darkBlueFg = AnsiPalette.packRgb(0x22, 0x26, 0x38)
        val liftedDarkFg = renderCell(darkBlueFg, warmPaper, bg = explicitDarkBg)
        assertTrue(AnsiPalette.contrastRatio(liftedDarkFg, explicitDarkBg) >= 4.5)
        val (lr, lg, lb) = rgb(liftedDarkFg)
        assertTrue(lb > lr && lb > lg, "Lifted dark-bg fg should keep blue bias ($lr,$lg,$lb)")

        // 5. FLAG_DIM on light paper stays >= 3.5:1 while remaining softer than non-dimmed text
        val tnCyan = AnsiPalette.packRgb(0x7D, 0xCF, 0xFF)
        for (fg in listOf(tnCyan, tnBody)) {
            val normal = renderCell(fg, warmPaper)
            val dimmed = renderCell(fg, warmPaper, flags = AnsiPalette.FLAG_DIM)
            val normalCr = AnsiPalette.contrastRatio(normal, warmPaper.defaultBg)
            val dimCr = AnsiPalette.contrastRatio(dimmed, warmPaper.defaultBg)
            assertTrue(dimCr >= 3.5, "Dimmed contrast $dimCr < 3.5")
            assertTrue(dimCr < normalCr, "Dimmed contrast $dimCr should be softer than normal $normalCr")
        }

        // 6. Block elements and fg == bg stay untouched on light paper
        assertEquals(tnBody, renderCell(tnBody, warmPaper, cp = 0x2588))
        assertEquals(tnCyan, renderCell(tnCyan, warmPaper, cp = 0x2584))
        assertEquals(tnBody, renderCell(tnBody, warmPaper, bg = tnBody))

        // 7. Dark palettes keep subtle dark TrueColor (#3B4261) completely untouched
        val subtleDark = AnsiPalette.packRgb(0x3B, 0x42, 0x61)
        assertEquals(subtleDark, renderCell(subtleDark, TerminalPaletteRegistry.CYBERDECK_DARK))
        assertEquals(subtleDark, renderCell(subtleDark, TerminalPaletteRegistry.TOKYO_NIGHT))

        // 8. Mid-tone explicit bg (#808080) where max contrast < 7.5 cleanly falls back to #000000
        val midGrayBg = AnsiPalette.packRgb(0x80, 0x80, 0x80)
        assertEquals(0xFF000000.toInt(), renderCell(pureWhite, warmPaper, bg = midGrayBg))
    }
}
