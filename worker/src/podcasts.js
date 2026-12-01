// ============================================================================
// FILE: worker/src/podcasts.js
// Copyright (c) 2026 Washtenaw County Sheriff's Office. See the file LICENSE.
// SPDX-License-Identifier: BSD-3-Clause
// STATUS: In use. Directory search needs Podcast Index keys.
//
// WHAT IS THIS FILE?
//   The server side of the podcast list editor. It keeps the saved podcast
//   list, searches the Podcast Index (an open podcast directory), and
//   reads a feed so a show can be checked before it is added.
//
// WHAT IT KEEPS, AND WHERE
//   In the storage bucket (env.JOBS):
//   podcasts/current.json          the saved list. THE RELAY READS THIS FILE.
//   podcasts/versions/<n>.json     every version ever saved
//   podcasts/log.json              the change history, newest first
//
// WHY DOES IT MATTER?
//   The saved list does two jobs. Podcast apps are built from it. And the
//   relay (relay.js) serves only the shows on it. Removing a show here and
//   saving takes it off every tablet within about half a minute, with no
//   new app needed.
//
// WHAT HAPPENS IF IT IS REMOVED OR BROKEN?
//   The podcast page could not load, save or build. The relay keeps
//   serving the last saved list.
//
// WORKS WITH:
//   index.js              confirms the visitor is signed in before anything here runs.
//   feed.js               reads podcast feeds.
//   podcasts.client.js    the browser script that calls these addresses.
//   relay.js              reads the saved list.
//
// NEVER CHANGE WITHOUT REVIEW:
//   validateShow, the version check in saveList, and VIDEO_CAPS.
// ============================================================================
import { buildOptions, startJob, httpError, json } from "./index.js";
import { hashId, parseFeed, fetchFeedText } from "./feed.js";

// WHAT: Limits: 300 shows on the list and 300 entries of history.
const MAX_SHOWS = 300;
const MAX_LOG = 300;

// WHAT: Match a request to one of this file's five addresses, or return nothing so index.js
//       can keep looking.
export async function routePodcasts(request, env, url, user) {
  const p = url.pathname;
  const m = request.method;
  if (m === "GET" && p === "/api/podcasts") return getList(env);
  if (m === "PUT" && p === "/api/podcasts") return saveList(request, env, user);
  if (m === "GET" && p === "/api/podcasts/search") return search(url, env);
  if (m === "GET" && p === "/api/podcasts/preview") return preview(url);
  if (m === "POST" && p === "/api/jobs/from-podcasts") return buildFromList(request, env, user);
  return null;
}

// WHAT: Load the saved list. An empty list at version 0 if nothing has been saved yet.
async function readList(env) {
  const obj = await env.JOBS.get("podcasts/current.json");
  return obj ? obj.json() : { version: 0, updatedAt: null, updatedBy: null, shows: [] };
}

