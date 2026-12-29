#!/usr/bin/env python3
# -*- coding: utf-8 -*-
# MIT License
# Copyright (c) 2026 DuoShell Contributors
#
# Build compact offline Chinese Pinyin & Simplified->Traditional dictionaries
# from 100% permissive MIT / Apache-2.0 open-source datasets:
#   - mozillazg/pinyin-data (MIT)
#   - mozillazg/phrase-pinyin-data (MIT)
#   - fxsjy/jieba word frequencies (MIT)
#   - BYVoid/OpenCC STCharacters & STPhrases (Apache-2.0)
# Includes an embedded offline fallback seed so builds still work without network.

from __future__ import annotations

import argparse
import math
import re
import sys
import urllib.request
from pathlib import Path
from typing import Dict, List, Set, Tuple

URLS = {
    "char_8105": "https://raw.githubusercontent.com/mozillazg/pinyin-data/master/kMandarin_8105.txt",
    "char_all": "https://raw.githubusercontent.com/mozillazg/pinyin-data/master/pinyin.txt",
    "phrase_py": "https://raw.githubusercontent.com/mozillazg/phrase-pinyin-data/master/pinyin.txt",
    "jieba_freq": "https://raw.githubusercontent.com/fxsjy/jieba/master/jieba/dict.txt",
    "opencc_chars": "https://raw.githubusercontent.com/BYVoid/OpenCC/master/data/dictionary/STCharacters.txt",
    "opencc_phrases": "https://raw.githubusercontent.com/BYVoid/OpenCC/master/data/dictionary/STPhrases.txt",
}

TONE_MAP = str.maketrans({
    "ā": "a", "á": "a", "ǎ": "a", "à": "a",
    "ē": "e", "é": "e", "ě": "e", "è": "e",
    "ī": "i", "í": "i", "ǐ": "i", "ì": "i",
    "ō": "o", "ó": "o", "ǒ": "o", "ò": "o",
    "ū": "u", "ú": "u", "ǔ": "u", "ù": "u",
    "ǖ": "v", "ǘ": "v", "ǚ": "v", "ǜ": "v", "ü": "v",
    "ń": "n", "ň": "n", "ǹ": "n",
    "ḿ": "m",
})

VALID_SYLLABLE_RE = re.compile(r"^[a-z]+$")
CJK_WORD_RE = re.compile(r"^[\u4e00-\u9fff]+$")

