// ============================================================================
// FILE: app/src/main/java/org/washtenaw/sheriff/radio/Whitelist.kt
// Copyright (c) 2026 Washtenaw County Sheriff's Office. See the file LICENSE.
// SPDX-License-Identifier: BSD-3-Clause
// STATUS: Has been run on a tablet.
//
// WHAT IS THIS FILE?
//   Reads the approved station list that is packed inside the app, and
//   describes what one station is.
//
// WHY DOES IT EXIST?
//   The list is fixed when the app is built. This file is the only place
//   the app learns about stations. It has no way to add one while running.
//   That is on purpose: changing the list means building and installing a
//   new version of the app.
//
// WHAT HAPPENS IF IT IS REMOVED OR BROKEN?
//   The app could not start, because every other part asks this file for
//   the stations.
//
// WORKS WITH:
//   generator/build_whitelist.py   writes the list (whitelist.json) at build time.
//   HostAllowlist.kt               uses the approved site names.
//   PlaybackService.kt             looks stations up by ID.
//
// NEVER CHANGE WITHOUT REVIEW:
//   Do not add any way to load stations from anywhere but the packed file.
// ============================================================================
package org.washtenaw.sheriff.radio

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import org.json.JSONObject

// WHAT: Everything the app knows about one station.
// HOW:  "id" is a short code that never changes for that station. "kind" is "hls" for
//       streams delivered as many small files, otherwise an ordinary stream. "logo" is the
//       path of a picture packed in the app, or nothing.
data class Station(
    val id: String,
    val name: String,
    val url: String,
    val kind: String,
    val genre: String,
    val country: String,
    val language: String,
    val logo: String?,
) {
    // WHAT: The station's genres as a list. The file stores them as one piece of text
    //       separated by commas.
    val genres: List<String> = genre.split(",").map { it.trim() }.filter { it.isNotEmpty() }

    // WHAT: Describe this station in the form the player library expects.
    // HOW:  The address always comes from the packed list. The logo is read from inside the
    //       app ("asset:///"), so no picture is ever fetched from the internet.
    fun toMediaItem(): MediaItem = MediaItem.Builder()
        .setMediaId(id)
        .setUri(url)
        .apply { if (kind == "hls") setMimeType(MimeTypes.APPLICATION_M3U8) }
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setStation(name)
                .setTitle(name)
                .setArtist(genres.firstOrNull())
                .setIsPlayable(true)
                .setIsBrowsable(false)
                .apply { logo?.let { setArtworkUri(Uri.parse("asset:///$it")) } }
                .build()
        )
        .build()
}

// WHAT: The whole station list as packed into this app by generator/build_whitelist.py.
// WHY:  There is deliberately no code that adds stations while the app runs.
class Whitelist private constructor(
    val stations: List<Station>,
    val allowedHosts: List<String>,
    val generatedAt: String,
) {
    private val byId = stations.associateBy { it.id }

    // WHAT: Find a station by its ID, or nothing if the ID is not on the list.
    fun station(id: String?): Station? = id?.let { byId[it] }

    // WHAT: The genres offered as filters: the 24 most common, in alphabetical order.
    // HOW:  Count how many stations carry each genre (ignoring capital letters), keep the
    //       most common, and show each with a capital first letter.
    val genres: List<String> by lazy {
        // Offer the most common genres as filter chips, listed alphabetically.
        val all = stations.flatMap { it.genres }
        all.groupingBy { it.lowercase() }.eachCount()
            .entries.sortedByDescending { it.value }
            .take(MAX_GENRE_FILTERS)
            .map { (key, _) -> all.first { it.lowercase() == key }.replaceFirstChar { it.titlecase() } }
            .sortedBy { it.lowercase() }
    }

    companion object {
        private const val MAX_GENRE_FILTERS = 24

        @Volatile private var instance: Whitelist? = null

        // WHAT: Give every part of the app the same single copy of the list.
        // HOW:  The file is read once, the first time anything asks. "synchronized" makes
        //       sure two parts asking at the same moment do not both read it.
        fun get(context: Context): Whitelist =
            instance ?: synchronized(this) {
                instance ?: load(context.applicationContext).also { instance = it }
            }

        // WHAT: Read whitelist.json from inside the app and turn it into stations.
        // HOW:  The file is JSON, a common text format for structured data. "schema" is the
        //       format's version number. If it is not 1, this app does not understand the
        //       file and stops.
        private fun load(context: Context): Whitelist {
            val text = context.assets.open("whitelist.json").bufferedReader().use { it.readText() }
            val root = JSONObject(text)
            check(root.getInt("schema") == 1) { "Unsupported whitelist schema" }
            val arr = root.getJSONArray("stations")
            val stations = (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Station(
                    id = o.getString("id"),
                    name = o.getString("name"),
                    url = o.getString("url"),
                    kind = o.optString("kind", "stream"),
                    genre = o.optString("genre"),
                    country = o.optString("country"),
                    language = o.optString("language"),
                    logo = if (o.isNull("logo")) null else o.optString("logo").ifBlank { null },
                )
            }
            val hostsJson = root.getJSONArray("allowed_hosts")
            val hosts = (0 until hostsJson.length()).map { hostsJson.getString(it).lowercase() }
            return Whitelist(stations, hosts, root.optString("generated_at"))
        }
    }
}
