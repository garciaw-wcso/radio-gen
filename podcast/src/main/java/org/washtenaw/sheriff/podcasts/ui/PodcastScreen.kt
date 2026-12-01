// ============================================================================
// FILE: podcast/src/main/java/org/washtenaw/sheriff/podcasts/ui/PodcastScreen.kt
// Copyright (c) 2026 Washtenaw County Sheriff's Office. See the file LICENSE.
// SPDX-License-Identifier: BSD-3-Clause
// STATUS: Has been started on a tablet. Video playback is written and
//         compiles but has NOT YET BEEN RUN ON A TABLET.
//
// WHAT IS THIS FILE?
//   Everything the user sees in the podcast app: the library of shows, a
//   show's page with its episodes, the "In progress" list, the small
//   player along the bottom, and the full player with its position slider,
//   speed choices and video.
//
// HOW IS IT ORGANIZED?
//   The screen is built with Jetpack Compose. In Compose, each piece of
//   the screen is a function marked @Composable. A function describes what
//   its piece looks like for the information it is given, and Compose
//   redraws the piece whenever that information changes. The pieces below
//   are grouped: navigation, shows, players, listening history, covers,
//   and small helpers that format dates and times.
//
// HOW DOES IT FIT DIFFERENT SCREENS?
//   Wide tablet, held sideways:   topics list | show covers | chosen show's episodes
//   Anything narrower:            show covers, then a show's page when one is tapped
//   The small player sits along the bottom in both. Tapping it opens the
//   full player.
//
// WHAT HAPPENS IF IT IS REMOVED OR BROKEN?
//   The app would have nothing to show.
//
// WORKS WITH:
//   PodcastViewModel.kt   supplies shows, episodes and player state, and receives taps.
//   Theme.kt              supplies colors and the typeface.
//
// NEVER CHANGE WITHOUT REVIEW:
//   The accessibility features listed in docs/ACCESSIBILITY.md. In this
//   file they show up as "semantics", "contentDescription",
//   "stateDescription", "liveRegion", "heading" and minimum sizes of 48.
//   They are what a screen reader reads aloud. Removing one does not
//   change how the screen looks, so the loss is easy to miss.
// ============================================================================
package org.washtenaw.sheriff.podcasts.ui

import android.content.Context
import android.app.Activity
import android.content.ContextWrapper
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.Player
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import org.washtenaw.sheriff.podcasts.BuildConfig
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.washtenaw.sheriff.podcasts.Episode
import org.washtenaw.sheriff.podcasts.EpisodesState
import org.washtenaw.sheriff.podcasts.PlayerState
import org.washtenaw.sheriff.podcasts.PodcastViewModel
import org.washtenaw.sheriff.podcasts.Progress
import org.washtenaw.sheriff.podcasts.R
import org.washtenaw.sheriff.podcasts.Show
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/*
 * Direction B: library of shows, a show panel with its episodes, and a player that is always
 * one tap away.
 *   Wide (tablet landscape): topics rail | show grid | show panel, mini player along the bottom
 *   Narrow (portrait, phones): show grid -> full show page, mini player along the bottom
 * Accessibility follows the radio app: named controls with states, 48dp+ targets, sp text,
 * announced status changes, nothing marked by color alone.
 */

// WHAT: The two main views: all shows, or the episodes the listener has started.
private enum class Section { Shows, InProgress }

// WHAT: The three-column arrangement is used when the screen is wider than it is tall AND
//       at least this wide. (Sizes are in "dp", Android's unit that looks the same on every
//       screen.)
private const val WIDE_MIN_DP = 900

