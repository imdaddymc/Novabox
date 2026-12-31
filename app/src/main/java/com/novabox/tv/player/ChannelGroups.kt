package com.novabox.tv.player

import com.novabox.tv.data.AppGraph
import com.novabox.tv.data.CategorySection
import com.novabox.tv.data.Channel
import com.novabox.tv.data.FreeTv

/** One category in a player's channel list (2.13). */
internal data class ChannelGroup(val title: String, val channels: List<Channel>)

/** Favourites, Recent, then the portal's categories as the viewer arranged them. Empty ones are left out. */
internal fun liveGroups(all: List<Channel>): List<ChannelGroup> {
    val byId = all.associateBy { it.id }
    val byGenre = all.groupBy { it.genreId }
    val layout = AppGraph.categories.get(CategorySection.LIVE)
    return buildList {
        add(ChannelGroup("Favourites", AppGraph.favorites.channels.value.mapNotNull { byId[it.id] }))
        add(ChannelGroup("Recent", AppGraph.recent.channels.value.mapNotNull { byId[it.id] }))
        add(ChannelGroup("All channels", layout.channels(all)))
        layout.visible(AppGraph.genres).forEach { g -> add(ChannelGroup(g.title, byGenre[g.id].orEmpty())) }
    }.filter { it.channels.isNotEmpty() }
}

/** The Free TV page's categories. */
internal fun freeGroups(all: List<Channel>): List<ChannelGroup> = buildList {
    add(ChannelGroup("All channels", all))
    add(ChannelGroup("HD · 1080p and up", all.filter { FreeTv.height(it) >= FreeTv.HD_MIN }))
    all.groupBy { it.genreId }.toList().sortedBy { it.first.lowercase() }.forEach { (g, l) -> add(ChannelGroup(g.ifBlank { "Other" }, l)) }
}.filter { it.channels.isNotEmpty() }

internal fun sameChannels(a: List<Channel>, b: List<Channel>) = a.size == b.size && a.indices.all { a[it].id == b[it].id }

/** [groups], with the list being zapped through ([playing]) on top when it isn't one of them (search results, say). */
internal fun withPlaying(groups: List<ChannelGroup>, playing: List<Channel>): List<ChannelGroup> =
    if (groups.any { sameChannels(it.channels, playing) }) groups else listOf(ChannelGroup("This list", playing)) + groups
