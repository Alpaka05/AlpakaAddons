"""Draws the full map's icons and compass rose: textures/gui/map_icons.png and map_rose.png.

    uv run --with pillow tools/BuildMapArt.py

The icons are white, CELL pixels square and next to each other in the order of MapSheet.Icon; the
game tints them. The rose has its own colors. Everything is drawn eight times larger and scaled down.
"""
import math
import os

from PIL import Image, ImageDraw

OUT = os.path.join(os.path.dirname(__file__), "..", "src/main/resources/assets/alpaka/textures/gui")
CELL = 48
BIG = 8
S = CELL * BIG / 16  # one unit of the 16x16 grid the icons are laid out on


class Icon:
    def __init__(self):
        self.image = Image.new("L", (CELL * BIG, CELL * BIG))
        self.draw = ImageDraw.Draw(self.image)

    def poly(self, points, value=255):
        self.draw.polygon([(x * S, y * S) for x, y in points], fill=value)
        return self

    def line(self, points, width=1.4, value=255):
        """A pen stroke: round ends and corners."""
        scaled = [(x * S, y * S) for x, y in points]
        self.draw.line(scaled, fill=value, width=round(width * S), joint="curve")
        for x, y in scaled:
            r = width * S / 2
            self.draw.ellipse((x - r, y - r, x + r, y + r), fill=value)
        return self

    def brush(self, points, value=255):
        """A stroke that swells in its middle, like a brush's: (x, y, width) each."""
        for (x0, y0, w0), (x1, y1, w1) in zip(points, points[1:]):
            for i in range(121):
                t = i / 120
                x, y, r = (x0 + (x1 - x0) * t) * S, (y0 + (y1 - y0) * t) * S, (w0 + (w1 - w0) * t) * S / 2
                self.draw.ellipse((x - r, y - r, x + r, y + r), fill=value)
        return self

    def disc(self, x, y, r, value=255):
        self.draw.ellipse(((x - r) * S, (y - r) * S, (x + r) * S, (y + r) * S), fill=value)
        return self

    def done(self):
        alpha = self.image.resize((CELL, CELL), Image.LANCZOS)
        image = Image.new("RGBA", (CELL, CELL), (255, 255, 255, 0))
        image.putalpha(alpha)
        return image


FLAG_CLOTH = [(4.2, 1.6), (6.4, 1.1), (8.6, 1.9), (10.8, 2.7), (13.6, 2.0), (12.2, 4.8), (13.4, 7.7), (10.8, 8.2),
              (8.6, 7.4), (6.4, 6.6), (4.2, 7.1)]
CROSS = [[(3.2, 3.6, 1.6), (8.2, 8.3, 2.6), (12.9, 12.6, 1.5)], [(12.7, 3.1, 1.5), (7.9, 8.0, 2.6), (3.5, 13.0, 1.7)]]


def icons():
    # To the model: a block, its three sides differently dark.
    top, left, right = [(8, 1.8), (13.8, 4.9), (8, 8), (2.2, 4.9)], [(2.2, 4.9), (8, 8), (8, 14.4), (2.2, 11.2)], \
        [(13.8, 4.9), (8, 8), (8, 14.4), (13.8, 11.2)]
    yield Icon().poly(left, 95).poly(right, 190).line(top + top[:1], 1.1).line([(2.2, 4.9), (2.2, 11.2), (8, 14.4), (13.8, 11.2), (13.8, 4.9)], 1.1) \
        .line([(8, 8), (8, 14.4)], 1.1)
    # To the flat map: a sheet folded twice.
    yield Icon().poly([(5.8, 2.4), (10.2, 4.2), (10.2, 13.6), (5.8, 11.8)], 110) \
        .line([(1.8, 4.2), (5.8, 2.4), (10.2, 4.2), (14.2, 2.4), (14.2, 11.8), (10.2, 13.6), (5.8, 11.8), (1.8, 13.6), (1.8, 4.2)], 1.1) \
        .line([(5.8, 2.4), (5.8, 11.8)], 1).line([(10.2, 4.2), (10.2, 13.6)], 1)
    # Back to the player: the arrow the player is on the map.
    yield Icon().poly([(8, 1.6), (13.2, 13.8), (8, 10.9), (2.8, 13.8)]).line([(8, 1.9), (13, 13.6), (8, 10.8), (3, 13.6), (8, 1.9)], 0.8)
    yield Icon().line([(8, 3), (8, 13)], 2).line([(3, 8), (13, 8)], 2)
    yield Icon().line([(3, 8), (13, 8)], 2)
    # NPCs: a face, as they are shown on the map.
    face = [(2.8, 2.8), (13.2, 2.8), (13.2, 13.2), (2.8, 13.2)]
    yield Icon().poly(face, 70).poly([(2.8, 2.8), (13.2, 2.8), (13.2, 5.6), (2.8, 5.6)]).line(face + face[:1], 1.3) \
        .poly([(4.8, 7), (6.8, 7), (6.8, 9), (4.8, 9)]).poly([(9.2, 7), (11.2, 7), (11.2, 9), (9.2, 9)]).line([(6.4, 11), (9.6, 11)], 1)
    # Waypoints: a flag.
    yield Icon().poly(FLAG_CLOTH).line([(3.6, 1.6), (3.6, 14.4)], 1.5)
    # Close.
    yield Icon().brush([(3.4, 3.4, 1.5), (8, 8, 2.1), (12.6, 12.6, 1.5)]).brush([(12.6, 3.4, 1.5), (8, 8, 2.1), (3.4, 12.6, 1.5)])
    # A waypoint's flag on the map: the pole with the outline, then the cloth, which gets the waypoint's color.
    yield Icon().line(FLAG_CLOTH + FLAG_CLOTH[:1], 1.7).poly(FLAG_CLOTH).line([(3.6, 1.4), (3.6, 15)], 1.9).disc(3.6, 14.9, 1.1)
    yield Icon().poly(FLAG_CLOTH)
    # The next stop of a route: X marks the spot, with its outline first.
    wide = [[(x, y, w + 1.6) for x, y, w in stroke] for stroke in CROSS]
    yield Icon().brush(wide[0]).brush(wide[1])
    yield Icon().brush(CROSS[0]).brush(CROSS[1])
    # Over an icon that is switched off.
    yield Icon().brush([(2.6, 13.4, 1.0), (8, 8, 1.5), (13.4, 2.6, 1.0)])
    # The search: a magnifying glass.
    yield Icon().line([(9.8, 9.8), (13.6, 13.6)], 2.4).disc(6.6, 6.6, 5.1).disc(6.6, 6.6, 3.6, 60)


