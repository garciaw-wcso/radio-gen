// ============================================================================
// FILE: worker/src/stations.js
// Copyright (c) 2026 Washtenaw County Sheriff's Office. See the file LICENSE.
// SPDX-License-Identifier: BSD-3-Clause
// STATUS: In use.
//
// WHAT IS THIS FILE?
//   The server side of the station list editor. It keeps the saved station
//   list, searches the public Radio Browser directory, and fetches station
//   logos and sound previews on the visitor's behalf.
//
// WHAT IT KEEPS, AND WHERE
//   In the storage bucket (env.JOBS):
//   list/current.json          the saved list: version number, who saved it and when, and the stations
//   list/versions/<n>.json     every version ever saved, so a build can be traced to its exact list
//   list/log.json              the change history, newest first: who added, removed or edited what
//
// WHY DOES IT MATTER?
//   The saved list is what radio apps are built from. Saving is the moment
//   a station becomes approved, so every save is checked, numbered, and
//   logged with the signed-in person's email.
//
// WHAT HAPPENS IF IT IS REMOVED OR BROKEN?
//   The station page could not load, save or build. Apps already built are
//   not affected.
//
// WORKS WITH:
//   index.js          confirms the visitor is signed in before anything here runs.
//   page.client.js    the browser script that calls these addresses.
//
// NEVER CHANGE WITHOUT REVIEW:
//   - validateStation and the version check in saveList.
//   - LOCKED_HEADERS, and the kinds of content "logo" and "preview"
//     agree to pass along. Those two functions fetch addresses a visitor
//     supplies, so what they hand back to the browser is kept strictly
//     to pictures and sound.
// ============================================================================
import { buildOptions, startJob, httpError, json } from "./index.js";

// WHAT: Limits: 2,000 stations on the list, 300 entries of history, and 3 MB for a logo.
const MAX_STATIONS = 2000;
const MAX_LOG = 300;
const MAX_LOGO_BYTES = 3 * 1024 * 1024; // podcast covers are often 1-3 MB
// WHAT: The shape of a Radio Browser station ID.
const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
// WHAT: The shape of a site name, optionally starting with "*." to mean "and everything
//       under it".
const HOST_RE = /^(\*\.)?[a-z0-9.-]{1,253}$/i;
// WHAT: The Radio Browser directory's servers. They are tried in order until one answers.
const RB_MIRRORS = [
  "https://de1.api.radio-browser.info",
  "https://de2.api.radio-browser.info",
  "https://fi1.api.radio-browser.info",
  "https://all.api.radio-browser.info",
];
// WHAT: The name this site gives when it contacts other servers.
const UA = "radiogen-builder/1.0";

// WHAT: Match a request to one of this file's seven addresses, or return nothing so
//       index.js can keep looking.
export async function routeStations(request, env, url, user) {
  const p = url.pathname;
  const m = request.method;
  if (m === "GET" && p === "/api/list") return getList(env);
  if (m === "PUT" && p === "/api/list") return saveList(request, env, user);
  if (m === "POST" && p === "/api/jobs/from-list") return buildFromList(request, env, user);
  if (m === "GET" && p === "/api/search") return search(env, url);
  if (m === "GET" && p === "/api/lookup") return lookup(env, url);
  if (m === "GET" && p === "/api/logo") return logo(url);
  if (m === "GET" && p === "/api/preview") return preview(url);
  return null;
}

// ------------------------------------------------------------------ the list

// WHAT: Load the saved list. An empty list at version 0 if nothing has been saved yet.
async function readList(env) {
  const obj = await env.JOBS.get("list/current.json");
  return obj ? obj.json() : { version: 0, updatedAt: null, updatedBy: null, stations: [] };
}

// WHAT: Load the change history.
async function readLog(env) {
  const obj = await env.JOBS.get("list/log.json");
  return obj ? obj.json() : [];
}

// WHAT: Send the saved list and the 30 most recent history entries to the page.
async function getList(env) {
  const [list, log] = await Promise.all([readList(env), readLog(env)]);
  return json({ ...list, log: log.slice(0, 30) });
}

// WHAT: Tidy a typed value: make it text, trim the ends, cut it to a maximum length.
function clean(v, max) {
  return String(v ?? "").replace(/[\u0000-\u001f\u007f]/g, " ").trim().slice(0, max);
}

