// ============================================================================
// FILE: podcast/src/main/java/org/washtenaw/sheriff/podcasts/ui/LicensesScreen.kt
// Copyright (c) 2026 Washtenaw County Sheriff's Office. See the file LICENSE.
// SPDX-License-Identifier: BSD-3-Clause
// STATUS: Written. Compiles. NOT YET RUN ON A TABLET.
//
// WHAT IS THIS FILE?
//   The "About and licenses" screen, and the small link that opens it. The
//   screen shows this software's license, the libraries packed into the
//   app, and the full text of their licenses.
//
// WHY DOES IT EXIST?
//   Those licenses ask that their notices and text travel with every copy
//   of the app. This screen is how they travel. See licenses/README.md.
//
// WHAT HAPPENS IF IT IS REMOVED OR BROKEN?
//   The app would still play. It would no longer carry the notices its
//   licenses require, and should not be passed to anyone in that state.
//
// WORKS WITH:
//   MainActivity.kt        shows this screen while "licensesOpen" is true.
//   PodcastScreen.kt    places the link at the end of the show grid and the In progress list.
//   podcast/build.gradle.kts   packs the text file this screen reads.
//
// NEVER CHANGE WITHOUT REVIEW:
//   Do not remove the link or the screen. Do not shorten the text it shows.
// ============================================================================
package org.washtenaw.sheriff.podcasts.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// WHAT: Whether the licenses screen is showing.
// HOW:  The link below switches it on. MainActivity.kt watches it and shows the screen.
//       It is kept here, outside any one screen, so the link can sit anywhere without
//       every screen in between having to pass a message along.
internal val licensesOpen = mutableStateOf(false)

// WHAT: The link that opens the screen. A plain text button, at least 48 units tall.
@Composable
fun LicensesLink(modifier: Modifier = Modifier) {
    TextButton(onClick = { licensesOpen.value = true }, modifier = modifier.heightIn(min = 48.dp)) {
        Text("About and licenses", fontSize = 16.sp, color = AppColors.Muted)
    }
}

// WHAT: The screen itself: a Back button, a heading, and the text.
// HOW:  The text is one file packed inside the app. It is read in the background, so the
//       screen does not freeze. It is then cut into paragraphs at each empty line, and
//       each paragraph is shown as its own block. That keeps scrolling smooth, and lets a
//       screen reader read one paragraph at a time. Lines inside a paragraph are joined,
//       so the text fits any screen width. The tablet's Back button also closes it.
@Composable
fun LicensesScreen(onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    var paragraphs by remember { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(Unit) {
        paragraphs = withContext(Dispatchers.IO) {
            runCatching { context.assets.open("open_source_licenses.txt").bufferedReader().use { it.readText() } }
                .getOrDefault("The license texts could not be loaded.")
                .split(Regex("\\r?\\n\\s*\\r?\\n"))
                .map { block -> block.lines().joinToString(" ") { it.trim() }.trim() }
                .filter { it.isNotEmpty() }
        }
    }
    Surface(color = AppColors.Background, contentColor = AppColors.Text, modifier = Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                OutlinedButton(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Back", fontSize = 17.sp, color = AppColors.Text)
                }
                Text("About and licenses", fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
            }
            val list = paragraphs
            if (list == null) {
                Text("Loading\u2026", fontSize = 17.sp)
            } else {
                LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(list) { p -> Text(p, fontSize = 15.sp, lineHeight = 22.sp) }
                }
            }
        }
    }
}
