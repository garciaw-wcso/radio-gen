// ============================================================================
// FILE: app/src/main/java/org/washtenaw/sheriff/radio/HostAllowlist.kt
// Copyright (c) 2026 Washtenaw County Sheriff's Office. See the file LICENSE.
// SPDX-License-Identifier: BSD-3-Clause
// STATUS: Has been run on a tablet.
//
// WHAT IS THIS FILE?
//   The lock on the network. Every connection the player makes is checked
//   against the list of site names the approved stations use. A connection
//   to any other site is refused before it is opened.
//
// WHY DOES IT EXIST?
//   A station's address can pass the listener on to other addresses (a
//   "redirect"), and some streams are made of many small files fetched one
//   after another. Checking only the address the user tapped would miss
//   those. This file checks every one.
//
// WHAT HAPPENS IF IT IS REMOVED OR BROKEN?
//   The app would not build, because PlaybackService.kt uses it. If its
//   check were weakened, a station's server could send the player to a
//   site nobody approved.
//
// WORKS WITH:
//   Whitelist.kt         supplies the list of approved site names.
//   PlaybackService.kt   installs the check on every connection.
//   RadioViewModel.kt    turns a refusal into a plain message.
//
// NEVER CHANGE WITHOUT REVIEW:
//   The function "allows" and both lines in "intercept" that refuse.
//   docs/DESIGN.md explains how the protections fit together.
// ============================================================================
package org.washtenaw.sheriff.radio

import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

// WHAT: The list of approved site names, with a way to ask "is this name on it?"
// HOW:  An entry is either an exact name ("stream.example.org") or a wildcard
//       ("*.example.org"). A wildcard matches the name itself and anything ending in it,
//       such as "a.example.org". Capital letters are ignored.
class HostAllowlist(hosts: List<String>) {
    private val exact: Set<String> = hosts.filterNot { it.startsWith("*.") }.map { it.lowercase() }.toSet()
    private val suffixes: List<String> = hosts.filter { it.startsWith("*.") }.map { it.substring(2).lowercase() }

    // WHAT: Answer whether one site name is approved.
    // HOW:  Lower-case the name and drop a trailing dot (some addresses are written with
    //       one). Then look for an exact match, or a wildcard the name ends with.
    fun allows(host: String): Boolean {
        val h = host.lowercase().trimEnd('.')
        return h in exact || suffixes.any { h == it || h.endsWith(".$it") }
    }
}

// WHAT: The error raised when a connection is refused.
// WHY:  It has its own type so the rest of the app can tell "refused by the lock" apart
//       from "the network is down", and never retries a refusal.
class BlockedHostException(host: String) :
    IOException("Blocked: $host is not on this app's station whitelist")

// WHAT: The piece that sits in the path of every connection and applies the list.
// HOW:  OkHttp (the networking library) lets an app install an "interceptor": code that
//       sees each request before it is sent. This one refuses anything that is not a web
//       address, and anything whose site name is not approved. Otherwise it lets the
//       request continue.
class AllowlistInterceptor(private val allowlist: HostAllowlist) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val url = chain.request().url
        if (!url.isHttps && url.scheme != "http") throw BlockedHostException(url.host)
        if (!allowlist.allows(url.host)) throw BlockedHostException(url.host)
        return chain.proceed(chain.request())
    }
}
