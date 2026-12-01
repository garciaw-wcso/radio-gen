// ============================================================================
// FILE: podcast/src/main/java/org/washtenaw/sheriff/podcasts/PlaybackService.kt
// Copyright (c) 2026 Washtenaw County Sheriff's Office. See the file LICENSE.
// SPDX-License-Identifier: BSD-3-Clause
// STATUS: Has been started on a tablet. Video playback is written and
//         compiles but has NOT YET BEEN RUN ON A TABLET.
//
// WHAT IS THIS FILE?
//   The player. It runs in the background, so an episode keeps playing
//   when the screen is off. It also saves the listening place every few
//   seconds, and holds one of the app's locks.
//
// WHY DOES IT MATTER?
//   Anything that asks the player to play can only name an episode by
//   "show ID/episode ID", and the show must be on the approved list.
//   Whatever address the request carries is thrown away and rebuilt from
//   the relay's address. The player's connections all go through the
//   relay-only client in Data.kt.
//
// WHAT HAPPENS IF IT IS REMOVED OR BROKEN?
//   Nothing would play.
//
// WORKS WITH:
//   Data.kt               the approved shows, the relay connection, the history store.
//   PodcastViewModel.kt   the screen's remote control for this player.
//
// NEVER CHANGE WITHOUT REVIEW:
//   - The whole of LockedSessionCallback.
//   - The line that builds "dataSource" from relay.http. Do not give the
//     player any other way to make connections. docs/DESIGN.md lists
//     every protection and how they fit together.
// ============================================================================
package org.washtenaw.sheriff.podcasts

import android.app.PendingIntent
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

// WHAT: The background part of the app that owns the player.
// HOW:  Android calls this kind of part a "service". A "media session" is Android's
//       standard way for a player to accept commands from its own screen, the notification
//       and headset buttons.
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {

    private var session: MediaSession? = null
    private lateinit var progress: ProgressStore
    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate() {
        super.onCreate()
        val relay = Relay.get(this)
        val shows = ShowList.get(this)
        progress = ProgressStore(this)

        // WHAT: Make the player fetch everything through the relay-only client from
        //       Data.kt.
        val dataSource = OkHttpDataSource.Factory(relay.http)
            .setUserAgent("${getString(R.string.app_name)}/${BuildConfig.VERSION_NAME}")

        // WHAT: Create the player.
        // HOW:  It is set up for speech. It goes quiet when another app needs the speaker,
        //       pauses when headphones are unplugged, and keeps the network awake while
        //       playing. The skip buttons go back 15 seconds and forward 30.
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSource))
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(15_000)
            .setSeekForwardIncrementMs(30_000)
            .build()
        // WHAT: Start saving the listening place. See ProgressSaver below.
        player.addListener(ProgressSaver(player))

        // WHAT: What tapping the playback notification does: open this app's screen.
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        // WHAT: Open the player for commands, with LockedSessionCallback deciding what is
        //       accepted.
        session = MediaSession.Builder(this, player)
            .setSessionActivity(openApp)
            .setCallback(LockedSessionCallback(shows, relay, packageName))
            .build()
    }

    // WHAT: Hand the session to whoever connects. What they may do is decided in
    //       LockedSessionCallback.
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    // WHAT: When the app is swiped away, stop the service unless something is playing.
    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    // WHAT: When the service ends, save the place one last time, then free the player.
    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        session?.run {
            saveNow(player)
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }

    // WHAT: The last known length of each episode played in this session.
    // WHY:  When the player moves to another episode it forgets the old one's length, which
    //       is needed to save the old one's place correctly.
    private val durations = HashMap<String, Long>()

    // WHAT: Save the place in whatever is playing, unless the episode's length is not known
    //       yet.
    private fun saveNow(player: Player) {
        val item = player.currentMediaItem ?: return
        val dur = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: return // not loaded yet
        durations[item.mediaId] = dur
        save(item, player.currentPosition, dur)
    }

    // WHAT: Pass one episode's place to the history store in Data.kt.
    private fun save(item: MediaItem, positionMs: Long, durationMs: Long) {
        val showId = item.mediaMetadata.extras?.getString(EXTRA_SHOW) ?: return
        progress.save(item.mediaId, showId, item.mediaMetadata.title?.toString().orEmpty(), positionMs, durationMs)
    }

    // WHAT: Decides when to save the listening place.
    // HOW:  Every 5 seconds while playing, and at once whenever playback pauses, the
    //       listener skips, or the episode changes. When an episode reaches its end it is
    //       marked as played.
    private inner class ProgressSaver(private val player: ExoPlayer) : Player.Listener {
        private val tick = object : Runnable {
            override fun run() {
                if (player.isPlaying) saveNow(player)
                handler.postDelayed(this, 5_000)
            }
        }

        init { handler.postDelayed(tick, 5_000) }

        // WHAT: Save when playback stops or pauses.
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!isPlaying) saveNow(player)
        }

        // WHAT: Save when the listener skips. When the player moves to a different episode,
        //       save the exact place in the one being left.
        override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK) saveNow(player)
            // Switching episodes: keep the exact place in the one being left.
            if (reason == Player.DISCONTINUITY_REASON_REMOVE || reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) {
                val oldItem = old.mediaItem ?: return
                val dur = durations[oldItem.mediaId] ?: return
                save(oldItem, old.positionMs, dur)
            }
        }

        // WHAT: Mark an episode as played when it reaches its end.
        override fun onPlaybackStateChanged(state: Int) {
            if (state == Player.STATE_ENDED) {
                val item = player.currentMediaItem ?: return
                val showId = item.mediaMetadata.extras?.getString(EXTRA_SHOW) ?: return
                progress.markPlayed(item.mediaId, showId, item.mediaMetadata.title?.toString().orEmpty(),
                    player.duration.takeIf { it != C.TIME_UNSET } ?: 0L)
            }
        }
    }

    companion object {
        // WHAT: The label under which an episode's show ID is attached to it inside the
        //       player.
        const val EXTRA_SHOW = "show"
    }
}

