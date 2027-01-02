package com.novabox.tv.player

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl

/**
 * How much video the full player keeps ready.
 *
 * Films and episodes stay topped up (2.13.3). Before, downloading stopped at 50 s ready and began again
 * only once 15 s were left, so a weak moment on the Wi-Fi right then had little to fall back on. Now it
 * begins again as soon as the buffer drops below [FILM_MIN_MS]. After a stall a film waits for a little
 * more than at the start, so one weak moment doesn't bring several stalls in a row.
 *
 * Live channels keep what they had: only the last few seconds exist, so there is nothing more to fetch.
 */
@OptIn(UnstableApi::class)
internal object Buffering {
    const val FILM_MIN_MS = 75_000
    const val FILM_MAX_MS = 90_000
    private const val FILM_AFTER_STALL_MS = 6_000
    private const val MB = 1024 * 1024

    fun live(bufferSeconds: Int): LoadControl {
        val start = bufferSeconds * 1000
        return DefaultLoadControl.Builder()
            .setBufferDurationsMs(maxOf(15_000, start * 4), 50_000, start.coerceAtLeast(1000), start.coerceAtLeast(1500))
            .build()
    }

    fun film(bufferSeconds: Int, maxHeap: Long = Runtime.getRuntime().maxMemory()): LoadControl {
        val start = (bufferSeconds * 1000).coerceIn(1000, FILM_MIN_MS)
        return DefaultLoadControl.Builder()
            .setBufferDurationsMs(FILM_MIN_MS, FILM_MAX_MS, start, maxOf(start, FILM_AFTER_STALL_MS))
            .setTargetBufferBytes(filmBytes(maxHeap))
            .build()
    }

    /** The most a film may hold: half of the app's memory, so a 4K film can't use it all up. */
    fun filmBytes(maxHeap: Long): Int = (maxHeap / 2).coerceIn(32L * MB, 144L * MB).toInt()
}
