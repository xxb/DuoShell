/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.duoshell.app.platform.LocalPlatformCapabilities
import dev.duoshell.app.settings.AppSettings
import dev.duoshell.app.ui.components.liquidGlassPanel
import dev.duoshell.app.ui.dock.rememberEffectiveBottomDockHeightDp
import dev.duoshell.app.ui.i18n.AppStrings
import dev.duoshell.app.ui.i18n.LocalAppStrings
import dev.duoshell.app.ui.theme.LocalCyberMonoFont
import dev.duoshell.app.ui.theme.NeonGlassColors
import dev.duoshell.app.ui.theme.themeSurfaceTokens

@Immutable
private data class SettingsHostContext(
    val settings: AppSettings,
    val bounds: SettingsLayoutBounds,
    val strings: AppStrings,
    val selectedCategory: SettingsCategory,
    val visibleCategories: List<SettingsCategory>,
    val platformHooks: SettingsPlatformHooks,
    val onUpdate: ((AppSettings) -> AppSettings) -> Unit
)

@Immutable
private data class SettingsHostActions(
    val onSelectCategory: (SettingsCategory) -> Unit,
    val onBackToCategories: () -> Unit,
    val onRequestReset: () -> Unit,
    val onDismiss: () -> Unit
)

@Composable
fun SettingsDialogHost(
    settings: AppSettings,
    viewport: SettingsViewportConfig,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    onDismiss: () -> Unit,
    platformHooks: SettingsPlatformHooks = SettingsPlatformHooks()
) {
    val strings = LocalAppStrings.current
    val capabilities = LocalPlatformCapabilities.current
    val visibleCategories = remember(capabilities) { visibleSettingsCategories(capabilities) }
    val effectiveDockHeightDp = rememberEffectiveBottomDockHeightDp()
    val bounds = remember(settings, viewport, effectiveDockHeightDp) {
        resolveSettingsLayoutBounds(
            settings = settings,
            screenWidthDp = viewport.screenWidthDp,
            screenHeightDp = viewport.screenHeightDp,
            effectiveDockHeightDp = effectiveDockHeightDp,
            displayEnv = SettingsDisplayEnv(
                dualScreenActive = viewport.dualScreenActive,
                dualScreenAvailable = viewport.dualScreenAvailable
            )
        )
    }
    var selectedCategory by rememberSaveable { mutableStateOf(SettingsCategory.GENERAL) }
    var narrowInDetail by rememberSaveable { mutableStateOf(false) }
    var showResetConfirm by remember { mutableStateOf(false) }
    val detailScrollState = rememberScrollState()
    val resolvedCategory = if (selectedCategory in visibleCategories) {
        selectedCategory
    } else {
        visibleCategories.firstOrNull() ?: SettingsCategory.GENERAL
    }

    LaunchedEffect(resolvedCategory, narrowInDetail) {
        detailScrollState.scrollTo(0)
    }

    val context = SettingsHostContext(
        settings = settings,
        bounds = bounds,
        strings = strings,
        selectedCategory = resolvedCategory,
        visibleCategories = visibleCategories,
        platformHooks = platformHooks,
        onUpdate = onUpdate
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 8.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            val layoutMode = resolveSettingsDialogLayoutMode(maxWidth.value)
            val (widthFraction, heightFraction) = resolveSettingsDialogSizeFractions(layoutMode)
            val tokens = themeSurfaceTokens(settings.visualTheme)
            val intensity = settings.neonGlassIntensity

            Surface(
                modifier = Modifier
                    .fillMaxWidth(widthFraction)
                    .fillMaxHeight(heightFraction),
                shape = RoundedCornerShape(14.dp),
                color = Color.Transparent,
                shadowElevation = 18.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(14.dp))
                        .liquidGlassPanel(
                            visualTheme = settings.visualTheme,
                            intensity = intensity,
                            cornerRadius = 14.dp,
                            classicFill = tokens.panelBg,
                            classicBorder = tokens.border,
                            glassFill = NeonGlassColors.GlassOverlay.copy(alpha = 0.90f),
                            topLeftRim = NeonGlassColors.NeonCyanSoft.copy(alpha = 0.42f + 0.24f * intensity),
                            bottomRightRim = NeonGlassColors.NeonPink.copy(alpha = 0.28f + 0.24f * intensity),
                            topSheenAlpha = 0.14f,
                            ambientAuroraOverlay = true,
                            strokeWidthDp = 1.2.dp
                        )
                ) {
                    val actions = SettingsHostActions(
                        onSelectCategory = { cat ->
                            selectedCategory = cat
                            if (layoutMode == SettingsDialogLayoutMode.NARROW_DRILLDOWN) {
                                narrowInDetail = true
                            }
                        },
                        onBackToCategories = { narrowInDetail = false },
                        onRequestReset = { showResetConfirm = true },
                        onDismiss = onDismiss
                    )
                    if (layoutMode == SettingsDialogLayoutMode.WIDE_SPLIT) {
                        WideSettingsBody(context, detailScrollState, actions)
                    } else {
                        NarrowSettingsBody(context, narrowInDetail, detailScrollState, actions)
                    }
                }
            }
        }
    }

    if (showResetConfirm) {
        ResetDefaultsConfirmDialog(
            visualTheme = settings.visualTheme,
            intensity = settings.neonGlassIntensity,
            onConfirm = {
                onUpdate { it.resetDialogDefaults() }
                showResetConfirm = false
            },
            onDismiss = { showResetConfirm = false }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.WideSettingsBody(
    context: SettingsHostContext,
    detailScrollState: ScrollState,
    actions: SettingsHostActions
) {
    val tokens = themeSurfaceTokens(context.settings.visualTheme)
    val strings = context.strings
    val hooks = context.platformHooks

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = strings.settings.dialogTitle,
                color = tokens.primaryAccent,
                fontWeight = FontWeight.Bold,
                fontFamily = LocalCyberMonoFont.current,
                fontSize = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${strings.settings.dialogSubtitleVersionPrefix}${hooks.appVersionName} " +
                    "· ${strings.settings.versionSummaryPrefix}${hooks.appVersionCode}",
                color = tokens.textSecondary,
                fontFamily = LocalCyberMonoFont.current,
                fontSize = 11.sp
            )
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedButton(
                onClick = actions.onRequestReset,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(strings.settings.resetDefaultsButton, fontSize = 11.sp)
            }
            TextButton(onClick = actions.onDismiss) {
                Text("${strings.common.done} ✕", color = tokens.secondaryAccent, fontWeight = FontWeight.SemiBold)
            }
        }
    }

    HorizontalDivider(color = tokens.border.copy(alpha = 0.65f))

    Row(modifier = Modifier.fillMaxWidth().weight(1f)) {
        Column(
            modifier = Modifier
                .width(220.dp)
                .fillMaxHeight()
                .background(tokens.cardBg.copy(alpha = 0.45f))
                .verticalScroll(rememberScrollState())
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            context.visibleCategories.forEach { category ->
                SettingsCategoryRailItem(
                    category = category,
                    selected = category == context.selectedCategory,
                    context = context,
                    onClick = { actions.onSelectCategory(category) }
                )
            }
        }

        VerticalDivider(color = tokens.border.copy(alpha = 0.65f))

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .verticalScroll(detailScrollState)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SettingsDetailHeading(context = context)
            SettingsCategoryDetailPage(context = context, onRequestReset = actions.onRequestReset)
        }
    }
}

