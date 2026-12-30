package com.novabox.tv.player

import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * The small picture above the timeline while scrubbing a film or episode (2.12): the frame playback would start at.
 *
 * It comes from the player itself, not from a second copy of the stream: providers often allow one stream at a
 * time, and a TV may not have a second video decoder to spare. So while the viewer moves along the timeline the
 * video is paused behind a still of where it was ([frozen]), the player goes to the spot they stopped on, and the
 * frame it draws there is copied small. Starting from that spot is then immediate, as it is already loaded.
 *
 * [seek] moves the player; [capture] copies what it shows, at most that many pixels wide. Main thread only.
 */
internal class ScrubPreview(
    private val player: Player,
    private val scope: CoroutineScope,
    private val seek: (Long) -> Unit,
    private val capture: suspend (Int) -> Bitmap?,
) : Player.Listener {
    /** Where playback was when the scrubbing began; null when not scrubbing. */
    var from by mutableStateOf<Long?>(null); private set
    /** Whether playback carries on after the scrubbing. */
    var resume = false
    /** The latest small picture, and the spot it belongs to (-1: none). */
    var picture by mutableStateOf<Bitmap?>(null); private set
    var pictureAt by mutableLongStateOf(-1L); private set
    /** Covers the video while the player looks elsewhere. */
    var frozen by mutableStateOf<Bitmap?>(null); private set
    /** This TV won't let the picture be copied: scrub with the time only, as before. */
    var unavailable by mutableStateOf(false); private set

    /** Where the player was last sent for a picture; -1 when it hasn't moved. */
    private var sought = -1L
    private var drawn: CompletableDeferred<Unit>? = null
    private var loading: Job? = null
    private var settling: Job? = null

    /** The viewer moved to [target]. The player follows once they pause there, not at every step. */
    fun moveTo(target: Long) {
        if (unavailable) return
        if (from == null) {
            settling?.cancel()
            from = player.currentPosition.coerceAtLeast(0)
            resume = player.playWhenReady
            player.pause()
        }
        loading?.cancel()
        loading = scope.launch {
            if (frozen == null) frozen = capture(FROZEN_WIDTH)
            // Nothing to copy: leave the video alone and let it play on.
            if (frozen == null) { unavailable = player.playbackState == Player.STATE_READY; end(); if (resume) player.play(); return@launch }
            if (pictureAt == target) return@launch
            delay(STEADY_MS)
            // The very end would finish the film instead of showing a frame.
            val spot = if (player.duration > 0) target.coerceIn(0L, (player.duration - END_MS).coerceAtLeast(0)) else target
            if (!goTo(spot, LOAD_MS)) return@launch
            // The frame is handed to the screen a moment after the player says it is drawn; the second copy is
            // for TVs that take longer.
            for (wait in longArrayOf(100, 300)) {
                delay(wait)
                capture(PICTURE_WIDTH)?.let { picture = it; pictureAt = target }
            }
        }
    }

    /** Playback goes on from [target]. */
    fun commit(target: Long) {
        if (from == null) { seek(target); return }
        val there = sought == target && player.playbackState != Player.STATE_ENDED
        end()
        settle(if (there) null else target)
    }

    /** Back to where playback was. */
    fun cancel() {
        val back = from ?: return
        val moved = sought >= 0
        end()
        settle(back.takeIf { moved })
    }

    /** The screen is going away: back to where playback was, at once and without playing. */
    fun stop() {
        settling?.cancel()
        val back = from
        val moved = sought >= 0
        end()
        frozen = null
        if (back != null && moved) seek(back)
    }

    private fun end() {
        loading?.cancel()
        from = null; sought = -1; picture = null; pictureAt = -1
    }

    /** Plays on, from [spot] if the player isn't there yet; the still stays until the right picture is up. */
    private fun settle(spot: Long?) {
        settling?.cancel()
        if (resume) player.play()
        if (spot == null) { frozen = null; return }
        settling = scope.launch { goTo(spot, SETTLE_MS); sought = -1; delay(60); frozen = null }
    }

    private suspend fun goTo(spot: Long, timeout: Long): Boolean {
        val d = CompletableDeferred<Unit>()
        drawn = d
        sought = spot
        seek(spot)
        return withTimeoutOrNull(timeout) { d.await() } != null
    }

    override fun onRenderedFirstFrame() { drawn?.complete(Unit) }

    // In case a player doesn't report the frame after a jump: ready means it has one.
    override fun onPlaybackStateChanged(state: Int) {
        val d = drawn ?: return
        if (state == Player.STATE_READY && !d.isCompleted) scope.launch { delay(400); d.complete(Unit) }
    }

    // The screen's own error handling takes over from here.
    override fun onPlayerError(error: PlaybackException) { settling?.cancel(); end(); frozen = null }

    companion object {
        const val PICTURE_WIDTH = 480
        const val FROZEN_WIDTH = 1280
        const val STEADY_MS = 250L
        const val LOAD_MS = 10_000L
        const val SETTLE_MS = 5_000L
        const val END_MS = 2_000L

        /** Copies what a player's video view shows, without subtitles or anything over it. */
        suspend fun copyOf(view: View?, maxWidth: Int): Bitmap? {
            if (view == null || view.width <= 0 || view.height <= 0) return null
            val w = minOf(maxWidth, view.width)
            val h = (view.height.toLong() * w / view.width).toInt().coerceAtLeast(1)
            return runCatching {
                when {
                    view is TextureView -> if (view.isAvailable) view.getBitmap(w, h) else null
                    view is SurfaceView && Build.VERSION.SDK_INT >= 24 && view.holder.surface.isValid -> {
                        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        suspendCancellableCoroutine { c ->
                            PixelCopy.request(view, b, { r -> c.resume(b.takeIf { r == PixelCopy.SUCCESS }) }, Handler(Looper.getMainLooper()))
                        }
                    }
                    else -> null
                }
            }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
        }
    }
}
