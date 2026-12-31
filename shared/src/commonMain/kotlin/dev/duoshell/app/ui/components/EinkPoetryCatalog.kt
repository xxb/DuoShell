/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ui.components

import dev.duoime.core.model.ChineseVariant
import dev.duoime.engine.lite.ChineseConverter
import dev.duoshell.app.settings.AppLanguage
import kotlin.concurrent.Volatile

data class EinkPoemEntry(
    val couplet: String,
    val poet: String,
    val seal: String,
    val englishCouplet: String,
    val englishPoet: String
)

data class ResolvedEinkPoem(
    val couplet: String,
    val poet: String,
    val seal: String,
    val isEnglish: Boolean,
    val isTraditional: Boolean
)

/**
 * Curated classical Chinese landscape & Zen couplets for the E-Ink poetry scroll theater.
 * Supports Simplified Chinese, OpenCC-aligned Traditional conversion via [ChineseConverter.toTraditional],
 * and clean English poetic fallback when [AppLanguage.EN] is active.
 */
object EinkPoetryCatalog {
    val entries: List<EinkPoemEntry> = listOf(
        EinkPoemEntry(
            couplet = "孤舟蓑笠翁，独钓寒江雪。",
            poet = "柳宗元",
            seal = "雪",
            englishCouplet = "A lone boat in straw cloak,\nfishing the cold river snow.",
            englishPoet = "Liu Zongyuan"
        ),
        EinkPoemEntry(
            couplet = "行到水穷处，坐看云起时。",
            poet = "王维",
            seal = "禅",
            englishCouplet = "Walk until the stream ends,\nsit and watch the clouds rise.",
            englishPoet = "Wang Wei"
        ),
        EinkPoemEntry(
            couplet = "空山不见人，但闻人语响。",
            poet = "王维",
            seal = "静",
            englishCouplet = "In empty hills no one is seen,\nyet echoes of voices carry far.",
            englishPoet = "Wang Wei"
        ),
        EinkPoemEntry(
            couplet = "明月松间照，清泉石上流。",
            poet = "王维",
            seal = "泉",
            englishCouplet = "Bright moon shines through the pines,\nclear spring flows over stone.",
            englishPoet = "Wang Wei"
        ),
        EinkPoemEntry(
            couplet = "采菊东篱下，悠然见南山。",
            poet = "陶渊明",
            seal = "菊",
            englishCouplet = "Picking asters by the east hedge,\ncalmly gazing at the southern hills.",
            englishPoet = "Tao Yuanming"
        ),
        EinkPoemEntry(
            couplet = "春潮带雨晚来急，野渡无人舟自横。",
            poet = "韦应物",
            seal = "渡",
            englishCouplet = "Spring tide and evening rain run swift;\nby the wild ferry an empty boat drifts.",
            englishPoet = "Wei Yingwu"
        ),
        EinkPoemEntry(
            couplet = "回首向来萧瑟处，也无风雨也无晴。",
            poet = "苏轼",
            seal = "晴",
            englishCouplet = "Looking back along the windswept path:\nneither storm nor clear sky remains.",
            englishPoet = "Su Shi"
        ),
        EinkPoemEntry(
            couplet = "水光潋滟晴方好，山色空蒙雨亦奇。",
            poet = "苏轼",
            seal = "湖",
            englishCouplet = "Rippling water gleams in sunny grace;\nmisty hills shine strange and fair in rain.",
            englishPoet = "Su Shi"
        ),
        EinkPoemEntry(
            couplet = "绿蚁新醅酒，红泥小火炉。",
            poet = "白居易",
            seal = "炉",
            englishCouplet = "Freshly brewed jade-foam wine,\na small red-clay charcoal brazier.",
            englishPoet = "Bai Juyi"
        ),
        EinkPoemEntry(
            couplet = "一道残阳铺水中，半江瑟瑟半江红。",
            poet = "白居易",
            seal = "江",
            englishCouplet = "A slant of setting sun spans the stream,\nhalf emerald shadow, half crimson gleam.",
            englishPoet = "Bai Juyi"
        ),
        EinkPoemEntry(
            couplet = "无风水面琉璃滑，不觉船移。",
            poet = "欧阳修",
            seal = "舟",
            englishCouplet = "Windless water smooth as glazed glass;\nthe skiff glides onward unnoticed.",
            englishPoet = "Ouyang Xiu"
        ),
        EinkPoemEntry(
            couplet = "夜来风雨声，花落知多少。",
            poet = "孟浩然",
            seal = "春",
            englishCouplet = "Through the night came wind and rain;\nwho knows how many blossoms fell.",
            englishPoet = "Meng Haoran"
        ),
        EinkPoemEntry(
            couplet = "野旷天低树，江清月近人。",
            poet = "孟浩然",
            seal = "月",
            englishCouplet = "Wide plains sink the sky below the trees;\nclear river brings the moon near.",
            englishPoet = "Meng Haoran"
        ),
        EinkPoemEntry(
            couplet = "月落乌啼霜满天，江枫渔火对愁眠。",
            poet = "张继",
            seal = "霜",
            englishCouplet = "Moon sets, crows cry, frost fills the sky;\nriver maples face fishing lamps.",
            englishPoet = "Zhang Ji"
        ),
        EinkPoemEntry(
            couplet = "青箬笠，绿蓑衣，斜风细雨不须归。",
            poet = "张志和",
            seal = "渔",
            englishCouplet = "Bamboo hat and green sedge cloak;\nin slanting rain no need to return.",
            englishPoet = "Zhang Zhihe"
        ),
        EinkPoemEntry(
            couplet = "众鸟高飞尽，孤云独去闲。",
            poet = "李白",
            seal = "闲",
            englishCouplet = "All birds have flown high out of sight;\na lone cloud drifts away at ease.",
            englishPoet = "Li Bai"
        ),
        EinkPoemEntry(
            couplet = "桃花流水窅然去，别有天地非人间。",
            poet = "李白",
            seal = "仙",
            englishCouplet = "Peach petals and flowing water vanish;\nanother heaven and earth beyond the world.",
            englishPoet = "Li Bai"
        ),
        EinkPoemEntry(
            couplet = "迟日江山丽，春风花草香。",
            poet = "杜甫",
            seal = "春",
            englishCouplet = "Lingering sun graces rivers and hills;\nspring breeze carries fragrance of flowers.",
            englishPoet = "Du Fu"
        ),
        EinkPoemEntry(
            couplet = "湖光秋月两相和，潭面无风镜未磨。",
            poet = "刘禹锡",
            seal = "镜",
            englishCouplet = "Lake gleam and autumn moon in harmony;\ncalm water like an unpolished mirror.",
            englishPoet = "Liu Yuxi"
        ),
        EinkPoemEntry(
            couplet = "小楼一夜听春雨，深巷明朝卖杏花。",
            poet = "陆游",
            seal = "雨",
            englishCouplet = "Listening all night to spring rain aloft;\ndown deep lanes at dawn, apricot blooms.",
            englishPoet = "Lu You"
        ),
        EinkPoemEntry(
            couplet = "疏影横斜水清浅，暗香浮动月黄昏。",
            poet = "林逋",
            seal = "梅",
            englishCouplet = "Sparse shadows slant across shallow water;\nsubtle scent drifts beneath the dusk moon.",
            englishPoet = "Lin Bu"
        ),
        EinkPoemEntry(
            couplet = "曲径通幽处，禅房花木深。",
            poet = "常建",
            seal = "幽",
            englishCouplet = "A winding path leads to quiet seclusion;\nby the Zen hall, blossoms and trees grow deep.",
            englishPoet = "Chang Jian"
        ),
        EinkPoemEntry(
            couplet = "春有百花秋有月，夏有凉风冬有雪。",
            poet = "无门慧开",
            seal = "心",
            englishCouplet = "Spring brings blossoms, autumn the moon;\nsummer cool breezes, winter the snow.",
            englishPoet = "Wumen Huikai"
        ),
        EinkPoemEntry(
            couplet = "江天一色无纤尘，皎皎空中孤月轮。",
            poet = "张若虚",
            seal = "月",
            englishCouplet = "River and sky merge without a speck of dust;\nserene in high air shines the lone full moon.",
            englishPoet = "Zhang Ruoxu"
        )
    )

