#!/usr/bin/env python3
# ============================================================================
# FILE: generator/build_whitelist.py
# Copyright (c) 2026 Washtenaw County Sheriff's Office. See the file LICENSE.
# SPDX-License-Identifier: BSD-3-Clause
# STATUS: In use. Run by the cloud build for every radio app.
#
# WHAT IS THIS FILE?
#   The station generator. It runs during a radio build, before the app is
#   compiled. It takes the station list, tests every station, and writes
#   the three things the app is built from: the approved station list, the
#   station logos, and the list of sites the app may contact.
#
# WHY DOES IT MATTER?
#   This is where a list on a page becomes a lock in an app. For each
#   station it records every site name the stream actually uses, including
#   the ones a station passes listeners on to. Only those names go into
#   the app. A station that cannot be reached, or that turns out to be a
#   web page, is left out and named in the report.
#
# WHAT IT READS AND WRITES
#   The details are in the description just below this box, which is also
#   what the tool prints when run with the option that asks for help.
#
# HOW TO RUN IT (from the top folder of this repository)
#   python3 generator/build_whitelist.py samples/stations.csv --assets app/src/main/assets --res app/src/main/res
#   It needs only Python itself, no added libraries. It ends by printing
#   how many stations were kept and rejected. The build workflow runs it
#   for every radio build.
#
# WHAT HAPPENS IF IT IS REMOVED OR BROKEN?
#   No radio app can be built. app/build.gradle.kts refuses to build
#   without the station list this tool writes.
#
# NEVER CHANGE WITHOUT REVIEW:
#   - resolve_station, which decides which site names are allowed.
#   - write_network_config.
#   - The rule that a failed station is left out unless the option to
#     keep failures is given.
#   docs/DESIGN.md explains how the protections fit together.
# ============================================================================
"""
Build the station whitelist that gets compiled into the locked radio APK.

Inputs (any mix, any number):
  *.csv            columns: name, stream_url, genre, country, language, logo_url,
                   radiobrowser_id, extra_hosts   (only name + stream_url OR
                   radiobrowser_id are required; header names are case-insensitive)
  *.m3u / *.m3u8   playlist with #EXTINF titles (an HLS media playlist is treated
                   as a single stream, not a list of stations)
  *.pls            standard PLS playlist
  *.txt / *.ids    one Radio Browser station UUID per line ('#' comments allowed)

Outputs:
  <assets>/whitelist.json                  stations + allowed network hosts
  <assets>/logos/<station-id>.<ext>        logos bundled in the APK (no runtime fetch)
  <res>/xml/network_security_config.xml    cleartext HTTP only for whitelisted http hosts
  <report>                                 human-readable build report (Markdown)

Standard library only, so it runs anywhere Python 3.9+ is installed.
"""
from __future__ import annotations

import argparse
import concurrent.futures as cf
import configparser
import csv
import datetime as dt
import hashlib
import io
import ipaddress
import json
import os
import re
import sys
import urllib.error
import urllib.parse
import urllib.request
from dataclasses import dataclass, field, asdict
from pathlib import Path

# WHAT: The name this tool gives when it contacts station servers.
USER_AGENT = "radiogen-station-builder/1.0"
# WHAT: The Radio Browser directory's servers, tried in order.
RADIO_BROWSER_MIRRORS = [
    "https://de1.api.radio-browser.info",
    "https://de2.api.radio-browser.info",
    "https://fi1.api.radio-browser.info",
    "https://all.api.radio-browser.info",
]
# WHAT: Limits: a logo of at most 512 KB, the first 64 KB of a stream read as a test, and 12
#       seconds to wait for any server.
MAX_LOGO_BYTES = 512 * 1024
PROBE_BYTES = 64 * 1024
TIMEOUT = 12
# WHAT: The shape of a Radio Browser station ID.
UUID_RE = re.compile(r"^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$", re.I)
# WHAT: The labels servers use for playlist files, and the labels they use for sound.
PLAYLIST_TYPES = ("audio/x-scpls", "audio/scpls", "audio/x-mpegurl", "audio/mpegurl",
                  "application/x-mpegurl", "application/vnd.apple.mpegurl", "application/pls+xml")
