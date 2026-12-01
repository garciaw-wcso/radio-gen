// ============================================================================
// FILE: podcast/src/main/java/org/washtenaw/sheriff/podcasts/Data.kt
// Copyright (c) 2026 Washtenaw County Sheriff's Office. See the file LICENSE.
// SPDX-License-Identifier: BSD-3-Clause
// STATUS: Has been started on a tablet. Video playback is written and
//         compiles but has NOT YET BEEN RUN ON A TABLET.
//
// WHAT IS THIS FILE?
//   The app's information, in three parts.
//   1. The approved shows, packed into the app when it is built.
//   2. The connection to the relay, which supplies each show's
//      episodes and the audio or video itself.
//   3. The listening history: where each episode was left off.
//
// WHY DOES IT MATTER?
//   Part 2 holds the app's network lock. The app can contact exactly one
//   server, the relay, and only over an encrypted connection. Podcast
//   publishers and the tracking services many of them use never see a
//   tablet. They see only the relay.
//   Part 3 is kept only on the tablet. Nothing in this file, or anywhere
//   in the app, sends listening history to the relay or to anyone else.
//
// WHAT HAPPENS IF IT IS REMOVED OR BROKEN?
//   The app could not start.
//
// WORKS WITH:
//   generator/build_podcasts.py   writes the show list (podcasts.json) at build time.
//   worker/src/relay.js           the relay this file talks to.
//   PlaybackService.kt            plays through the same locked connection.
//   PodcastViewModel.kt           asks this file for shows, episodes and history.
//
// NEVER CHANGE WITHOUT REVIEW:
//   - The class RelayOnly and both lines that install it ("guard").
//   - Do not add any way to load shows from anywhere but the packed
//     file.
//   - Do not add any code that sends listening history off the device.
//     docs/DESIGN.md explains how the protections fit together.
// ============================================================================
package org.washtenaw.sheriff.podcasts

import android.content.Context
import android.content.SharedPreferences
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.concurrent.TimeUnit

// ------------------------------------------------------------------ approved shows (baked into the APK)

// WHAT: Everything the app knows about one show. "id" is a 16-character code worked out
//       from the show's feed address. "cover" is the path of a picture packed in the app,
//       or nothing.
data class Show(
    val id: String,
    val name: String,
    val author: String,
    val description: String,
    val genre: String,
    val language: String,
    val cover: String?,
) {
    // WHAT: The show's topics as a list. The file stores them as one piece of text
    //       separated by commas.
    val topics: List<String> = genre.split(",").map { it.trim() }.filter { it.isNotEmpty() }
}

// WHAT: The approved shows, as packed into this app by generator/build_podcasts.py.
// WHY:  There is deliberately no code that adds a show while the app runs.
class ShowList private constructor(val shows: List<Show>) {
    private val byId = shows.associateBy { it.id }
    // WHAT: Find a show by its ID, or nothing if the ID is not on the list.
    fun show(id: String?): Show? = id?.let { byId[it] }

    // WHAT: The topics offered as filters: the 16 most common, in alphabetical order.
    val topics: List<String> by lazy {
        val all = shows.flatMap { it.topics }
        all.groupingBy { it.lowercase() }.eachCount().entries.sortedByDescending { it.value }.take(16)
            .map { (k, _) -> all.first { it.lowercase() == k } }.sortedBy { it.lowercase() }
    }

    companion object {
        // WHAT: Give every part of the app the same single copy of the list. The file is
        //       read once, the first time anything asks.
        @Volatile private var instance: ShowList? = null
        fun get(context: Context): ShowList = instance ?: synchronized(this) {
            instance ?: load(context.applicationContext).also { instance = it }
        }

        // WHAT: Read podcasts.json from inside the app and turn it into shows.
        // HOW:  The file is JSON, a common text format for structured data. "schema" is the
        //       format's version number. If it is not 1, this app does not understand the
        //       file and stops.
        private fun load(context: Context): ShowList {
            val root = JSONObject(context.assets.open("podcasts.json").bufferedReader().use { it.readText() })
            check(root.getInt("schema") == 1) { "Unsupported show list schema" }
            val arr = root.getJSONArray("shows")
            return ShowList((0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Show(
                    id = o.getString("id"),
                    name = o.getString("name"),
                    author = o.optString("author"),
                    description = o.optString("description"),
                    genre = o.optString("genre"),
                    language = o.optString("language"),
                    cover = if (o.isNull("cover")) null else o.optString("cover").ifBlank { null },
                )
            })
        }
    }
}

