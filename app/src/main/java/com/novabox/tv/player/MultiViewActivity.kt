package com.novabox.tv.player

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.novabox.tv.data.AppGraph
import com.novabox.tv.data.Channel
import com.novabox.tv.data.FreeTv
import com.novabox.tv.data.PlayRequest
import com.novabox.tv.data.PlaybackHolder
import com.novabox.tv.ui.DueReminders
import com.novabox.tv.ui.FocusSurface
import com.novabox.tv.ui.Logo
import com.novabox.tv.ui.NovaButton
import com.novabox.tv.ui.NovaTheme
import com.novabox.tv.ui.Palette
import com.novabox.tv.ui.ReminderPopup
import com.novabox.tv.ui.SectionTitle
import com.novabox.tv.ui.onBackKey
import com.novabox.tv.ui.reminderRequest
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Most pictures on screen at once. */
const val MULTI_MAX = 4

/** What multi-view opens with. */
object MultiView {
    internal var first: Channel? = null
    /** The channels to pick from: the portal's (null), or a Free TV list (plain stream addresses). */
    internal var freeList: List<Channel>? = null

    fun open(context: Context, channel: Channel, freeList: List<Channel>? = null) {
        first = channel
        this.freeList = freeList
        context.startActivity(Intent(context, MultiViewActivity::class.java))
    }
}

/** Where a picture sits: 2 side by side, 3 or 4 in a 2 × 2 grid. Returns (columns, rows). */
internal fun multiGrid(slots: Int): Pair<Int, Int> = if (slots <= 2) slots.coerceAtLeast(1) to 1 else 2 to 2

/** The tile [from] moves to with an arrow press in a grid of [slots], or null at the edge. */
internal fun multiMove(from: Int, key: Key, slots: Int): Int? {
    val (cols, _) = multiGrid(slots)
    val to = when (key) {
        Key.DirectionLeft -> if (from % cols > 0) from - 1 else null
        Key.DirectionRight -> if (from % cols < cols - 1) from + 1 else null
        Key.DirectionUp -> from - cols
        // Into a part-filled bottom row: its last picture.
        Key.DirectionDown -> if (from + cols < slots) from + cols else if (from / cols < (slots - 1) / cols) slots - 1 else null
        else -> null
    }
    return to?.takeIf { it in 0 until slots }
}

/** Which tile has the sound after tile [removed] goes, when [audio] had it. */
internal fun audioAfterRemove(audio: Int, removed: Int): Int = when {
    removed < audio -> audio - 1
    removed == audio -> 0
    else -> audio
}

/**
 * Multi-view: two to four live channels at once, in a grid, all with the D-pad. Arrows move
 * between pictures; OK on a picture opens its menu (sound from here, change channel, full
 * screen, remove); OK on the empty "+" picture adds a channel. Only one picture has sound.
 */
class MultiViewActivity : ComponentActivity() {

    private inner class Tile(channel: Channel) {
        var channel by mutableStateOf(channel)
        var status by mutableStateOf<String?>("Tuning…")
        var player by mutableStateOf<ExoPlayer?>(null)
        var retries = 0
        var job: Job? = null
    }

    private val tiles = mutableStateListOf<Tile>()
    private var audio by mutableIntStateOf(0)
    private val direct get() = MultiView.freeList != null

    /** Tests: the picture with the sound. */
    internal fun audioTileForTests() = audio

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppGraph.init(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val first = MultiView.first ?: run { finish(); return }
        addTile(first)
        setContent { NovaTheme { Screen() } }
    }

    override fun onStop() {
        super.onStop()
        // Let the streams go: many portals count every open stream.
        tiles.forEach { t -> t.job?.cancel(); t.player?.release(); t.player = null; t.status = "Paused" }
    }

    override fun onStart() {
        super.onStart()
        tiles.filter { it.player == null && it.job?.isActive != true }.forEach { tune(it) }
    }

    override fun onDestroy() {
        super.onDestroy()
        tiles.forEach { it.job?.cancel(); it.player?.release(); it.player = null }
    }

    private val pool: List<Channel> get() = MultiView.freeList ?: AppGraph.channels

