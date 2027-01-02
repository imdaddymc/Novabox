package com.novabox.tv.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import com.novabox.tv.data.AppGraph
import com.novabox.tv.data.Notice
import com.novabox.tv.data.Notices
import com.novabox.tv.data.PlayRequest
import kotlinx.coroutines.delay

/** How long a card stays up when nothing is pressed. */
const val NOTICE_MS = 7_000L
/** The plan warning comes up only a few times, so it stays longer. */
const val PLAN_NOTICE_MS = 15_000L

/**
 * One card at a time in the top-right corner: a new episode of a followed show, or a watchlist film
 * that was just finished. It takes focus so the remote can act on it, closes by itself after
 * [NOTICE_MS], and Back or Dismiss closes it sooner. [visible]: only while the app is on screen,
 * so a card doesn't time out unseen behind the player.
 */
@Composable
fun NoticeCard(vm: AppViewModel, visible: Boolean, onPlay: (PlayRequest) -> Unit) {
    val queue by Notices.queue.collectAsState()
    val onScreen = visible && (vm.route is Route.Home || vm.route is Route.Details)
    val notice = queue.firstOrNull()?.takeIf { onScreen }
    fun close(n: Notice) { Notices.dismiss(n); vm.refocus++ }
    // Keeps the last card's content for its slide-out.
    val last = remember { androidx.compose.runtime.mutableStateOf<Notice?>(null) }
    if (notice != null) last.value = notice

    Box(Modifier.fillMaxSize().padding(top = 80.dp, end = 80.dp), contentAlignment = Alignment.TopEnd) {
        AnimatedVisibility(notice != null, enter = slideInHorizontally { it / 2 } + fadeIn(), exit = slideOutHorizontally { it / 2 } + fadeOut()) {
            val n = last.value ?: return@AnimatedVisibility
            val first = remember(n) { FocusRequester() }
            LaunchedEffect(n) {
                if (notice == null) return@LaunchedEffect
                delay(150)
                runCatching { first.requestFocus() }
                if (n is Notice.PlanEnding) com.novabox.tv.data.PlanEnd.shown(AppGraph.appContext, n)
                delay(if (n is Notice.PlanEnding) PLAN_NOTICE_MS else NOTICE_MS)
                close(n)
            }
            Row(
                Modifier.width(460.dp).clip(Palette.shape).background(Palette.panel).border(1.5.dp, Palette.muted, Palette.shape).padding(16.dp)
                    .onBackKey { close(n) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val (item, title, line) = when (n) {
                    is Notice.NewEpisodes -> Triple(n.show, if (n.count > 1) "${n.count} new episodes" else "New episode", "${n.show.name} · ${shortSeasonEp(n.season.name, n.first)}")
                    is Notice.FilmFinished -> Triple(n.item, "Finished", "${n.item.name} is off your watchlist")
                    is Notice.PlanEnding -> Triple(null, "Plan ending soon", planEndingLine(n.end))
                }
                if (item == null) androidx.tv.material3.Icon(Icons.Filled.DateRange, null, Modifier.padding(horizontal = 12.dp).size(40.dp), tint = Palette.accent)
                else Box(Modifier.width(72.dp).clip(RoundedCornerShape(10.dp)).background(Palette.raised).aspectPoster(), contentAlignment = Alignment.Center) {
                    Text(item.name.take(1), fontSize = 26.sp, color = Palette.muted)
                    if (item.poster.isNotBlank()) AsyncImage(item.poster, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
                Column(Modifier.padding(start = 16.dp)) {
                    Text(title.uppercase(), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Palette.accent)
                    Text(line, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = RowGap) {
                        when (n) {
                            is Notice.NewEpisodes -> NovaButton("Watch", {
                                close(n)
                                rememberSeasons(n.show, listOf(n.season))
                                onPlay(episodeRequest(n.show, n.season, n.first))
                            }, Modifier.focusRequester(first), icon = Icons.Filled.PlayArrow, primary = true)
                            is Notice.FilmFinished -> if (!AppGraph.favorites.isFavorite(n.item)) NovaButton("Favourite", {
                                close(n)
                                AppGraph.favorites.toggle(n.item)
                                vm.showToast("Added to favourites")
                            }, Modifier.focusRequester(first), icon = Icons.Filled.FavoriteBorder, primary = true)
                            is Notice.PlanEnding -> {}
                        }
                        if (n is Notice.PlanEnding) NovaButton("OK", { close(n) }, Modifier.focusRequester(first), primary = true)
                        val alone = n is Notice.FilmFinished && AppGraph.favorites.isFavorite(n.item)
                        if (n !is Notice.PlanEnding) NovaButton("Dismiss", { close(n) }, if (alone) Modifier.focusRequester(first) else Modifier)
                    }
                }
            }
        }
    }
}

/** "Your TV plan ends in 5 days, on Jan 5". */
internal fun planEndingLine(end: Long, now: Long = System.currentTimeMillis()): String {
    // Within a week, so the year goes without saying.
    val locale = java.util.Locale.getDefault()
    val date = java.text.SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(locale, "MMMd"), locale).format(java.util.Date(end))
    return "Your TV plan ends ${com.novabox.tv.data.PlanEnd.inWords(com.novabox.tv.data.PlanEnd.daysLeft(end, now))}, on $date"
}

/** "Season 2" + 9 → "S2 · E9"; other season names are kept. */
private fun shortSeasonEp(season: String, ep: Int): String {
    val n = Regex("""^Season (\d+)$""").find(season)?.groupValues?.get(1)
    return if (n != null) "S$n · E$ep" else "$season · Episode $ep"
}