// ------------------------------------------------------------------ episodes (from the relay)

// WHAT: One episode as the relay describes it: title, date, length in seconds, description,
//       and whether a video version exists.
// NOTE: There is no address here. The app never learns where an episode's file really
//       lives. It asks the relay for "this episode of this show" and the relay fetches it.
data class Episode(
    val showId: String,
    val id: String,
    val title: String,
    val published: Instant?,
    val durationSec: Int,
    val description: String,
    /** The feed has a video version of this episode (shown only when the build allows video). */
    val video: Boolean = false,
) {
    // WHAT: The name the app uses for an episode everywhere: the show's ID, a slash, and
    //       the episode's ID.
    val key: String get() = "$showId/$id"
}

// WHAT: The error raised when a connection to anything other than the relay is refused.
class BlockedHostException(host: String) : IOException("Blocked: $host is not this app's podcast relay")

// WHAT: The network lock. Sits in the path of every connection the app makes.
// HOW:  A request is refused unless it is encrypted (https) AND goes to the relay's exact
//       site name. Requests that pass get the app's key added, which the relay requires. It
//       is installed twice (see "guard" below), so every step of a redirect is checked too.
private class RelayOnly(private val host: String, private val key: String) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val url = chain.request().url
        if (!url.isHttps || !url.host.equals(host, ignoreCase = true)) throw BlockedHostException(url.host)
        return chain.proceed(chain.request().newBuilder().header("X-App-Key", key).build())
    }
}

// WHAT: The app's connection to the relay.
// HOW:  "base" is the relay's address, written in at build time. "configured" is false when
//       the app was built without an address or key. Then nothing is fetched and a plain
//       message is shown.
class Relay private constructor(context: Context) {
    val base: String = BuildConfig.RELAY_URL
    val configured: Boolean = base.startsWith("https://") && BuildConfig.RELAY_KEY.isNotEmpty()
    private val cacheDir = File(context.cacheDir, "episodes").apply { mkdirs() }

    // WHAT: The one network client in the app. The player uses it too.
    // HOW:  "addInterceptor" checks the address asked for. "addNetworkInterceptor" checks
    //       every address actually contacted. Nothing is saved to disk by the client itself
    //       ("cache(null)").
    val http: OkHttpClient = run {
        val host = runCatching { java.net.URI(base).host }.getOrNull().orEmpty()
        val guard = RelayOnly(host, BuildConfig.RELAY_KEY)
        OkHttpClient.Builder()
            .addInterceptor(guard)
            .addNetworkInterceptor(guard)
            .cache(null)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    // WHAT: The relay address for an episode's sound or picture.
    // HOW:  The "v" at the end is this build's video limit. The relay chooses which version
    //       to send: audio when the limit is 0, otherwise the best video that fits. See
    //       pickMedia in worker/src/feed.js.
    fun mediaUrl(showId: String, episodeId: String) =
        "$base/v1/shows/$showId/episodes/$episodeId/media?v=${BuildConfig.VIDEO_MAX_HEIGHT}"

    // WHAT: The episode list saved from the last successful fetch for a show.
    // WHY:  So the app still shows episodes during a short network outage.
    fun cached(showId: String): List<Episode>? =
        runCatching { parse(showId, File(cacheDir, "$showId.json").readText()) }.getOrNull()

    // WHAT: Ask the relay for a show's current episodes, and save a copy for next time.
    // NOTE: This waits for the network, so it must not be called from the part of the app
    //       that draws the screen. PodcastViewModel.kt calls it in the background.
    fun fetch(showId: String): List<Episode> {
        if (!configured) throw IOException("This app wasn't built with the podcast relay address.")
        val req = Request.Builder().url("$base/v1/shows/$showId/episodes").build()
        http.newCall(req).execute().use { res ->
            val body = res.body?.string().orEmpty()
            if (!res.isSuccessful) {
                val msg = runCatching { JSONObject(body).optString("error") }.getOrNull().orEmpty()
                throw IOException(msg.ifBlank { "The podcast server answered with an error (${res.code})." })
            }
            val list = parse(showId, body)
            runCatching { File(cacheDir, "$showId.json").writeText(body) }
            return list
        }
    }

    // WHAT: Turn the relay's answer into a list of episodes, dropping any repeated ID.
    private fun parse(showId: String, body: String): List<Episode> {
        val arr: JSONArray = JSONObject(body).getJSONArray("episodes")
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Episode(
                showId = showId,
                id = o.getString("id"),
                title = o.optString("title", "Untitled episode"),
                published = o.optString("published").takeIf { it.isNotBlank() && it != "null" }
                    ?.let { runCatching { Instant.parse(it) }.getOrNull() },
                durationSec = o.optInt("duration", 0),
                description = o.optString("description"),
                video = o.optBoolean("video", false),
            )
        }.distinctBy { it.id }
    }

