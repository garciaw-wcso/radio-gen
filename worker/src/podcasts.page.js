// ============================================================================
// FILE: worker/src/podcasts.page.js
// Copyright (c) 2026 Washtenaw County Sheriff's Office. See the file LICENSE.
// SPDX-License-Identifier: BSD-3-Clause
// STATUS: In use.
//
// WHAT IS THIS FILE?
//   The podcast page of the builder website, at /podcasts. It holds the
//   page's text and layout. What happens when buttons are pressed is in
//   podcasts.client.js. The look and the top menu are shared with the
//   radio page (page.js).
//
// WHAT HAPPENS IF IT IS REMOVED OR BROKEN?
//   The podcast page would not load. The radio page is not affected.
//
// NEVER CHANGE WITHOUT REVIEW:
//   - Every value filled into the page goes through "esc" first.
//   - The page's accessibility features. See docs/ACCESSIBILITY.md.
// ============================================================================
import { PAGE_STYLE, navHtml } from "./page.js";

// WHAT: Make a value safe to place inside a web page, by replacing the five characters that
//       mean something special in HTML.
const esc = (s) =>
  String(s).replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]);

// WHAT: Build the podcast page for one signed-in person.
// HOW:  The page's sections, top to bottom: the saved show list, ways to add shows
//       (directory search, by feed address, from a file), exporting the list, building an
//       app (including the video setting), recent builds, and the change history.
export function renderPodcastsPage({ user, defaultAppName }) {
  return `<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Podcast List and Builds</title>
<style>
${PAGE_STYLE}
.preview{border:1px solid var(--line);border-radius:10px;padding:14px;margin-top:12px}
.preview:empty{display:none}
.preview h3{margin:0 0 4px;font-size:16px}
.preview ol{margin:8px 0 0;padding:0;list-style:none}
.preview ol li{display:flex;justify-content:space-between;align-items:center;gap:10px;padding:6px 0;border-top:1px solid var(--line)}
.desc{font-size:13px;color:var(--muted);margin:6px 0 0;max-height:4.5em;overflow:hidden}
</style>
</head>
<body>
<a class="skip" href="#shows-h">Skip to the podcast list</a>
<header>
  <div style="display:flex;align-items:center;gap:20px;flex-wrap:wrap"><h1>Podcast List and Builds</h1>${navHtml("podcasts")}</div>
  <div class="who">Signed in as ${esc(user.email)}</div>
</header>
<div id="announce" class="sr-only" aria-live="polite"></div>
<audio id="player" preload="none"></audio>
<main>
  <div>
    <section aria-labelledby="shows-h">
      <div class="sec-head">
        <h2 id="shows-h" tabindex="-1">Approved shows <span id="count" class="meta"></span></h2>
        <div class="savebar">
          <span id="saveState" class="state" role="status">Loading&hellip;</span>
          <button id="discard" type="button" hidden>Discard changes</button>
          <button id="save" class="primary" type="button" disabled>Save list</button>
        </div>
      </div>
      <p class="hint">New episodes of saved shows reach the tablets on their own, through the episode relay. Adding a show takes a new build pushed through the MDM; <strong>removing a show and saving stops it on every tablet within a minute</strong>, even before you rebuild.</p>

      <form id="searchForm" role="search" aria-label="Find shows to add">
        <label for="q">Find shows to add</label>
        <div class="inline">
          <input id="q" type="search" autocomplete="off" placeholder="Show name or topic: history, sports, faith, money">
          <button type="submit">Search</button>
        </div>
      </form>
      <p class="hint" style="margin-bottom:0">Searches the open Podcast Index directory. Use Preview to read the show's description and listen to recent episodes before adding.</p>
      <div id="searchMsg" class="msg" role="status"></div>
      <ul id="results" class="results" aria-label="Search results"></ul>

      <details>
        <summary>Add a show by its RSS feed link</summary>
        <form id="feedForm">
          <label for="feedUrl">RSS feed link</label>
          <div class="inline">
            <input id="feedUrl" type="url" required placeholder="https://feeds.example.org/show.xml" maxlength="2000">
            <button type="submit">Preview</button>
          </div>
        </form>
      </details>

      <details id="importBox">
        <summary>Import shows from a file</summary>
        <p class="hint">A CSV (spreadsheet) or OPML file (the list format podcast apps export). Every feed is checked first; nothing is added until you review the results. For CSV, use a <code>feed_url</code> column; <code>name</code>, <code>genre</code>, <code>language</code> and <code>notes</code> are optional.
          <button type="button" class="link" id="templateBtn">Download a CSV template</button></p>
        <label for="importFile">Choose a file</label>
        <input id="importFile" type="file" accept=".csv,.opml,.xml,.txt">
        <div id="importStatus" class="msg" role="status"></div>
        <div id="importReview"></div>
      </details>

      <details>
        <summary>Export this list (to share or back up)</summary>
        <p class="hint">Exports the <strong>saved</strong> list. Another facility can import the file as a starter list and review every show before saving.</p>
        <div style="display:flex;gap:8px;flex-wrap:wrap;padding-bottom:4px">
          <button type="button" id="exportCsv">Export CSV</button>
          <button type="button" id="exportOpml">Export OPML</button>
        </div>
      </details>
      <div id="preview" class="preview" aria-live="polite"></div>
      <div id="addMsg" class="msg" role="status"></div>

      <label for="filter" style="margin-top:24px">Filter the list below</label>
      <input id="filter" type="search" autocomplete="off" placeholder="Type to narrow the list">
      <ul id="list" class="stations" aria-labelledby="shows-h"></ul>
    </section>
  </div>

  <div>
    <section aria-labelledby="build-h">
      <h2 id="build-h">Build the podcast app</h2>
      <p class="hint" id="buildInfo">Builds use the saved podcast list.</p>
      <form id="buildForm">
        <label for="appName">App name on the tablet</label>
        <input type="text" id="appName" maxlength="40" value="${esc(defaultAppName || "Podcasts")}">
        <label for="versionName">Version label</label>
        <input type="text" id="versionName" maxlength="20" placeholder="defaults to today's date">
        <label for="videoMaxHeight">Video</label>
        <select id="videoMaxHeight" aria-describedby="videoHint">
          <option value="0" selected>Off: audio only</option>
          <option value="360">Up to 360p</option>
          <option value="480">Up to 480p (recommended for video)</option>
          <option value="720">Up to 720p</option>
          <option value="1080">Up to 1080p</option>
        </select>
        <p class="hint" id="videoHint">For shows that publish video. The tablet gets the largest version at or under this size. Many feeds offer only one video file; if it's bigger, it plays anyway. With video off, tablets get each show's audio version when one exists.</p>
        <label for="note">Note for the build log (optional)</label>
        <input type="text" id="note" maxlength="200" placeholder="e.g. added three history shows">
        <button class="primary" id="build" type="submit" style="width:100%;margin-top:16px" disabled>Build podcast APK from saved list</button>
        <div id="buildMsg" class="msg" role="status"></div>
      </form>
    </section>

    <section aria-labelledby="jobs-h">
      <h2 id="jobs-h">Recent builds</h2>
      <p class="hint">Radio and podcast builds both appear here. About 5 to 8 minutes each.</p>
      <div id="jobs"><p class="empty">Loading&hellip;</p></div>
    </section>

    <section aria-labelledby="hist-h">
      <h2 id="hist-h">Change history</h2>
      <p class="hint">Every saved change to the podcast list.</p>
      <ul id="history" class="hist"></ul>
    </section>
  </div>
</main>
<script src="/podcasts.js"></script>
</body>
</html>`;
}
