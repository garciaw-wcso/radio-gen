// ============================================================================
// FILE: worker/src/index.js
// Copyright (c) 2026 Washtenaw County Sheriff's Office. See the file LICENSE.
// SPDX-License-Identifier: BSD-3-Clause
// STATUS: In use.
//
// WHAT IS THIS FILE?
//   The front door of the builder website. Every request to the site
//   arrives here. This file decides who is asking, checks they are
//   allowed, and passes the request to the part that handles it.
//
// WHO MAY ASK FOR WHAT
//   People      the pages, and addresses beginning /api/
//   Must be signed in through Cloudflare Access (checked in accessUser).
//   The build   addresses beginning /ci/
//   GitHub's build service only. Must present the shared secret CI_SECRET.
//   Nothing on this site is open to the public.
//
// WHAT IT KEEPS, AND WHERE
//   Everything is kept in one Cloudflare R2 storage bucket, reached in
//   code as env.JOBS:
//   jobs/<id>/job.json         one build's record (settings, status, fingerprints)
//   jobs/<id>/input/<file>     the list that build was made from
//   jobs/<id>/app.apk          the finished app
//   jobs/<id>/report.md        the generator's report on every station or feed
//   meta/version-code          a counter, so each build's version number is higher than the last
//   list/...                   the saved station list and its history (stations.js)
//   podcasts/...               the saved podcast list and its history (podcasts.js)
//
// WHAT HAPPENS IF IT IS REMOVED OR BROKEN?
//   The whole builder website stops answering. Apps already on tablets are
//   not affected. The podcast relay is a separate Worker and keeps
//   running.
//
// WORKS WITH:
//   stations.js, podcasts.js       the list editors' server side.
//   page.js, podcasts.page.js      the two pages.
//   *.client.js                    the scripts that run in the visitor's browser.
//   .github/workflows/build-apk.yml   the build this file starts and hears back from.
//
// NEVER CHANGE WITHOUT REVIEW:
//   - The two checks at the top of "fetch": ciAuthorized for /ci/ and
//     accessUser for everything else. No route may come before them.
//   - accessUser and ciAuthorized themselves.
//   - DEV_ALLOW_UNAUTHENTICATED and SKIP_DISPATCH exist for testing on a
//     developer's own computer. They must never be set on the deployed
//     site.
//   - The "content-security-policy" line in routeUser.
//   docs/DESIGN.md explains how the protections fit together.
// ============================================================================
import { renderPage } from "./page.js";
import { routeStations } from "./stations.js";
import { routePodcasts } from "./podcasts.js";
import { renderPodcastsPage } from "./podcasts.page.js";
import clientJs from "./page.client.js";
import podcastsClientJs from "./podcasts.client.js";

// WHAT: The kinds of list file a person may upload, by file ending.
const ALLOWED_EXT = [".csv", ".m3u", ".m3u8", ".pls", ".txt", ".ids"];
// WHAT: Limits on an upload: 2 MB per file, 10 files, and a finished app of at most 95 MB.
const MAX_FILE_BYTES = 2 * 1024 * 1024;
const MAX_FILES = 10;
const MAX_APK_BYTES = 95 * 1024 * 1024;
// WHAT: The exact shape of a build ID: date, time, and six random characters (for example
//       20261112-143015-ab12cd). Anything else is refused before it is used to look
//       anything up.
const JOB_ID_RE = /^[0-9]{8}-[0-9]{6}-[a-z0-9]{6}$/;
// WHAT: The only four states a build can be in.
const STATUSES = new Set(["queued", "building", "succeeded", "failed"]);

