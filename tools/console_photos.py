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
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

API = "https://commons.wikimedia.org/w/api.php"
AGENT = "LoadoutConsolePhotos/1.0 (https://github.com; build script)"
FREE = ("public domain", "cc0", "pd")


def fetch(url):
    """The bytes at an address. Commons asks busy clients to slow down, so a refusal is waited out."""
    for attempt in range(6):
        try:
            request = urllib.request.Request(url, headers={"User-Agent": AGENT})
            with urllib.request.urlopen(request, timeout=60) as response:
                return response.read()
        except urllib.error.HTTPError as error:
            if error.code not in (429, 503) or attempt == 5:
                raise
            time.sleep(20 * (attempt + 1))


def call(params):
    time.sleep(1)
    return json.loads(fetch(API + "?" + urllib.parse.urlencode({**params, "format": "json"})))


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


def search_any(words, limit=25):
    """File titles matching the words, from any photographer."""
    data = call({"action": "query", "list": "search", "srnamespace": "6", "srlimit": str(limit), "srsearch": words})
    return [hit["title"].removeprefix("File:") for hit in data.get("query", {}).get("search", [])]


def survey(source, out):
    """For systems with no photo yet: every free photo a wider search turns up, to pick from by eye."""
    out = Path(out)
    out.mkdir(parents=True, exist_ok=True)
    report = {}
    for system, queries in json.loads(Path(source).read_text()).items():
        titles = []
        for words in queries:
            for title in search_any(words):
                if title not in titles and title.lower().endswith((".jpg", ".jpeg", ".png")):
                    titles.append(title)
            time.sleep(1)
        found = describe(titles)
        free = [v for v in found.values() if is_free(v["licence"]) and v["thumb"] and (v["width"] or 0) >= 800]
        kept = []
        for number, match in enumerate(free[:12], start=1):
            ending = ".png" if match["thumb"].lower().endswith(".png") else ".jpg"
            name = f"survey-{system}-{number:02d}{ending}"
            try:
                (out / name).write_bytes(fetch(match["thumb"]))
                kept.append({**match, "saved": name})
            except Exception as error:  # one bad download should not end the survey
                print("skipped", match["title"], error)
            time.sleep(2)
        report[system] = {"looked_at": len(found), "free": kept,
                          "other_licences": sorted({v["licence"] for v in found.values() if not is_free(v["licence"])})}
        print(system, "->", len(found), "looked at,", len(kept), "free")
    (out / "survey.json").write_text(json.dumps(report, indent=1))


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
                (out / (system + ending)).write_bytes(fetch(match["thumb"]))
                time.sleep(2)
                entry["chosen"] = match
                break
        report[system] = entry
        print(system, "->", (entry["chosen"] or {}).get("title", "nothing free among the named files"))
        time.sleep(1)
    (out / "report.json").write_text(json.dumps(report, indent=1))


if __name__ == "__main__":
    if sys.argv[1] == "survey":
        survey(*sys.argv[2:4])
    else:
        main(*sys.argv[1:3])
