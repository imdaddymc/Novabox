package com.novabox.tv.player

import android.content.Context
import android.net.ConnectivityManager
import kotlinx.coroutines.delay

/**
 * Carrying on after the connection drops: a router that restarts or changes channel takes the TV off the
 * Wi-Fi for a minute or so, which used to end a film with an error.
 */
internal object Reconnect {
    const val MESSAGE = "Connection lost. Carrying on as soon as it's back…"
    const val MAX_TRIES = 3
    /** How long to wait for the network before saying it failed. */
    private const val MAX_WAIT_MS = 3 * 60_000L
    /** A network just back often can't look up addresses for a moment. */
    private const val SETTLE_MS = 2_000L

    /** Whether a player error code is about reaching the server at all, not about what it answered. */
    fun isNetwork(code: String) = "NETWORK_CONNECTION" in code

    fun online(ctx: Context): Boolean = runCatching {
        (ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).activeNetwork != null
    }.getOrDefault(true)

    /** Waits for the TV to have a network; false when it took too long. */
    suspend fun wait(ctx: Context): Boolean {
        var waited = 0L
        while (!online(ctx)) {
            if (waited >= MAX_WAIT_MS) return false
            delay(500); waited += 500
        }
        delay(SETTLE_MS)
        return true
    }
}
