# Credits for bundled pictures

Loadout shows small pictures so that a choice can be seen before it is made. None of them
is hand-drawn, and all are made by scripts in `tools/`.

## RetroArch menu pictures (`app/src/main/assets/menus`)

Captures of RetroArch's own main menu in each style, colour and icon set, made by
`tools/menu_pictures.py`.

- RetroArch is by the libretro team and contributors, under the GNU GPL v3:
  https://github.com/libretro/RetroArch
- The icons and fonts seen in the menus are from libretro's retroarch-assets, under
  Creative Commons Attribution 4.0 (CC BY 4.0): https://github.com/libretro/retroarch-assets
  The captures are scaled down and otherwise unchanged.

## Shader pictures (`app/src/main/assets/shaders`)

What each shader draws when it is run over Loadout's own test scene (`tools/shader_scene.py`),
made by `tools/shader_pictures.py` with librashader. The shaders are from libretro's
slang-shaders, each by its own authors and under its own licence:
https://github.com/libretro/slang-shaders

## Overlay pictures (`app/src/main/assets/overlays`)

Each overlay laid over Loadout's own test scene, scaled down, made by
`tools/overlay_pictures.py`. The overlays are from libretro's common-overlays, by its
contributors, under Creative Commons Attribution 4.0 (CC BY 4.0):
https://github.com/libretro/common-overlays

Loadout bundles none of the shaders, overlays, icons or RetroArch itself, only these pictures.
