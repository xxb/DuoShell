/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.duoshell.app.settings.TheaterMatchup
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.EinkMonochromeColors
import dev.duoshell.app.ui.theme.LocalChineseVariant
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.LocalDeckVisualTheme
import dev.duoshell.app.ui.theme.LocalEinkKaleidoAccent
import dev.duoshell.app.ui.theme.isEink
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

private val EINK_KALEIDO_SEAL_RED = Color(0xFFB8332A)

@Composable
internal fun EinkPoetryScrollOverlay(
    scroll: EinkPoetryScrollSnapshot,
    isNarrowWidth: Boolean,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val appLanguage = LocalAppStrings.current.effectiveLanguage
    val chineseVariant = LocalChineseVariant.current
    val isKaleidoAccent = LocalEinkKaleidoAccent.current
    val monoFont = LocalCyberMonoFont.current
    val poem = remember(scroll.poemIndex, appLanguage, chineseVariant) {
        EinkPoetryCatalog.resolveDisplayPoem(
            index = scroll.poemIndex,
            appLanguage = appLanguage,
            chineseVariant = chineseVariant
        )
    }
    val revealedText = remember(poem, scroll.poemIndex, scroll.revealedChars, scroll.isComplete) {
        resolveRevealedPoetryText(poem, scroll)
    }
    val sealColor = if (isKaleidoAccent) EINK_KALEIDO_SEAL_RED else EinkMonochromeColors.PureBlack
    val compactTypography = isNarrowWidth || poem.isEnglish
    val verseSizeSp = with(density) { (if (compactTypography) 10.dp else 11.5.dp).toSp() }
    val verseLineHeightSp = with(density) { (if (compactTypography) 13.dp else 15.dp).toSp() }

    Column(
        modifier = modifier
            .fillMaxWidth(if (isNarrowWidth) 0.78f else 0.72f)
            .padding(start = 8.dp, end = 6.dp, top = 27.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        if (revealedText.isNotEmpty()) {
            Text(
                text = revealedText,
                color = EinkMonochromeColors.PureBlack,
                fontFamily = monoFont,
                fontWeight = FontWeight.Medium,
                fontSize = verseSizeSp,
                lineHeight = verseLineHeightSp,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "— ${poem.poet}",
                color = EinkMonochromeColors.PureBlack,
                fontFamily = monoFont,
                fontSize = with(density) { 8.5.dp.toSp() },
                lineHeight = with(density) { 10.5.dp.toSp() },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (scroll.sealStamped) {
                EinkPoetrySealStamp(seal = poem.seal, sealColor = sealColor)
            }
        }
    }
}

@Composable
private fun EinkPoetrySealStamp(seal: String, sealColor: Color) {
    val density = LocalDensity.current
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .background(EinkMonochromeColors.PureWhite, RoundedCornerShape(2.dp))
            .border(1.2.dp, sealColor, RoundedCornerShape(2.dp))
            .padding(horizontal = 4.dp, vertical = 1.dp)
    ) {
        Text(
            text = seal,
            color = sealColor,
            fontFamily = LocalCyberMonoFont.current,
            fontWeight = FontWeight.Bold,
            fontSize = with(density) { 8.5.dp.toSp() },
            lineHeight = with(density) { 10.dp.toSp() },
            maxLines = 1
        )
    }
}

private fun resolveRevealedPoetryText(poem: ResolvedEinkPoem, scroll: EinkPoetryScrollSnapshot): String = when {
    scroll.isComplete -> poem.couplet
    scroll.revealedChars <= 0 -> ""
    !poem.isEnglish -> poem.couplet.take(scroll.revealedChars.coerceIn(0, poem.couplet.length))
    else -> {
        val baseLen = EinkPoetryCatalog.poemAt(scroll.poemIndex).couplet.length.coerceAtLeast(1)
        val targetLen = ((scroll.revealedChars.toFloat() / baseLen) * poem.couplet.length)
            .roundToInt()
            .coerceIn(0, poem.couplet.length)
        poem.couplet.take(targetLen)
    }
}

@Composable
internal fun MatchupCapsuleChip(matchup: TheaterMatchup, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val accent = matchupAccentColor(matchup)
    val isEinkStyle = LocalTheaterEinkStyle.current || LocalDeckVisualTheme.current.isEink || matchup.isEinkInk
    val chipColors = resolveTheaterHudChipColors(
        isEinkStyle = isEinkStyle,
        darkFill = Color(0xFF0A1022).copy(alpha = 0.78f),
        darkBorder = accent.copy(alpha = 0.72f),
        darkText = Color(0xFFF3F8FF)
    )
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(20.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(chipColors.fill)
            .border(if (isEinkStyle) 1.dp else 0.85.dp, chipColors.border, RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp)
    ) {
        Text(
            text = LocalAppStrings.current.theaterMatchupLabel(matchup),
            color = chipColors.text,
            fontSize = with(density) { 8.5.dp.toSp() },
            lineHeight = with(density) { 10.dp.toSp() },
            fontWeight = FontWeight.SemiBold,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun IntensityBadgeChip(intensity: BattleIntensity, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val accent = theaterIntensityAccent(intensity)
    val bgAlpha = if (intensity == BattleIntensity.CLIMAX) 0.28f else 0.16f
    val isEinkStyle = LocalTheaterEinkStyle.current || LocalDeckVisualTheme.current.isEink
    val chipColors = resolveTheaterHudChipColors(
        isEinkStyle = isEinkStyle,
        darkFill = accent.copy(alpha = bgAlpha),
        darkBorder = accent.copy(alpha = 0.78f),
        darkText = accent
    )
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(19.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(chipColors.fill)
            .border(if (isEinkStyle) 1.dp else 0.8.dp, chipColors.border, RoundedCornerShape(5.dp))
            .padding(horizontal = 5.dp)
    ) {
        Text(
            text = LocalAppStrings.current.theaterIntensityLabel(intensity),
            color = chipColors.text,
            fontSize = with(density) { 8.dp.toSp() },
            lineHeight = with(density) { 9.5.dp.toSp() },
            fontWeight = FontWeight.Bold,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
internal fun ComboPulseBadge(
    comboCount: Int,
    intensity: BattleIntensity,
    phaseSec: Float,
    compactText: Boolean,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val isEinkStyle = LocalTheaterEinkStyle.current || LocalDeckVisualTheme.current.isEink
    val pulse = if (!isEinkStyle && intensity == BattleIntensity.CLIMAX) {
        0.5f + 0.5f * abs(sin(phaseSec * 7.5f))
    } else {
        0.25f
    }
    val accent = if (intensity == BattleIntensity.CLIMAX) TheaterColors.SolarAmber else TheaterColors.Cyan
    val chipColors = resolveTheaterHudChipColors(
        isEinkStyle = isEinkStyle,
        darkFill = accent.copy(alpha = 0.14f + 0.18f * pulse),
        darkBorder = accent.copy(alpha = 0.65f + 0.3f * pulse),
        darkText = TheaterColors.GoldCore
    )
    val text = if (compactText) "×$comboCount" else "${LocalAppStrings.current.deck.theaterComboPrefix}$comboCount"
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(19.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(chipColors.fill)
            .border(if (isEinkStyle) 1.dp else 0.8.dp, chipColors.border, RoundedCornerShape(5.dp))
            .padding(horizontal = 5.dp)
    ) {
        Text(
            text = text,
            color = chipColors.text,
            fontSize = with(density) { 8.dp.toSp() },
            lineHeight = with(density) { 9.5.dp.toSp() },
            fontWeight = FontWeight.ExtraBold,
            fontFamily = LocalCyberMonoFont.current,
            maxLines = 1,
            softWrap = false
        )
    }
}
