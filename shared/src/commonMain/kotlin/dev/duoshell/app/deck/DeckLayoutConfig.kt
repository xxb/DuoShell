/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.deck

import dev.duoime.engine.lite.LiteSchemaMode
import dev.duoshell.app.platform.DeckAssetTextReader
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class MacroSpec(
    val id: String,
    val label: String,
    val subLabel: String = "",
    val action: String,
    val accent: String = "default"
)

@Serializable
data class KeySpec(
    val label: String,
    val subLabel: String = "",
    val action: String,
    val swipeUpLabel: String = "",
    val swipeUpAction: String = "",
    val swipeDownLabel: String = "",
    val swipeDownAction: String = "",
    val style: String = "alpha",
    val span: Int = 1,
    val rowSpan: Int = 1,
    val repeatable: Boolean = false,
    val homing: Boolean = false,
    val weight: Float = 0f
)

@Serializable
data class DeckLayoutConfig(
    val name: String,
    val version: Int = 1,
    val macros: List<MacroSpec> = emptyList(),
    val leftAux: List<List<KeySpec>> = emptyList(),
    val rightAux: List<List<KeySpec>> = emptyList(),
    val leftBase: List<List<KeySpec>>,
    val leftFn: List<List<KeySpec>> = emptyList(),
    val rightBase: List<List<KeySpec>>,
    val rightFn: List<List<KeySpec>> = emptyList(),
    val leftL1: List<List<KeySpec>> = emptyList(),
    val rightL1: List<List<KeySpec>> = emptyList()
) {
    val resolvedLeftFn: List<List<KeySpec>>
        get() = leftFn.ifEmpty { leftL1 }

    val resolvedRightFn: List<List<KeySpec>>
        get() = rightFn.ifEmpty { rightL1 }

    val mergedAux: List<List<KeySpec>> by lazy {
        mergeHorizontalRows(leftAux, rightAux, coalesceAdjacentSpace = false)
    }

    val mergedBase: List<List<KeySpec>> by lazy {
        mergeHorizontalRows(leftBase, rightBase, coalesceAdjacentSpace = true)
    }

    val mergedFn: List<List<KeySpec>> by lazy {
        mergeHorizontalRows(resolvedLeftFn, resolvedRightFn, coalesceAdjacentSpace = true)
    }

    val streamlinedLeftAux: List<List<KeySpec>> by lazy {
        buildStreamlinedLeftAuxRows()
    }

    val streamlinedRightAux: List<List<KeySpec>> by lazy {
        buildStreamlinedRightAuxRows()
    }

    val streamlinedMergedAux: List<List<KeySpec>> by lazy {
        mergeHorizontalRows(streamlinedLeftAux, streamlinedRightAux, coalesceAdjacentSpace = false)
    }

    val dualScreenStreamlinedAux: List<List<KeySpec>> by lazy {
        buildDualScreenStreamlinedAuxRows()
    }

    val streamlinedLeftBase: List<List<KeySpec>> by lazy {
        buildStreamlinedBaseRows(leftBase)
    }

    val streamlinedRightBase: List<List<KeySpec>> by lazy {
        buildStreamlinedBaseRows(rightBase)
    }

    val streamlinedLeftFn: List<List<KeySpec>> by lazy {
        buildStreamlinedFnRows(resolvedLeftFn)
    }

    val streamlinedRightFn: List<List<KeySpec>> by lazy {
        buildStreamlinedFnRows(resolvedRightFn)
    }

    val streamlinedMergedBase: List<List<KeySpec>> by lazy {
        mergeHorizontalRows(streamlinedLeftBase, streamlinedRightBase, coalesceAdjacentSpace = true)
    }

    val streamlinedMergedFn: List<List<KeySpec>> by lazy {
        mergeHorizontalRows(streamlinedLeftFn, streamlinedRightFn, coalesceAdjacentSpace = true)
    }

    val oneHandedChineseT9: List<List<KeySpec>> by lazy {
        buildOneHandedChineseT9Grid()
    }

    val oneHandedT9Number: List<List<KeySpec>> by lazy {
        buildOneHandedT9NumberGrid()
    }

    fun resolveOneHandedKeypadRows(
        fnActive: Boolean,
        imeMode: LiteSchemaMode,
        oneHandedChineseT9Enabled: Boolean,
        t9SubPanel: T9SubPanel = T9SubPanel.NONE,
        streamlined: Boolean = false
    ): List<List<KeySpec>> = when {
        oneHandedChineseT9Enabled && imeMode == LiteSchemaMode.T9_PINYIN -> when (t9SubPanel) {
            T9SubPanel.NUMBER -> oneHandedT9Number
            T9SubPanel.SYMBOL, T9SubPanel.NONE -> oneHandedChineseT9
        }
        fnActive && streamlined -> streamlinedMergedFn
        fnActive -> mergedFn
        streamlined -> streamlinedMergedBase
        else -> mergedBase
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        private val DIGIT_ROW_SHIFT_SYMBOLS: Map<String, String> = mapOf(
            "1" to "!",
            "2" to "@",
            "3" to "#",
            "4" to "$",
            "5" to "%",
            "6" to "^",
            "7" to "&",
            "8" to "*",
            "9" to "(",
            "0" to ")"
        )

        private fun buildStreamlinedBaseRows(classicBase: List<List<KeySpec>>): List<List<KeySpec>> {
            if (classicBase.size < 2) return classicBase
            val upgradedDigitRow = classicBase[1].map { spec ->
                val shifted = DIGIT_ROW_SHIFT_SYMBOLS[spec.label]
                if (shifted != null) {
                    spec.copy(
                        subLabel = shifted,
                        swipeUpLabel = shifted,
                        swipeUpAction = "RAW:$shifted"
                    )
                } else {
                    spec
                }
            }
            return listOf(upgradedDigitRow) + classicBase.drop(2)
        }

        private fun buildStreamlinedFnRows(classicFn: List<List<KeySpec>>): List<List<KeySpec>> =
            if (classicFn.size >= 2) {
                listOf(classicFn[0]) + classicFn.drop(2)
            } else {
                classicFn
            }

        private fun buildStreamlinedLeftAuxRows(): List<List<KeySpec>> = listOf(
            listOf(
                KeySpec(label = "ESC", action = "SPECIAL:ESCAPE", style = "function", span = 1),
                KeySpec(
                    label = "Tab",
                    subLabel = "⇧Tab",
                    action = "SPECIAL:TAB",
                    swipeUpLabel = "⇧Tab",
                    swipeUpAction = "SPECIAL:SHIFT_TAB",
                    style = "function",
                    span = 1
                ),
                KeySpec(label = "^C", action = "CTRL_CHAR:c", style = "function", span = 1),
                KeySpec(label = "^B", subLabel = "tmux", action = "CTRL_CHAR:b", style = "function", span = 1),
                KeySpec(
                    label = "\uf0ea",
                    subLabel = "^V",
                    action = "PASTE_CLIPBOARD",
                    swipeUpLabel = "^V",
                    swipeUpAction = "CTRL_CHAR:v",
                    style = "function",
                    span = 1
                )
            )
        )

        private fun buildStreamlinedRightAuxRows(): List<List<KeySpec>> = listOf(
            listOf(
                KeySpec(
                    label = "中/英",
                    subLabel = "全/雙",
                    action = "TOGGLE_LANG",
                    swipeUpLabel = "全/雙",
                    swipeUpAction = "CYCLE_CN_SCHEME",
                    swipeDownLabel = "简/繁",
                    swipeDownAction = "TOGGLE_CN_VARIANT",
                    style = "function",
                    span = 1
                ),
                KeySpec(label = "←", action = "SPECIAL:LEFT", style = "arrow", span = 1, repeatable = true),
                KeySpec(label = "↑", action = "SPECIAL:UP", style = "arrow", span = 1, repeatable = true),
                KeySpec(label = "↓", action = "SPECIAL:DOWN", style = "arrow", span = 1, repeatable = true),
                KeySpec(label = "→", action = "SPECIAL:RIGHT", style = "arrow", span = 1, repeatable = true)
            )
        )

        private fun buildDualScreenStreamlinedAuxRows(): List<List<KeySpec>> {
            val topAuxRow = listOf(
                KeySpec(label = "^A", action = "CTRL_CHAR:a", style = "function", span = 1),
                KeySpec(label = "^E", action = "CTRL_CHAR:e", style = "function", span = 1),
                KeySpec(
                    label = "^W",
                    subLabel = "^U",
                    action = "CTRL_CHAR:w",
                    swipeUpLabel = "^U",
                    swipeUpAction = "CTRL_CHAR:u",
                    style = "function",
                    span = 1
                ),
                KeySpec(
                    label = "^D",
                    subLabel = "^Z",
                    action = "CTRL_CHAR:d",
                    swipeUpLabel = "^Z",
                    swipeUpAction = "CTRL_CHAR:z",
                    style = "function",
                    span = 1
                ),
                KeySpec(
                    label = "^L",
                    subLabel = "^R",
                    action = "CTRL_CHAR:l",
                    swipeUpLabel = "^R",
                    swipeUpAction = "CTRL_CHAR:r",
                    style = "function",
                    span = 1
                ),
                KeySpec(label = "Home", action = "SPECIAL:HOME", style = "function", span = 1),
                KeySpec(label = "PgUp", action = "SPECIAL:PAGE_UP", style = "function", span = 1, repeatable = true),
                KeySpec(
                    label = "\uf0ea",
                    subLabel = "^V",
                    action = "PASTE_CLIPBOARD",
                    swipeUpLabel = "^V",
                    swipeUpAction = "CTRL_CHAR:v",
                    style = "function",
                    span = 1
                ),
                KeySpec(label = "↑", action = "SPECIAL:UP", style = "arrow", span = 1, repeatable = true),
                KeySpec(
                    label = "NL",
                    subLabel = "^J",
                    action = "SOFT_NEWLINE",
                    style = "function",
                    span = 1,
                    repeatable = true
                )
            )
            val bottomAuxRow = listOf(
                KeySpec(label = "ESC", action = "SPECIAL:ESCAPE", style = "function", span = 1),
                KeySpec(
                    label = "Tab",
                    subLabel = "⇧Tab",
                    action = "SPECIAL:TAB",
                    swipeUpLabel = "⇧Tab",
                    swipeUpAction = "SPECIAL:SHIFT_TAB",
                    style = "function",
                    span = 1
                ),
                KeySpec(label = "^C", action = "CTRL_CHAR:c", style = "function", span = 1),
                KeySpec(label = "^B", subLabel = "tmux", action = "CTRL_CHAR:b", style = "function", span = 1),
                KeySpec(
                    label = "中/英",
                    subLabel = "全/雙",
                    action = "TOGGLE_LANG",
                    swipeUpLabel = "全/雙",
                    swipeUpAction = "CYCLE_CN_SCHEME",
                    swipeDownLabel = "简/繁",
                    swipeDownAction = "TOGGLE_CN_VARIANT",
                    style = "function",
                    span = 1
                ),
                KeySpec(label = "End", action = "SPECIAL:END", style = "function", span = 1),
                KeySpec(label = "PgDn", action = "SPECIAL:PAGE_DOWN", style = "function", span = 1, repeatable = true),
                KeySpec(label = "←", action = "SPECIAL:LEFT", style = "arrow", span = 1, repeatable = true),
                KeySpec(label = "↓", action = "SPECIAL:DOWN", style = "arrow", span = 1, repeatable = true),
                KeySpec(label = "→", action = "SPECIAL:RIGHT", style = "arrow", span = 1, repeatable = true)
            )
            return listOf(topAuxRow, bottomAuxRow)
        }

        /** First-screen golden ASCII symbols on the opposite-edge 48dp one-handed Side Rail. */
        val SIDE_RAIL_PRIMARY_SYMBOLS: List<String> = listOf(
            "/", "-", "_", ".", "~", "@", "\"", "'", "`", "|"
        )

        /**
         * Scroll-down extended ASCII symbols on the opposite-edge 48dp one-handed Side Rail
         * (10 primary + 22 extended = all 32 printable ASCII punctuation characters).
         */
        val SIDE_RAIL_EXTENDED_SYMBOLS: List<String> = listOf(
            ":", ";", ",", "?", "!", "#", "+", "=", "$", "*", "&", "%", "^", "\\",
            "(", ")", "[", "]", "{", "}", "<", ">"
        )

        fun buildOneHandedSideRailTopKeys(): List<KeySpec> = listOf(
            KeySpec(label = "ESC", action = "SPECIAL:ESCAPE", style = "function"),
            KeySpec(label = "^C", action = "CTRL_CHAR:c", style = "function")
        )

        fun buildOneHandedSideRailSymbolKeys(): List<KeySpec> =
            (SIDE_RAIL_PRIMARY_SYMBOLS + SIDE_RAIL_EXTENDED_SYMBOLS).map { sym ->
                KeySpec(
                    label = sym,
                    action = "ASCII_SYMBOL:$sym",
                    style = "alpha"
                )
            }

        fun buildOneHandedSideRailBottomUtilityKey(): KeySpec =
            KeySpec(label = "^A", action = "CTRL_CHAR:a", style = "function")

        const val DEFAULT_LAYOUT_ASSET_PATH: String = "layouts/default_deck.json"

        fun decodeFromJson(rawJson: String): DeckLayoutConfig = json.decodeFromString(rawJson)

        fun load(reader: DeckAssetTextReader, assetPath: String = DEFAULT_LAYOUT_ASSET_PATH): DeckLayoutConfig =
            decodeFromJson(reader.readText(assetPath))

        /**
         * WeType-aligned `5 columns × 4 rows` large-keycap T9 Chinese matrix for one-handed modes:
         * - Col 0 (left symbol column): `，`, `。`, `、` with bidirectional flicks (`；`/`：`, `！`/`.`, `@`/`-`),
         *   anchored at bottom-left `[3][0]` by `符号` (`OPEN_T9_SYMBOL_PANEL`, `span = 1`).
         * - Core `3×3` (`1..9`) + bottom-center `[3][2]`: idle `/` (dynamic `"分词"` during pre-edit) with `1`/`？`,
         *   `2 ABC`..`9 WXYZ` with upward numeric flicks `2..9`, and `span = 2` `␣` (`0` upward flick).
         * - Col 4 (right thumb column): `⌫/Del`, `"/\'/\``, and a 2-row-tall `⏎/NL` (`rowSpan = 2` spanning Rows 2..3),
         *   aligning Row 3 `[符号(1), 123(1), ␣(2)]` + Col 4 `⏎` pixel-perfectly across all 5 columns.
         */
        fun buildOneHandedChineseT9Grid(): List<List<KeySpec>> = listOf(
            listOf(
                KeySpec(
                    label = "，",
                    subLabel = "；",
                    action = "T9_PUNCT:,",
                    swipeUpLabel = "；",
                    swipeUpAction = "T9_PUNCT:;",
                    swipeDownLabel = "：",
                    swipeDownAction = "T9_PUNCT::",
                    style = "punctuation"
                ),
                KeySpec(
                    label = "/",
                    subLabel = "1",
                    action = "T9_KEY_1",
                    swipeUpLabel = "1",
                    swipeUpAction = "T9_LITERAL:1",
                    swipeDownLabel = "？",
                    swipeDownAction = "T9_PUNCT:?",
                    style = "t9_digit"
                ),
                KeySpec(
                    label = "ABC",
                    subLabel = "2",
                    action = "T9_DIGIT:2",
                    swipeUpLabel = "2",
                    swipeUpAction = "T9_LITERAL:2",
                    style = "t9_digit"
                ),
                KeySpec(
                    label = "DEF",
                    subLabel = "3",
                    action = "T9_DIGIT:3",
                    swipeUpLabel = "3",
                    swipeUpAction = "T9_LITERAL:3",
                    style = "t9_digit"
                ),
                KeySpec(
                    label = "⌫",
                    subLabel = "Del",
                    action = "BACKSPACE",
                    swipeUpLabel = "Del",
                    swipeUpAction = "SPECIAL:DELETE",
                    style = "function",
                    repeatable = true
                )
            ),
            listOf(
                KeySpec(
                    label = "。",
                    subLabel = "！",
                    action = "T9_PUNCT:.",
                    swipeUpLabel = "！",
                    swipeUpAction = "T9_PUNCT:!",
                    swipeDownLabel = ".",
                    swipeDownAction = "ASCII_SYMBOL:.",
                    style = "punctuation"
                ),
                KeySpec(
                    label = "GHI",
                    subLabel = "4",
                    action = "T9_DIGIT:4",
                    swipeUpLabel = "4",
                    swipeUpAction = "T9_LITERAL:4",
                    style = "t9_digit"
                ),
                KeySpec(
                    label = "JKL",
                    subLabel = "5",
                    action = "T9_DIGIT:5",
                    swipeUpLabel = "5",
                    swipeUpAction = "T9_LITERAL:5",
                    style = "t9_digit",
                    homing = true
                ),
                KeySpec(
                    label = "MNO",
                    subLabel = "6",
                    action = "T9_DIGIT:6",
                    swipeUpLabel = "6",
                    swipeUpAction = "T9_LITERAL:6",
                    style = "t9_digit"
                ),
                KeySpec(
                    label = "\"",
                    subLabel = "'",
                    action = "ASCII_SYMBOL:\"",
                    swipeUpLabel = "'",
                    swipeUpAction = "ASCII_SYMBOL:'",
                    swipeDownLabel = "`",
                    swipeDownAction = "ASCII_SYMBOL:`",
                    style = "punctuation"
                )
            ),
            listOf(
                KeySpec(
                    label = "、",
                    subLabel = "@",
                    action = "RAW:、",
                    swipeUpLabel = "@",
                    swipeUpAction = "ASCII_SYMBOL:@",
                    swipeDownLabel = "-",
                    swipeDownAction = "ASCII_SYMBOL:-",
                    style = "punctuation"
                ),
                KeySpec(
                    label = "PQRS",
                    subLabel = "7",
                    action = "T9_DIGIT:7",
                    swipeUpLabel = "7",
                    swipeUpAction = "T9_LITERAL:7",
                    style = "t9_digit"
                ),
                KeySpec(
                    label = "TUV",
                    subLabel = "8",
                    action = "T9_DIGIT:8",
                    swipeUpLabel = "8",
                    swipeUpAction = "T9_LITERAL:8",
                    style = "t9_digit"
                ),
                KeySpec(
                    label = "WXYZ",
                    subLabel = "9",
                    action = "T9_DIGIT:9",
                    swipeUpLabel = "9",
                    swipeUpAction = "T9_LITERAL:9",
                    style = "t9_digit"
                ),
                KeySpec(
                    label = "⏎",
                    subLabel = "NL",
                    action = "ENTER",
                    swipeUpLabel = "NL",
                    swipeUpAction = "SOFT_NEWLINE",
                    style = "enter",
                    rowSpan = 2
                )
            ),
            listOf(
                KeySpec(
                    label = "符号",
                    action = "OPEN_T9_SYMBOL_PANEL",
                    style = "layer",
                    span = 1
                ),
                KeySpec(
                    label = "123",
                    action = "OPEN_T9_NUMBER_PANEL",
                    style = "layer",
                    span = 1
                ),
                KeySpec(
                    label = "␣",
                    subLabel = "0",
                    action = "SPACE",
                    swipeUpLabel = "0",
                    swipeUpAction = "T9_LITERAL:0",
                    style = "space",
                    span = 2,
                    repeatable = true
                )
            )
        )

        /**
         * WeType-aligned `5 columns × 4 rows` numeric keypad (`123` sub-panel) emitting pure half-width
         * ASCII digits and arithmetic/path operators without opening Chinese Pinyin pre-edit.
         */
        fun buildOneHandedT9NumberGrid(): List<List<KeySpec>> = listOf(
            listOf(
                KeySpec(label = "+", action = "ASCII_SYMBOL:+", style = "punctuation", weight = 1.0f),
                KeySpec(label = "1", action = "ASCII_SYMBOL:1", style = "numpad", weight = 1.0f),
                KeySpec(label = "2", action = "ASCII_SYMBOL:2", style = "numpad", weight = 1.0f),
                KeySpec(label = "3", action = "ASCII_SYMBOL:3", style = "numpad", weight = 1.0f),
                KeySpec(label = "⌫", action = "BACKSPACE", style = "function", repeatable = true, weight = 1.0f)
            ),
            listOf(
                KeySpec(label = "-", action = "ASCII_SYMBOL:-", style = "punctuation", weight = 1.0f),
                KeySpec(label = "4", action = "ASCII_SYMBOL:4", style = "numpad", weight = 1.0f),
                KeySpec(label = "5", action = "ASCII_SYMBOL:5", style = "numpad", homing = true, weight = 1.0f),
                KeySpec(label = "6", action = "ASCII_SYMBOL:6", style = "numpad", weight = 1.0f),
                KeySpec(label = "␣", action = "SPACE", style = "space", repeatable = true, weight = 1.0f)
            ),
            listOf(
                KeySpec(label = "*", action = "ASCII_SYMBOL:*", style = "punctuation", weight = 1.0f),
                KeySpec(label = "7", action = "ASCII_SYMBOL:7", style = "numpad", weight = 1.0f),
                KeySpec(label = "8", action = "ASCII_SYMBOL:8", style = "numpad", weight = 1.0f),
                KeySpec(label = "9", action = "ASCII_SYMBOL:9", style = "numpad", weight = 1.0f),
                KeySpec(label = "/", action = "ASCII_SYMBOL:/", style = "punctuation", weight = 1.0f)
            ),
            listOf(
                KeySpec(label = "符号", action = "OPEN_T9_SYMBOL_PANEL", style = "layer", weight = 1.0f),
                KeySpec(label = "返回", action = "CLOSE_T9_SUBPANEL", style = "layer", weight = 1.0f),
                KeySpec(label = "0", action = "ASCII_SYMBOL:0", style = "numpad", weight = 1.0f),
                KeySpec(label = ".", action = "ASCII_SYMBOL:.", style = "numpad", weight = 1.0f),
                KeySpec(
                    label = "⏎",
                    subLabel = "NL",
                    action = "ENTER",
                    swipeUpLabel = "NL",
                    swipeUpAction = "SOFT_NEWLINE",
                    style = "enter",
                    weight = 1.0f
                )
            )
        )

        internal fun mergeHorizontalRows(
            leftRows: List<List<KeySpec>>,
            rightRows: List<List<KeySpec>>,
            coalesceAdjacentSpace: Boolean
        ): List<List<KeySpec>> {
            val count = maxOf(leftRows.size, rightRows.size)
            return (0 until count).map { idx ->
                val lRow = leftRows.getOrNull(idx).orEmpty()
                val rRow = rightRows.getOrNull(idx).orEmpty()
                if (coalesceAdjacentSpace &&
                    lRow.isNotEmpty() &&
                    rRow.isNotEmpty() &&
                    lRow.last().action == "SPACE" &&
                    rRow.first().action == "SPACE" &&
                    lRow.last().style == "space" &&
                    rRow.first().style == "space"
                ) {
                    val unifiedSpace = lRow.last().copy(
                        span = lRow.last().span.coerceAtLeast(1) + rRow.first().span.coerceAtLeast(1)
                    )
                    lRow.dropLast(1) + listOf(unifiedSpace) + rRow.drop(1)
                } else {
                    lRow + rRow
                }
            }
        }
    }
}
