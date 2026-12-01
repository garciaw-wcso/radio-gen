// ============================================================================
// FILE: app/src/main/java/org/washtenaw/sheriff/radio/RadioViewModel.kt
// Copyright (c) 2026 Washtenaw County Sheriff's Office. See the file LICENSE.
// SPDX-License-Identifier: BSD-3-Clause
// STATUS: Has been run on a tablet.
//
// WHAT IS THIS FILE?
//   The go-between for the screen and the player. The screen tells it what
//   the user tapped. It tells the player what to do, and tells the screen
//   what the player is doing.
//
// WHY DOES IT EXIST?
//   The player runs in the background (PlaybackService.kt) so sound
//   continues when the screen is off. The screen can be torn down and
//   redrawn at any time, for example when the tablet is rotated. Something
//   has to outlive the screen and keep the two connected.
//
// WHAT HAPPENS IF IT IS REMOVED OR BROKEN?
//   The screen would show the stations but tapping them would do nothing.
//
// WORKS WITH:
//   ui/RadioScreen.kt    reads "state" and calls play, togglePlayback, setVolume.
//   PlaybackService.kt   the player this file controls.
// ============================================================================
package org.washtenaw.sheriff.radio

import android.app.Application
import android.content.ComponentName
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

// WHAT: A snapshot of everything the screen needs to draw the player: which station,
//       whether it is playing or still connecting, the song title if the station sends one,
//       an error message if something went wrong, and the volume.
data class PlayerUiState(
    val station: Station? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val nowPlaying: String? = null,
    val error: String? = null,
    /** App volume, 0f..1f, on top of the tablet's own volume buttons. */
    val volume: Float = 1f,
)

class RadioViewModel(app: Application) : AndroidViewModel(app) {

    // WHAT: The approved station list, for the screen to show.
    val whitelist: Whitelist = Whitelist.get(app)

    // WHAT: The current snapshot. The screen watches it and redraws whenever it changes.
    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    // WHAT: The remote control for the player. Empty until the connection to the player is
    //       made.
    private var controller: MediaController? = null

    // WHAT: Asks to be told whenever anything about the player changes, and refreshes the
    //       snapshot each time.
    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = sync(player)
    }

    // WHAT: Start connecting to the player. Connecting takes a moment, so the result
    //       arrives later (a "future").
    private val controllerFuture = MediaController.Builder(
        app, SessionToken(app, ComponentName(app, PlaybackService::class.java)),
    ).buildAsync()

    // WHAT: When the connection is ready, keep the remote control, start listening, and
    //       take a first snapshot.
    init {
        controllerFuture.addListener({
            controller = runCatching { controllerFuture.get() }.getOrNull()?.also {
                it.addListener(listener)
                sync(it)
            }
        }, ContextCompat.getMainExecutor(app))
    }

    // WHAT: Play a station the user tapped.
    // HOW:  If that station is already playing or connecting, do nothing. Otherwise hand
    //       the player the station and start. Only the station's ID matters here. The
    //       player looks the address up itself (see LockedSessionCallback in
    //       PlaybackService.kt).
    fun play(station: Station) {
        val c = controller ?: return
        if (c.currentMediaItem?.mediaId == station.id && (c.isPlaying || c.playbackState == Player.STATE_BUFFERING)) return
        c.setMediaItem(station.toMediaItem())
        c.prepare()
        c.play()
    }

    // WHAT: The play/stop button.
    // WHY:  Radio is live. Pausing would resume minutes behind the broadcast, so "pause" is
    //       a full stop and "play" reconnects to the live broadcast.
    fun togglePlayback() {
        val c = controller ?: return
        if (c.isPlaying || c.playbackState == Player.STATE_BUFFERING) {
            c.stop()
        } else if (c.mediaItemCount > 0) {
            c.prepare()
            c.play()
        }
    }

    // WHAT: Set the app's own volume, from 0 (silent) to 1 (full). This works on top of the
    //       tablet's volume buttons.
    fun setVolume(value: Float) {
        controller?.volume = value.coerceIn(0f, 1f)
    }

    // WHAT: Take a fresh snapshot of the player for the screen.
    // HOW:  The song title is shown only if this build allows it, and only if it differs
    //       from the station's name (many stations send their own name as the "title").
    private fun sync(p: Player) {
        val station = whitelist.station(p.currentMediaItem?.mediaId)
        val title = p.mediaMetadata.title?.toString()
            ?.takeIf { BuildConfig.SHOW_NOW_PLAYING && it.isNotBlank() && it != station?.name }
        _state.value = PlayerUiState(
            station = station,
            isPlaying = p.isPlaying,
            isBuffering = p.playbackState == Player.STATE_BUFFERING && p.playWhenReady,
            nowPlaying = title,
            error = p.playerError?.let(::describe),
            volume = p.volume,
        )
    }

    // WHAT: Turn a technical error into a sentence a listener can act on.
    // HOW:  Three cases: the lock refused a connection, the network could not be reached,
    //       or anything else.
    private fun describe(e: PlaybackException): String {
        val blocked = generateSequence(e as Throwable) { it.cause }.any { it is BlockedHostException }
        return when {
            blocked -> "This station tried to connect to a server that isn't approved, so it was stopped."
            e.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                e.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                "Can't reach this station right now. Trying again…"
            else -> "This station isn't playing right now. Try again later or pick another station."
        }
    }

    // WHAT: Tidy up when the screen is closed for good: stop listening and let go of the
    //       remote control. The player itself keeps running if something is playing.
    override fun onCleared() {
        controller?.removeListener(listener)
        MediaController.releaseFuture(controllerFuture)
        super.onCleared()
    }
}
