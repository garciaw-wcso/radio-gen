// ============================================================================
// FILE: podcast/src/main/java/org/washtenaw/sheriff/podcasts/CrashLog.kt
// Copyright (c) 2026 Washtenaw County Sheriff's Office. See the file LICENSE.
// SPDX-License-Identifier: BSD-3-Clause
// STATUS: Has been run on a tablet. It reported the app's first start-up
//         fault.
//
// WHAT IS THIS FILE?
//   A note-taker for crashes. If the app stops unexpectedly, this saves
//   what went wrong. The next time the app opens, that note is shown once
//   so it can be copied or photographed.
//
// WHY DOES IT EXIST?
//   Android hides crash details unless a developer's cable is attached. On
//   a managed tablet that is rarely possible. This makes a crash something
//   that can be reported.
//
// WHAT IS SAVED
//   Only the error: the app's version, the tablet's make and model, the
//   Android version, and the list of code locations that led to the crash.
//   Nothing about the user or what was playing. It is kept in the app's
//   private storage, is never sent anywhere, and is deleted as soon as it
//   has been shown.
//
// WHAT HAPPENS IF IT IS REMOVED OR BROKEN?
//   The app still works. A crash would simply close the app with no
//   explanation.
// ============================================================================
package org.washtenaw.sheriff.podcasts

import android.app.Application
import android.content.Context
import android.os.Build
import java.io.File

// WHAT: The two actions: start watching for crashes, and hand over the last crash's note.
object CrashLog {
    private const val FILE = "last_crash.txt"

    // WHAT: Start watching for crashes.
    // HOW:  Android lets an app name a function to run when any part of it fails with an
    //       error nobody handled. Ours writes the note (cut off at 30,000 characters) and
    //       then calls whatever was there before, so Android still closes the app as usual.
    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                val text = buildString {
                    append("Version ").append(BuildConfig.VERSION_NAME).append(" (").append(BuildConfig.VERSION_CODE).append(")\n")
                    append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                    append(", Android ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")\n")
                    append("Thread: ").append(thread.name).append("\n\n")
                    append(error.stackTraceToString())
                }
                File(app.filesDir, FILE).writeText(text.take(30_000))
            }
            previous?.uncaughtException(thread, error)
        }
    }

    // WHAT: Return the last crash's note and delete it, or return nothing if there was no
    //       crash.
    fun take(context: Context): String? {
        val f = File(context.filesDir, FILE)
        if (!f.exists()) return null
        return runCatching { f.readText() }.getOrNull().also { f.delete() }
    }
}

// WHAT: The very first code Android runs in the app (named in the manifest). Its only job
//       is to start the crash watcher before anything else can fail.
class CrashCatchingApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
    }
}
