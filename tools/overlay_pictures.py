#!/usr/bin/env python3
"""Makes the pictures the Overlays screen shows, from RetroArch's own overlays.

Each overlay in app/src/main/assets/overlays.json is laid over Loadout's own test scene
(tools/shader_scene.py) the way RetroArch lays it over a game on a 1080p screen, and a small
copy is saved to app/src/main/assets/overlays/<id>.webp.

RetroArch is not run for these. An overlay is a picture drawn over the game, so this does
the same thing: the game goes in the part of the screen the overlay's file names (or, when
it names none, the middle of the screen at full height), and the overlay's picture goes on
top, over the whole screen or over the game only as its file says.

The overlays are from libretro's common-overlays (CC BY 4.0); see NOTICE.md.

Needs a checkout of https://github.com/libretro/common-overlays and Pillow.

Usage: python3 tools/overlay_pictures.py PATH/TO/common-overlays
"""
import json
import os
import subprocess
import sys
import tempfile

from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
LIST = os.path.join(ROOT, "app/src/main/assets/overlays.json")
OUT = os.path.join(ROOT, "app/src/main/assets/overlays")

SCREEN = (1920, 1080)
SMALL = (560, 315)
# The test scene at each kind of game's own size. The shape is the size's own.
SCENES = {"tv": (256, 224, 4 / 3), "handheld": (160, 144, 10 / 9), "gba": (240, 160, 3 / 2)}


def read_cfg(path):
    values = {}
    for line in open(path):
        if "=" in line:
            name, value = line.split("=", 1)
            values[name.strip()] = value.strip().strip('"')
    return values


def game_box(cfg, shape):
    """Where the game is drawn, in screen dots: left, top, width, height."""
    named = cfg.get("overlay0_viewport")
    if named:
        x, y, w, h = (float(part) for part in named.split(","))
        return round(x * SCREEN[0]), round(y * SCREEN[1]), round(w * SCREEN[0]), round(h * SCREEN[1])
    width = round(SCREEN[1] * shape)
    return (SCREEN[0] - width) // 2, 0, width, SCREEN[1]


def picture(overlay, overlays_dir, scenes):
    cfg_path = os.path.join(overlays_dir, overlay["path"])
    cfg = read_cfg(cfg_path)
    scene, shape = scenes[overlay["scene"]]
    x, y, w, h = game_box(cfg, shape)
    screen = Image.new("RGBA", SCREEN, (0, 0, 0, 255))
    screen.paste(scene.resize((w, h), Image.NEAREST), (x, y))
    art = Image.open(os.path.join(os.path.dirname(cfg_path), cfg["overlay0_overlay"])).convert("RGBA")
    if cfg.get("overlay0_full_screen", "false") == "true":
        screen.alpha_composite(art.resize(SCREEN, Image.LANCZOS))
    else:
        screen.alpha_composite(art.resize((w, h), Image.LANCZOS), (x, y))
    return screen.convert("RGB")


def main():
    if len(sys.argv) < 2:
        sys.exit(__doc__)
    overlays_dir = sys.argv[1]
    catalog = json.load(open(LIST))
    os.makedirs(OUT, exist_ok=True)
    with tempfile.TemporaryDirectory() as work:
        scenes = {}
        for name, (w, h, shape) in SCENES.items():
            path = os.path.join(work, name + ".png")
            subprocess.run(
                [sys.executable, os.path.join(HERE, "shader_scene.py"), path, str(w), str(h)],
                check=True, stdout=subprocess.DEVNULL,
            )
            scenes[name] = (Image.open(path).convert("RGBA"), shape)
        for overlay in catalog["overlays"]:
            path = os.path.join(OUT, overlay["id"] + ".webp")
            picture(overlay, overlays_dir, scenes).resize(SMALL, Image.LANCZOS).save(path, "WEBP", quality=86, method=6)
            print(overlay["id"], os.path.getsize(path))


if __name__ == "__main__":
    main()
