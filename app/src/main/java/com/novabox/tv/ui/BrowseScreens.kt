package com.novabox.tv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.background
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.novabox.tv.data.AppGraph
import com.novabox.tv.data.Channel
import com.novabox.tv.data.PlayRequest
import com.novabox.tv.data.VodItem
import com.novabox.tv.data.VodKind

// ------------------------------------------------------------------ favourites

@Composable
fun FavoritesScreen(vm: AppViewModel, onPlay: (PlayRequest) -> Unit) {
    val savedChannels by AppGraph.favorites.channels.collectAsState()
    val savedVod by AppGraph.favorites.vod.collectAsState()
    // Saved oldest first: newest first unless A–Z is picked (2.1).
    var az by remember { mutableStateOf(AppGraph.settings.favSortAz) }
    val channels = remember(savedChannels, az) { if (az) savedChannels.sortedBy { sortKey(it.name) } else savedChannels.reversed() }
    val vod = remember(savedVod, az) { if (az) savedVod.sortedBy { sortKey(it.name) } else savedVod.reversed() }
    if (channels.isEmpty() && vod.isEmpty()) {
        CenterMessage("No favourites yet. Use the ♡ button on any channel, film or series to add it here.")
        return
    }
    // As on the Live tab: a live preview of the highlighted channel, and Back from the player
    // leaves the channel playing here until another is picked or the tab is left.
    val preview = remember { AppGraph.settings.livePreview }
    var focused by remember { mutableStateOf<Channel?>(null) }
    // A film or series under the focus: the side panel describes it instead of the preview.
    var focusedVod by remember { mutableStateOf<VodItem?>(null) }
    var inChannels by remember { mutableStateOf(false) }
    val watching = LiveHandoff.watching
    androidx.compose.runtime.DisposableEffect(Unit) {
        LiveHandoff.accepting = true
        onDispose { LiveHandoff.accepting = false; LiveHandoff.stop() }
    }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) { LiveHandoff.stop() }
    val play: (PlayRequest) -> Unit = { r -> PreviewPlayer.stop(); onPlay(r) }
    val shown = focused?.takeIf { f -> channels.any { it.id == f.id } } ?: channels.firstOrNull()
    // The side panel stays put on the right while the rows scroll, so the preview is always in frame.
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        ResultSections(
            vm, play,
            modifier = Modifier.weight(1f),
            onChannelFocus = { focused = it; focusedVod = null },
            onChannelsFocus = { inChannels = it },
            onVodFocus = { focusedVod = it },
            channels = channels,
            movies = vod.filter { it.kind == VodKind.MOVIE },
            series = vod.filter { it.kind == VodKind.SERIES },
            channelTitle = "FAVOURITE CHANNELS",
            movieTitle = "FAVOURITE FILMS",
            seriesTitle = "FAVOURITE SERIES",
            compact = true,
            header = { SortPills(az, { az = it; AppGraph.settings.favSortAz = it }, Modifier.padding(start = 12.dp)) },
        )
        Box(Modifier.width(380.dp).fillMaxHeight().padding(top = 34.dp)) {
            val v = focusedVod
            when {
                v != null -> VodSummary(v)
                shown != null -> FavouritePreview(vm, shown, watching, inChannels, video = preview || watching != null)
            }
        }
    }
}

@Composable
private fun ResultSections(
    vm: AppViewModel,
    onPlay: (PlayRequest) -> Unit,
    channels: List<Channel>,
    movies: List<VodItem>,
    series: List<VodItem>,
    channelTitle: String = "CHANNELS",
    movieTitle: String = "MOVIES",
    seriesTitle: String = "SERIES",
    header: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
    onVodFocus: (VodItem) -> Unit = {},
    /** Smaller cards, so more fit across (Favourites, beside its side panel). */
    compact: Boolean = false,
    onChannelFocus: (Channel) -> Unit = {},
    onChannelsFocus: (Boolean) -> Unit = {},
) {
    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(26.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
        if (header != null) item { header() }
        if (channels.isNotEmpty()) item {
            Column {
                SectionTitle("$channelTitle · ${channels.size}")
                LazyRow(Modifier.onFocusChanged { onChannelsFocus(it.hasFocus) }, horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)) {
                    itemsIndexed(channels, key = { _, c -> c.id }) { i, c ->
                        ChannelTile(c, compact, onFocus = { onChannelFocus(c) }) { onPlay(PlayRequest.Live(channels, i)) }
                    }
                }
            }
        }
        if (movies.isNotEmpty()) item { PosterRow("$movieTitle · ${movies.size}", movies, vm, onVodFocus, compact) }
        if (series.isNotEmpty()) item { PosterRow("$seriesTitle · ${series.size}", series, vm, onVodFocus, compact) }
    }
}