AUDIO_TYPES = ("audio/", "application/ogg", "video/mp2t", "application/octet-stream")


# WHAT: Everything known about one station. The first group of fields comes from the list.
#       The second group is filled in by this tool: its ID, the address the app will use,
#       every site name the stream touches, its logo's file name, whether it is an ordinary
#       stream or "hls" (delivered as many small files), the result of its test, and notes
#       for the report.
@dataclass
class Station:
    name: str
    url: str
    genre: str = ""
    country: str = ""
    language: str = ""
    logo_url: str = ""
    extra_hosts: list[str] = field(default_factory=list)
    source: str = ""
    # filled in by the build
    id: str = ""
    resolved_url: str = ""
    hosts: set[str] = field(default_factory=set)
    logo_asset: str = ""
    kind: str = "stream"          # stream | hls
    status: str = "unchecked"     # ok | warn | fail | unchecked
    notes: list[str] = field(default_factory=list)


# WHAT: An error with a message meant for a person. It stops the build, or fails one
#       station.
class BuildError(Exception):
    pass


# --------------------------------------------------------------------------- parsing

# WHAT: Match a column heading to one of ours, ignoring capital letters and spacing, and
#       accepting common alternatives such as "url" for "stream_url".
def norm_header(h: str) -> str:
    h = (h or "").strip().lower().replace(" ", "_").replace("-", "_")
    aliases = {"title": "name", "station": "name", "station_name": "name",
               "url": "stream_url", "stream": "stream_url", "streamurl": "stream_url",
               "logo": "logo_url", "favicon": "logo_url", "image": "logo_url",
               "genres": "genre", "tags": "genre", "uuid": "radiobrowser_id",
               "stationuuid": "radiobrowser_id", "rb_id": "radiobrowser_id"}
    return aliases.get(h, h)


# WHAT: Read stations from a CSV file. Rows that give only a Radio Browser ID are returned
#       separately, to be looked up.
def parse_csv(path: Path) -> tuple[list[Station], list[str]]:
    text = path.read_text(encoding="utf-8-sig", errors="replace")
    stations, rb_ids = [], []
    reader = csv.DictReader(io.StringIO(text))
    if not reader.fieldnames:
        raise BuildError(f"{path.name}: CSV has no header row")
    reader.fieldnames = [norm_header(h) for h in reader.fieldnames]
    if "stream_url" not in reader.fieldnames and "radiobrowser_id" not in reader.fieldnames:
        raise BuildError(f"{path.name}: CSV needs a 'stream_url' or 'radiobrowser_id' column "
                         f"(found: {', '.join(reader.fieldnames)})")
    for i, row in enumerate(reader, start=2):
        row = {k: (v or "").strip() for k, v in row.items() if k}
        if not any(row.values()):
            continue
        rb = row.get("radiobrowser_id", "")
        url = row.get("stream_url", "")
        if rb and not url:
            if not UUID_RE.match(rb):
                raise BuildError(f"{path.name} line {i}: '{rb}' is not a Radio Browser UUID")
            rb_ids.append(rb)
            continue
        if not url:
            raise BuildError(f"{path.name} line {i}: missing stream_url")
        stations.append(Station(
            name=row.get("name") or url,
            url=url,
            genre=row.get("genre", ""),
            country=row.get("country", ""),
            language=row.get("language", ""),
            logo_url=row.get("logo_url", ""),
            extra_hosts=[h.strip().lower() for h in re.split(r"[;,\s]+", row.get("extra_hosts", "")) if h.strip()],
            source=f"{path.name}:{i}",
        ))
    return stations, rb_ids


