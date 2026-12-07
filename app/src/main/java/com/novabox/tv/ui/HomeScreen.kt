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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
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

@Composable
fun HomeScreen(vm: AppViewModel, onPlay: (PlayRequest) -> Unit, onExit: () -> Unit) {
    var tabsFocused by remember { mutableStateOf(false) }
    val tabFocus = remember { HomeTab.entries.associateWith { FocusRequester() } }

    LaunchedEffect(Unit) {
        val gridWillRestore = vm.restoreFocus && when (vm.tab) {
            HomeTab.MOVIES -> gridCanRestore(vm, VodKind.MOVIE)
            HomeTab.SERIES -> gridCanRestore(vm, VodKind.SERIES)
            else -> false
        }
        if (!gridWillRestore) {
            vm.restoreFocus = false
            runCatching { tabFocus.getValue(vm.tab).requestFocus() }
        }
    }

    // A corner card closed: give focus back to the tab you're on.
    val refocusSeen = remember { vm.refocus }
    LaunchedEffect(vm.refocus) { if (vm.refocus != refocusSeen) runCatching { tabFocus.getValue(vm.tab).requestFocus() } }

    // Back from the content jumps to the tab bar; Back on the tab bar leaves the app.
    var lastBack by remember { mutableStateOf(0L) }
    BackHandler {
        if (!tabsFocused) {
            runCatching { tabFocus.getValue(vm.tab).requestFocus() }
        } else if (System.currentTimeMillis() - lastBack < 2500) {
            onExit()
        } else {
            lastBack = System.currentTimeMillis()
            vm.showToast("Press Back again to exit")
        }
    }

    // The full-screen TV guide covers the tab bar; leaving it lands back on the Live TV tab.
    var wasGuide by remember { mutableStateOf(false) }
    LaunchedEffect(vm.guideOpen) {
        if (vm.guideOpen) wasGuide = true
        else if (wasGuide) { kotlinx.coroutines.delay(60); runCatching { tabFocus.getValue(vm.tab).requestFocus() } }
    }
    if (vm.guideOpen && vm.tab == HomeTab.LIVE && vm.client != null) {
        GuideFullScreen(vm, onPlay)
        UpdateReadyDialog(vm)
        return
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 48.dp, end = 48.dp, top = 22.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            androidx.compose.foundation.Image(
                androidx.compose.ui.res.painterResource(com.novabox.tv.R.drawable.ic_lodestar_tile),
                contentDescription = "Lodestar",
                modifier = Modifier.size(40.dp),
            )
            Spacer(Modifier.width(12.dp))
            Box(Modifier.weight(1f)) { Row(
                Modifier.onFocusChanged { tabsFocused = it.hasFocus; vm.tabsHaveFocus = it.hasFocus }
                    // Tabs change only when the user moves along the bar. If focus lands on a tab
                    // for another reason (the focused button vanished), it is sent back to the
                    // current tab instead of silently switching pages.
                    .onPreviewKeyEvent { e ->
                        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        val step = when (e.key) { Key.DirectionLeft -> -1; Key.DirectionRight -> 1; else -> return@onPreviewKeyEvent false }
                        val tabs = vm.visibleTabs
                        val next = tabs.getOrNull(tabs.indexOf(vm.tab) + step)
                        if (next != null) { vm.tab = next; runCatching { tabFocus.getValue(next).requestFocus() } }
                        true
                    }
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .background(Palette.glass, RoundedCornerShape(50))
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                vm.visibleTabs.forEach { t ->
                    FocusSurface(
                        onClick = { vm.tab = t },
                        onFocus = { if (vm.tab != t) runCatching { tabFocus.getValue(vm.tab).requestFocus() } },
                        selected = vm.tab == t,
                        shape = RoundedCornerShape(50),
                        focusedScale = 1.08f,
                        container = androidx.compose.ui.graphics.Color.Transparent,
                        modifier = Modifier.focusRequester(tabFocus.getValue(t)),
                    ) { focused ->
                        // Every tab is just its icon. The tab under the remote's focus slides open
                        // to show its name, so the whole bar always fits on screen.
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(t.icon(), t.label, Modifier.size(22.dp))
                            AnimatedVisibility(
                                visible = focused,
                                enter = expandHorizontally(expandFrom = Alignment.Start) + fadeIn(),
                                exit = shrinkHorizontally(shrinkTowards = Alignment.Start) + fadeOut(),
                            ) {
                                Text(t.label, Modifier.padding(start = 8.dp), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
            } }
            Clock()
        }
        UpdateReadyDialog(vm)
        Box(Modifier.fillMaxSize().padding(start = 48.dp, end = 48.dp, bottom = 24.dp)) {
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

@Composable
private fun Clock() {
    var now by remember { mutableStateOf(Date()) }
    LaunchedEffect(Unit) {
        while (true) { now = Date(); kotlinx.coroutines.delay(15_000) }
    }
    val fmt = rememberTimeFormat()
    Text(fmt.format(now), modifier = Modifier.padding(start = 10.dp), fontSize = 18.sp, color = Palette.muted, fontWeight = FontWeight.Medium)
}