# Curated high-frequency conversational + developer / AI Agent CLI phrases
CURATED_DEV_PHRASES: List[Tuple[str, str, int]] = [
    ("ni hao", "你好", 980000),
    ("nin hao", "您好", 620000),
    ("xie xie", "谢谢", 880000),
    ("bu ke qi", "不客气", 520000),
    ("ke yi", "可以", 950000),
    ("bu ke yi", "不可以", 600000),
    ("shen me", "什么", 960000),
    ("zen me", "怎么", 930000),
    ("zen me yang", "怎么样", 760000),
    ("wei shen me", "为什么", 890000),
    ("xian zai", "现在", 920000),
    ("zhe ge", "这个", 950000),
    ("na ge", "那个", 890000),
    ("zhe li", "这里", 860000),
    ("na li", "那里", 800000),
    ("wo men", "我们", 960000),
    ("ni men", "你们", 870000),
    ("ta men", "他们", 880000),
    ("zhi dao", "知道", 910000),
    ("bu zhi dao", "不知道", 780000),
    ("mei you", "没有", 955000),
    ("yi jing", "已经", 910000),
    ("xu yao", "需要", 925000),
    ("ru guo", "如果", 915000),
    ("dan shi", "但是", 920000),
    ("yin wei", "因为", 905000),
    ("suo yi", "所以", 905000),
    ("wen ti", "问题", 940000),
    ("mei wen ti", "没问题", 790000),
    ("bang wo", "帮我", 900000),
    ("qing bang wo", "请帮我", 760000),
    ("kan yi xia", "看一下", 850000),
    ("jian cha", "检查", 860000),
    ("que ren", "确认", 850000),
    ("qu xiao", "取消", 830000),
    ("ji xu", "继续", 870000),
    ("zhi jie", "直接", 880000),
    ("완 cheng", "完成", 0),  # ignored by validator if invalid
    ("wan cheng", "完成", 900000),
    ("kai shi", "开始", 910000),
    ("jie shu", "结束", 850000),
    ("zhong wen", "中文", 880000),
    ("ying wen", "英文", 830000),
    ("shu ru fa", "输入法", 820000),
    ("shuang pin", "双拼", 780000),
    ("quan pin", "全拼", 760000),
    # AI Agent / Software Engineering / SSH / Linux high-frequency lexicon
    ("dai ma", "代码", 940000),
    ("yuan dai ma", "源代码", 780000),
    ("bian yi", "编译", 880000),
    ("yun xing", "运行", 910000),
    ("zhi xing", "执行", 890000),
    ("ce shi", "测试", 920000),
    ("dan yuan ce shi", "单元测试", 820000),
    ("xiu fu", "修复", 890000),
    ("bao cuo", "报错", 880000),
    ("cuo wu", "错误", 890000),
    ("yi chang", "异常", 850000),
    ("tiao shi", "调试", 860000),
    ("chong gou", "重构", 860000),
    ("you hua", "优化", 890000),
    ("xing neng", "性能", 870000),
    ("ti jiao", "提交", 880000),
    ("fen zhi", "分支", 850000),
    ("he bing", "合并", 850000),
    ("cang ku", "仓库", 830000),
    ("bu shu", "部署", 860000),
    ("zhong duan", "终端", 890000),
    ("ming ling hang", "命令行", 830000),
    ("fu wu qi", "服务器", 890000),
    ("ke hu duan", "客户端", 860000),
    ("lian jie", "连接", 890000),
    ("duan kai", "断开", 810000),
    ("mi yao", "密钥", 840000),
    ("si yao", "私钥", 820000),
    ("gong yao", "公钥", 820000),
    ("mi ma", "密码", 880000),
    ("quan xian", "权限", 860000),
    ("pei zhi", "配置", 900000),
    ("huan jing bian liang", "环境变量", 810000),
    ("ri zhi", "日志", 870000),
    ("wen jian", "文件", 920000),
    ("wen jian jia", "文件夹", 830000),
    ("mu lu", "目录", 870000),
    ("lu jing", "路径", 850000),
    ("chuang jian", "创建", 880000),
    ("shan chu", "删除", 880000),
    ("geng xin", "更新", 890000),
    ("xiu gai", "修改", 900000),
    ("cha zhao", "查找", 840000),
    ("sou suo", "搜索", 860000),
    ("jie kou", "接口", 890000),
    ("mo kuai", "模块", 870000),
    ("zu jian", "组件", 870000),
    ("han shu", "函数", 890000),
    ("fang fa", "方法", 900000),
    ("bian liang", "变量", 870000),
    ("chang liang", "常量", 800000),
    ("can shu", "参数", 880000),
    ("lei xing", "类型", 880000),
    ("jie gou", "结构", 880000),
    ("jia gou", "架构", 870000),
    ("shu ju ku", "数据库", 880000),
    ("huan cun", "缓存", 850000),
    ("yi bu", "异步", 850000),
    ("tong bu", "同步", 860000),
    ("xian cheng", "线程", 850000),
    ("jin cheng", "进程", 850000),
    ("nei cun", "内存", 870000),
    ("rong qi", "容器", 840000),
    ("jing xiang", "镜像", 820000),
    ("wang luo", "网络", 890000),
    ("duan kou", "端口", 850000),
    ("dai li", "代理", 840000),
    ("zhi neng ti", "智能体", 860000),
    ("ti shi ci", "提示词", 860000),
    ("shang xia wen", "上下文", 860000),
    ("da mo xing", "大模型", 850000),
    ("mo xing", "模型", 890000),
    ("tui li", "推理", 840000),
    ("bu ju", "布局", 860000),
    ("jian pan", "键盘", 870000),
    ("chu kong", "触控", 820000),
    ("quan ping", "全屏", 830000),
    ("heng ping", "横屏", 810000),
    ("ping ban", "平板", 830000),
]

