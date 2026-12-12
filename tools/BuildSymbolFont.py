"""Builds src/main/resources/assets/alpaka/font/symbols.ttf, the smooth fonts' symbol fallback.

None of the menu fonts (Inter, Poppins, ...) has SkyBlock's stat symbols (❈ ✎ ☣ ⫽ ⸕ ...); without
this font they fell back to Minecraft's pixel glyphs, small and blocky next to smooth text. It is
cut from Noto fonts (SIL Open Font License, see font/licenses/noto-ofl.txt): whole symbol blocks
from Noto Sans Symbols 2, Noto Sans Symbols and Noto Sans Math, in that order of preference, the
supplemental punctuation (⸕) from Noto Sans, and ๑ and ൠ from the Thai and Malayalam faces.
Unhinted, as the mod loads its fonts unhinted anyway.

Run with fontTools, for example: uvx --from fonttools python tools/BuildSymbolFont.py
"""
import os
import sys
import tempfile
import urllib.request

from fontTools import subset
from fontTools.merge import Merger
from fontTools.ttLib import TTFont

BASE = "https://raw.githubusercontent.com/notofonts/notofonts.github.io/main/fonts/"
OUT = os.path.join(os.path.dirname(__file__), "..", "src/main/resources/assets/alpaka/font/symbols.ttf")

BLOCKS = [
    (0x2190, 0x21FF),  # arrows
    (0x2200, 0x22FF),  # mathematical operators
    (0x2300, 0x23FF),  # miscellaneous technical: ⏣ ⌚ ⏳
    (0x2460, 0x24FF),  # enclosed alphanumerics: Ⓑ Ⓟ
    (0x25A0, 0x25FF),  # geometric shapes
    (0x2600, 0x26FF),  # miscellaneous symbols: ☣ ☠ ♣ ☘ ⚔ ⚚
    (0x2700, 0x27BF),  # dingbats: ❈ ❁ ✎ ✦ ✯ ✪ ➊
    (0x27F0, 0x27FF),  # supplemental arrows A
    (0x2900, 0x297F),  # supplemental arrows B
    (0x2B00, 0x2BFF),  # miscellaneous symbols and arrows
]
BLOCK_SET = {cp for lo, hi in BLOCKS for cp in range(lo, hi + 1)}

# Face, the code points it may give; each face only adds what the ones before it lack.
SOURCES = [
    ("NotoSansSymbols2", BLOCK_SET),
    ("NotoSansSymbols", BLOCK_SET),
    ("NotoSansMath", BLOCK_SET | {0x2AFD}),  # ⫽ Ferocity; the rest of its block is unused
    # ⸕ Mining Speed. Not ⸎, which Noto draws as a tall editorial mark reaching past the line;
    # vanilla's small one stays.
    ("NotoSans", set(range(0x2E00, 0x2E80)) - {0x2E0E}),
    ("NotoSansThai", {0x0E51}),  # ๑ Ability Damage
    ("NotoSansMalayalam", {0x0D60}),  # ൠ
]


def main():
    work = tempfile.mkdtemp()
    taken = set()
    parts = []
    for name, wanted in SOURCES:
        src = os.path.join(work, name + ".ttf")
        urllib.request.urlretrieve(f"{BASE}{name}/hinted/ttf/{name}-Regular.ttf", src)
        font = TTFont(src)
        cps = (set(font.getBestCmap()) & wanted) - taken
        taken |= cps
        options = subset.Options()
        options.hinting = False
        options.desubroutinize = True
        options.layout_features = []
        options.notdef_outline = True
        subsetter = subset.Subsetter(options)
        subsetter.populate(unicodes=cps)
        subsetter.subset(font)
        # The merger compares every table field by field: drop what it cannot merge or we do not need.
        for tag in ("GDEF", "GPOS", "GSUB", "MATH", "vhea", "vmtx", "meta", "STAT", "DSIG"):
            if tag in font:
                del font[tag]
        font["OS/2"].version = 4
        part = os.path.join(work, name + "-part.ttf")
        font.save(part)
        parts.append(part)
        print(f"{name}: {len(cps)} glyphs")
    merged = Merger().merge(parts)
    merged.save(OUT)
    print(f"{os.path.getsize(OUT)} bytes, {len(taken)} code points -> {os.path.normpath(OUT)}")


if __name__ == "__main__":
    sys.exit(main())
