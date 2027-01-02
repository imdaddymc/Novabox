package com.novabox.tv.data

import okhttp3.OkHttpClient

/**
 * One set of connections for the whole app (2.16). Each player used to bring its own, so every film and
 * channel began by connecting to the provider's server from scratch. Use [client] and add timeouts to it.
 */
object Net {
    private val base by lazy { OkHttpClient() }
    fun client(): OkHttpClient.Builder = base.newBuilder()
}
