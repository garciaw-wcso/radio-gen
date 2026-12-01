// ============================================================================
// FILE: app/src/main/java/org/washtenaw/sheriff/radio/PlaybackService.kt
// Copyright (c) 2026 Washtenaw County Sheriff's Office. See the file LICENSE.
// SPDX-License-Identifier: BSD-3-Clause
// STATUS: Has been run on a tablet.
//
// WHAT IS THIS FILE?
//   The player. It runs in the background, so a station keeps playing when
//   the screen is off or another app is in front. It also holds two of the
//   app's locks.
//
// WHY DOES IT MATTER?
//   Lock 1, the network: every connection the player makes goes through
//   the check in HostAllowlist.kt, including every redirect.
//   Lock 2, the request: anything that asks the player to play can only
//   name a station by its ID. Whatever address it sends is thrown away and
//   replaced by the address packed in the app.
//
// WHAT HAPPENS IF IT IS REMOVED OR BROKEN?
//   Nothing would play.
//
// WORKS WITH:
//   Whitelist.kt        the approved stations and site names.
//   HostAllowlist.kt    the network check.
//   RadioViewModel.kt   the screen's remote control for this player.
//
// NEVER CHANGE WITHOUT REVIEW:
//   - Both lines that install "lock" on the network client.
//   - The whole of LockedSessionCallback.
//   - Do not give the player any other way to make connections.
//     docs/DESIGN.md explains how the protections fit together.
// ============================================================================
package org.washtenaw.sheriff.radio

import android.app.PendingIntent
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

// WHAT: The background part of the app that owns the player.
// HOW:  Android calls this kind of part a "service". A "media session" is Android's
//       standard way for a player to accept play and stop commands from its own screen, the
//       notification and headset buttons.
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {

    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val whitelist = Whitelist.get(this)
        // WHAT: Build the network check from the approved site names.
        val lock = AllowlistInterceptor(HostAllowlist(whitelist.allowedHosts))

        // WHAT: The one network client the player is allowed to use.
        // HOW:  The check is installed twice. "addInterceptor" sees the address the player
        //       asked for. "addNetworkInterceptor" sees every address actually contacted,
        //       including each step of a redirect. Nothing is saved to disk
        //       ("cache(null)").
        val http = OkHttpClient.Builder()
            .addInterceptor(lock)          // the URL the player asked for
            .addNetworkInterceptor(lock)   // every redirect hop actually fetched
            .cache(null)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()

        // WHAT: Tell the player to fetch everything through that client, and how to name
        //       itself to station servers (the app's name and version).
        val dataSource = OkHttpDataSource.Factory(http)
            .setUserAgent("${getString(R.string.app_name)}/${BuildConfig.VERSION_NAME}")

        // WHAT: Create the player.
        // HOW:  It asks Android for "audio focus", so it goes quiet when another app needs
        //       the speaker. It stops when headphones are unplugged. It keeps the network
        //       awake while playing.
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSource))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)   // stop when headphones are unplugged
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        // WHAT: Reconnect automatically when a live stream drops. See Reconnector below.
        player.addListener(Reconnector(player))

        // WHAT: What tapping the playback notification does: open this app's screen.
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        // WHAT: Open the player for commands, with Lock 2 (LockedSessionCallback) deciding
        //       what is accepted.
        session = MediaSession.Builder(this, player)
            .setSessionActivity(openApp)
            .setCallback(LockedSessionCallback(whitelist, packageName))
            .build()
    }

    // WHAT: Hand the session to whoever connects. What they may do with it is decided in
    //       LockedSessionCallback.
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    // WHAT: When the app is swiped away, stop the service unless something is playing.
    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    // WHAT: Free the player and the session when the service ends.
    override fun onDestroy() {
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}

// WHAT: Lock 2. Decides what a connected controller may ask the player to do.
// WHY:  A controller could try to send the player an address of its own. This makes that
//       impossible.
// HOW:  Only a station ID is ever read from a request. The address is looked up in the
//       packed list. Controllers from any other app, should one ever connect, may play,
//       stop and change volume, but cannot choose what is played.
@OptIn(UnstableApi::class)
private class LockedSessionCallback(
    private val whitelist: Whitelist,
    private val ownPackage: String,
) : MediaSession.Callback {

    // WHAT: Decide what a newly connected controller may do.
    // HOW:  This app's own screen gets everything. Any other app has the two "choose what
    //       to play" commands taken away.
    override fun onConnect(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
    ): MediaSession.ConnectionResult {
        val base = super.onConnect(session, controller)
        if (controller.packageName == ownPackage) return base
        val transportOnly = base.availablePlayerCommands.buildUpon()
            .remove(Player.COMMAND_SET_MEDIA_ITEM)
            .remove(Player.COMMAND_CHANGE_MEDIA_ITEMS)
            .build()
        return MediaSession.ConnectionResult.accept(base.availableSessionCommands, transportOnly)
    }

    // WHAT: Called whenever a controller asks to play something.
    // HOW:  Look up each requested ID in the packed list and rebuild the request from the
    //       list. If even one ID is not on the list, refuse the whole request.
    override fun onAddMediaItems(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        mediaItems: MutableList<MediaItem>,
    ): ListenableFuture<MutableList<MediaItem>> {
        val resolved = mediaItems.mapNotNull { whitelist.station(it.mediaId)?.toMediaItem() }
        return if (resolved.size == mediaItems.size && resolved.isNotEmpty()) {
            Futures.immediateFuture(resolved.toMutableList())
        } else {
            Futures.immediateFailedFuture(SecurityException("Station is not on the whitelist"))
        }
    }
}

// WHAT: Tries again when a live stream drops.
// WHY:  Internet radio connections fail often and usually recover within seconds.
// HOW:  Wait 2 seconds, then 4, 8, 16 and so on up to 30, for at most 6 tries. A connection
//       refused by the lock is never retried. The count starts over once a stream is
//       playing again or the station is changed.
private class Reconnector(private val player: ExoPlayer) : Player.Listener {
    private val handler = Handler(Looper.getMainLooper())
    private var attempts = 0

    // WHAT: Called when the player reports an error. Decides whether and when to retry.
    override fun onPlayerError(error: PlaybackException) {
        val blocked = generateSequence(error as Throwable) { it.cause }.any { it is BlockedHostException }
        if (blocked || attempts >= MAX_ATTEMPTS || !player.playWhenReady) return
        val retryable = error.errorCode in RETRYABLE
        if (!retryable) return
        val delayMs = (2_000L shl attempts).coerceAtMost(30_000L)
        attempts++
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({
            if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) player.seekToDefaultPosition()
            player.prepare()
        }, delayMs)
    }

    // WHAT: Once sound is playing again, forget earlier failures.
    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == Player.STATE_READY) attempts = 0
    }

    // WHAT: When the station changes, forget earlier failures and cancel any retry that was
    //       waiting.
    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        attempts = 0
        handler.removeCallbacksAndMessages(null)
    }

    companion object {
        // WHAT: The most retries in a row before giving up and showing the error.
        private const val MAX_ATTEMPTS = 6
        // WHAT: The kinds of error worth retrying: network trouble, a bad answer from the
        //       station's server, or falling too far behind a live stream.
        private val RETRYABLE = setOf(
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
            PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        )
    }
}