// WHAT: Accept a link only if it is a web address (http or https). Empty is allowed.
function httpUrl(v, field, name) {
  const s = clean(v, 2000);
  if (!s) return "";
  let u;
  try { u = new URL(s); } catch { throw httpError(400, `${name}: ${field} is not a valid link.`); }
  if (u.protocol !== "http:" && u.protocol !== "https:") throw httpError(400, `${name}: ${field} must start with http:// or https://.`);
  return u.toString();
}

// WHAT: Check one station before it is saved.
// HOW:  It must have a name and a web address for its stream. Extra site names, if any,
//       must look like site names. Every field is trimmed and cut to a sensible length.
function validateStation(raw) {
  const name = clean(raw.name, 120);
  if (!name) throw httpError(400, "Every station needs a name.");
  const stream_url = httpUrl(raw.stream_url, "stream link", name);
  if (!stream_url) throw httpError(400, `${name}: stream link is missing.`);
  const rb = clean(raw.radiobrowser_id, 36);
  const extra = clean(raw.extra_hosts, 300).split(/[\s,;]+/).filter(Boolean);
  for (const h of extra) if (!HOST_RE.test(h)) throw httpError(400, `${name}: "${h}" is not a server name.`);
  return {
    name,
    stream_url,
    genre: clean(raw.genre, 120),
    country: clean(raw.country, 60),
    language: clean(raw.language, 60),
    logo_url: httpUrl(raw.logo_url, "logo link", name),
    radiobrowser_id: UUID_RE.test(rb) ? rb.toLowerCase() : "",
    extra_hosts: extra.join(" "),
  };
}

// WHAT: What makes two entries "the same station": the stream address, ignoring capital
//       letters and a trailing slash.
const key = (s) => s.stream_url.replace(/\/+$/, "").toLowerCase();
// WHAT: Whether two versions of a station differ in anything a person can edit.
const sameFields = (a, b) => ["name", "genre", "country", "language", "logo_url", "extra_hosts"].every((f) => a[f] === b[f]);

// WHAT: Save a new version of the list.
// HOW:  1. Refuse if someone else saved since this person opened the page, so nobody's
//       changes are silently overwritten. 2. Check every station and refuse duplicates. 3.
//       Work out what was added, removed and edited. If nothing changed, save nothing. 4.
//       Save the list under the next version number, keep a copy of that version for good,
//       and add an entry to the history with the person's email.
async function saveList(request, env, user) {
  const body = await request.json().catch(() => null);
  if (!body || !Array.isArray(body.stations)) throw httpError(400, "Expected a station list.");
  if (body.stations.length > MAX_STATIONS) throw httpError(400, `At most ${MAX_STATIONS} stations.`);

  const current = await readList(env);
  if (body.baseVersion !== current.version) {
    throw httpError(409, `Someone saved the list (version ${current.version}) since you opened it. Reload the page to get their changes.`);
  }

  const stations = body.stations.map(validateStation);
  const seen = new Set();
  for (const s of stations) {
    if (seen.has(key(s))) throw httpError(400, `${s.name} is on the list twice (same stream link).`);
    seen.add(key(s));
  }

  const before = new Map(current.stations.map((s) => [key(s), s]));
  const after = new Map(stations.map((s) => [key(s), s]));
  const added = stations.filter((s) => !before.has(key(s))).map((s) => s.name);
  const removed = current.stations.filter((s) => !after.has(key(s))).map((s) => s.name);
  const edited = stations.filter((s) => before.has(key(s)) && !sameFields(before.get(key(s)), s)).map((s) => s.name);
  if (!added.length && !removed.length && !edited.length) return json({ ...current, unchanged: true });

  const next = {
    version: current.version + 1,
    updatedAt: new Date().toISOString(),
    updatedBy: user.email,
    stations,
  };
  await env.JOBS.put("list/current.json", JSON.stringify(next), { httpMetadata: { contentType: "application/json" } });
  // Keep the version this replaced, so any build can be traced to the exact list it used.
  await env.JOBS.put(`list/versions/${String(next.version).padStart(6, "0")}.json`, JSON.stringify(next));
  const log = await readLog(env);
  log.unshift({ version: next.version, at: next.updatedAt, by: user.email, added, removed, edited });
  await env.JOBS.put("list/log.json", JSON.stringify(log.slice(0, MAX_LOG)), { httpMetadata: { contentType: "application/json" } });
  return json({ ...next, log: log.slice(0, 30) });
}

