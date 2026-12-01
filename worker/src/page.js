// ============================================================================
// FILE: worker/src/page.js
// Copyright (c) 2026 Washtenaw County Sheriff's Office. See the file LICENSE.
// SPDX-License-Identifier: BSD-3-Clause
// STATUS: In use.
//
// WHAT IS THIS FILE?
//   The radio page of the builder website, the one at the site's main
//   address. It holds the page's text and layout (HTML) and the look
//   shared by both pages (CSS). What happens when buttons are pressed is
//   in page.client.js.
//
// WHY IS THE PAGE WRITTEN INSIDE CODE?
//   The page is assembled each time it is requested, so the signed-in
//   person's email and the default app name can be filled in. The long
//   pieces of text between backticks (`) are the page itself.
//
// WHAT HAPPENS IF IT IS REMOVED OR BROKEN?
//   The radio page would not load. The podcast page would not load either,
//   because it borrows the shared look and the top menu from here.
//
// NEVER CHANGE WITHOUT REVIEW:
//   - Every value filled into the page goes through "esc" first. Leaving
//     it out would let a value be read by the browser as page code.
//   - The accessibility features of the page: headings in order, a label
//     on every field, the "skip to content" link, and the regions marked
//     "aria-live" that a screen reader announces. See
//     docs/ACCESSIBILITY.md.
// ============================================================================
// WHAT: Make a value safe to place inside a web page.
// HOW:  The five characters that mean something special in HTML are replaced by their
//       harmless codes.
const esc = (s) =>
  String(s).replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]);

