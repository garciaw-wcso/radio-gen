// ============================================================================
// FILE: app/src/main/java/org/washtenaw/sheriff/radio/ui/RadioScreen.kt
// Copyright (c) 2026 Washtenaw County Sheriff's Office. See the file LICENSE.
// SPDX-License-Identifier: BSD-3-Clause
// STATUS: Has been run on a tablet.
//
// WHAT IS THIS FILE?
//   Everything the user sees in the radio app: the search box, the genre
//   filters, the list of stations and the "Now playing" panel with its
//   play/stop button and volume slider.
//
// HOW IS IT ORGANIZED?
//   The screen is built with Jetpack Compose. In Compose, each piece of
//   the screen is a function marked @Composable. A function describes what
//   its piece looks like for the information it is given, and Compose
//   redraws the piece whenever that information changes. The pieces below
//   appear in the order they appear on screen: title and search, genres,
//   stations, now playing, station pictures.
//
// HOW DOES IT FIT DIFFERENT SCREENS?
//   Wide tablet, held sideways:   genre list | station list | Now playing
//   Narrower, held sideways:      genre buttons above the list | Now playing
//   Held upright:                 search, genre buttons, list, Now playing at the bottom
//   The three numbers near the top of the file decide which arrangement is
//   used.
//
// WHAT HAPPENS IF IT IS REMOVED OR BROKEN?
//   The app would have nothing to show.
//
// WORKS WITH:
//   RadioViewModel.kt   supplies what is playing and receives the user's taps.
//   Theme.kt            supplies colors and the typeface.
//   Whitelist.kt        supplies the stations.
//
// NEVER CHANGE WITHOUT REVIEW:
//   The accessibility features listed in docs/ACCESSIBILITY.md. In this
//   file they show up as "semantics", "contentDescription", "liveRegion",
//   "heading" and minimum sizes of 48. They are what a screen reader reads
//   aloud. Removing one does not change how the screen looks, so the loss
//   is easy to miss.
// ============================================================================
package org.washtenaw.sheriff.radio.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.washtenaw.sheriff.radio.PlayerUiState
import org.washtenaw.sheriff.radio.RadioViewModel
import org.washtenaw.sheriff.radio.Station

/*
 * Direction B: the player is always on screen.
 *   Landscape: genre list | station list | Now playing panel
 *   Portrait:  search + genre buttons / station list / Now playing panel at the bottom
 *
 * Accessibility (WCAG 2.2 AA + Android guidance), see docs/ACCESSIBILITY.md:
 *   - every control is a real button/tab/slider with a spoken name and state
 *   - touch targets 48dp or larger; text in sp so it follows the tablet's font size
 *   - status and error changes are announced (live regions); nothing relies on color alone
 *   - works in both orientations; long text wraps instead of clipping
 */

// WHAT: One genre filter: its name and how many stations carry it.
private data class GenreOption(val label: String, val count: Int)

// WHAT: The side-by-side arrangement is used when the screen is wider than it is tall AND
//       at least this wide. (Sizes here are in "dp", Android's unit that looks the same on
//       every screen. A phone held sideways is about 700 to 900.)
private const val LANDSCAPE_MIN_DP = 600
// WHAT: At this width or more there is room for the genre list down the left side. Narrower
//       screens show genres as a row of buttons.
private const val RAIL_MIN_DP = 1000
// WHAT: Below this height the Now playing panel uses its compact arrangement, so nothing is
//       pushed off a phone held sideways.
private const val SHORT_MAX_DP = 520

// WHAT: The four arrangements of the Now playing panel: at the side, at the side on a short
//       screen, along the bottom, and along the bottom of a narrow screen.
private enum class PanelStyle { Side, SideShort, Bottom, BottomNarrow }

