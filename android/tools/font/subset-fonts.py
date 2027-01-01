#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
安卓端字体子集化：把 4 个 MiSans 字重 + 3 个 Nunito 字重裁剪到「应用实际用到的字符集」。

为什么要做：MiSans 7 个字重合计约 6.8 MB，是 release APK 里最大的一块。
不做子集化时 APK 里 67% 的体积是字体；做完后字体只占 27%。

怎么用（改动界面文案后需要重跑）：
    cd android
    python tools/font/subset-fonts.py                 # 就地裁剪 res/font/*.ttf
    python tools/font/subset-fonts.py --out /tmp/f    # 裁到别处（用于对比 / 复核）
    python tools/font/subset-fonts.py --check         # 只比对，不写文件

字符集口径（三部分并集）：
  1. 应用自己的文案 —— 扫 res/values/*.xml、res/layout/*.xml、res/menu/*.xml 的文本与属性值，
     以及 java/**/*.java 里的字符串字面量；
  2. ASCII 可见字符 + 常用标点符号；
  3. 一份「用户可能手输」的常用中文补充词（任务标题里最常见的那些）。

超出字符集的**用户自输**汉字会回落到系统 CJK 字体渲染（可读，不是豆腐块）；
应用自身的文案 100% 覆盖，字形与裁剪前完全一致。

依赖：fonttools（pip install fonttools）。裁剪参数保留 layout features / name 表 / notdef 轮廓，
只丢弃 DSIG（数字签名对 Android 无意义）。
"""
import argparse
import io
import json
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
APP = os.path.join(ROOT, 'app', 'src', 'main')
FONT_DIR = os.path.join(APP, 'res', 'font')
FONT_FILES = ['misans_regular', 'misans_medium', 'misans_semibold', 'misans_bold',
              'nunito_bold', 'nunito_extrabold', 'nunito_black']

# 任务标题 / 日常输入里最可能出现的词（补充到字符集里，避免常见输入掉到系统字体）
SUPPLEMENT = (
    "待办完成紧急重要今天明天后天本周本月工作学习开会会议评审复盘总结计划安排汇报文档设计需求开发测试修复"
    "优化上线发布部署排查联调沟通邮件消息通知预约采购报销缴费健身跑步散步读书阅读写作整理打扫做饭购物"
    "快递出行旅行医院体检吃药睡眠早起加班休息假期生日纪念家庭孩子父母朋友同事客户项目目标任务清单"
    "回顾反思专注番茄计时深度效率精力干扰拖延估算预留拆分关闭减同时进的小改动接续完剩的空并有被"
    "给让做用看想需要时间分秒个只条件份次页面第步层级别开关总汇览账薄统计设置选项按钮确认取消保存"
    "导入导出重置版本许可来源关于账号档案分区笔记本机模型接口密钥配对令牌端口地址同步合并冲突"
    "提醒铃响后台前台上锁屏息屏省电权限通知栏状态栏导航栏图标描边分割线圆角阴影玻璃水光焦散"
)

PUNCT = '·×÷—–…“”‘’《》〈〉「」『』（）【】〔〕、。，；：？！“”‘’～￥％℃°±≤≥≠∑→←↑↓✓✔✕✗●○◆◇■□▲▼★☆♪§¶†‡•‰′″‹›⁄∆Ω'


def collect_used_chars():
    """扫描安卓源码里出现过的所有字符。"""
    chars = set()
    files = []
    for dirpath, _dirnames, filenames in os.walk(APP):
        norm = dirpath.replace('\\', '/')
        for fn in filenames:
            p = os.path.join(dirpath, fn)
            if fn.endswith('.xml') and '/res/' in norm + '/':
                files.append(p)
            elif fn.endswith('.java'):
                files.append(p)

    tag_re = re.compile(r'>([^<>]+)<')
    attr_re = re.compile(r'="([^"]*)"')
    lit_re = re.compile(r'"((?:[^"\\\n]|\\.)*)"')

    for p in files:
        try:
            text = io.open(p, encoding='utf-8').read()
        except Exception:
            continue
        if p.endswith('.java'):
            for lit in lit_re.findall(text):
                chars.update(c for c in lit if c.isprintable() or c == ' ')
        else:
            for m in tag_re.findall(text):
                chars.update(c for c in m if c.isprintable() or c == ' ')
            for m in attr_re.findall(text):
                chars.update(c for c in m if c.isprintable() or c == ' ')
    return chars


def build_charset():
    chars = collect_used_chars()
    chars.update(chr(i) for i in range(0x20, 0x7F))
    chars.update(c for c in PUNCT if c.isprintable())
    chars.update(c for c in SUPPLEMENT if c.isprintable())
    chars.discard('\n')
    chars.discard('\r')
    chars.discard('\t')
    return ''.join(sorted(chars))


def subset_font(src, dst, charset):
    """按字符集裁剪字体。charset 是字符集合字符串（不是文件路径）。"""
    from fontTools import subset
    opts = subset.Options()
    opts.layout_features = ['*']
    opts.name_IDs = ['*']
    opts.name_legacy = True
    opts.name_languages = ['*']
    opts.symbol_cmap = True
    opts.legacy_cmap = True
    opts.notdef_glyph = True
    opts.notdef_outline = True
    opts.recommended_glyphs = True
    opts.drop_tables += ['DSIG']
    opts.glyph_names = False
    font = subset.load_font(src, opts)
    subsetter = subset.Subsetter(options=opts)
    subsetter.populate(text=charset)
    subsetter.subset(font)
    subset.save_font(font, dst, opts)
    return os.path.getsize(dst)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--out', help='输出目录（默认就地覆盖 res/font）')
    ap.add_argument('--check', action='store_true', help='只比对体积，不写文件')
    args = ap.parse_args()

    charset = build_charset()
    cjk = sum(1 for c in charset if '\u4e00' <= c <= '\u9fff')
    print('字符集：%d 个（其中汉字 %d）' % (len(charset), cjk))

    out_dir = args.out or FONT_DIR
    if not args.check and not os.path.isdir(out_dir):
        os.makedirs(out_dir)

    import tempfile
    tmpdir = tempfile.mkdtemp(prefix='pp-font-')
    total_before = total_after = 0
    for name in FONT_FILES:
        src = os.path.join(FONT_DIR, name + '.ttf')
        if not os.path.exists(src):
            print('跳过（不存在）：' + name)
            continue
        before = os.path.getsize(src)
        dst = os.path.join(out_dir, name + '.ttf')
        if args.check:
            tmp_out = os.path.join(tmpdir, name + '.ttf')
            after = subset_font(src, tmp_out, charset)
        else:
            after = subset_font(src, dst, charset)
        total_before += before
        total_after += after
        print('%-18s %9d -> %9d 字节' % (name, before, after))
    print('合计 %d -> %d 字节（减少 %d 字节，%.1f%%）'
          % (total_before, total_after, total_before - total_after,
             100.0 * (total_before - total_after) / max(total_before, 1)))
    if not args.check:
        print('已写入：' + out_dir)


if __name__ == '__main__':
    main()
