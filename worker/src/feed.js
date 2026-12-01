// ============================================================================
// FILE: worker/src/feed.js
// Copyright (c) 2026 Washtenaw County Sheriff's Office. See the file LICENSE.
// SPDX-License-Identifier: BSD-3-Clause
// STATUS: In use.
//
// WHAT IS THIS FILE?
//   Reads podcast feeds. A feed is a file a podcast publishes, in a format
//   called RSS, listing its episodes and where each one's sound or video
//   file is. This file downloads a feed, pulls out the parts we use, and
//   chooses which version of an episode a tablet should get.
//
// WHY DOES IT MATTER?
//   Both the builder website (to preview a show) and the relay (to serve
//   it) rely on this file, so they always read a feed the same way. Two
//   decisions that matter are made here:
//   1. pickMedia chooses between audio and the available video sizes.
//   2. unwrapTrackers removes tracking services from an episode's
//      address, so the file is fetched straight from the publisher.
//
// WHAT HAPPENS IF IT IS REMOVED OR BROKEN?
//   Previews, imports and the relay would all stop working.
//
// WORKS WITH:
//   podcasts.js   previews and imports.
//   relay.js      episode lists and media for the tablets.
//
// NEVER CHANGE WITHOUT REVIEW:
//   - hashId. generator/build_podcasts.py and the app work out IDs the
//     same way. If they stop agreeing, the app's shows no longer match
//     the relay's.
//   - pickMedia, mediaOf and unwrapTrackers.
// ============================================================================
import { XMLParser } from "fast-xml-parser";

// WHAT: The settings for the library that reads RSS (fast-xml-parser).
// HOW:  Values are kept as text exactly as written, so an episode ID like "0012" is not
//       turned into the number 12. Parts that can appear more than once are always treated
//       as lists.
const parser = new XMLParser({
  ignoreAttributes: false,
  attributeNamePrefix: "@_",
  textNodeName: "#text",
  processEntities: true,
  htmlEntities: true,
  trimValues: true,
  parseTagValue: false, // keep titles like "1.10" and ids like "00123" as written
  isArray: (name) => ["item", "category", "itunes:category", "enclosure", "podcast:transcript", "podcast:alternateEnclosure", "podcast:source"].includes(name),
});

// WHAT: The name this code gives when it downloads a feed.
export const UA = "radiogen-podcasts/1.0 (+podcast relay)";
// WHAT: The largest feed that will be read: 15 MB.
export const MAX_FEED_BYTES = 15 * 1024 * 1024;

// WHAT: A short, stable ID for a show or episode: the first 16 characters of the SHA-256
//       fingerprint of its address (or, for an episode, of the publisher's own ID for it).
export async function hashId(s) {
  const buf = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(String(s).trim()));
  return [...new Uint8Array(buf)].map((b) => b.toString(16).padStart(2, "0")).join("").slice(0, 16);
}

// WHAT: Get plain text out of a feed value, whichever of several forms the reading library
//       returned it in.
function txt(v) {
  if (v == null) return "";
  if (Array.isArray(v)) return txt(v[0]);
  if (typeof v === "object") return txt(v["#text"] ?? "");
  return String(v).trim();
}

// WHAT: The common codes web pages use for special characters, such as "&amp;" for "&".
const ENTITIES = { amp: "&", lt: "<", gt: ">", quot: '"', apos: "'", nbsp: " ", "#39": "'" };

// WHAT: Turn show notes written as a web page into short plain text: no tags, no scripts,
//       at most 1,500 characters.
export function plainText(html, max = 1500) {
  let s = String(html || "")
    .replace(/<(br|\/p|\/div|\/li|\/h\d)[^>]*>/gi, "\n")
    .replace(/<[^>]+>/g, "")
    .replace(/&(#\d+|#x[0-9a-f]+|[a-z]+);/gi, (m, e) => {
      if (e[0] === "#") {
        const n = e[1] === "x" || e[1] === "X" ? parseInt(e.slice(2), 16) : parseInt(e.slice(1), 10);
        return Number.isFinite(n) ? String.fromCodePoint(n) : m;
      }
      return ENTITIES[e.toLowerCase()] ?? m;
    })
    .replace(/[ \t]+/g, " ")
    .replace(/\n\s*\n+/g, "\n\n")
    .trim();
  if (s.length > max) s = s.slice(0, max).replace(/\s+\S*$/, "") + "…";
  return s;
}

// WHAT: Read an episode's length, which feeds write several ways ("1:02:03", "62:03",
//       "3723"), as a number of seconds.
export function parseDuration(v) {
  const s = txt(v);
  if (!s) return 0;
  if (/^\d+(\.\d+)?$/.test(s)) return Math.round(parseFloat(s));
  const parts = s.split(":").map((p) => parseInt(p, 10));
  if (parts.some((p) => !Number.isFinite(p))) return 0;
  return parts.reduce((acc, p) => acc * 60 + p, 0);
}