@Composable
private fun ChannelTile(c: Channel, compact: Boolean = false, onFocus: () -> Unit = {}, onClick: () -> Unit) {
    FocusSurface(onClick = onClick, onFocus = onFocus, focusedScale = 1.08f, modifier = Modifier.width(if (compact) 132.dp else 190.dp)) { _ ->
        Column(Modifier.fillMaxWidth().padding(if (compact) 10.dp else 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Logo(c.logo, c.name, if (compact) 50.dp else 72.dp)
            Spacer(Modifier.padding(if (compact) 3.dp else 4.dp))
            Text(c.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = if (compact) 12.sp else 14.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** Beside the favourite channels: the highlighted one playing (or the one left playing), and what's on. */
@Composable
private fun FavouritePreview(vm: AppViewModel, c: Channel, watching: Pair<Channel, androidx.media3.exoplayer.ExoPlayer>?, active: Boolean, video: Boolean) {
    androidx.compose.runtime.LaunchedEffect(c.id) { vm.loadEpg(c) }
    Column(Modifier.fillMaxWidth().background(Palette.bg2, RoundedCornerShape(22.dp)).padding(16.dp)) {
        if (watching != null) NowPlayingBox(watching.first, watching.second)
        else if (video) LivePreview(c, active)
        if (video) Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Logo(c.logo, c.name, 40.dp)
            Spacer(Modifier.width(14.dp))
            Column {
                Text(c.name, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("Channel ${c.number}", color = Palette.muted, fontSize = 14.sp)
            }
        }
        Spacer(Modifier.height(12.dp))
        val entries = vm.epg[c.id]
        val now = entries?.firstOrNull { it.isLive() }
        when {
            entries == null -> Text("Loading guide…", color = Palette.muted, fontSize = 14.sp)
            now == null -> Text("No guide data for this channel", color = Palette.muted, fontSize = 14.sp)
            else -> {
                Text("NOW", fontSize = 12.sp, color = Palette.teal, fontWeight = FontWeight.Bold)
                Text(now.title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                ProgressBar(now.progress(), Modifier.padding(top = 6.dp, bottom = 6.dp))
                if (now.description.isNotBlank()) Text(now.description, fontSize = 13.sp, color = Palette.muted, maxLines = 3, overflow = TextOverflow.Ellipsis)
                entries.firstOrNull { it.start >= now.end }?.let { next ->
                    Text("Next: ${next.title}", fontSize = 13.sp, color = Palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
                }
            }
        }
    }
}

/** Beside the favourite films and series: what the highlighted one is about. */
@Composable
private fun VodSummary(v: VodItem) {
    Column(Modifier.fillMaxWidth().background(Palette.bg2, RoundedCornerShape(22.dp)).padding(20.dp)) {
        Text(v.name, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        val facts = listOf(v.year, v.duration, v.rating.takeIf { it.isNotBlank() && it != "0" }?.let { "★ $it" }.orEmpty()).filter { it.isNotBlank() }
        if (facts.isNotEmpty()) Text(facts.joinToString("  ·  "), fontSize = 14.sp, color = Palette.muted, modifier = Modifier.padding(top = 6.dp))
        if (v.genres.isNotBlank()) Text(v.genres, fontSize = 13.sp, color = Palette.teal, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
        Spacer(Modifier.height(14.dp))
        Text(v.description.ifBlank { "No description for this title." }, fontSize = 15.sp, color = if (v.description.isBlank()) Palette.muted else Color.Unspecified, maxLines = 10, overflow = TextOverflow.Ellipsis)
        if (v.director.isNotBlank()) Text("Director: ${v.director}", fontSize = 13.sp, color = Palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 12.dp))
        if (v.actors.isNotBlank()) Text("Cast: ${v.actors}", fontSize = 13.sp, color = Palette.muted, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
        Spacer(Modifier.height(14.dp))
        Text("OK opens it", fontSize = 12.sp, color = Palette.muted)
    }
}

@Composable
private fun PosterRow(title: String, all: List<VodItem>, vm: AppViewModel, onFocus: (VodItem) -> Unit = {}, compact: Boolean = false) {
    // The row's keys must be unique, or Compose stops the app.
    val items = remember(all) { all.distinctBy { it.kind to it.id } }
    Column {
        SectionTitle(title)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)) {
            items(items, key = { "${it.kind}-${it.id}" }) { v ->
                PosterCard(v.name, v.poster, v.year, onClick = { vm.openDetails(v) }, onFocus = { onFocus(v) }, modifier = Modifier.width(if (compact) 112.dp else 160.dp))
            }
        }
    }
}

// ------------------------------------------------------------------ search

@Composable
fun SearchScreen(vm: AppViewModel, onPlay: (PlayRequest) -> Unit) {
    var editing by remember { mutableStateOf(false) }
    val searchBox = remember { FocusRequester() }

    if (editing) {
        TextInputDialog("Search channels, films and series", vm.searchQuery, onValue = { vm.search(it) }, onDismiss = { editing = false })
    }
    val empty = vm.searchChannels.isEmpty() && vm.searchMovies.isEmpty() && vm.searchSeries.isEmpty()
    ResultSections(
        vm, onPlay, vm.searchChannels, vm.searchMovies, vm.searchSeries,
        header = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FocusSurface(onClick = { editing = true }, modifier = Modifier.fillMaxWidth(0.6f).focusRequester(searchBox), focusedScale = 1.02f) { f ->
                        Row(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Search, null)
                            Spacer(Modifier.width(14.dp))
                            Text(
                                vm.searchQuery.ifBlank { "Press OK to type a search" }, fontSize = 18.sp,
                                color = if (vm.searchQuery.isBlank() && !f) Palette.muted else Color.Unspecified,
                            )
                        }
                    }
                    Spacer(Modifier.width(14.dp))
                    VoiceSearchButton(vm, "Say a channel, film or show") { vm.search(it) }
                }
                Spacer(Modifier.padding(6.dp))
                when {
                    vm.searching -> Text("Searching…", color = Palette.muted)
                    vm.searchQuery.isNotBlank() && empty -> Text("No results for “${vm.searchQuery}”", color = Palette.muted)
                }
            }
        },
    )
}

/** On TV the keyboard only opens when the user presses OK on a field, never on focus. */
@Composable
fun TextInputDialog(
    title: String,
    initial: String,
    onValue: (String) -> Unit,
    onDismiss: () -> Unit,
    password: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    var value by remember { mutableStateOf(TextFieldValue(initial, TextRange(initial.length))) }
    val fr = remember { FocusRequester() }
    val kb = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { runCatching { fr.requestFocus() }; kb?.show() }
    Dialog(onDismissRequest = { onValue(value.text); onDismiss() }) {
        Column(Modifier.background(Palette.bg2, RoundedCornerShape(22.dp)).padding(28.dp).width(620.dp)) {
            Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.padding(8.dp))
            OutlinedTextField(
                value = value,
                onValueChange = { value = it; if (!password) onValue(it.text) },
                singleLine = true,
                visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, keyboardType = keyboardType),
                keyboardActions = KeyboardActions(onDone = { onValue(value.text); onDismiss() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Palette.text, unfocusedTextColor = Palette.text,
                    focusedBorderColor = Palette.accent, cursorColor = Palette.accent,
                ),
                modifier = Modifier.fillMaxWidth().focusRequester(fr),
            )
            Spacer(Modifier.padding(8.dp))
            Row(horizontalArrangement = RowGap) {
                NovaButton("Done", { onValue(value.text); onDismiss() }, primary = true)
                NovaButton("Clear", { value = TextFieldValue(""); if (!password) onValue("") })
            }
        }
    }
}



/**
 * Speak a search (2.3): ▶ from the search box, then OK. Uses the TV's own speech recogniser (the
 * Google one on Google TV), so Lodestar never hears the microphone itself.
 */
@Composable
internal fun VoiceSearchButton(vm: AppViewModel, prompt: String, onHeard: (String) -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { r ->
        val heard = r.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim()
        if (!heard.isNullOrBlank()) onHeard(heard)
    }
    NovaButton("Voice", {
        val i = android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, prompt)
        if (i.resolveActivity(ctx.packageManager) != null) runCatching { launcher.launch(i) }.onFailure { vm.showToast("Voice search isn't available on this TV") }
        else vm.showToast("Voice search isn't available on this TV")
    }, icon = Icons.Filled.Mic)
}