// WHAT: Load the change history.
async function readLog(env) {
  const obj = await env.JOBS.get("podcasts/log.json");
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

// WHAT: Check one show before it is saved, and work out its ID.
// HOW:  It must have a name and a web address for its feed. The ID is a 16-character
//       fingerprint of the feed address. The generator and the app work it out the same
//       way, so all three agree on which show is which.
async function validateShow(raw) {
  const name = clean(raw.name, 120);
  if (!name) throw httpError(400, "Every show needs a name.");
  const feed_url = httpUrl(raw.feed_url, "feed link", name);
  if (!feed_url) throw httpError(400, `${name}: feed link is missing.`);
  return {
    id: await hashId(feed_url),
    name,
    feed_url,
    author: clean(raw.author, 120),
    genre: clean(raw.genre, 120),
    language: clean(raw.language, 60),
    image_url: httpUrl(raw.image_url, "cover link", name),
    thumb_url: httpUrl(raw.thumb_url, "thumbnail link", name),
  };
}

// WHAT: Whether two versions of a show differ in anything a person can edit.
const sameFields = (a, b) => ["name", "author", "genre", "language", "image_url"].every((f) => (a[f] || "") === (b[f] || ""));

// WHAT: Save a new version of the list.
// HOW:  1. Refuse if someone else saved since this person opened the page. 2. Check every
//       show and refuse duplicates. 3. Work out what was added, removed and edited. If
//       nothing changed, save nothing. 4. Save under the next version number, keep a copy
//       of that version for good, and add an entry to the history with the person's email.
async function saveList(request, env, user) {
  const body = await request.json().catch(() => null);
  if (!body || !Array.isArray(body.shows)) throw httpError(400, "Expected a podcast list.");
  if (body.shows.length > MAX_SHOWS) throw httpError(400, `At most ${MAX_SHOWS} shows.`);
  const current = await readList(env);
  if (body.baseVersion !== current.version) {
    throw httpError(409, `Someone saved the podcast list (version ${current.version}) since you opened it. Reload the page to get their changes.`);
  }
  const shows = [];
  for (const raw of body.shows) shows.push(await validateShow(raw));
  const seen = new Set();
  for (const s of shows) {
    if (seen.has(s.id)) throw httpError(400, `${s.name} is on the list twice (same feed link).`);
    seen.add(s.id);
  }
  const before = new Map(current.shows.map((s) => [s.id, s]));
  const after = new Map(shows.map((s) => [s.id, s]));
  const added = shows.filter((s) => !before.has(s.id)).map((s) => s.name);
  const removed = current.shows.filter((s) => !after.has(s.id)).map((s) => s.name);
  const edited = shows.filter((s) => before.has(s.id) && !sameFields(before.get(s.id), s)).map((s) => s.name);
  if (!added.length && !removed.length && !edited.length) return json({ ...current, unchanged: true });

  const next = { version: current.version + 1, updatedAt: new Date().toISOString(), updatedBy: user.email, shows };
  await env.JOBS.put("podcasts/current.json", JSON.stringify(next), { httpMetadata: { contentType: "application/json" } });
  await env.JOBS.put(`podcasts/versions/${String(next.version).padStart(6, "0")}.json`, JSON.stringify(next));
  const log = await readLog(env);
  log.unshift({ version: next.version, at: next.updatedAt, by: user.email, added, removed, edited });
  await env.JOBS.put("podcasts/log.json", JSON.stringify(log.slice(0, MAX_LOG)), { httpMetadata: { contentType: "application/json" } });
  return json({ ...next, log: log.slice(0, 30) });
}

// WHAT: Write one value safely into a CSV line.
function csvCell(v) {
  const s = String(v ?? "");
  return /[",\r\n]/.test(s) ? `"${s.replace(/"/g, '""')}"` : s;
}

// WHAT: The video sizes a build may be given, in lines of picture height. 0 means audio
//       only.
// HOW:  The app sends its limit to the relay with every request. The relay sends the
//       tallest version at or under it. If the show offers nothing that small, it sends the
//       smallest it has.
const VIDEO_CAPS = [0, 360, 480, 720, 1080];

// WHAT: Start a podcast build from the saved list.
// HOW:  Check the settings, including the video size. Write the saved list out as a CSV
//       file and hand it to startJob in index.js. The build's record notes the list version
//       and the video size.
async function buildFromList(request, env, user) {
  const body = await request.json().catch(() => ({}));
  const list = await readList(env);
  if (!list.shows.length) throw httpError(400, "The podcast list is empty.");
  if (body.listVersion !== undefined && body.listVersion !== list.version) {
    throw httpError(409, "The saved podcast list changed since this page loaded. Reload, then build.");
  }
  const opts = buildOptions({ ...env, DEFAULT_APP_NAME: env.DEFAULT_PODCAST_APP_NAME || "Podcasts" }, { ...body, showNowPlaying: true });
  const videoMaxHeight = Number(body.videoMaxHeight || 0);
  if (!VIDEO_CAPS.includes(videoMaxHeight)) throw httpError(400, "Pick a video setting from the list.");
  opts.videoMaxHeight = videoMaxHeight;
  const cols = ["id", "feed_url", "name", "author", "genre", "language", "image_url"];
  const csv = [cols.join(","), ...list.shows.map((s) => cols.map((c) => csvCell(s[c])).join(","))].join("\r\n") + "\r\n";
  return startJob(env, user, opts, [{ name: "podcasts.csv", body: csv }], { kind: "podcast", listVersion: list.version });
}

// ------------------------------------------------------------------ directory search (Podcast Index)
//
// The Podcast Index is an open directory, free "for any use". It needs a free API key and
// secret (api.podcastindex.org), stored as Worker secrets PODCASTINDEX_KEY / PODCASTINDEX_SECRET.

// WHAT: Work out a SHA-1 fingerprint of some text, written as letters and digits. The
//       Podcast Index requires one with every request.
async function sha1Hex(s) {
  const buf = await crypto.subtle.digest("SHA-1", new TextEncoder().encode(s));
  return [...new Uint8Array(buf)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

// WHAT: Search the Podcast Index for the page's "find a show" box.
// HOW:  The directory requires a free key and secret, kept in Cloudflare's secret store.
//       Each request is signed with a fingerprint of the key, the secret and the current
//       time. When the keys are not set, a message says so, and shows can still be added by
//       feed address. Results come back busiest first.
async function search(url, env) {
  const q = clean(url.searchParams.get("q"), 80);
  if (q.length < 2) throw httpError(400, "Type at least two letters.");
  const key = String(env.PODCASTINDEX_KEY || "").trim();
  const secret = String(env.PODCASTINDEX_SECRET || "").trim();
  if (!key || !secret) {
    throw httpError(503, "Directory search isn't set up yet (Podcast Index keys missing). You can still add a show by its RSS feed link.");
  }
  const now = String(Math.floor(Date.now() / 1000));
  const api = `https://api.podcastindex.org/api/1.0/search/byterm?q=${encodeURIComponent(q)}&max=40&clean`;
  const res = await fetch(api, {
    headers: {
      "user-agent": "radiogen-podcast-builder/1.0",
      "x-auth-key": key,
      "x-auth-date": now,
      authorization: await sha1Hex(key + secret + now),
    },
    signal: AbortSignal.timeout(10000),
  }).catch(() => null);
  if (!res) throw httpError(502, "The Podcast Index isn't answering right now. Try again in a minute, or add the show by its feed link.");
  if (res.status === 401 || res.status === 403) throw httpError(502, "The Podcast Index refused the API key. Check the PODCASTINDEX_KEY and PODCASTINDEX_SECRET settings.");
  if (!res.ok) throw httpError(502, `The Podcast Index answered with an error (${res.status}). Try again, or add the show by its feed link.`);
  const data = await res.json();
  const results = (data.feeds || [])
    .filter((f) => f.url && !f.dead)
    .map((f) => ({
      name: f.title || "",
      author: f.author || f.ownerName || "",
      feed_url: f.url,
      genre: Object.values(f.categories || {}).slice(0, 2).join(", "),
      thumb_url: f.artwork || f.image || "",
      image_url: f.artwork || f.image || "",
      episodes: f.episodeCount || 0,
      explicit: Boolean(f.explicit),
      updated: f.newestItemPubdate ? new Date(f.newestItemPubdate * 1000).toISOString() : null,
    }))
    // Busiest first: shows with more episodes, then the most recently updated.
    .sort((a, b) => (b.episodes - a.episodes) || String(b.updated).localeCompare(String(a.updated)))
    .slice(0, 40);
  return json(results);
}

// WHAT: Read a feed and report what is in it, so a show can be checked before it is added.
// HOW:  Returns the show's details, how many episodes it has, how many have video and in
//       which sizes, and its newest five episodes. The import tool also uses this to test
//       every address in an uploaded file.
async function preview(url) {
  const raw = url.searchParams.get("url") || "";
  let u;
  try { u = new URL(raw); } catch { throw httpError(400, "That isn't a link."); }
  if (u.protocol !== "http:" && u.protocol !== "https:") throw httpError(400, "The feed link must start with http:// or https://.");
  let feed;
  try {
    feed = parseFeed(await fetchFeedText(u.toString(), 12000));
  } catch (err) {
    throw httpError(422, err.message || "Couldn't read that feed.");
  }
  if (!feed.items.length) throw httpError(422, "That feed has no playable episodes.");
  const newest = feed.items[0]?.published;
  return json({
    name: feed.title,
    author: feed.author,
    description: feed.description,
    image_url: feed.image,
    language: feed.language,
    genre: feed.categories.slice(0, 2).join(", "),
    explicit: feed.explicit,
    episodeCount: feed.items.length,
    newest,
    videoCount: feed.items.filter((e) => e.media.some((m) => m.video)).length,
    videoHeights: [...new Set(feed.items.flatMap((e) => e.media.filter((m) => m.video && m.height).map((m) => m.height)))].sort((a, b) => b - a),
    episodes: feed.items.slice(0, 5).map((e) => ({ title: e.title, published: e.published, duration: e.duration, audio_url: e.audioUrl })),
  });
}
