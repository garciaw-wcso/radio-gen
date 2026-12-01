#!/usr/bin/env python3
# ============================================================================
# FILE: generator/build_podcasts.py
# Copyright (c) 2026 Washtenaw County Sheriff's Office. See the file LICENSE.
# SPDX-License-Identifier: BSD-3-Clause
# STATUS: In use. Run by the cloud build for every podcast app.
#
# WHAT IS THIS FILE?
#   The show generator. It runs during a podcast build, before the app is
#   compiled. It takes the saved show list, checks every feed, downloads
#   and shrinks each cover, and writes the show list the app is built
#   from.
#
# WHY DOES IT MATTER?
#   The shows written here are the only shows the app will display.
#   Episodes are not packed in. The app gets those from the relay while it
#   runs.
#
# HOW TO RUN IT (from the top folder of this repository)
#   python3 generator/build_podcasts.py samples/podcasts.csv --assets podcast/src/main/assets
#   Covers are shrunk with the Pillow library when it is installed.
#   Without it, small covers are kept as they are and large ones are
#   skipped.
#
# WHAT HAPPENS IF IT IS REMOVED OR BROKEN?
#   No podcast app can be built. podcast/build.gradle.kts refuses to build
#   without the show list this tool writes.
#
# NEVER CHANGE WITHOUT REVIEW:
#   show_id. The website (worker/src/feed.js) and the relay work out IDs
#   the same way. If they stop agreeing, the app's shows no longer match
#   the relay's.
# ============================================================================
"""
Build the show list that gets compiled into the podcast APK.

Input: podcasts.csv from the builder page (columns: id, feed_url, name, author, genre,
language, image_url; only feed_url and name are required).

Outputs:
  <assets>/podcasts.json       the approved shows (the episode relay supplies their episodes)
  <assets>/covers/<id>.jpg     cover art, shrunk to 600 px (needs Pillow; otherwise kept if small)
  <report>                     Markdown build report

Show ids are the first 16 hex characters of SHA-256 of the feed link, the same ids the
builder page and the relay use.
"""
from __future__ import annotations

import argparse
import concurrent.futures as cf
import csv
import datetime as dt
import hashlib
import io
import json
import re
import sys
import urllib.error
import urllib.request
import xml.etree.ElementTree as ET
from dataclasses import dataclass, field
from pathlib import Path

# WHAT: The name this tool gives when it downloads feeds and covers.
UA = "radiogen-podcast-builder/1.0"
# WHAT: Limits: 20 seconds to wait, a feed of at most 15 MB, a cover of at most 8 MB, and
#       covers shrunk to 600 dots across.
TIMEOUT = 20
MAX_FEED = 15 * 1024 * 1024
MAX_COVER = 8 * 1024 * 1024
COVER_PX = 600
# WHAT: The name of the set of extra feed fields that Apple introduced and most podcasts use
#       (author, cover, categories).
NS = {"itunes": "http://www.itunes.com/dtds/podcast-1.0.dtd"}

try:  # optional: shrink covers so the APK stays small
    from PIL import Image  # type: ignore
except Exception:  # pragma: no cover
    Image = None


# WHAT: A permanent problem with a show, such as an address that is not a feed. The show is
#       left out.
class BuildError(Exception):
    pass


# WHAT: A temporary problem, such as a server not answering during the build. The show is
#       kept with a warning, because the relay will try again later.
class Unreachable(Exception):
    """A temporary problem: keep the show, warn in the report."""


# WHAT: Everything known about one show. Fields left blank on the list are filled in from
#       the feed.
@dataclass
class Show:
    feed_url: str
    name: str
    id: str = ""
    author: str = ""
    genre: str = ""
    language: str = ""
    image_url: str = ""
    description: str = ""
    cover: str = ""
    episodes: int = 0
    newest: str = ""
    status: str = "unchecked"
    notes: list[str] = field(default_factory=list)


# WHAT: A show's ID: the first 16 characters of the SHA-256 fingerprint of its feed address.
def show_id(url: str) -> str:
    return hashlib.sha256(url.strip().encode()).hexdigest()[:16]


# WHAT: Turn a description written as a web page into short plain text.
def plain(s: str, limit: int = 800) -> str:
    s = re.sub(r"<(br|/p|/div|/li)[^>]*>", "\n", s or "", flags=re.I)
    s = re.sub(r"<[^>]+>", "", s)
    s = (s.replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
           .replace("&quot;", '"').replace("&#39;", "'"))
    s = re.sub(r"[ \t]+", " ", s)
    s = re.sub(r"\n\s*\n+", "\n\n", s).strip()
    return s if len(s) <= limit else s[:limit].rsplit(" ", 1)[0] + "…"


