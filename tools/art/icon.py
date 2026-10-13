"""Draws the mod icon: a parchment ledger with a block next to every line, the first lines ticked
off, the rest still open, and a storage chest in front of it. Same palette as the other mods:
parchment on a dark, warm tile.

    python tools/art/icon.py

Drawn four times over and scaled down, which is all the anti-aliasing PIL needs.
"""
from pathlib import Path

from PIL import Image, ImageDraw

OUT = Path(__file__).resolve().parents[2] / "src/main/resources/assets/resourceledger/icon.png"
SIZE = 256
K = 4
S = SIZE * K

TILE = (43, 37, 33, 255)
TILE_EDGE = (28, 24, 21, 255)
INK = (30, 25, 22, 255)
PARCHMENT = (232, 220, 192, 255)
PARCHMENT_SHADE = (205, 190, 158, 255)
LINES = (92, 74, 58, 255)
TICK = (96, 186, 92, 255)
OPEN = (196, 84, 64, 255)
BLOCKS = [(126, 126, 126, 255), (176, 132, 82, 255), (214, 200, 150, 255), (74, 120, 112, 255)]
WOOD = (150, 104, 58, 255)
WOOD_DARK = (104, 70, 38, 255)
METAL = (214, 196, 120, 255)


def s(v):
    return int(v * K)


def box(d, x0, y0, x1, y1, fill, outline=INK, width=4, radius=0):
    if radius:
        d.rounded_rectangle((s(x0), s(y0), s(x1), s(y1)), s(radius), fill=fill, outline=outline, width=s(width))
    else:
        d.rectangle((s(x0), s(y0), s(x1), s(y1)), fill=fill, outline=outline, width=s(width))


def main():
    img = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.rounded_rectangle((0, 0, S - 1, S - 1), s(40), fill=TILE_EDGE)
    d.rounded_rectangle((s(6), s(6), S - s(6), S - s(6)), s(36), fill=TILE)

    # The sheet, a little shaded along the bottom.
    box(d, 40, 28, 196, 224, PARCHMENT_SHADE, radius=12, width=5)
    d.rounded_rectangle((s(44), s(32), s(192), s(212)), s(9), fill=PARCHMENT)

    # Four lines: a block, the line of text, a tick or an open box.
    for i, colour in enumerate(BLOCKS):
        y = 50 + i * 40
        box(d, 56, y, 80, y + 24, colour, width=3)
        d.rounded_rectangle((s(90), s(y + 9), s(150 - i * 8), s(y + 15)), s(3), fill=LINES)
        if i < 2:
            d.line([(s(160), s(y + 12)), (s(168), s(y + 21)), (s(184), s(y + 2))], fill=TICK, width=s(7), joint="curve")
        else:
            box(d, 162, y + 3, 182, y + 21, None, outline=OPEN, width=4)

    # The chest the list is counted from, in front of the lower corner.
    box(d, 150, 168, 236, 236, WOOD, width=5, radius=6)
    d.rectangle((s(154), s(172), s(232), s(196)), fill=WOOD_DARK)
    d.line([(s(152), s(198)), (s(234), s(198))], fill=INK, width=s(5))
    box(d, 186, 188, 200, 208, METAL, width=3)

    img = img.resize((SIZE, SIZE), Image.LANCZOS)
    OUT.parent.mkdir(parents=True, exist_ok=True)
    img.save(OUT)
    print("wrote", OUT)


if __name__ == "__main__":
    main()