# WHAT: Read stations from an M3U playlist, taking each station's name from the line above
#       its address.
def parse_m3u_text(text: str, source: str) -> list[Station]:
    lines = [l.strip() for l in text.splitlines()]
    if any(l.startswith("#EXT-X-TARGETDURATION") or l.startswith("#EXT-X-STREAM-INF") for l in lines):
        raise BuildError(f"{source}: this is an HLS stream manifest, not a station list. "
                         f"Put its URL in a CSV row instead.")
    stations, title = [], ""
    for n, l in enumerate(lines, start=1):
        if l.startswith("#EXTINF"):
            title = l.split(",", 1)[1].strip() if "," in l else ""
        elif l and not l.startswith("#"):
            stations.append(Station(name=title or l, url=l, source=f"{source}:{n}"))
            title = ""
    return stations


# WHAT: Read stations from a PLS playlist.
def parse_pls_text(text: str, source: str) -> list[Station]:
    cp = configparser.ConfigParser(interpolation=None, strict=False)
    cp.optionxform = str.lower
    try:
        cp.read_string(text)
    except configparser.Error as e:
        raise BuildError(f"{source}: unreadable PLS ({e})")
    sec = next((s for s in cp.sections() if s.lower() == "playlist"), None)
    if not sec:
        raise BuildError(f"{source}: PLS has no [playlist] section")
    items = cp[sec]
    out = []
    nums = sorted({int(m.group(1)) for k in items for m in [re.match(r"file(\d+)$", k)] if m})
    for n in nums:
        url = items.get(f"file{n}", "").strip()
        if url:
            out.append(Station(name=items.get(f"title{n}", "").strip() or url, url=url, source=f"{source}:File{n}"))
    return out


# WHAT: Read a file of Radio Browser IDs, one per line.
def parse_ids(path: Path) -> list[str]:
    ids = []
    for n, line in enumerate(path.read_text(encoding="utf-8-sig").splitlines(), start=1):
        line = line.split("#", 1)[0].strip()
        if not line:
            continue
        if not UUID_RE.match(line):
            raise BuildError(f"{path.name} line {n}: '{line}' is not a Radio Browser UUID")
        ids.append(line.lower())
    return ids


# WHAT: Read every input file, choosing the reader by the file's ending.
def load_inputs(paths: list[Path]) -> tuple[list[Station], list[str]]:
    stations, rb_ids = [], []
    for p in paths:
        ext = p.suffix.lower()
        if ext == ".csv":
            s, ids = parse_csv(p)
            stations += s
            rb_ids += ids
        elif ext in (".m3u", ".m3u8"):
            stations += parse_m3u_text(p.read_text(encoding="utf-8-sig", errors="replace"), p.name)
        elif ext == ".pls":
            stations += parse_pls_text(p.read_text(encoding="utf-8-sig", errors="replace"), p.name)
        elif ext in (".txt", ".ids"):
            rb_ids += parse_ids(p)
        else:
            raise BuildError(f"{p.name}: unsupported file type '{ext}' (use .csv, .m3u, .m3u8, .pls, .txt)")
    return stations, rb_ids


# --------------------------------------------------------------------------- network helpers

# WHAT: Fetch the start of an address, following redirects.
# HOW:  Returns what was read, the kind of content the server says it is, and every address
#       visited on the way. That last part is how the tool learns which sites a stream
#       really uses. More than 8 redirects is treated as an error.
def http_get(url: str, max_bytes: int, headers: dict | None = None) -> tuple[bytes, str, list[str]]:
    """GET with redirects; returns (body prefix, content-type, every URL in the redirect chain)."""
    chain = [url]

    class Track(urllib.request.HTTPRedirectHandler):
        def redirect_request(self, req, fp, code, msg, hdrs, newurl):
            chain.append(newurl)
            if len(chain) > 8:
                raise BuildError("too many redirects")
            return super().redirect_request(req, fp, code, msg, hdrs, newurl)

    opener = urllib.request.build_opener(Track)
    req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT, "Icy-MetaData": "0", **(headers or {})})
    with opener.open(req, timeout=TIMEOUT) as r:
        ctype = (r.headers.get("Content-Type") or "").split(";")[0].strip().lower()
        body = r.read(max_bytes)
    return body, ctype, chain