// WHAT: The whole screen. Decides which arrangement fits and places the pieces.
// HOW:  Five things are remembered here and survive the tablet being rotated: the view, the
//       chosen topic, the search text, the chosen show, and whether the full player is
//       open. "visible" is the list of shows after the topic and search are applied.
//       "version" changes whenever episodes load or history changes, which tells the lists
//       to redraw. The tablet's Back button closes the full player, or returns from a
//       show's page to the library.
@Composable
fun PodcastScreen(vm: PodcastViewModel) {
    val player by vm.player.collectAsStateWithLifecycle()
    val episodes by vm.episodes.collectAsStateWithLifecycle()
    val progressVersion by vm.progressVersion.collectAsStateWithLifecycle()

    var section by rememberSaveable { mutableStateOf(Section.Shows) }
    var topic by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var playerOpen by rememberSaveable { mutableStateOf(false) }

    val all = vm.shows.shows
    val visible = remember(query, topic) {
        val q = query.trim().lowercase()
        all.filter { s ->
            (topic == null || s.topics.any { it.equals(topic, ignoreCase = true) }) &&
                (q.isEmpty() || s.name.lowercase().contains(q) || s.author.lowercase().contains(q) ||
                    s.genre.lowercase().contains(q) || s.description.lowercase().contains(q))
        }
    }
    val selected = vm.shows.show(selectedId)
    // Passed down so lists redraw when episodes load or saved progress changes.
    val version = progressVersion * 31 + episodes.hashCode()

    Surface(color = AppColors.Background, contentColor = AppColors.Text, modifier = Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
            val wide = maxWidth > maxHeight && maxWidth >= WIDE_MIN_DP.dp
            val narrowPlayer = maxWidth < 700.dp

            if (playerOpen && player.key != null) {
                BackHandler { playerOpen = false }
                FullPlayer(vm, player, wide, onClose = { playerOpen = false })
                return@BoxWithConstraints
            }

            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (wide) {
                        Row(Modifier.fillMaxSize()) {
                            Rail(section, topic, vm.shows.topics, onSection = { section = it; if (it == Section.InProgress) topic = null }, onTopic = { topic = it; section = Section.Shows })
                            Column(Modifier.weight(1f).fillMaxHeight()) {
                                if (section == Section.Shows) {
                                    SearchField(query, all.size, { query = it }, Modifier.padding(start = 24.dp, end = 24.dp, top = 20.dp))
                                    ShowGrid(visible, selectedId, vm, version, onOpen = { selectedId = it.id })
                                } else {
                                    InProgressList(vm, version, onResume = { vm.resume(it) })
                                }
                            }
                            ShowPanel(
                                show = selected, state = selected?.let { episodes[it.id] }, vm = vm, player = player, version = version,
                                modifier = Modifier.width(420.dp).fillMaxHeight().background(AppColors.Surface),
                                onBack = null,
                            )
                        }
                    } else if (selected != null) {
                        BackHandler { selectedId = null }
                        ShowPanel(
                            show = selected, state = episodes[selected.id], vm = vm, player = player, version = version,
                            modifier = Modifier.fillMaxSize(), onBack = { selectedId = null },
                        )
                    } else {
                        Column(Modifier.fillMaxSize()) {
                            Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp)) {
                                AppTitle(Modifier.padding(bottom = 10.dp))
                                if (section == Section.Shows) SearchField(query, all.size, { query = it })
                            }
                            Chips(section, topic, vm.shows.topics,
                                onSection = { section = it; if (it == Section.InProgress) topic = null },
                                onTopic = { topic = it; section = Section.Shows })
                            if (section == Section.Shows) ShowGrid(visible, null, vm, version, onOpen = { selectedId = it.id })
                            else InProgressList(vm, version, onResume = { vm.resume(it) })
                        }
                    }
                }
                if (player.key != null) {
                    MiniPlayer(vm, player, compact = narrowPlayer, onOpen = { playerOpen = true })
                }
            }
        }
    }
}

// --------------------------------------------------------------------------- navigation

// WHAT: The app's name, marked as a heading for screen readers.
@Composable
private fun AppTitle(modifier: Modifier = Modifier) {
    Text(stringResource(R.string.app_name), fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = modifier.semantics { heading() })
}

// WHAT: The list down the left side of a wide screen: "All shows", "In progress", then the
//       topics.
@Composable
private fun Rail(section: Section, topic: String?, topics: List<String>, onSection: (Section) -> Unit, onTopic: (String?) -> Unit) {
    Column(
        Modifier.width(230.dp).fillMaxHeight().background(AppColors.Rail).verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 22.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        AppTitle(Modifier.padding(start = 10.dp, bottom = 16.dp))
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            RailItem("All shows", section == Section.Shows && topic == null) { onSection(Section.Shows); onTopic(null) }
            RailItem("In progress", section == Section.InProgress) { onSection(Section.InProgress) }
        }
        if (topics.isNotEmpty()) {
            Text(
                "TOPICS", fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, color = AppColors.Muted,
                modifier = Modifier.padding(start = 10.dp, top = 18.dp, bottom = 4.dp).semantics { heading(); contentDescription = "Topics" },
            )
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                topics.forEach { t -> RailItem(t, section == Section.Shows && topic.equals(t, ignoreCase = true)) { onTopic(t) } }
            }
        }
    }
}

// WHAT: One line of that list. The chosen line is shown by a bar and bold text as well as
//       color.
@Composable
private fun RailItem(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp))
            .background(if (selected) AppColors.Selected else Color.Transparent)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(4.dp).heightIn(min = 48.dp).background(if (selected) AppColors.Accent else Color.Transparent))
        Text(label, fontSize = 17.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp))
    }
}

// WHAT: The same choices as a row of buttons that scrolls sideways, for narrower screens.
@Composable
private fun Chips(section: Section, topic: String?, topics: List<String>, onSection: (Section) -> Unit, onTopic: (String?) -> Unit) {
    LazyRow(
        Modifier.fillMaxWidth().padding(top = 10.dp).selectableGroup(),
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { Chip("All shows", section == Section.Shows && topic == null) { onSection(Section.Shows); onTopic(null) } }
        item { Chip("In progress", section == Section.InProgress) { onSection(Section.InProgress) } }
        items(topics) { t -> Chip(t, section == Section.Shows && topic.equals(t, ignoreCase = true)) { onTopic(t) } }
    }
}