POLYPHONIC_COMMON_CHARS: List[Tuple[str, str, int]] = [
    ("de", "的", 999000),
    ("di", "的", 120000),
    ("yi", "一", 995000),
    ("shi", "是", 994000),
    ("bu", "不", 992000),
    ("le", "了", 991000),
    ("liao", "了", 680000),
    ("zai", "在", 990000),
    ("ren", "人", 988000),
    ("you", "有", 987000),
    ("wo", "我", 986000),
    ("ta", "他", 984000),
    ("zhe", "这", 983000),
    ("ge", "个", 982000),
    ("men", "们", 980000),
    ("zhong", "中", 979000),
    ("lai", "来", 978000),
    ("shang", "上", 977000),
    ("da", "大", 976000),
    ("wei", "为", 975000),
    ("he", "和", 974000),
    ("guo", "国", 973000),
    ("di", "地", 950000),
    ("de", "地", 890000),
    ("dao", "到", 970000),
    ("yi", "以", 968000),
    ("shuo", "说", 967000),
    ("shi", "时", 966000),
    ("yao", "要", 965000),
    ("jiu", "就", 964000),
    ("chu", "出", 963000),
    ("hui", "会", 962000),
    ("kuai", "会", 380000),
    ("ke", "可", 961000),
    ("ye", "也", 960000),
    ("ni", "你", 985000),
    ("hao", "好", 972000),
    ("dui", "对", 959000),
    ("sheng", "生", 958000),
    ("neng", "能", 957000),
    ("er", "而", 956000),
    ("zi", "子", 955000),
    ("na", "那", 954000),
    ("de", "得", 953000),
    ("dei", "得", 620000),
    ("yu", "于", 952000),
    ("zhe", "着", 951000),
    ("zhao", "着", 660000),
    ("zhuo", "着", 520000),
    ("xia", "下", 950000),
    ("zi", "自", 949000),
    ("zhi", "之", 948000),
    ("nian", "年", 947000),
    ("guo", "过", 946000),
    ("fa", "发", 945000),
    ("hou", "后", 944000),
    ("zuo", "作", 943000),
    ("li", "里", 942000),
    ("yong", "用", 941000),
    ("dao", "道", 940000),
    ("xing", "行", 939000),
    ("hang", "行", 820000),
    ("suo", "所", 938000),
    ("ran", "然", 937000),
    ("jia", "家", 936000),
    ("zhong", "种", 935000),
    ("shi", "事", 934000),
    ("cheng", "成", 933000),
    ("fang", "方", 932000),
    ("duo", "多", 931000),
    ("jing", "经", 930000),
    ("qu", "去", 929000),
    ("fa", "法", 928000),
    ("xue", "学", 927000),
    ("ru", "如", 926000),
    ("dou", "都", 925000),
    ("du", "都", 650000),
    ("tong", "同", 924000),
    ("xian", "现", 923000),
    ("dang", "当", 922000),
    ("mei", "没", 921000),
    ("mo", "没", 480000),
    ("dong", "动", 920000),
    ("mian", "面", 919000),
    ("qi", "起", 918000),
    ("kan", "看", 917000),
    ("ding", "定", 916000),
    ("tian", "天", 915000),
    ("fen", "分", 914000),
    ("hai", "还", 940000),
    ("huan", "还", 760000),
    ("jin", "进", 912000),
    ("xiao", "小", 910000),
    ("chang", "长", 908000),
    ("zhang", "长", 860000),
    ("zhong", "重", 890000),
    ("chong", "重", 790000),
    ("tiao", "调", 850000),
    ("diao", "调", 830000),
    ("shu", "数", 860000),
    ("shuo", "数", 350000),
    ("乐", "le", 0),  # ignored by validator
    ("le", "乐", 820000),
    ("yue", "乐", 780000),
]


