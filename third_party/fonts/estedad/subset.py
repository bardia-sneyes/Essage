#!/usr/bin/env python3
"""Makes Essage's estedad.ttf from the variable font of an Estedad release (needs fonttools).

    python3 third_party/fonts/estedad/subset.py "Estedad[wght].ttf" core/designsystem/src/main/res/font/estedad.ttf

Keeps the Arabic script and the marks around it. Latin letters and digits are left out, so they come
from Inter even where Estedad leads the font chain. Weights are limited to the ones the app uses.
"""
import sys

from fontTools import subset
from fontTools.ttLib import TTFont
from fontTools.varLib import instancer

ARABIC = [(0x600, 0x6FF), (0x750, 0x77F), (0x8A0, 0x8FF), (0xFB50, 0xFDFF), (0xFE70, 0xFEFE)]
# Punctuation that takes its side from the text around it, the minus and plus of amounts, and
# invisible joiners and direction marks.
MARKS = [ord(c) for c in " !()+-./:=[] «»×÷‒–—−∕◌"]
MARKS += [*range(0x200B, 0x2010), *range(0x202A, 0x202F), *range(0x2066, 0x206A)]

# Persian letters sit lower than Latin ones. This line box puts the middle of words and digits in
# the middle of the line; the original's, made for stacked Arabic marks, leaves them off centre.
ASCENT, DESCENT = 0.94, 0.36

source, target = sys.argv[1:3]
font = TTFont(source)
options = subset.Options(layout_features=["*"], notdef_outline=True, name_IDs=["*"], name_languages=["*"])
subsetter = subset.Subsetter(options)
subsetter.populate(unicodes=MARKS + [c for a, b in ARABIC for c in range(a, b + 1)])
subsetter.subset(font)
font = instancer.instantiateVariableFont(font, {"wght": (400, 400, 700)})
em = font["head"].unitsPerEm
up, down = round(ASCENT * em), round(DESCENT * em)
font["hhea"].ascent, font["hhea"].descent, font["hhea"].lineGap = up, -down, 0
font["OS/2"].sTypoAscender, font["OS/2"].sTypoDescender, font["OS/2"].sTypoLineGap = up, -down, 0
font["OS/2"].usWinAscent, font["OS/2"].usWinDescent = up, down
font.save(target)