// WHAT: The function Cloudflare calls for every request.
// HOW:  Addresses under /ci/ must carry the build's shared secret. Everything else must
//       come from a signed-in person. A request that fails either check gets a refusal and
//       goes no further. Unexpected errors are logged, and the visitor sees only "internal
//       error" unless the message was written to be shown.
export default {
  async fetch(request, env, ctx) {
    const url = new URL(request.url);
    try {
      if (url.pathname.startsWith("/ci/")) {
        if (!(await ciAuthorized(request, env))) return json({ error: "unauthorized" }, 401);
        return await routeCi(request, env, url);
      }
      const { user, reason } = await accessUser(request, env, ctx);
      if (!user) {
        return new Response(`Sign in through Cloudflare Access to use this page.\n\nWhy you're seeing this: ${reason}`, {
          status: 401,
          headers: { "content-type": "text/plain; charset=utf-8", "cache-control": "no-store" },
        });
      }
      return await routeUser(request, env, url, user);
    } catch (err) {
      console.error(err);
      return json({ error: err.expose ? err.message : "internal error" }, err.status || 500);
    }
  },
};

// ------------------------------------------------------------------ people

// WHAT: Handle a request from a signed-in person.
// HOW:  In order: the two browser scripts, the list editors (stations.js and podcasts.js),
//       the two pages, then builds (start one, list them, read one, download its app or
//       report).
// NOTE: "content-security-policy" is a rule the browser enforces on our pages. Scripts may
//       load only from this site, and the page may talk only to this site.
async function routeUser(request, env, url, user) {
  const p = url.pathname;
  if (request.method === "GET" && p === "/app.js") {
    return new Response(clientJs, {
      headers: { "content-type": "text/javascript; charset=utf-8", "cache-control": "no-store", "x-content-type-options": "nosniff" },
    });
  }
  if (request.method === "GET" && p === "/podcasts.js") {
    return new Response(podcastsClientJs, {
      headers: { "content-type": "text/javascript; charset=utf-8", "cache-control": "no-store", "x-content-type-options": "nosniff" },
    });
  }
  const handled = (await routeStations(request, env, url, user)) || (await routePodcasts(request, env, url, user));
  if (handled) return handled;
  const pageHeaders = {
    "content-type": "text/html; charset=utf-8",
    "content-security-policy":
      "default-src 'none'; script-src 'self'; style-src 'unsafe-inline'; connect-src 'self'; img-src 'self' data:; media-src 'self' https:; form-action 'self'; frame-ancestors 'none'; base-uri 'none'",
    "x-content-type-options": "nosniff",
    "referrer-policy": "no-referrer",
  };
  if (request.method === "GET" && p === "/") {
    return new Response(renderPage({ user, defaultAppName: env.DEFAULT_APP_NAME || "Radio" }), { headers: pageHeaders });
  }
  if (request.method === "GET" && p === "/podcasts") {
    return new Response(renderPodcastsPage({ user, defaultAppName: env.DEFAULT_PODCAST_APP_NAME || "Podcasts" }), { headers: pageHeaders });
  }
  if (request.method === "POST" && p === "/api/jobs") return createJob(request, env, user);
  if (request.method === "GET" && p === "/api/jobs") return listJobs(env);

  const m = p.match(/^\/api\/jobs\/([^/]+)(?:\/(apk|report))?$/);
  if (m && request.method === "GET") {
    const id = checkId(m[1]);
    if (!m[2]) return json(await readJob(env, id));
    const job = await readJob(env, id);
    if (m[2] === "apk") {
      const obj = await env.JOBS.get(`jobs/${id}/app.apk`);
      if (!obj) return json({ error: "APK not ready" }, 404);
      const fname = `${slug(job.appName)}-${job.versionName}-${job.versionCode}.apk`;
      return new Response(obj.body, {
        headers: {
          "content-type": "application/vnd.android.package-archive",
          "content-disposition": `attachment; filename="${fname}"`,
          "cache-control": "private, no-store",
        },
      });
    }
    const obj = await env.JOBS.get(`jobs/${id}/report.md`);
    if (!obj) return json({ error: "report not ready" }, 404);
    return new Response(obj.body, { headers: { "content-type": "text/plain; charset=utf-8" } });
  }
  return json({ error: "not found" }, 404);
}