// WHAT: One of those buttons.
@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp))
            .background(if (selected) AppColors.Selected else AppColors.Surface)
            .border(if (selected) 2.dp else 1.dp, if (selected) AppColors.Accent else AppColors.Outline, RoundedCornerShape(10.dp))
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (selected) Box(Modifier.size(8.dp).clip(CircleShape).background(AppColors.Accent))
        Text(label, fontSize = 17.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
    }
}

// WHAT: The search box. It looks through show names, authors, topics and descriptions.
@Composable
private fun SearchField(query: String, total: Int, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value = query,
        onValueChange = { onChange(it.take(60)) },
        modifier = modifier.fillMaxWidth(),
        label = { Text("Search $total shows", fontSize = 17.sp) },
        textStyle = TextStyle(fontSize = 19.sp, fontFamily = Atkinson),
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        trailingIcon = {
            if (query.isNotEmpty()) IconButton(onClick = { onChange("") }) { Icon(Icons.Filled.Clear, contentDescription = "Clear search") }
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, autoCorrectEnabled = false),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = AppColors.Accent, unfocusedBorderColor = AppColors.Outline,
            focusedLabelColor = AppColors.Accent, unfocusedLabelColor = AppColors.Muted,
            focusedLeadingIconColor = AppColors.Muted, unfocusedLeadingIconColor = AppColors.Muted,
            focusedTrailingIconColor = AppColors.Text, unfocusedTrailingIconColor = AppColors.Text,
            cursorColor = AppColors.Accent, focusedTextColor = AppColors.Text, unfocusedTextColor = AppColors.Text,
        ),
    )
}

// --------------------------------------------------------------------------- shows

