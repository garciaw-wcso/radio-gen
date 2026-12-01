// ============================================================================
// FILE: worker/src/relay.js
// Copyright (c) 2026 Washtenaw County Sheriff's Office. See the file LICENSE.
// SPDX-License-Identifier: BSD-3-Clause
// STATUS: Published. Video versions and the size limit are written and were
//         tested with sample feeds, but have NOT YET BEEN RUN WITH A TABLET.
//
// WHAT IS THIS FILE?
//   The podcast relay: the one server the podcast app on the tablets talks
//   to. It is its own Worker, separate from the builder website. It hands
//   the app each approved show's episode list, and fetches episode audio
//   or video from the publisher on the app's behalf.
//
// WHY DOES IT EXIST?
//   1. Control. It serves only shows on the saved podcast list, and
//      only when the request carries the app's key. It has no search
//      and will not fetch an address a caller supplies. Taking a show
//      off the saved list stops it on every tablet within about half a
//      minute.
//   2. Privacy. Publishers and tracking services see this relay. They
//      never see a tablet. Requests from the app carry no device,
//      person or listening-position information, and this code writes
//      no record of who asked for what.
//
// THE ADDRESSES IT ANSWERS
//   /v1/health                                   "I am running". Needs no key.
//   /v1/shows/<show>/episodes                    a show's episodes, with no file addresses.
//   /v1/shows/<show>/episodes/<ep>/media?v=N     the episode itself. N is the app's video limit.
//   /v1/shows/<show>/episodes/<ep>/audio         the same as media?v=0. Kept for older apps.
//
// WHAT HAPPENS IF IT IS REMOVED OR BROKEN?
//   The podcast app shows its shows but cannot load or play episodes.
//
// WORKS WITH:
//   feed.js       reads feeds and picks versions.
//   podcasts.js   writes the saved list this file obeys.
//   The app's Data.kt, which calls these addresses.
//
// NEVER CHANGE WITHOUT REVIEW:
//   - keyOk and approvedShow, and their place in "fetch" ahead of any
//     work.
//   - The episode list must never include file addresses.
//   - proxyMedia must only ever fetch an address taken from an approved
//     show's own feed.
//   - Do not add logging of requests. docs/DESIGN.md explains how
//     the protections fit together.
// ============================================================================
import { hashId, parseFeed, fetchFeedText, unwrapTrackers, pickMedia } from "./feed.js";

// WHAT: How long a show's episode list is used before it is fetched again: 30 minutes.
const FEED_TTL_MS = 30 * 60 * 1000;
// WHAT: The most episodes kept per show: the newest 150.
const MAX_EPISODES = 150;
// WHAT: The exact shape of a show or episode ID: 16 characters, each a digit or a letter
//       from a to f.
const ID_RE = /^[0-9a-f]{16}$/;
// WHAT: The kinds of content the relay will pass along: sound, video, and the two generic
//       "file" labels some servers use for them.
const MEDIA_TYPES = ["audio/", "video/", "application/octet-stream", "binary/octet-stream"];
// WHAT: The version of the stored episode-list format. Raise it whenever the stored shape,
//       or the way versions are read, changes. Older copies are then re-read.
const CACHE_SCHEMA = 3; // bump when the stored episode shape or version parsing changes
// WHAT: After a feed fails to load, wait 5 minutes before trying it again.
const RETRY_AFTER_FAIL_MS = 5 * 60 * 1000;