    val size: Int
        get() = entries.size

    private val fallbackConverter = ChineseConverter(
        charMap = mapOf(
            '东' to "東", '两' to "兩", '丽' to "麗", '乌' to "烏",
            '云' to "雲", '众' to "衆", '凉' to "涼", '刘' to "劉",
            '别' to "別", '动' to "動", '卖' to "賣", '听' to "聽",
            '响' to "響", '声' to "聲", '处' to "處", '对' to "對",
            '尘' to "塵", '尽' to "盡", '带' to "帶", '应' to "應",
            '开' to "開", '张' to "張", '归' to "歸", '径' to "徑",
            '无' to "無", '时' to "時", '旷' to "曠", '来' to "來",
            '枫' to "楓", '树' to "樹", '楼' to "樓", '横' to "橫",
            '欧' to "歐", '残' to "殘", '浅' to "淺", '渊' to "淵",
            '渔' to "漁", '游' to "遊", '滟' to "灩", '满' to "滿",
            '潋' to "瀲", '炉' to "爐", '独' to "獨", '禅' to "禪",
            '穷' to "窮", '篱' to "籬", '红' to "紅", '纤' to "纖",
            '细' to "細", '继' to "繼", '维' to "維", '绿' to "綠",
            '苏' to "蘇", '萧' to "蕭", '虚' to "虛", '蚁' to "蟻",
            '见' to "見", '觉' to "覺", '语' to "語", '轮' to "輪",
            '轼' to "軾", '迟' to "遲", '采' to "採", '钓' to "釣",
            '铺' to "鋪", '锡' to "錫", '镜' to "鏡", '门' to "門",
            '闲' to "閒", '间' to "間", '闻' to "聞", '阳' to "陽",
            '陆' to "陸", '静' to "靜", '韦' to "韋", '须' to "須",
            '风' to "風", '飞' to "飛", '鸟' to "鳥", '黄' to "黃"
        ),
        phraseMap = mapOf(
            "陆游" to "陸游"
        ),
        maxPhraseLen = 2
    )