// WHAT: The grid of show covers, or a "No shows match" message.
// HOW:  Each cover shows how many new episodes the show has.
@Composable
private fun ShowGrid(shows: List<Show>, selectedId: String?, vm: PodcastViewModel, version: Int, onOpen: (Show) -> Unit) {
    if (shows.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.TopCenter) {
            Text("No shows match.", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 160.dp),
        contentPadding = PaddingValues(20.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(shows, key = { it.id }) { s ->
            val newCount = remember(s.id, version) { vm.newCount(s.id) }
            val isSel = s.id == selectedId
            val caption = listOfNotNull(s.topics.firstOrNull(), if (newCount > 0) "$newCount new" else null).joinToString(" · ")
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .clickable(onClickLabel = "open", role = Role.Button) { onOpen(s) }
                    .semantics { if (isSel) stateDescription = "Open" }
                    .padding(4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Cover(s, Modifier.fillMaxWidth().aspectRatio(1f), selected = isSel, showTitle = true)
                Text(s.name, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (caption.isNotEmpty()) Text(caption, fontSize = 15.sp, color = AppColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        // WHAT: The link to the "About and licenses" screen, on a row of its own after the
        //       last show.
        item(span = { GridItemSpan(maxLineSpan) }) { LicensesLink() }
    }
}

// WHAT: One show's page: cover, name, author, description and its episodes.
// HOW:  While episodes load it says so. If loading failed it shows the reason and a "Try
//       again" button. On a narrow screen "onBack" is supplied and an "All shows" button
//       appears.
@Composable
private fun ShowPanel(
    show: Show?, state: EpisodesState?, vm: PodcastViewModel, player: PlayerState, version: Int,
    modifier: Modifier, onBack: (() -> Unit)?,
) {
    if (show == null) {
        Box(modifier.padding(32.dp), contentAlignment = Alignment.Center) {
            Text("Pick a show to see its episodes.", fontSize = 18.sp, color = AppColors.Muted, textAlign = TextAlign.Center)
        }
        return
    }
    val eps = (state as? EpisodesState.Loaded)?.episodes.orEmpty()
    LazyColumn(modifier, contentPadding = PaddingValues(horizontal = 24.dp, vertical = 20.dp)) {
        if (onBack != null) {
            item {
                TextButton(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp).padding(bottom = 8.dp)) {
                    Icon(Icons.Filled.ArrowBack, contentDescription = null, tint = AppColors.Text)
                    Spacer(Modifier.width(6.dp))
                    Text("All shows", fontSize = 17.sp, color = AppColors.Text)
                }
            }
        }
        item {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                Cover(show, Modifier.size(if (onBack != null) 168.dp else 128.dp), showTitle = false)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(show.name, fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
                    val meta = listOf(show.author, show.topics.take(2).joinToString(", "), show.language).filter { it.isNotBlank() }
                    if (meta.isNotEmpty()) Text(meta.joinToString(" · "), fontSize = 15.sp, color = AppColors.Muted,
                        modifier = Modifier.semantics { contentDescription = meta.joinToString(", ") })
                }
            }
        }
        if (show.description.isNotBlank()) {
            item {
                var expanded by remember(show.id) { mutableStateOf(false) }
                Column(Modifier.padding(top = 14.dp)) {
                    Text(show.description, fontSize = 16.sp, lineHeight = 24.sp,
                        maxLines = if (expanded) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis)
                    if (show.description.length > 220) {
                        TextButton(onClick = { expanded = !expanded }, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(if (expanded) "Show less" else "Read more", fontSize = 16.sp, color = AppColors.Accent)
                        }
                    }
                }
            }
        }
        val newest = eps.firstOrNull()
        if (newest != null) {
            item {
                val p = remember(newest.key, version) { vm.progress(newest.key) }
                val label = if (p?.inProgress == true) "Resume newest episode" else "Play newest episode"
                Row(
                    Modifier.padding(top = 14.dp).fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(28.dp))
                        .background(AppColors.Accent).clickable(role = Role.Button, onClickLabel = label) { vm.play(newest) }
                        .semantics { contentDescription = "$label: ${newest.title}" },
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = AppColors.OnAccent)
                    Spacer(Modifier.width(8.dp))
                    Text(label, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = AppColors.OnAccent)
                }
            }
        }
        item {
            Text("Episodes", fontSize = 19.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 22.dp, bottom = 6.dp).semantics { heading() })
        }
        when (state) {
            null, EpisodesState.Loading -> item {
                Row(Modifier.padding(vertical = 16.dp).semantics { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(24.dp), color = AppColors.Accent, strokeWidth = 3.dp)
                    Spacer(Modifier.width(12.dp))
                    Text("Loading episodes…", fontSize = 17.sp)
                }
            }
            is EpisodesState.Failed -> item {
                Column(Modifier.padding(vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
                    Text(state.message, fontSize = 17.sp, color = AppColors.Error, fontWeight = FontWeight.Bold)
                    TextButton(onClick = { vm.load(show.id) }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("Try again", fontSize = 17.sp, color = AppColors.Accent)
                    }
                }
            }
            is EpisodesState.Loaded -> {
                if (eps.isEmpty()) item { Text("No episodes yet.", fontSize = 17.sp, color = AppColors.Muted, modifier = Modifier.padding(vertical = 12.dp)) }
                items(eps, key = { it.id }) { e -> EpisodeRow(e, vm, version, isCurrent = e.key == player.key) { vm.play(e) } }
            }
        }
    }
}

// WHAT: One episode in a show's list.
// HOW:  The small line shows the date, the length, "Video" when this build allows video and
//       the episode has it, and a status: "Playing now", "Played", time left, or "Not
//       started". A screen reader hears the status, with "New" in front when it applies.
@Composable
private fun EpisodeRow(e: Episode, vm: PodcastViewModel, version: Int, isCurrent: Boolean, onPlay: () -> Unit) {
    val p = remember(e.key, version) { vm.progress(e.key) }
    val isNew = remember(e.key, version) { vm.isNew(e) }
    val status = when {
        isCurrent -> "Playing now"
        p?.played == true -> "Played"
        p?.inProgress == true -> timeLeft(p.durationMs - p.positionMs)
        else -> "Not started"
    }
    val video = if (e.video && BuildConfig.VIDEO_MAX_HEIGHT > 0) "Video" else ""
    val line = listOf(fmtDate(e), fmtDuration(e.durationSec), video, status).filter { it.isNotBlank() }
    Column {
        Box(Modifier.fillMaxWidth().height(1.dp).background(AppColors.Divider))
        Row(
            Modifier.fillMaxWidth().heightIn(min = 76.dp).clip(RoundedCornerShape(10.dp))
                .background(if (isCurrent) AppColors.Selected else Color.Transparent)
                .clickable(role = Role.Button, onClickLabel = if (p?.inProgress == true) "resume" else "play", onClick = onPlay)
                .semantics { stateDescription = (if (isNew) "New, " else "") + status }
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (isNew) {
                        Text("NEW", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = AppColors.OnAccent,
                            modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(AppColors.Accent).padding(horizontal = 8.dp, vertical = 2.dp)
                                .clearAndSetSemantics { })
                    }
                    Text(e.title, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false))
                }
                Text(line.joinToString(" · "), fontSize = 14.sp, color = AppColors.Muted,
                    modifier = Modifier.clearAndSetSemantics { contentDescription = line.dropLast(1).joinToString(", ") })
                if (p?.inProgress == true) ProgressBar(p.fraction, Modifier.widthIn(max = 320.dp).padding(top = 4.dp))
            }
            Box(
                Modifier.size(48.dp).clip(CircleShape).border(1.dp, AppColors.Outline, CircleShape).clearAndSetSemantics { },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = AppColors.Text) }
        }
    }
}