// WHAT: Start a build from uploaded list files.
// HOW:  Check there is at least one file and at most ten, each of an allowed kind, under 2
//       MB, with no two named alike. Then hand over to startJob.
async function createJob(request, env, user) {
  const form = await request.formData();
  const files = form.getAll("files").filter((f) => typeof f === "object" && f.size > 0);
  if (!files.length) throw httpError(400, "Attach at least one whitelist file.");
  if (files.length > MAX_FILES) throw httpError(400, `At most ${MAX_FILES} files per build.`);
  const opts = buildOptions(env, {
    appName: form.get("appName"),
    versionName: form.get("versionName"),
    showNowPlaying: form.get("showNowPlaying") === "on",
    note: form.get("note"),
  });
  const names = new Set();
  for (const f of files) {
    const name = safeFileName(f.name);
    const ext = name.slice(name.lastIndexOf(".")).toLowerCase();
    if (!ALLOWED_EXT.includes(ext)) throw httpError(400, `${f.name}: use .csv, .m3u, .m3u8, .pls or .txt files.`);
    if (f.size > MAX_FILE_BYTES) throw httpError(400, `${f.name} is larger than 2 MB.`);
    if (names.has(name)) throw httpError(400, `Two files are named ${name}.`);
    names.add(name);
  }
  return startJob(env, user, opts, files.map((f) => ({ name: safeFileName(f.name), body: f.stream() })));
}