def normalize_pinyin(raw: str) -> str:
    cleaned = raw.strip().lower().translate(TONE_MAP)
    cleaned = re.sub(r"[0-9]", "", cleaned)
    parts = [p for p in re.split(r"[\s']+", cleaned) if p]
    if not parts:
        return ""
    for p in parts:
        if not VALID_SYLLABLE_RE.match(p):
            return ""
    return " ".join(parts)


def fetch_text(url: str, timeout: int = 20) -> str:
    req = urllib.request.Request(url, headers={"User-Agent": "DuoShell-DictBuilder/1.0"})
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        return resp.read().decode("utf-8")


def scale_jieba_freq(raw_freq: int, is_single_char: bool) -> int:
    # Map corpus count [1..1,000,000+] smoothly into [1,000..900,000]
    if raw_freq <= 0:
        return 1500
    score = int(math.log10(raw_freq + 1) * 145000)
    if is_single_char:
        return max(2000, min(950000, score))
    return max(2500, min(910000, score))


def build_online(max_phrases: int) -> Tuple[List[Tuple[str, str, int]], List[Tuple[str, str]]]:
    print("[build_dict] Fetching MIT/Apache-2.0 upstream lexicon datasets...")
    txt_8105 = fetch_text(URLS["char_8105"])
    txt_char_all = fetch_text(URLS["char_all"])
    txt_phrase_py = fetch_text(URLS["phrase_py"])
    txt_jieba = fetch_text(URLS["jieba_freq"])
    txt_opencc_c = fetch_text(URLS["opencc_chars"])
    txt_opencc_p = fetch_text(URLS["opencc_phrases"])

    # 1. Parse jieba frequencies
    jieba_freq: Dict[str, int] = {}
    for line in txt_jieba.splitlines():
        parts = line.strip().split()
        if len(parts) >= 2 and CJK_WORD_RE.match(parts[0]):
            word = parts[0]
            try:
                freq = int(parts[1])
            except ValueError:
                continue
            if freq > jieba_freq.get(word, 0):
                jieba_freq[word] = freq

    # 2. Parse 8,105 General Standard Chinese Characters (primary readings)
    entries: Dict[Tuple[str, str], int] = {}
    standard_chars: Set[str] = set()
    char_primary_py: Dict[str, str] = {}

    for line in txt_8105.splitlines():
        line = line.strip()
        if not line or line.startswith("#") or ":" not in line:
            continue
        code_part, rest = line.split(":", 1)
        code_part = code_part.strip()
        if not code_part.startswith("U+"):
            continue
        cp = int(code_part[2:], 16)
        ch = chr(cp)
        if not CJK_WORD_RE.match(ch):
            continue
        py_part = rest.split("#", 1)[0].strip()
        readings = [normalize_pinyin(r) for r in py_part.split(",")]
        readings = [r for r in readings if r and " " not in r]
        if not readings:
            continue
        standard_chars.add(ch)
        char_primary_py[ch] = readings[0]
        base_freq = scale_jieba_freq(jieba_freq.get(ch, 5), is_single_char=True)
        for idx, r in enumerate(readings):
            adjusted = base_freq if idx == 0 else max(1800, int(base_freq * 0.55))
            entries[(r, ch)] = max(entries.get((r, ch), 0), adjusted)

    # 2b. Add secondary readings from pinyin.txt ONLY for frequent standard chars
    for line in txt_char_all.splitlines():
        line = line.strip()
        if not line or line.startswith("#") or ":" not in line:
            continue
        code_part, rest = line.split(":", 1)
        code_part = code_part.strip()
        if not code_part.startswith("U+"):
            continue
        cp = int(code_part[2:], 16)
        ch = chr(cp)
        if ch not in standard_chars or jieba_freq.get(ch, 0) < 800:
            continue
        py_part = rest.split("#", 1)[0].strip()
        readings = [normalize_pinyin(r) for r in py_part.split(",")]
        readings = [r for r in readings if r and " " not in r]
        base_freq = scale_jieba_freq(jieba_freq.get(ch, 800), is_single_char=True)
        for idx, r in enumerate(readings[:3]):
            if (r, ch) not in entries:
                entries[(r, ch)] = max(2500, int(base_freq * (0.45 if idx == 1 else 0.28)))

    # 3. Parse mozillazg/phrase-pinyin-data for accurate polyphonic phrases
    phrase_py_map: Dict[str, str] = {}
    for line in txt_phrase_py.splitlines():
        line = line.strip()
        if not line or line.startswith("#") or ":" not in line:
            continue
        word, py_raw = line.split(":", 1)
        word = word.strip()
        if len(word) < 2 or len(word) > 6 or not CJK_WORD_RE.match(word):
            continue
        norm = normalize_pinyin(py_raw)
        if norm and len(norm.split()) == len(word):
            phrase_py_map[word] = norm

    # 4. Select top max_phrases highest-frequency 2..5 char phrases from jieba + phrase_py
    candidate_phrases: List[Tuple[int, str, str]] = []
    for word, raw_freq in jieba_freq.items():
        if len(word) < 2 or len(word) > 5:
            continue
        if not all(ch in char_primary_py for ch in word):
            continue
        py = phrase_py_map.get(word)
        if not py:
            py = " ".join(char_primary_py[ch] for ch in word)
        candidate_phrases.append((raw_freq, py, word))

    candidate_phrases.sort(key=lambda item: item[0], reverse=True)
    for raw_freq, py, word in candidate_phrases[:max_phrases]:
        scaled = scale_jieba_freq(raw_freq, is_single_char=False)
        entries[(py, word)] = max(entries.get((py, word), 0), scaled)

    # 5. Apply curated polyphonic char boosts & AI Agent / Developer lexicon
    for py, ch, freq in POLYPHONIC_COMMON_CHARS:
        norm = normalize_pinyin(py)
        if norm and CJK_WORD_RE.match(ch):
            entries[(norm, ch)] = max(entries.get((norm, ch), 0), freq)

    for py, word, freq in CURATED_DEV_PHRASES:
        norm = normalize_pinyin(py)
        if norm and CJK_WORD_RE.match(word) and len(norm.split()) == len(word):
            entries[(norm, word)] = max(entries.get((norm, word), 0), freq)

    # 6. Build compact Simplified -> Traditional table (chars in 8105 + included phrases)
    included_words: Set[str] = {w for (_, w) in entries.keys()}
    s2t_map: Dict[str, str] = {}
    for line in txt_opencc_c.splitlines():
        line = line.strip()
        if not line or line.startswith("#") or "\t" not in line:
            continue
        simp, trads = line.split("\t", 1)
        trad = trads.strip().split()[0]
        if simp in standard_chars and simp != trad:
            s2t_map[simp] = trad

    for line in txt_opencc_p.splitlines():
        line = line.strip()
        if not line or line.startswith("#") or "\t" not in line:
            continue
        simp, trads = line.split("\t", 1)
        trad = trads.strip().split()[0]
        if simp in included_words:
            # Store phrase override only if char-by-char conversion differs!
            char_by_char = "".join(s2t_map.get(c, c) for c in simp)
            if trad != char_by_char:
                s2t_map[simp] = trad

    sorted_entries = sorted(
        [(py, w, freq) for (py, w), freq in entries.items()],
        key=lambda x: (x[0], -x[2], x[1]),
    )
    sorted_s2t = sorted(s2t_map.items(), key=lambda x: (len(x[0]), x[0]))
    return sorted_entries, sorted_s2t