// WHAT: The whole screen. Decides which arrangement fits and places the pieces.
// HOW:  "query" (the search text) and "genre" (the chosen filter) are remembered here, and
//       survive the tablet being rotated. "stations" is the list after both are applied: a
//       station is kept if it carries the chosen genre and the search text appears in its
//       name, genre, country or language. "BoxWithConstraints" tells us how much room there
//       is.
@Composable
fun RadioScreen(vm: RadioViewModel) {
    val ui by vm.state.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var genre by rememberSaveable { mutableStateOf<String?>(null) }

    val all = vm.whitelist.stations
    val genres = remember {
        vm.whitelist.genres.map { g -> GenreOption(g, all.count { s -> s.genres.any { it.equals(g, ignoreCase = true) } }) }
    }
    val stations = remember(query, genre) {
        val q = query.trim().lowercase()
        all.filter { s ->
            (genre == null || s.genres.any { it.equals(genre, ignoreCase = true) }) &&
                (q.isEmpty() || s.name.lowercase().contains(q) || s.genre.lowercase().contains(q) ||
                    s.country.lowercase().contains(q) || s.language.lowercase().contains(q))
        }
    }
    val clearAll = { query = ""; genre = null }

    Surface(color = RadioColors.Background, contentColor = RadioColors.Text, modifier = Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
            val landscape = maxWidth > maxHeight && maxWidth >= LANDSCAPE_MIN_DP.dp
            val rail = landscape && maxWidth >= RAIL_MIN_DP.dp
            val short = maxHeight < SHORT_MAX_DP.dp
            if (landscape) {
                Row(Modifier.fillMaxSize()) {
                    if (rail) {
                        Column(
                            Modifier.width(240.dp).fillMaxHeight().background(RadioColors.Rail)
                                .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 24.dp),
                        ) {
                            AppTitle(Modifier.padding(start = 12.dp, bottom = 20.dp))
                            GenreRail(all.size, genres, genre) { genre = it }
                        }
                    }
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        val pad = if (rail) 28.dp else 20.dp
                        if (!rail && !short) AppTitle(Modifier.padding(start = pad, end = pad, top = 16.dp))
                        SearchField(query, all.size, { query = it }, Modifier.padding(start = pad, end = pad, top = if (short) 8.dp else 16.dp))
                        if (!rail) GenreChips(all.size, genres, genre, { genre = it }, Modifier.padding(top = 8.dp), sidePadding = pad)
                        ResultsLabel(stations.size, genre, query, Modifier.padding(horizontal = pad, vertical = if (short) 4.dp else 8.dp))
                        StationList(stations, ui.station?.id, vm::play, clearAll, Modifier.weight(1f))
                    }
                    NowPlayingPanel(
                        ui, vm::togglePlayback, vm::setVolume,
                        style = if (short) PanelStyle.SideShort else PanelStyle.Side,
                        modifier = Modifier.width(if (rail) 380.dp else 320.dp).fillMaxHeight(),
                    )
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 20.dp)) {
                        AppTitle(Modifier.padding(bottom = 12.dp))
                        SearchField(query, all.size, { query = it })
                    }
                    GenreChips(all.size, genres, genre, { genre = it }, Modifier.padding(top = 12.dp))
                    ResultsLabel(stations.size, genre, query, Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
                    StationList(stations, ui.station?.id, vm::play, clearAll, Modifier.weight(1f))
                    if (ui.station != null) {
                        NowPlayingPanel(
                            ui, vm::togglePlayback, vm::setVolume,
                            style = if (this@BoxWithConstraints.maxWidth < 600.dp) PanelStyle.BottomNarrow else PanelStyle.Bottom,
                            // Caps the panel at large font sizes so the station list stays usable.
                            modifier = Modifier.fillMaxWidth().heightIn(max = this@BoxWithConstraints.maxHeight * 0.45f),
                        )
                    }
                }
            }
        }
    }
}

// --------------------------------------------------------------------------- header + search

// WHAT: The app's name at the top, marked as a heading for screen readers.
@Composable
private fun AppTitle(modifier: Modifier = Modifier) {
    Text(
        androidx.compose.ui.res.stringResource(org.washtenaw.sheriff.radio.R.string.app_name),
        fontSize = 26.sp, fontWeight = FontWeight.Bold,
        modifier = modifier.semantics { heading() },
    )
}