@Composable
private fun ColumnScope.NarrowSettingsBody(
    context: SettingsHostContext,
    narrowInDetail: Boolean,
    detailScrollState: ScrollState,
    actions: SettingsHostActions
) {
    val tokens = themeSurfaceTokens(context.settings.visualTheme)
    val strings = context.strings
    val hooks = context.platformHooks

    if (!narrowInDetail) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = strings.settings.dialogTitle,
                    color = tokens.primaryAccent,
                    fontWeight = FontWeight.Bold,
                    fontFamily = LocalCyberMonoFont.current,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${strings.settings.dialogSubtitleVersionPrefix}${hooks.appVersionName} " +
                        "· ${strings.settings.versionSummaryPrefix}${hooks.appVersionCode}",
                    color = tokens.textSecondary,
                    fontFamily = LocalCyberMonoFont.current,
                    fontSize = 10.sp
                )
            }
            TextButton(onClick = actions.onDismiss) {
                Text("${strings.common.done} ✕", color = tokens.secondaryAccent, fontWeight = FontWeight.SemiBold)
            }
        }

        HorizontalDivider(color = tokens.border.copy(alpha = 0.65f))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            context.visibleCategories.forEach { category ->
                SettingsCategoryDrillCard(category, context) { actions.onSelectCategory(category) }
            }
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(tokens.cardBg.copy(alpha = 0.55f))
                .padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(
                onClick = actions.onBackToCategories,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    "< ${strings.common.back}",
                    color = tokens.primaryAccent,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp
                )
            }
            Text(
                text = "${context.selectedCategory.icon} ${resolveSettingsCategoryTitle(
                    context.selectedCategory,
                    strings
                )}",
                color = tokens.textPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = 6.dp)
            )
            TextButton(
                onClick = actions.onDismiss,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    "${strings.common.done} ✕",
                    color = tokens.secondaryAccent,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp
                )
            }
        }

        HorizontalDivider(color = tokens.border.copy(alpha = 0.65f))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(detailScrollState)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SettingsCategoryDetailPage(context = context, onRequestReset = actions.onRequestReset)
        }
    }
}