    @OptIn(UnstableApi::class)
    private fun buildPlayer(t: Tile): ExoPlayer {
        val headers = if (direct) mapOf("User-Agent" to FreeTv.USER_AGENT) else AppGraph.client?.playbackHeaders().orEmpty()
        val http = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).followRedirects(true).build()
        val ds = OkHttpDataSource.Factory(http).setUserAgent(headers["User-Agent"]).setDefaultRequestProperties(headers - "User-Agent")
        // Several decoders at once: fall back to another decoder rather than fail when the box runs short.
        val renderers = DefaultRenderersFactory(applicationContext).setEnableDecoderFallback(true)
        return ExoPlayer.Builder(applicationContext, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(ds))
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(6_000, 20_000, 1_500, 2_500).build())
            .build().also { p ->
                p.addListener(object : Player.Listener {
                    override fun onRenderedFirstFrame() { t.status = null; t.retries = 0 }
                    override fun onPlayerError(error: PlaybackException) {
                        if (t.retries < 2) {
                            t.retries++
                            t.status = "Not loading. Trying again…"
                            lifecycleScope.launch { delay(3000); if (t in tiles && t.player === p) tune(t, keepRetries = true) }
                        } else {
                            t.status = "${t.channel.name} isn't loading. Your provider may allow fewer streams at once."
                        }
                    }
                })
            }
    }

    /** Smaller pictures for more tiles: four full-HD decodes are too much for many TV boxes. */
    private fun applyLimits() {
        val (w, h) = if (tiles.size <= 2) 1280 to 720 else 960 to 540
        tiles.forEach { t ->
            t.player?.let { p -> p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setMaxVideoSize(w, h).build() }
        }
        applyAudio()
    }

    private fun applyAudio() {
        tiles.forEachIndexed { i, t -> t.player?.volume = if (i == audio) 1f else 0f }
    }

    private fun tune(t: Tile, keepRetries: Boolean = false) {
        t.job?.cancel()
        if (!keepRetries) t.retries = 0
        t.status = "Tuning…"
        t.job = lifecycleScope.launch {
            val c = t.channel
            val url = if (direct) c.cmd else try { AppGraph.client?.liveLink(c) }
                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: com.novabox.tv.data.LinkRefused) { t.status = "${c.name}: ${e.reason}"; return@launch }
                catch (e: Exception) { null }
            if (url.isNullOrBlank()) { t.status = "Couldn't tune ${c.name}"; return@launch }
            val p = t.player ?: buildPlayer(t).also { t.player = it }
            p.setMediaItem(MediaItem.Builder().setUri(url).apply { if (url.contains(".m3u8", true)) setMimeType(MimeTypes.APPLICATION_M3U8) }.build())
            p.prepare(); p.play()
            applyLimits()
        }
    }

    private fun addTile(c: Channel) {
        if (tiles.size >= MULTI_MAX) return
        val t = Tile(c)
        tiles += t
        tune(t)
    }

    private fun setChannel(i: Int, c: Channel) {
        val t = tiles.getOrNull(i) ?: return addTile(c)
        if (t.channel.id == c.id && t.player != null) return
        t.channel = c
        t.player?.stop()
        tune(t)
    }

    private fun removeTile(i: Int) {
        if (tiles.size <= 1) return
        val t = tiles.removeAt(i)
        t.job?.cancel(); t.player?.release(); t.player = null
        audio = audioAfterRemove(audio, i)
        applyLimits()
    }

    private fun fullScreen(i: Int) {
        val c = tiles.getOrNull(i)?.channel ?: return
        tiles.forEach { it.job?.cancel(); it.player?.release(); it.player = null }
        val list = pool
        val idx = list.indexOfFirst { it.id == c.id }
        PlaybackHolder.request = if (idx >= 0) PlayRequest.Live(list, idx, direct) else PlayRequest.Live(listOf(c), 0, direct)
        startActivity(Intent(this, PlayerActivity::class.java))
        finish()
    }

    @Composable
    private fun Screen() {
        val slots = (tiles.size + if (tiles.size < MULTI_MAX) 1 else 0)
        val focus = remember { List(MULTI_MAX) { FocusRequester() } }
        var focused by remember { mutableIntStateOf(0) }
        var menuFor by remember { mutableStateOf<Int?>(null) }
        var pickFor by remember { mutableStateOf<Int?>(null) }
        var hint by remember { mutableStateOf(true) }
        val life by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
        LaunchedEffect(Unit) { delay(8000); hint = false }
        LaunchedEffect(menuFor, pickFor, slots) {
            if (menuFor == null && pickFor == null) { delay(60); runCatching { focus[focused.coerceIn(0, slots - 1)].requestFocus() } }
        }

        Box(Modifier.fillMaxSize().background(Color.Black)) {
            val (cols, rows) = multiGrid(slots)
            BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 36.dp), contentAlignment = Alignment.Center) {
                // Every picture 16:9, as big as the grid allows.
                val gap = 10.dp
                val byW = (maxWidth - gap * (cols - 1)) / cols
                val byH = ((maxHeight - gap * (rows - 1)) / rows) * (16f / 9f)
                val tileW = if (byW < byH) byW else byH
                Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                    for (r in 0 until rows) Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                        for (col in 0 until cols) {
                            val i = r * cols + col
                            val mod = Modifier.width(tileW).aspectRatio(16f / 9f)
                            if (i >= slots) { Spacer(mod); continue }
                            val t = tiles.getOrNull(i)
                            TileBox(
                                t, hasAudio = i == audio && t != null, isFocused = focused == i,
                                modifier = mod.focusRequester(focus[i])
                                    .onFocusChanged { if (it.isFocused) focused = i }
                                    .onKeyEvent { e ->
                                        if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                                        if (e.key in setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter)) {
                                            if (t == null) pickFor = i else menuFor = i
                                            true
                                        } else {
                                            val to = multiMove(i, e.key, slots)
                                            if (to != null) runCatching { focus[to].requestFocus() }
                                            e.key in setOf(Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown)
                                        }
                                    }
                                    .focusable(),
                            )
                        }
                    }
                }
            }
            if (hint) Text(
                "OK on a picture: sound, change channel, full screen  ·  Back: leave multi-view",
                fontSize = 14.sp, color = Color.White,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 8.dp)
                    .background(Color(0xCC000000), RoundedCornerShape(50)).padding(horizontal = 18.dp, vertical = 6.dp),
            )
            ReminderPopup(
                visible = life.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) && menuFor == null && pickFor == null,
                onWatch = { r ->
                    tiles.forEach { it.job?.cancel(); it.player?.release(); it.player = null }
                    PlaybackHolder.request = reminderRequest(r)
                    startActivity(Intent(this@MultiViewActivity, PlayerActivity::class.java))
                    finish()
                },
                onClosed = { runCatching { focus[focused.coerceIn(0, slots - 1)].requestFocus() } },
            )
        }

        menuFor?.let { i ->
            val t = tiles.getOrNull(i)
            if (t == null) { menuFor = null; return@let }
            TileMenu(t.channel, hasAudio = i == audio, canRemove = tiles.size > 1,
                onAudio = { audio = i; applyAudio(); menuFor = null },
                onChange = { menuFor = null; pickFor = i },
                onFull = { menuFor = null; fullScreen(i) },
                onRemove = { menuFor = null; removeTile(i); focused = focused.coerceAtMost(tiles.size - 1) },
                onDismiss = { menuFor = null })
        }
        pickFor?.let { i ->
            ChannelPicker(
                current = tiles.getOrNull(i)?.channel,
                onPick = { c -> pickFor = null; setChannel(i, c) },
                onDismiss = { pickFor = null },
            )
        }
    }

    @OptIn(UnstableApi::class)
    @Composable
    private fun TileBox(t: Tile?, hasAudio: Boolean, isFocused: Boolean, modifier: Modifier) {
        val shape = RoundedCornerShape(10.dp)
        Box(
            modifier.semantics(mergeDescendants = true) {}.clip(shape).background(if (t == null) Palette.card else Color.Black)
                .border(if (isFocused) BorderStroke(3.dp, Palette.accent) else BorderStroke(1.dp, Color(0x33FFFFFF)), shape),
            contentAlignment = Alignment.Center,
        ) {
            if (t == null) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Filled.Add, null, Modifier.size(40.dp), tint = if (isFocused) Palette.text else Palette.muted)
                    Text("Add a channel", fontSize = 16.sp, color = if (isFocused) Palette.text else Palette.muted, fontWeight = FontWeight.SemiBold)
                }
                return@Box
            }
            t.player?.let { p ->
                AndroidView(
                    factory = { ctx ->
                        (android.view.LayoutInflater.from(ctx).inflate(com.novabox.tv.R.layout.player_texture, null) as PlayerView).apply {
                            useController = false
                            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                            setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                            isFocusable = false
                            player = p
                        }
                    },
                    update = { it.player = p },
                    onRelease = { it.player = null },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            t.status?.let {
                Text(it, fontSize = 14.sp, color = Color.White, modifier = Modifier.padding(16.dp)
                    .background(Color(0xAA000000), RoundedCornerShape(8.dp)).padding(horizontal = 12.dp, vertical = 6.dp))
            }
            Row(
                Modifier.align(Alignment.BottomStart).padding(8.dp)
                    .background(Color(0xB3000000), RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (hasAudio) Icon(Icons.AutoMirrored.Filled.VolumeUp, "Sound", Modifier.padding(end = 6.dp).size(16.dp), tint = Palette.teal)
                Text("${t.channel.number}  ${t.channel.name}", fontSize = 13.sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }

    @Composable
    private fun TileMenu(
        c: Channel, hasAudio: Boolean, canRemove: Boolean,
        onAudio: () -> Unit, onChange: () -> Unit, onFull: () -> Unit, onRemove: () -> Unit, onDismiss: () -> Unit,
    ) {
        val fr = remember { FocusRequester() }
        LaunchedEffect(Unit) { delay(80); runCatching { fr.requestFocus() } }
        Dialog(onDismissRequest = onDismiss) {
            Column(Modifier.width(420.dp).background(Palette.bg2, RoundedCornerShape(22.dp)).padding(24.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Logo(c.logo, c.name, 40.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(c.name, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(18.dp))
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!hasAudio) NovaButton("Sound from this picture", onAudio, Modifier.fillMaxWidth().focusRequester(fr), icon = Icons.AutoMirrored.Filled.VolumeUp, primary = true)
                    NovaButton("Change channel", onChange, Modifier.fillMaxWidth().then(if (hasAudio) Modifier.focusRequester(fr) else Modifier), icon = Icons.Filled.SwapHoriz, primary = hasAudio)
                    NovaButton("Full screen", onFull, Modifier.fillMaxWidth(), icon = Icons.Filled.Fullscreen)
                    if (canRemove) NovaButton("Remove from multi-view", onRemove, Modifier.fillMaxWidth(), icon = Icons.Filled.Close)
                }
            }
        }
    }

    /** Categories on the left, their channels on the right; OK on a channel puts it in the picture. */
    @Composable
    private fun ChannelPicker(current: Channel?, onPick: (Channel) -> Unit, onDismiss: () -> Unit) {
        val favs by AppGraph.favorites.channels.collectAsState()
        val recent by AppGraph.recent.channels.collectAsState()
        val all = pool
        val groups: List<Pair<String, List<Channel>>> = remember(favs, recent) {
            if (direct) listOf("Free TV" to all)
            else buildList {
                val f = favs.mapNotNull { x -> all.firstOrNull { it.id == x.id } }
                if (f.isNotEmpty()) add("Favourites" to f)
                val r = recent.mapNotNull { x -> all.firstOrNull { it.id == x.id } }
                if (r.isNotEmpty()) add("Recent" to r)
                val layout = AppGraph.categories.get(com.novabox.tv.data.CategorySection.LIVE)
                add("All channels" to layout.channels(all))
                layout.visible(AppGraph.genres).forEach { g -> all.filter { it.genreId == g.id }.takeIf { it.isNotEmpty() }?.let { add(g.title to it) } }
            }
        }
        var group by remember { mutableIntStateOf(0) }
        val firstCat = remember { FocusRequester() }
        val firstChannel = remember { FocusRequester() }
        LaunchedEffect(Unit) { delay(80); runCatching { firstCat.requestFocus() } }
        Dialog(onDismissRequest = onDismiss, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
            Row(
                Modifier.width(820.dp).fillMaxHeight(0.86f).background(Palette.bg2, RoundedCornerShape(22.dp)).padding(22.dp).onBackKey(onDismiss),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(Modifier.width(240.dp).fillMaxHeight()) {
                    SectionTitle("PICK A CHANNEL")
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(4.dp)) {
                        itemsIndexed(groups) { gi, (title, list) ->
                            FocusSurface(
                                onClick = { group = gi; runCatching { firstChannel.requestFocus() } },
                                onFocus = { group = gi }, selected = gi == group, focusedScale = 1.03f,
                                modifier = Modifier.fillMaxWidth().then(if (gi == 0) Modifier.focusRequester(firstCat) else Modifier),
                            ) { f ->
                                Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(title, Modifier.weight(1f), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${list.size}", fontSize = 12.sp, color = if (f) Palette.onFocusMuted else Palette.muted)
                                }
                            }
                        }
                    }
                }
                val list = groups.getOrNull(group)?.second.orEmpty()
                val state = rememberLazyListState()
                LaunchedEffect(group) { state.scrollToItem(0) }
                LazyColumn(Modifier.weight(1f).fillMaxHeight(), state = state, verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(4.dp)) {
                    itemsIndexed(list, key = { _, c -> c.id }) { ci, c ->
                        FocusSurface(
                            onClick = { onPick(c) }, selected = c.id == current?.id, focusedScale = 1.02f,
                            modifier = Modifier.fillMaxWidth().then(if (ci == 0) Modifier.focusRequester(firstChannel) else Modifier),
                        ) { _ ->
                            Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("${c.number}", Modifier.width(44.dp), fontSize = 13.sp)
                                Logo(c.logo, c.name, 32.dp)
                                Spacer(Modifier.width(12.dp))
                                Text(c.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 15.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}
