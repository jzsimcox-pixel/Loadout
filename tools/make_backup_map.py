import json, re, sys
APP = "{{INTERNAL}}/Android/data/{{PKG}}/files"
ps2 = {"states": ["^sstates/"], "saves": ["^memcards/"],
       "settings": ["^[^/]+\\.(ini|json)$", "^inis/", "^gamesettings/", "^inputprofiles/"]}
ps3 = {"saves": ["(^|/)dev_hdd0/home/[^/]+/(savedata|trophy)/"],
       "settings": ["(^|/)config\\.yml$", "(^|/)custom_configs/", "(^|/)input_configs/", "^[^/]+\\.(ini|json|yml|toml)$"]}
# Eden and its nightly build are separate apps that keep their files the same way.
eden = {"saves": ["^nand/user/save/", "^nand/system/save/8000000000000010/"], "settings": ["^config/"]}
m = {
 "version": 1,
 "skip": ["cache", "caches", "shader_cache", "shadercache", "shaders_cache", "shader", "shaders",
          "logs", "log", "crash", "crashes", "dump", "dumps", "screenshots", "covers", "textures",
          "load", "resourcepacks", "tmp", "temp"],
 "general": {
  "states": ["(^|/)(states?|sstates|savestates?|statesaves|ppsspp_state)/", "\\.(state|savestate)(\\.auto)?$", "\\.st[0-9]$"],
  "saves": ["(^|/)(saves?|savedata|savegames?|memcards?|memory ?cards?|sram|battery)/",
            "\\.(sav|srm|mcd|mcr|mpk|eep|sra|fla|gci|vmu|ps2)$"],
  "settings": ["(^|/)(config|configs|inis|settings|gamesettings|inputprofiles|controllerprofiles|profiles|mappings|remaps|controls)/",
               "^[^/]+\\.(ini|cfg|conf|json|xml|toml|yml|yaml|opt)$"],
 },
 "fallbackRoot": APP,
 "emulators": {
  "RetroArch": {"roots": [
     {"path": "{{RETROARCH_SAVES}}", "kind": "saves"},
     {"path": "{{RETROARCH_STATES}}", "kind": "states"},
     {"path": "{{INTERNAL}}/RetroArch/config", "kind": "settings"},
     {"path": APP, "rest": False, "rules": {"settings": ["^retroarch\\.cfg$"]}},
  ]},
  "Dolphin": {"roots": [{"path": APP, "rules": {
     "states": ["^StateSaves/"], "saves": ["^GC/", "^Wii/"], "settings": ["^Config/", "^GameSettings/"]}}]},
  "DuckStation": {"roots": [{"path": APP, "rules": {
     "states": ["^savestates/"], "saves": ["^memcards/"],
     "settings": ["^settings\\.ini$", "^gamesettings/", "^inputprofiles/"]}}]},
  "PPSSPP": {"roots": [
     dict(r, rules={"states": ["^PPSSPP_STATE/"], "saves": ["^SAVEDATA/"], "settings": ["^SYSTEM/[^/]+\\.ini$"]})
     for r in ({"path": "{{INTERNAL}}/PSP"}, {"path": APP + "/PSP"}, {"find": "PSP/SYSTEM", "path": "PSP"})],
     "note": "PPSSPP keeps its PSP folder wherever you pointed it; Loadout looks near the top of the card and the handheld."},
  "ARMSX2": {"roots": [{"path": "{{INTERNAL}}/Armsx2", "rules": ps2}, {"path": APP, "rules": ps2}]},
  "NetherSX2": {"roots": [{"path": APP, "rules": ps2}]},
  "Eden": {"roots": [{"path": APP, "rules": eden}],
     "note": "Eden's saves belong to its user profile, which is copied with them."},
  "Eden Nightly": {"roots": [{"path": APP, "rules": eden}],
     "note": "Eden Nightly keeps its own saves, apart from Eden's. Its user profile is copied with them."},
  "Azahar": {"roots": [
     {"find": "sdmc/Nintendo 3DS", "rules": {
        "states": ["^states/"],
        "saves": ["^sdmc/Nintendo 3DS/[^/]+/[^/]+/title/[^/]+/[^/]+/data/", "^sdmc/Nintendo 3DS/[^/]+/[^/]+/extdata/",
                  "^nand/data/[^/]+/(sysdata|extdata)/"],
        "settings": ["^config/"]}},
     {"path": APP, "alsoGeneral": True, "rules": {"states": ["^states/"]}}],
     "note": "Azahar keeps its files in the folder you chose when you first opened it."},
  "Flycast": {"roots": [{"path": APP, "alsoGeneral": True, "rules": {
     "states": ["\\.state$"], "saves": ["(^|/)vmu_save_[^/]*\\.bin$"], "settings": ["^emu\\.cfg$", "^mappings/"]}}]},
  "Cemu": {"roots": [{"path": APP, "alsoGeneral": True, "rules": {
     "saves": ["^mlc01/usr/save/"], "settings": ["^settings\\.xml$", "^controllerProfiles/", "^gameProfiles/"]}}]},
  "Vita3K": {"roots": [{"path": APP, "alsoGeneral": True, "rules": {
     "saves": ["(^|/)ux0/user/[^/]+/savedata/"], "settings": ["(^|/)config\\.yml$"]}}]},
  "hakuX": {"roots": [{"path": APP, "alsoGeneral": True, "rules": {
     "saves": ["\\.qcow2$", "(^|/)eeprom\\.bin$"], "settings": ["(^|/)xemu\\.toml$"]}}]},
  "Mupen64Plus FZ": {"roots": [{"path": APP, "alsoGeneral": True, "rules": {
     "states": ["^GameData/.*/(AutoSaves|SlotSaves|UserSaves)/"], "saves": ["^GameData/.*/SramData/"]}}]},
  "ARMSX3": {"roots": [{"path": APP, "rules": ps3}]},
  "aPS3e": {"roots": [{"path": APP, "rules": ps3}]},
  "RPCSX": {"roots": [{"path": APP, "rules": ps3}]},
  "WatermelonDS": {"roots": [{"path": APP}], "note": "WatermelonDS keeps saves next to the games unless you changed that."},
  "melonDS": {"roots": [{"path": APP}], "note": "melonDS keeps saves next to the games unless you changed that."},
 },
}
# every expression must compile
for r in [m["general"]] + [x.get("rules", {}) for e in m["emulators"].values() for x in e["roots"]]:
    for k in ("states", "saves", "settings"):
        for p in r.get(k, []): re.compile(p)
json.dump(m, open(sys.argv[1], "w"), indent=2); open(sys.argv[1], "a").write("\n")
print("emulators:", len(m["emulators"]))
