/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.deck

import android.content.Context
import dev.duoshell.app.platform.asDeckAssetTextReader

fun DeckLayoutConfig.Companion.loadFromAssets(
    context: Context,
    assetPath: String = DEFAULT_LAYOUT_ASSET_PATH
): DeckLayoutConfig = load(context.asDeckAssetTextReader(), assetPath)