    @Volatile
    private var installedConverter: ChineseConverter? = null

    fun installConverter(converter: ChineseConverter) {
        installedConverter = converter
    }

    fun activeConverter(): ChineseConverter = installedConverter ?: fallbackConverter

    fun poemAt(index: Int): EinkPoemEntry {
        val safeIdx = ((index % entries.size) + entries.size) % entries.size
        return entries[safeIdx]
    }

    fun resolveDisplayPoem(
        index: Int,
        appLanguage: AppLanguage,
        chineseVariant: ChineseVariant,
        converter: ChineseConverter = activeConverter()
    ): ResolvedEinkPoem {
        val entry = poemAt(index)
        val useTraditional = appLanguage == AppLanguage.ZH_TW || chineseVariant == ChineseVariant.TRADITIONAL
        if (appLanguage == AppLanguage.EN) {
            val seal = if (useTraditional) converter.toTraditional(entry.seal) else entry.seal
            return ResolvedEinkPoem(
                couplet = entry.englishCouplet,
                poet = entry.englishPoet,
                seal = seal,
                isEnglish = true,
                isTraditional = useTraditional
            )
        }
        return if (useTraditional) {
            ResolvedEinkPoem(
                couplet = converter.toTraditional(entry.couplet),
                poet = converter.toTraditional(entry.poet),
                seal = converter.toTraditional(entry.seal),
                isEnglish = false,
                isTraditional = true
            )
        } else {
            ResolvedEinkPoem(
                couplet = entry.couplet,
                poet = entry.poet,
                seal = entry.seal,
                isEnglish = false,
                isTraditional = false
            )
        }
    }
}