# WHAT: Download an address, refusing anything over the size limit.
def get(url: str, cap: int) -> bytes:
    req = urllib.request.Request(url, headers={"User-Agent": UA})
    with urllib.request.urlopen(req, timeout=TIMEOUT) as r:
        data = r.read(cap + 1)
    if len(data) > cap:
        raise BuildError("file is too large")
    return data


# WHAT: Language codes and the words shown for them.
LANG = {"en": "English", "es": "Spanish", "zh": "Chinese", "ar": "Arabic", "he": "Hebrew",
        "fr": "French", "vi": "Vietnamese", "pt": "Portuguese"}


# WHAT: Check one show's feed and fill in its details.
# HOW:  A feed that is gone, is not a podcast feed, or has no playable episodes fails the
#       show. A server that does not answer only warns. A note is added when the newest
#       episode is more than 180 days old.
def read_feed(s: Show) -> None:
    try:
        raw = get(s.feed_url, MAX_FEED)
    except urllib.error.HTTPError as e:
        if e.code in (404, 410):
            raise BuildError(f"the feed link is gone (HTTP {e.code})")
        raise Unreachable(f"feed answered HTTP {e.code}; kept, the relay will retry")
    except (urllib.error.URLError, OSError) as e:
        raise Unreachable(f"feed unreachable during the build ({getattr(e, 'reason', e)}); kept, the relay will retry")
    except BuildError:
        raise
    try:
        root = ET.fromstring(raw)
    except ET.ParseError:
        raise BuildError("the feed isn't readable XML")
    ch = root.find("channel")
    if root.tag != "rss" or ch is None:
        raise BuildError("the link isn't an RSS podcast feed")
    items = [i for i in ch.findall("item") if i.find("enclosure") is not None and (i.find("enclosure").get("url") or "")]
    if not items:
        raise BuildError("the feed has no playable episodes")
    s.episodes = len(items)
    s.description = plain(ch.findtext("description") or ch.findtext("itunes:summary", namespaces=NS) or "")
    if not s.author:
        s.author = plain(ch.findtext("itunes:author", namespaces=NS) or "", 120)
    img = ch.find("itunes:image", NS)
    feed_img = (img.get("href") if img is not None else "") or (ch.findtext("image/url") or "")
    s.image_url = feed_img.strip() or s.image_url  # prefer the full-size feed art
    if not s.language:
        s.language = LANG.get((ch.findtext("language") or "").lower().split("-")[0], "")
    if not s.genre:
        cats = [c.get("text") for c in ch.findall("itunes:category", NS) if c.get("text")]
        s.genre = ", ".join(cats[:2])
    dates = []
    for it in items[:50]:
        try:
            from email.utils import parsedate_to_datetime
            d = parsedate_to_datetime(it.findtext("pubDate") or "")
            dates.append(d if d.tzinfo else d.replace(tzinfo=dt.timezone.utc))
        except Exception:
            pass
    if dates:
        newest = max(d for d in dates if d)
        s.newest = newest.date().isoformat()
        age = (dt.datetime.now(newest.tzinfo) - newest).days
        if age > 180:
            s.notes.append(f"no new episodes in {age} days")


# WHAT: Download a show's cover into the app's folder, shrunk to 600 dots across. If that
#       fails, the app shows a colored square with the show's name.
def fetch_cover(s: Show, covers: Path) -> None:
    if not s.image_url:
        s.notes.append("no cover art; the app shows the show's initials")
        return
    try:
        data = get(s.image_url, MAX_COVER)
    except Exception as e:
        s.notes.append(f"cover download failed ({getattr(e, 'reason', e)})")
        return
    out = covers / f"{s.id}.jpg"
    if Image is not None:
        try:
            im = Image.open(io.BytesIO(data))
            im = im.convert("RGB")
            im.thumbnail((COVER_PX, COVER_PX))
            im.save(out, "JPEG", quality=85, optimize=True)
            s.cover = f"covers/{out.name}"
            return
        except Exception as e:
            s.notes.append(f"cover isn't a readable image ({e.__class__.__name__})")
            return
    if len(data) <= 400 * 1024 and data[:3] == b"\xff\xd8\xff":
        out.write_bytes(data)
        s.cover = f"covers/{out.name}"
    else:
        s.notes.append("cover skipped (install Pillow to shrink large covers)")