// WHAT: Write one value safely into a CSV line, in quotes when it contains a comma, a quote
//       or a line break.
function csvCell(v) {
  const s = String(v ?? "");
  return /[",\r\n]/.test(s) ? `"${s.replace(/"/g, '""')}"` : s;
}

// WHAT: Start a radio build from the saved list.
// HOW:  The saved list is written out as a CSV file and handed to startJob in index.js, the
//       same path an uploaded file takes. The build's record notes which list version it
//       used.
async function buildFromList(request, env, user) {
  const body = await request.json().catch(() => ({}));
  const list = await readList(env);
  if (!list.stations.length) throw httpError(400, "The station list is empty.");
  if (body.listVersion !== undefined && body.listVersion !== list.version) {
    throw httpError(409, "The saved list changed since this page loaded. Reload, then build.");
  }
  const opts = buildOptions(env, body);
  const cols = ["name", "stream_url", "genre", "country", "language", "logo_url", "radiobrowser_id", "extra_hosts"];
  const csv = [cols.join(","), ...list.stations.map((s) => cols.map((c) => csvCell(s[c])).join(","))].join("\r\n") + "\r\n";
  return startJob(env, user, opts, [{ name: "stations.csv", body: csv }], { listVersion: list.version });
}

// ------------------------------------------------------------------ Radio Browser

// WHAT: Ask the Radio Browser directory a question, trying each of its servers in turn and
//       giving each 8 seconds.
async function rb(env, path, init = {}) {
  const bases = env.RADIO_BROWSER_BASE ? [env.RADIO_BROWSER_BASE] : RB_MIRRORS;
  let last;
  for (const base of bases) {
    try {
      const res = await fetch(base + path, {
        ...init,
        headers: { "user-agent": UA, "content-type": "application/json", ...(init.headers || {}) },
        signal: AbortSignal.timeout(8000),
      });
      if (res.ok) return await res.json();
      last = new Error(`status ${res.status}`);
    } catch (err) {
      last = err;
    }
  }
  throw httpError(502, `The Radio Browser directory isn't answering right now (${last?.message || "no response"}). Try again in a minute.`);
}

// WHAT: Turn a Radio Browser entry into our own station fields.
function fromRb(d) {
  const stream = (d.url_resolved || d.url || "").trim();
  return {
    radiobrowser_id: d.stationuuid,
    name: (d.name || "").trim(),
    stream_url: stream,
    genre: (d.tags || "").split(",").map((t) => t.trim()).filter(Boolean).slice(0, 3).join(", "),
    country: d.country || "",
    language: (d.language || "").split(",")[0].trim(),
    logo_url: d.favicon || "",
    codec: d.codec || "",
    bitrate: d.bitrate || 0,
    hls: Boolean(d.hls),
    secure: stream.startsWith("https://"),
    working: d.lastcheckok === 1,
  };
}

// WHAT: Search the directory for the page's "find a station" box.
// HOW:  Looks for the typed words in station names and in genre tags, most-listened first,
//       leaves out stations the directory marks as broken, and returns up to 50 without
//       repeats.
async function search(env, url) {
  const q = clean(url.searchParams.get("q"), 80);
  if (q.length < 2) throw httpError(400, "Type at least two letters.");
  const common = "&hidebroken=true&order=clickcount&reverse=true&limit=40";
  const enc = encodeURIComponent(q);
  const [byName, byTag] = await Promise.all([
    rb(env, `/json/stations/search?name=${enc}${common}`),
    rb(env, `/json/stations/search?tag=${enc}${common}`).catch(() => []),
  ]);
  const seen = new Set();
  const results = [];
  for (const d of [...byName, ...byTag]) {
    if (!d.stationuuid || seen.has(d.stationuuid)) continue;
    seen.add(d.stationuuid);
    const s = fromRb(d);
    if (s.stream_url && s.name) results.push(s);
    if (results.length >= 50) break;
  }
  return json(results);
}

// WHAT: Fetch up to 200 directory entries by their IDs, and report any IDs the directory
//       does not know.
async function lookup(env, url) {
  const ids = clean(url.searchParams.get("ids"), 37 * 200).split(",").map((s) => s.trim().toLowerCase()).filter(Boolean);
  if (!ids.length || ids.length > 200 || !ids.every((i) => UUID_RE.test(i))) throw httpError(400, "Give 1 to 200 Radio Browser station IDs.");
  const data = await rb(env, "/json/stations/byuuid", { method: "POST", body: JSON.stringify({ uuids: ids.join(",") }) });
  const found = data.map(fromRb);
  const missing = ids.filter((i) => !found.some((f) => f.radiobrowser_id === i));
  return json({ found, missing });
}

// ------------------------------------------------------------------ proxies

// WHAT: Read the address a visitor asked us to fetch, and refuse anything that is not a web
//       address.
function targetUrl(url) {
  const raw = url.searchParams.get("url") || "";
  let u;
  try { u = new URL(raw); } catch { throw httpError(400, "Bad link."); }
  if (u.protocol !== "http:" && u.protocol !== "https:") throw httpError(400, "Bad link.");
  return u;
}

// WHAT: Instructions sent with anything fetched for a visitor. They tell the browser to
//       treat it strictly as the picture or sound it claims to be, and never to run it as a
//       page or script.
const LOCKED_HEADERS = {
  "x-content-type-options": "nosniff",
  "content-security-policy": "default-src 'none'; sandbox",
  "referrer-policy": "no-referrer",
};

// WHAT: Fetch a station's logo and pass it to the page.
// WHY:  The visitor's browser then never contacts the station's own site.
// HOW:  Only PNG, JPEG, GIF and WebP pictures up to 3 MB are passed along.
async function logo(url) {
  const target = targetUrl(url);
  const res = await fetch(target, {
    headers: { "user-agent": UA },
    signal: AbortSignal.timeout(8000),
    cf: { cacheTtl: 86400, cacheEverything: true },
  }).catch(() => null);
  if (!res || !res.ok) return new Response(null, { status: 404 });
  const type = (res.headers.get("content-type") || "").split(";")[0].trim().toLowerCase();
  if (!["image/png", "image/jpeg", "image/jpg", "image/gif", "image/webp"].includes(type)) return new Response(null, { status: 415 });
  const buf = await res.arrayBuffer();
  if (buf.byteLength > MAX_LOGO_BYTES) return new Response(null, { status: 413 });
  return new Response(buf, { headers: { "content-type": type, "cache-control": "private, max-age=86400", ...LOCKED_HEADERS } });
}

// WHAT: Find the first stream address inside a playlist file (.pls or .m3u).
function firstUrlInPlaylist(text, base) {
  for (const line of text.split(/\r?\n/)) {
    const l = line.trim();
    const pls = l.match(/^file\d+=(.+)$/i);
    const cand = pls ? pls[1].trim() : (!l.startsWith("#") && !l.startsWith("[") && l ? l : null);
    if (cand) {
      try { return new URL(cand, base); } catch { /* keep looking */ }
    }
  }
  return null;
}

// WHAT: Let a visitor listen to a station before adding it.
// WHY:  A browser on a secure page cannot play an unencrypted stream directly, and cannot
//       open playlist files. This fetches the sound and passes it through.
// HOW:  Follows at most one playlist to the stream inside it. Passes along sound only.
// NOTE: Cloudflare connects only to standard web ports, so a stream on an unusual port
//       cannot be previewed here. The build's own station check still tests it.
async function preview(url) {
  let target = targetUrl(url);
  for (let hop = 0; hop < 2; hop++) {
    const res = await fetch(target, {
      headers: { "user-agent": UA, "icy-metadata": "0" },
      signal: AbortSignal.timeout(10000),
    }).catch((err) => ({ ok: false, err }));
    if (!res.ok) {
      return json({ error: "This station couldn't be reached for a preview from here. The build's station check will still test it." }, 502);
    }
    const type = (res.headers.get("content-type") || "").split(";")[0].trim().toLowerCase();
    const isPlaylist = /mpegurl|scpls|x-pls|pls\+xml/.test(type) || /\.(pls|m3u8?)$/i.test(target.pathname);
    if (isPlaylist) {
      const text = (await res.text()).slice(0, 65536);
      if (text.includes("#EXT-X-")) return json({ error: "This is an HLS stream; preview isn't supported here, but the app plays it." }, 415);
      const next = firstUrlInPlaylist(text, target);
      if (!next) return json({ error: "That playlist doesn't contain a stream link." }, 422);
      target = next;
      continue;
    }
    if (!(type.startsWith("audio/") || type === "application/ogg" || type === "application/octet-stream" || type === "video/mp2t" || type === "")) {
      return json({ error: "That link isn't an audio stream." }, 415);
    }
    return new Response(res.body, {
      headers: { "content-type": type || "audio/mpeg", "cache-control": "no-store", ...LOCKED_HEADERS },
    });
  }
  return json({ error: "Too many nested playlists." }, 422);
}