// WHAT: The episodes the listener has started on this tablet, with a progress bar on each,
//       followed by the "Your listening history" card.
@Composable
private fun InProgressList(vm: PodcastViewModel, version: Int, onResume: (Progress) -> Unit) {
    val items = remember(version) { vm.inProgress() }
    var confirm by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text("In progress", fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
            Text("Episodes you've started on this tablet.", fontSize = 16.sp, color = AppColors.Muted, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp))
        }
        if (items.isEmpty()) {
            item { Text("Nothing in progress. Start an episode and it will show up here.", fontSize = 17.sp, modifier = Modifier.padding(vertical = 12.dp)) }
        }
        items(items, key = { it.key }) { p ->
            val show = vm.shows.show(p.showId)
            Row(
                Modifier.fillMaxWidth().heightIn(min = 88.dp).clip(RoundedCornerShape(14.dp)).background(AppColors.Surface)
                    .clickable(role = Role.Button, onClickLabel = "resume") { onResume(p) }
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (show != null) Cover(show, Modifier.size(64.dp), showTitle = false)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(p.title, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(listOfNotNull(show?.name, timeLeft(p.durationMs - p.positionMs)).joinToString(" · "), fontSize = 14.sp, color = AppColors.Muted)
                    ProgressBar(p.fraction, Modifier.widthIn(max = 360.dp).padding(top = 4.dp))
                }
            }
        }
        item { ClearHistoryCard(onClear = { confirm = true }, modifier = Modifier.padding(top = 16.dp)) }
        item { LicensesLink(Modifier.padding(top = 8.dp)) }
    }
    if (confirm) ConfirmClear(onConfirm = { vm.clearHistory(); confirm = false }, onDismiss = { confirm = false })
}

// --------------------------------------------------------------------------- players

// WHAT: The small player along the bottom: cover, title, status and play/pause. Tapping the
//       cover or title opens the full player.
// HOW:  On a screen with room it also has the skip buttons, an "Open player" button and the
//       position slider. "compact" leaves those out on a narrow screen.
@Composable
private fun MiniPlayer(vm: PodcastViewModel, player: PlayerState, compact: Boolean, onOpen: () -> Unit) {
    val show = vm.shows.show(player.showId)
    Surface(color = Color(0xFF1C2836), shadowElevation = 8.dp) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    Modifier.weight(1f).heightIn(min = 56.dp).clip(RoundedCornerShape(10.dp))
                        .clickable(role = Role.Button, onClickLabel = "open player", onClick = onOpen),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (show != null) Cover(show, Modifier.size(52.dp), showTitle = false)
                    Column(Modifier.weight(1f)) {
                        Text(player.title, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        StatusLine(player, show?.name, fontSize = 14)
                    }
                }
                if (!compact) RoundTextButton("-15", "Back 15 seconds", 52.dp, vm::seekBack)
                PlayPause(player, if (compact) 60.dp else 64.dp, vm::togglePlayback)
                if (!compact) RoundTextButton("+30", "Forward 30 seconds", 52.dp, vm::seekForward)
                if (!compact) {
                    TextButton(onClick = onOpen, modifier = Modifier.heightIn(min = 48.dp).border(1.dp, AppColors.Outline, RoundedCornerShape(24.dp))) {
                        Text("Open player", fontSize = 16.sp, color = AppColors.Text)
                    }
                }
            }
            if (!compact) Seekbar(vm, player)
        }
    }
}

