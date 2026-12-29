package com.novabox.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.VerticalAlignTop
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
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
import com.novabox.tv.data.CategoryLayout
import com.novabox.tv.data.CategorySection
import com.novabox.tv.data.Genre
import com.novabox.tv.data.VodKind
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** [list] with the item at [from] put at [to]. */
internal fun <T> moved(list: List<T>, from: Int, to: Int): List<T> =
    if (from !in list.indices || to !in list.indices || from == to) list else list.toMutableList().apply { add(to, removeAt(from)) }

/**
 * Hide and reorder categories (2.10). OK on a category hides or shows it. ▶ reaches Move (▲ ▼ carry the
 * category along, OK drops it) and To top. Everything saves as it's pressed; Back leaves.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun EditCategoriesScreen(vm: AppViewModel, start: CategorySection) {
    var section by remember { mutableStateOf(start) }
    val layouts by AppGraph.categories.layouts.collectAsState()
    LaunchedEffect(section) {
        when (section) {
            CategorySection.MOVIES -> vm.ensureCategories(VodKind.MOVIE)
            CategorySection.SERIES -> vm.ensureCategories(VodKind.SERIES)
            else -> {}
        }
    }
    val all = when (section) {
        // Only categories with channels appear in the guide, so only those are worth arranging.
        CategorySection.LIVE -> remember(vm.genres, vm.channels) { vm.channels.mapTo(HashSet()) { it.genreId }.let { used -> vm.genres.filter { it.id in used } } }
        CategorySection.MOVIES -> vm.categories[VodKind.MOVIE].orEmpty()
        CategorySection.SERIES -> vm.categories[VodKind.SERIES].orEmpty()
    }
    val layout = remember(layouts, section, vm.activeProfile?.id) { AppGraph.categories.get(section) }
    val rows = remember(all, layout) { layout.sort(all) }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var lastRow by remember(section) { mutableStateOf<String?>(null) }
    var moving by remember { mutableStateOf<String?>(null) }
    val firstPill = remember { FocusRequester() }
    val names = remember(section) { HashMap<String, FocusRequester>() }
    val moves = remember(section) { HashMap<String, FocusRequester>() }
    val tops = remember(section) { HashMap<String, FocusRequester>() }

    fun order(l: List<Genre>) = AppGraph.categories.set(section, layout.copy(order = l.map { it.id }))
    fun hide(ids: Set<String>) = AppGraph.categories.set(section, layout.copy(hidden = ids))
    /** Focus [id]'s button once its row is on screen. */
    fun focusRow(id: String, index: Int, which: Map<String, FocusRequester>) {
        scope.launch {
            repeat(12) {
                if (list.layoutInfo.visibleItemsInfo.none { it.key == id }) list.scrollToItem((index - 3).coerceAtLeast(0))
                delay(30)
                if (runCatching { which.getValue(id).requestFocus() }.isSuccess) return@launch
            }
        }
    }
    fun step(by: Int) {
        val at = rows.indexOfFirst { it.id == moving }
        val to = at + by
        if (at < 0 || to !in rows.indices) return
        order(moved(rows, at, to))
        // Keep the row being carried in view, with a few around it.
        val seen = list.layoutInfo.visibleItemsInfo
        val firstSeen = seen.firstOrNull()?.index ?: 0
        val lastSeen = seen.lastOrNull()?.index ?: 0
        val top = when {
            to <= firstSeen + 1 -> to - 2
            to >= lastSeen - 1 -> firstSeen + 1
            else -> firstSeen
        }
        // Also when nothing scrolls: the list otherwise follows its first row when that one changes place.
        list.requestScrollToItem(top.coerceAtLeast(0), if (top == firstSeen) list.firstVisibleItemScrollOffset else 0)
    }

    LaunchedEffect(Unit) { repeat(10) { delay(40); if (runCatching { firstPill.requestFocus() }.isSuccess) return@LaunchedEffect } }
    BackHandler(enabled = moving != null) { moving = null }

    Row(
        Modifier.fillMaxSize().padding(horizontal = 56.dp, vertical = 32.dp)
            // While a category is being carried, the remote only moves or drops it.
            .onPreviewKeyEvent { e ->
                val down = e.type == KeyEventType.KeyDown
                if (moving == null) {
                    // Handled here: Compose would first use Back to step out of the list, leaving nothing focused.
                    if (e.key == Key.Back && !down) vm.pop()
                    return@onPreviewKeyEvent e.key == Key.Back
                }
                when (e.key) {
                    Key.DirectionUp -> { if (down) step(-1); true }
                    Key.DirectionDown -> { if (down) step(1); true }
                    Key.DirectionLeft, Key.DirectionRight -> true
                    Key.Back -> { if (!down) moving = null; true }
                    else -> false // OK goes to the Move button, which drops it
                }
            },
        horizontalArrangement = Arrangement.spacedBy(40.dp),
    ) {
        Column(Modifier.width(300.dp).fillMaxHeight()) {
            Text("Edit categories", fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Text("Hide what you never watch and put your favourites first. The provider's own list isn't changed.",
                fontSize = 14.sp, color = Palette.muted, modifier = Modifier.padding(top = 6.dp, bottom = 18.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CategorySection.entries.forEach { s ->
                    FocusSurface(
                        // Only OK changes it: on the way to Hide all, or coming back from the list, you pass the others.
                        onClick = { section = s }, selected = s == section,
                        shape = RoundedCornerShape(50), focusedScale = 1.03f, container = androidx.compose.ui.graphics.Color.Transparent,
                        modifier = Modifier.fillMaxWidth().then(if (s == start) Modifier.focusRequester(firstPill) else Modifier),
                    ) { _ -> Text(s.label, Modifier.padding(horizontal = 16.dp, vertical = 11.dp), fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
                }
            }
            Spacer(Modifier.height(22.dp))
            val hiddenHere = all.count { it.id in layout.hidden }
            if (all.isNotEmpty()) {
                Text(if (hiddenHere == 0) "${section.label}: all ${all.size} showing" else "${section.label}: ${all.size - hiddenHere} showing, $hiddenHere hidden",
                    fontSize = 14.sp, color = Palette.teal, modifier = Modifier.padding(bottom = 10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // One button that flips, so focus stays put. Hiding all is the quick way to keep only a few.
                    val canHide = hiddenHere < all.size
                    NovaButton(if (canHide) "Hide all" else "Show all", { hide(if (canHide) layout.hidden + all.map { it.id } else emptySet()) },
                        icon = if (canHide) Icons.Filled.VisibilityOff else Icons.Filled.Visibility)
                    NovaButton("Reset", { AppGraph.categories.set(section, CategoryLayout()); vm.showToast("${section.label} categories are back to the provider's list") }, icon = Icons.Filled.Refresh)
                }
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Text(
                if (moving != null) "▲ ▼ to move it, OK to drop it here" else "OK hides or shows a category. ▶ for Move and To top.",
                fontSize = 14.sp, color = if (moving != null) Palette.gold else Palette.muted, modifier = Modifier.padding(start = 6.dp, bottom = 8.dp),
            )
            if (rows.isEmpty()) CenterMessage(if (vm.client == null) "Connect a portal profile first" else "No categories loaded yet")
            LazyColumn(Modifier.focusProperties {
                // ▶ from the left: back to the row you were on, or the first one, not whichever sits level.
                enter = {
                    val on = list.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? String }.filter { it in names }
                    names[lastRow.takeIf { it in on } ?: on.firstOrNull()] ?: FocusRequester.Default
                }
            }.focusGroup(), state = list, verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(6.dp)) {
                itemsIndexed(rows, key = { _, g -> g.id }) { i, g ->
                    val hidden = g.id in layout.hidden
                    val carried = moving == g.id
                    Row(Modifier.onFocusChanged { if (it.hasFocus) lastRow = g.id }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FocusSurface(
                            onClick = { hide(if (hidden) layout.hidden - g.id else layout.hidden + g.id) },
                            selected = carried, focusedScale = 1.01f, shape = RoundedCornerShape(50),
                            modifier = Modifier.weight(1f).focusRequester(names.getOrPut(g.id) { FocusRequester() }),
                        ) { f ->
                            Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp).alpha(if (hidden && !f) 0.5f else 1f), verticalAlignment = Alignment.CenterVertically) {
                                Icon(if (hidden) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(12.dp))
                                Text(g.title, Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(if (hidden) "Hidden" else "Showing", fontSize = 13.sp, color = if (f) Palette.onFocusMuted else Palette.muted)
                            }
                        }
                        SmallAction(if (carried) "Drop" else "Move", Icons.Filled.SwapVert, moves.getOrPut(g.id) { FocusRequester() }) {
                            moving = if (carried) null else g.id
                        }
                        SmallAction("To top", Icons.Filled.VerticalAlignTop, tops.getOrPut(g.id) { FocusRequester() }) {
                            if (i > 0) {
                                // Stay where you were in the list, ready for the next one.
                                val next = rows.getOrNull(i + 1) ?: rows[i - 1]
                                order(moved(rows, i, 0))
                                focusRow(next.id, if (i + 1 < rows.size) i + 1 else i, tops)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SmallAction(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, fr: FocusRequester, onClick: () -> Unit) {
    FocusSurface(onClick, Modifier.width(104.dp).focusRequester(fr), shape = RoundedCornerShape(50), focusedScale = 1.04f) { _ ->
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
        }
    }
}
