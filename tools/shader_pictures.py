#!/usr/bin/env python3
"""Makes the pictures the shader picker shows, by running the real shaders.

Each shader in app/src/main/assets/shaders.json is run over Loadout's own test scene
(tools/shader_scene.py) and a zoomed-in piece of what it draws is saved to
app/src/main/assets/shaders/<id>.webp. Nothing here is drawn by hand: the pictures are the
shaders' own output, so they change only when the shaders or the scene do.

Needs, on a computer rather than the handheld:
  - a checkout of https://github.com/libretro/slang-shaders
  - librashader-cli (cargo install librashader-cli --no-default-features --features opengl,wgpu)
  - xvfb-run and a software OpenGL driver if there is no screen
  - Pillow

Usage: python3 tools/shader_pictures.py PATH/TO/slang-shaders [--tool=PATH/TO/librashader-cli] [id ...]
"""
import json
import os
import subprocess
import sys
import tempfile

from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
LIST = os.path.join(ROOT, "app/src/main/assets/shaders.json")
OUT = os.path.join(ROOT, "app/src/main/assets/shaders")

# The scene each group is run over. scale is how much bigger than the game's own picture the
# shader draws: a 1080p handheld shows a 224-line console game at between four and five times
# its size and a 144-line handheld game at about seven, so these are close to the real thing.
# corner and piece say which part is kept, in the scene's own pixels: enough to fill the panel.
SCENES = {
    "tv": {"size": (256, 224), "scale": 4, "corner": (105, 123), "piece": (106, 80)},
    "handheld": {"size": (160, 144), "scale": 6, "corner": (62, 74), "piece": (70, 53)},
}


def scene_for(group):
    return "handheld" if group == "Handheld" else "tv"


def crop(image, scene):
    scale = SCENES[scene]["scale"]
    x, y = (c * scale for c in SCENES[scene]["corner"])
    w, h = (c * scale for c in SCENES[scene]["piece"])
    return image.convert("RGB").crop((x, y, x + w, y + h))


def four_shades(path):
    """The scene as an original Game Boy would send it: four shades of grey and nothing else.

    The shades are shared out evenly by brightness, so the picture uses all four the way a
    Game Boy game does instead of sinking into the two darkest.
    """
    grey = Image.open(path).convert("L")
    values = sorted(grey.tobytes())
    cuts = [values[len(values) * n // 4] for n in (1, 2, 3)]
    grey.point(lambda v: sum(v >= c for c in cuts) * 85).convert("RGB").save(path)


def save(image, name):
    os.makedirs(OUT, exist_ok=True)
    path = os.path.join(OUT, name + ".webp")
    image.save(path, "WEBP", lossless=True, quality=100, method=6)
    return os.path.getsize(path)


def main():
    args = [a for a in sys.argv[1:] if not a.startswith("--tool=")]
    tools = [a[len("--tool="):] for a in sys.argv[1:] if a.startswith("--tool=")]
    if not args:
        sys.exit(__doc__)
    shaders_dir = args[0]
    tool = tools[0] if tools else "librashader-cli"
    only = set(args[1:])
    catalog = json.load(open(LIST))

    with tempfile.TemporaryDirectory() as work:
        scenes = {}
        for name, scene in SCENES.items():
            path = os.path.join(work, name + ".png")
            w, h = scene["size"]
            subprocess.run(
                [sys.executable, os.path.join(HERE, "shader_scene.py"), path, str(w), str(h)],
                check=True, stdout=subprocess.DEVNULL,
            )
            scenes[name] = path
        # The Game Boy shader colours a four-shade picture, so that is what it is given.
        scenes["dmg"] = os.path.join(work, "dmg.png")
        Image.open(scenes["handheld"]).save(scenes["dmg"])
        four_shades(scenes["dmg"])

        if not only:
            # No shader: the scene as it is, made bigger with square pixels.
            plain = Image.open(scenes["tv"])
            w, h = plain.size
            scale = SCENES["tv"]["scale"]
            big = plain.resize((w * scale, h * scale), Image.NEAREST)
            print("none", save(crop(big, "tv"), "none"))

        failed = []
        for shader in catalog["shaders"]:
            if only and shader["id"] not in only:
                continue
            scene = scene_for(shader["group"])
            w, h = (c * SCENES[scene]["scale"] for c in SCENES[scene]["size"])
            picture = scenes["dmg"] if shader["look"] == "dmg" else scenes[scene]
            out = os.path.join(work, shader["id"] + ".png")
            command = [
                "xvfb-run", "-a", tool, "render",
                "-p", os.path.join(shaders_dir, shader["path"]),
                "-i", picture, "-o", out, "-r", "opengl3",
                "-d", "%dx%d" % (w, h),
                # A few frames, so shaders that build on the frame before have settled.
                "-f", "8",
            ]
            params = shader.get("params") or {}
            if params:
                command += ["--params", ",".join("%s=%s" % (k, float(v)) for k, v in params.items())]
            done = subprocess.run(command, capture_output=True, text=True)
            if done.returncode != 0 or not os.path.exists(out):
                failed.append(shader["id"])
                print(shader["id"], "FAILED", (done.stderr or "").strip().splitlines()[-1:] or "")
                continue
            print(shader["id"], save(crop(Image.open(out), scene), shader["id"]))
        if failed:
            sys.exit("Could not render: " + ", ".join(failed))


if __name__ == "__main__":
    main()