    companion object {
        // WHAT: Give every part of the app the same single connection.
        @Volatile private var instance: Relay? = null
        fun get(context: Context): Relay = instance ?: synchronized(this) {
            instance ?: Relay(context.applicationContext).also { instance = it }
        }
    }
}

// ------------------------------------------------------------------ listening progress (this tablet only)

// WHAT: What is remembered about one episode: how far in the listener was, how long the
//       episode is, whether it has been finished, and when this was last saved (so "In
//       progress" can list the most recent first).
data class Progress(
    val key: String,
    val showId: String,
    val title: String,
    val positionMs: Long,
    val durationMs: Long,
    val played: Boolean,
    val updatedAt: Long,
) {
    // WHAT: Started but not finished. The first 15 seconds do not count as started.
    val inProgress: Boolean get() = !played && positionMs > 15_000
    // WHAT: How much has been heard, from 0 (none) to 1 (all), for drawing the progress
    //       bar.
    val fraction: Float get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
}

// WHAT: The listening history, kept in this app's private storage on this tablet.
// WHY:  It lets a listener pick up where they stopped. It is never sent to the relay or
//       anywhere else, and "Clear my listening history" erases all of it.
class ProgressStore(context: Context) {
    // WHAT: Android's simple private storage for an app's settings, used here under the
    //       name "listening".
    val prefs: SharedPreferences = context.applicationContext.getSharedPreferences("listening", Context.MODE_PRIVATE)

    // WHAT: What is remembered about one episode, if anything.
    fun get(key: String): Progress? = prefs.getString("p:$key", null)?.let { decode(key, it) }

    // WHAT: Everything remembered, for every episode.
    fun all(): List<Progress> = prefs.all.mapNotNull { (k, v) ->
        if (k.startsWith("p:") && v is String) decode(k.removePrefix("p:"), v) else null
    }

    // WHAT: Episodes started but not finished, most recent first.
    fun inProgress(): List<Progress> = all().filter { it.inProgress }.sortedByDescending { it.updatedAt }

    // WHAT: Remember the place in an episode.
    // HOW:  Reaching the last two minutes (or the last tenth of a short episode) counts as
    //       finished, because endings are usually credits and closing music. A finished
    //       episode's place is set back to the start. An episode already marked played
    //       stays marked if it is only restarted.
    fun save(key: String, showId: String, title: String, positionMs: Long, durationMs: Long) {
        val old = get(key)
        // Near the end counts as finished (credits, ads, closing music): the last two minutes,
        // or the last tenth of a short episode.
        val tail = minOf(120_000L, durationMs / 10)
        val finished = durationMs > 0 && positionMs >= durationMs - tail
        val played = finished || (old?.played == true && positionMs < 15_000)
        write(key, showId, title, if (finished) 0 else positionMs, durationMs, played)
    }

    // WHAT: Mark an episode as finished.
    fun markPlayed(key: String, showId: String, title: String, durationMs: Long) =
        write(key, showId, title, 0, durationMs, true)

    // WHAT: Store one episode's record as a short piece of JSON text.
    private fun write(key: String, showId: String, title: String, pos: Long, dur: Long, played: Boolean) {
        val o = JSONObject().put("s", showId).put("t", title).put("p", pos).put("d", dur)
            .put("x", played).put("u", System.currentTimeMillis())
        prefs.edit().putString("p:$key", o.toString()).apply()
    }

    // WHAT: The chosen playback speed, remembered between sessions.
    var speed: Float
        get() = prefs.getFloat("speed", 1f)
        set(v) { prefs.edit().putFloat("speed", v).apply() }

    // WHAT: Erase every saved place, every played mark and the chosen speed on this tablet.
    fun clear() = prefs.edit().clear().apply()

    // WHAT: Read one stored record back. A record that cannot be read is ignored.
    private fun decode(key: String, raw: String): Progress? = runCatching {
        val o = JSONObject(raw)
        Progress(key, o.getString("s"), o.optString("t"), o.optLong("p"), o.optLong("d"), o.optBoolean("x"), o.optLong("u"))
    }.getOrNull()
}