# WHAT: Look up stations in the Radio Browser directory by ID. An ID the directory does not
#       know stops the build, so a typing mistake is not silently dropped.
def fetch_radio_browser(ids: list[str]) -> list[Station]:
    if not ids:
        return []
    last = None
    payload = json.dumps({"uuids": ",".join(ids)}).encode()
    for base in RADIO_BROWSER_MIRRORS:
        try:
            req = urllib.request.Request(f"{base}/json/stations/byuuid", data=payload, method="POST",
                                         headers={"User-Agent": USER_AGENT, "Content-Type": "application/json"})
            with urllib.request.urlopen(req, timeout=TIMEOUT) as r:
                data = json.load(r)
            break
        except Exception as e:  # try the next mirror
            last = e
    else:
        raise BuildError(f"Radio Browser lookup failed on every mirror ({last})")
    by_id = {d["stationuuid"].lower(): d for d in data}
    missing = [i for i in ids if i not in by_id]
    if missing:
        raise BuildError("Radio Browser IDs not found: " + ", ".join(missing))
    out = []
    for i in ids:
        d = by_id[i]
        out.append(Station(
            name=d.get("name", "").strip() or i,
            url=(d.get("url_resolved") or d.get("url") or "").strip(),
            genre=", ".join([t for t in (d.get("tags") or "").split(",") if t][:3]),
            country=d.get("country", ""),
            language=d.get("language", ""),
            logo_url=d.get("favicon", ""),
            source=f"radio-browser:{i}",
        ))
    return out


# WHAT: The site name in an address, in small letters.
def host_of(url: str) -> str:
    return (urllib.parse.urlsplit(url).hostname or "").lower()


# WHAT: The main part of a site name, such as "example.com" from "a.b.example.com". A rough
#       rule that is good enough for streaming services.
def base_domain(host: str) -> str:
    """Rough registrable domain (good enough for stream CDNs; not a full public-suffix list)."""
    try:
        ipaddress.ip_address(host)
        return host
    except ValueError:
        pass
    parts = host.split(".")
    two_level = {"co", "com", "org", "net", "gov", "ac", "edu"}
    if len(parts) >= 3 and parts[-2] in two_level and len(parts[-1]) == 2:
        return ".".join(parts[-3:])
    return ".".join(parts[-2:])


# WHAT: Refuse an address that is not a web address or has no site name. An address on a
#       private network is allowed, with a note that it will only work on that network.
def validate_url(st: Station) -> None:
    u = urllib.parse.urlsplit(st.url)
    if u.scheme not in ("http", "https"):
        raise BuildError(f"{st.source}: '{st.url}' must start with http:// or https://")
    if not u.hostname:
        raise BuildError(f"{st.source}: '{st.url}' has no host")
    try:
        ip = ipaddress.ip_address(u.hostname)
        if ip.is_private or ip.is_loopback or ip.is_link_local:
            st.notes.append("points at a private/local IP address; it will only work on that network")
    except ValueError:
        pass