// WHAT: The search box.
// HOW:  Typing is limited to 60 characters. The label stays visible while typing, so the
//       box's purpose never disappears. An X button clears it. The keyboard's search key
//       closes the keyboard.
@Composable
private fun SearchField(query: String, total: Int, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value = query,
        onValueChange = { onChange(it.take(60)) },
        modifier = modifier.fillMaxWidth(),
        // A visible label (not just placeholder text) so the field's purpose never disappears (SC 3.3.2).
        label = { Text("Search $total stations", fontSize = 17.sp) },
        textStyle = androidx.compose.ui.text.TextStyle(fontSize = 19.sp, fontFamily = Atkinson),
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onChange("") }) {
                    Icon(Icons.Filled.Clear, contentDescription = "Clear search")
                }
            }
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, autoCorrectEnabled = false),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = RadioColors.Accent,
            unfocusedBorderColor = RadioColors.Outline,
            focusedLabelColor = RadioColors.Accent,
            unfocusedLabelColor = RadioColors.Muted,
            focusedLeadingIconColor = RadioColors.Muted,
            unfocusedLeadingIconColor = RadioColors.Muted,
            focusedTrailingIconColor = RadioColors.Text,
            unfocusedTrailingIconColor = RadioColors.Text,
            cursorColor = RadioColors.Accent,
            focusedTextColor = RadioColors.Text,
            unfocusedTextColor = RadioColors.Text,
        ),
    )
}

// WHAT: The line under the search box, such as "12 stations in Jazz".
// WHY:  It is a "live region": a screen reader announces it whenever it changes, so someone
//       who cannot see the list knows the filter worked.
@Composable
private fun ResultsLabel(count: Int, genre: String?, query: String, modifier: Modifier = Modifier) {
    val text = buildString {
        append(if (count == 1) "1 station" else "$count stations")
        if (genre != null) append(" in $genre")
        if (query.isNotBlank()) append(" matching “${query.trim()}”")
    }
    Text(
        text, fontSize = 16.sp, color = RadioColors.Muted,
        modifier = modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}

// --------------------------------------------------------------------------- genres

// WHAT: The genre list down the left side of a wide screen. "All stations" comes first.
@Composable
private fun GenreRail(total: Int, genres: List<GenreOption>, selected: String?, onSelect: (String?) -> Unit) {
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        GenreRailItem("All stations", total, selected == null) { onSelect(null) }
        genres.forEach { g -> GenreRailItem(g.label, g.count, selected.equals(g.label, ignoreCase = true)) { onSelect(g.label) } }
    }
}

// WHAT: One line of that list.
// WHY:  The chosen genre is shown by a colored bar and bold text as well as by color, so it
//       does not depend on seeing color. A screen reader hears, for example, "Jazz, 12
//       stations".
@Composable
private fun GenreRailItem(label: String, count: Int, isSelected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(10.dp))
            .background(if (isSelected) RadioColors.Selected else Color.Transparent)
            .selectable(selected = isSelected, role = Role.Tab, onClick = onClick)
            .clearAndSetSemantics { contentDescription = "$label, $count stations" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Selection is shown by a bar and bold text as well as color (SC 1.4.1).
        Box(Modifier.width(4.dp).heightIn(min = 52.dp).background(if (isSelected) RadioColors.Accent else Color.Transparent))
        Text(
            label, fontSize = 18.sp, fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
            modifier = Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 10.dp),
        )
        Text(
            "$count", fontSize = 15.sp, color = if (isSelected) RadioColors.Accent else RadioColors.Muted,
            modifier = Modifier.padding(end = 14.dp),
        )
    }
}

// WHAT: The same genre choices as a row of buttons that scrolls sideways, for screens with
//       no room for the list.
@Composable
private fun GenreChips(
    total: Int, genres: List<GenreOption>, selected: String?, onSelect: (String?) -> Unit, modifier: Modifier = Modifier,
    sidePadding: Dp = 24.dp,
) {
    LazyRow(
        modifier.fillMaxWidth().selectableGroup(),
        contentPadding = PaddingValues(horizontal = sidePadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { GenreChip("All", total, selected == null) { onSelect(null) } }
        items(genres, key = { it.label }) { g ->
            GenreChip(g.label, g.count, selected.equals(g.label, ignoreCase = true)) { onSelect(g.label) }
        }
    }
}

// WHAT: One of those buttons. The chosen one gets a thicker border, a dot and bold text.
@Composable
private fun GenreChip(label: String, count: Int, isSelected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp))
            .background(if (isSelected) RadioColors.Selected else RadioColors.Surface)
            .border(
                width = if (isSelected) 2.dp else 1.dp,
                color = if (isSelected) RadioColors.Accent else RadioColors.Outline,
                shape = RoundedCornerShape(10.dp),
            )
            .selectable(selected = isSelected, role = Role.Tab, onClick = onClick)
            .clearAndSetSemantics { contentDescription = "$label, $count stations" }
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (isSelected) Box(Modifier.size(8.dp).clip(CircleShape).background(RadioColors.Accent))
        Text(label, fontSize = 17.sp, fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal)
        Text("$count", fontSize = 14.sp, color = if (isSelected) RadioColors.Accent else RadioColors.Muted)
    }
}

