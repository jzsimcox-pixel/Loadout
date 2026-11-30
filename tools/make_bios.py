#!/usr/bin/env python3
"""Builds app/src/main/assets/bios.json, the list of BIOS files Loadout can recognise.

Fingerprints come from libretro's public System.dat, which lists the name, size and
MD5 of each system file. No BIOS file is read or stored by this script.

    curl -o System.dat https://raw.githubusercontent.com/libretro/libretro-database/master/dat/System.dat
    python3 tools/make_bios.py System.dat
"""
import json
import re
import sys
from pathlib import Path

OUT = Path(__file__).resolve().parent.parent / "app/src/main/assets/bios.json"
APP_BIOS = "{{INTERNAL}}/Android/data/{{PKG}}/files/bios"

# system id -> how its set is built. "pick" lists file names in order of preference;
# "all" means every listed file is needed, "any" means one is enough. Files are listed best first:
# when an emulator only needs one, Loadout gives it the first one it found.
SETS = [
    dict(system="psx", section="Sony - PlayStation", need="required", mode="any",
         pick=["scph5501.bin", "scph5500.bin", "scph5502.bin", "scph1001.bin", "scph7001.bin",
               "scph101.bin", "scph7002.bin", "scph1000.bin", "scph1002.bin", "scph3000.bin",
               "scph3500.bin", "scph5000.bin", "scph100.bin", "scph102A.bin", "scph102B.bin",
               "psxonpsp660.bin", "ps1_rom.bin"],
         standalone={"DuckStation": APP_BIOS}),
    dict(system="ps2", section="Sony - PlayStation 2", need="required", mode="any", keepName=True, sniff="ps2",
         prefix="pcsx2/bios/", standalone={"ARMSX2": APP_BIOS, "NetherSX2": APP_BIOS}),
    dict(system="gb", section="Nintendo - Gameboy", need="optional", mode="any", pick=["gb_bios.bin"]),
    dict(system="gbc", section="Nintendo - Gameboy Color", need="optional", mode="any", pick=["gbc_bios.bin"]),
    dict(system="gba", section="Nintendo - Game Boy Advance", need="optional", mode="any", pick=["gba_bios.bin"]),
    dict(system="nds", section="Nintendo - Nintendo DS", need="optional", mode="all",
         pick=["bios7.bin", "bios9.bin", "firmware.bin"], loose=["firmware.bin"]),
    dict(system="segacd", section="Sega - Mega CD - Sega CD", need="required", mode="any",
         pick=["bios_CD_U.bin", "bios_CD_E.bin", "bios_CD_J.bin"]),
    dict(system="tg16", section="NEC - PC Engine - TurboGrafx 16 - SuperGrafx", need="optional", mode="any",
         pick=["syscard3.pce"]),
    dict(system="dreamcast", section="Sega - Dreamcast", need="optional", mode="any", pick=["dc/dc_boot.bin"]),
    dict(system="saturn", section="Sega - Saturn", need="required", mode="any",
         pick=["saturn_bios.bin", "sega_101.bin", "mpr-17933.bin"], optionalWith=["Yaba Sanshiro 2", "RetroArch (YabaSanshiro)"]),
]


# Keys and firmware that each emulator takes in through its own menus. They differ from console
# to console, so they are recognised by file name alone, and Loadout only reports where they are.
IMPORTS = [
    dict(system="switch", need="required", what="prod.keys and a firmware zip",
         names=[r"(?i)^prod\.keys$", r"(?i)^title\.keys$", r"(?i)firmware.*\.zip$"]),
    dict(system="ps3", need="required", what="the PS3 firmware file, PS3UPDAT.PUP",
         names=[r"(?i)^ps3updat\.pup$"]),
    # hakuX says it needs none of these; other Xbox emulators do.
    dict(system="xbox", need="required", optionalWith=["hakuX"], what="the MCPX boot ROM, a BIOS and a hard disk image",
         names=[r"(?i)^mcpx.*\.bin$", r"(?i)^(complex|cromwell|evox).*\.bin$", r"(?i)\.qcow2$"]),
    dict(system="wiiu", need="optional", what="keys.txt, only for encrypted games",
         names=[r"(?i)^keys\.txt$"]),
    dict(system="n3ds", need="optional", what="aes_keys.txt, only for encrypted games",
         names=[r"(?i)^aes_keys\.txt$"]),
]


def read_dat(path):
    """Returns {section: [(name, size, md5)]} in file order."""
    sections, current = {}, None
    rom = re.compile(r'\s*rom \( name (?:"([^"]+)"|(\S+)) size (\d+) crc \w+ md5 (\w+)')
    for line in Path(path).read_text(encoding="utf-8", errors="replace").splitlines():
        comment = re.match(r'\s*comment "(.*)"', line)
        if comment:
            current = comment.group(1)
            continue
        found = rom.match(line)
        if found and current:
            sections.setdefault(current, []).append(
                (found.group(1) or found.group(2), int(found.group(3)), found.group(4).lower()))
    return sections


def ps2_rank(entry):
    """Retail consoles before debug units, America first, newest first."""
    found = re.match(r"ps2-(\d{4})([a-z])(d?)-(\d{8})", entry["name"])
    if not found:
        return (9, 9, 0, 0)
    version, region, debug, date = found.groups()
    return (1 if debug else 0, "aej".find(region) % 9 if region in "aej" else 8, -int(version), -int(date))


def build(dat):
    sets = []
    for spec in SETS:
        roms = dat[spec["section"]]
        files = []
        if "pick" in spec:
            for name in spec["pick"]:
                size, md5 = next((s, m) for n, s, m in roms if n == name)
                # Other names libretro lists for the same contents.
                aliases = sorted({n.split("/")[-1] for n, s, m in roms if m == md5 and n != name} - {name.split("/")[-1]})
                entry = {"name": name, "size": size, "md5": [md5]}
                if aliases:
                    entry["aliases"] = aliases
                if name in spec.get("loose", []):
                    entry["loose"] = True
                files.append(entry)
        else:
            for name, size, md5 in roms:
                if name.startswith(spec["prefix"]) and name.endswith(".bin"):
                    files.append({"name": name[len(spec["prefix"]):], "size": size, "md5": [md5]})
            files.sort(key=ps2_rank)
        item = {"system": spec["system"], "need": spec["need"], "mode": spec["mode"], "files": files}
        for key in ("keepName", "sniff", "standalone", "optionalWith"):
            if key in spec:
                item[key] = spec[key]
        sets.append(item)
    for spec in IMPORTS:
        item = {"system": spec["system"], "need": spec["need"], "mode": "any", "files": [],
                "importOnly": True, "what": spec["what"], "names": spec["names"]}
        if "optionalWith" in spec:
            item["optionalWith"] = spec["optionalWith"]
        sets.append(item)
    return {"version": 1, "source": "libretro-database System.dat", "sets": sets}


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    OUT.write_text(json.dumps(build(read_dat(sys.argv[1])), indent=1) + "\n", encoding="utf-8")
    print(f"wrote {OUT}")
