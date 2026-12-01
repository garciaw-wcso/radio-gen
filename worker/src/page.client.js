// ============================================================================
// FILE: worker/src/page.client.js
// Copyright (c) 2026 Washtenaw County Sheriff's Office. See the file LICENSE.
// SPDX-License-Identifier: BSD-3-Clause
// STATUS: In use.
//
// WHAT IS THIS FILE?
//   The script behind the radio page. It runs in the visitor's browser. It
//   shows the station list, lets stations be added, edited, removed and
//   listened to, saves the list, starts builds, and keeps the list of
//   builds up to date.
//
// HOW DOES IT RUN?
//   This file is sent to the visitor's browser exactly as written and runs
//   there. It is plain JavaScript with no build step, so what is in this
//   file is what runs. Everything is wrapped in one function so that none
//   of its names can clash with anything else on the page.
//
// THE IDEA TO HOLD ON TO
//   There are two copies of the list. "saved" is what the server has.
//   "working" is what is on screen. Editing changes only "working".
//   Nothing reaches the server until Save is pressed, and a build always
//   uses the saved list, never unsaved edits.
//
// WHAT HAPPENS IF IT IS REMOVED OR BROKEN?
//   The radio page would load but none of its buttons would work.
//
// WORKS WITH:
//   page.js        the page this script operates on.
//   stations.js    the server side it talks to (addresses beginning /api/).
//
// NEVER CHANGE WITHOUT REVIEW:
//   - "esc", and its use wherever text is placed into the page.
//   - Do not add event handlers written inside HTML (such as
//     onclick="..."). The page's security policy forbids them and they
//     will silently not run.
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
  // WHAT: The background colors for stations with no logo (the same six the app uses).
  var TILE = ["#2F5D8A", "#7A4A2E", "#3C6E4F", "#6B3F72", "#806016", "#2E6E73"];
  // WHAT: The pieces of information kept for each station.
  var FIELDS = ["name", "stream_url", "genre", "country", "language", "logo_url", "radiobrowser_id", "extra_hosts"];

  // WHAT: The two copies of the list (see the top of the file), the last search's results,
  //       which station is playing as a preview, and the last station removed (so it can be
  //       put back).
  var saved = { version: 0, stations: [] };   // what the server has
  var working = [];                           // what the editor shows
  var results = [];                           // last search
  var playingKey = null;
  var lastRemoved = null;

  // ---------------------------------------------------------------- helpers

  // WHAT: Have a screen reader speak a message, by writing it into a part of the page
  //       marked for announcements.
  function announce(text) {
    var a = $("#announce"); a.textContent = ""; setTimeout(function () { a.textContent = text; }, 50);
  }
  // WHAT: Show a message in one of the page's message areas, styled as plain, success or
  //       error.
  function setMsg(sel, kind, text) { var m = $(sel); m.className = "msg " + (kind || ""); m.textContent = text || ""; }
  // WHAT: What makes two entries the same station: the stream address, ignoring capital
  //       letters and a trailing slash.
  function keyOf(url) { return String(url || "").trim().replace(/\/+$/, "").toLowerCase(); }
  // WHAT: Whether a stream address is already on the list.
  function onList(url) { var k = keyOf(url); return working.some(function (s) { return keyOf(s.stream_url) === k; }); }
  // WHAT: An empty station.
  function blank() { var o = {}; FIELDS.forEach(function (f) { o[f] = ""; }); return o; }
  // WHAT: A station with exactly the expected fields, all as text.
  function normalize(s) { var o = blank(); FIELDS.forEach(function (f) { if (s[f] != null) o[f] = String(s[f]); }); return o; }
  // WHAT: Whether the list on screen differs from the saved one.
  function isDirty() { return JSON.stringify(working) !== JSON.stringify(saved.stations.map(normalize)); }
  // WHAT: Up to two initials from a station's name.
  function initials(name) {
    var w = String(name).split(/[^\p{L}\p{N}]+/u).filter(Boolean).slice(0, 2);
    return w.map(function (x) { return x[0].toUpperCase(); }).join("") || "♪";
  }
  // WHAT: Pick one of the six colors for a name, always the same color for the same name.
  function tileColor(name) { var h = 0; for (var i = 0; i < name.length; i++) h = (h * 31 + name.charCodeAt(i)) >>> 0; return TILE[h % TILE.length]; }
  // WHAT: The picture for a station: its logo, fetched through our own site (/api/logo), or
  //       a colored square with initials.
  function logoHtml(s) {
    var fallback = '<span class="logo" aria-hidden="true" style="background:' + tileColor(s.name) + '">' + esc(initials(s.name)) + "</span>";
    if (!s.logo_url) return fallback;
    return '<img class="logo" alt="" data-fallback="' + esc(initials(s.name)) + '" data-color="' + tileColor(s.name) +
      '" src="/api/logo?url=' + encodeURIComponent(s.logo_url) + '" loading="lazy">';
  }
  // WHAT: When a logo fails to load, swap in the initials.
  document.addEventListener("error", function (e) {
    var img = e.target;
    if (!img || img.tagName !== "IMG" || !img.dataset.fallback) return;
    var span = document.createElement("span");
    span.className = "logo"; span.setAttribute("aria-hidden", "true");
    span.style.background = img.dataset.color; span.textContent = img.dataset.fallback;
    img.replaceWith(span);
  }, true);

  // WHAT: Call the server and return its answer, or raise an error carrying the server's
  //       own message.
  async function api(path, opts) {
    var r = await fetch(path, opts);
    var body = null;
    try { body = await r.json(); } catch (e) { /* empty body */ }
    if (!r.ok) throw new Error((body && body.error) || ("Request failed (" + r.status + ")"));
    return body;
  }

  // ---------------------------------------------------------------- audio preview

  // WHAT: The page's one hidden sound player, used for previews.
  var player = $("#player");
  // WHAT: Where to get a station's sound for a preview.
  // HOW:  An encrypted stream that is not a playlist can be played by the browser directly.
  //       Anything else goes through our server (/api/preview).
  function previewSrc(url) {
    var direct = /^https:\/\//i.test(url) && !/\.(pls|m3u8?)(\?|$)/i.test(url);
    return direct ? url : "/api/preview?url=" + encodeURIComponent(url);
  }
  // WHAT: Stop the preview and reset its button.
  function stopPreview() {
    player.pause(); player.removeAttribute("src"); player.load();
    playingKey = null;
    document.querySelectorAll("[data-listen]").forEach(function (b) { b.setAttribute("aria-pressed", "false"); b.textContent = "Listen"; });
  }
  // WHAT: Start or stop listening to a station, and keep the button's label and spoken
  //       state in step.
  function togglePreview(url, button, label) {
    var k = keyOf(url);
    if (playingKey === k) { stopPreview(); announce("Stopped " + label); return; }
    stopPreview();
    if (!/^https?:\/\//i.test(url)) { announce("Enter a stream link first."); return; }
    playingKey = k;
    player.src = previewSrc(url);
    if (button) { button.setAttribute("aria-pressed", "true"); button.textContent = "Stop"; }
    announce("Connecting to " + label);
    player.play().then(function () { announce("Playing " + label); }).catch(function () { /* error event handles it */ });
  }
  // WHAT: If a preview cannot play, say so. The build's station check will still test it.
  player.addEventListener("error", function () {
    if (!playingKey) return;
    stopPreview();
    announce("Couldn't play that station here. That doesn't always mean it's broken; the build checks every stream.");
    setMsg("#addMsg", "err", "Couldn't play that station in the browser. That doesn't always mean it's broken: the build checks every stream and reports any that fail.");
  });

  // ---------------------------------------------------------------- station list

  // WHAT: Draw the list of stations, each with its fields, a Listen button and a Remove
  //       button.
  function renderList() {
    var filter = $("#filter").value.trim().toLowerCase();
    var html = working.map(function (s, i) {
      var hay = (s.name + " " + s.genre + " " + s.language + " " + s.country).toLowerCase();
      var hidden = filter && hay.indexOf(filter) < 0 ? " hidden" : "";
      var n = esc(s.name || "station " + (i + 1));
      return '<li data-i="' + i + '"' + hidden + ">" + logoHtml(s) +
        '<div><div class="fields">' +
        '<input type="text" data-f="name" maxlength="120" value="' + esc(s.name) + '" aria-label="Name of ' + n + '">' +
        '<input type="text" data-f="genre" maxlength="120" value="' + esc(s.genre) + '" aria-label="Genre of ' + n + '" placeholder="Genre">' +
        '<input type="text" data-f="language" maxlength="60" value="' + esc(s.language) + '" aria-label="Language of ' + n + '" placeholder="Language">' +
        '</div><div class="url">' + esc(s.stream_url) + "</div></div>" +
        '<div class="actions">' +
        '<button type="button" data-listen data-act="listen" aria-pressed="false" aria-label="Listen to ' + n + '">Listen</button>' +
        '<button type="button" data-act="remove" aria-label="Remove ' + n + '">Remove</button>' +
        "</div></li>";
    }).join("");
    $("#list").innerHTML = html || '<li class="empty" style="display:block">No stations yet. Search above to add some.</li>';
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
    var canBuild = !dirty && saved.stations.length > 0;
    $("#build").disabled = !canBuild;
    $("#buildInfo").textContent = dirty
      ? "Save the list before building. Builds always use the saved list."
      : saved.stations.length
        ? "Builds use the saved list: version " + saved.version + ", " + saved.stations.length + " stations."
        : "Add and save at least one station to build.";
  }

  // WHAT: When a field in the list is edited, update the working copy.
  $("#list").addEventListener("input", function (e) {
    var li = e.target.closest("li[data-i]"); var f = e.target.dataset.f;
    if (!li || !f) return;
    working[Number(li.dataset.i)][f] = e.target.value;
    updateState();
  });
  // WHAT: Handle the Listen and Remove buttons in the list.
  // HOW:  After a removal an Undo link is offered, and keyboard focus moves to the next
  //       station so a keyboard user is not sent back to the top of the page.
  $("#list").addEventListener("click", function (e) {
    var b = e.target.closest("button[data-act]"); if (!b) return;
    var i = Number(b.closest("li").dataset.i); var s = working[i];
    if (b.dataset.act === "listen") togglePreview(s.stream_url, b, s.name);
    if (b.dataset.act === "remove") {
      if (playingKey === keyOf(s.stream_url)) stopPreview();
      lastRemoved = { station: s, index: i };
      working.splice(i, 1);
      renderList();
      var m = $("#addMsg");
      m.className = "msg ok";
      m.innerHTML = "Removed " + esc(s.name) + '. <button type="button" class="link" id="undo">Undo</button>';
      announce("Removed " + s.name + ". Undo is available after the list.");
      var next = $('#list li[data-i="' + Math.min(i, working.length - 1) + '"] button[data-act="remove"]');
      (next || $("#stations-h")).focus();
    }
  });
  // WHAT: Undo: put the last removed station back where it was.
  $("#addMsg").addEventListener("click", function (e) {
    if (e.target.id !== "undo" || !lastRemoved) return;
    working.splice(lastRemoved.index, 0, lastRemoved.station);
    var name = lastRemoved.station.name; lastRemoved = null;
    renderList(); setMsg("#addMsg", "ok", "Put back " + name + "."); announce("Put back " + name);
  });
  // WHAT: The "filter this list" box. Hides stations that do not match, and announces how
  //       many are shown.
  $("#filter").addEventListener("input", function () {
    var f = this.value.trim().toLowerCase(); var shown = 0;
    document.querySelectorAll("#list li[data-i]").forEach(function (li) {
      var s = working[Number(li.dataset.i)];
      var match = !f || (s.name + " " + s.genre + " " + s.language + " " + s.country).toLowerCase().indexOf(f) >= 0;
      li.hidden = !match; if (match) shown++;
    });
    announce(shown + " of " + working.length + " stations shown");
  });

  // WHAT: Add stations to the working copy, skipping any already on it, and report how many
  //       were added and skipped.
  function addStations(list, source) {
    var added = 0, dup = 0;
    list.forEach(function (raw) {
      var s = normalize(raw);
      if (!s.stream_url || !s.name) return;
      if (onList(s.stream_url)) { dup++; return; }
      working.push(s); added++;
    });
    renderList(); renderResults();
    var text = added ? "Added " + added + " station" + (added === 1 ? "" : "s") + (source ? " from " + source : "") + "." : "Nothing new to add.";
    if (dup) text += " " + dup + " already on the list.";
    if (added) text += " Remember to save.";
    setMsg("#addMsg", added ? "ok" : "err", text);
    announce(text);
    return added;
  }

  // WHAT: Throw away unsaved changes and go back to the saved list.
  $("#discard").addEventListener("click", function () {
    if (!confirm("Discard your unsaved changes?")) return;
    working = saved.stations.map(normalize); renderList(); setMsg("#addMsg", "", ""); announce("Changes discarded");
  });

  // WHAT: Save the working copy to the server.
  // HOW:  The version number the page started from is sent along. If someone else has saved
  //       in the meantime the server refuses, and the message says to reload.
  $("#save").addEventListener("click", async function () {
    var bad = working.find(function (s) { return !s.name.trim(); });
    if (bad) { setMsg("#addMsg", "err", "Every station needs a name."); return; }
    this.disabled = true; $("#saveState").textContent = "Saving…";
    try {
      var r = await api("/api/list", { method: "PUT", headers: { "content-type": "application/json" }, body: JSON.stringify({ baseVersion: saved.version, stations: working }) });
      saved = { version: r.version, stations: r.stations };
      working = saved.stations.map(normalize);
      if (r.log) renderHistory(r.log);
      renderList();
      setMsg("#addMsg", "ok", "Saved as version " + saved.version + ".");
      announce("Saved as version " + saved.version);
    } catch (err) {
      setMsg("#addMsg", "err", err.message); announce(err.message); updateState();
    }
  });

  // WHAT: Warn before leaving the page with unsaved changes.
  window.addEventListener("beforeunload", function (e) { if (isDirty()) { e.preventDefault(); e.returnValue = ""; } });

  // ---------------------------------------------------------------- search

  // WHAT: Draw the directory search results, each with Listen and Add buttons.
  function renderResults() {
    $("#results").innerHTML = results.map(function (s, i) {
      var meta = [s.country, s.language, s.genre].filter(Boolean).join(" · ");
      var tech = [s.codec, s.bitrate ? s.bitrate + " kbps" : ""].filter(Boolean).join(" ");
      var already = onList(s.stream_url);
      var n = esc(s.name);
      return '<li data-r="' + i + '">' + logoHtml(s) +
        '<div><div class="name">' + n + "</div>" +
        '<div class="meta">' + esc(meta) + (tech ? " · " + esc(tech) : "") + "</div>" +
        (s.hls ? ' <span class="tag">HLS: no preview</span>' : "") +
        (!s.secure ? ' <span class="tag">Unencrypted stream</span>' : "") +
        "</div>" +
        '<div class="actions">' +
        (s.hls ? "" : '<button type="button" data-listen data-act="listen" aria-pressed="false" aria-label="Listen to ' + n + '">Listen</button>') +
        (already
          ? '<button type="button" disabled aria-label="' + n + ' is on the list">On list</button>'
          : '<button type="button" class="primary" data-act="add" aria-label="Add ' + n + '">Add</button>') +
        "</div></li>";
    }).join("");
  }

  // WHAT: Run a directory search.
  $("#searchForm").addEventListener("submit", async function (e) {
    e.preventDefault();
    var q = $("#q").value.trim();
    if (q.length < 2) { setMsg("#searchMsg", "err", "Type at least two letters."); return; }
    setMsg("#searchMsg", "", "Searching…");
    try {
      results = await api("/api/search?q=" + encodeURIComponent(q));
      renderResults();
      var t = results.length ? results.length + (results.length === 1 ? " station" : " stations") + " found for “" + q + "”." : "No stations found for “" + q + "”. Try a genre, a city, or fewer words.";
      setMsg("#searchMsg", results.length ? "" : "err", t);
    } catch (err) { results = []; renderResults(); setMsg("#searchMsg", "err", err.message); }
  });
  // WHAT: Handle Listen and Add in the search results.
  $("#results").addEventListener("click", function (e) {
    var b = e.target.closest("button[data-act]"); if (!b) return;
    var s = results[Number(b.closest("li").dataset.r)];
    if (b.dataset.act === "listen") togglePreview(s.stream_url, b, s.name);
    if (b.dataset.act === "add") {
      addStations([s]);
      var again = $('#results li[data-r="' + b.closest("li").dataset.r + '"] button[disabled]');
      if (again) again.focus();
    }
  });

  // ---------------------------------------------------------------- manual add

  // WHAT: Listen to a stream address typed by hand, before adding it.
  $("#mListen").addEventListener("click", function () {
    togglePreview($("#mUrl").value.trim(), this, $("#mName").value.trim() || "this stream");
  });
  // WHAT: Add a station typed by hand.
  $("#manualForm").addEventListener("submit", function (e) {
    e.preventDefault();
    var url = $("#mUrl").value.trim();
    if (!/^https?:\/\/\S+$/i.test(url)) { setMsg("#addMsg", "err", "The stream link must start with http:// or https://."); $("#mUrl").focus(); return; }
    if (addStations([{ name: $("#mName").value.trim(), stream_url: url, genre: $("#mGenre").value.trim(), language: $("#mLang").value.trim(), logo_url: $("#mLogo").value.trim() }])) {
      this.reset(); $("#mName").focus();
    }
  });

  // ---------------------------------------------------------------- import

  // WHAT: Read CSV text (rows of values separated by commas) into rows, coping with quoted
  //       values that contain commas or line breaks.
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
  // WHAT: Other headings people use for our columns, so a file with "url" or "station" as a
  //       heading still imports.
  var ALIAS = { title: "name", station: "name", station_name: "name", url: "stream_url", stream: "stream_url", streamurl: "stream_url",
    logo: "logo_url", favicon: "logo_url", image: "logo_url", genres: "genre", tags: "genre", uuid: "radiobrowser_id",
    stationuuid: "radiobrowser_id", rb_id: "radiobrowser_id" };
  // WHAT: The shape of a Radio Browser station ID.
  var UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

  // WHAT: Fetch stations from the directory by their IDs.
  async function lookupIds(ids) {
    if (!ids.length) return [];
    var out = [];
    for (var i = 0; i < ids.length; i += 200) {
      var r = await api("/api/lookup?ids=" + ids.slice(i, i + 200).join(","));
      out = out.concat(r.found);
      if (r.missing.length) setMsg("#searchMsg", "err", "Not found in Radio Browser: " + r.missing.join(", "));
    }
    return out;
  }

  // WHAT: Import stations from a chosen file.
  // HOW:  Recognizes four kinds: a CSV file, a list of Radio Browser IDs, and the two
  //       common playlist formats (.m3u and .pls).
  $("#importFile").addEventListener("change", async function () {
    var f = this.files[0]; if (!f) return;
    this.value = "";
    if (f.size > 2 * 1024 * 1024) { setMsg("#addMsg", "err", "That file is larger than 2 MB."); return; }
    var ext = f.name.slice(f.name.lastIndexOf(".")).toLowerCase();
    var text = await f.text();
    try {
      var list = [], ids = [];
      if (ext === ".csv") {
        var rows = parseCsv(text.replace(/^﻿/, ""));
        var head = rows.shift().map(function (h) { h = h.trim().toLowerCase().replace(/[\s-]+/g, "_"); return ALIAS[h] || h; });
        if (head.indexOf("stream_url") < 0 && head.indexOf("radiobrowser_id") < 0) throw new Error("The CSV needs a stream_url (or url) column, or a radiobrowser_id column.");
        rows.forEach(function (r) {
          var o = {}; head.forEach(function (h, j) { o[h] = (r[j] || "").trim(); });
          if (!o.stream_url && UUID.test(o.radiobrowser_id || "")) ids.push(o.radiobrowser_id);
          else if (o.stream_url) { o.name = o.name || o.stream_url; list.push(o); }
        });
      } else if (ext === ".m3u" || ext === ".m3u8") {
        if (text.indexOf("#EXT-X-") >= 0) throw new Error("That file is a single HLS stream, not a list. Add its link with “Add a station by its stream link”.");
        var title = "";
        text.split(/\r?\n/).forEach(function (l) {
          l = l.trim();
          if (l.indexOf("#EXTINF") === 0) title = l.indexOf(",") >= 0 ? l.slice(l.indexOf(",") + 1).trim() : "";
          else if (l && l[0] !== "#") { list.push({ name: title || l, stream_url: l }); title = ""; }
        });
      } else if (ext === ".pls") {
        var files = {}, titles = {};
        text.split(/\r?\n/).forEach(function (l) {
          var m = l.trim().match(/^(file|title)(\d+)=(.*)$/i);
          if (m) (m[1].toLowerCase() === "file" ? files : titles)[m[2]] = m[3].trim();
        });
        Object.keys(files).sort(function (a, b) { return a - b; }).forEach(function (n) { list.push({ name: titles[n] || files[n], stream_url: files[n] }); });
      } else {
        text.split(/\r?\n/).forEach(function (l) { l = l.split("#")[0].trim(); if (UUID.test(l)) ids.push(l); });
      }
      if (ids.length) { setMsg("#addMsg", "", "Looking up " + ids.length + " Radio Browser IDs…"); list = list.concat(await lookupIds(ids)); }
      if (!list.length) throw new Error("No stations found in " + f.name + ".");
      addStations(list, f.name);
    } catch (err) { setMsg("#addMsg", "err", err.message); announce(err.message); }
  });

  // ---------------------------------------------------------------- build, jobs, history

  // WHAT: Start a build of the saved list with the settings typed into the form.
  $("#buildForm").addEventListener("submit", async function (e) {
    e.preventDefault();
    if (isDirty()) { setMsg("#buildMsg", "err", "Save the list first."); return; }
    $("#build").disabled = true; setMsg("#buildMsg", "", "Starting the build…");
    try {
      var job = await api("/api/jobs/from-list", { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({
        appName: $("#appName").value, versionName: $("#versionName").value, note: $("#note").value,
        showNowPlaying: $("#showNowPlaying").checked, listVersion: saved.version }) });
      setMsg("#buildMsg", "ok", "Build " + job.versionName + " (#" + job.versionCode + ") started from list version " + job.listVersion + ".");
      announce("Build started"); loadJobs();
    } catch (err) { setMsg("#buildMsg", "err", err.message); }
    updateState();
  });

  // WHAT: The words shown for each build state.
  var LABEL = { queued: "Queued", building: "Building", succeeded: "Ready", failed: "Failed" };
  // WHAT: A date and time written the way the visitor's own device writes them.
  function fmt(d) { return new Date(d).toLocaleString([], { dateStyle: "medium", timeStyle: "short" }); }

  // WHAT: Fetch and draw the recent builds, with a download link, the app's fingerprint and
  //       the report for each finished one.
  async function loadJobs() {
    try {
      var jobs = await api("/api/jobs");
      if (!jobs.length) { $("#jobs").innerHTML = '<p class="empty">No builds yet.</p>'; return; }
      $("#jobs").innerHTML = jobs.map(function (j) {
        var links = [];
        if (j.status === "succeeded") links.push('<a href="/api/jobs/' + j.id + '/apk">Download APK</a>');
        if (j.status === "succeeded" || j.status === "failed") links.push('<a href="/api/jobs/' + j.id + '/report" target="_blank" rel="noopener">Station report</a>');
        if (j.runUrl) links.push('<a href="' + esc(j.runUrl) + '" target="_blank" rel="noopener">Build log</a>');
        return '<div class="job"><div class="top"><span class="name">' + esc(j.appName) + " " + esc(j.versionName) +
          ' <span class="meta">#' + j.versionCode + "</span></span>" +
          '<span class="pill ' + esc(j.status) + '">' + (LABEL[j.status] || esc(j.status)) + "</span></div>" +
          '<div class="meta">' + fmt(j.createdAt) + " · " + esc(j.createdBy) +
          (j.listVersion ? " · list version " + j.listVersion : " · " + esc((j.files || []).join(", "))) + "</div>" +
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
      return "<li><strong>Version " + h.version + "</strong> " + '<span class="who">' + fmt(h.at) + " · " + esc(h.by) + "</span><br>" + parts.join(". ") + "</li>";
    }).join("") : '<li class="empty">No changes saved yet.</li>';
  }

  // WHAT: Start the page: load the saved list and the builds, then refresh the builds every
  //       15 seconds while the page is visible.
  async function init() {
    try {
      var r = await api("/api/list");
      saved = { version: r.version, stations: r.stations };
      working = saved.stations.map(normalize);
      renderHistory(r.log || []);
      renderList();
    } catch (err) {
      $("#saveState").textContent = "Couldn't load the station list: " + err.message;
    }
    loadJobs();
    setInterval(function () { if (!document.hidden) loadJobs(); }, 15000);
  }
  init();
})();