def build_offline_seed() -> Tuple[List[Tuple[str, str, int]], List[Tuple[str, str]]]:
    entries: Dict[Tuple[str, str], int] = {}
    for py, ch, freq in POLYPHONIC_COMMON_CHARS:
        norm = normalize_pinyin(py)
        if norm and CJK_WORD_RE.match(ch):
            entries[(norm, ch)] = max(entries.get((norm, ch), 0), freq)
    for py, word, freq in CURATED_DEV_PHRASES:
        norm = normalize_pinyin(py)
        if norm and CJK_WORD_RE.match(word) and len(norm.split()) == len(word):
            entries[(norm, word)] = max(entries.get((norm, word), 0), freq)
    sorted_entries = sorted(
        [(py, w, freq) for (py, w), freq in entries.items()],
        key=lambda x: (x[0], -x[2], x[1]),
    )
    seed_s2t = [
        ("马", "馬"), ("们", "們"), ("这", "這"), ("个", "個"), ("来", "來"),
        ("时", "時"), ("会", "會"), ("说", "說"), ("过", "過"), ("发", "發"),
        ("后", "後"), ("里", "裏"), ("长", "長"), ("进", "進"), ("还", "還"),
        ("代码", "代碼"), ("编译", "編譯"), ("运行", "運行"), ("测试", "測試"),
        ("终端", "終端"), ("服务器", "伺服器"), ("连接", "連接"), ("密钥", "金鑰"),
    ]
    return sorted_entries, seed_s2t