# WHAT: Test one station and work out which site names it needs.
# HOW:  1. Fetch the address. 2. If it is a playlist, open it and follow the stream inside
#       (up to three deep). 3. If it is "hls", note the sites its pieces come from. 4.
#       Refuse a web page. Warn on an unexpected kind of content. 5. If the station passes
#       listeners on to numbered servers under the same main name, allow that whole name
#       with a wildcard.
# NOTE: With the option that skips testing, only the address's own site name is recorded.
#       The compile check uses that.
def resolve_station(st: Station, probe: bool) -> Station:
    """Unwrap .pls/.m3u wrappers, detect HLS, record every host the player may touch."""
    st.resolved_url = st.url
    st.hosts.add(host_of(st.url))
    for h in st.extra_hosts:
        st.hosts.add(h)
    if not probe:
        if st.url.lower().split("?")[0].endswith(".m3u8"):
            st.kind = "hls"
            st.notes.append("HLS stream not probed; segment hosts unknown, add them via extra_hosts if playback fails")
        return st
    try:
        url = st.url
        for _ in range(3):  # a playlist may point at another playlist
            body, ctype, chain = http_get(url, PROBE_BYTES)
            for c in chain:
                st.hosts.add(host_of(c))
            text_head = body[:4096].decode("utf-8", errors="ignore")
            is_hls = "#EXT-X-" in text_head
            is_pls = ctype in ("audio/x-scpls", "audio/scpls") or text_head.lstrip().lower().startswith("[playlist]")
            is_m3u = (not is_hls) and (ctype in PLAYLIST_TYPES or text_head.lstrip().startswith("#EXTM3U")
                                       or url.lower().split("?")[0].endswith((".m3u", ".m3u8")))
            if is_hls:
                st.kind = "hls"
                st.resolved_url = chain[-1]
                for line in body.decode("utf-8", errors="ignore").splitlines():
                    line = line.strip()
                    if line and not line.startswith("#"):
                        st.hosts.add(host_of(urllib.parse.urljoin(chain[-1], line)))
                break
            if is_pls or is_m3u:
                inner = (parse_pls_text(body.decode("utf-8", errors="ignore"), st.source) if is_pls
                         else parse_m3u_text(body.decode("utf-8", errors="ignore"), st.source))
                if not inner:
                    raise BuildError("playlist wrapper contains no stream URL")
                url = urllib.parse.urljoin(chain[-1], inner[0].url)
                st.notes.append(f"unwrapped playlist to {url}")
                st.hosts.add(host_of(url))
                continue
            # Keep the pre-redirect URL: redirect targets (often rotating CDN hosts) are
            # followed at play time and checked against the allowed hosts then.
            st.resolved_url = url
            if ctype in ("text/html", "application/xhtml+xml"):
                raise BuildError("URL returns a web page, not an audio stream")
            if not (ctype.startswith(AUDIO_TYPES) or ctype == ""):
                st.status = "warn"
                st.notes.append(f"unexpected content type '{ctype}'")
            if len(chain) > 1:
                st.notes.append(f"redirects to {host_of(chain[-1])}; the player follows redirects only within the allowed hosts")
            break
        else:
            raise BuildError("too many nested playlists")
        # Stream CDNs often redirect to rotating sub-hosts (e.g. 12345.live.example.com).
        base = base_domain(host_of(st.url))
        for h in list(st.hosts):
            if h != host_of(st.url) and h.endswith("." + base):
                st.hosts.add("*." + base)
                st.notes.append(f"allowing *.{base} because the stream redirects to rotating sub-hosts")
                break
        if st.status != "warn":
            st.status = "ok"
    except BuildError as e:
        st.status, st.notes = "fail", st.notes + [str(e)]
    except (urllib.error.URLError, OSError, ValueError) as e:
        st.status = "fail"
        st.notes.append(f"could not connect: {getattr(e, 'reason', e)}")
    return st


# WHAT: Download a station's logo into the app's folder.
# HOW:  Only PNG, JPEG and WebP pictures up to 512 KB. Anything else is skipped with a note,
#       and the app shows initials.
def fetch_logo(st: Station, logo_dir: Path) -> None:
    if not st.logo_url:
        return
    try:
        body, ctype, _ = http_get(st.logo_url, MAX_LOGO_BYTES + 1)
        if len(body) > MAX_LOGO_BYTES:
            st.notes.append("logo larger than 512 KB, skipped")
            return
        ext = {"image/png": "png", "image/jpeg": "jpg", "image/jpg": "jpg", "image/webp": "webp"}.get(ctype)
        if not ext:
            magic = body[:12]
            ext = ("png" if magic.startswith(b"\x89PNG") else "jpg" if magic.startswith(b"\xff\xd8")
                   else "webp" if magic[8:12] == b"WEBP" else None)
        if not ext:
            st.notes.append(f"logo is not PNG/JPEG/WebP ({ctype or 'unknown'}), skipped")
            return
        name = f"{st.id}.{ext}"
        (logo_dir / name).write_bytes(body)
        st.logo_asset = f"logos/{name}"
    except Exception as e:
        st.notes.append(f"logo download failed ({getattr(e, 'reason', e)}), the app will show initials")


