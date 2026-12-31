/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import kotlin.math.roundToInt

@Composable
internal fun CloudTouchShieldBox(shieldTouches: Boolean) {
    // Cloud-body touch shield active ONLY once safely docked outside the keypad
    Box(
        modifier = if (shieldTouches) {
            Modifier.pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        for (change in event.changes) {
                            change.consume()
                        }
                    }
                }
            }
        } else {
            Modifier
        }
    )
}

@Composable
internal fun CloudBubbleInnerContent(
    contentState: CloudInnerContentState,
    themeStyle: CandidateBarThemeStyle,
    callbacks: CloudBubbleCallbacks
) {
    val chrome = resolveCloudBubbleChromePalette(themeStyle)
    when (contentState.displayMode) {
        CloudBubbleDisplayMode.ENGLISH_KEYCAP_PREVIEW -> {
            CloudEnglishKeycapPreviewContent(
                keycapPreview = contentState.keycapPreview,
                themeStyle = themeStyle
            )
        }
        CloudBubbleDisplayMode.CHINESE_CANDIDATES,
        CloudBubbleDisplayMode.HIDDEN -> {
            val primaryCandidateIdx = contentState.slots.firstOrNull()?.globalIndex
            Column(
                verticalArrangement = Arrangement.spacedBy(0.dp),
                horizontalAlignment = Alignment.Start
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = if (contentState.canTapCandidates && primaryCandidateIdx != null) {
                        Modifier.clickable { callbacks.onSelectCandidate(primaryCandidateIdx) }
                    } else {
                        Modifier
                    }
                ) {
                    Text(
                        text = "✦",
                        color = chrome.starColor,
                        fontSize = 10.5.sp,
                        lineHeight = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = contentState.displayHeaderText,
                        color = chrome.headerTextColor,
                        fontSize = 13.sp,
                        lineHeight = 15.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = LocalCyberMonoFont.current,
                        maxLines = 1,
                        overflow = TextOverflow.Clip
                    )
                }

                if (contentState.slots.isNotEmpty()) {
                    CloudCandidateSlotStrip(
                        contentState = contentState,
                        themeStyle = themeStyle,
                        onSelectCandidate = callbacks.onSelectCandidate
                    )
                }
            }
        }
    }
}

@Composable
private fun CloudEnglishKeycapPreviewContent(keycapPreview: String, themeStyle: CandidateBarThemeStyle) {
    val chrome = resolveCloudBubbleChromePalette(themeStyle)
    val shownText = formatEnglishStreakPreview(keycapPreview)
    val (fontSizeSp, lineHeightSp) = when {
        shownText.length <= 8 -> 19.sp to 23.sp
        shownText.length <= 12 -> 16.5.sp to 20.sp
        else -> 14.5.sp to 18.sp
    }
    val previewShape = RoundedCornerShape(10.dp)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .defaultMinSize(minWidth = 36.dp, minHeight = 32.dp)
            .clip(previewShape)
            .background(chrome.keycapPreviewBg)
            .then(
                if (chrome.keycapPreviewBorder.alpha > 0.005f) {
                    Modifier.border(1.dp, chrome.keycapPreviewBorder, previewShape)
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 10.dp, vertical = 3.dp)
    ) {
        Text(
            text = shownText,
            color = chrome.keycapPreviewText,
            fontSize = fontSizeSp,
            lineHeight = lineHeightSp,
            letterSpacing = 0.4.sp,
            fontWeight = FontWeight.ExtraBold,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip
        )
    }
}

@Composable
private fun CloudCandidateSlotStrip(
    contentState: CloudInnerContentState,
    themeStyle: CandidateBarThemeStyle,
    onSelectCandidate: (Int) -> Unit
) {
    val scrollHolder = contentState.scrollHolder
    val visibleSlots = remember(contentState.slots) {
        contentState.slots.filter { it.candidate != null && it.globalIndex != null }
    }
    Box(
        modifier = Modifier.onSizeChanged { scrollHolder.candViewportWidthPx = it.width }
    ) {
        Row(
            modifier = if (contentState.shieldTouches) {
                Modifier.horizontalScroll(scrollHolder.scrollState)
            } else {
                Modifier.passiveHorizontalScrollLayout(scrollHolder.scrollState)
            },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            visibleSlots.forEachIndexed { slotIdx, cell ->
                val idx = cell.globalIndex ?: return@forEachIndexed
                CloudCandidateChip(
                    cell = cell,
                    themeStyle = themeStyle,
                    canTapCandidates = contentState.canTapCandidates,
                    startHitPadDp = if (slotIdx == 0) 4.dp else 3.dp,
                    endHitPadDp = if (slotIdx == visibleSlots.lastIndex) 4.dp else 3.dp,
                    topHitPadDp = 3.dp,
                    bottomHitPadDp = 4.dp,
                    onPositionedPrimaryX = { left, right ->
                        scrollHolder.primaryLeftPx = left
                        scrollHolder.primaryRightPx = right
                    },
                    onClick = { onSelectCandidate(idx) }
                )
            }
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun CloudCandidateChip(
    cell: CandidateCellSlot,
    themeStyle: CandidateBarThemeStyle,
    canTapCandidates: Boolean,
    startHitPadDp: Dp = 0.dp,
    endHitPadDp: Dp = 0.dp,
    topHitPadDp: Dp = 0.dp,
    bottomHitPadDp: Dp = 0.dp,
    onPositionedPrimaryX: (Int, Int) -> Unit,
    onClick: () -> Unit
) {
    val candidateText = cell.candidate?.text ?: return
    val isPrimary = cell.isPagePrimary
    val chipShape = RoundedCornerShape(if (isPrimary) 13.dp else 11.dp)
    val palette = resolveCloudChipPalette(isPrimary = isPrimary, visualTheme = themeStyle.visualTheme)
    Box(
        modifier = Modifier
            .then(
                if (isPrimary) {
                    Modifier.onGloballyPositioned { coords ->
                        val x = coords.positionInParent().x.roundToInt()
                        onPositionedPrimaryX(x, x + coords.size.width)
                    }
                } else {
                    Modifier
                }
            )
            .then(if (canTapCandidates) Modifier.clickable { onClick() } else Modifier)
            .padding(start = startHitPadDp, end = endHitPadDp, top = topHitPadDp, bottom = bottomHitPadDp)
    ) {
        Row(
            modifier = Modifier
                .defaultMinSize(minHeight = if (isPrimary) 34.dp else 32.dp)
                .clip(chipShape)
                .background(palette.backgroundColor)
                .padding(horizontal = if (isPrimary) 11.dp else 9.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.5.dp)
        ) {
            if (!isPrimary || cell.slot != 0) {
                Text(
                    text = cell.badge,
                    color = palette.badgeColor,
                    fontSize = 12.sp,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.ExtraBold,
                    fontFamily = LocalCyberMonoFont.current
                )
            }
            Text(
                text = candidateText,
                color = palette.textColor,
                fontSize = if (isPrimary) 21.sp else 17.5.sp,
                lineHeight = if (isPrimary) 25.sp else 21.sp,
                fontWeight = if (isPrimary) FontWeight.ExtraBold else FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}
