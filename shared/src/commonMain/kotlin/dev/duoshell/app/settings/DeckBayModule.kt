/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.settings

import kotlinx.serialization.Serializable

/**
 * Modular upper-deck bay slots rendered above the auxiliary 2×3 / 2×6 clusters.
 * `Json { coerceInputValues = true }` safely falls back unknown values to defaults.
 */
@Serializable
enum class DeckBayModule(
    val icon: String,
    val shortLabel: String,
    val settingsLabel: String
) {
    WHITEBOARD(
        icon = "🎨",
        shortLabel = "白板",
        settingsLabel = "🎨 白板 (Whiteboard)"
    ),
    TELEMETRY(
        icon = "📊",
        shortLabel = "监控",
        settingsLabel = "📊 监控 (Telemetry)"
    ),
    LIVE_BOARD(
        icon = "📡",
        shortLabel = "看板",
        settingsLabel = "📡 看板 (Live Board)"
    ),
    TRACKPAD(
        icon = "⇅",
        shortLabel = "触控",
        settingsLabel = "⇅ 触控 (Trackpad)"
    ),
    QUICK_SHELF(
        icon = "⚡",
        shortLabel = "快捷",
        settingsLabel = "⚡ 快捷 (Quick Shelf)"
    ),
    THEATER(
        icon = "🎭",
        shortLabel = "剧场",
        settingsLabel = "🎭 剧场 (Theater)"
    ),
    NONE(
        icon = "✕",
        shortLabel = "关闭",
        settingsLabel = "✕ 关闭 (None)"
    );

    /** Compact label for the 22dp upper-bay micro switcher bar. */
    val switcherChipLabel: String
        get() = if (this == NONE) icon else "$icon $shortLabel"
}

/** Thematic grouping used by smart theater auto-rotation pools. */
enum class TheaterStyleGroup {
    CYBER_ARCADE,
    COZY_ANIME,
    EINK_INK
}

/** Selectable duel matchups and atmosphere scenes for the Cyber Theater bay module. */
@Serializable
enum class TheaterMatchup(
    val badgeLabel: String,
    val styleGroup: TheaterStyleGroup = TheaterStyleGroup.CYBER_ARCADE
) {
    GUAN_YU_VS_QIN_QIONG("⚔️ 关公战秦琼"),
    WUKONG_VS_SUPERMAN("⚡ 齐天战星侠"),
    CYBER_DUNGEON_ROGUE("🗡️ 赛博地牢"),
    NEON_PACHINKO_REACTOR("🫧 弹珠反应堆"),
    ORBITAL_MISSILE_DEFENSE("🚀 轨道防空阵"),
    CYBER_BONGO_CAT("🐈 赛博黑客猫"),
    GHIBLI_MEADOW_TRAIN("🌿 风之丘列车", TheaterStyleGroup.COZY_ANIME),
    CALCIFER_COZY_HEARTH("🔥 暖炉小火灵", TheaterStyleGroup.COZY_ANIME),
    MAGICAL_STAR_CIRCLE("🪄 星月法阵", TheaterStyleGroup.COZY_ANIME),
    LOFI_RAINY_STUDY("🍵 雨夜读书少女", TheaterStyleGroup.COZY_ANIME),
    SKY_SAKURA_ISLAND("🌸 云海樱花岛", TheaterStyleGroup.COZY_ANIME),
    SKETCH_PHYSICS_SANDBOX("🫧 物理涂鸦箱", TheaterStyleGroup.COZY_ANIME),
    EINK_POETRY_SCROLL("🛶 寒江诗卷", TheaterStyleGroup.EINK_INK),
    EINK_ZEN_BAMBOO("🎋 水墨枯山水", TheaterStyleGroup.EINK_INK),
    EINK_FLIP_HOURGLASS("⏳ 翻页钟沙漏", TheaterStyleGroup.EINK_INK),
    EINK_BONSAI_GROWTH("🌱 像素盆栽", TheaterStyleGroup.EINK_INK);

    val isArcadeFighter: Boolean
        get() = this == GUAN_YU_VS_QIN_QIONG || this == WUKONG_VS_SUPERMAN

    val isCozyAnime: Boolean
        get() = styleGroup == TheaterStyleGroup.COZY_ANIME

    val isEinkInk: Boolean
        get() = styleGroup == TheaterStyleGroup.EINK_INK

    fun next(): TheaterMatchup = entries[(ordinal + 1) % entries.size]
}

/** Auto-rotation schedule modes for the Cyber Theater bay. */
@Serializable
enum class TheaterRotationMode(
    val compactBadge: String,
    val chipLabel: String,
    val settingsLabel: String
) {
    OFF("📌", "📌 固定", "📌 固定当前 (Off)"),
    ALL("🔁", "🔁 全部", "🔁 全部轮换 (All)"),
    COZY_ANIME("🌸", "🌸 治愈", "🌸 治愈/二次元轮换 (Cozy & Anime)"),
    CYBER_ARCADE("⚔️", "⚔️ 街机", "⚔️ 赛博/街机轮换 (Cyber & Arcade)"),
    EINK_INK("🖋️", "🖋️ 墨水", "🖋️ 墨水极简轮换 (E-Ink)");

    fun nextMode(): TheaterRotationMode = entries[(ordinal + 1) % entries.size]

    fun pool(allEntries: List<TheaterMatchup> = TheaterMatchup.entries): List<TheaterMatchup> = when (this) {
        OFF, ALL -> allEntries
        COZY_ANIME -> allEntries.filter { it.isCozyAnime }.ifEmpty { allEntries }
        CYBER_ARCADE -> allEntries.filter { it.styleGroup == TheaterStyleGroup.CYBER_ARCADE }.ifEmpty { allEntries }
        EINK_INK -> allEntries.filter { it.isEinkInk }.ifEmpty { allEntries }
    }

    fun nextInPool(current: TheaterMatchup, allEntries: List<TheaterMatchup> = TheaterMatchup.entries): TheaterMatchup {
        if (this == OFF) {
            return if (allEntries.isEmpty()) {
                current.next()
            } else {
                val idx = allEntries.indexOf(current)
                if (idx < 0) allEntries.first() else allEntries[(idx + 1) % allEntries.size]
            }
        }
        val groupPool = pool(allEntries)
        if (groupPool.isEmpty()) return current.next()
        val idx = groupPool.indexOf(current)
        return if (idx < 0) groupPool.first() else groupPool[(idx + 1) % groupPool.size]
    }
}

const val DEFAULT_THEATER_ROTATION_SECONDS = 90
val THEATER_ROTATION_INTERVAL_OPTIONS = listOf(45, 90, 180)

fun sanitizeTheaterRotationSeconds(seconds: Int): Int =
    if (seconds in 15..600) seconds else DEFAULT_THEATER_ROTATION_SECONDS