// WHAT: Check the settings typed for a build: the app's name, the version label and the
//       note.
// WHY:  These values end up on the build command line, so only safe characters are
//       accepted.
// HOW:  A blank version label becomes today's date.
export function buildOptions(env, src) {
  const appName = String(src.appName || env.DEFAULT_APP_NAME || "Radio").trim().slice(0, 40);
  if (!/^[\p{L}\p{N} .,'&()-]{2,40}$/u.test(appName)) throw httpError(400, "App name has unsupported characters.");
  const versionName = String(src.versionName || "").trim() || defaultVersionName();
  if (!/^[0-9A-Za-z.\-]{1,20}$/.test(versionName)) throw httpError(400, "Version label: letters, numbers, dots and dashes only.");
  return {
    appName,
    versionName,
    showNowPlaying: Boolean(src.showNowPlaying),
    note: String(src.note || "").trim().slice(0, 200),
  };
}

// WHAT: Record a new build and ask GitHub to run it.
// HOW:  Give it an ID and the next version number, save its list files and its record, then
//       start the build workflow. If GitHub cannot be reached the build is marked failed,
//       with the reason.
export async function startJob(env, user, opts, inputs, extra = {}) {
  const id = newJobId();
  const versionCode = await nextVersionCode(env);
  const job = {
    id,
    status: "queued",
    ...opts,
    versionCode,
    files: inputs.map((i) => i.name),
    createdBy: user.email,
    createdAt: new Date().toISOString(),
    updatedAt: new Date().toISOString(),
    runUrl: null,
    message: "Waiting for the build server",
    sha256: null,
    certSha256: null,
    stationCount: null,
    ...extra,
  };
  for (const i of inputs) {
    await env.JOBS.put(`jobs/${id}/input/${i.name}`, i.body, { httpMetadata: { contentType: "text/plain" } });
  }
  await writeJob(env, job);
  try {
    await dispatchWorkflow(env, id);
  } catch (err) {
    job.status = "failed";
    job.message = `Could not start the build: ${err.message}`;
    await writeJob(env, job);
    throw httpError(502, job.message);
  }
  return json(job, 201);
}

// WHAT: The 25 most recent builds, newest first, for the page's build list.
async function listJobs(env) {
  const listed = await env.JOBS.list({ prefix: "jobs/", delimiter: "/" });
  const ids = (listed.delimitedPrefixes || [])
    .map((p) => p.slice(5, -1))
    .filter((id) => JOB_ID_RE.test(id))
    .sort()
    .reverse()
    .slice(0, 25);
  const jobs = await Promise.all(ids.map((id) => readJob(env, id).catch(() => null)));
  return json(jobs.filter(Boolean));
}

// ------------------------------------------------------------------ CI

// WHAT: Handle a request from the build workflow, which has already shown its secret.
// HOW:  The build may read its own record and list files, report its status, and send back
//       the finished app and the report. Each value it reports is checked for the right
//       shape before it is saved.
async function routeCi(request, env, url) {
  const m = url.pathname.match(/^\/ci\/jobs\/([^/]+)\/(manifest|input|status|apk|report)(?:\/(.+))?$/);
  if (!m) return json({ error: "not found" }, 404);
  const id = checkId(m[1]);
  const job = await readJob(env, id);

  if (m[2] === "manifest" && request.method === "GET") return json(job);

  if (m[2] === "input" && request.method === "GET") {
    const name = safeFileName(decodeURIComponent(m[3] || ""));
    if (!job.files.includes(name)) return json({ error: "no such file" }, 404);
    const obj = await env.JOBS.get(`jobs/${id}/input/${name}`);
    return obj ? new Response(obj.body) : json({ error: "missing" }, 404);
  }

  if (m[2] === "status" && request.method === "POST") {
    const body = await request.json();
    if (!STATUSES.has(body.status)) throw httpError(400, "bad status");
    Object.assign(job, {
      status: body.status,
      message: String(body.message || "").slice(0, 500),
      runUrl: typeof body.runUrl === "string" && body.runUrl.startsWith("https://github.com/") ? body.runUrl : job.runUrl,
      sha256: /^[0-9a-f]{64}$/.test(body.sha256 || "") ? body.sha256 : job.sha256,
      certSha256: /^[0-9a-f:]{64,95}$/i.test(body.certSha256 || "") ? body.certSha256 : job.certSha256,
      stationCount: Number.isInteger(body.stationCount) ? body.stationCount : job.stationCount,
      updatedAt: new Date().toISOString(),
    });
    await writeJob(env, job);
    return json(job);
  }

  if ((m[2] === "apk" || m[2] === "report") && request.method === "PUT") {
    const len = Number(request.headers.get("content-length") || 0);
    if (m[2] === "apk" && (!len || len > MAX_APK_BYTES)) throw httpError(413, "APK missing or too large");
    const key = m[2] === "apk" ? `jobs/${id}/app.apk` : `jobs/${id}/report.md`;
    await env.JOBS.put(key, request.body, {
      httpMetadata: { contentType: m[2] === "apk" ? "application/vnd.android.package-archive" : "text/markdown" },
    });
    return json({ ok: true });
  }
  return json({ error: "not found" }, 404);
}

// WHAT: Ask GitHub to start the build workflow for one build ID.
// HOW:  Uses a GitHub token that is limited to this one repository's build runs, kept in
//       Cloudflare's secret store.
async function dispatchWorkflow(env, jobId) {
  if (env.SKIP_DISPATCH === "true") return; // local testing
  const res = await fetch(
    `https://api.github.com/repos/${env.GITHUB_REPO}/actions/workflows/${env.GITHUB_WORKFLOW || "build-apk.yml"}/dispatches`,
    {
      method: "POST",
      headers: {
        authorization: `Bearer ${env.GITHUB_TOKEN}`,
        accept: "application/vnd.github+json",
        "x-github-api-version": "2022-11-28",
        "user-agent": "radiogen-builder",
        "content-type": "application/json",
      },
      body: JSON.stringify({ ref: env.GITHUB_REF || "main", inputs: { job_id: jobId } }),
    },
  );
  if (res.status !== 204) throw new Error(`GitHub responded ${res.status}: ${(await res.text()).slice(0, 200)}`);
}

// ------------------------------------------------------------------ auth

// WHAT: Check that a /ci/ request carries the shared secret.
// HOW:  The secret must be at least 32 characters. The comparison looks at every character
//       even after a mismatch, so the time it takes does not reveal how much of a guess was
//       right.
async function ciAuthorized(request, env) {
  const header = request.headers.get("authorization") || "";
  if (!env.CI_SECRET || env.CI_SECRET.length < 32) return false;
  const given = new TextEncoder().encode(header.replace(/^Bearer\s+/i, ""));
  const want = new TextEncoder().encode(env.CI_SECRET);
  if (given.length !== want.length) return false;
  let diff = 0;
  for (let i = 0; i < want.length; i++) diff |= given[i] ^ want[i];
  return diff === 0;
}

// WHAT: Cloudflare's public signing keys, remembered for up to an hour so they are not
//       fetched on every request.
let certCache = { at: 0, keys: [] };

// WHAT: Decide whether a request comes from a signed-in person, and who.
// WHY:  Cloudflare Access is the sign-in in front of this site. This function confirms for
//       itself that the sign-in is real and was issued for THIS site.
// HOW:  There are two ways Cloudflare passes a sign-in along, and both are handled. In the
//       first, Cloudflare has already checked it and hands over the details. We still
//       confirm it is for our application (the "AUD tag"). In the second, the sign-in
//       arrives as a signed token. We check who issued it, who it is for, Cloudflare's
//       signature on it, and that it has not expired. When the answer is no, a plain reason
//       is returned and shown to the visitor. The reason never contains a secret.
async function accessUser(request, env, ctx) {
  if (env.DEV_ALLOW_UNAUTHENTICATED === "true") return { user: { email: "local-dev@localhost" } };
  const wantAud = String(env.ACCESS_AUD || "").trim();
  if (!wantAud || /^PASTE/i.test(wantAud)) return { reason: "ACCESS_AUD isn't set in wrangler.toml yet." };
  const short = (v) => String(v || "").slice(0, 10) + "\u2026";

  // One-click "Protect this Worker behind Access": Cloudflare checks the sign-in itself and hands
  // the Worker ctx.access. We still confirm it belongs to the Access application we expect.
  const acc = ctx && ctx.access;
  if (acc) {
    const auds = Array.isArray(acc.aud) ? acc.aud : [acc.aud];
    if (!auds.includes(wantAud)) {
      return { reason: `signed in, but for a different Access application (AUD tag ${short(auds[0])}; wrangler.toml has ${short(wantAud)}).` };
    }
    let email = null;
    try { email = (await acc.getIdentity())?.email || null; } catch { /* identity lookup is best-effort */ }
    return { user: { email: email || jwtEmail(request) || "signed-in user" } };
  }

  // Hostname/path Access applications: verify the signed JWT header ourselves.
  const token = request.headers.get("cf-access-jwt-assertion");
  if (!token) return { reason: "no Cloudflare Access sign-in reached the page. Check that the Worker's Access tab says it is protected." };
  const team = String(env.ACCESS_TEAM_DOMAIN || "").trim().replace(/^https?:\/\//, "").replace(/\/+$/, "");
  if (!team || /^YOUR/i.test(team)) return { reason: "ACCESS_TEAM_DOMAIN isn't set in wrangler.toml yet." };
  const parts = token.split(".");
  if (parts.length !== 3) return { reason: "the Access sign-in token is malformed." };
  let header, claims;
  try { header = JSON.parse(b64urlText(parts[0])); claims = JSON.parse(b64urlText(parts[1])); } catch { return { reason: "the Access sign-in token is unreadable." }; }
  if (header.alg !== "RS256") return { reason: "unexpected token type." };

  const issuer = `https://${team}`;
  if (claims.iss !== issuer) return { reason: `the sign-in came from ${claims.iss}, but wrangler.toml's ACCESS_TEAM_DOMAIN is ${team}.` };
  const aud = Array.isArray(claims.aud) ? claims.aud : [claims.aud];
  if (!aud.includes(wantAud)) return { reason: `the sign-in is for AUD tag ${short(aud[0])}, but wrangler.toml has ${short(wantAud)}.` };
  if (Date.now() - certCache.at > 3600_000 || !certCache.keys.some((k) => k.kid === header.kid)) {
    const res = await fetch(`${issuer}/cdn-cgi/access/certs`);
    certCache = { at: Date.now(), keys: (await res.json()).keys || [] };
  }
  const jwk = certCache.keys.find((k) => k.kid === header.kid);
  if (!jwk) return { reason: "couldn't find the key Cloudflare signed the sign-in with." };
  const key = await crypto.subtle.importKey("jwk", jwk, { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["verify"]);
  const ok = await crypto.subtle.verify(
    "RSASSA-PKCS1-v1_5", key, b64urlBytes(parts[2]), new TextEncoder().encode(`${parts[0]}.${parts[1]}`),
  );
  const now = Math.floor(Date.now() / 1000);
  if (!ok) return { reason: "the sign-in's signature didn't check out." };
  if (claims.exp < now || (claims.nbf && claims.nbf > now + 60)) return { reason: "the sign-in has expired. Reload to sign in again." };
  return { user: { email: claims.email || claims.sub } };
}

// WHAT: Read the email address out of a sign-in token, for display only. Used only after
//       Cloudflare has already confirmed the sign-in.
function jwtEmail(request) {
  try {
    const t = request.headers.get("cf-access-jwt-assertion");
    return t ? JSON.parse(b64urlText(t.split(".")[1])).email || null : null;
  } catch { return null; }
}

// ------------------------------------------------------------------ helpers

// WHAT: Load one build's record from storage.
async function readJob(env, id) {
  const obj = await env.JOBS.get(`jobs/${id}/job.json`);
  if (!obj) throw httpError(404, "No such build.");
  return obj.json();
}

// WHAT: Save one build's record.
async function writeJob(env, job) {
  await env.JOBS.put(`jobs/${job.id}/job.json`, JSON.stringify(job, null, 2), {
    httpMetadata: { contentType: "application/json" },
  });
}

// WHAT: Hand out the next version number.
// WHY:  Android installs an update only if its number is higher than the installed app's.
//       One counter shared by every build guarantees that.
async function nextVersionCode(env) {
  const cur = await env.JOBS.get("meta/version-code");
  const next = (cur ? parseInt(await cur.text(), 10) || 0 : 0) + 1;
  await env.JOBS.put("meta/version-code", String(next));
  return next;
}

// WHAT: Make a new build ID from the date, the time and six random characters.
function newJobId() {
  const d = new Date().toISOString().replace(/[-:T]/g, "").slice(0, 14); // YYYYMMDDHHMMSS
  const rand = [...crypto.getRandomValues(new Uint8Array(6))].map((b) => "abcdefghijklmnopqrstuvwxyz0123456789"[b % 36]).join("");
  return `${d.slice(0, 8)}-${d.slice(8)}-${rand}`;
}

// WHAT: Today's date as a version label, such as 2026.11.12.
function defaultVersionName() {
  return new Date().toISOString().slice(0, 10).replace(/-/g, ".");
}

// WHAT: Refuse a build ID that is not in the expected shape.
function checkId(id) {
  if (!JOB_ID_RE.test(id)) throw httpError(400, "Bad build ID.");
  return id;
}

// WHAT: Reduce an uploaded file's name to letters, digits, dots, dashes and underscores,
//       with no folder parts, so it is safe to store and to pass to the build.
function safeFileName(name) {
  const base = String(name).split(/[\\/]/).pop().replace(/[^A-Za-z0-9._-]+/g, "_").replace(/^\.+/, "");
  return base.slice(-80) || "whitelist.txt";
}

// WHAT: Turn an app name into a plain file name, such as "city-radio".
export function slug(s) {
  return String(s).toLowerCase().replace(/[^a-z0-9]+/g, "-").replace(/^-|-$/g, "") || "radio";
}

// WHAT: Decode "base64url", the text form in which the parts of a sign-in token are
//       written.
function b64urlBytes(s) {
  const bin = atob(s.replace(/-/g, "+").replace(/_/g, "/").padEnd(Math.ceil(s.length / 4) * 4, "="));
  return Uint8Array.from(bin, (c) => c.charCodeAt(0));
}

// WHAT: The same, returned as readable text.
function b64urlText(s) {
  return new TextDecoder().decode(b64urlBytes(s));
}

// WHAT: Make an error whose message is safe to show to the visitor, with the response code
//       to send.
export function httpError(status, message) {
  return Object.assign(new Error(message), { status, expose: true });
}

// WHAT: Send an answer as JSON (a common text format for structured data), marked never to
//       be stored by the browser.
export function json(data, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" },
  });
}