// --------------------------------------------------------------------------- stations

// WHAT: The scrolling list of stations, or a "No stations match" message with a button that
//       clears the search and filter.
// HOW:  Tapping a station also closes the keyboard.
@Composable
private fun StationList(
    stations: List<Station>, currentId: String?, onPlay: (Station) -> Unit, onClear: () -> Unit, modifier: Modifier = Modifier,
) {
    if (stations.isEmpty()) {
        Column(
            modifier.fillMaxWidth().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("No stations match.", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            TextButton(onClick = onClear, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Show all stations", fontSize = 18.sp, color = RadioColors.Accent)
            }
        }
        return
    }
    val focus = LocalFocusManager.current
    LazyColumn(
        modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items(stations, key = { it.id }) { s ->
            StationRow(s, isCurrent = s.id == currentId) {
                focus.clearFocus()
                onPlay(s)
            }
        }
        // WHAT: The link to the "About and licenses" screen, after the last station.
        item { LicensesLink(Modifier.padding(top = 8.dp)) }
    }
}

// WHAT: Whether a station's language is recorded as Spanish, however it was typed
//       ("Spanish", "Español", "es").
private fun Station.isSpanish(): Boolean {
    val l = language.lowercase()
    return l.contains("span") || l.contains("españ") || l.contains("espan") || l == "es"
}

// WHAT: The station's name, labeled with its language.
// WHY:  A screen reader then pronounces a Spanish name with Spanish pronunciation (WCAG
//       3.1.2).
private fun Station.spokenName(): AnnotatedString =
    if (isSpanish()) buildAnnotatedString { withStyle(SpanStyle(localeList = LocaleList("es"))) { append(name) } }
    else AnnotatedString(name)

// WHAT: The small line under a station's name: up to two genres and the language.
private fun Station.metaParts(): List<String> =
    listOf(genres.take(2).joinToString(", "), language).filter { it.isNotBlank() }

// WHAT: One station in the list: its picture, name, details, and "On now" if it is the one
//       playing.
// HOW:  The whole row is one button at least 64 units tall. A screen reader also says
//       "Playing now" for the current station.
@Composable
private fun StationRow(station: Station, isCurrent: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(RoundedCornerShape(12.dp))
            .background(if (isCurrent) RadioColors.Selected else Color.Transparent)
            .clickable(onClickLabel = "play", role = Role.Button, onClick = onClick)
            .semantics { if (isCurrent) stateDescription = "Playing now" }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        StationTile(station, 52.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                station.spokenName(), fontSize = 19.sp, fontWeight = FontWeight.Bold,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            val parts = station.metaParts()
            if (parts.isNotEmpty()) {
                Text(
                    parts.joinToString(" · "), fontSize = 15.sp, color = RadioColors.Muted,
                    modifier = Modifier.semantics { contentDescription = parts.joinToString(", ") },
                )
            }
        }
        if (isCurrent) {
            // Visible text, not only the highlight, marks the current station (SC 1.4.1).
            Text(
                "On now", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = RadioColors.Accent,
                modifier = Modifier.clearAndSetSemantics { },
            )
        }
    }
}

// --------------------------------------------------------------------------- now playing