// WHAT: The full player.
// HOW:  Shows the cover, or the video in its place when the episode has one, with a "Full
//       screen" button. Below are the title, status, position slider, skip buttons,
//       play/pause and speed choices.
@Composable
private fun FullPlayer(vm: PodcastViewModel, player: PlayerState, wide: Boolean, onClose: () -> Unit) {
    val show = vm.shows.show(player.showId)
    val episode = show?.let { s -> vm.episodesOf(s.id).firstOrNull { it.key == player.key } }
    var confirm by remember { mutableStateOf(false) }
    var fullScreen by rememberSaveable { mutableStateOf(false) }
    val video = player.hasVideo && vm.videoPlayer != null
    if (fullScreen && video) {
        FullScreenVideo(vm, player, onExit = { fullScreen = false })
        return
    }
    // The show's cover, or the video in its place.
    val picture: @Composable (Modifier) -> Unit = { m ->
        if (video) {
            Column(m, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                VideoSurface(vm.videoPlayer!!, player, Modifier.fillMaxWidth().aspectRatio(player.videoAspect.coerceIn(0.5f, 2.5f)).clip(RoundedCornerShape(12.dp)))
                TextButton(onClick = { fullScreen = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Full screen", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = AppColors.Accent)
                }
            }
        } else if (show != null) Cover(show, m.aspectRatio(1f), showTitle = false)
    }

    val controls: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Seekbar(vm, player)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(28.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                RoundTextButton("-15", "Back 15 seconds", 76.dp, vm::seekBack)
                PlayPause(player, 104.dp, vm::togglePlayback)
                RoundTextButton("+30", "Forward 30 seconds", 76.dp, vm::seekForward)
            }
            SpeedPicker(player.speed, vm::setSpeed)
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose, modifier = Modifier.size(52.dp).border(1.dp, AppColors.Outline, CircleShape)) {
                Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Close player", tint = AppColors.Text)
            }
            Spacer(Modifier.width(14.dp))
            Text("NOW PLAYING", fontSize = 14.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, color = AppColors.Muted,
                modifier = Modifier.semantics { heading(); contentDescription = "Now playing" })
        }
        if (wide) {
            Row(Modifier.weight(1f).padding(horizontal = 40.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(40.dp)) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (video) {
                        picture(Modifier.fillMaxWidth())
                        EpisodeHeading(show, player, episode)
                    } else Row(horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
                        picture(Modifier.size(240.dp))
                        EpisodeHeading(show, player, episode)
                    }
                    episode?.description?.takeIf { it.isNotBlank() }?.let { Text(it, fontSize = 17.sp, lineHeight = 26.sp) }
                }
                Column(Modifier.width(420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                    controls()
                    ClearHistoryCard(onClear = { confirm = true })
                }
            }
        } else {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                picture(if (video) Modifier.fillMaxWidth() else Modifier.size(200.dp).align(Alignment.CenterHorizontally))
                EpisodeHeading(show, player, episode)
                controls()
                episode?.description?.takeIf { it.isNotBlank() }?.let { Text(it, fontSize = 17.sp, lineHeight = 26.sp) }
                ClearHistoryCard(onClear = { confirm = true })
            }
        }
    }
    if (confirm) ConfirmClear(onConfirm = { vm.clearHistory(); confirm = false }, onDismiss = { confirm = false })
}

// WHAT: The rectangle the video is drawn in.
// HOW:  It uses the player library's own video view with that view's built-in buttons
//       turned off, because the app has its own. The tablet's screen is kept on while video
//       plays. When this rectangle leaves the screen the episode keeps playing as sound.
// NOTE: Screen readers are told about it by a description ("Video:" and the episode title).
@Composable
private fun VideoSurface(p: Player, player: PlayerState, modifier: Modifier) {
    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                useController = false // the app's own controls are used
                setShutterBackgroundColor(android.graphics.Color.BLACK)
                setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT)
                importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
                this.player = p
            }
        },
        update = { it.player = p; it.keepScreenOn = player.isPlaying },
        onRelease = { it.player = null },
        modifier = modifier.background(Color.Black).semantics { contentDescription = "Video: " + player.title },
    )
}

// WHAT: Find the app's main screen object from any piece of the screen. Needed to hide the
//       tablet's system bars for full-screen video.
private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

// WHAT: Video filling the whole display, with its own skip, play/pause and "Exit full
//       screen" buttons.
// HOW:  The tablet's status and navigation bars are hidden on entry and brought back on
//       exit. A swipe from the edge shows them briefly. The Back button also exits.
@Composable
private fun FullScreenVideo(vm: PodcastViewModel, player: PlayerState, onExit: () -> Unit) {
    BackHandler(onBack = onExit)
    val view = LocalView.current
    DisposableEffect(Unit) {
        val window = view.context.activity()?.window
        val bars = window?.let { WindowCompat.getInsetsController(it, view) }
        bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { bars?.show(WindowInsetsCompat.Type.systemBars()) }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        vm.videoPlayer?.let { VideoSurface(it, player, Modifier.fillMaxSize()) }
        Row(
            Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(16.dp)
                .clip(RoundedCornerShape(40.dp)).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoundTextButton("-15", "Back 15 seconds", 64.dp, vm::seekBack)
            PlayPause(player, 76.dp, vm::togglePlayback)
            RoundTextButton("+30", "Forward 30 seconds", 64.dp, vm::seekForward)
            TextButton(onClick = onExit, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Exit full screen", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
        }
    }
}

// WHAT: The show's name and the episode's title and date, in the full player.
@Composable
private fun EpisodeHeading(show: Show?, player: PlayerState, episode: Episode?) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(listOfNotNull(show?.name, episode?.let { fmtDate(it) }?.takeIf { it.isNotBlank() }).joinToString(" · "), fontSize = 17.sp, color = AppColors.Muted)
        Text(player.title, fontSize = 32.sp, fontWeight = FontWeight.Bold, lineHeight = 38.sp)
        StatusLine(player, null, fontSize = 17)
    }
}

