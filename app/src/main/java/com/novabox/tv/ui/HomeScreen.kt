package com.novabox.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.novabox.tv.data.PlayRequest
import com.novabox.tv.data.VodKind
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun HomeTab.icon(): ImageVector = when (this) {
    HomeTab.LIVE -> Icons.Filled.LiveTv
    HomeTab.FREE_TV -> Icons.Filled.Tv
    HomeTab.MOVIES -> Icons.Filled.Movie
    HomeTab.SERIES -> Icons.Filled.VideoLibrary
    HomeTab.FAVORITES -> Icons.Filled.Favorite
    HomeTab.SEARCH -> Icons.Filled.Search
    HomeTab.DEBRID -> Icons.Filled.CloudDownload
    HomeTab.SETTINGS -> Icons.Filled.Settings
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun HomeScreen(vm: AppViewModel, onPlay: (PlayRequest) -> Unit, onExit: () -> Unit) {
    var tabsFocused by remember { mutableStateOf(false) }
    val tabFocus = remember { HomeTab.entries.associateWith { FocusRequester() } }
    // The tab menu sits down the left side (2.5). It is open while it has focus (and at start), and
    // folds away once you move right into a tab's categories or content. ◀ past the first column,
    // or Back past the categories, opens it again on the tab you're on.
    var railOpen by remember { mutableStateOf(true) }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    fun focusTab() { railOpen = true; runCatching { tabFocus.getValue(vm.tab).requestFocus() } }

    LaunchedEffect(Unit) {
        val gridWillRestore = vm.restoreFocus && when (vm.tab) {
            HomeTab.MOVIES -> gridCanRestore(vm, VodKind.MOVIE)
            HomeTab.SERIES -> gridCanRestore(vm, VodKind.SERIES)
            else -> false
        }
        if (!gridWillRestore) {
            vm.restoreFocus = false
            focusTab()
        } else railOpen = false
    }

    // A corner card closed: give focus back to the tab you're on.
    val refocusSeen = remember { vm.refocus }
    LaunchedEffect(vm.refocus) { if (vm.refocus != refocusSeen) focusTab() }

    // Back from the content jumps to the tab menu; Back on the tab menu leaves the app.
    var lastBack by remember { mutableStateOf(0L) }
    BackHandler {
        if (!tabsFocused) {
            focusTab()
        } else if (System.currentTimeMillis() - lastBack < 2500) {
            onExit()
        } else {
            lastBack = System.currentTimeMillis()
            vm.showToast("Press Back again to exit")
        }
    }

    // The full-screen TV guide covers the tab menu; leaving it lands back on the TV Guide tab.
    var wasGuide by remember { mutableStateOf(false) }
    LaunchedEffect(vm.guideOpen) {
        if (vm.guideOpen) wasGuide = true
        else if (wasGuide) { kotlinx.coroutines.delay(60); focusTab() }
    }
    if (vm.guideOpen && vm.tab == HomeTab.LIVE && vm.client != null) {
        GuideFullScreen(vm, onPlay)
        UpdateReadyDialog(vm)
        return
    }

    // The page beside the menu is laid out once, where it ends up, and slides there (2.16). It used to be laid out
    // again on every step of the way. The menu keeps its full width until it has finished folding.
    val railWidth = if (railOpen) RAIL_OPEN else RAIL_ICONS
    val railEdge = sliding(railWidth)
    val folding by remember { androidx.compose.runtime.derivedStateOf { railEdge.value > RAIL_ICONS } }
    Row(Modifier.fillMaxSize()) {
        // ---- The tab menu. Folded, it is a strip of icons, so the page you're on still shows (2.15).
        Column(
            Modifier.width(railWidth).fillMaxHeight()
                .drawWithContent { clipRect(right = railEdge.value.toPx()) { this@drawWithContent.drawContent() } }
                .wrapContentWidth(Alignment.Start, unbounded = true).width(if (railOpen || folding) RAIL_OPEN else RAIL_ICONS)
                .background(Palette.panel)
                .onFocusChanged {
                    tabsFocused = it.hasFocus; vm.tabsHaveFocus = it.hasFocus
                    if (it.hasFocus) railOpen = true
                }
                // Tabs change only when the user moves along the menu. If focus lands on a tab
                // for another reason (the focused button vanished), it is sent back to the
                // current tab instead of silently switching pages.
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    val step = when (e.key) {
                        Key.DirectionUp -> -1
                        Key.DirectionDown -> 1
                        Key.DirectionLeft -> return@onPreviewKeyEvent true
                        else -> return@onPreviewKeyEvent false
                    }
                    val tabs = vm.visibleTabs
                    val next = tabs.getOrNull(tabs.indexOf(vm.tab) + step)
                    if (next != null) { vm.tab = next; runCatching { tabFocus.getValue(next).requestFocus() } }
                    true
                },
        ) {
            Column(Modifier.fillMaxSize().padding(start = 36.dp, end = 8.dp, top = 28.dp, bottom = 24.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 3.dp).height(38.dp)) {
                    LodestarMark(38.dp, cutOut = Palette.panel)
                    if (railOpen) Clock()
                }
                Spacer(Modifier.height(26.dp))
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    vm.visibleTabs.forEach { t ->
                        FocusSurface(
                            // OK on a tab goes into it, the same as ▶ (2.5.1): straight to its categories.
                            onClick = {
                                vm.tab = t
                                focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Right)
                            },
                            onFocus = { if (vm.tab != t) runCatching { tabFocus.getValue(vm.tab).requestFocus() } },
                            selected = vm.tab == t,
                            shape = Palette.buttonShape,
                            focusedScale = 1.04f,
                            container = androidx.compose.ui.graphics.Color.Transparent,
                            modifier = Modifier.fillMaxWidth().focusRequester(tabFocus.getValue(t)),
                        ) { _ ->
                            Row(Modifier.padding(horizontal = 11.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(t.icon(), null, Modifier.size(22.dp))
                                Text(t.label, Modifier.padding(start = 14.dp), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
            }
        }
        UpdateReadyDialog(vm)
        Box(
            Modifier.weight(1f).fillMaxHeight().slideTo(railWidth, railEdge)
                .padding(start = if (railOpen) 28.dp else 24.dp, end = 48.dp, top = 28.dp, bottom = 24.dp)
                .onFocusChanged { if (it.hasFocus) railOpen = false }
                // ◀ with nothing further left inside the tab opens the menu on the tab you're on.
                // Other ways out of the page (▲ off the top) go nowhere.
                .focusProperties {
                    exit = { dir ->
                        when (dir) {
                            androidx.compose.ui.focus.FocusDirection.Left -> { railOpen = true; tabFocus.getValue(vm.tab) }
                            androidx.compose.ui.focus.FocusDirection.Up, androidx.compose.ui.focus.FocusDirection.Down,
                            androidx.compose.ui.focus.FocusDirection.Right -> FocusRequester.Cancel
                            else -> FocusRequester.Default
                        }
                    }
                }
                .focusGroup()
                .appear(vm.tab),
        ) {
            val needsPortal = vm.tab in setOf(HomeTab.LIVE, HomeTab.MOVIES, HomeTab.SERIES)
            if (needsPortal && vm.client == null) {
                NoPortalMessage(vm)
            } else when (vm.tab) {
                HomeTab.LIVE -> LiveGuideTab(vm, onPlay)
                HomeTab.FREE_TV -> FreeTvScreen(vm, onPlay)
                HomeTab.MOVIES -> VodScreen(vm, VodKind.MOVIE, onPlay)
                HomeTab.SERIES -> VodScreen(vm, VodKind.SERIES, onPlay)
                HomeTab.FAVORITES -> FavoritesScreen(vm, onPlay)
                HomeTab.SEARCH -> SearchScreen(vm, onPlay)
                HomeTab.DEBRID -> DebridScreen(vm, onPlay)
                HomeTab.SETTINGS -> SettingsScreen(vm)
            }
        }
    }
}

/** Shown on portal pages when NovaBox is being used for Free TV only. */
@Composable
private fun NoPortalMessage(vm: AppViewModel) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("This page needs an IPTV portal profile", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.size(10.dp))
        Text("Add your provider's portal URL and MAC address, or keep watching Free TV.", color = Palette.muted, fontSize = 16.sp)
        Spacer(Modifier.size(20.dp))
        Row(horizontalArrangement = RowGap) {
            NovaButton("Add a profile", { vm.push(Route.EditProfile(null)) }, primary = true)
            NovaButton("Go to Free TV", { vm.tab = HomeTab.FREE_TV })
        }
    }
}

/** The folded tab menu: icons only, clear of the edge some TVs cut off. */
private val RAIL_ICONS = 88.dp
private val RAIL_OPEN = 236.dp

@Composable
private fun Clock() {
    var now by remember { mutableStateOf(Date()) }
    LaunchedEffect(Unit) {
        while (true) { now = Date(); kotlinx.coroutines.delay(15_000) }
    }
    val fmt = rememberTimeFormat()
    Text(fmt.format(now), modifier = Modifier.padding(start = 14.dp), fontSize = 18.sp, color = Palette.muted, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
}