// WHAT: The function Cloudflare calls for every request.
// HOW:  In order: 1. Only the addresses above exist. 2. Only reading is allowed. 3. The
//       app's key must match. 4. IDs must have the right shape. 5. The show must be on the
//       saved list. Only then is anything fetched. The episode list is sent with each
//       episode's file addresses taken out and a simple yes or no for "has video" put in.
export default {
  async fetch(request, env, ctx) {
    const url = new URL(request.url);
    try {
      if (url.pathname === "/v1/health") return json({ ok: true });
      const m = url.pathname.match(/^\/v1\/shows\/([^/]+)\/episodes(?:\/([^/]+)\/(audio|media))?$/);
      if (!m) return json({ error: "not found" }, 404);
      if (request.method !== "GET" && request.method !== "HEAD") return json({ error: "method not allowed" }, 405);
      if (!keyOk(request, env)) return json({ error: "unauthorized" }, 401);
      const [, showId, epId, kind] = m;
      if (!ID_RE.test(showId) || (epId && !ID_RE.test(epId))) return json({ error: "bad id" }, 400);

      const show = await approvedShow(env, showId);
      if (!show) return json({ error: "This show isn't on the approved list." }, 404);
      const feed = await loadFeed(env, ctx, show);
      if (!epId) {
        return json({
          show: { id: show.id, title: feed.title },
          fetchedAt: feed.fetchedAt,
          episodes: feed.episodes.map(({ audioUrl, media, ...e }) => ({ ...e, video: (media || []).some((x) => x.video) })),
        }, 200, { "cache-control": "private, max-age=300" });
      }
      const ep = feed.episodes.find((e) => e.id === epId);
      if (!ep) return json({ error: "No such episode (it may have been removed from the feed)." }, 404);
      const v = kind === "media" ? Math.min(Math.max(parseInt(url.searchParams.get("v"), 10) || 0, 0), 4320) : 0;
      const pick = ep.media?.length ? pickMedia(ep.media, v) : { url: ep.audioUrl };
      return await proxyMedia(request, pick.url);
    } catch (err) {
      console.error(err);
      return json({ error: err.expose ? err.message : "relay error" }, err.status || 502);
    }
  },
};

// WHAT: Check the app's key.
// HOW:  The key must be at least 24 characters. The comparison looks at every character
//       even after a mismatch, so the time it takes does not reveal how much of a guess was
//       right.
function keyOk(request, env) {
  const want = new TextEncoder().encode(String(env.APP_KEY || ""));
  const given = new TextEncoder().encode(request.headers.get("x-app-key") || "");
  if (want.length < 24 || given.length !== want.length) return false;
  let diff = 0;
  for (let i = 0; i < want.length; i++) diff |= want[i] ^ given[i];
  return diff === 0;
}

// WHAT: The saved list, remembered for up to 30 seconds so storage is not read on every
//       request.
let listCache = { at: 0, byId: null };

// WHAT: Find a show on the saved list by its ID, or nothing if it is not there.
// WHY:  This is what makes the saved list the final word. A show removed from the list
//       stops being served as soon as the 30-second memory above runs out.
async function approvedShow(env, id) {
  if (!listCache.byId || Date.now() - listCache.at > 30_000) {
    const obj = await env.JOBS.get("podcasts/current.json");
    const list = obj ? await obj.json() : { shows: [] };
    const byId = new Map();
    for (const s of list.shows || []) byId.set(s.id || (await hashId(s.feed_url)), s);
    listCache = { at: Date.now(), byId };
  }
  const s = listCache.byId.get(id);
  return s ? { ...s, id } : null;
}

// WHAT: The shows whose feeds are being re-read right now, so the same feed is not fetched
//       twice at once.
const refreshing = new Set();

// WHAT: Get a show's episode list.
// HOW:  A stored copy is used at once, even if it is old, and a fresh one is fetched in the
//       background for next time. Skipping around in an episode therefore never waits on a
//       slow feed. Only a show with no stored copy waits. If the background fetch fails,
//       the old copy stays and the feed is left alone for 5 minutes.
async function loadFeed(env, ctx, show) {
  const key = `podcasts/cache/${show.id}.json`;
  const cachedObj = await env.JOBS.get(key);
  const cached = cachedObj ? await cachedObj.json() : null;
  const usable = cached && cached.feedUrl === show.feed_url;
  if (usable) {
    const age = Date.now() - Date.parse(cached.fetchedAt);
    const sinceTry = cached.triedAt ? Date.now() - Date.parse(cached.triedAt) : Infinity;
    if ((age >= FEED_TTL_MS || cached.schema !== CACHE_SCHEMA) && sinceTry >= RETRY_AFTER_FAIL_MS && !refreshing.has(show.id)) {
      refreshing.add(show.id);
      ctx.waitUntil(
        refreshFeed(env, show, key)
          .catch(() => env.JOBS.put(key, JSON.stringify({ ...cached, triedAt: new Date().toISOString() })))
          .finally(() => refreshing.delete(show.id)),
      );
    }
    return cached;
  }
  try {
    return await refreshFeed(env, show, key);
  } catch (err) {
    throw Object.assign(new Error(`Couldn't load this show's episodes right now. ${err.message || ""}`.trim()), { status: 502, expose: true });
  }
}

