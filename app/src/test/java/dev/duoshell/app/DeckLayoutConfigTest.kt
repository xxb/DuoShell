/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app

import dev.duoime.engine.lite.LiteEngineSnapshot
import dev.duoime.engine.lite.LiteSchemaMode
import dev.duoshell.app.deck.DeckLayoutConfig
import dev.duoshell.app.deck.KeySpec
import dev.duoshell.app.deck.T9SubPanel
import dev.duoshell.app.deck.T9SymbolCategory
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.settings.DeckHandMode
import dev.duoshell.app.settings.SettingsJson
import dev.duoshell.app.ssh.SshKeyGenerator
import dev.duoshell.app.ui.components.ModifierIndicatorState
import dev.duoshell.app.ui.components.T9GridGeometrySpec
import dev.duoshell.app.ui.components.T9_LEFT_RAIL_SYMBOLS
import dev.duoshell.app.ui.components.buildHitCells
import dev.duoshell.app.ui.components.buildT9PanelSymbolKeySpec
import dev.duoshell.app.ui.components.defersPrimaryToTapRelease
import dev.duoshell.app.ui.components.resolveExpandedSyllableChipHeightDp
import dev.duoshell.app.ui.components.resolveKeyDisplayLabel
import dev.duoshell.app.ui.components.resolveKeyHintLabel
import dev.duoshell.app.ui.components.resolveKeycapColors
import dev.duoshell.app.ui.components.resolveT9CategorySymbols
import dev.duoshell.app.ui.components.resolveT9HiddenLeftColumnRowCount
import dev.duoshell.app.ui.components.resolveT9LeftColumnSlotDp
import dev.duoshell.app.ui.components.resolveT9TopThreeRowsFraction
import dev.duoshell.app.ui.theme.CyberColors
import java.io.File
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeckLayoutConfigTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `default_deck json enforces 6x5 dedicated number-row matrices restrained rootshell palette and symmetric 2x3 clusters`() {
        val projectRoot = sequenceOf(File("."), File(".."))
            .map { it.canonicalFile }
            .first { File(it, "shared/src/commonMain/assets/layouts/default_deck.json").exists() }
        val raw = File(projectRoot, "shared/src/commonMain/assets/layouts/default_deck.json").readText(Charsets.UTF_8)
        val config = json.decodeFromString<DeckLayoutConfig>(raw)

        // 1. Symmetric Left & Right Upper 2x3 Clusters (zero static rainbow accent_* styles!)
        assertEquals("leftAux must have 2 rows", 2, config.leftAux.size)
        assertEquals(
            listOf("SPECIAL:ESCAPE", "SPECIAL:PAGE_UP", "PASTE_CLIPBOARD"),
            config.leftAux[0].map { it.action }
        )
        assertEquals("PgUp", config.leftAux[0][1].label)
        assertEquals("上翻", config.leftAux[0][1].subLabel)
        assertTrue(config.leftAux[0][1].repeatable)
        assertEquals("CTRL_CHAR:v", config.leftAux[0][2].swipeUpAction)
        assertEquals(
            listOf("SPECIAL:TAB", "SPECIAL:PAGE_DOWN", "CTRL_CHAR:b"),
            config.leftAux[1].map { it.action }
        )
        assertEquals("PgDn", config.leftAux[1][1].label)
        assertEquals("下翻", config.leftAux[1][1].subLabel)
        assertTrue(config.leftAux[1][1].repeatable)
        assertEquals("SPECIAL:SHIFT_TAB", config.leftAux[1][0].swipeUpAction)
        for (spec in config.leftAux.flatten() + config.rightAux.flatten()) {
            assertFalse(
                "Aux key ${spec.label} must not use static neon accent_* style (${spec.style})",
                spec.style.startsWith("accent_")
            )
            val idleColors = resolveKeycapColors(spec, isPressed = false, modifiers = ModifierIndicatorState())
            assertFalse("Idle aux key ${spec.label} must never appear selected/highlighted", idleColors.isSelected)
            assertEquals(
                "Idle aux key ${spec.label} must use muted KeyFunction fill",
                CyberColors.KeyFunction,
                idleColors.fill
            )
        }

        // Verify rootshell-style active state inversion ONLY when Fn / Modifier / Chinese mode is active
        val fnActiveColors = resolveKeycapColors(
            config.leftBase[5][1],
            isPressed = false,
            modifiers = ModifierIndicatorState(fnActive = true)
        )
        assertTrue(fnActiveColors.isSelected)
        assertEquals(CyberColors.KeySelected, fnActiveColors.fill)
        assertEquals(CyberColors.KeySelectedInk, fnActiveColors.mainText)

        val ctrlLockedColors = resolveKeycapColors(
            config.leftBase[5][0],
            isPressed = false,
            modifiers = ModifierIndicatorState(ctrlActive = true, ctrlLocked = true)
        )
        assertTrue(ctrlLockedColors.isSelected)
        assertTrue(ctrlLockedColors.showLockBar)

        assertEquals("rightAux must have 2 rows", 2, config.rightAux.size)
        assertEquals(
            listOf("TOGGLE_LANG", "SPECIAL:UP", "SOFT_NEWLINE"),
            config.rightAux[0].map { it.action }
        )
        assertEquals("NL", config.rightAux[0][2].label)
        assertEquals("^J", config.rightAux[0][2].subLabel)
        assertTrue(config.rightAux[0][1].repeatable)
        assertTrue(config.rightAux[0][2].repeatable)
        assertEquals(
            listOf("SPECIAL:LEFT", "SPECIAL:DOWN", "SPECIAL:RIGHT"),
            config.rightAux[1].map { it.action }
        )
        assertTrue(config.rightAux[1].all { it.repeatable })

        // 2. All four 6x5 thumb matrices span 6 rows x 5 columns
        for ((layerName, matrix) in listOf(
            "leftBase" to config.leftBase,
            "leftFn" to config.resolvedLeftFn,
            "rightBase" to config.rightBase,
            "rightFn" to config.resolvedRightFn
        )) {
            assertEquals("$layerName must have 6 rows", 6, matrix.size)
            for ((rIdx, row) in matrix.withIndex()) {
                val spanSum = row.sumOf { it.span }
                assertEquals("$layerName row $rIdx must span 5 ortholinear columns", 5, spanSum)
            }
        }

        // 3. Row 0 top symbol row (Greek swipe-ups) + Row 1 dedicated number row (①..⑩ swipe-ups) + 26-letter symbol swipe-ups
        assertEquals(listOf("RAW:~", "RAW:@", "RAW:/", "RAW:-", "RAW:_"), config.leftBase[0].map { it.action })
        assertEquals(listOf("RAW:α", "RAW:β", "RAW:γ", "RAW:δ", "RAW:ε"), config.leftBase[0].map { it.swipeUpAction })
        assertEquals(listOf("RAW:=", "RAW:|", "RAW:;", "RAW:'", "RAW:\""), config.rightBase[0].map { it.action })
        assertEquals(listOf("RAW:θ", "RAW:λ", "RAW:μ", "RAW:π", "RAW:ω"), config.rightBase[0].map { it.swipeUpAction })
        assertEquals(";", config.rightBase[0][2].label)
        assertEquals("μ", config.rightBase[0][2].subLabel)
        assertEquals("μ", config.rightBase[0][2].swipeUpLabel)
        assertEquals(listOf("RAW:1", "RAW:2", "RAW:3", "RAW:4", "RAW:5"), config.leftBase[1].map { it.action })
        assertEquals(listOf("RAW:①", "RAW:②", "RAW:③", "RAW:④", "RAW:⑤"), config.leftBase[1].map { it.swipeUpAction })
        assertEquals(listOf("RAW:6", "RAW:7", "RAW:8", "RAW:9", "RAW:0"), config.rightBase[1].map { it.action })
        assertEquals(listOf("RAW:⑥", "RAW:⑦", "RAW:⑧", "RAW:⑨", "RAW:⑩"), config.rightBase[1].map { it.swipeUpAction })
        assertEquals(listOf("CHAR:q", "CHAR:w", "CHAR:e", "CHAR:r", "CHAR:t"), config.leftBase[2].map { it.action })
        assertEquals(listOf("RAW:!", "RAW:@", "RAW:#", "RAW:$", "RAW:%"), config.leftBase[2].map { it.swipeUpAction })
        assertEquals(listOf("CHAR:y", "CHAR:u", "CHAR:i", "CHAR:o", "CHAR:p"), config.rightBase[2].map { it.action })
        assertEquals(listOf("RAW:^", "RAW:&", "RAW:*", "RAW:(", "RAW:)"), config.rightBase[2].map { it.swipeUpAction })
        assertEquals(listOf("RAW:~", "RAW:-", "RAW:_", "RAW:=", "RAW:+"), config.leftBase[3].map { it.swipeUpAction })
        assertEquals(listOf("CHAR:h", "CHAR:j", "CHAR:k", "CHAR:l", "RAW::"), config.rightBase[3].map { it.action })
        assertEquals(listOf("RAW:'", "RAW:\"", "RAW:[", "RAW:]", "RAW:;"), config.rightBase[3].map { it.swipeUpAction })
        assertEquals(":", config.rightBase[3][4].label)
        assertEquals(";", config.rightBase[3][4].subLabel)
        assertEquals(";", config.rightBase[3][4].swipeUpLabel)
        assertEquals(listOf("MOD_SHIFT", "CHAR:z", "CHAR:x", "CHAR:c", "CHAR:v"), config.leftBase[4].map { it.action })
        assertEquals(listOf("", "RAW:`", "RAW:\\", "RAW:/", "RAW:|"), config.leftBase[4].map { it.swipeUpAction })
        assertEquals("MOD_SHIFT", config.resolvedLeftFn[4].first().action)
        assertEquals(listOf("CHAR:b", "CHAR:n", "CHAR:m", "CHAR:,", "CHAR:."), config.rightBase[4].map { it.action })
        assertEquals(listOf("RAW:?", "RAW:{", "RAW:}", "RAW:<", "RAW:>"), config.rightBase[4].map { it.swipeUpAction })

        val baseLetters = (config.leftBase.flatten() + config.rightBase.flatten())
            .filter { it.action.startsWith("CHAR:") && it.action.removePrefix("CHAR:").first().isLetter() }
        assertEquals("All 26 English letters must exist on Base layer", 26, baseLetters.size)
        assertEquals(
            "Every Base letter must have a distinct non-empty symbol swipeUpAction",
            26,
            baseLetters.map { it.swipeUpAction }.filter { it.startsWith("RAW:") }.toSet().size
        )
        assertTrue(
            "Every Base letter must display its swipeUpLabel in subLabel",
            baseLetters.all { it.subLabel.isNotEmpty() && it.subLabel == it.swipeUpLabel }
        )

        // 4. Row 5 bottom-left Ctrl(⌃) + Fn(F/符) + Alt(⌥) + SPACE(x2) across Base and Fn
        for (leftRow5 in listOf(config.leftBase[5], config.resolvedLeftFn[5])) {
            assertEquals(listOf("MOD_CTRL", "TOGGLE_FN", "MOD_ALT", "SPACE"), leftRow5.map { it.action })
            assertEquals(listOf("⌃", "F/符", "⌥", ""), leftRow5.map { it.subLabel })
            assertEquals(2, leftRow5.last().span)
        }

        // 5. Row 5 bottom-right SPACE(x2) + ⌫(BACKSPACE, repeatable) + ⏎(ENTER x2, understated enter style) across Base and Fn
        for (rightRow5 in listOf(config.rightBase[5], config.resolvedRightFn[5])) {
            assertEquals(listOf("SPACE", "BACKSPACE", "ENTER"), rightRow5.map { it.action })
            assertEquals("⌫", rightRow5[1].label)
            assertEquals("SPECIAL:DELETE", rightRow5[1].swipeUpAction)
            assertTrue(rightRow5[1].repeatable)
            assertEquals("NL", rightRow5[2].subLabel)
            assertEquals("NL", rightRow5[2].swipeUpLabel)
            assertEquals("SOFT_NEWLINE", rightRow5[2].swipeUpAction)
            assertEquals("enter", rightRow5[2].style)
            assertEquals(2, rightRow5.first().span)
            assertEquals(2, rightRow5.last().span)
        }

        // 6. Fn layer provides F1..F10 directly on Row 0 (F11/F12 on flick), 1..0 on Row 1, and all coding symbols
        assertEquals(
            listOf("SPECIAL:F1", "SPECIAL:F2", "SPECIAL:F3", "SPECIAL:F4", "SPECIAL:F5"),
            config.resolvedLeftFn[0].map { it.action }
        )
        assertEquals(
            listOf("SPECIAL:F6", "SPECIAL:F7", "SPECIAL:F8", "SPECIAL:F9", "SPECIAL:F10"),
            config.resolvedRightFn[0].map { it.action }
        )
        assertEquals(listOf("1", "2", "3", "4", "5"), config.resolvedLeftFn[1].map { it.label })
        assertEquals(listOf("6", "7", "8", "9", "0"), config.resolvedRightFn[1].map { it.label })
        assertEquals(
            listOf("RAW:<", "RAW:>"),
            config.resolvedLeftFn[4].takeLast(2).map { it.action }
        )
        assertEquals(
            listOf("RAW:%", "RAW:,", "RAW:.", "RAW:;", "SPECIAL:DELETE"),
            config.resolvedRightFn[4].map { it.action }
        )
        assertEquals(
            listOf("%", ",", ".", ";", "Del"),
            config.resolvedRightFn[4].map { it.label }
        )
        assertEquals(
            listOf("^", "!", "#", "$", ""),
            config.resolvedRightFn[4].map { it.subLabel }
        )
        assertEquals(
            listOf("^", "!", "#", "$", ""),
            config.resolvedRightFn[4].map { it.swipeUpLabel }
        )
        assertEquals(
            listOf("RAW:^", "RAW:!", "RAW:#", "RAW:$", ""),
            config.resolvedRightFn[4].map { it.swipeUpAction }
        )
        val allFnActions = (config.resolvedLeftFn.flatten() + config.resolvedRightFn.flatten()).map { it.action }.toSet()
        for (sym in listOf("%", ",", ".", ";", "<", ">", "-", "_", "=", "+", "(", ")", "[", "]", "{", "}", "|", "\\", "~", "`", "'", "\"")) {
            assertTrue("Missing symbol $sym in Fn layers", "RAW:$sym" in allFnActions)
        }

        // 7. Merged One-Handed Deck Layout: 2x6 upper aux + 10x6 full ortholinear Base & Fn with coalesced 4-col SPACE
        assertEquals("mergedAux must have 2 rows", 2, config.mergedAux.size)
        assertEquals(6, config.mergedAux[0].sumOf { it.span })
        assertEquals(6, config.mergedAux[1].sumOf { it.span })
        assertEquals(
            listOf("SPECIAL:ESCAPE", "SPECIAL:PAGE_UP", "PASTE_CLIPBOARD", "TOGGLE_LANG", "SPECIAL:UP", "SOFT_NEWLINE"),
            config.mergedAux[0].map { it.action }
        )
        assertEquals("NL", config.mergedAux[0][5].label)
        assertEquals("^J", config.mergedAux[0][5].subLabel)
        assertEquals(
            listOf("SPECIAL:TAB", "SPECIAL:PAGE_DOWN", "CTRL_CHAR:b", "SPECIAL:LEFT", "SPECIAL:DOWN", "SPECIAL:RIGHT"),
            config.mergedAux[1].map { it.action }
        )

        for ((mergedName, matrix) in listOf("mergedBase" to config.mergedBase, "mergedFn" to config.mergedFn)) {
            assertEquals("$mergedName must have 6 rows", 6, matrix.size)
            for ((rIdx, row) in matrix.withIndex()) {
                assertEquals("$mergedName row $rIdx must span 10 ortholinear columns", 10, row.sumOf { it.span })
            }
            val bottomRow = matrix[5]
            assertEquals(
                listOf("MOD_CTRL", "TOGGLE_FN", "MOD_ALT", "SPACE", "BACKSPACE", "ENTER"),
                bottomRow.map { it.action }
            )
            assertEquals(
                "Adjacent split SPACE(2)+SPACE(2) must coalesce into a single 4-column SPACE bar",
                listOf(1, 1, 1, 4, 1, 2),
                bottomRow.map { it.span }
            )
        }
        assertEquals(
            listOf("CHAR:q", "CHAR:w", "CHAR:e", "CHAR:r", "CHAR:t", "CHAR:y", "CHAR:u", "CHAR:i", "CHAR:o", "CHAR:p"),
            config.mergedBase[2].map { it.action }
        )
        assertEquals(";", config.mergedBase[0][7].label)
        assertEquals("μ", config.mergedBase[0][7].subLabel)
        assertEquals("RAW:;", config.mergedBase[0][7].action)
        assertEquals("RAW:μ", config.mergedBase[0][7].swipeUpAction)
        assertEquals(":", config.mergedBase[3][9].label)
        assertEquals(";", config.mergedBase[3][9].subLabel)
        assertEquals("RAW::", config.mergedBase[3][9].action)
        assertEquals(";", config.mergedBase[3][9].swipeUpLabel)
        assertEquals("RAW:;", config.mergedBase[3][9].swipeUpAction)
        assertEquals("NL", config.mergedBase[5][5].subLabel)
        assertEquals("NL", config.mergedBase[5][5].swipeUpLabel)
        assertEquals("NL", config.mergedFn[5][5].subLabel)
        assertEquals("NL", config.mergedFn[5][5].swipeUpLabel)
        assertEquals(
            listOf("MOD_SHIFT", "CHAR:z", "CHAR:x", "CHAR:c", "CHAR:v", "CHAR:b", "CHAR:n", "CHAR:m", "CHAR:,", "CHAR:."),
            config.mergedBase[4].map { it.action }
        )
        assertEquals(
            listOf("MOD_SHIFT", "RAW:(", "RAW:)", "RAW:<", "RAW:>", "RAW:%", "RAW:,", "RAW:.", "RAW:;", "SPECIAL:DELETE"),
            config.mergedFn[4].map { it.action }
        )
        val mergedFnActions = config.mergedFn.flatten().map { it.action }.toSet()
        for (requiredFnAction in listOf("RAW:,", "RAW:.", "RAW:;", "RAW:%", "SPECIAL:DELETE")) {
            assertTrue("mergedFn must contain $requiredFnAction", requiredFnAction in mergedFnActions)
        }

        // 8. 95/95 printable ASCII (0x20..0x7E) reachability in one-handed English (mergedBase + mergedFn)
        val all95PrintableAscii = (0x20..0x7E).map { it.toChar() }.toSet()
        assertEquals(95, all95PrintableAscii.size)
        val hasOneHandedShift = config.mergedBase.flatten().any { it.action == "MOD_SHIFT" }
        val reachableOneHandedEnglishAscii = buildSet {
            for (spec in config.mergedBase.flatten() + config.mergedFn.flatten()) {
                if (spec.action == "SPACE") add(' ')
                for (act in listOf(spec.action, spec.swipeUpAction)) {
                    when {
                        act.startsWith("CHAR:") -> {
                            val ch = act.removePrefix("CHAR:").singleOrNull()
                            if (ch != null && ch.code in 0x20..0x7E) {
                                add(ch)
                                if (hasOneHandedShift && ch.isLetter()) add(ch.uppercaseChar())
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
            "One-handed English (mergedBase + mergedFn) must reach all 95 printable ASCII chars (0x20..0x7E)",
            all95PrintableAscii,
            reachableOneHandedEnglishAscii
        )
    }

    @Test
    fun `ssh ed25519 keypair generation produces valid openssh key material loadable by jsch`() {
        val kp = SshKeyGenerator.generateKeyPair("unit-test")
        assertTrue(kp.privateKeyPem.startsWith("-----BEGIN OPENSSH PRIVATE KEY-----"))
        assertTrue(kp.publicKeyAuthorizedLine.startsWith("ssh-ed25519 "))
        assertTrue(kp.publicKeyAuthorizedLine.endsWith("unit-test"))

        val jsch = com.jcraft.jsch.JSch()
        jsch.addIdentity(
            "unit-test-ed25519",
            kp.privateKeyPem.toByteArray(Charsets.UTF_8),
            null,
            null
        )
        assertEquals(1, jsch.identityNames.size)
    }

    @Test
    fun `one-handed Chinese T9 5x4 grid and smart English QWERTY auto-switching enforce ergonomic invariants`() {
        val projectRoot = sequenceOf(File("."), File(".."))
            .map { it.canonicalFile }
            .first { File(it, "shared/src/commonMain/assets/layouts/default_deck.json").exists() }
        val raw = File(projectRoot, "shared/src/commonMain/assets/layouts/default_deck.json").readText(Charsets.UTF_8)
        val config = json.decodeFromString<DeckLayoutConfig>(raw)

        val t9 = config.oneHandedChineseT9
        assertEquals("One-handed T9 grid must have 4 rows", 4, t9.size)
        assertEquals(listOf(5, 5, 5, 3), t9.map { it.size })
        assertEquals(listOf(1, 1, 2), t9[3].map { it.span })
        assertEquals(2, t9[2][4].rowSpan)
        assertTrue(t9.flatten().none { it.label == "重输" || it.action == "CLEAR_PREEDIT" })
        assertTrue(t9.flatten().none { it.label == "Fn" || it.action == "TOGGLE_FN" })

        // Verify 5x4 streamlined WeType-aligned key matrix labels
        assertEquals(listOf("，", "/", "ABC", "DEF", "⌫"), t9[0].map { it.label })
        assertEquals(listOf("。", "GHI", "JKL", "MNO", "\""), t9[1].map { it.label })
        assertEquals(listOf("、", "PQRS", "TUV", "WXYZ", "⏎"), t9[2].map { it.label })
        assertEquals(listOf("符号", "123", "␣"), t9[3].map { it.label })
        assertTrue("Center key 5 JKL must carry tactile homing bar", t9[1][2].homing)

        // Verify Col 0 (left symbol column): ，, 。, 、, 符号
        val keyComma = t9[0][0]
        assertEquals("T9_PUNCT:,", keyComma.action)
        assertEquals("；", keyComma.swipeUpLabel)
        assertEquals("T9_PUNCT:;", keyComma.swipeUpAction)
        assertEquals("：", keyComma.swipeDownLabel)
        assertEquals("T9_PUNCT::", keyComma.swipeDownAction)
        assertEquals("punctuation", keyComma.style)
        assertTrue(keyComma.defersPrimaryToTapRelease(swipeUpEnabled = true))

        val keyPeriod = t9[1][0]
        assertEquals("T9_PUNCT:.", keyPeriod.action)
        assertEquals("！", keyPeriod.swipeUpLabel)
        assertEquals("T9_PUNCT:!", keyPeriod.swipeUpAction)
        assertEquals(".", keyPeriod.swipeDownLabel)
        assertEquals("ASCII_SYMBOL:.", keyPeriod.swipeDownAction)
        assertEquals("punctuation", keyPeriod.style)

        val keyDunhao = t9[2][0]
        assertEquals("RAW:、", keyDunhao.action)
        assertEquals("@", keyDunhao.swipeUpLabel)
        assertEquals("ASCII_SYMBOL:@", keyDunhao.swipeUpAction)
        assertEquals("-", keyDunhao.swipeDownLabel)
        assertEquals("ASCII_SYMBOL:-", keyDunhao.swipeDownAction)
        assertEquals("punctuation", keyDunhao.style)

        val keySymbol = t9[3][0]
        assertEquals("OPEN_T9_SYMBOL_PANEL", keySymbol.action)
        assertEquals("layer", keySymbol.style)
        assertFalse(keySymbol.defersPrimaryToTapRelease(swipeUpEnabled = true))

        // Verify [0][1] T9_KEY_1: idle '/' vs pre-edit '分词', up '1', down '？' (intentional T9_PUNCT:? placement)
        val key1 = t9[0][1]
        assertEquals("T9_KEY_1", key1.action)
        assertEquals("1", key1.swipeUpLabel)
        assertEquals("T9_LITERAL:1", key1.swipeUpAction)
        assertEquals("？", key1.swipeDownLabel)
        assertEquals("T9_PUNCT:?", key1.swipeDownAction)
        assertEquals("t9_digit", key1.style)
        assertTrue(key1.defersPrimaryToTapRelease(swipeUpEnabled = true))
        assertFalse(key1.defersPrimaryToTapRelease(swipeUpEnabled = false))
        assertEquals(
            "/",
            resolveKeyDisplayLabel(
                key1,
                ModifierIndicatorState(isChineseMode = true, hasChinesePreEdit = false)
            )
        )
        assertEquals(
            "分词",
            resolveKeyDisplayLabel(
                key1,
                ModifierIndicatorState(isChineseMode = true, hasChinesePreEdit = true)
            )
        )
        assertEquals(
            1,
            t9.flatten().count { it.swipeDownAction == "T9_PUNCT:?" && it.action == "T9_KEY_1" }
        )

        // Core 2..9 keys carry only upward numeric flicks (no down-swipe clutter during fast Pinyin)
        val digitKeys = listOf(t9[0][2], t9[0][3], t9[1][1], t9[1][2], t9[1][3], t9[2][1], t9[2][2], t9[2][3])
        assertTrue(digitKeys.all { it.swipeDownAction.isEmpty() && it.swipeDownLabel.isEmpty() })

        // Verify Col 4 (right thumb column): ⌫/Del, "/'/`, and 2-row ⏎/NL
        val keyBksp = t9[0][4]
        assertEquals("BACKSPACE", keyBksp.action)
        assertEquals("SPECIAL:DELETE", keyBksp.swipeUpAction)
        assertTrue(keyBksp.repeatable)

        val keyQuotes = t9[1][4]
        assertEquals("\"", keyQuotes.label)
        assertEquals("'", keyQuotes.subLabel)
        assertEquals("ASCII_SYMBOL:\"", keyQuotes.action)
        assertEquals("'", keyQuotes.swipeUpLabel)
        assertEquals("ASCII_SYMBOL:'", keyQuotes.swipeUpAction)
        assertEquals("`", keyQuotes.swipeDownLabel)
        assertEquals("ASCII_SYMBOL:`", keyQuotes.swipeDownAction)
        assertEquals("punctuation", keyQuotes.style)
        assertTrue(keyQuotes.defersPrimaryToTapRelease(swipeUpEnabled = true))
        assertFalse(keyQuotes.defersPrimaryToTapRelease(swipeUpEnabled = false))
        assertEquals(
            "\"",
            resolveKeyDisplayLabel(
                keyQuotes,
                ModifierIndicatorState(isChineseMode = true, shiftActive = true)
            )
        )
        assertEquals(
            "'",
            resolveKeyHintLabel(
                keyQuotes,
                ModifierIndicatorState(isChineseMode = true),
                showLockBar = false
            )
        )
        assertFalse(resolveKeycapColors(keyQuotes, isPressed = false, modifiers = ModifierIndicatorState()).isSelected)

        val keyEnterSpan2 = t9[2][4]
        assertEquals("⏎", keyEnterSpan2.label)
        assertEquals("NL", keyEnterSpan2.subLabel)
        assertEquals("ENTER", keyEnterSpan2.action)
        assertEquals("NL", keyEnterSpan2.swipeUpLabel)
        assertEquals("SOFT_NEWLINE", keyEnterSpan2.swipeUpAction)
        assertEquals("enter", keyEnterSpan2.style)
        assertEquals(2, keyEnterSpan2.rowSpan)
        assertTrue(keyEnterSpan2.defersPrimaryToTapRelease(swipeUpEnabled = true))
        assertFalse(
            resolveKeycapColors(keyEnterSpan2, isPressed = false, modifiers = ModifierIndicatorState()).isSelected
        )

        // Verify Row 3: 符号(1), 123(1), ␣(2) (Col 4 occupied by Row 2's 2-row ⏎)
        val key123 = t9[3][1]
        assertEquals("OPEN_T9_NUMBER_PANEL", key123.action)
        assertEquals("layer", key123.style)
        assertEquals(1, key123.span)

        val keySpace = t9[3][2]
        assertEquals("SPACE", keySpace.action)
        assertEquals("0", keySpace.subLabel)
        assertEquals("0", keySpace.swipeUpLabel)
        assertEquals("T9_LITERAL:0", keySpace.swipeUpAction)
        assertEquals(2, keySpace.span)
        assertTrue(keySpace.repeatable)

        // Verify 32/32 half-width ASCII punctuation across T9 + Side Rail & all 7 core Chinese punctuation (，。；？！：、)
        val expected32AsciiPunct = (0x21..0x7E).map { it.toChar() }.filter { !it.isLetterOrDigit() }.toSet()
        assertEquals(32, expected32AsciiPunct.size)
        val sideRailSymbolKeys = DeckLayoutConfig.buildOneHandedSideRailSymbolKeys()
        val reachableT9HalfWidthPunct = buildSet {
            for (spec in t9.flatten() + sideRailSymbolKeys) {
                for (act in listOf(spec.action, spec.swipeUpAction, spec.swipeDownAction)) {
                    if (act.startsWith("ASCII_SYMBOL:")) {
                        val ch = act.removePrefix("ASCII_SYMBOL:").singleOrNull()
                        if (ch != null && ch.code in 0x21..0x7E && !ch.isLetterOrDigit()) {
                            add(ch)
                        }
                    } else if (act == "T9_KEY_1") {
                        add('/')
                    }
                }
            }
        }
        assertEquals(
            "One-handed T9 + Side Rail must cover 32/32 half-width ASCII punctuation characters",
            expected32AsciiPunct,
            reachableT9HalfWidthPunct
        )
        for (expectedDirectAscii in listOf('/', '.', '@', '-', '"', '\'', '`')) {
            val directT9Ascii = t9.flatten().flatMap { listOf(it.action, it.swipeUpAction, it.swipeDownAction) }
            assertTrue(
                "T9 5x4 grid must directly expose ASCII $expectedDirectAscii",
                "ASCII_SYMBOL:$expectedDirectAscii" in directT9Ascii ||
                    (expectedDirectAscii == '/' && "T9_KEY_1" in directT9Ascii)
            )
        }

        val fullWidthPunctByT9Action = mapOf(
            "T9_PUNCT:," to '，',
            "T9_PUNCT:." to '。',
            "T9_PUNCT:;" to '；',
            "T9_PUNCT:?" to '？',
            "T9_PUNCT:!" to '！',
            "T9_PUNCT::" to '：',
            "RAW:、" to '、'
        )
        val reachableT9ChinesePunct = buildSet {
            for (spec in t9.flatten()) {
                for (act in listOf(spec.action, spec.swipeUpAction, spec.swipeDownAction)) {
                    fullWidthPunctByT9Action[act]?.let(::add)
                }
            }
        }
        assertEquals(
            "One-handed T9 5x4 grid must directly provide all 7 core Chinese full-width punctuation marks (，。；？！：、)",
            "，。；？！：、".toSet(),
            reachableT9ChinesePunct
        )

        assertTrue(
            "T9 5x4 grid must not duplicate TOGGLE_LANG because mergedAux already hosts 中/英",
            t9.flatten().none { it.action == "TOGGLE_LANG" }
        )
        assertTrue(
            "Upper mergedAux cluster must still host TOGGLE_LANG for one-handed language switching",
            config.mergedAux.flatten().any { it.action == "TOGGLE_LANG" }
        )

        val allFlickDigits = t9.flatten().map { it.swipeUpAction }.filter { it.startsWith("T9_LITERAL:") }.toSet()
        assertEquals(
            (0..9).map { "T9_LITERAL:$it" }.toSet(),
            allFlickDigits
        )

        // Smart linkage: Chinese T9 ignores fnActive; NUMBER sub-panel -> 123 grid; English/Quanpin -> 10x6 QWERTY/Fn
        assertEquals(
            t9,
            config.resolveOneHandedKeypadRows(
                fnActive = false,
                imeMode = LiteSchemaMode.T9_PINYIN,
                oneHandedChineseT9Enabled = true,
                t9SubPanel = T9SubPanel.NONE
            )
        )
        assertEquals(
            config.oneHandedT9Number,
            config.resolveOneHandedKeypadRows(
                fnActive = false,
                imeMode = LiteSchemaMode.T9_PINYIN,
                oneHandedChineseT9Enabled = true,
                t9SubPanel = T9SubPanel.NUMBER
            )
        )
        assertEquals(
            config.mergedBase,
            config.resolveOneHandedKeypadRows(
                fnActive = false,
                imeMode = LiteSchemaMode.ENGLISH,
                oneHandedChineseT9Enabled = true,
                t9SubPanel = T9SubPanel.NUMBER
            )
        )
        assertEquals(
            t9,
            config.resolveOneHandedKeypadRows(
                fnActive = true,
                imeMode = LiteSchemaMode.T9_PINYIN,
                oneHandedChineseT9Enabled = true,
                t9SubPanel = T9SubPanel.NONE
            )
        )
        assertEquals(
            config.oneHandedT9Number,
            config.resolveOneHandedKeypadRows(
                fnActive = true,
                imeMode = LiteSchemaMode.T9_PINYIN,
                oneHandedChineseT9Enabled = true,
                t9SubPanel = T9SubPanel.NUMBER
            )
        )
        assertEquals(
            config.mergedFn,
            config.resolveOneHandedKeypadRows(
                fnActive = true,
                imeMode = LiteSchemaMode.ENGLISH,
                oneHandedChineseT9Enabled = true,
                t9SubPanel = T9SubPanel.NONE
            )
        )
        assertEquals(
            config.mergedBase,
            config.resolveOneHandedKeypadRows(
                fnActive = false,
                imeMode = LiteSchemaMode.QUANPIN,
                oneHandedChineseT9Enabled = false
            )
        )

        // AppSettings.effectiveChineseInputMode preserves full-keyboard scheme in SPLIT while activating T9 in one-handed
        val baseSettings = AppSettings(preferredChineseScheme = LiteSchemaMode.XIAOHE_SHUANGPIN)
        assertEquals(LiteSchemaMode.XIAOHE_SHUANGPIN, baseSettings.effectiveChineseInputMode())
        val leftSettings = baseSettings.copy(handMode = DeckHandMode.LEFT_ONE_HANDED)
        assertEquals(LiteSchemaMode.T9_PINYIN, leftSettings.effectiveChineseInputMode())
        assertEquals(
            LiteSchemaMode.XIAOHE_SHUANGPIN,
            leftSettings.copy(oneHandedChineseT9Enabled = false).effectiveChineseInputMode()
        )
    }

    @Test
    fun `buildHitCells aligns rowSpan 2 Enter span 2 Spacebar across 5 columns with 0px edge mismatch`() {
        val totalW = 500f
        val totalH = 400f
        val gap = 8f
        val edgePad = 4f
        val t9 = DeckLayoutConfig.buildOneHandedChineseT9Grid()
        val cells = buildHitCells(
            rows = t9,
            totalW = totalW,
            totalH = totalH,
            gap = gap,
            edgePad = edgePad
        )
        assertEquals(18, cells.size)

        val unitW = (totalW - 2f * edgePad - 4f * gap) / 5f
        val cellH = (totalH - 2f * edgePad - 3f * gap) / 4f

        val row0 = cells.filter { it.row == 0 }
        val row1 = cells.filter { it.row == 1 }
        val row2 = cells.filter { it.row == 2 }
        val row3 = cells.filter { it.row == 3 }
        assertEquals(listOf(5, 5, 5, 3), listOf(row0.size, row1.size, row2.size, row3.size))

        for (r in listOf(row0, row1, row2)) {
            assertEquals(row0[0].rect.left, r[0].rect.left, 0.001f)
            assertEquals(row0[0].rect.right, r[0].rect.right, 0.001f)
            assertEquals(row0[4].rect.left, r[4].rect.left, 0.001f)
            assertEquals(row0[4].rect.right, r[4].rect.right, 0.001f)
        }

        // Row 3: 符号(col 0), 123(col 1), ␣(col 2..3, span = 2) align pixel-perfectly with Rows 0..2
        assertEquals(0, row3[0].colStart)
        assertEquals(row0[0].rect.left, row3[0].rect.left, 0.001f)
        assertEquals(row0[0].rect.right, row3[0].rect.right, 0.001f)
        assertEquals(unitW, row3[0].rect.width, 0.001f)

        assertEquals(1, row3[1].colStart)
        assertEquals(row0[1].rect.left, row3[1].rect.left, 0.001f)
        assertEquals(row0[1].rect.right, row3[1].rect.right, 0.001f)
        assertEquals(unitW, row3[1].rect.width, 0.001f)

        assertEquals(2, row3[2].colStart)
        assertEquals(2, row3[2].span)
        assertEquals(row0[2].rect.left, row3[2].rect.left, 0.001f)
        assertEquals(row0[3].rect.right, row3[2].rect.right, 0.001f)
        assertEquals(2f * unitW + gap, row3[2].rect.width, 0.001f)

        // Row 2 Col 4: ⏎ (rowSpan = 2) spans Rows 2..3 height and aligns with Col 4 right edge
        val enterCell = row2[4]
        assertEquals(4, enterCell.colStart)
        assertEquals(2, enterCell.rowSpan)
        assertEquals(row0[4].rect.left, enterCell.rect.left, 0.001f)
        assertEquals(row0[4].rect.right, enterCell.rect.right, 0.001f)
        assertEquals(row2[0].rect.top, enterCell.rect.top, 0.001f)
        assertEquals(row3[0].rect.bottom, enterCell.rect.bottom, 0.001f)
        assertEquals(2f * cellH + gap, enterCell.rect.height, 0.001f)

        // Interior multi-row occupancy + bottom-row rowSpan clamping
        val interiorSpanRows = listOf(
            listOf(
                KeySpec(label = "A", action = "CHAR:a"),
                KeySpec(label = "TALL", action = "ENTER", rowSpan = 2),
                KeySpec(label = "B", action = "CHAR:b")
            ),
            listOf(
                KeySpec(label = "C", action = "CHAR:c"),
                KeySpec(label = "D", action = "CHAR:d", rowSpan = 3)
            )
        )
        val interiorCells = buildHitCells(interiorSpanRows, totalW = 316f, totalH = 200f, gap = 4f, edgePad = 4f)
        val tallCell = interiorCells.first { it.spec.label == "TALL" }
        val cellD = interiorCells.first { it.spec.label == "D" }
        assertEquals(1, tallCell.colStart)
        assertEquals(2, tallCell.rowSpan)
        assertEquals(2, cellD.colStart)
        assertEquals(1, cellD.rowSpan)
        assertEquals(interiorCells.first { it.spec.label == "B" }.rect.left, cellD.rect.left, 0.001f)

        // Legacy integer-span rows (weight == 0f) preserve exact span + inner-gap absorption
        val legacyRows = listOf(
            List(10) { i -> KeySpec(label = "$i", action = "RAW:$i") },
            listOf(
                KeySpec(label = "Ctrl", action = "MOD_CTRL", span = 1),
                KeySpec(label = "Fn", action = "TOGGLE_FN", span = 1),
                KeySpec(label = "Alt", action = "MOD_ALT", span = 1),
                KeySpec(label = "SPACE", action = "SPACE", span = 4),
                KeySpec(label = "⌫", action = "BACKSPACE", span = 1),
                KeySpec(label = "⏎", action = "ENTER", span = 2)
            )
        )
        val legacyCells = buildHitCells(legacyRows, totalW = 1000f, totalH = 200f, gap = 8f, edgePad = 4f)
        val legacyRow0 = legacyCells.filter { it.row == 0 }
        val legacyRow1 = legacyCells.filter { it.row == 1 }
        assertEquals(legacyRow0[0].rect.left, legacyRow1[0].rect.left, 0.001f)
        assertEquals(legacyRow0[3].rect.left, legacyRow1[3].rect.left, 0.001f)
        assertEquals(legacyRow0[6].rect.right, legacyRow1[3].rect.right, 0.001f)
        assertEquals(legacyRow0[8].rect.left, legacyRow1[5].rect.left, 0.001f)
        assertEquals(legacyRow0[9].rect.right, legacyRow1[5].rect.right, 0.001f)
    }

    @Test
    fun `one-handed 123 number grid and 9-category T9 symbol catalog satisfy CLI English and 32 ASCII coverage`() {
        val numberGrid = DeckLayoutConfig.buildOneHandedT9NumberGrid()
        assertEquals(4, numberGrid.size)
        for ((idx, row) in numberGrid.withIndex()) {
            assertEquals("123 row $idx must have 5 keys", 5, row.size)
        }
        assertEquals(listOf("+", "-", "*", "符号"), numberGrid.map { it[0].label })
        assertEquals(listOf("1", "2", "3"), numberGrid[0].subList(1, 4).map { it.label })
        assertEquals(listOf("4", "5", "6"), numberGrid[1].subList(1, 4).map { it.label })
        assertEquals(listOf("7", "8", "9"), numberGrid[2].subList(1, 4).map { it.label })
        assertEquals(listOf("返回", "0", "."), numberGrid[3].subList(1, 4).map { it.label })
        assertEquals(listOf("⌫", "␣", "/", "⏎"), numberGrid.map { it[4].label })
        assertTrue(numberGrid[1][2].homing)
        assertEquals("OPEN_T9_SYMBOL_PANEL", numberGrid[3][0].action)
        assertEquals("CLOSE_T9_SUBPANEL", numberGrid[3][1].action)
        assertTrue(numberGrid[0][4].repeatable)
        assertTrue(numberGrid[1][4].repeatable)
        assertEquals("SOFT_NEWLINE", numberGrid[3][4].swipeUpAction)
        for (d in '0'..'9') {
            val match = numberGrid.flatten().first { it.label == d.toString() }
            assertEquals("ASCII_SYMBOL:$d", match.action)
        }

        // 9-category symbol catalog (CLI renamed + 英文 26-letter category inserted after CLI)
        val categories = T9SymbolCategory.entries
        assertEquals(9, categories.size)
        assertEquals(
            listOf("常用", "中文", "CLI", "英文", "成对", "数学/单位", "序号", "箭头/特殊", "希腊/注音"),
            categories.map { it.label }
        )
        assertEquals("CLI", T9SymbolCategory.ENGLISH_CLI.label)
        assertEquals("英文", T9SymbolCategory.ENGLISH.label)
        assertEquals(('a'..'z').map { it.toString() }, resolveT9CategorySymbols(T9SymbolCategory.ENGLISH, false))
        assertEquals(('A'..'Z').map { it.toString() }, resolveT9CategorySymbols(T9SymbolCategory.ENGLISH, true))
        assertEquals(
            KeySpec(label = "a", action = "ASCII_SYMBOL:a", style = "alpha"),
            buildT9PanelSymbolKeySpec("a")
        )
        assertEquals(
            KeySpec(label = "Z", action = "ASCII_SYMBOL:Z", style = "alpha"),
            buildT9PanelSymbolKeySpec("Z")
        )
        for (cat in categories) {
            assertTrue("Category ${cat.label} must be non-empty", cat.symbols.isNotEmpty())
            assertTrue("Category ${cat.label} must not contain blank items", cat.symbols.all { it.isNotBlank() })
        }

        val expected32AsciiPunct = (0x21..0x7E).map { it.toChar() }.filter { !it.isLetterOrDigit() }.toSet()
        val englishCliChars = T9SymbolCategory.ENGLISH_CLI.symbols.map { it.single() }.toSet()
        assertEquals(32, T9SymbolCategory.ENGLISH_CLI.symbols.size)
        assertEquals(expected32AsciiPunct, englishCliChars)
        assertTrue(T9SymbolCategory.COMMON.symbols.containsAll(listOf("/", "-", "_", "，", "。", "？", "！")))
        assertTrue(T9SymbolCategory.PAIR.symbols.containsAll(listOf("“”", "()", "[]", "{}", "<>", "``")))
        assertTrue(T9SymbolCategory.SEQUENCE.symbols.containsAll(listOf("①", "❶", "Ⅰ", "㈠", "壹", "⁰", "₀")))
        assertTrue(T9SymbolCategory.GREEK_PHONETIC.symbols.containsAll(listOf("α", "ω", "Α", "Ω", "ā", "á", "ǎ", "à")))
    }

    @Test
    fun `one-handed opposite-edge side rail enforces single-tap direct emit and exact golden plus extended ASCII symbols`() {
        val topKeys = DeckLayoutConfig.buildOneHandedSideRailTopKeys()
        assertEquals(listOf("ESC", "^C"), topKeys.map { it.label })
        assertEquals(listOf("SPECIAL:ESCAPE", "CTRL_CHAR:c"), topKeys.map { it.action })
        assertTrue(
            "Side rail top fixed keys must have zero flick actions to avoid scroll gesture conflict",
            topKeys.all { it.swipeUpAction.isEmpty() && it.swipeUpLabel.isEmpty() && it.swipeDownAction.isEmpty() }
        )

        assertEquals(10, DeckLayoutConfig.SIDE_RAIL_PRIMARY_SYMBOLS.size)
        assertEquals(
            listOf("/", "-", "_", ".", "~", "@", "\"", "'", "`", "|"),
            DeckLayoutConfig.SIDE_RAIL_PRIMARY_SYMBOLS
        )
        assertEquals(22, DeckLayoutConfig.SIDE_RAIL_EXTENDED_SYMBOLS.size)
        assertEquals(
            listOf(":", ";", ",", "?", "!", "#", "+", "=", "$", "*", "&", "%", "^", "\\", "(", ")", "[", "]", "{", "}", "<", ">"),
            DeckLayoutConfig.SIDE_RAIL_EXTENDED_SYMBOLS
        )

        val symbolKeys = DeckLayoutConfig.buildOneHandedSideRailSymbolKeys()
        assertEquals(32, symbolKeys.size)
        assertEquals(
            DeckLayoutConfig.SIDE_RAIL_PRIMARY_SYMBOLS + DeckLayoutConfig.SIDE_RAIL_EXTENDED_SYMBOLS,
            symbolKeys.map { it.label }
        )
        val expected32AsciiPunct = (0x21..0x7E).map { it.toChar() }.filter { !it.isLetterOrDigit() }.toSet()
        assertEquals(32, expected32AsciiPunct.size)
        assertEquals(
            "Side rail must contain zero duplicate symbols",
            symbolKeys.size,
            symbolKeys.map { it.label }.toSet().size
        )
        assertEquals(
            "Side rail symbols (10 primary + 22 extended) must match all 32 printable ASCII punctuation chars",
            expected32AsciiPunct,
            symbolKeys.map { it.label.single() }.toSet()
        )
        assertTrue(
            "Every side rail symbol must use ASCII_SYMBOL:<sym> with empty swipeUpAction and zero tap-release deferral",
            symbolKeys.all {
                it.action == "ASCII_SYMBOL:${it.label}" &&
                    it.swipeUpAction.isEmpty() &&
                    it.swipeUpLabel.isEmpty() &&
                    !it.defersPrimaryToTapRelease(swipeUpEnabled = true)
            }
        )

        val bottomUtilityKey = DeckLayoutConfig.buildOneHandedSideRailBottomUtilityKey()
        assertEquals("^A", bottomUtilityKey.label)
        assertEquals("CTRL_CHAR:a", bottomUtilityKey.action)
        assertEquals("", bottomUtilityKey.swipeUpAction)
        assertEquals("", bottomUtilityKey.swipeDownAction)

        for (spec in topKeys + symbolKeys + listOf(bottomUtilityKey)) {
            val idleColors = resolveKeycapColors(spec, isPressed = false, modifiers = ModifierIndicatorState())
            assertFalse("Idle side rail key ${spec.label} must never appear latched", idleColors.isSelected)
        }
    }

    @Test
    fun `default_deck json bidirectional flick keymap swipeDown fields deferral rules and invertFlickDirection persist cleanly`() {
        val projectRoot = sequenceOf(File("."), File(".."))
            .map { it.canonicalFile }
            .first { File(it, "shared/src/commonMain/assets/layouts/default_deck.json").exists() }
        val raw = File(projectRoot, "shared/src/commonMain/assets/layouts/default_deck.json").readText(Charsets.UTF_8)
        val config = json.decodeFromString<DeckLayoutConfig>(raw)

        // 1. KeySpec defaults remain empty for swipeDown fields
        val plainSpec = KeySpec(label = "X", action = "CHAR:x")
        assertEquals("", plainSpec.swipeDownLabel)
        assertEquals("", plainSpec.swipeDownAction)

        // 2. Unified down-flick entries in default_deck.json
        val langKey = config.rightAux[0][0]
        assertEquals("TOGGLE_LANG", langKey.action)
        assertEquals("全/雙", langKey.swipeUpLabel)
        assertEquals("CYCLE_CN_SCHEME", langKey.swipeUpAction)
        assertEquals("简/繁", langKey.swipeDownLabel)
        assertEquals("TOGGLE_CN_VARIANT", langKey.swipeDownAction)

        val dotKey = config.rightBase[4][4]
        assertEquals("CHAR:.", dotKey.action)
        assertEquals(".", dotKey.swipeDownLabel)
        assertEquals("ASCII_SYMBOL:.", dotKey.swipeDownAction)

        val commaKey = config.rightBase[4][3]
        assertEquals("CHAR:,", commaKey.action)
        assertEquals(":", commaKey.swipeDownLabel)
        assertEquals("CHAR::", commaKey.swipeDownAction)

        val colonKey = config.rightBase[3][4]
        assertEquals("RAW::", colonKey.action)
        assertEquals("、", colonKey.swipeDownLabel)
        assertEquals("RAW:、", colonKey.swipeDownAction)

        val baseBksp = config.rightBase[5][1]
        assertEquals("BACKSPACE", baseBksp.action)
        assertEquals("重输", baseBksp.swipeDownLabel)
        assertEquals("CLEAR_PREEDIT", baseBksp.swipeDownAction)

        val fnBksp = config.resolvedRightFn[5][1]
        assertEquals("BACKSPACE", fnBksp.action)
        assertEquals("重输", fnBksp.swipeDownLabel)
        assertEquals("CLEAR_PREEDIT", fnBksp.swipeDownAction)

        // 3. Merged one-handed layout preserves swipeDown fields
        assertEquals("TOGGLE_CN_VARIANT", config.mergedAux[0][3].swipeDownAction)
        assertEquals("ASCII_SYMBOL:.", config.mergedBase[4][9].swipeDownAction)
        assertEquals("CHAR::", config.mergedBase[4][8].swipeDownAction)
        assertEquals("RAW:、", config.mergedBase[3][9].swipeDownAction)
        assertEquals("CLEAR_PREEDIT", config.mergedBase[5][4].swipeDownAction)
        assertEquals("CLEAR_PREEDIT", config.mergedFn[5][4].swipeDownAction)

        // 4. Deferral preserves 0ms Chinese pre-edit for lowercase letters & T9 digits while deferring PTY/raw flicks
        val letterQ = config.leftBase[2][0]
        assertTrue(letterQ.defersPrimaryToTapRelease(swipeUpEnabled = true, isChinesePreEditMode = false))
        assertFalse(letterQ.defersPrimaryToTapRelease(swipeUpEnabled = true, isChinesePreEditMode = true))
        assertFalse(letterQ.defersPrimaryToTapRelease(swipeUpEnabled = false, isChinesePreEditMode = false))

        val t9Digit2 = config.oneHandedChineseT9[0][2]
        assertTrue(t9Digit2.defersPrimaryToTapRelease(swipeUpEnabled = true, isChinesePreEditMode = false))
        assertFalse(t9Digit2.defersPrimaryToTapRelease(swipeUpEnabled = true, isChinesePreEditMode = true))

        assertTrue(dotKey.defersPrimaryToTapRelease(swipeUpEnabled = true, isChinesePreEditMode = true))
        assertTrue(commaKey.defersPrimaryToTapRelease(swipeUpEnabled = true, isChinesePreEditMode = true))
        assertTrue(colonKey.defersPrimaryToTapRelease(swipeUpEnabled = true, isChinesePreEditMode = true))
        assertTrue(langKey.defersPrimaryToTapRelease(swipeUpEnabled = true, isChinesePreEditMode = true))
        assertTrue(baseBksp.defersPrimaryToTapRelease(swipeUpEnabled = true, isChinesePreEditMode = true))

        val downOnlySpec = KeySpec(
            label = "Test",
            action = "RAW:x",
            swipeDownLabel = "y",
            swipeDownAction = "RAW:y"
        )
        assertTrue(downOnlySpec.defersPrimaryToTapRelease(swipeUpEnabled = true))
        assertFalse(downOnlySpec.defersPrimaryToTapRelease(swipeUpEnabled = false))

        // 5. AppSettings.invertFlickDirection defaults false, round-trips JSON, and resets cleanly
        val defaults = AppSettings.freshDefaults()
        assertFalse(defaults.invertFlickDirection)
        val inverted = defaults.copy(invertFlickDirection = true)
        val roundTripped = SettingsJson.decodeFromString<AppSettings>(SettingsJson.encodeToString(inverted))
        assertTrue(roundTripped.invertFlickDirection)
        assertFalse(roundTripped.resetDialogDefaults().invertFlickDirection)
    }

    @Test
    fun `idle T9 scrollable left symbol rail covers rich Chinese and CLI symbols above Symbol key`() {
        assertEquals(listOf("，", "。", "？", "！"), T9_LEFT_RAIL_SYMBOLS.take(4))
        assertTrue(T9_LEFT_RAIL_SYMBOLS.size >= 16)
        assertEquals(T9_LEFT_RAIL_SYMBOLS.size, T9_LEFT_RAIL_SYMBOLS.distinct().size)
        assertTrue("/" in T9_LEFT_RAIL_SYMBOLS)
        assertTrue("@" in T9_LEFT_RAIL_SYMBOLS)
        assertTrue("：" in T9_LEFT_RAIL_SYMBOLS)

        assertEquals(0.75f, resolveT9TopThreeRowsFraction(emptyList()), 0.001f)
        assertEquals(0.75f, resolveT9TopThreeRowsFraction(listOf(1f, 1f, 1f, 1f)), 0.001f)
        assertEquals(
            3f / 3.86f,
            resolveT9TopThreeRowsFraction(listOf(1f, 1f, 1f, 0.86f)),
            0.001f
        )

        val slot3 = resolveT9LeftColumnSlotDp(
            totalWidthDp = 500f,
            totalHeightDp = 260f,
            coverRowCount = 3,
            geometry = T9GridGeometrySpec()
        )
        val slot4 = resolveT9LeftColumnSlotDp(
            totalWidthDp = 500f,
            totalHeightDp = 260f,
            coverRowCount = 4,
            geometry = T9GridGeometrySpec()
        )
        assertEquals(4f, slot3.leftDp, 0.001f)
        assertEquals(4f, slot3.topDp, 0.001f)
        assertEquals((500f - 8f - 24f) / 5f, slot3.widthDp, 0.001f)
        assertEquals(slot3.widthDp, slot4.widthDp, 0.001f)
        val uniformRowH = (260f - 8f - 18f) / 4f
        assertEquals(3f * uniformRowH + 12f, slot3.heightDp, 0.001f)
        assertEquals(4f * uniformRowH + 18f, slot4.heightDp, 0.001f)

        val weightedSlot3 = resolveT9LeftColumnSlotDp(
            totalWidthDp = 500f,
            totalHeightDp = 260f,
            rowHeightWeights = listOf(1f, 1f, 1f, 0.8f),
            coverRowCount = 3
        )
        val usableH = 260f - 8f - 18f
        val expected3Weighted = 3f * (usableH * (1f / 3.8f)) + 12f
        assertEquals(expected3Weighted, weightedSlot3.heightDp, 0.01f)

        assertEquals(0, resolveT9HiddenLeftColumnRowCount(t9ModeActive = false, imeSnapshot = LiteEngineSnapshot()))
        assertEquals(3, resolveT9HiddenLeftColumnRowCount(t9ModeActive = true, imeSnapshot = LiteEngineSnapshot()))
        assertEquals(
            4,
            resolveT9HiddenLeftColumnRowCount(
                t9ModeActive = true,
                imeSnapshot = LiteEngineSnapshot(
                    rawBuffer = "64",
                    t9SyllableOptions = listOf("ni", "mi")
                )
            )
        )

        assertEquals(44f, resolveExpandedSyllableChipHeightDp(280f), 0.001f)
        assertEquals(40f, resolveExpandedSyllableChipHeightDp(210f), 0.001f)
        assertEquals(36f, resolveExpandedSyllableChipHeightDp(160f), 0.001f)
    }
}