# WHAT: Read the show list from its CSV file and work out each show's ID.
def load(paths: list[Path]) -> list[Show]:
    shows = []
    for p in paths:
        rows = csv.DictReader(io.StringIO(p.read_text(encoding="utf-8-sig")))
        for n, r in enumerate(rows, start=2):
            r = {(k or "").strip().lower(): (v or "").strip() for k, v in r.items()}
            url = r.get("feed_url") or r.get("url") or r.get("rss")
            if not url:
                continue
            if not re.match(r"^https?://", url, re.I):
                raise BuildError(f"{p.name} line {n}: '{url}' must start with http:// or https://")
            s = Show(feed_url=url, name=r.get("name") or url, author=r.get("author", ""), genre=r.get("genre", ""),
                     language=r.get("language", ""), image_url=r.get("image_url", ""))
            s.id = show_id(url)
            if r.get("id") and r["id"] != s.id:
                raise BuildError(f"{p.name} line {n}: id doesn't match the feed link")
            shows.append(s)
    return shows


# WHAT: Write the build report: shows kept, with notes, and shows rejected, with reasons.
def report(path: Path, kept: list[Show], dropped: list[Show]) -> None:
    lines = ["# Podcast build report", "",
             f"- Built: {dt.datetime.now(dt.timezone.utc).replace(microsecond=0).isoformat()}",
             f"- Shows in APK: **{len(kept)}**", f"- Shows rejected: **{len(dropped)}**", ""]
    if dropped:
        lines += ["## Rejected (not in the APK)", "", "| Show | Reason |", "|---|---|"]
        lines += [f"| {s.name} | {'; '.join(s.notes)} |" for s in dropped] + [""]
    lines += ["## Included", "", "| Show | Episodes | Newest | Cover | Notes |", "|---|---|---|---|---|"]
    lines += [f"| {s.name} | {s.episodes or '?'} | {s.newest or '?'} | {'yes' if s.cover else 'no'} | {'; '.join(s.notes)} |" for s in kept]
    path.write_text("\n".join(lines) + "\n", encoding="utf-8")


# WHAT: The whole job, in order.
# HOW:  Read the list. Drop repeats. Check every feed and fetch its cover (8 at a time).
#       Leave out failures. Write the report and the show list. If no show passes, the build
#       stops.
def main(argv=None) -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("inputs", nargs="+", type=Path)
    ap.add_argument("--assets", type=Path, required=True, help="podcast/src/main/assets")
    ap.add_argument("--report", type=Path, default=Path("podcast-report.md"))
    ap.add_argument("--no-probe", action="store_true", help="don't download feeds or covers (offline build)")
    args = ap.parse_args(argv)
    try:
        shows = load(args.inputs)
        if not shows:
            raise BuildError("the podcast list is empty")
        seen, unique = set(), []
        for s in shows:
            if s.id not in seen:
                seen.add(s.id)
                unique.append(s)
        covers = args.assets / "covers"
        if covers.exists():
            for f in covers.iterdir():
                f.unlink()
        covers.mkdir(parents=True, exist_ok=True)

        def check(s: Show) -> Show:
            if args.no_probe:
                return s
            try:
                read_feed(s)
                s.status = "ok"
            except Unreachable as e:
                s.status = "warn"
                s.notes.append(str(e))
            except BuildError as e:
                s.status = "fail"
                s.notes.append(str(e))
                return s
            fetch_cover(s, covers)
            return s

        with cf.ThreadPoolExecutor(max_workers=8) as pool:
            unique = list(pool.map(check, unique))
        kept = [s for s in unique if s.status != "fail"]
        dropped = [s for s in unique if s.status == "fail"]
        report(args.report, kept, dropped)
        if not kept:
            raise BuildError("no show passed the check; see the report")
        kept.sort(key=lambda s: s.name.lower())
        doc = {"schema": 1, "generated_at": dt.datetime.now(dt.timezone.utc).replace(microsecond=0).isoformat(),
               "shows": [{"id": s.id, "name": s.name, "author": s.author, "description": s.description,
                          "genre": s.genre, "language": s.language, "cover": s.cover or None} for s in kept]}
        args.assets.mkdir(parents=True, exist_ok=True)
        (args.assets / "podcasts.json").write_text(json.dumps(doc, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
        print(f"podcasts: {len(kept)} shows, {len(dropped)} rejected")
        return 0
    except BuildError as e:
        print(f"ERROR: {e}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    sys.exit(main())