def rose():
    size, big = 192, 4
    n = size * big
    image = Image.new("RGBA", (n, n), (60, 36, 20, 0))
    draw = ImageDraw.Draw(image)
    c = n / 2
    ink, light, red, pale = (60, 36, 20, 255), (243, 228, 188, 255), (158, 42, 33, 255), (217, 190, 138, 255)

    def at(angle, r):
        return c + math.sin(math.radians(angle)) * r * c, c - math.cos(math.radians(angle)) * r * c

    def ring(r, width, color=ink):
        draw.ellipse((c - r * c, c - r * c, c + r * c, c + r * c), outline=color, width=round(width * n))

    def star(angles, reach, waist, turn, dark, bright):
        for a in angles:
            tip, middle = at(a, reach), (c, c)
            for side, color in ((-1, bright), (1, dark)):
                shape = [middle, at(a + side * turn, waist), tip]
                draw.polygon(shape, fill=color)
                draw.line(shape + shape[:1], fill=ink, width=round(0.006 * n), joint="curve")

    draw.ellipse((c - 0.70 * c, c - 0.70 * c, c + 0.70 * c, c + 0.70 * c), fill=(236, 217, 172, 215))
    ring(0.70, 0.010)
    ring(0.60, 0.005)
    for a in range(0, 360, 10):
        draw.line([at(a, 0.60), at(a, 0.69)], fill=ink, width=round((0.009 if a % 30 == 0 else 0.004) * n))
    star(range(45, 360, 90), 0.66, 0.24, 24, (128, 88, 52, 255), pale)
    star((90, 180, 270), 0.93, 0.22, 45, ink, light)
    star((0,), 0.93, 0.22, 45, (112, 26, 21, 255), red)
    draw.ellipse((c - 0.09 * c, c - 0.09 * c, c + 0.09 * c, c + 0.09 * c), fill=(222, 178, 86, 255), outline=ink, width=round(0.007 * n))
    # Premultiplied while it shrinks, so the see-through part does not bleed into the edges.
    return image.convert("RGBa").resize((size, size), Image.LANCZOS).convert("RGBA")


def save(image, name):
    image.save(os.path.join(OUT, name + ".png"), optimize=True)
    with open(os.path.join(OUT, name + ".png.mcmeta"), "w", encoding="utf-8", newline="\n") as file:
        file.write('{\n    "texture": {\n        "blur": true,\n        "clamp": true\n    }\n}\n')


def main():
    os.makedirs(OUT, exist_ok=True)
    cells = [icon.done() for icon in icons()]
    atlas = Image.new("RGBA", (CELL * len(cells), CELL), (255, 255, 255, 0))
    for i, cell in enumerate(cells):
        atlas.paste(cell, (i * CELL, 0))
    save(atlas, "map_icons")
    save(rose(), "map_rose")


if __name__ == "__main__":
    main()