# --------------------------------------------------------------------------- outputs

# WHAT: A stable ID for a station: its name in simple form, plus eight characters of a
#       fingerprint of its address.
def station_id(st: Station) -> str:
    slug = re.sub(r"[^a-z0-9]+", "-", st.name.lower()).strip("-")[:32] or "station"
    return f"{slug}-{hashlib.sha256(st.url.encode()).hexdigest()[:8]}"


# WHAT: Write the file that tells Android which sites the app may contact WITHOUT
#       encryption.
# WHY:  Android refuses unencrypted connections unless a site is named. Some stations only
#       stream unencrypted. This names exactly those stations' sites and no others.
def write_network_config(res_dir: Path, stations: list[Station]) -> None:
    http_hosts = sorted({h for s in stations if s.status != "fail"
                         for h in s.hosts
                         if urllib.parse.urlsplit(s.resolved_url or s.url).scheme == "http"
                         or urllib.parse.urlsplit(s.url).scheme == "http"})
    lines = ['<?xml version="1.0" encoding="utf-8"?>',
             "<!-- GENERATED by generator/build_whitelist.py. Do not edit by hand. -->",
             "<network-security-config>",
             '    <base-config cleartextTrafficPermitted="false" />']
    if http_hosts:
        lines.append('    <domain-config cleartextTrafficPermitted="true">')
        for h in http_hosts:
            if h.startswith("*."):
                lines.append(f'        <domain includeSubdomains="true">{h[2:]}</domain>')
            else:
                lines.append(f'        <domain includeSubdomains="false">{h}</domain>')
        lines.append("    </domain-config>")
    lines.append("</network-security-config>")
    out = res_dir / "xml"
    out.mkdir(parents=True, exist_ok=True)
    (out / "network_security_config.xml").write_text("\n".join(lines) + "\n", encoding="utf-8")


# WHAT: Write the build report: every station kept, with its notes, every station rejected,
#       with the reason, and the full list of allowed site names.
def write_report(path: Path, stations: list[Station], dropped: list[Station], meta: dict) -> None:
    ok = sum(s.status == "ok" for s in stations)
    warn = sum(s.status == "warn" for s in stations)
    unchecked = sum(s.status == "unchecked" for s in stations)
    lines = [f"# Whitelist build report",
             "",
             f"- Built: {meta['generated_at']}",
             f"- Stations in APK: **{len(stations)}** ({ok} verified, {warn} with warnings, {unchecked} not probed)",
             f"- Stations rejected: **{len(dropped)}**",
             f"- Allowed network hosts: {len(meta['allowed_hosts'])}",
             f"- Whitelist SHA-256: `{meta['sha256']}`",
             ""]
    if dropped:
        lines += ["## Rejected (not in the APK)", "", "| Station | Source | Reason |", "|---|---|---|"]
        lines += [f"| {s.name} | {s.source} | {'; '.join(s.notes)} |" for s in dropped]
        lines.append("")
    lines += ["## Included", "", "| Station | Status | Hosts | Notes |", "|---|---|---|---|"]
    lines += [f"| {s.name} | {s.status} | {', '.join(sorted(s.hosts))} | {'; '.join(s.notes)} |" for s in stations]
    path.write_text("\n".join(lines) + "\n", encoding="utf-8")