// WHAT: The panel showing the current station with the play/stop button and volume.
// HOW:  "style" picks one of four arrangements (see PanelStyle). With no station chosen it
//       shows a prompt. Scrolling inside the panel is a last resort for very large text
//       settings.
@Composable
private fun NowPlayingPanel(
    ui: PlayerUiState,
    onToggle: () -> Unit,
    onVolume: (Float) -> Unit,
    style: PanelStyle,
    modifier: Modifier = Modifier,
) {
    val station = ui.station
    val side = style == PanelStyle.Side || style == PanelStyle.SideShort
    val tight = style == PanelStyle.SideShort || style == PanelStyle.BottomNarrow
    Column(
        // Scrolling stays only as a last resort for very large font settings.
        modifier.background(RadioColors.Surface).verticalScroll(rememberScrollState())
            .padding(horizontal = if (tight) 16.dp else 28.dp, vertical = if (tight) 12.dp else 28.dp),
        horizontalAlignment = if (style == PanelStyle.Side) Alignment.CenterHorizontally else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(if (tight) 10.dp else 18.dp),
    ) {
        if (!side) HorizontalDivider(color = RadioColors.Divider)
        Text(
            "NOW PLAYING", fontSize = 14.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
            color = RadioColors.Muted,
            modifier = Modifier.semantics { heading(); contentDescription = "Now playing" }
                .then(if (style == PanelStyle.Side) Modifier.fillMaxWidth() else Modifier),
        )
        if (station == null) {
            Text(
                "Pick a station from the list to start listening.", fontSize = 18.sp, color = RadioColors.Muted,
                textAlign = if (style == PanelStyle.Side) TextAlign.Center else TextAlign.Start,
            )
            return@Column
        }
        when (style) {
            PanelStyle.Side -> {
                StationTile(station, 200.dp)
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    StationTitle(station, ui, TextAlign.Center)
                }
                PlayStopButton(ui, station, 104.dp, onToggle)
                VolumeControl(ui.volume, onVolume)
            }
            PanelStyle.SideShort -> {
                // Phone in landscape: small artwork beside the name, play button beside the volume.
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    StationTile(station, 64.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        StationTitle(station, ui, TextAlign.Start, small = true)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    PlayStopButton(ui, station, 72.dp, onToggle)
                    Box(Modifier.weight(1f)) { VolumeControl(ui.volume, onVolume, showLabel = false) }
                }
            }
            PanelStyle.Bottom, PanelStyle.BottomNarrow -> {
                val narrow = style == PanelStyle.BottomNarrow
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (narrow) 12.dp else 20.dp)) {
                    StationTile(station, if (narrow) 64.dp else 112.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        StationTitle(station, ui, TextAlign.Start, small = narrow)
                    }
                    PlayStopButton(ui, station, if (narrow) 72.dp else 96.dp, onToggle)
                }
                VolumeControl(ui.volume, onVolume)
            }
        }
    }
}

// WHAT: The station's name, its details, and a status line: "Connecting…", the song title
//       or "Live", "Stopped", or an error.
// WHY:  The status is a live region, so a screen reader announces each change.
@Composable
private fun StationTitle(station: Station, ui: PlayerUiState, align: TextAlign, small: Boolean = false) {
    Text(
        station.spokenName(), fontSize = if (small) 21.sp else 28.sp, fontWeight = FontWeight.Bold, textAlign = align,
        maxLines = if (small) 2 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis,
    )
    val parts = station.metaParts()
    if (parts.isNotEmpty()) {
        Text(
            parts.joinToString(" · "), fontSize = 17.sp, color = RadioColors.Muted, textAlign = align,
            modifier = Modifier.semantics { contentDescription = parts.joinToString(", ") },
        )
    }
    val (status, isError) = when {
        ui.error != null -> ui.error to true
        ui.isBuffering -> "Connecting…" to false
        ui.isPlaying -> (ui.nowPlaying ?: "Live") to false
        else -> "Stopped" to false
    }
    // Announced when it changes: connecting, playing, stopped, or an error (SC 4.1.3).
    Text(
        status, fontSize = if (small) 16.sp else 18.sp, textAlign = align,
        color = if (isError) RadioColors.Error else RadioColors.Text,
        fontWeight = if (isError) FontWeight.Bold else FontWeight.Normal,
        modifier = Modifier.padding(top = if (small) 2.dp else 6.dp).semantics { liveRegion = LiveRegionMode.Polite },
    )
}