def write_outputs(
    out_dir: Path,
    entries: List[Tuple[str, str, int]],
    s2t: List[Tuple[str, str]],
) -> None:
    out_dir.mkdir(parents=True, exist_ok=True)
    dict_path = out_dir / "core_dict.tsv"
    s2t_path = out_dir / "s2t.tsv"

    with dict_path.open("w", encoding="utf-8", newline="\n") as f:
        f.write("# DuoShell Offline Chinese Pinyin Dictionary (MIT License)\n")
        f.write("# Format: pinyin_syllables<TAB>word<TAB>frequency\n")
        for py, word, freq in entries:
            f.write(f"{py}\t{word}\t{freq}\n")

    with s2t_path.open("w", encoding="utf-8", newline="\n") as f:
        f.write("# DuoShell Simplified-to-Traditional Mapping (Apache-2.0 / MIT)\n")
        f.write("# Format: simplified<TAB>traditional\n")
        for simp, trad in s2t:
            f.write(f"{simp}\t{trad}\n")

    single_chars = len({w for _, w, _ in entries if len(w) == 1})
    phrases = len({w for _, w, _ in entries if len(w) > 1})
    print(
        f"[build_dict] Wrote {dict_path} ({dict_path.stat().st_size / 1024:.1f} KB): "
        f"{len(entries)} entries ({single_chars} unique single chars, {phrases} unique phrases)."
    )
    print(
        f"[build_dict] Wrote {s2t_path} ({s2t_path.stat().st_size / 1024:.1f} KB): "
        f"{len(s2t)} Simplified->Traditional mappings."
    )


def main() -> int:
    parser = argparse.ArgumentParser(description="Build DuoShell offline Pinyin dictionary assets.")
    parser.add_argument(
        "--out-dir",
        type=Path,
        default=Path(__file__).resolve().parent.parent / "app" / "src" / "main" / "assets" / "dict",
        help="Output directory for generated TSV dictionaries",
    )
    parser.add_argument(
        "--max-phrases",
        type=int,
        default=28000,
        help="Maximum number of multi-character phrases to retain by corpus frequency",
    )
    parser.add_argument(
        "--offline",
        action="store_true",
        help="Use embedded offline seed table without network requests",
    )
    args = parser.parse_args()

    if args.offline:
        entries, s2t = build_offline_seed()
    else:
        try:
            entries, s2t = build_online(max_phrases=args.max_phrases)
        except Exception as exc:
            print(f"[build_dict] Network fetch failed ({exc}); falling back to embedded seed.", file=sys.stderr)
            entries, s2t = build_offline_seed()

    write_outputs(args.out_dir, entries, s2t)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