# WHAT: The whole job, in order.
# HOW:  Read the inputs. Look up directory IDs. Drop repeats. Test every station (16 at a
#       time). Leave out failures. Download logos. Write the station list, the network file
#       and the report. Print a summary and a fingerprint of the list. If every station
#       fails, the build stops.
def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("inputs", nargs="+", type=Path, help="whitelist files (.csv .m3u .m3u8 .pls .txt)")
    ap.add_argument("--assets", type=Path, required=True, help="app/src/main/assets")
    ap.add_argument("--res", type=Path, required=True, help="app/src/main/res")
    ap.add_argument("--report", type=Path, default=Path("whitelist-report.md"))
    ap.add_argument("--no-probe", action="store_true", help="skip contacting stream servers (offline build)")
    ap.add_argument("--no-logos", action="store_true", help="skip downloading logos")
    ap.add_argument("--keep-failed", action="store_true",
                    help="keep stations that failed the probe (default: drop them)")
    ap.add_argument("--max-stations", type=int, default=2000)
    args = ap.parse_args(argv)

    try:
        for p in args.inputs:
            if not p.is_file():
                raise BuildError(f"input not found: {p}")
        stations, rb_ids = load_inputs(args.inputs)
        stations += fetch_radio_browser(list(dict.fromkeys(rb_ids)))
        if not stations:
            raise BuildError("the whitelist is empty")

        seen, unique = set(), []
        for st in stations:
            validate_url(st)
            key = st.url.strip().rstrip("/").lower()
            if key in seen:
                continue
            seen.add(key)
            st.id = station_id(st)
            unique.append(st)
        if len(unique) > args.max_stations:
            raise BuildError(f"{len(unique)} stations exceeds the limit of {args.max_stations}")

        with cf.ThreadPoolExecutor(max_workers=16) as pool:
            unique = list(pool.map(lambda s: resolve_station(s, not args.no_probe), unique))

        kept = [s for s in unique if s.status != "fail" or args.keep_failed]
        dropped = [s for s in unique if s not in kept]
        if not kept:
            write_report(args.report, [], dropped, {
                "generated_at": dt.datetime.now(dt.timezone.utc).replace(microsecond=0).isoformat(),
                "allowed_hosts": [], "sha256": "n/a"})
            raise BuildError("every station failed verification; see the report")

        logo_dir = args.assets / "logos"
        if logo_dir.exists():
            for f in logo_dir.iterdir():
                f.unlink()
        logo_dir.mkdir(parents=True, exist_ok=True)
        if not args.no_logos:
            with cf.ThreadPoolExecutor(max_workers=8) as pool:
                list(pool.map(lambda s: fetch_logo(s, logo_dir), kept))

        kept.sort(key=lambda s: s.name.lower())
        allowed = sorted({h for s in kept for h in s.hosts if h})
        doc = {
            "schema": 1,
            "generated_at": dt.datetime.now(dt.timezone.utc).replace(microsecond=0).isoformat(),
            "allowed_hosts": allowed,
            "stations": [{
                "id": s.id, "name": s.name, "url": s.resolved_url or s.url, "kind": s.kind,
                "genre": s.genre, "country": s.country, "language": s.language,
                "logo": s.logo_asset or None,
            } for s in kept],
        }
        body = json.dumps(doc, indent=2, ensure_ascii=False)
        doc_sha = hashlib.sha256(body.encode()).hexdigest()
        args.assets.mkdir(parents=True, exist_ok=True)
        (args.assets / "whitelist.json").write_text(body + "\n", encoding="utf-8")
        write_network_config(args.res, kept)
        write_report(args.report, kept, dropped, {**doc, "sha256": doc_sha})

        print(f"whitelist: {len(kept)} stations, {len(dropped)} rejected, {len(allowed)} allowed hosts")
        print(f"sha256: {doc_sha}")
        return 0
    except BuildError as e:
        print(f"ERROR: {e}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    sys.exit(main())