// WHAT: The look of both pages: colors, sizes, spacing, and how the layout changes on a
//       narrow screen.
// HOW:  The colors are named once at the top, with a second set used when the visitor's
//       device is in dark mode.
export const PAGE_STYLE = `:root{
  --bg:#f4f6f8; --panel:#fff; --ink:#15202b; --muted:#56626f; --line:#d5dce3; --field:#6f7c89;
  --accent:#1f4e79; --accent-ink:#fff; --accent-soft:#e3edf7;
  --ok:#1d6b3a; --ok-soft:#e1f2e7; --bad:#9b1c1c; --bad-soft:#fbe6e6; --wait:#6e5100; --wait-soft:#fdf3d7;
  --radius:10px; color-scheme:light dark;
}
@media (prefers-color-scheme:dark){:root{
  --bg:#0f151b; --panel:#171f27; --ink:#e6edf3; --muted:#a3b0bd; --line:#2a3541; --field:#6f7f8f;
  --accent:#8fbbe8; --accent-ink:#0b1e31; --accent-soft:#1d3247;
  --ok:#7bd39b; --ok-soft:#163222; --bad:#f19a9a; --bad-soft:#3a1b1b; --wait:#f0cf73; --wait-soft:#352b10;
}}
*{box-sizing:border-box}
body{margin:0;background:var(--bg);color:var(--ink);font:15px/1.5 system-ui,-apple-system,"Segoe UI",Roboto,sans-serif}
.sr-only{position:absolute;width:1px;height:1px;overflow:hidden;clip:rect(0 0 0 0);white-space:nowrap}
.skip{position:absolute;left:8px;top:-60px;background:var(--accent);color:var(--accent-ink);padding:8px 12px;border-radius:6px;z-index:10}
.skip:focus{top:8px}
:focus-visible{outline:3px solid var(--accent);outline-offset:2px}
header{display:flex;justify-content:space-between;align-items:center;gap:16px;padding:16px 24px;border-bottom:1px solid var(--line);background:var(--panel);flex-wrap:wrap}
header h1{font-size:18px;margin:0}
header .who{color:var(--muted);font-size:13px;overflow-wrap:anywhere}
main{max-width:1320px;margin:0 auto;padding:24px 16px;display:grid;grid-template-columns:minmax(0,7fr) minmax(0,4fr);gap:24px;align-items:start}
@media (max-width:980px){main{grid-template-columns:1fr}}
section{background:var(--panel);border:1px solid var(--line);border-radius:var(--radius);padding:20px;margin-bottom:24px}
h2{font-size:16px;margin:0}
h3{font-size:14px;margin:0 0 8px}
.hint{color:var(--muted);font-size:13px;margin:4px 0 16px}
.sec-head{display:flex;justify-content:space-between;align-items:center;gap:12px;flex-wrap:wrap}
.savebar{display:flex;align-items:center;gap:12px;flex-wrap:wrap}
.savebar .state{font-size:13px;color:var(--muted)}
.savebar .state.dirty{color:var(--wait);font-weight:600}
label{display:block;font-weight:600;font-size:13px;margin:12px 0 6px}
input[type=text],input[type=search],input[type=url],select{width:100%;min-height:44px;padding:9px 11px;border:1px solid var(--field);border-radius:8px;background:var(--bg);color:var(--ink);font:inherit}
.inline{display:flex;gap:8px}
.inline input{flex:1;min-width:0}
button{font:600 14px system-ui,sans-serif;min-height:44px;padding:0 16px;border-radius:8px;cursor:pointer;border:1px solid var(--field);background:var(--panel);color:var(--ink)}
button.primary{background:var(--accent);color:var(--accent-ink);border-color:var(--accent)}
button:disabled{opacity:.55;cursor:not-allowed}
button.link{border:0;background:none;color:var(--accent);padding:0 6px;min-height:32px;text-decoration:underline}
.check{display:flex;gap:8px;align-items:flex-start;font-weight:400;font-size:14px}
.check input{margin-top:4px;width:18px;height:18px}
details{border:1px solid var(--line);border-radius:8px;padding:0 14px;margin-top:12px}
details[open]{padding-bottom:14px}
summary{cursor:pointer;font-weight:600;min-height:44px;display:flex;align-items:center}
.grid2{display:grid;grid-template-columns:1fr 1fr;gap:0 12px}
@media (max-width:560px){.grid2{grid-template-columns:1fr}}
.msg{margin-top:12px;font-size:14px;padding:10px 12px;border-radius:8px}
.msg:empty{display:none}
.msg.err{background:var(--bad-soft);color:var(--bad)}
.msg.ok{background:var(--ok-soft);color:var(--ok)}
.results{list-style:none;margin:12px 0 0;padding:0;max-height:440px;overflow:auto;border-radius:8px}
.results:empty{display:none}
.results li,.stations li{display:grid;grid-template-columns:48px minmax(0,1fr) auto;gap:12px;align-items:center;padding:10px 4px;border-bottom:1px solid var(--line)}
.logo{width:48px;height:48px;border-radius:8px;object-fit:cover;background:var(--bg);display:flex;align-items:center;justify-content:center;font-weight:700;color:#fff;font-size:17px}
.name{font-weight:600;overflow-wrap:anywhere}
.meta{color:var(--muted);font-size:13px;overflow-wrap:anywhere}
.actions{display:flex;gap:8px;flex-wrap:wrap;justify-content:flex-end}
.tag{font-size:12px;font-weight:600;padding:1px 8px;border-radius:999px;background:var(--wait-soft);color:var(--wait)}
.stations{list-style:none;margin:8px 0 0;padding:0}
.stations .fields{display:grid;grid-template-columns:minmax(0,2fr) minmax(0,1.3fr) minmax(0,1fr);gap:8px}
@media (max-width:700px){.stations .fields{grid-template-columns:1fr}}
.stations .fields input{min-height:40px;padding:6px 9px}
.stations .url{font:12px ui-monospace,SFMono-Regular,Menlo,monospace;color:var(--muted);margin-top:4px;overflow-wrap:anywhere}
.empty{color:var(--muted);font-size:14px;padding:16px 0}
.job{border-bottom:1px solid var(--line);padding:12px 0}
.job:last-child{border-bottom:0}
.job .top{display:flex;justify-content:space-between;gap:12px;align-items:baseline;flex-wrap:wrap}
.job .detail{font-size:13px;margin-top:4px;overflow-wrap:anywhere}
.job .actions{justify-content:flex-start;margin-top:6px;font-size:14px}
.job a,.hist a{color:var(--accent)}
code{font:12px ui-monospace,SFMono-Regular,Menlo,monospace;background:var(--bg);padding:1px 4px;border-radius:4px;overflow-wrap:anywhere}
.pill{font-size:12px;font-weight:600;padding:2px 9px;border-radius:999px;white-space:nowrap}
.pill.queued,.pill.building{background:var(--wait-soft);color:var(--wait)}
.pill.succeeded{background:var(--ok-soft);color:var(--ok)}
.pill.failed{background:var(--bad-soft);color:var(--bad)}
.hist{list-style:none;margin:0;padding:0;font-size:13px}
.hist li{padding:8px 0;border-bottom:1px solid var(--line)}
.hist li:last-child{border-bottom:0}
.hist .who{color:var(--muted)}
`;

// WHAT: The menu at the top of both pages (Radio, Podcasts), with the current page marked
//       for screen readers.
export function navHtml(current) {
  const link = (href, label, key) =>
    `<a href="${href}"${current === key ? ' aria-current="page"' : ""} style="padding:8px 14px;border-radius:8px;text-decoration:none;font-weight:600;${current === key ? "background:var(--accent);color:var(--accent-ink)" : "color:var(--accent)"}">${label}</a>`;
  return `<nav aria-label="Builders" style="display:flex;gap:6px">${link("/", "Radio stations", "radio")}${link("/podcasts", "Podcasts", "podcasts")}</nav>`;
}

