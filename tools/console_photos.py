#!/usr/bin/env python3
"""Collects console photos from Wikimedia Commons for Loadout's system grid.

For each system in console_candidates.json it asks Commons about every named file and
about the first few search results, records each one's licence and author, and downloads a
640-pixel copy of the first file whose licence is public domain or CC0. Nothing with any
other licence is downloaded. report.json holds what was found, for a person to check.

    python3 tools/console_photos.py tools/console_candidates.json out/
"""
import json
import sys
import time
import urllib.parse
import urllib.request
from pathlib import Path

API = "https://commons.wikimedia.org/w/api.php"
AGENT = "LoadoutConsolePhotos/1.0 (https://github.com; build script)"
FREE = ("public domain", "cc0", "pd")


def call(params):
    url = API + "?" + urllib.parse.urlencode({**params, "format": "json"})
    request = urllib.request.Request(url, headers={"User-Agent": AGENT})
    with urllib.request.urlopen(request, timeout=30) as response:
        return json.load(response)


def describe(titles):
    """Licence, author and a 640-pixel address for each file title that exists."""
    found = {}
    for start in range(0, len(titles), 20):
        data = call({
            "action": "query", "prop": "imageinfo", "iiprop": "url|extmetadata|size",
            "iiurlwidth": "640", "titles": "|".join("File:" + t for t in titles[start:start + 20]),
        })
        for page in data.get("query", {}).get("pages", {}).values():
            info = (page.get("imageinfo") or [None])[0]
            if not info:
                continue
            meta = info.get("extmetadata", {})
            found[page["title"].removeprefix("File:").replace(" ", "-")] = {
                "title": page["title"],
                "licence": meta.get("LicenseShortName", {}).get("value", ""),
                "author": meta.get("Artist", {}).get("value", ""),
                "thumb": info.get("thumburl", ""),
                "page": info.get("descriptionurl", ""),
                "width": info.get("width"), "height": info.get("height"),
            }
    return found


def search(words):
    data = call({"action": "query", "list": "search", "srnamespace": "6", "srlimit": "8",
                 "srsearch": words + " Evan-Amos"})
    return [hit["title"].removeprefix("File:") for hit in data.get("query", {}).get("search", [])]


def is_free(licence):
    return any(word in licence.lower() for word in FREE)


def main(source, out):
    out = Path(out)
    out.mkdir(parents=True, exist_ok=True)
    report = {}
    for system, spec in json.loads(Path(source).read_text()).items():
        named = describe(spec["files"])
        suggested = describe(search(spec["search"]))
        entry = {"named": named, "suggested": suggested, "chosen": None}
        for name in spec["files"]:
            match = named.get(name.replace(" ", "-")) or named.get(name)
            if match and is_free(match["licence"]) and match["thumb"]:
                ending = ".png" if match["thumb"].lower().endswith(".png") else ".jpg"
                request = urllib.request.Request(match["thumb"], headers={"User-Agent": AGENT})
                with urllib.request.urlopen(request, timeout=60) as response:
                    (out / (system + ending)).write_bytes(response.read())
                entry["chosen"] = match
                break
        report[system] = entry
        print(system, "->", (entry["chosen"] or {}).get("title", "nothing free among the named files"))
        time.sleep(1)
    (out / "report.json").write_text(json.dumps(report, indent=1))


if __name__ == "__main__":
    main(*sys.argv[1:3])
