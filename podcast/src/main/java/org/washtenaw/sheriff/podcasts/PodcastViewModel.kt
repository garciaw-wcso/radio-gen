// ============================================================================
// FILE: podcast/src/main/java/org/washtenaw/sheriff/podcasts/PodcastViewModel.kt
// Copyright (c) 2026 Washtenaw County Sheriff's Office. See the file LICENSE.
// SPDX-License-Identifier: BSD-3-Clause
// STATUS: Has been started on a tablet. Video playback is written and
//         compiles but has NOT YET BEEN RUN ON A TABLET.
//
// WHAT IS THIS FILE?
//   The go-between for the screen and everything behind it. It loads each
//   show's episodes, passes the user's taps to the player, and tells the
//   screen what the player is doing.
//
// WHY DOES IT EXIST?
//   The player runs in the background and the screen can be torn down and
//   redrawn at any time, for example when the tablet is rotated. Something
//   has to outlive the screen and keep the two connected.
//
// WHAT HAPPENS IF IT IS REMOVED OR BROKEN?
//   The screen would have no shows, no episodes and no working buttons.
//
// WORKS WITH:
//   ui/PodcastScreen.kt   reads the three "StateFlow" values and calls the functions.
//   PlaybackService.kt    the player this file controls.
//   Data.kt               shows, the relay connection and listening history.
//
// A NOTE ON ORDER
//   Kotlin sets up the lines of a class from top to bottom. "gate" must
//   stay above the "init" block, because init uses it. With the order
//   reversed the app stops the moment it opens. That happened once.
// ============================================================================
package org.washtenaw.sheriff.podcasts

import android.app.Application
import android.content.ComponentName
import android.content.SharedPreferences
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.Instant

// WHAT: The three things that can be true of a show's episode list: still loading, loaded,
//       or failed with a message. "stale" means the list shown is a saved copy from
//       earlier.
sealed interface EpisodesState {
    data object Loading : EpisodesState
    data class Loaded(val episodes: List<Episode>, val stale: Boolean = false) : EpisodesState
    data class Failed(val message: String) : EpisodesState
}

// WHAT: A snapshot of everything the screen needs to draw the player: which episode,
//       playing or connecting, the place and length in thousandths of a second, the speed,
//       an error message if any, and the shape of the video picture.
data class PlayerState(
    val key: String? = null,
    val showId: String? = null,
    val title: String = "",
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val speed: Float = 1f,
    val error: String? = null,
    /** Width / height of the playing video, or 0 when the episode has no picture. */
    val videoAspect: Float = 0f,
) {
    // WHAT: Whether a picture is being played, as opposed to sound only.
    val hasVideo: Boolean get() = videoAspect > 0f
}

class PodcastViewModel(app: Application) : AndroidViewModel(app) {

    // WHAT: The approved shows, for the screen to display.
    val shows: ShowList = ShowList.get(app)
    private val relay = Relay.get(app)
    private val store = ProgressStore(app)

    // WHAT: Each show's episode list (or its loading or failed state), by show ID. The
    //       screen watches it.
    private val _episodes = MutableStateFlow<Map<String, EpisodesState>>(emptyMap())
    val episodes: StateFlow<Map<String, EpisodesState>> = _episodes.asStateFlow()

    // WHAT: The current player snapshot. The screen watches it.
    private val _player = MutableStateFlow(PlayerState(speed = store.speed))
    val player: StateFlow<PlayerState> = _player.asStateFlow()

    // WHAT: A counter that goes up each time saved listening history changes.
    // WHY:  The screen watches the counter. When it changes, the screen reads the history
    //       again.
    private val _progressVersion = MutableStateFlow(0)
    val progressVersion: StateFlow<Int> = _progressVersion.asStateFlow()

    // WHAT: Lets at most 4 shows load their episodes at the same moment.
    // WHY:  Asking for every show at once would flood a slow connection.
    // NOTE: This line must stay above the "init" block. See "A NOTE ON ORDER" at the top of
    //       the file.
    private val gate = Semaphore(4)