// WHAT: Find a cover picture's address, checking the several places feeds put it.
function imageOf(node) {
  const it = node?.["itunes:image"];
  const href = Array.isArray(it) ? it[0]?.["@_href"] : it?.["@_href"];
  if (href) return String(href).trim();
  const img = node?.image;
  if (img && typeof img === "object") return txt(img.url);
  return "";
}

// WHAT: The show's categories, including sub-categories, without repeats.
function categoriesOf(channel) {
  const out = [];
  for (const c of channel["itunes:category"] || []) {
    if (c?.["@_text"]) out.push(c["@_text"]);
    const sub = c?.["itunes:category"];
    for (const s of Array.isArray(sub) ? sub : sub ? [sub] : []) if (s?.["@_text"]) out.push(s["@_text"]);
  }
  for (const c of channel.category || []) {
    const t = txt(c);
    if (t) out.push(t);
  }
  return [...new Set(out.map((c) => c.replace(/&amp;/g, "&")))].slice(0, 5);
}

// WHAT: Read a whole feed.
// HOW:  Returns the show's title, author, description, cover, language and categories, and
//       its episodes newest first. An episode with no playable file is left out. If the
//       text is not a podcast feed, an error says so in plain words.
export function parseFeed(xml) {
  let doc;
  try {
    doc = parser.parse(xml);
  } catch (err) {
    throw new Error("That link doesn't return a readable podcast feed (the XML is broken).");
  }
  const channel = doc?.rss?.channel;
  if (!channel) {
    if (doc?.feed) throw new Error("That's an Atom feed. Podcasts use RSS feeds; look for the show's RSS link.");
    if (doc?.html || /^\s*<!doctype html/i.test(xml)) throw new Error("That link is a web page, not a podcast feed. Look for the show's RSS link.");
    throw new Error("That link isn't a podcast RSS feed.");
  }
  const ch = Array.isArray(channel) ? channel[0] : channel;
  const items = [];
  for (const it of ch.item || []) {
    const enc = (it.enclosure || []).find((e) => e?.["@_url"]);
    if (!enc) continue;
    const url = String(enc["@_url"]).trim();
    if (!/^https?:\/\//i.test(url)) continue;
    const pub = Date.parse(txt(it.pubDate));
    const transcripts = (it["podcast:transcript"] || [])
      .map((t) => ({ url: t?.["@_url"], type: t?.["@_type"], language: t?.["@_language"] }))
      .filter((t) => t.url);
    items.push({
      guid: txt(it.guid) || url,
      title: plainText(txt(it.title), 200) || "Untitled episode",
      published: Number.isFinite(pub) ? new Date(pub).toISOString() : null,
      duration: parseDuration(it["itunes:duration"]),
      description: plainText(txt(it["content:encoded"]) || txt(it.description) || txt(it["itunes:summary"])),
      audioUrl: url,
      audioType: String(enc["@_type"] || "").toLowerCase(),
      media: mediaOf(it, enc, url),
      length: parseInt(enc["@_length"], 10) || 0,
      image: imageOf(it),
      explicit: /^(yes|true|explicit)$/i.test(txt(it["itunes:explicit"])),
      transcripts,
    });
  }
  items.sort((a, b) => (b.published || "").localeCompare(a.published || ""));
  return {
    title: plainText(txt(ch.title), 200),
    author: plainText(txt(ch["itunes:author"]) || txt(ch.managingEditor) || txt(ch["itunes:owner"]?.["itunes:name"]), 120),
    description: plainText(txt(ch.description) || txt(ch["itunes:summary"]), 800),
    image: imageOf(ch),
    language: txt(ch.language),
    categories: categoriesOf(ch),
    explicit: /^(yes|true|explicit)$/i.test(txt(ch["itunes:explicit"])),
    items,
  };
}

// WHAT: File endings that mean video, and file endings that mean audio.
const VIDEO_EXT = /\.(mp4|m4v|mov|webm)(\?|$)/i;
const AUDIO_EXT = /\.(mp3|m4a|m4b|aac|ogg|oga|opus|wav|flac)(\?|$)/i;

// WHAT: Decide whether a file is video.
// HOW:  Go by the type the feed states. Some feeds label audio files as video, so a file
//       ending that plainly means audio wins. With no stated type, go by the file ending.
function isVideo(type, url) {
  if (type.startsWith("video/")) return !AUDIO_EXT.test(url);
  if (type.startsWith("audio/")) return false;
  return VIDEO_EXT.test(url);
}

// WHAT: List every playable version of an episode.
// HOW:  The main file, plus any "alternate" versions the feed offers (often the same
//       episode as 1080p video, 720p video and audio). A version's height comes from the
//       feed, either as a number or from a label such as "720p". Unknown height is 0.
//       Streaming playlists are left out, because they point to many further files and the
//       relay passes along single files only.
function mediaOf(it, enc, mainUrl) {
  const out = [];
  const add = (url, type, height, length) => {
    url = String(url || "").trim();
    if (!/^https?:\/\//i.test(url)) return;
    type = String(type || "").toLowerCase();
    // Streaming playlists (HLS/DASH) point at many more files; the relay only passes single files.
    if (/mpegurl|dash\+xml/.test(type) || /\.(m3u8|mpd)(\?|$)/i.test(url)) return;
    const old = out.find((m) => m.url === url);
    if (old) { if (!old.height && height) old.height = height; return; }
    out.push({ url, type, video: isVideo(type, url), height: height > 0 && height < 5000 ? height : 0, length: length || 0 });
  };
  add(mainUrl, enc["@_type"], 0, parseInt(enc["@_length"], 10));
  for (const alt of it["podcast:alternateEnclosure"] || []) {
    // Height attribute, or a title like "720p" (PeerTube labels its versions that way).
    const height = parseInt(alt?.["@_height"], 10) || parseInt((String(alt?.["@_title"] || "").match(/^\s*(\d{3,4})p\b/) || [])[1], 10) || 0;
    const src = (alt?.["podcast:source"] || []).find((x) => /^https?:\/\//i.test(String(x?.["@_uri"] || "")));
    if (src) add(src["@_uri"], src["@_contentType"] || alt["@_type"], height, parseInt(alt["@_length"], 10));
  }
  return out;
}

// WHAT: Choose the version a tablet gets.
// HOW:  "maxHeight" is the app's video limit. If it is 0 (audio only): an audio version if
//       there is one, otherwise the smallest video, whose sound is what plays. Otherwise:
//       the tallest video at or under the limit. If none is known to fit, a video whose
//       height the feed does not state. Failing that, the smallest video over the limit.
// WHY:  The project chose "play it anyway" over hiding episodes whose only video is larger than
//       the limit.
export function pickMedia(media, maxHeight) {
  const vids = media.filter((m) => m.video);
  const auds = media.filter((m) => !m.video);
  const smallest = () => [...vids].sort((a, b) => (a.height || 1e9) - (b.height || 1e9))[0];
  if (!maxHeight) return auds[0] || smallest() || media[0];
  if (!vids.length) return auds[0];
  const fit = vids.filter((m) => m.height && m.height <= maxHeight).sort((a, b) => b.height - a.height)[0];
  return fit || vids.find((m) => !m.height) || smallest();
}

// WHAT: Download a feed, giving up after 15 seconds or 15 MB.
export async function fetchFeedText(feedUrl, timeoutMs = 15000) {
  const res = await fetch(feedUrl, {
    headers: { "user-agent": UA, accept: "application/rss+xml, application/xml;q=0.9, text/xml;q=0.8, */*;q=0.5" },
    redirect: "follow",
    signal: AbortSignal.timeout(timeoutMs),
  });
  if (!res.ok) throw new Error(`The feed answered with an error (HTTP ${res.status}).`);
  const len = Number(res.headers.get("content-length") || 0);
  if (len > MAX_FEED_BYTES) throw new Error("That feed is too large.");
  const text = await res.text();
  if (text.length > MAX_FEED_BYTES) throw new Error("That feed is too large.");
  return text;
}

// WHAT: Known listening-measurement services.
// HOW:  Many publishers route each episode's address through one or more of these, in the
//       form tracker.example/.../real-site.com/file.mp3. The tracker counts the request and
//       passes the listener on.
const TRACKERS = [
  "podtrac.com", "chrt.fm", "pdst.fm", "op3.dev", "pfx.vpixl.com", "arttrk.com", "pscrb.fm",
  "mgln.ai", "chtbl.com", "claritas.com", "verifi.podscribe.com", "prfx.byspotify.com", "tracking.swap.fm",
];

// WHAT: File endings of sound and video files. Used below to tell a file name from a site
//       name.
const MEDIA_EXT = /\.(mp3|m4a|m4b|aac|ogg|oga|opus|wav|mp4|m4v|mov|webm|flac)$/i;

// WHAT: Remove known tracker prefixes from an episode's address, leaving the publisher's
//       own address.
// HOW:  While the address belongs to a known tracker, find the real site name inside its
//       path and rebuild the address from there. At most six layers. If anything looks
//       unusual, the original address is returned unchanged.
// NOTE: relay.js falls back to the original address if the shortened one does not work.
export function unwrapTrackers(raw) {
  let url = raw;
  for (let i = 0; i < 6; i++) {
    let u;
    try { u = new URL(url); } catch { return raw; }
    const host = u.hostname.toLowerCase();
    if (!TRACKERS.some((t) => host === t || host.endsWith("." + t))) break;
    const segs = u.pathname.split("/").filter(Boolean);
    // The real host is the first later segment that looks like a hostname.
    const isHost = (s) => /^[a-z0-9-]+(\.[a-z0-9-]+)+(:\d+)?$/i.test(s) && !MEDIA_EXT.test(s);
    const idx = segs.findIndex((s, j) => j > 0 && isHost(s));
    const idx0 = idx < 0 && segs.length && isHost(segs[0]) ? 0 : idx;
    if (idx0 < 0) break;
    const rest = segs.slice(idx0).join("/");
    url = `${u.protocol === "http:" ? "http" : "https"}://${rest}${u.search}`;
  }
  return url;
}
