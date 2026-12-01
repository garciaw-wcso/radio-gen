// ============================================================================
// FILE: app/src/main/java/org/washtenaw/sheriff/radio/ui/CrashScreen.kt
// Copyright (c) 2026 Washtenaw County Sheriff's Office. See the file LICENSE.
// SPDX-License-Identifier: BSD-3-Clause
//
// WHAT IS THIS FILE?
//   The screen shown once, the next time the app opens after it has
//   crashed. It shows the saved details with a button to copy them and a
//   button to carry on.
//
// WHY DOES IT EXIST?
//   So a crash can be reported by whoever is holding the tablet, by
//   copying the text or photographing the screen. See CrashLog.kt for what
//   the details contain.
//
// WHAT HAPPENS IF IT IS REMOVED OR BROKEN?
//   The app would not build, because MainActivity.kt shows this screen.
// ============================================================================
package org.washtenaw.sheriff.radio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// WHAT: Draw the crash details screen.
// HOW:  "details" is the saved text. "onContinue" is what to do when the user taps Continue
//       (MainActivity.kt then shows the normal screen). Buttons are at least 48 units tall
//       so they are easy to tap. The details are shown in a fixed-width typeface inside a
//       box that scrolls.
@Composable
fun CrashScreen(details: String, onContinue: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    Surface(color = RadioColors.Background, contentColor = RadioColors.Text, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("The app closed unexpectedly", fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
            Text("Copy these details or take a screenshot, and send them to whoever set up this app.", fontSize = 17.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    onClick = { clipboard.setText(AnnotatedString(details)); copied = true },
                    modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = RadioColors.Accent, contentColor = RadioColors.OnAccent),
                ) { Text(if (copied) "Copied" else "Copy details", fontSize = 17.sp) }
                OutlinedButton(onClick = onContinue, modifier = Modifier.heightIn(min = 48.dp)) { Text("Continue", fontSize = 17.sp, color = RadioColors.Text) }
            }
            SelectionContainer(
                Modifier.fillMaxWidth().weight(1f).background(RadioColors.Surface, RoundedCornerShape(10.dp))
                    .verticalScroll(rememberScrollState()).padding(14.dp),
            ) {
                Text(details, fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 18.sp)
            }
        }
    }
}
