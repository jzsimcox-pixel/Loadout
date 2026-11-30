"""Draws the picture Loadout's shader previews are rendered from.

It is an original pixel-art scene, drawn here from scratch so the previews hold no game
artwork: sky, sun, clouds, mountains, hills, a lake, a house, trees and a small robot.

Usage: python3 tools/shader_scene.py OUT.png WIDTH HEIGHT
"""
import math
import sys

from PIL import Image, ImageDraw

BAYER = [[0, 8, 2, 10], [12, 4, 14, 6], [3, 11, 1, 9], [15, 7, 13, 5]]


def dither(image, box, top, bottom):
    """Fills box with a blend from top to bottom, using an ordered dither so only two colours appear."""
    x0, y0, x1, y1 = box
    px = image.load()
    for y in range(y0, y1):
        level = (y - y0) / max(1, y1 - y0 - 1) * 16
        for x in range(x0, x1):
            px[x, y] = bottom if BAYER[y % 4][x % 4] < level else top


def scene(width, height):
    image = Image.new("RGB", (width, height))
    draw = ImageDraw.Draw(image)
    sx, sy = width / 256, height / 224

    def X(v):
        return int(round(v * sx))

    def Y(v):
        return int(round(v * sy))

    horizon = Y(128)
    # sky, in three dithered bands
    bands = [(0x1B, 0x2F, 0x7A), (0x2F, 0x5F, 0xC0), (0x5F, 0x9F, 0xE8), (0xA8, 0xD8, 0xF8)]
    edges = [0, Y(40), Y(88), horizon]
    for i in range(3):
        dither(image, (0, edges[i], width, edges[i + 1]), bands[i], bands[i + 1])

    # sun
    cx, cy, r = X(204), Y(44), X(15)
    draw.ellipse((cx - r - 3, cy - r - 3, cx + r + 3, cy + r + 3), fill=(0xFF, 0xF2, 0xA0))
    draw.ellipse((cx - r, cy - r, cx + r, cy + r), fill=(0xFF, 0xD0, 0x30))

    # clouds: flat-bottomed heaps of circles
    def cloud(x, y, s):
        for dx, dy, rr in ((0, 0, 9), (10, -4, 11), (22, 0, 9), (32, 3, 6), (-8, 3, 6)):
            rr = int(rr * s)
            draw.ellipse((X(x) + int(dx * s) - rr, Y(y) + int(dy * s) - rr, X(x) + int(dx * s) + rr, Y(y) + int(dy * s) + rr), fill=(0xFF, 0xFF, 0xFF))
        draw.rectangle((X(x) - int(12 * s), Y(y) + int(4 * s), X(x) + int(36 * s), Y(y) + int(8 * s)), fill=(0xD8, 0xE4, 0xF4))

    cloud(40, 40, sx)
    cloud(132, 66, sx * 0.8)

    # two ranges of mountains, the nearer one darker, with snow on the far peaks
    def mountain(peak_x, peak_y, half, colour, snow=None):
        draw.polygon([(X(peak_x - half), horizon), (X(peak_x), Y(peak_y)), (X(peak_x + half), horizon)], fill=colour)
        if snow:
            cap = half * 0.28
            draw.polygon(
                [(X(peak_x - cap), Y(peak_y + cap * 1.2)), (X(peak_x), Y(peak_y)), (X(peak_x + cap), Y(peak_y + cap * 1.2)),
                 (X(peak_x + cap * 0.4), Y(peak_y + cap * 0.9)), (X(peak_x), Y(peak_y + cap * 1.3)), (X(peak_x - cap * 0.5), Y(peak_y + cap * 0.9))],
                fill=snow,
            )

    mountain(70, 62, 62, (0x6A, 0x74, 0xA8), (0xF0, 0xF4, 0xFF))
    mountain(168, 74, 54, (0x6A, 0x74, 0xA8), (0xF0, 0xF4, 0xFF))
    mountain(120, 92, 46, (0x4A, 0x52, 0x86))
    mountain(236, 96, 40, (0x4A, 0x52, 0x86))

    # hills, over a first coat of green so no gap shows where a hill dips below the horizon
    draw.rectangle((0, horizon, width, height), fill=(0x3E, 0x9A, 0x58))
    for base, amp, period, colour in ((128, 9, 70, (0x3E, 0x9A, 0x58)), (140, 7, 46, (0x2F, 0x86, 0x48))):
        points = [(0, height)]
        for x in range(0, width + 1):
            points.append((x, Y(base) - int(Y(amp) * math.sin(x / X(period) * math.pi + base))))
        points.append((width, height))
        draw.polygon(points, fill=colour)

    # the ground: grass with a dithered texture, darker towards the front
    dither(image, (0, Y(150), width, height), (0x3A, 0xA8, 0x4C), (0x24, 0x7C, 0x38))

    # a lake on the left with bright ripples
    draw.ellipse((X(-30), Y(166), X(96), Y(214)), fill=(0x2C, 0x78, 0xD0))
    for y, x0, x1 in ((178, 8, 40), (186, 30, 76), (196, 4, 52), (204, 28, 66)):
        draw.line((X(x0), Y(y), X(x1), Y(y)), fill=(0x9C, 0xD4, 0xFF))

    # a path from the house door to the front
    draw.polygon([(X(150), Y(170)), (X(160), Y(170)), (X(196), height), (X(150), height)], fill=(0xD8, 0xB0, 0x70))

    # the house
    hx, hy = X(128), Y(126)
    draw.rectangle((hx, hy, hx + X(54), hy + Y(44)), fill=(0xE0, 0x5A, 0x50))
    draw.rectangle((hx, hy + Y(40), hx + X(54), hy + Y(44)), fill=(0xA8, 0x38, 0x38))
    draw.polygon([(hx - X(6), hy), (hx + X(27), hy - Y(24)), (hx + X(60), hy)], fill=(0x7A, 0x30, 0x2C))
    draw.rectangle((hx + X(40), hy - Y(26), hx + X(47), hy - Y(8)), fill=(0x8A, 0x8A, 0x92))
    draw.rectangle((hx + X(22), hy + Y(22), hx + X(32), hy + Y(44)), fill=(0x4A, 0x30, 0x20))
    for wx in (6, 38):
        draw.rectangle((hx + X(wx), hy + Y(10), hx + X(wx + 10), hy + Y(20)), fill=(0xFF, 0xE8, 0x90))
        draw.line((hx + X(wx + 5), hy + Y(10), hx + X(wx + 5), hy + Y(20)), fill=(0x7A, 0x30, 0x2C))
        draw.line((hx + X(wx), hy + Y(15), hx + X(wx + 10), hy + Y(15)), fill=(0x7A, 0x30, 0x2C))

    # trees: a round one and two pines
    tx, ty = X(214), Y(150)
    draw.rectangle((tx - X(3), ty, tx + X(3), ty + Y(22)), fill=(0x6B, 0x42, 0x26))
    for dx, dy, rr in ((0, -8, 15), (-10, 0, 10), (10, 0, 10)):
        draw.ellipse((tx + X(dx) - X(rr), ty + Y(dy) - Y(rr), tx + X(dx) + X(rr), ty + Y(dy) + Y(rr)), fill=(0x1F, 0x7A, 0x3A))
    draw.ellipse((tx - X(8), ty - Y(18), tx + X(2), ty - Y(8)), fill=(0x3C, 0xA8, 0x54))
    for px0, base in ((104, 172), (236, 188)):
        draw.rectangle((X(px0) - X(2), Y(base), X(px0) + X(2), Y(base + 8)), fill=(0x6B, 0x42, 0x26))
        for i in range(3):
            draw.polygon([(X(px0 - 11 + i * 2), Y(base - i * 9)), (X(px0), Y(base - 16 - i * 9)), (X(px0 + 11 - i * 2), Y(base - i * 9))], fill=(0x18, 0x66, 0x40))

    # a small robot on the path
    rx, ry = X(166), Y(178)
    u = max(1, X(2))
    grey, dark, cyan = (0xC8, 0xCC, 0xD8), (0x50, 0x58, 0x70), (0x40, 0xE0, 0xF0)
    draw.rectangle((rx + 3 * u, ry - 3 * u, rx + 4 * u - 1, ry - 1), fill=dark)           # antenna
    draw.rectangle((rx + 2 * u, ry - 4 * u, rx + 5 * u - 1, ry - 3 * u - 1), fill=(0xF0, 0x50, 0x50))
    draw.rectangle((rx, ry, rx + 7 * u - 1, ry + 5 * u - 1), fill=grey)                  # head
    draw.rectangle((rx + u, ry + u, rx + 3 * u - 1, ry + 3 * u - 1), fill=cyan)
    draw.rectangle((rx + 4 * u, ry + u, rx + 6 * u - 1, ry + 3 * u - 1), fill=cyan)
    draw.rectangle((rx + u, ry + 5 * u, rx + 6 * u - 1, ry + 10 * u - 1), fill=dark)     # body
    draw.rectangle((rx + 2 * u, ry + 6 * u, rx + 5 * u - 1, ry + 8 * u - 1), fill=(0xFF, 0xD0, 0x30))
    draw.rectangle((rx - u, ry + 5 * u, rx, ry + 9 * u - 1), fill=grey)                  # arms
    draw.rectangle((rx + 7 * u - 1, ry + 5 * u, rx + 8 * u - 1, ry + 9 * u - 1), fill=grey)
    draw.rectangle((rx + u, ry + 10 * u, rx + 3 * u - 1, ry + 12 * u - 1), fill=grey)    # legs
    draw.rectangle((rx + 4 * u, ry + 10 * u, rx + 6 * u - 1, ry + 12 * u - 1), fill=grey)

    # a plain status bar: three lives and a row of ticks
    draw.rectangle((0, 0, width, Y(14)), fill=(0x10, 0x14, 0x28))
    for i in range(3):
        draw.rectangle((X(8 + i * 12), Y(4), X(8 + i * 12) + X(7), Y(4) + Y(7)), fill=(0xF0, 0x40, 0x50))
    for i in range(10):
        draw.rectangle((X(150 + i * 10), Y(5), X(150 + i * 10) + X(5), Y(5) + Y(5)), fill=(0xFF, 0xD0, 0x30) if i < 7 else (0x50, 0x58, 0x70))
    return image


if __name__ == "__main__":
    scene(int(sys.argv[2]), int(sys.argv[3])).save(sys.argv[1])
