// ============================================================================
// FILE: app/src/main/java/org/washtenaw/sheriff/radio/MainActivity.kt
// Copyright (c) 2026 Washtenaw County Sheriff's Office. See the file LICENSE.
// SPDX-License-Identifier: BSD-3-Clause
// STATUS: Has been run on a tablet.
//
// WHAT IS THIS FILE?
//   The starting point of the app. Android runs this when the icon is
//   tapped. It asks for permission to show the playback notification, and
//   then puts the radio screen on the display.
//
// WHAT HAPPENS IF IT IS REMOVED OR BROKEN?
//   The app would have nothing to show and could not start.
//
// WORKS WITH:
//   ui/RadioScreen.kt    draws everything the user sees.
//   RadioViewModel.kt    holds what is playing and passes on the user's taps.
//   CrashLog.kt          supplies the details of the last crash, if there was one.
// ============================================================================
package org.washtenaw.sheriff.radio

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import org.washtenaw.sheriff.radio.ui.CrashScreen
import org.washtenaw.sheriff.radio.ui.LicensesScreen
import org.washtenaw.sheriff.radio.ui.licensesOpen
import org.washtenaw.sheriff.radio.ui.RadioScreen
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import org.washtenaw.sheriff.radio.ui.RadioTheme

class MainActivity : ComponentActivity() {

    // WHAT: The holder of the screen's information. It survives the tablet being rotated,
    //       so playback details are not lost when the screen is redrawn.
    private val viewModel: RadioViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // WHAT: Ask to show the playback notification, on Android 13 and newer where apps
        //       must ask.
        // NOTE: Device management software can grant this ahead of time, so the user is
        //       never asked.
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        // WHAT: If the app crashed last time, show the details once (ui/CrashScreen.kt).
        //       Otherwise show the radio.
        val lastCrash = CrashLog.take(this)
        setContent {
            RadioTheme {
                var crash by remember { mutableStateOf(lastCrash) }
                val details = crash
                // WHAT: Choose the screen: crash details, the licenses screen, or the app itself.
                if (details != null) CrashScreen(details) { crash = null }
                else if (licensesOpen.value) LicensesScreen { licensesOpen.value = false }
                else RadioScreen(viewModel)
            }
        }
    }
}