    // WHAT: Asks Android to say when saved history changes, and bumps the counter.
    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> _progressVersion.update { it + 1 } }

    // WHAT: The remote control for the player. Empty until the connection is made.
    private var controller: MediaController? = null

    // WHAT: The same remote control, handed to the screen so it can draw video.
    val videoPlayer: Player? get() = controller
    // WHAT: Start connecting to the player. The result arrives a moment later.
    private val controllerFuture = MediaController.Builder(
        app, SessionToken(app, ComponentName(app, PlaybackService::class.java)),
    ).buildAsync()

    // WHAT: Asks to be told whenever anything about the player changes, and refreshes the
    //       snapshot each time.
    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = sync(player)
    }

    // WHAT: Runs once at start. Begins watching the history, finishes connecting to the
    //       player and applies the saved speed, refreshes the snapshot twice a second while
    //       playing (so the position slider moves), and starts loading every show's
    //       episodes.
    init {
        store.prefs.registerOnSharedPreferenceChangeListener(prefListener)
        controllerFuture.addListener({
            controller = runCatching { controllerFuture.get() }.getOrNull()?.also {
                it.addListener(listener)
                it.setPlaybackSpeed(store.speed)
                sync(it)
            }
        }, ContextCompat.getMainExecutor(app))
        // Position ticker for the slider while playing.
        viewModelScope.launch {
            while (true) {
                delay(500)
                controller?.let { if (it.isPlaying) sync(it) }
            }
        }
        refreshAll()
    }

    // ------------------------------------------------------------------ episodes

    // WHAT: Load, or reload, the episodes of every show.
    fun refreshAll() {
        shows.shows.forEach { s -> load(s.id) }
    }

    // WHAT: Load one show's episodes.
    // HOW:  Show the saved copy at once if there is one. Then ask the relay in the
    //       background. If the relay answers, show the fresh list. If it does not, keep the
    //       saved copy, or show a message if there is none.
    fun load(showId: String) {
        val cached = relay.cached(showId)
        _episodes.update { it + (showId to (cached?.let { c -> EpisodesState.Loaded(c, stale = true) } ?: EpisodesState.Loading)) }
        viewModelScope.launch {
            val result = gate.withPermit { withContext(Dispatchers.IO) { runCatching { relay.fetch(showId) } } }
            _episodes.update { map ->
                map + (showId to result.fold(
                    onSuccess = { EpisodesState.Loaded(it) },
                    onFailure = { e -> cached?.let { EpisodesState.Loaded(it, stale = true) } ?: EpisodesState.Failed(friendly(e)) },
                ))
            }
        }
    }

    // WHAT: Turn a loading error into a sentence a listener can act on.
    private fun friendly(e: Throwable): String = when (e) {
        is java.net.UnknownHostException, is java.net.ConnectException, is java.net.SocketTimeoutException ->
            "Can't reach the podcast server right now. Check the tablet's connection and try again."
        else -> e.message ?: "Couldn't load episodes."
    }

    // WHAT: The episodes currently loaded for a show (empty while loading).
    fun episodesOf(showId: String): List<Episode> = (_episodes.value[showId] as? EpisodesState.Loaded)?.episodes.orEmpty()

    // WHAT: What is remembered about one episode.
    fun progress(key: String): Progress? = store.get(key)
    // WHAT: Episodes started but not finished, most recent first.
    fun inProgress(): List<Progress> = store.inProgress()

    // WHAT: Whether an episode gets the "NEW" tag: published within the last 7 days and not
    //       started.
    fun isNew(e: Episode): Boolean {
        val pub = e.published ?: return false
        if (Duration.between(pub, Instant.now()).toDays() >= 7) return false
        val p = store.get(e.key)
        return p == null || (p.positionMs < 15_000 && !p.played)
    }

    // WHAT: How many new episodes a show has, for the number shown on its cover.
    fun newCount(showId: String): Int = episodesOf(showId).count { isNew(it) }

    // ------------------------------------------------------------------ playback

    // WHAT: Play an episode tapped in a show's list.
    fun play(e: Episode) = start(e.key, e.showId, e.title)

    // WHAT: Play an episode tapped in the "In progress" list.
    fun resume(p: Progress) = start(p.key, p.showId, p.title)

    // WHAT: Start an episode, from where it was left off if it was not finished.
    // HOW:  If it is already the current episode, just carry on playing (from the start, if
    //       it had ended). Otherwise hand the player the episode's ID, title, show name and
    //       cover. No address is given. The player builds it (LockedSessionCallback in
    //       PlaybackService.kt).
    private fun start(key: String, showId: String, title: String) {
        val c = controller ?: return
        if (c.currentMediaItem?.mediaId == key) {
            if (c.playbackState == Player.STATE_ENDED) c.seekToDefaultPosition()
            if (!c.isPlaying) { c.prepare(); c.play() }
            return
        }
        val show = shows.show(showId) ?: return
        val saved = store.get(key)
        val startAt = if (saved != null && !saved.played) saved.positionMs else 0L
        val item = MediaItem.Builder()
            .setMediaId(key)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(show.name)
                    .setIsPlayable(true)
                    .setIsBrowsable(false)
                    .setExtras(Bundle().apply { putString(PlaybackService.EXTRA_SHOW, showId) })
                    .apply { show.cover?.let { setArtworkUri(android.net.Uri.parse("asset:///$it")) } }
                    .build()
            )
            .build()
        c.setMediaItem(item, startAt)
        c.prepare()
        c.play()
    }

    // WHAT: The play/pause button. Unlike live radio, pausing keeps the place.
    fun togglePlayback() {
        val c = controller ?: return
        if (c.isPlaying || (c.playWhenReady && c.playbackState == Player.STATE_BUFFERING)) c.pause()
        else if (c.mediaItemCount > 0) {
            if (c.playbackState == Player.STATE_ENDED) c.seekToDefaultPosition()
            if (c.playbackState == Player.STATE_IDLE || c.playbackState == Player.STATE_ENDED) c.prepare()
            c.play()
        }
    }

    // WHAT: The skip buttons (back 15 seconds, forward 30) and the position slider.
    fun seekBack() { controller?.seekBack() }
    fun seekForward() { controller?.seekForward() }
    fun seekTo(ms: Long) { controller?.seekTo(ms.coerceAtLeast(0)); controller?.let(::sync) }

    // WHAT: Change the playback speed and remember it.
    fun setSpeed(speed: Float) {
        store.speed = speed
        controller?.setPlaybackSpeed(speed)
        _player.update { it.copy(speed = speed) }
    }

    // WHAT: "Clear my listening history".
    // HOW:  First stop playback and take the current episode out of the player, so the
    //       player cannot save its place again. Wait a little over half a second for the
    //       player's last save to land. Then erase everything and set the speed back to
    //       normal.
    fun clearHistory() {
        controller?.let { it.stop(); it.clearMediaItems(); it.setPlaybackSpeed(1f) }
        viewModelScope.launch {
            delay(600) // let the player's final save land before wiping
            store.clear()
            _player.update { it.copy(speed = 1f) }
            _progressVersion.update { it + 1 } // clear() doesn't notify listeners on older Android
        }
    }

    // WHAT: Take a fresh snapshot of the player for the screen.
    // HOW:  The video shape is reported only when this build allows video. In an audio-only
    //       build a video file plays as sound alone.
    private fun sync(p: Player) {
        val item = p.currentMediaItem
        _player.value = PlayerState(
            key = item?.mediaId,
            showId = item?.mediaMetadata?.extras?.getString(PlaybackService.EXTRA_SHOW),
            title = item?.mediaMetadata?.title?.toString().orEmpty(),
            isPlaying = p.isPlaying,
            isBuffering = p.playbackState == Player.STATE_BUFFERING && p.playWhenReady,
            positionMs = p.currentPosition.coerceAtLeast(0),
            durationMs = p.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0L,
            speed = p.playbackParameters.speed,
            error = p.playerError?.let(::describe),
            videoAspect = p.videoSize.let { v ->
                if (BuildConfig.VIDEO_MAX_HEIGHT > 0 && v.width > 0 && v.height > 0) v.width * v.pixelWidthHeightRatio / v.height else 0f
            },
        )
    }

    // WHAT: Turn a playback error into a sentence a listener can act on.
    private fun describe(e: PlaybackException): String {
        val blocked = generateSequence(e as Throwable) { it.cause }.any { it is BlockedHostException }
        return when {
            blocked -> "This episode tried to load from a server that isn't approved, so it was stopped."
            e.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                e.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                "Can't reach the podcast server right now. Try again in a minute."
            e.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ->
                "This episode isn't available right now. It may have been removed."
            else -> "This episode won't play right now. Try another one."
        }
    }

    // WHAT: Tidy up when the screen is closed for good. The player keeps running if
    //       something is playing.
    override fun onCleared() {
        store.prefs.unregisterOnSharedPreferenceChangeListener(prefListener)
        controller?.removeListener(listener)
        MediaController.releaseFuture(controllerFuture)
        super.onCleared()
    }
}