// WHAT: A line that says "Connecting…", "Paused" or an error.
// WHY:  It is a "live region", so a screen reader announces each change.
@Composable
private fun StatusLine(player: PlayerState, prefix: String?, fontSize: Int) {
    val (text, isError) = when {
        player.error != null -> player.error to true
        player.isBuffering -> "Loading…" to false
        !player.isPlaying -> "Paused" to false
        player.durationMs > 0 -> timeLeft(player.durationMs - player.positionMs) to false
        else -> "Playing" to false
    }
    Text(
        listOfNotNull(prefix, text).joinToString(" · "), fontSize = fontSize.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
        color = if (isError) AppColors.Error else AppColors.Muted, fontWeight = if (isError) FontWeight.Bold else FontWeight.Normal,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}

// WHAT: The position slider, with time played on the left and the episode's length on the
//       right.
// HOW:  While it is being dragged it shows where the finger is, and the player jumps there
//       only when the finger lifts.
@Composable
private fun Seekbar(vm: PodcastViewModel, player: PlayerState) {
    val dur = player.durationMs
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    val value = if (dragging) dragValue else if (dur > 0) (player.positionMs.toFloat() / dur).coerceIn(0f, 1f) else 0f
    Column {
        Slider(
            value = value,
            onValueChange = { dragging = true; dragValue = it },
            onValueChangeFinished = { if (dur > 0) vm.seekTo((dragValue * dur).toLong()); dragging = false },
            enabled = dur > 0,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics {
                contentDescription = "Position in episode"
                stateDescription = "${clock((value * dur).toLong())} of ${clock(dur)}"
            },
            colors = SliderDefaults.colors(thumbColor = AppColors.Accent, activeTrackColor = AppColors.Accent, inactiveTrackColor = AppColors.Outline),
        )
        Row(Modifier.fillMaxWidth().clearAndSetSemantics { }) {
            Text(clock((value * dur).toLong()), fontSize = 14.sp, color = AppColors.Muted)
            Spacer(Modifier.weight(1f))
            Text(if (dur > 0) clock(dur) else "", fontSize = 14.sp, color = AppColors.Muted)
        }
    }
}

// WHAT: The speed choices: 0.8, 1, 1.25 and 1.5 times normal.
@Composable
private fun SpeedPicker(current: Float, onPick: (Float) -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Speed", fontSize = 16.sp, color = AppColors.Muted, modifier = Modifier.clearAndSetSemantics { })
        listOf(0.8f, 1f, 1.25f, 1.5f).forEach { s ->
            val on = kotlin.math.abs(current - s) < 0.01f
            val label = (if (s == 1f) "1" else s.toString().trimEnd('0').trimEnd('.')) + "x"
            Box(
                Modifier.heightIn(min = 48.dp).widthIn(min = 64.dp).clip(RoundedCornerShape(24.dp))
                    .background(if (on) AppColors.Accent else Color.Transparent)
                    .border(1.dp, if (on) AppColors.Accent else AppColors.Outline, RoundedCornerShape(24.dp))
                    .selectable(selected = on, role = Role.RadioButton) { onPick(s) }
                    .semantics { contentDescription = "Speed $label" }
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, fontSize = 16.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                    color = if (on) AppColors.OnAccent else AppColors.Text)
            }
        }
    }
}

// WHAT: The round play/pause button. It shows a spinning circle while connecting.
@Composable
private fun PlayPause(player: PlayerState, size: Dp, onToggle: () -> Unit) {
    val active = player.isPlaying || player.isBuffering
    Box(
        Modifier.size(size).clip(CircleShape).background(AppColors.Accent)
            .clickable(role = Role.Button, onClick = onToggle)
            .clearAndSetSemantics { contentDescription = if (active) "Pause" else "Play" },
        contentAlignment = Alignment.Center,
    ) {
        when {
            player.isBuffering -> CircularProgressIndicator(Modifier.size(size * 0.36f), color = AppColors.OnAccent, strokeWidth = 4.dp)
            active -> Row(horizontalArrangement = Arrangement.spacedBy(size * 0.09f)) {
                repeat(2) { Box(Modifier.width(size * 0.09f).height(size * 0.34f).clip(RoundedCornerShape(3.dp)).background(AppColors.OnAccent)) }
            }
            else -> Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = AppColors.OnAccent, modifier = Modifier.size(size * 0.5f))
        }
    }
}

// WHAT: A round button showing short text, used for "-15" and "+30". "label" is what a
//       screen reader says.
@Composable
private fun RoundTextButton(text: String, label: String, size: Dp, onClick: () -> Unit) {
    Box(
        Modifier.size(size).clip(CircleShape).border(1.dp, AppColors.Outline, CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .clearAndSetSemantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Text(text, fontSize = (size.value * 0.25f).sp, fontWeight = FontWeight.Bold) }
}

// --------------------------------------------------------------------------- listening history

// WHAT: The card that explains listening history is kept on this tablet only, with the
//       "Clear my listening history" button.
@Composable
private fun ClearHistoryCard(onClear: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(AppColors.Background)
            .border(1.dp, AppColors.Divider, RoundedCornerShape(14.dp)).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Your listening history", fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
        Text("Where you left off is saved on this tablet only. It is never sent anywhere.", fontSize = 15.sp, color = AppColors.Muted, lineHeight = 22.sp)
        TextButton(
            onClick = onClear,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            border = BorderStroke(1.dp, AppColors.Outline),
            shape = RoundedCornerShape(24.dp),
        ) { Text("Clear my listening history", fontSize = 16.sp, color = AppColors.Text) }
    }
}