@Composable
private fun SettingsCategoryRailItem(
    category: SettingsCategory,
    selected: Boolean,
    context: SettingsHostContext,
    onClick: () -> Unit
) {
    val tokens = themeSurfaceTokens(context.settings.visualTheme)
    val title = resolveSettingsCategoryTitle(category, context.strings)
    val summary = resolveSettingsCategorySummary(
        category = category,
        settings = context.settings,
        strings = context.strings,
        dualScreenActive = context.bounds.dualScreenActive,
        isPortraitLayout = context.bounds.isPortraitLayout
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = if (selected) tokens.primaryAccent.copy(alpha = 0.16f) else Color.Transparent,
        border = if (selected) BorderStroke(1.dp, tokens.primaryAccent.copy(alpha = 0.72f)) else null
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = category.icon, fontSize = 15.sp)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    color = if (selected) tokens.primaryAccent else tokens.textPrimary,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = summary,
                    color = tokens.textMuted,
                    fontSize = 10.sp,
                    lineHeight = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun SettingsCategoryDrillCard(category: SettingsCategory, context: SettingsHostContext, onClick: () -> Unit) {
    val tokens = themeSurfaceTokens(context.settings.visualTheme)
    val title = resolveSettingsCategoryTitle(category, context.strings)
    val summary = resolveSettingsCategorySummary(
        category = category,
        settings = context.settings,
        strings = context.strings,
        dualScreenActive = context.bounds.dualScreenActive,
        isPortraitLayout = context.bounds.isPortraitLayout
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = tokens.cardBg,
        border = BorderStroke(1.dp, tokens.border.copy(alpha = 0.8f))
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(tokens.primaryAccent.copy(alpha = 0.14f))
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(text = category.icon, fontSize = 16.sp)
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = title,
                    color = tokens.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = summary,
                    color = tokens.textMuted,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(text = "›", color = tokens.textSecondary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun SettingsDetailHeading(context: SettingsHostContext) {
    val tokens = themeSurfaceTokens(context.settings.visualTheme)
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = "${context.selectedCategory.icon} ${resolveSettingsCategoryTitle(
                context.selectedCategory,
                context.strings
            )}",
            color = tokens.primaryAccent,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp
        )
        Text(
            text = resolveSettingsCategorySummary(
                category = context.selectedCategory,
                settings = context.settings,
                strings = context.strings,
                dualScreenActive = context.bounds.dualScreenActive,
                isPortraitLayout = context.bounds.isPortraitLayout
            ),
            color = tokens.textMuted,
            fontSize = 11.sp
        )
    }
}

@Composable
private fun SettingsCategoryDetailPage(context: SettingsHostContext, onRequestReset: () -> Unit) {
    when (context.selectedCategory) {
        SettingsCategory.GENERAL -> GeneralSettingsPage(
            settings = context.settings,
            platformHooks = context.platformHooks,
            onUpdate = context.onUpdate,
            onRequestResetDefaults = onRequestReset
        )
        SettingsCategory.APPEARANCE -> AppearanceSettingsPage(
            settings = context.settings,
            onUpdate = context.onUpdate
        )
        SettingsCategory.LAYOUT -> DeckLayoutSettingsPage(
            settings = context.settings,
            bounds = context.bounds,
            onUpdate = context.onUpdate
        )
        SettingsCategory.IME -> ImeSettingsPage(
            settings = context.settings,
            bounds = context.bounds,
            platformHooks = context.platformHooks,
            onUpdate = context.onUpdate
        )
        SettingsCategory.AUDIO_GESTURES -> AudioGesturesSettingsPage(
            settings = context.settings,
            bounds = context.bounds,
            platformHooks = context.platformHooks,
            onUpdate = context.onUpdate
        )
        SettingsCategory.BAY_THEATER -> ModuleBayTheaterSettingsPage(
            settings = context.settings,
            bounds = context.bounds,
            onUpdate = context.onUpdate
        )
        SettingsCategory.POWER -> BackgroundPowerSettingsPage(
            settings = context.settings,
            onUpdate = context.onUpdate
        )
    }
}