// WHAT: Read a show's feed and store its newest 150 episodes.
// HOW:  Each episode's ID is a fingerprint of the publisher's own ID for it (or of its
//       address if there is none). Repeats are dropped. The file addresses are stored here,
//       on the relay, and are never sent to the app.
async function refreshFeed(env, show, key) {
  {
    const parsed = parseFeed(await fetchFeedText(show.feed_url));
    const episodes = [];
    const seen = new Set();
    for (const it of parsed.items) {
      if (episodes.length >= MAX_EPISODES) break;
      const id = await hashId(it.guid || it.audioUrl);
      if (seen.has(id)) continue; // feeds sometimes repeat a guid for a reposted episode
      seen.add(id);
      episodes.push({
        id,
        title: it.title,
        published: it.published,
        duration: it.duration,
        description: it.description,
        explicit: it.explicit,
        audioType: it.audioType,
        audioUrl: it.audioUrl,
        media: it.media.map(({ url, type, video, height }) => ({ url, type, video, height })),
      });
    }
    const out = { schema: CACHE_SCHEMA, feedUrl: show.feed_url, title: parsed.title || show.name, fetchedAt: new Date().toISOString(), episodes };
    await env.JOBS.put(key, JSON.stringify(out), { httpMetadata: { contentType: "application/json" } });
    return out;
  }
}

// WHAT: The details from the publisher's answer that are passed on to the app: the
//       content's type and size, and what is needed to skip around in a file.
const PASS_HEADERS = ["content-type", "content-length", "content-range", "accept-ranges", "etag", "last-modified"];

// WHAT: Ask a publisher's server for a file, or for a part of one.
// HOW:  "range" is how a player asks for part of a file, which is what makes skipping work.
//       Nothing from the app is passed on except that range. The request times out after 20
//       seconds.
async function fetchMedia(request, target) {
  const headers = { "user-agent": "radiogen-podcasts/1.0" };
  const range = request.headers.get("range");
  if (range && /^bytes=\d*-\d*$/.test(range)) headers.range = range;
  return fetch(target, { method: request.method, headers, redirect: "follow", signal: AbortSignal.timeout(20000) });
}

// WHAT: Fetch an episode's file and stream it to the app.
// HOW:  Try the address with tracking services removed. If that fails, try the address as
//       published. Refuse anything that is not sound or video. The file passes straight
//       through and is not stored.
async function proxyMedia(request, source) {
  const direct = unwrapTrackers(source);
  let res = await fetchMedia(request, direct).catch(() => null);
  if ((!res || !res.ok) && direct !== source) res = await fetchMedia(request, source).catch(() => null);
  if (!res || !(res.ok || res.status === 206 || res.status === 416)) {
    return json({ error: "The show's media server didn't answer." }, 502);
  }
  const type = (res.headers.get("content-type") || "").split(";")[0].trim().toLowerCase();
  if (type && !MEDIA_TYPES.some((t) => type.startsWith(t))) {
    return json({ error: "That episode's link isn't audio or video." }, 415);
  }
  const out = new Headers({ "cache-control": "private, no-store", "x-content-type-options": "nosniff" });
  for (const h of PASS_HEADERS) {
    const v = res.headers.get(h);
    if (v) out.set(h, v);
  }
  if (!out.has("accept-ranges")) out.set("accept-ranges", "bytes");
  return new Response(request.method === "HEAD" ? null : res.body, { status: res.status, headers: out });
}

// WHAT: Send an answer as JSON.
function json(data, status = 200, extra = {}) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store", ...extra },
  });
}