// WHAT: The "are you sure?" box shown before history is erased, because erasing cannot be
//       undone.
@Composable
private fun ConfirmClear(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Clear your listening history?", fontFamily = Atkinson) },
        text = { Text("This removes every saved place and played mark on this tablet. It can't be undone.", fontSize = 17.sp) },
        confirmButton = { TextButton(onClick = onConfirm, modifier = Modifier.heightIn(min = 48.dp)) { Text("Clear history", fontSize = 17.sp, color = AppColors.Accent, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Keep it", fontSize = 17.sp, color = AppColors.Text) } },
        containerColor = AppColors.Surface,
        titleContentColor = AppColors.Text,
        textContentColor = AppColors.Text,
    )
}

// --------------------------------------------------------------------------- covers

// WHAT: A thin bar showing how much of an episode has been heard.
@Composable
private fun ProgressBar(fraction: Float, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(AppColors.Outline).clearAndSetSemantics { }) {
        Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(AppColors.Accent))
    }
}

// WHAT: A show's cover: its picture if one is packed in the app, otherwise a colored square
//       with the show's initials or name.
@Composable
private fun Cover(show: Show, modifier: Modifier, selected: Boolean = false, showTitle: Boolean) {
    val context = LocalContext.current
    var bitmap by remember(show.cover) { mutableStateOf(CoverCache.peek(show.cover)) }
    LaunchedEffect(show.cover) {
        if (bitmap == null && show.cover != null) bitmap = CoverCache.load(context, show.cover)
    }
    val shape = RoundedCornerShape(14.dp)
    val ring = if (selected) Modifier.border(3.dp, AppColors.Accent, shape) else Modifier
    val image = bitmap
    // Decorative: the show's name is always shown or read next to it.
    if (image != null) {
        Image(image, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = modifier.clip(shape).then(ring).clearAndSetSemantics { })
    } else {
        Box(
            modifier.clip(shape).background(AppColors.Tiles[(show.id.hashCode() and 0x7fffffff) % AppColors.Tiles.size]).then(ring)
                .clearAndSetSemantics { }.padding(12.dp),
            contentAlignment = Alignment.BottomStart,
        ) {
            if (showTitle) Text(show.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 19.sp, lineHeight = 22.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
            else Text(initials(show.name), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 22.sp)
        }
    }
}

// WHAT: Up to two initials from a show's name.
private fun initials(name: String): String =
    name.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }.take(2).joinToString("") { it.take(1).uppercase() }.ifEmpty { "♪" }

// WHAT: Loads cover pictures from inside the app and keeps recent ones in memory.
// WHY:  Covers are packed into the app when it is built, so the app never downloads a
//       picture.
private object CoverCache {
    private val cache = LruCache<String, ImageBitmap>(120)
    fun peek(path: String?): ImageBitmap? = path?.let { cache.get(it) }
    suspend fun load(context: Context, path: String): ImageBitmap? = withContext(Dispatchers.IO) {
        cache.get(path) ?: runCatching {
            context.assets.open(path).use { BitmapFactory.decodeStream(it) }?.asImageBitmap()?.also { cache.put(path, it) }
        }.getOrNull()
    }
}

// --------------------------------------------------------------------------- formatting

// WHAT: How dates are written, for example "Nov 12, 2026".
private val DATE = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)

// WHAT: An episode's date in the tablet's own time zone.
private fun fmtDate(e: Episode): String = e.published?.atZone(ZoneId.systemDefault())?.format(DATE).orEmpty()

// WHAT: A length in seconds written as "42 min" or "1 hr 5 min", rounded to the nearest
//       minute.
private fun fmtDuration(sec: Int): String {
    if (sec <= 0) return ""
    val m = (sec + 30) / 60
    return if (m >= 60) "${m / 60} hr ${m % 60} min" else "$m min"
}

// WHAT: Time remaining written as "12 min left", or "Almost done" for the last minute.
private fun timeLeft(ms: Long): String {
    val m = ((ms.coerceAtLeast(0) + 30_000) / 60_000).toInt()
    return if (m <= 1) "Almost done" else if (m >= 60) "${m / 60} hr ${m % 60} min left" else "$m min left"
}

// WHAT: A time written like a clock: "5:07" or "1:05:07".
private fun clock(ms: Long): String {
    val s = (ms.coerceAtLeast(0) / 1000).toInt()
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s % 3600) / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}
