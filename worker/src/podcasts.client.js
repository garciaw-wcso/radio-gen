// ============================================================================
// FILE: worker/src/podcasts.client.js
// Copyright (c) 2026 Washtenaw County Sheriff's Office. See the file LICENSE.
// SPDX-License-Identifier: BSD-3-Clause
// STATUS: In use. The import and export tools have been tested in a
//         simulated browser, NOT YET CONFIRMED ON THE LIVE SITE.
//
// WHAT IS THIS FILE?
//   The script behind the podcast page. It runs in the visitor's browser.
//   It shows the show list, lets shows be found, previewed, added and
//   removed, imports and exports the list, saves it, and starts builds.
//
// HOW DOES IT RUN?
//   This file is sent to the visitor's browser exactly as written and runs
//   there. It is plain JavaScript with no build step, so what is in this
//   file is what runs. Everything is wrapped in one function so that none
//   of its names can clash with anything else on the page.
//
// THE IDEA TO HOLD ON TO
//   There are two copies of the list. "saved" is what the server has.
//   "working" is what is on screen. Nothing reaches the server until Save
//   is pressed. A build always uses the saved list, and so does the relay:
//   a show is live on the tablets only once it has been saved.
//
// WHAT HAPPENS IF IT IS REMOVED OR BROKEN?
//   The podcast page would load but none of its buttons would work.
//
// WORKS WITH:
//   podcasts.page.js    the page this script operates on.
//   podcasts.js         the server side it talks to (addresses beginning /api/podcasts).
//
// NEVER CHANGE WITHOUT REVIEW:
//   - "esc", and its use wherever text is placed into the page.
//   - Import only ever adds to the working copy. It must not save by
//     itself.
//   - Do not add event handlers written inside HTML. The page's security
//     policy forbids them.
// ============================================================================
(function () {
  "use strict";
  // WHAT: A short name for "find the element on the page that matches this description".
  var $ = function (s) { return document.querySelector(s); };
  // WHAT: Make a value safe to place inside the page.
  var esc = function (s) {
    return String(s == null ? "" : s).replace(/[&<>"']/g, function (c) {
      return { "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c];
    });
  };
  // WHAT: The background colors for shows with no cover.
  var TILE = ["#2F5D8A", "#7A4A2E", "#3C6E4F", "#6B3F72", "#806016", "#2E6E73"];
  // WHAT: The pieces of information kept for each show.
  var FIELDS = ["name", "feed_url", "author", "genre", "language", "image_url", "thumb_url"];

  // WHAT: The two copies of the list (see the top of the file), the last search's results,
  //       the show in the preview box, which episode is playing, and the last show removed
  //       (so it can be put back).
  var saved = { version: 0, shows: [] };
  var working = [];
  var results = [];
  var previewed = null;     // the show shown in the preview box
  var playingUrl = null;
  var lastRemoved = null;

  // WHAT: Have a screen reader speak a message.
  function announce(t) { var a = $("#announce"); a.textContent = ""; setTimeout(function () { a.textContent = t; }, 50); }
  // WHAT: Show a message in one of the page's message areas, styled as plain, success or
  //       error.
  function setMsg(sel, kind, text) { var m = $(sel); m.className = "msg " + (kind || ""); m.textContent = text || ""; }
  // WHAT: What makes two entries the same show: the feed address.
  function keyOf(u) { return String(u || "").trim(); }
  // WHAT: Whether a feed address is already on the list.
  function onList(u) { var k = keyOf(u); return working.some(function (s) { return keyOf(s.feed_url) === k; }); }
  // WHAT: A show with exactly the expected fields, all as text.
  function normalize(s) { var o = {}; FIELDS.forEach(function (f) { o[f] = s[f] == null ? "" : String(s[f]); }); return o; }
  // WHAT: Whether the list on screen differs from the saved one.
  function isDirty() { return JSON.stringify(working) !== JSON.stringify(saved.shows.map(normalize)); }
  // WHAT: Up to two initials from a show's name.
  function initials(n) {
    var w = String(n).split(/[^\p{L}\p{N}]+/u).filter(Boolean).slice(0, 2);
    return w.map(function (x) { return x[0].toUpperCase(); }).join("") || "♪";
  }
  // WHAT: Pick one of the six colors for a name, always the same color for the same name.
  function tileColor(n) { var h = 0; for (var i = 0; i < n.length; i++) h = (h * 31 + n.charCodeAt(i)) >>> 0; return TILE[h % TILE.length]; }
  // WHAT: The picture for a show: its cover, fetched through our own site (/api/logo), or a
  //       colored square with initials.
  function artHtml(s) {
    var src = s.thumb_url || s.image_url;
    var fb = '<span class="logo" aria-hidden="true" style="background:' + tileColor(s.name) + '">' + esc(initials(s.name)) + "</span>";
    if (!src) return fb;
    return '<img class="logo" alt="" data-fallback="' + esc(initials(s.name)) + '" data-color="' + tileColor(s.name) +
      '" src="/api/logo?url=' + encodeURIComponent(src) + '" loading="lazy">';
  }
  // WHAT: When a cover fails to load, swap in the initials.
  document.addEventListener("error", function (e) {
    var img = e.target;
    if (!img || img.tagName !== "IMG" || !img.dataset.fallback) return;
    var span = document.createElement("span");
    span.className = "logo"; span.setAttribute("aria-hidden", "true");
    span.style.background = img.dataset.color; span.textContent = img.dataset.fallback;
    img.replaceWith(span);
  }, true);
  // WHAT: A length in seconds written as "42 min" or "1 hr 5 min", and two ways of writing
  //       a date.
  function fmtDur(sec) { if (!sec) return ""; var m = Math.round(sec / 60); return m >= 60 ? Math.floor(m / 60) + " hr " + (m % 60) + " min" : m + " min"; }
  function fmtDate(d) { return d ? new Date(d).toLocaleDateString([], { dateStyle: "medium" }) : ""; }
  function fmt(d) { return new Date(d).toLocaleString([], { dateStyle: "medium", timeStyle: "short" }); }

  // WHAT: Call the server and return its answer, or raise an error carrying the server's
  //       own message.
  async function api(path, opts) {
    var r = await fetch(path, opts);
    var body = null;
    try { body = await r.json(); } catch (e) { /* empty */ }
    if (!r.ok) throw new Error((body && body.error) || ("Request failed (" + r.status + ")"));
    return body;
  }

  // ---------------------------------------------------------------- listen to an episode

  // WHAT: The page's one hidden sound player, used to listen to an episode before adding a
  //       show.
  var player = $("#player");
  // WHAT: Stop the episode and reset its button.
  function stopAudio() {
    player.pause(); player.removeAttribute("src"); player.load(); playingUrl = null;
    document.querySelectorAll("[data-listen]").forEach(function (b) { b.setAttribute("aria-pressed", "false"); b.textContent = "Listen"; });
  }
  // WHAT: Start or stop listening to an episode.
  function toggleAudio(url, btn, label) {
    if (playingUrl === url) { stopAudio(); announce("Stopped"); return; }
    stopAudio();
    playingUrl = url;
    player.src = /^https:\/\//i.test(url) ? url : "/api/preview?url=" + encodeURIComponent(url);
    btn.setAttribute("aria-pressed", "true"); btn.textContent = "Stop";
    announce("Playing " + label);
    player.play().catch(function () {});
  }
  // WHAT: If an episode cannot play here, say so.
  player.addEventListener("error", function () {
    if (!playingUrl) return;
    var u = playingUrl;
    // Some hosts refuse browser playback directly; retry through the page's own server once.
    if (player.src.indexOf("/api/preview") < 0) { player.src = "/api/preview?url=" + encodeURIComponent(u); player.play().catch(function () {}); return; }
    stopAudio(); announce("Couldn't play that episode here.");
  });

  // ---------------------------------------------------------------- preview

  // WHAT: Read a show's feed (through the server) and show what is in it: details, number
  //       of episodes, how many have video, and the newest episodes with Listen buttons,
  //       plus an "Add this show" button.
  async function showPreview(base) {
    var box = $("#preview");
    box.innerHTML = '<p class="meta">Reading the feed…</p>';
    try {
      var p = await api("/api/podcasts/preview?url=" + encodeURIComponent(base.feed_url));
      previewed = normalize({
        name: base.name || p.name, feed_url: base.feed_url, author: base.author || p.author,
        genre: base.genre || p.genre, language: base.language || languageName(p.language),
        image_url: p.image_url || base.image_url, thumb_url: base.thumb_url || ""
      });
      var age = p.newest ? Math.round((Date.now() - Date.parse(p.newest)) / 86400000) : null;
      box.innerHTML =
        '<div style="display:flex;gap:12px;align-items:center">' + artHtml(previewed) +
        '<div><h3>' + esc(previewed.name) + "</h3>" +
        '<div class="meta">' + esc([previewed.author, previewed.genre, previewed.language].filter(Boolean).join(" · ")) + "</div>" +
        '<div class="meta">' + p.episodeCount + " episodes" +
          (p.videoCount ? " · " + (p.videoCount === p.episodeCount ? "all" : p.videoCount) + " with video" +
            (p.videoHeights && p.videoHeights.length ? " (" + p.videoHeights.slice(0, 4).map(function (h) { return h + "p"; }).join(", ") + ")" : "") : "") +
          (age != null ? " · newest " + (age <= 1 ? "today or yesterday" : age + " days ago") : "") + "</div>" +
        (p.explicit ? ' <span class="tag">Marked explicit by the show</span>' : "") +
        (age != null && age > 180 ? ' <span class="tag">No new episodes in 6+ months</span>' : "") +
        "</div></div>" +
        (p.description ? '<p class="desc">' + esc(p.description) + "</p>" : "") +
        "<ol>" + p.episodes.map(function (e) {
          return "<li><span><span class=\"name\">" + esc(e.title) + '</span><br><span class="meta">' + esc([fmtDate(e.published), fmtDur(e.duration)].filter(Boolean).join(" · ")) + "</span></span>" +
            '<button type="button" data-listen data-url="' + esc(e.audio_url) + '" aria-pressed="false" aria-label="Listen to ' + esc(e.title) + '">Listen</button></li>';
        }).join("") + "</ol>" +
        '<div style="margin-top:12px;display:flex;gap:8px;flex-wrap:wrap">' +
        (onList(previewed.feed_url)
          ? '<button type="button" disabled>Already on the list</button>'
          : '<button type="button" class="primary" id="addPreviewed">Add to list</button>') +
        '<button type="button" id="closePreview">Close preview</button></div>';
      announce("Preview of " + previewed.name + " loaded");
    } catch (err) {
      previewed = null;
      box.innerHTML = '<p class="msg err" style="margin:0">' + esc(err.message) + "</p>";
      announce(err.message);
    }
  }
  // WHAT: Turn a language code such as "en" or "es-MX" into a word such as "English" or
  //       "Spanish".
  function languageName(code) {
    var c = String(code || "").toLowerCase().split("-")[0];
    return { en: "English", es: "Spanish", zh: "Chinese", ar: "Arabic", he: "Hebrew", fr: "French", vi: "Vietnamese", pt: "Portuguese" }[c] || "";
  }
  // WHAT: Handle the buttons inside the preview box.
  $("#preview").addEventListener("click", function (e) {
    var b = e.target.closest("button"); if (!b) return;
    if (b.dataset.listen !== undefined) toggleAudio(b.dataset.url, b, b.getAttribute("aria-label").replace(/^Listen to /, ""));
    if (b.id === "closePreview") { stopAudio(); $("#preview").innerHTML = ""; previewed = null; }
    if (b.id === "addPreviewed" && previewed) {
      addShow(previewed);
      b.outerHTML = '<button type="button" disabled>Added</button>';
    }
  });

  // ---------------------------------------------------------------- list

  // WHAT: Draw the list of shows, each with its fields and a Remove button.
  function renderList() {
    var f = $("#filter").value.trim().toLowerCase();
    $("#list").innerHTML = working.map(function (s, i) {
      var hay = (s.name + " " + s.author + " " + s.genre + " " + s.language).toLowerCase();
      var n = esc(s.name || "show " + (i + 1));
      return '<li data-i="' + i + '"' + (f && hay.indexOf(f) < 0 ? " hidden" : "") + ">" + artHtml(s) +
        '<div><div class="fields">' +
        '<input type="text" data-f="name" maxlength="120" value="' + esc(s.name) + '" aria-label="Name of ' + n + '">' +
        '<input type="text" data-f="genre" maxlength="120" value="' + esc(s.genre) + '" aria-label="Topic of ' + n + '" placeholder="Topic">' +
        '<input type="text" data-f="language" maxlength="60" value="' + esc(s.language) + '" aria-label="Language of ' + n + '" placeholder="Language">' +
        '</div><div class="url">' + esc(s.author ? s.author + " · " : "") + esc(s.feed_url) + "</div></div>" +
        '<div class="actions">' +
        '<button type="button" data-act="preview" aria-label="Preview ' + n + '">Preview</button>' +
        '<button type="button" data-act="remove" aria-label="Remove ' + n + '">Remove</button>' +
        "</div></li>";
    }).join("") || '<li class="empty" style="display:block">No shows yet. Search above to add some.</li>';
    $("#count").textContent = "(" + working.length + ")";
    updateState();
  }

  // WHAT: Keep the Save, Discard and Build buttons and their messages in step with whether
  //       there are unsaved changes.
  function updateState() {
    var dirty = isDirty();
    var st = $("#saveState");
    st.textContent = dirty ? "Unsaved changes" : (saved.version ? "Saved, version " + saved.version : "Nothing saved yet");
    st.className = "state" + (dirty ? " dirty" : "");
    $("#save").disabled = !dirty;
    $("#discard").hidden = !dirty;
    $("#build").disabled = dirty || !saved.shows.length;
    $("#buildInfo").textContent = dirty
      ? "Save the list before building. Builds always use the saved list."
      : saved.shows.length ? "Builds use the saved list: version " + saved.version + ", " + saved.shows.length + " shows." : "Add and save at least one show to build.";
  }

  // WHAT: Add one show to the working copy, unless it is already there.
  function addShow(s) {
    if (onList(s.feed_url)) { setMsg("#addMsg", "err", s.name + " is already on the list."); return false; }
    working.push(normalize(s));
    renderList(); renderResults();
    setMsg("#addMsg", "ok", "Added " + s.name + ". Remember to save.");
    announce("Added " + s.name);
    return true;
  }

  // WHAT: When a field in the list is edited, update the working copy.
  $("#list").addEventListener("input", function (e) {
    var li = e.target.closest("li[data-i]"); var f = e.target.dataset.f;
    if (!li || !f) return;
    working[Number(li.dataset.i)][f] = e.target.value; updateState();
  });
  // WHAT: Handle the Remove button, offer Undo, and move keyboard focus to the next show.
  $("#list").addEventListener("click", function (e) {
    var b = e.target.closest("button[data-act]"); if (!b) return;
    var i = Number(b.closest("li").dataset.i); var s = working[i];
    if (b.dataset.act === "preview") { showPreview(s); $("#preview").scrollIntoView({ block: "nearest" }); }
    if (b.dataset.act === "remove") {
      lastRemoved = { show: s, index: i };
      working.splice(i, 1); renderList();
      var m = $("#addMsg"); m.className = "msg ok";
      m.innerHTML = "Removed " + esc(s.name) + '. <button type="button" class="link" id="undo">Undo</button>';
      announce("Removed " + s.name + ". Undo is available after the list.");
      var next = $('#list li[data-i="' + Math.min(i, working.length - 1) + '"] button[data-act="remove"]');
      (next || $("#shows-h")).focus();
    }
  });
  // WHAT: Undo: put the last removed show back where it was.
  $("#addMsg").addEventListener("click", function (e) {
    if (e.target.id !== "undo" || !lastRemoved) return;
    working.splice(lastRemoved.index, 0, lastRemoved.show);
    var n = lastRemoved.show.name; lastRemoved = null;
    renderList(); setMsg("#addMsg", "ok", "Put back " + n + "."); announce("Put back " + n);
  });
  // WHAT: The "filter this list" box.
  $("#filter").addEventListener("input", function () {
    var f = this.value.trim().toLowerCase(); var shown = 0;
    document.querySelectorAll("#list li[data-i]").forEach(function (li) {
      var s = working[Number(li.dataset.i)];
      var ok = !f || (s.name + " " + s.author + " " + s.genre + " " + s.language).toLowerCase().indexOf(f) >= 0;
      li.hidden = !ok; if (ok) shown++;
    });
    announce(shown + " of " + working.length + " shows shown");
  });
  // WHAT: Throw away unsaved changes and go back to the saved list.
  $("#discard").addEventListener("click", function () {
    if (!confirm("Discard your unsaved changes?")) return;
    working = saved.shows.map(normalize); renderList(); setMsg("#addMsg", "", ""); announce("Changes discarded");
  });
  // WHAT: Save the working copy to the server. If someone else has saved in the meantime
  //       the server refuses, and the message says to reload.
  $("#save").addEventListener("click", async function () {
    if (working.some(function (s) { return !s.name.trim(); })) { setMsg("#addMsg", "err", "Every show needs a name."); return; }
    this.disabled = true; $("#saveState").textContent = "Saving…";
    try {
      var r = await api("/api/podcasts", { method: "PUT", headers: { "content-type": "application/json" }, body: JSON.stringify({ baseVersion: saved.version, shows: working }) });
      saved = { version: r.version, shows: r.shows }; working = saved.shows.map(normalize);
      if (r.log) renderHistory(r.log);
      renderList(); setMsg("#addMsg", "ok", "Saved as version " + saved.version + "."); announce("Saved as version " + saved.version);
    } catch (err) { setMsg("#addMsg", "err", err.message); announce(err.message); updateState(); }
  });
  // WHAT: Warn before leaving the page with unsaved changes.
  window.addEventListener("beforeunload", function (e) { if (isDirty()) { e.preventDefault(); e.returnValue = ""; } });

  // ---------------------------------------------------------------- search

  // WHAT: Draw the directory search results, each with Preview and Add buttons.
  function renderResults() {
    $("#results").innerHTML = results.map(function (s, i) {
      var meta = [s.author, s.genre, s.episodes ? s.episodes + " episodes" : ""].filter(Boolean).join(" · ");
      var n = esc(s.name);
      var already = onList(s.feed_url);
      return '<li data-r="' + i + '">' + artHtml(s) +
        '<div><div class="name">' + n + '</div><div class="meta">' + esc(meta) + "</div>" +
        (s.explicit ? ' <span class="tag">Marked explicit</span>' : "") + "</div>" +
        '<div class="actions"><button type="button" data-act="preview" aria-label="Preview ' + n + '">Preview</button>' +
        (already ? '<button type="button" disabled aria-label="' + n + ' is on the list">On list</button>'
                 : '<button type="button" class="primary" data-act="add" aria-label="Add ' + n + '">Add</button>') +
        "</div></li>";
    }).join("");
  }
  // WHAT: Run a search of the Podcast Index.
  $("#searchForm").addEventListener("submit", async function (e) {
    e.preventDefault();
    var q = $("#q").value.trim();
    if (q.length < 2) { setMsg("#searchMsg", "err", "Type at least two letters."); return; }
    setMsg("#searchMsg", "", "Searching…");
    try {
      results = await api("/api/podcasts/search?q=" + encodeURIComponent(q));
      renderResults();
      setMsg("#searchMsg", results.length ? "" : "err", results.length
        ? results.length + (results.length === 1 ? " show" : " shows") + " found for “" + q + "”."
        : "No shows found for “" + q + "”.");
    } catch (err) { results = []; renderResults(); setMsg("#searchMsg", "err", err.message); }
  });
  // WHAT: Handle Preview and Add in the search results.
  $("#results").addEventListener("click", function (e) {
    var b = e.target.closest("button[data-act]"); if (!b) return;
    var s = results[Number(b.closest("li").dataset.r)];
    if (b.dataset.act === "preview") { showPreview(s); $("#preview").scrollIntoView({ block: "nearest" }); }
    if (b.dataset.act === "add") addShow(s);
  });
  // WHAT: Preview a show from a feed address typed or pasted by hand.
  $("#feedForm").addEventListener("submit", function (e) {
    e.preventDefault();
    var u = $("#feedUrl").value.trim();
    if (!/^https?:\/\/\S+$/i.test(u)) { setMsg("#addMsg", "err", "The feed link must start with http:// or https://."); return; }
    showPreview({ feed_url: u, name: "" });
  });

  // ---------------------------------------------------------------- import (CSV / OPML)

  // WHAT: The most shows one import file may contain.
  var MAX_IMPORT = 300;
  // WHAT: Other headings people use for our columns, so a file with "rss" or "url" or
  //       "title" as a heading still imports.
  var ALIAS = {
    feed_url: ["feed_url", "feed", "rss", "rss_url", "rss_feed", "feed_link", "rss_link", "url", "xmlurl"],
    name: ["name", "title", "podcast", "show", "show_name", "podcast_name"],
    genre: ["genre", "topic", "topics", "category", "categories"],
    language: ["language", "lang"],
    author: ["author", "publisher", "creator", "network"],
  };

  // WHAT: Read CSV text into rows, coping with quoted values that contain commas or line
  //       breaks.
  function parseCsv(text) {
    var rows = [], row = [], cell = "", q = false;
    for (var i = 0; i < text.length; i++) {
      var c = text[i];
      if (q) {
        if (c === '"') { if (text[i + 1] === '"') { cell += '"'; i++; } else q = false; }
        else cell += c;
      } else if (c === '"') q = true;
      else if (c === ",") { row.push(cell); cell = ""; }
      else if (c === "\n" || c === "\r") {
        if (c === "\r" && text[i + 1] === "\n") i++;
        row.push(cell); rows.push(row); row = []; cell = "";
      } else cell += c;
    }
    if (cell || row.length) { row.push(cell); rows.push(row); }
    return rows.filter(function (r) { return r.some(function (x) { return x.trim(); }); });
  }

  // WHAT: Turn a CSV file into shows.
  // HOW:  The first row is read as headings. There must be a column for the feed address.
  //       Other columns are optional.
  function fromCsv(text) {
    var rows = parseCsv(text.replace(/^﻿/, ""));
    if (!rows.length) throw new Error("The file is empty.");
    var head = rows.shift().map(function (h) { return h.trim().toLowerCase().replace(/[\s-]+/g, "_"); });
    var col = {};
    Object.keys(ALIAS).forEach(function (k) {
      col[k] = head.findIndex(function (h) { return ALIAS[k].indexOf(h) >= 0; });
    });
    if (col.feed_url < 0) throw new Error("The CSV needs a column of feed links, headed feed_url (or rss, feed, url). Download the template to see the layout.");
    return rows.map(function (r) {
      var o = {};
      Object.keys(col).forEach(function (k) { o[k] = col[k] >= 0 ? (r[col[k]] || "").trim() : ""; });
      return o;
    });
  }

  // WHAT: Turn an OPML file into shows. OPML is the list format podcast apps use to export
  //       subscriptions.
  function fromOpml(text) {
    var doc = new DOMParser().parseFromString(text, "text/xml");
    if (doc.querySelector("parsererror")) throw new Error("That OPML file isn't readable.");
    return Array.prototype.map.call(doc.querySelectorAll("outline[xmlUrl], outline[xmlurl]"), function (o) {
      return {
        feed_url: (o.getAttribute("xmlUrl") || o.getAttribute("xmlurl") || "").trim(),
        name: (o.getAttribute("text") || o.getAttribute("title") || "").trim(),
        genre: (o.getAttribute("category") || "").replace(/^\//, "").trim(),
        language: (o.getAttribute("language") || "").trim(),
        author: "",
      };
    });
  }

  // WHAT: The shows from the file being imported, each with the result of its check.
  var importRows = [];

  // WHAT: Download a small example CSV with the right headings and two sample rows.
  $("#templateBtn").addEventListener("click", function () {
    download("podcast-list-template.csv", "text/csv",
      "feed_url,name,genre,language\r\n" +
      "https://feeds.npr.org/510289/podcast.xml,Planet Money,\"Money, Business\",English\r\n" +
      "https://feeds.megaphone.fm/nationalaeronauticsandspaceadministration1776343825,Houston We Have a Podcast,Science,English\r\n");
  });

  // WHAT: Import shows from a chosen file.
  // HOW:  1. Read the file as OPML or CSV. 2. Drop repeats, and mark shows already on the
  //       list and addresses that are not web addresses. 3. Check every remaining feed
  //       through the server, four at a time, showing progress. 4. Show the results for
  //       review.
  // WHY:  Nothing is added at this point. A person looks at the results and chooses.
  //       Addresses that are wrong, or that lead to a web page instead of a feed, are
  //       caught here.
  $("#importFile").addEventListener("change", async function () {
    var f = this.files[0]; if (!f) return;
    this.value = "";
    $("#importReview").innerHTML = "";
    if (f.size > 2 * 1024 * 1024) { setMsg("#importStatus", "err", "That file is larger than 2 MB."); return; }
    var text = await f.text();
    var rows;
    try {
      rows = /\.(opml|xml)$/i.test(f.name) || /^\s*<\?xml|<opml/i.test(text.slice(0, 200)) ? fromOpml(text) : fromCsv(text);
    } catch (err) { setMsg("#importStatus", "err", err.message); announce(err.message); return; }

    // Clean up and drop duplicates before checking anything.
    var seen = {}, list = [];
    rows.forEach(function (r) {
      var u = keyOf(r.feed_url);
      if (!u) return;
      if (seen[u]) return;
      seen[u] = true;
      list.push({ src: r, status: onList(u) ? "dup" : (/^https?:\/\//i.test(u) ? "pending" : "bad"), reason: /^https?:\/\//i.test(u) ? "" : "Not a web link" });
    });
    if (!list.length) { setMsg("#importStatus", "err", "No feed links found in " + f.name + "."); return; }
    if (list.length > MAX_IMPORT) { setMsg("#importStatus", "err", "That file has " + list.length + " shows; import at most " + MAX_IMPORT + " at a time."); return; }
    importRows = list;

    var todo = list.filter(function (x) { return x.status === "pending"; });
    var total = todo.length, done = 0;
    setMsg("#importStatus", "", "Checking " + todo.length + " feeds…");
    async function worker() {
      while (todo.length) {
        var it = todo.shift();
        try {
          var p = await api("/api/podcasts/preview?url=" + encodeURIComponent(it.src.feed_url));
          var age = p.newest ? Math.round((Date.now() - Date.parse(p.newest)) / 86400000) : null;
          it.preview = p;
          it.status = "ok";
          it.reason = p.episodeCount + " episodes" +
          (p.videoCount ? " · " + (p.videoCount === p.episodeCount ? "all" : p.videoCount) + " with video" +
            (p.videoHeights && p.videoHeights.length ? " (" + p.videoHeights.slice(0, 4).map(function (h) { return h + "p"; }).join(", ") + ")" : "") : "") +
          (age != null ? " · newest " + (age <= 1 ? "in the last day" : age + " days ago") : "") +
            (age != null && age > 180 ? " · inactive 6+ months" : "") + (p.explicit ? " · marked explicit" : "");
        } catch (err) { it.status = "fail"; it.reason = err.message; }
        done++;
        setMsg("#importStatus", "", "Checked " + done + " of " + total + " feeds\u2026");
      }
    }
    var workers = [];
    for (var w = 0; w < 4; w++) workers.push(worker());
    await Promise.all(workers);
    renderImport();
  });

  // WHAT: Draw the review table: one row per show with its status (Ready, Not a working
  //       feed and why, Not a web link, Already on the list). Only Ready rows can be
  //       ticked.
  function renderImport() {
    var ok = importRows.filter(function (x) { return x.status === "ok"; }).length;
    var fail = importRows.filter(function (x) { return x.status === "fail" || x.status === "bad"; }).length;
    var dup = importRows.filter(function (x) { return x.status === "dup"; }).length;
    var summary = ok + " ready to add" + (fail ? ", " + fail + " not working" : "") + (dup ? ", " + dup + " already on the list" : "") + ".";
    setMsg("#importStatus", ok ? "ok" : "err", "Check finished: " + summary);
    announce("Import check finished. " + summary);
    // WHAT: The words shown for each build state.
    var LABEL = { ok: "Ready", fail: "Not a working feed", bad: "Not a web link", dup: "Already on the list" };
    $("#importReview").innerHTML =
      '<table style="width:100%;border-collapse:collapse;margin-top:10px;font-size:14px"><caption class="sr-only">Import review</caption>' +
      '<thead><tr><th scope="col" style="text-align:left;padding:6px">Add</th><th scope="col" style="text-align:left;padding:6px">Show</th><th scope="col" style="text-align:left;padding:6px">Result</th></tr></thead><tbody>' +
      importRows.map(function (x, i) {
        var name = x.src.name || (x.preview && x.preview.name) || x.src.feed_url;
        var can = x.status === "ok";
        return '<tr style="border-top:1px solid var(--line)"><td style="padding:6px;vertical-align:top">' +
          '<input type="checkbox" data-imp="' + i + '"' + (can ? " checked" : " disabled") + ' aria-label="Add ' + esc(name) + '" style="width:20px;height:20px"></td>' +
          '<td style="padding:6px;vertical-align:top"><div class="name">' + esc(name) + '</div><div class="url">' + esc(x.src.feed_url) + "</div></td>" +
          '<td style="padding:6px;vertical-align:top"><strong>' + LABEL[x.status] + '</strong><div class="meta">' + esc(x.reason || "") + "</div></td></tr>";
      }).join("") + "</tbody></table>" +
      (ok ? '<div style="margin-top:12px;display:flex;gap:8px;flex-wrap:wrap"><button type="button" class="primary" id="importAdd">Add selected shows</button>' +
            '<button type="button" id="importCancel">Cancel</button></div>' : '<button type="button" id="importCancel" style="margin-top:12px">Close</button>');
  }

  // WHAT: Handle "Add selected shows" and "Cancel" under the review table.
  // HOW:  Ticked shows go into the working copy. Values from the file win over values read
  //       from the feed. Save is still needed afterwards.
  $("#importReview").addEventListener("click", function (e) {
    if (e.target.id === "importCancel") { importRows = []; $("#importReview").innerHTML = ""; setMsg("#importStatus", "", ""); return; }
    if (e.target.id !== "importAdd") return;
    var added = 0;
    document.querySelectorAll("#importReview input[data-imp]:checked").forEach(function (cb) {
      var x = importRows[Number(cb.dataset.imp)];
      var p = x.preview || {};
      if (onList(x.src.feed_url)) return;
      working.push(normalize({
        name: x.src.name || p.name || x.src.feed_url,
        feed_url: x.src.feed_url,
        author: x.src.author || p.author || "",
        genre: x.src.genre || p.genre || "",
        language: x.src.language || languageName(p.language) || "",
        image_url: p.image_url || "",
        thumb_url: "",
      }));
      added++;
    });
    importRows = []; $("#importReview").innerHTML = "";
    renderList(); renderResults();
    var t = "Added " + added + (added === 1 ? " show" : " shows") + " from the file. Review the list, then press Save list.";
    setMsg("#importStatus", "ok", t); setMsg("#addMsg", "ok", t); announce(t);
  });

  // ---------------------------------------------------------------- export (share or back up)

  // WHAT: Hand the visitor a file made in the browser.
  function download(name, type, text) {
    var a = document.createElement("a");
    a.href = URL.createObjectURL(new Blob([text], { type: type + ";charset=utf-8" }));
    a.download = name;
    document.body.appendChild(a); a.click();
    setTimeout(function () { URL.revokeObjectURL(a.href); a.remove(); }, 1000);
  }
  // WHAT: Three small helpers for export: write a value safely into CSV, write a value
  //       safely into OPML, and name the file with the list's version and today's date.
  function csvCell(v) { var s = String(v == null ? "" : v); return /[",\r\n]/.test(s) ? '"' + s.replace(/"/g, '""') + '"' : s; }
  function xmlAttr(v) { return String(v == null ? "" : v).replace(/[&<>"]/g, function (c) { return { "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" }[c]; }); }
  function exportName(ext) { return "podcast-list-v" + saved.version + "-" + new Date().toISOString().slice(0, 10) + "." + ext; }

  // WHAT: Export the SAVED list as a CSV file, with a note if there are unsaved changes
  //       that are not included.
  // WHY:  Another site can import this file as a starting list. The two lists are separate
  //       from then on.
  $("#exportCsv").addEventListener("click", function () {
    if (!saved.shows.length) { setMsg("#addMsg", "err", "Nothing saved to export yet."); return; }
    if (isDirty()) setMsg("#addMsg", "", "Note: you have unsaved changes; the export contains the saved list (version " + saved.version + ").");
    var cols = ["feed_url", "name", "author", "genre", "language", "image_url"];
    download(exportName("csv"), "text/csv",
      [cols.join(",")].concat(saved.shows.map(function (s) { return cols.map(function (c) { return csvCell(s[c]); }).join(","); })).join("\r\n") + "\r\n");
  });
  // WHAT: Export the saved list as OPML, which podcast apps can read.
  $("#exportOpml").addEventListener("click", function () {
    if (!saved.shows.length) { setMsg("#addMsg", "err", "Nothing saved to export yet."); return; }
    if (isDirty()) setMsg("#addMsg", "", "Note: you have unsaved changes; the export contains the saved list (version " + saved.version + ").");
    var body = saved.shows.map(function (s) {
      return '    <outline type="rss" text="' + xmlAttr(s.name) + '" title="' + xmlAttr(s.name) + '" xmlUrl="' + xmlAttr(s.feed_url) + '"' +
        (s.genre ? ' category="' + xmlAttr(s.genre) + '"' : "") + (s.language ? ' language="' + xmlAttr(s.language) + '"' : "") + " />";
    }).join("\n");
    download(exportName("opml"), "text/x-opml",
      '<?xml version="1.0" encoding="UTF-8"?>\n<opml version="2.0">\n  <head>\n    <title>Approved podcast list, version ' + saved.version + "</title>\n" +
      "    <dateCreated>" + new Date().toUTCString() + "</dateCreated>\n  </head>\n  <body>\n" + body + "\n  </body>\n</opml>\n");
  });

  // ---------------------------------------------------------------- build, jobs, history

  // WHAT: Start a build of the saved list with the settings typed into the form, including
  //       the video size.
  $("#buildForm").addEventListener("submit", async function (e) {
    e.preventDefault();
    if (isDirty()) { setMsg("#buildMsg", "err", "Save the list first."); return; }
    $("#build").disabled = true; setMsg("#buildMsg", "", "Starting the build…");
    try {
      var job = await api("/api/jobs/from-podcasts", { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({
        appName: $("#appName").value, versionName: $("#versionName").value, note: $("#note").value,
        videoMaxHeight: Number($("#videoMaxHeight").value), listVersion: saved.version }) });
      setMsg("#buildMsg", "ok", "Build " + job.versionName + " (#" + job.versionCode + ") started from list version " + job.listVersion + ".");
      announce("Build started"); loadJobs();
    } catch (err) { setMsg("#buildMsg", "err", err.message); }
    updateState();
  });

  var LABEL = { queued: "Queued", building: "Building", succeeded: "Ready", failed: "Failed" };
  // WHAT: Fetch and draw the recent builds. Podcast builds show their video setting.
  async function loadJobs() {
    try {
      var jobs = await api("/api/jobs");
      if (!jobs.length) { $("#jobs").innerHTML = '<p class="empty">No builds yet.</p>'; return; }
      $("#jobs").innerHTML = jobs.map(function (j) {
        var links = [];
        if (j.status === "succeeded") links.push('<a href="/api/jobs/' + j.id + '/apk">Download APK</a>');
        if (j.status === "succeeded" || j.status === "failed") links.push('<a href="/api/jobs/' + j.id + '/report" target="_blank" rel="noopener">Build report</a>');
        if (j.runUrl) links.push('<a href="' + esc(j.runUrl) + '" target="_blank" rel="noopener">Build log</a>');
        return '<div class="job"><div class="top"><span class="name">' + esc(j.appName) + " " + esc(j.versionName) +
          ' <span class="meta">#' + j.versionCode + " · " + (j.kind === "podcast" ? "Podcasts" : "Radio") + "</span></span>" +
          '<span class="pill ' + esc(j.status) + '">' + (LABEL[j.status] || esc(j.status)) + "</span></div>" +
          '<div class="meta">' + fmt(j.createdAt) + " · " + esc(j.createdBy) + (j.listVersion ? " · list version " + j.listVersion : "") +
          (j.kind === "podcast" ? " · " + (j.videoMaxHeight ? "video up to " + j.videoMaxHeight + "p" : "audio only") : "") + "</div>" +
          (j.note ? '<div class="detail">' + esc(j.note) + "</div>" : "") +
          (j.message ? '<div class="detail">' + esc(j.message) + "</div>" : "") +
          (j.sha256 ? '<div class="detail">APK SHA-256 <code>' + esc(j.sha256) + "</code></div>" : "") +
          (links.length ? '<div class="actions">' + links.join(" ") + "</div>" : "") + "</div>";
      }).join("");
    } catch (err) { $("#jobs").innerHTML = '<p class="empty">Could not load builds.</p>'; }
  }
  // WHAT: Draw the change history: who saved which version, and what was added, removed and
  //       edited.
  function renderHistory(log) {
    $("#history").innerHTML = log.length ? log.map(function (h) {
      var parts = [];
      if (h.added.length) parts.push("Added " + h.added.map(esc).join(", "));
      if (h.removed.length) parts.push("Removed " + h.removed.map(esc).join(", "));
      if (h.edited.length) parts.push("Edited " + h.edited.map(esc).join(", "));
      return "<li><strong>Version " + h.version + '</strong> <span class="who">' + fmt(h.at) + " · " + esc(h.by) + "</span><br>" + parts.join(". ") + "</li>";
    }).join("") : '<li class="empty">No changes saved yet.</li>';
  }

  // WHAT: Start the page: load the saved list and the builds, then refresh the builds every
  //       15 seconds while the page is visible.
  async function init() {
    try {
      var r = await api("/api/podcasts");
      saved = { version: r.version, shows: r.shows }; working = saved.shows.map(normalize);
      renderHistory(r.log || []); renderList();
    } catch (err) { $("#saveState").textContent = "Couldn't load the podcast list: " + err.message; }
    loadJobs();
    setInterval(function () { if (!document.hidden) loadJobs(); }, 15000);
  }
  init();
})();