// WHAT: The lock on play requests.
// WHY:  A controller could try to send the player an address of its own. This makes that
//       impossible.
// HOW:  Only an ID of the form "show ID/episode ID" is read from a request. The show must
//       be on the approved list. The address is then built from the relay's own address.
//       Controllers from any other app, should one ever connect, may play and pause but
//       cannot choose what is played.
private class LockedSessionCallback(
    private val shows: ShowList,
    private val relay: Relay,
    private val ownPackage: String,
) : MediaSession.Callback {

    // WHAT: Decide what a newly connected controller may do. This app's own screen gets
    //       everything. Any other app has the two "choose what to play" commands taken
    //       away.
    @OptIn(UnstableApi::class)
    override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
        val base = super.onConnect(session, controller)
        if (controller.packageName == ownPackage) return base
        val transportOnly = base.availablePlayerCommands.buildUpon()
            .remove(Player.COMMAND_SET_MEDIA_ITEM)
            .remove(Player.COMMAND_CHANGE_MEDIA_ITEMS)
            .build()
        return MediaSession.ConnectionResult.accept(base.availableSessionCommands, transportOnly)
    }

    // WHAT: Called whenever a controller asks to play something.
    // HOW:  Each ID must be two 16-character codes joined by a slash, and the first must be
    //       an approved show. If even one fails, the whole request is refused.
    override fun onAddMediaItems(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        mediaItems: MutableList<MediaItem>,
    ): ListenableFuture<MutableList<MediaItem>> {
        val resolved = mediaItems.mapNotNull { item ->
            val parts = item.mediaId.split("/")
            if (parts.size != 2 || !ID.matches(parts[0]) || !ID.matches(parts[1]) || shows.show(parts[0]) == null) return@mapNotNull null
            item.buildUpon().setUri(relay.mediaUrl(parts[0], parts[1])).build()
        }
        return if (resolved.isNotEmpty() && resolved.size == mediaItems.size) {
            Futures.immediateFuture(resolved.toMutableList())
        } else {
            Futures.immediateFailedFuture(SecurityException("Episode is not from an approved show"))
        }
    }

    companion object {
        // WHAT: The exact shape an ID must have: 16 characters, each a digit or a letter
        //       from a to f.
        private val ID = Regex("^[0-9a-f]{16}$")
    }
}