// WHAT: The round play/stop button.
// HOW:  It shows a play triangle, a stop square, or a spinning circle while connecting. A
//       screen reader hears what a tap will do, such as "Stop WXYZ".
@Composable
private fun PlayStopButton(ui: PlayerUiState, station: Station, size: Dp, onToggle: () -> Unit) {
    val active = ui.isPlaying || ui.isBuffering
    val label = when {
        ui.isBuffering -> "Stop connecting to ${station.name}"
        active -> "Stop ${station.name}"
        else -> "Play ${station.name}"
    }
    Box(
        Modifier.size(size).clip(CircleShape).background(RadioColors.Accent)
            .clickable(role = Role.Button, onClick = onToggle)
            .clearAndSetSemantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        when {
            ui.isBuffering -> CircularProgressIndicator(
                Modifier.size(size * 0.36f), color = RadioColors.OnAccent, strokeWidth = 4.dp,
            )
            active -> Box(Modifier.size(size * 0.3f).clip(RoundedCornerShape(6.dp)).background(RadioColors.OnAccent))
            else -> Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = RadioColors.OnAccent, modifier = Modifier.size(size * 0.5f))
        }
    }
}

// WHAT: The volume slider. A screen reader announces "Volume" and the percentage.
@Composable
private fun VolumeControl(volume: Float, onVolume: (Float) -> Unit, showLabel: Boolean = true) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Visible label; the slider announces "Volume" plus its percentage.
        if (showLabel) Text("Volume", fontSize = 16.sp, color = RadioColors.Muted, modifier = Modifier.clearAndSetSemantics { })
        Slider(
            value = volume,
            onValueChange = onVolume,
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).semantics { contentDescription = "Volume" },
            colors = SliderDefaults.colors(
                thumbColor = RadioColors.Accent,
                activeTrackColor = RadioColors.Accent,
                inactiveTrackColor = RadioColors.Outline,
            ),
        )
    }
}

// --------------------------------------------------------------------------- tiles

// WHAT: A station's picture: its logo if one is packed in the app, otherwise a colored
//       square with the station's initials.
// WHY:  It is decoration. The name is always beside it, so screen readers are told to skip
//       it.
@Composable
private fun StationTile(station: Station, size: Dp) {
    val context = LocalContext.current
    // Keyed on the logo path, so switching stations starts from that station's own logo (or none)
    // instead of keeping the previous station's picture.
    var bitmap by remember(station.logo) { mutableStateOf(LogoCache.peek(station.logo)) }
    LaunchedEffect(station.logo) {
        if (bitmap == null && station.logo != null) bitmap = LogoCache.load(context, station.logo)
    }
    val shape = RoundedCornerShape(size * 0.18f)
    // Decorative: the station name is always next to it, so screen readers skip it.
    val hidden = Modifier.clearAndSetSemantics { }
    val image = bitmap
    if (image != null) {
        Image(
            image, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = hidden.size(size).clip(shape).background(RadioColors.Surface),
        )
    } else {
        Box(
            hidden.size(size).clip(shape).background(RadioColors.Tiles[(station.id.hashCode() and 0x7fffffff) % RadioColors.Tiles.size]),
            contentAlignment = Alignment.Center,
        ) {
            Text(initials(station.name), color = Color.White, fontWeight = FontWeight.Bold, fontSize = (size.value * 0.38f).sp)
        }
    }
}

// WHAT: Up to two initials from a station's name, or a music note if the name has no
//       letters or digits.
private fun initials(name: String): String =
    name.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }.take(2)
        .joinToString("") { it.take(1).uppercase() }.ifEmpty { "♪" }

// WHAT: Loads station logos from inside the app and keeps up to 200 in memory.
// WHY:  Logos are packed into the app when it is built, so no picture is ever fetched from
//       the internet.
// HOW:  Large pictures are shrunk as they are read (to roughly 256 dots across), which
//       saves memory on older tablets.
private object LogoCache {
    private val cache = LruCache<String, ImageBitmap>(200)

    fun peek(path: String?): ImageBitmap? = path?.let { cache.get(it) }

    suspend fun load(context: Context, path: String): ImageBitmap? = withContext(Dispatchers.IO) {
        cache.get(path) ?: runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.assets.open(path).use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= 256 && bounds.outHeight / (sample * 2) >= 256) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            context.assets.open(path).use { BitmapFactory.decodeStream(it, null, opts) }
                ?.asImageBitmap()?.also { cache.put(path, it) }
        }.getOrNull()
    }
}
