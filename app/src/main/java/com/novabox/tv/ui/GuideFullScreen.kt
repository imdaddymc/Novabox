package com.novabox.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.novabox.tv.data.AppGraph
import com.novabox.tv.data.PlayRequest

/** One entry in the guide's category list. */
private data class GuideCategory(val id: String?, val title: String)

/**
 * The full-screen TV guide (opened from Live TV → TV guide). Left: round buttons and the
 * categories; right: the guide. All of it works with the arrows, OK and Back:
 * ▶ from the side goes into the guide, ◀ at the guide's left edge comes back, Back from the
 * guide goes to the categories and Back there closes the guide.
 */
@Composable
fun GuideFullScreen(vm: AppViewModel, onPlay: (PlayRequest) -> Unit) {
    val favs by AppGraph.favorites.channels.collectAsState()
    val recent by AppGraph.recent.channels.collectAsState()
    val categories = remember(vm.genres, vm.channels, favs, recent) {
        buildList {
            add(GuideCategory(null, "All channels"))
            if (favs.any { f -> vm.channels.any { it.id == f.id } }) add(GuideCategory(AppViewModel.FAVS, "Favourites"))
            if (recent.any { r -> vm.channels.any { it.id == r.id } }) add(GuideCategory(AppViewModel.RECENT, "Recent"))
            vm.genres.filter { g -> vm.channels.any { it.genreId == g.id } }.forEach { add(GuideCategory(it.id, it.title)) }
        }
    }
    if (categories.none { it.id == vm.guideGenre }) vm.guideGenre = null
    val list = remember(vm.guideGenre, vm.channels, favs, recent) { vm.channelsFor(vm.guideGenre) }
    val entry = remember { FocusRequester() }
    val selectedFr = remember { FocusRequester() }
    val backFr = remember { FocusRequester() }
    val jump = remember { GuideJump() }
    var inGuide by remember { mutableStateOf(false) }
    val catState = rememberLazyListState()

    fun toCategories() = runCatching { selectedFr.requestFocus() }.isSuccess || runCatching { backFr.requestFocus() }.isSuccess
    fun close() { vm.guideOpen = false }

    // Open straight onto what's on now on the top channel.
    LaunchedEffect(Unit) {
        val sel = categories.indexOfFirst { it.id == vm.guideGenre }.coerceAtLeast(0)
        runCatching { catState.scrollToItem(sel) }
        repeat(20) { kotlinx.coroutines.delay(100); if (runCatching { entry.requestFocus() }.isSuccess) return@LaunchedEffect }
        toCategories()
    }
    BackHandler { if (inGuide) toCategories() else close() }

    Row(Modifier.fillMaxSize().padding(start = 40.dp, end = 40.dp, top = 26.dp, bottom = 18.dp)) {
        // ---- Side: round buttons, then the categories.
        Column(
            Modifier.width(206.dp).fillMaxHeight().onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown || e.key != Key.DirectionRight) return@onPreviewKeyEvent false
                runCatching { entry.requestFocus() }.isSuccess
            },
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 4.dp)) {
                androidx.compose.foundation.Image(
                    androidx.compose.ui.res.painterResource(com.novabox.tv.R.drawable.ic_lodestar_tile),
                    contentDescription = null, modifier = Modifier.size(28.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text("TV Guide", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(start = 2.dp)) {
                RoundButton(Icons.AutoMirrored.Filled.ArrowBack, "Back to Live TV", Modifier.focusRequester(backFr)) { close() }
                RoundButton(Icons.Filled.Schedule, "Jump to now") {
                    jump.to = System.currentTimeMillis(); jump.count++
                    runCatching { entry.requestFocus() }
                }
                RoundButton(Icons.Filled.Refresh, "Refresh guide") { vm.refreshGuide(list); vm.showToast("Updating the guide…") }
                val last = recent.firstNotNullOfOrNull { r -> vm.channels.firstOrNull { it.id == r.id } }
                RoundButton(Icons.Filled.History, "Last channel") {
                    if (last != null) onPlay(PlayRequest.Live(vm.channels, vm.channels.indexOf(last).coerceAtLeast(0)))
                    else vm.showToast("No channel watched yet")
                }
            }
            Box(Modifier.padding(top = 16.dp, bottom = 10.dp).fillMaxWidth().height(1.dp).background(Color(0x336B7CFF)))
            LazyColumn(
                state = catState,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                contentPadding = PaddingValues(vertical = 4.dp, horizontal = 2.dp),
                modifier = Modifier.weight(1f),
            ) {
                itemsIndexed(categories, key = { _, c -> c.id ?: "__all" }) { _, cat ->
                    val selected = cat.id == vm.guideGenre
                    FocusSurface(
                        onClick = { vm.guideGenre = cat.id; runCatching { entry.requestFocus() } },
                        onFocus = { vm.guideGenre = cat.id },
                        selected = selected,
                        shape = RoundedCornerShape(50),
                        focusedScale = 1.03f,
                        container = Color.Transparent,
                        modifier = Modifier.fillMaxWidth().then(if (selected) Modifier.focusRequester(selectedFr) else Modifier),
                    ) { _ ->
                        Text(
                            cat.title.uppercase(), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.5.sp,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.width(24.dp))
        // ---- The guide.
        TvGuide(
            vm, list, onPlay,
            Modifier.weight(1f).onFocusChanged { inGuide = it.hasFocus },
            entry = entry, onLeave = { toCategories() }, jump = jump,
        )
    }
}

/** A round icon-only button, like the guide's side buttons. */
@Composable
fun RoundButton(icon: ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    FocusSurface(
        onClick = onClick, shape = RoundedCornerShape(50), focusedScale = 1.1f,
        container = Color(0xFF232A6A),
        modifier = modifier.size(44.dp),
    ) { f ->
        Box(Modifier.fillMaxSize().then(if (f) Modifier else Modifier.background(Brush.verticalGradient(listOf(Color(0xFF34408F), Color(0xFF222968))))), contentAlignment = Alignment.Center) {
            Icon(icon, label, Modifier.size(22.dp))
        }
    }
}
