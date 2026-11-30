#!/usr/bin/env python3
"""Makes the pictures the "Menu look" screen shows, by running RetroArch itself.

RetroArch is started with each menu style, colour and icon set Loadout offers, its main menu
is captured, and a small copy is saved to app/src/main/assets/menus/<name>.webp. Nothing is
drawn by hand: these are RetroArch's own menus.

The menus are RetroArch's (GPLv3) and the icons and fonts in them come from libretro's
retroarch-assets (CC BY 4.0); see NOTICE.md.

Needs, on a computer rather than the handheld:
  - retroarch, xvfb-run, dbus-run-session and ImageMagick's import
  - a checkout of https://github.com/libretro/retroarch-assets (for every icon set)
  - Pillow

Usage: python3 tools/menu_pictures.py PATH/TO/retroarch-assets [name ...]
"""
import os
import subprocess
import sys
import tempfile
from concurrent.futures import ThreadPoolExecutor

from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(os.path.dirname(HERE), "app/src/main/assets/menus")

WINDOW = (960, 540)
# The panel the picture sits in is about this many screen dots wide on a 1080p handheld.
SMALL = (560, 315)
SECONDS = 6

# The same for every picture: a plain window, no clock or version line that would date the
# picture, and none of the entries only a desktop computer has.
COMMON = {
    "video_driver": "gl",
    "video_fullscreen": "false",
    "video_windowed_fullscreen": "false",
    "video_window_save_positions": "false",
    "video_window_show_decorations": "false",
    "video_window_custom_size_enable": "true",
    "video_windowed_position_width": str(WINDOW[0]),
    "video_windowed_position_height": str(WINDOW[1]),
    "audio_driver": "null",
    "menu_show_start_screen": "false",
    "pause_nonactive": "false",
    "config_save_on_exit": "false",
    "menu_enable_widgets": "false",
    "menu_timedate_enable": "false",
    "menu_core_enable": "false",
    "desktop_menu_enable": "false",
    "menu_show_restart_retroarch": "false",
}

XMB_COLOURS = 22
XMB_ICONS = 12
OZONE_COLOURS = 15
# No picture for these. XMB's "Wallpaper" colour and "Custom" icons show files of the user's
# own. Ozone's two newest colours are newer than the RetroArch this was last run with (1.18).
# And that RetroArch, on a desktop, drew no icons at all for the FlatUX, Systematic and
# Retrosystem sets, so a capture of them would show something a handheld does not.
NO_PICTURE = {
    "xmb-colour-10", "xmb-icons-6", "ozone-colour-13", "ozone-colour-14",
    "xmb-icons-2", "xmb-icons-4", "xmb-icons-7",
}


def wanted():
    shots = {"menu-" + driver: {"menu_driver": driver} for driver in ("xmb", "ozone", "rgui", "glui")}
    # RGUI only fills the screen when RetroArch has the whole screen.
    shots["menu-rgui"]["video_fullscreen"] = "true"
    for n in range(XMB_COLOURS):
        shots["xmb-colour-%d" % n] = {"menu_driver": "xmb", "xmb_menu_color_theme": str(n)}
    for n in range(XMB_ICONS):
        shots["xmb-icons-%d" % n] = {"menu_driver": "xmb", "xmb_theme": str(n)}
    for n in range(OZONE_COLOURS):
        shots["ozone-colour-%d" % n] = {"menu_driver": "ozone", "ozone_menu_color_theme": str(n)}
    return {name: settings for name, settings in shots.items() if name not in NO_PICTURE}


def capture(name, settings, assets):
    with tempfile.TemporaryDirectory() as home:
        cfg = os.path.join(home, "retroarch.cfg")
        values = dict(COMMON, assets_directory=assets, **settings)
        with open(cfg, "w") as out:
            out.writelines('%s = "%s"\n' % pair for pair in values.items())
        raw = os.path.join(home, "shot.png")
        script = (
            'dbus-run-session -- retroarch --config "%s" --menu >/dev/null 2>&1 & pid=$!; sleep %d; '
            'import -window root "%s"; kill $pid; sleep 0.5; kill -9 $pid 2>/dev/null; true' % (cfg, SECONDS, raw)
        )
        env = dict(os.environ, HOME=home, XDG_CONFIG_HOME=os.path.join(home, "xdg"), LIBGL_ALWAYS_SOFTWARE="1")
        subprocess.run(
            ["xvfb-run", "-a", "-s", "-screen 0 %dx%dx24" % WINDOW, "bash", "-c", script],
            env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
        )
        if not os.path.exists(raw):
            return name, 0
        os.makedirs(OUT, exist_ok=True)
        path = os.path.join(OUT, name + ".webp")
        Image.open(raw).convert("RGB").resize(SMALL, Image.LANCZOS).save(path, "WEBP", quality=82, method=6)
        return name, os.path.getsize(path)


def main():
    if len(sys.argv) < 2:
        sys.exit(__doc__)
    assets = os.path.abspath(sys.argv[1])
    only = set(sys.argv[2:])
    shots = {name: s for name, s in wanted().items() if not only or name in only}
    failed = []
    with ThreadPoolExecutor(max_workers=4) as pool:
        for name, size in pool.map(lambda item: capture(item[0], item[1], assets), shots.items()):
            print(name, size or "FAILED")
            if not size:
                failed.append(name)
    if failed:
        sys.exit("Could not capture: " + ", ".join(failed))


if __name__ == "__main__":
    main()