// WHAT: Build the radio page for one signed-in person.
// HOW:  The page's sections, top to bottom: the saved station list, ways to add stations
//       (directory search, by hand, from a file), building an app, recent builds, and the
//       change history.
export function renderPage({ user, defaultAppName }) {
  return `<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Radio Station List and Builds</title>
<style>
${PAGE_STYLE}</style>
</head>
<body>
<a class="skip" href="#stations-h">Skip to the station list</a>
<header>
  <div style="display:flex;align-items:center;gap:20px;flex-wrap:wrap"><h1>Radio Station List and Builds</h1>${navHtml("radio")}</div>
  <div class="who">Signed in as ${esc(user.email)}</div>
</header>
<div id="announce" class="sr-only" aria-live="polite"></div>
<audio id="player" preload="none"></audio>
<main>
  <div>
    <section aria-labelledby="stations-h">
      <div class="sec-head">
        <h2 id="stations-h" tabindex="-1">Approved stations <span id="count" class="meta"></span></h2>
        <div class="savebar">
          <span id="saveState" class="state" role="status">Loading&hellip;</span>
          <button id="discard" type="button" hidden>Discard changes</button>
          <button id="save" class="primary" type="button" disabled>Save list</button>
        </div>
      </div>
      <p class="hint">Only these stations go into the app. Changes take effect on the tablets after you save, build, and push the new APK through the MDM.</p>

      <form id="searchForm" role="search" aria-label="Find stations to add">
        <label for="q">Find stations to add</label>
        <div class="inline">
          <input id="q" type="search" autocomplete="off" placeholder="Name, genre or city: jazz, gospel, Detroit, noticias">
          <button type="submit">Search</button>
        </div>
      </form>
      <p class="hint" style="margin-bottom:0">Searches the free Radio Browser directory. Use Listen to check a station before adding it.</p>
      <div id="searchMsg" class="msg" role="status"></div>
      <ul id="results" class="results" aria-label="Search results"></ul>

      <details>
        <summary>Add a station by its stream link</summary>
        <form id="manualForm">
          <div class="grid2">
            <div><label for="mName">Station name</label><input id="mName" type="text" required maxlength="120"></div>
            <div><label for="mUrl">Stream link</label><input id="mUrl" type="url" required placeholder="https://..." maxlength="2000"></div>
            <div><label for="mGenre">Genre (optional)</label><input id="mGenre" type="text" maxlength="120" placeholder="Jazz, Blues"></div>
            <div><label for="mLang">Language (optional)</label><input id="mLang" type="text" maxlength="60" placeholder="English"></div>
          </div>
          <label for="mLogo">Logo link (optional)</label><input id="mLogo" type="url" maxlength="2000" placeholder="https://.../logo.png">
          <div style="margin-top:12px;display:flex;gap:8px;flex-wrap:wrap">
            <button type="button" id="mListen" aria-pressed="false">Listen</button>
            <button type="submit" class="primary">Add to list</button>
          </div>
        </form>
      </details>

      <details>
        <summary>Import stations from a file</summary>
        <p class="hint">CSV, M3U / M3U8, PLS, or a .txt file of Radio Browser station IDs. Imported stations are added to the list below; nothing is saved until you press Save list.</p>
        <label for="importFile">Choose a file</label>
        <input id="importFile" type="file" accept=".csv,.m3u,.m3u8,.pls,.txt,.ids">
      </details>
      <div id="addMsg" class="msg" role="status"></div>

      <label for="filter" style="margin-top:24px">Filter the list below</label>
      <input id="filter" type="search" autocomplete="off" placeholder="Type to narrow the list">
      <ul id="list" class="stations" aria-labelledby="stations-h"></ul>
    </section>
  </div>

  <div>
    <section aria-labelledby="build-h">
      <h2 id="build-h">Build the app</h2>
      <p class="hint" id="buildInfo">Builds use the saved station list.</p>
      <form id="buildForm">
        <label for="appName">App name on the tablet</label>
        <input type="text" id="appName" maxlength="40" value="${esc(defaultAppName)}">
        <label for="versionName">Version label</label>
        <input type="text" id="versionName" maxlength="20" placeholder="defaults to today's date">
        <label for="note">Note for the build log (optional)</label>
        <input type="text" id="note" maxlength="200" placeholder="e.g. added two Spanish-language stations">
        <label class="check"><input type="checkbox" id="showNowPlaying" checked> Show the song or show title the station broadcasts</label>
        <button class="primary" id="build" type="submit" style="width:100%;margin-top:16px" disabled>Build APK from saved list</button>
        <div id="buildMsg" class="msg" role="status"></div>
      </form>
    </section>

    <section aria-labelledby="jobs-h">
      <h2 id="jobs-h">Recent builds</h2>
      <p class="hint">About 5 to 8 minutes each. Every APK is signed with the same key and numbered higher than the last, so the MDM installs it as an update.</p>
      <div id="jobs"><p class="empty">Loading&hellip;</p></div>
    </section>

    <section aria-labelledby="hist-h">
      <h2 id="hist-h">Change history</h2>
      <p class="hint">Every saved change to the station list.</p>
      <ul id="history" class="hist"></ul>
    </section>
  </div>
</main>
<script src="/app.js"></script>
</body>
</html>`;
}
