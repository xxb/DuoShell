/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

/**
 * Pure coordinate math helper for clamping, normalizing, cursor-anchoring, and cloud docking
 * of floating IME candidate overlays across Android and iOS.
 */
object FloatingCandidatePlacement :
    FloatingBarPlacementApi by FloatingBarPlacementSolver,
    FingerCloudPlacementApi by FingerCloudPlacementSolver {
    const val DEFAULT_CLOUD_VERTICAL_GAP_DP = 58f
    const val DEFAULT_CLOUD_DOCK_GAP_DP = 10f
    const val DEFAULT_CLOUD_DOCK_LIFT_DP = 18f
    const val DEFAULT_CLOUD_ARC_PEAK_DP = 12f
    const val DEFAULT_CLOUD_SPROUT_OVERLAP_DP = 8f
    const val DEFAULT_CLOUD_EMERGE_MS = 340L
    const val DEFAULT_CLOUD_TOUCH_ENABLE_DELAY_MS = 210L
    const val DEFAULT_CLOUD_AUTO_HIDE_MS = 2200L
    const val DEFAULT_CLOUD_EXIT_ANIM_MS = 180L

    const val DEFAULT_CANDIDATE_ROW_HEIGHT_DP = 48f
    const val MIN_COMFORT_CANDIDATE_ROW_HEIGHT_DP = 36f
    const val MIN_EMERGENCY_CANDIDATE_ROW_HEIGHT_DP = 28f
    const val DEFAULT_CANDIDATE_GAP_DP = 6f
    const val COMPACT_CANDIDATE_GAP_DP = 4f
    const val MIN_EMERGENCY_CANDIDATE_GAP_DP = 3f
    const val DEFAULT_CANDIDATE_VERTICAL_PAD_DP = 7f
    const val COMPACT_CANDIDATE_VERTICAL_PAD_DP = 5f
    const val MIN_EMERGENCY_CANDIDATE_VERTICAL_PAD_DP = 3f
    const val DEFAULT_CANDIDATE_HEADER_HEIGHT_DP = 26f
    const val MIN_EMERGENCY_CANDIDATE_HEADER_HEIGHT_DP = 22f
    const val MIN_EMERGENCY_T9_CHIP_HEIGHT_DP = 28f
    const val CANDIDATE_VIEWPORT_MAX_HEIGHT_RATIO = 0.44f
}
