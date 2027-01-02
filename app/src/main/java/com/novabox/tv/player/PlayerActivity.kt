package com.novabox.tv.player

import androidx.compose.foundation.layout.size
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.tv.material3.Icon
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.alpha
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.materialIcon
import androidx.compose.material.icons.materialPath
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.lifecycle.compose.currentStateAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Tracks
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Text
import com.novabox.tv.data.AppGraph
import com.novabox.tv.data.FoundSubtitles
import com.novabox.tv.data.OpenSubtitles
import com.novabox.tv.data.SubParser
import com.novabox.tv.data.SubQuery
import com.novabox.tv.data.Channel
import com.novabox.tv.data.EpgEntry
import com.novabox.tv.data.PlayRequest
import com.novabox.tv.data.PlaybackHolder
import com.novabox.tv.data.SettingsStore
import com.novabox.tv.data.CreditsGuess
import com.novabox.tv.data.CreditsLook
import com.novabox.tv.data.SkipPrints
import com.novabox.tv.data.SkipStore
import com.novabox.tv.data.WatchEntry
import com.novabox.tv.ui.FocusSurface
import com.novabox.tv.ui.Logo
import com.novabox.tv.ui.NovaButton
import com.novabox.tv.ui.NovaTheme
import com.novabox.tv.ui.Palette
import com.novabox.tv.ui.FavMark
import com.novabox.tv.ui.ProgressBar
import com.novabox.tv.ui.RowGap
import com.novabox.tv.ui.currentProgramme
import com.novabox.tv.ui.onBackKey
import com.novabox.tv.ui.spotItem
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit

private val PauseIcon = materialIcon(name = "Pause") {
    materialPath {
        moveTo(6f, 19f); horizontalLineTo(10f); verticalLineTo(5f); horizontalLineTo(6f); close()
        moveTo(14f, 5f); verticalLineTo(19f); horizontalLineTo(18f); verticalLineTo(5f); close()
    }
}

/** A speaker: the audio track. */
private val AudioIcon = materialIcon(name = "Audio") {
    materialPath {
        moveTo(3f, 9f); verticalLineTo(15f); horizontalLineTo(7f); lineTo(12f, 20f); verticalLineTo(4f); lineTo(7f, 9f); close()
        moveTo(16.5f, 12f); curveTo(16.5f, 10.2f, 15.5f, 8.7f, 14f, 8f); verticalLineTo(16f); curveTo(15.5f, 15.3f, 16.5f, 13.8f, 16.5f, 12f); close()
    }
}

/** A box with two caption lines. */
private val SubtitlesIcon = materialIcon(name = "Subtitles") {
    materialPath {
        moveTo(20f, 4f); horizontalLineTo(4f); curveTo(2.9f, 4f, 2f, 4.9f, 2f, 6f); verticalLineTo(18f); curveTo(2f, 19.1f, 2.9f, 20f, 4f, 20f)
        horizontalLineTo(20f); curveTo(21.1f, 20f, 22f, 19.1f, 22f, 18f); verticalLineTo(6f); curveTo(22f, 4.9f, 21.1f, 4f, 20f, 4f); close()
        moveTo(4f, 12f); horizontalLineTo(8f); verticalLineTo(14f); horizontalLineTo(4f); close()
        moveTo(14f, 18f); horizontalLineTo(4f); verticalLineTo(16f); horizontalLineTo(14f); close()
        moveTo(20f, 18f); horizontalLineTo(16f); verticalLineTo(16f); horizontalLineTo(20f); close()
        moveTo(20f, 14f); horizontalLineTo(10f); verticalLineTo(12f); horizontalLineTo(20f); close()
    }
}

/** A circular arrow: start over / last channel. */
private val RestartIcon = materialIcon(name = "Restart") {
    materialPath {
        moveTo(12f, 5f); verticalLineTo(1f); lineTo(7f, 6f); lineTo(12f, 11f); verticalLineTo(7f)
        curveTo(15.31f, 7f, 18f, 9.69f, 18f, 13f); reflectiveCurveTo(15.31f, 19f, 12f, 19f); reflectiveCurveTo(6f, 16.31f, 6f, 13f)
        horizontalLineTo(4f); curveTo(4f, 17.42f, 7.58f, 21f, 12f, 21f); reflectiveCurveTo(20f, 17.42f, 20f, 13f); reflectiveCurveTo(16.42f, 5f, 12f, 5f); close()
    }
}

/** A play triangle on a list: the next episode (Skip intro has the plain "next" icon). */
private val NextIcon = materialIcon(name = "NextEpisode") {
    materialPath {
        moveTo(3f, 5f); horizontalLineTo(17f); verticalLineTo(7f); horizontalLineTo(3f); close()
        moveTo(3f, 10f); horizontalLineTo(12f); verticalLineTo(12f); horizontalLineTo(3f); close()
        moveTo(3f, 15f); horizontalLineTo(12f); verticalLineTo(17f); horizontalLineTo(3f); close()
        moveTo(14f, 10f); lineTo(22f, 15f); lineTo(14f, 20f); close()
    }
}

/**
 * Text straight on the picture (2.17.1, Hussain's ask: no shaded panel behind the controls). Like subtitles it has a
 * dark outline, so it can be read on a bright scene too.
 */
@Composable
private fun PictureText(
    text: String, modifier: Modifier = Modifier, fontSize: androidx.compose.ui.unit.TextUnit, fontWeight: FontWeight = FontWeight.Medium,
    color: Color = Color.White, maxLines: Int = 1, lineHeight: androidx.compose.ui.unit.TextUnit = androidx.compose.ui.unit.TextUnit.Unspecified,
    textAlign: androidx.compose.ui.text.style.TextAlign? = null,
) {
    val edge = with(androidx.compose.ui.platform.LocalDensity.current) { 3.dp.toPx() }
    val outline = androidx.tv.material3.LocalTextStyle.current.copy(
        drawStyle = androidx.compose.ui.graphics.drawscope.Stroke(edge, join = androidx.compose.ui.graphics.StrokeJoin.Round))
    Box(modifier) {
        Text(text, Modifier.clearAndSetSemantics {}, fontSize = fontSize, fontWeight = fontWeight, color = Color(0xE6000000), maxLines = maxLines,
            overflow = TextOverflow.Ellipsis, lineHeight = lineHeight, textAlign = textAlign, style = outline)
        Text(text, fontSize = fontSize, fontWeight = fontWeight, color = color, maxLines = maxLines,
            overflow = TextOverflow.Ellipsis, lineHeight = lineHeight, textAlign = textAlign)
    }
}

/** A round icon button for the player controls. Its name shows underneath while it has focus. */
@Composable
private fun PlayerIconButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, primary: Boolean = false, icon: @Composable () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(62.dp)) {
        FocusSurface(
            onClick = onClick,
            modifier = modifier.size(if (primary) 46.dp else 40.dp).onFocusChanged { focused = it.isFocused },
            shape = androidx.compose.foundation.shape.CircleShape,
            container = if (primary) Palette.selected else Palette.raised,
            focusedScale = 1.15f,
        ) { _ ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { icon() }
        }
        PictureText(label, Modifier.padding(top = 5.dp).height(26.dp).alpha(if (focused) 1f else 0f),
            fontSize = 11.sp, maxLines = 2, lineHeight = 13.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

/** A circular arrow with the number of seconds inside: back (anticlockwise) or forward. */
@Composable
private fun SkipIcon(back: Boolean, seconds: Int) {
    Box(contentAlignment = Alignment.Center) {
        Icon(RestartIcon, null, Modifier.size(25.dp).graphicsLayer { if (!back) scaleX = -1f })
        Text("$seconds", fontSize = 7.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
internal fun VodControls(
    req: PlayRequest.Vod, playing: Boolean, position: Long, duration: Long, resumedAt: Long, scrubStart: Int,
    onBack10: () -> Unit, onToggle: () -> Unit, onFwd30: () -> Unit, onStartOver: () -> Unit,
    onTracks: (Int) -> Unit, onExit: () -> Unit, onSeekTo: (Long) -> Unit, onSkipIntro: (() -> Unit)? = null,
    modifier: Modifier = Modifier, preview: ScrubPreview? = null,
    /** Shows only: goes on to the next episode. */
    onNextEpisode: (() -> Unit)? = null,
    /** Back, unless it only drops a spot being scrubbed to. */
    onHide: () -> Unit = {},
) {
    // The controls open on the timeline (2.6.2): ◀ ▶ scrub, OK plays/pauses, ▼ reaches the buttons.
    val first = remember { FocusRequester() }
    val play = remember { FocusRequester() }
    val startDir = remember { scrubStart }
    LaunchedEffect(Unit) {
        if (runCatching { first.requestFocus() }.isFailure) { delay(50); runCatching { first.requestFocus() } }
    }
    Column(
        modifier.fillMaxWidth()
            // Not a preview handler: the timeline has first say, for Back while scrubbing. Left to Compose, the
            // first Back only took focus off the button and the controls stayed up, deaf to the remote (2.13).
            .onKeyEvent { e ->
                if (e.key != Key.Back) return@onKeyEvent false
                if (e.type == KeyEventType.KeyUp) onHide()
                true
            }
            .padding(start = 56.dp, end = 56.dp, bottom = 26.dp)
    ) {
        // The names make way for the picture above the timeline while scrubbing.
        Row(Modifier.alpha(if (preview?.from != null) 0f else 1f)) {
            PictureText(req.title, Modifier.weight(1f, fill = false).alignByBaseline(), fontSize = 22.sp, fontWeight = FontWeight.Bold)
            val more = listOfNotNull(req.subtitle.takeIf { it.isNotBlank() }, if (resumedAt > 0) "Resumed from ${formatTime(resumedAt)}" else null)
            if (more.isNotEmpty()) PictureText(more.joinToString("  ·  "), Modifier.padding(start = 14.dp).alignByBaseline(), fontSize = 15.sp)
        }
        Spacer(Modifier.height(14.dp))
        SeekBar(position, duration, onSeekTo, onToggle,
            // ▼ always lands on Play, not on whichever button sits under the middle of the bar (2.13).
            Modifier.focusRequester(first).focusProperties { down = play }, startDir, preview)
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = RowGap, verticalAlignment = Alignment.CenterVertically) {
            // Icon buttons, like a TV remote's transport keys; the focused one shows its name underneath.
            PlayerIconButton("Back 10 seconds", onBack10) { SkipIcon(back = true, seconds = 10) }
            PlayerIconButton(if (playing) "Pause" else "Play", onToggle, Modifier.focusRequester(play), primary = true) {
                Icon(if (playing) PauseIcon else Icons.Filled.PlayArrow, null, Modifier.size(22.dp))
            }
            PlayerIconButton("Forward 30 seconds", onFwd30) { SkipIcon(back = false, seconds = 30) }
            if (onSkipIntro != null) PlayerIconButton("Skip intro", onSkipIntro) { Icon(Icons.Filled.SkipNext, null, Modifier.size(20.dp)) }
            if (onNextEpisode != null) PlayerIconButton("Next episode", onNextEpisode) { Icon(NextIcon, null, Modifier.size(20.dp)) }
            if (resumedAt > 0) PlayerIconButton("Start over", onStartOver) { Icon(RestartIcon, null, Modifier.size(19.dp)) }
            PlayerIconButton("Audio and sync", { onTracks(C.TRACK_TYPE_AUDIO) }) { Icon(AudioIcon, null, Modifier.size(19.dp)) }
            PlayerIconButton("Subtitles", { onTracks(C.TRACK_TYPE_TEXT) }) { Icon(SubtitlesIcon, null, Modifier.size(19.dp)) }
            // No on-screen exit (2.4.2): the remote's Back hides the controls, then leaves the player.
        }
    }
}

/**
 * The progress bar, focused when the controls open (▲ from the buttons comes back). ◀ ▶ scrub: holding a direction
 * speeds up (10 s, then 30 s, 1 min, and bigger jumps). The time to jump to is shown above the
 * bar, and playback jumps there on OK or a moment after you stop moving. With a [preview], a picture of that
 * spot shows above the time, and the jump waits until it has been up for a moment.
 */
@Composable
private fun SeekBar(
    position: Long, duration: Long, onSeekTo: (Long) -> Unit, onToggle: () -> Unit,
    modifier: Modifier = Modifier, startDir: Int = 0, preview: ScrubPreview? = null,
) {
    var focused by remember { mutableStateOf(false) }
    // The press that opened the controls is already the first 10 s step.
    var target by remember {
        mutableStateOf<Long?>(if (startDir != 0 && duration > 0) (position + startDir * 10_000L).coerceIn(0L, duration) else null)
    }
    LaunchedEffect(target) {
        val t = target ?: return@LaunchedEffect
        preview?.moveTo(t)
        delay(900)
        if (preview?.from != null) {
            withTimeoutOrNull(5000) { snapshotFlow { preview.pictureAt == t || preview.from == null }.first { it } }
            if (preview.pictureAt == t) delay(1500)
        }
        onSeekTo(t); target = null
    }
    // The controls went away mid-scrub: nothing was chosen.
    DisposableEffect(Unit) { onDispose { if (target != null) preview?.cancel() } }
    val shown = target ?: position
    val fraction = if (duration > 0) (shown.toFloat() / duration).coerceIn(0f, 1f) else 0f
    Row(verticalAlignment = Alignment.CenterVertically) {
        PictureText(formatTime(position), Modifier.width(80.dp), fontSize = 14.sp)
        androidx.compose.foundation.layout.BoxWithConstraints(
            Modifier.weight(1f).height(44.dp)
                .then(modifier)
                .onFocusChanged {
                    // Only on losing focus: the first callback (not focused yet) mustn't drop the opening step.
                    val lost = focused && !it.isFocused
                    focused = it.isFocused
                    if (lost) target?.let { t -> onSeekTo(t); target = null }
                }
                .onPreviewKeyEvent { e ->
                    // Back while scrubbing drops the new spot and stays where playback is.
                    if (e.key == Key.Back && target != null) {
                        if (e.type == KeyEventType.KeyUp) { target = null; preview?.cancel() }
                        return@onPreviewKeyEvent true
                    }
                    if (e.type != KeyEventType.KeyDown || duration <= 0) return@onPreviewKeyEvent false
                    // The remote's transport keys while scrubbing (otherwise the player takes them first).
                    val media = target != null
                    val dir = when (e.key) {
                        Key.MediaRewind -> if (media) -1 else return@onPreviewKeyEvent false
                        Key.MediaFastForward -> if (media) 1 else return@onPreviewKeyEvent false
                        Key.MediaPlay, Key.MediaPlayPause -> {
                            val t = target ?: return@onPreviewKeyEvent false
                            onSeekTo(t); target = null
                            return@onPreviewKeyEvent true
                        }
                        Key.DirectionLeft -> -1
                        Key.DirectionRight -> 1
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                            // OK jumps to the new spot while scrubbing, otherwise plays/pauses.
                            val t = target
                            if (t != null) { onSeekTo(t); target = null } else if (e.nativeKeyEvent.repeatCount == 0) onToggle()
                            return@onPreviewKeyEvent true
                        }
                        else -> return@onPreviewKeyEvent false
                    }
                    val held = e.nativeKeyEvent.repeatCount
                    val step = when {
                        held < 3 -> 10_000L
                        held < 10 -> 30_000L
                        held < 20 -> 60_000L
                        else -> maxOf(120_000L, duration / 40)
                    }
                    target = ((target ?: position) + dir * step).coerceIn(0L, duration)
                    true
                }
                .focusable(),
            contentAlignment = Alignment.CenterStart,
        ) {
            val barH = if (focused) 8.dp else 4.dp
            // Dark under the light: it shows on a bright scene and on a dark one.
            val barShape = androidx.compose.foundation.shape.RoundedCornerShape(5.dp)
            Box(Modifier.fillMaxWidth().height(barH + 2.dp).background(Color(0x99000000), barShape))
            Box(Modifier.fillMaxWidth().height(barH).background(Color(0x59FFFFFF), barShape))
            Box(Modifier.fillMaxWidth(fraction).height(barH).background(Palette.accent, androidx.compose.foundation.shape.RoundedCornerShape(4.dp)))
            if (focused) {
                val x = maxWidth * fraction
                if (preview?.from != null) target?.let { t ->
                    // Taller than the bar's own row, so it is centred on it and lifted above the time.
                    PreviewCard(preview.picture.takeIf { preview.pictureAt == t },
                        Modifier.offset(x = (x - 112.dp).coerceIn(0.dp, maxWidth - 224.dp), y = (-107).dp).requiredSize(224.dp, 126.dp))
                }
                Box(Modifier.offset(x = x - 10.dp).size(20.dp).background(Color.White, androidx.compose.foundation.shape.CircleShape))
                Text(
                    formatTime(shown), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.Black,
                    modifier = Modifier.offset(x = (x - 30.dp).coerceIn(0.dp, maxWidth - 60.dp), y = (-26).dp)
                        .width(60.dp).background(Color.White, androidx.compose.foundation.shape.RoundedCornerShape(6.dp))
                        .padding(vertical = 2.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
        PictureText(if (duration > 0) formatTime(duration) else "--:--", Modifier.width(80.dp).padding(start = 12.dp), fontSize = 14.sp)
    }
}

/** The frame playback would start at, or a spinner while it loads. */
@Composable
private fun PreviewCard(picture: android.graphics.Bitmap?, modifier: Modifier) {
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp)
    Box(modifier.background(Color.Black, shape).border(2.dp, Color.White, shape).clip(shape), contentAlignment = Alignment.Center) {
        if (picture != null) Image(picture.asImageBitmap(), "Picture at this time", Modifier.fillMaxSize().padding(2.dp))
        else CircularProgressIndicator(Modifier.size(24.dp), color = Color.White, strokeWidth = 2.dp)
    }
}

internal fun formatTime(ms: Long): String {
    val t = ms / 1000
    val h = t / 3600; val m = (t % 3600) / 60; val s = t % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

@OptIn(UnstableApi::class)
class PlayerActivity : ComponentActivity() {

    private lateinit var player: ExoPlayer
    /** Writes stalls and their likely cause to the playback log (2.14). */
    private var monitor: PlaybackMonitor? = null
    /** The live channel being opened, for the playback log. */
    private var liveName = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppGraph.init(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val req = PlaybackHolder.request ?: run { finish(); return }

        val direct = (req as? PlayRequest.Live)?.direct == true || (req as? PlayRequest.Vod)?.direct == true
        val headers = if (direct) mapOf("User-Agent" to com.novabox.tv.data.FreeTv.USER_AGENT)
            else AppGraph.client?.playbackHeaders().orEmpty()
        val http = com.novabox.tv.data.Net.client().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).followRedirects(true).build()
        val dataSource = OkHttpDataSource.Factory(http)
            .setUserAgent(headers["User-Agent"])
            .setDefaultRequestProperties(headers - "User-Agent")
            .setTransferListener(PlaybackMonitor.counter)
        // The decoded sound also goes past the intro/credits listener (see SkipTap).
        val renderers = (object : DefaultRenderersFactory(applicationContext) {
            override fun buildAudioSink(context: android.content.Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
                DelayedAudioSink(DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(arrayOf(TeeAudioProcessor(skipTap)))
                    .build())
        })
            // 2.0.4: a decoder the TV won't start gives way to the next one (software included), and
            // sound the TV can't decode itself goes through FFmpeg.
            .setEnableDecoderFallback(true)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
        // OK on the channel left playing behind the Live tab takes its player back, without re-tuning.
        val adopted = (req as? PlayRequest.Live)?.takeIf { !it.direct }?.let { com.novabox.tv.ui.LiveHandoff.take(it.channels.getOrNull(it.index)?.id) }
        if (adopted != null) adoptedChannelId = req.let { it as PlayRequest.Live }.channels[req.index].id
        else com.novabox.tv.ui.LiveHandoff.stop()
        // The application context: a live player can outlive this screen (see LiveHandoff).
        player = adopted ?: ExoPlayer.Builder(applicationContext, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSource))
            .setLoadControl(AppGraph.settings.bufferSeconds.let { if (req is PlayRequest.Vod) Buffering.film(it) else Buffering.live(it) })
            .build()
        player.playWhenReady = true
        monitor = PlaybackMonitor(this, player)
        val settings = AppGraph.settings
        subtitleSize = settings.subtitleSize
        player.trackSelectionParameters = preferredTracks(player.trackSelectionParameters, settings.audioLang, settings.subtitleLang)
            .buildUpon().setForceHighestSupportedBitrate(settings.bestQuality)
            .apply { maxVideoSize(AppGraph.client?.profile?.resolution)?.let { (w, h) -> setMaxVideoSize(w, h) } }
            .build()
        val sharpenLevel = settings.sharpenLevel
        if (sharpenLevel > 0 && adopted == null) player.setVideoEffects(listOf(SharpenEffect(SharpenEffect.amountFor(sharpenLevel))))
        hdrSurface = settings.hdrOutput && displaySupportsHdr(this)
        mainListener = object : Player.Listener {
            override fun onTracksChanged(t: Tracks) {
                tracks = t
                if (settings.matchFrameRate) matchFrameRate(this@PlayerActivity, videoFrameRate(t))
            }
            override fun onPlayerError(error: PlaybackException) {
                // Some TVs can't run the sharpen filter: carry on without it rather than fail.
                if (sharpenOn && error.errorCode in setOf(PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSOR_INIT_FAILED, PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED)) {
                    sharpenOn = false
                    player.setVideoEffects(emptyList())
                    skipTap.jumpTo(player.currentPosition)
                    player.prepare()
                }
            }
        }
        player.addListener(mainListener!!)
        sharpenOn = sharpenLevel > 0 && adopted == null
        vodReq = req as? PlayRequest.Vod
        vodReq?.let { com.novabox.tv.data.LastWatched.saveVod(this, AppGraph.profiles.activeId, it) }

        setContent {
            NovaTheme(overVideo = true) {
                when (req) {
                    is PlayRequest.Live -> LivePlayer(req)
                    is PlayRequest.Vod -> {
                        // Autoplay moves on to the next episode in place.
                        var current by remember { mutableStateOf(req) }
                        androidx.compose.runtime.key(current) { VodPlayer(current) { n ->
                            // The old one goes first: until the next one's link came, its place near the end counted as the
                            // next one's. That marked it watched, and Try again opened it at the end (2.16.2).
                            player.stop(); player.clearMediaItems()
                            vodReq = n; current = n
                            com.novabox.tv.data.LastWatched.saveVod(this@PlayerActivity, AppGraph.profiles.activeId, n)
                        } }
                    }
                }
            }
        }
    }

    private var sharpenOn = false
    /** What the last decoder failure was about (e.g. "video/hevc"), shown with the error. */
    private var lastErrorDetail = ""
    /** Play on a SurfaceView instead of a TextureView (some decoders, e.g. Dolby Vision, only start on one). */
    private var forceSurface by androidx.compose.runtime.mutableStateOf(false)
    /** The stream address last handed to the player. */
    private var lastUrl = ""
    private var mainListener: Player.Listener? = null
    /** The live channel on screen, kept playing behind the Live tab after Back. */
    private var liveChannel: com.novabox.tv.data.Channel? = null
    /** Set when the player was taken over still playing this channel: the first tune is skipped. */
    private var adoptedChannelId: String? = null
    /** The player went on playing in the Live tab: this screen mustn't pause or release it. */
    private var handedOff = false

    override fun onPause() {
        super.onPause()
        // Back from live TV: the channel keeps playing in the Live tab while another is chosen.
        val c = liveChannel
        if (isFinishing && c != null && ::player.isInitialized && player.playerError == null && player.playbackState != Player.STATE_IDLE) {
            mainListener?.let { player.removeListener(it) }
            handedOff = com.novabox.tv.ui.LiveHandoff.offer(c, player)
            if (!handedOff) mainListener?.let { player.addListener(it) }
        }
        // Left by the viewer (Back, Exit, the end of a film): nothing to reopen at the next start,
        // unless the channel goes on playing behind the Live tab.
        if (isFinishing && !handedOff) com.novabox.tv.data.LastWatched.clear(this)
        // Saved before the screen underneath comes back, so a show's page opened from Continue watching
        // lands on the episode just watched (onStop runs only after that page has resumed).
        // Left during credits seen on screen: the episode is finished (2.17).
        if (isFinishing) saveProgress(ended = creditsFrom >= 0 && ::player.isInitialized && player.currentPosition >= creditsFrom)
    }
    /** Stands in for what is on screen in tests, which have no video. */
    @androidx.annotation.VisibleForTesting internal var pictureForTests: (() -> android.graphics.Bitmap)? = null

    /** Hears episodes' intros and credits (see [SkipTap]). */
    private val skipTap = SkipTap()
    /** Films use a SurfaceView instead of a TextureView so HDR reaches the TV. */
    private var hdrSurface = false

    /** The stream's audio and subtitle tracks, for the track panels. */
    private var tracks by mutableStateOf(Tracks.EMPTY)

    /** Subtitle size (2.10), changeable from the Subtitles panel while something plays. */
    private var subtitleSize by mutableIntStateOf(1)

    /** Sound timing (2.11, see [AudioDelay]): what it is remembered under, and its value in the Audio panel. */
    private var soundKey: String? = null
    private var soundDelay by mutableIntStateOf(0)

    /** Another channel, film or show: its own sound timing, used from the moment its stream starts. */
    private fun soundFor(key: String?) { soundKey = key; soundDelay = AudioDelay.get(this, key) }

    private fun changeSoundDelay(ms: Int) {
        soundDelay = ms
        AudioDelay.ms = ms
        AudioDelay.set(this, soundKey, ms)
    }

    /** Subtitles found online for the film or episode playing; [FoundSubtitles.Found.on] says if they show. */
    private var found by mutableStateOf<FoundSubtitles.Found?>(null)

    private fun changeFound(f: FoundSubtitles.Found) {
        found = f
        vodReq?.let { AppGraph.subtitles.update(it.key, f.shiftMs, f.on) }
    }

    /** The stream's own subtitles off while found ones show, without forgetting the language picked. */
    private fun muteOwnSubtitles() {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
    }

    /** Where the credits were seen on screen in the episode playing, in ms; -1 when they weren't. */
    private var creditsFrom = -1L

    /** The film or episode playing, for saving where the user stopped. */
    private var vodReq: PlayRequest.Vod? = null

    /** Saves the position for "Continue watching". [ended]: the video played to the end. */
    private fun saveProgress(ended: Boolean = false) {
        val r = vodReq ?: return
        if (r.key.isBlank() || !::player.isInitialized) return
        val dur = player.duration.takeIf { it > 0 && it != C.TIME_UNSET } ?: return
        // While scrubbing, the player is only looking ahead: what counts is where playback was.
        val pos = if (ended) dur else preview?.from ?: player.currentPosition.coerceAtLeast(0)
        val prev = AppGraph.watch.get(r.key)
        // A few seconds in isn't worth remembering, unless it replaces an older position.
        if (!ended && pos < WatchEntry.MIN_RESUME_MS && prev == null) return
        AppGraph.watch.save(
            WatchEntry(r.key, r.title, r.subtitle, r.poster, r.cmd, r.episode, r.direct, pos, dur, 0, ended || prev?.watched == true, r.item)
        )
    }

    /** Best version: the name of the copy playing when it isn't the channel picked ("CP24 4K"). */
    private var badgeNote by mutableStateOf("")

    /** Bumped on every new stream so the resolution tag shows once per stream. */
    private var streamSerial by mutableIntStateOf(0)

    /** [forceHls]: treat the stream as HLS even when its address doesn't end in .m3u8. */
    private fun play(url: String, forceHls: Boolean = false) {
        streamSerial++
        lastUrl = url
        android.util.Log.i("NovaPlay", "play ${if (forceHls) "(hls) " else ""}$url")
        monitor?.opening(vodReq?.let { r -> listOf(r.title, r.subtitle).filter { it.isNotBlank() }.joinToString(", ") } ?: liveName, url)
        skipTap.jumpTo(0)
        AudioDelay.ms = soundDelay
        val item = MediaItem.Builder().setUri(url).apply {
            when {
                forceHls || url.contains(".m3u8", ignoreCase = true) -> setMimeType(MimeTypes.APPLICATION_M3U8)
                url.contains(".mpd", ignoreCase = true) -> setMimeType(MimeTypes.APPLICATION_MPD)
            }
        }.build()
        player.setMediaItem(item)
        player.prepare()
        player.play()
    }

    /** The picture above the timeline while scrubbing a film or episode. */
    private var preview: ScrubPreview? = null
    private var playerView: PlayerView? = null

    /** Every jump within a film or episode goes through here, so [skipTap] knows about it first. */
    private fun seekVideo(ms: Long) {
        skipTap.jumpTo(ms.coerceAtLeast(0))
        player.seekTo(ms.coerceAtLeast(0))
    }

    /** Whether it was playing when the app was left (Home): something paused stays paused on return (2.13). */
    private var playOnReturn = true

    override fun onStop() {
        super.onStop()
        if (::player.isInitialized) playOnReturn = preview?.takeIf { it.from != null }?.resume ?: player.playWhenReady
        preview?.stop()
        saveProgress()
        com.novabox.tv.data.HomeRow.refresh(this)
        if (::player.isInitialized && !handedOff) player.pause()
    }

    override fun onStart() {
        super.onStart()
        if (::player.isInitialized && !handedOff && player.mediaItemCount > 0 && (vodReq == null || playOnReturn)) player.play()
    }

    override fun onDestroy() {
        super.onDestroy()
        monitor?.stop()
        if (::player.isInitialized && !handedOff) player.release()
    }

    @Composable
    private fun Video(useController: Boolean, modifier: Modifier = Modifier, texture: Boolean = false, liftSubtitles: Boolean = false, fill: Boolean = false) {
        AndroidView(
            factory = { ctx ->
                (if (texture) android.view.LayoutInflater.from(ctx).inflate(com.novabox.tv.R.layout.player_texture, null) as PlayerView else PlayerView(ctx)).apply {
                    playerView = this
                    player = this@PlayerActivity.player
                    this.useController = useController
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
                    keepScreenOn = true
                    if (useController) {
                        setShowNextButton(false); setShowPreviousButton(false)
                        controllerShowTimeoutMs = 4000
                        isFocusable = true
                        post { requestFocus() }
                    } else {
                        isFocusable = false
                    }
                }
            },
            // While the controls or the info bar are up, subtitles move above them instead of hiding behind.
            update = {
                it.resizeMode = if (fill) AspectRatioFrameLayout.RESIZE_MODE_FILL else AspectRatioFrameLayout.RESIZE_MODE_FIT
                it.subtitleView?.applySize(subtitleSize)
                it.subtitleView?.setBottomPaddingFraction(if (liftSubtitles) 0.36f else androidx.media3.ui.SubtitleView.DEFAULT_BOTTOM_PADDING_FRACTION)
            },
            modifier = modifier.fillMaxSize(),
        )
    }

    /**
     * A small "1080p" tag in the top-right corner that fades out 3 seconds after a stream starts. Kept
     * well inside the edges: many TVs crop the outer few percent of the picture (overscan).
     */
    @Composable
    private fun ResolutionBadge(modifier: Modifier = Modifier) {
        var label by remember { mutableStateOf("") }
        var shows by remember { mutableIntStateOf(0) }
        var visible by remember { mutableStateOf(false) }
        val serial = streamSerial
        DisposableEffect(serial) {
            var shown = false
            // The stream's own picture size (what the channel sends), not the decoder's output, which
            // some TVs keep at the previous channel's size when they reuse the decoder.
            fun show() {
                val f = player.videoFormat
                val w = f?.width?.takeIf { it > 0 } ?: player.videoSize.width
                val h = f?.height?.takeIf { it > 0 } ?: player.videoSize.height
                if (!shown && w > 0 && h > 0) {
                    shown = true
                    label = resolutionLabel(w, h) + badgeNote.takeIf { it.isNotEmpty() }?.let { " · $it" }.orEmpty()
                    shows++
                }
            }
            val l = object : Player.Listener {
                // Every new stream draws a first frame, even when its size is the same as the last one's.
                override fun onRenderedFirstFrame() = show()
            }
            player.addListener(l)
            onDispose { player.removeListener(l) }
        }
        LaunchedEffect(shows) {
            if (shows == 0) return@LaunchedEffect
            visible = true
            delay(3000)
            visible = false
        }
        AnimatedVisibility(visible, enter = fadeIn(), exit = fadeOut(tween(700)), modifier = modifier.padding(top = 48.dp, end = 80.dp)) {
            Text(
                label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White.copy(alpha = 0.9f),
                modifier = Modifier.background(Color(0x8C000000), androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }

    private fun detailed(code: String) = code.removePrefix("ERROR_CODE_") + lastErrorDetail.takeIf { it.isNotBlank() }?.let { ", $it" }.orEmpty()

    /** The format a decoder failed on, from the error's causes: "video/hevc 3840x2160" and the like. */
    @androidx.annotation.OptIn(UnstableApi::class)
    private fun decoderDetail(error: PlaybackException): String {
        var t: Throwable? = error
        while (t != null) {
            if (t is androidx.media3.exoplayer.mediacodec.MediaCodecRenderer.DecoderInitializationException) {
                android.util.Log.w("NovaPlay", "decoder init failed: ${t.mimeType} ${t.codecInfo?.name} ${t.diagnosticInfo}")
                return listOfNotNull(t.mimeType, t.codecInfo?.name).joinToString(" ")
            }
            if (t is androidx.media3.exoplayer.ExoPlaybackException && t.type == androidx.media3.exoplayer.ExoPlaybackException.TYPE_RENDERER) {
                t.rendererFormat?.let { f -> return listOfNotNull(f.sampleMimeType, f.codecs, if (f.width > 0) "${f.width}x${f.height}" else null).joinToString(" ") }
            }
            t = t.cause
        }
        return ""
    }

    @Composable
    private fun usePlayerError(onError: (String) -> Unit) {
        // The listener lives for the whole screen, so it must call the latest handler: an old one
        // would still point at the first channel watched.
        val handler by androidx.compose.runtime.rememberUpdatedState(onError)
        DisposableEffect(Unit) {
            val l = object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    // Handled in onCreate: playback restarts without the sharpen filter.
                    if (error.errorCode == PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSOR_INIT_FAILED ||
                        error.errorCode == PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED) return
                    // A live stream that fell behind (slow network) just jumps back to live; not a failure.
                    if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                        player.seekToDefaultPosition(); player.prepare(); return
                    }
                    lastErrorDetail = decoderDetail(error)
                    handler(error.errorCodeName)
                }
            }
            player.addListener(l)
            onDispose { player.removeListener(l) }
        }
    }

    // ---------------------------------------------------------------- VOD

    @Composable
    private fun VodPlayer(req: PlayRequest.Vod, onNext: (PlayRequest.Vod) -> Unit) {
        var status by remember { mutableStateOf<String?>("Loading…") }
        var controls by remember { mutableStateOf(true) }
        var okDown by remember { mutableStateOf(false) }
        var hideAt by remember { mutableLongStateOf(System.currentTimeMillis() + 5000) }
        var playing by remember { mutableStateOf(true) }
        var position by remember { mutableLongStateOf(0L) }
        var duration by remember { mutableLongStateOf(0L) }
        val rootFocus = remember { FocusRequester() }
        val previewScope = rememberCoroutineScope()
        val scrub = remember { ScrubPreview(player, previewScope, ::seekVideo) { w -> ScrubPreview.copyOf(playerView?.videoSurfaceView, w) } }
        DisposableEffect(scrub) {
            preview = scrub
            player.addListener(scrub)
            onDispose { player.removeListener(scrub); if (preview === scrub) preview = null }
        }
        var panel by remember { mutableStateOf<Int?>(null) }
        // Where playback resumed, for the "Start over" button; 0 when it started at the beginning.
        var resumedAt by remember { mutableLongStateOf(0L) }
        // Autoplay (Real-Debrid shows): the next episode is looked up near the end, then offered
        // with a countdown once this one finishes.
        val scope = rememberCoroutineScope()
        var nextLookup by remember { mutableStateOf<kotlinx.coroutines.Deferred<PlayRequest.Vod?>?>(null) }
        var ended by remember { mutableStateOf(false) }
        var upNext by remember { mutableStateOf<PlayRequest.Vod?>(null) }
        fun lookUpNext() = nextLookup ?: req.next?.let { find -> scope.async { runCatching { find(req.releaseName) }.getOrNull() }.also { nextLookup = it } }

        // Skip intro and Up next at the credits, for episodes: learned by ear from earlier episodes
        // of the same show (see SkipPrints). Nothing shows until a show's intro or credits is known.
        val show = remember(req) { SkipStore.showOf(req)?.takeIf { AppGraph.settings.skipIntros } }
        var prints by remember { mutableStateOf<SkipPrints.Show?>(null) }
        // Where this episode's intro was heard (start to end, in ms), and where its credits start.
        var introSpan by remember { mutableStateOf<LongRange?>(null) }
        var outroAt by remember { mutableLongStateOf(-1L) }
        // Up next was offered at the credits: Cancel then just carries on watching.
        var fromCredits by remember { mutableStateOf(false) }
        DisposableEffect(req) {
            skipTap.begin(show != null)
            onDispose {
                skipTap.enabled = false
                if (show != null) SkipStore.learnLater(show, skipTap.heard(req.key.ifBlank { req.title + req.subtitle }, introSpan != null, outroAt >= 0))
            }
        }
        LaunchedEffect(show) {
            if (show != null) prints = withContext(Dispatchers.IO) { runCatching { SkipStore.loadLearned(show) }.getOrNull() }
        }
        LaunchedEffect(prints) {
            val p = prints ?: return@LaunchedEffect
            val introPrint = p.intro; val outroPrint = p.outro
            val (introIdx, outroIdx) = withContext(Dispatchers.Default) { introPrint?.let { SkipPrints.Index(it) } to outroPrint?.let { SkipPrints.Index(it) } }
            while (true) {
                delay(2000)
                if (!player.isPlaying) continue
                val frame = SkipPrints.frameOf(player.currentPosition)
                if (introIdx != null && introPrint != null && introSpan == null && frame < SkipPrints.INTRO_FRAMES) {
                    val codes = skipTap.intro.copyOf()
                    val m = withContext(Dispatchers.Default) { SkipPrints.longestCommon(codes, introIdx, SkipPrints.MIN_DETECT, aUpTo = frame.coerceAtLeast(1)) }
                    if (m != null) introSpan = SkipPrints.msOf(m.aStart - m.bStart).coerceAtLeast(0)..SkipPrints.msOf(m.aStart + introPrint.size - m.bStart)
                    if (m != null) android.util.Log.i("NovaSkip", "intro heard: $introSpan")
                }
                val o = skipTap.outroStartFrame()
                if (outroIdx != null && outroPrint != null && outroAt < 0 && o >= 0 && frame > o) {
                    val codes = skipTap.outro.copyOf()
                    val heardTo = (frame - o).coerceAtMost(SkipPrints.REGION_FRAMES)
                    val m = withContext(Dispatchers.Default) { SkipPrints.longestCommon(codes, outroIdx, SkipPrints.MIN_DETECT, aUpTo = heardTo) }
                    if (m != null) outroAt = SkipPrints.msOf(o + m.aStart - m.bStart)
                    if (m != null) android.util.Log.i("NovaSkip", "credits heard from $outroAt")
                }
            }
        }
        // The credits have started: the episode counts as watched, and the next one is offered.
        LaunchedEffect(outroAt) {
            if (outroAt < 0 || ended || upNext != null) return@LaunchedEffect
            saveProgress(ended = true)
            val n = lookUpNext()?.await() ?: return@LaunchedEffect
            if (!ended && upNext == null) { fromCredits = true; upNext = n }
        }
        // Credits not recognised (each episode ends on another song, say): a Next episode pill near the end,
        // or where the viewer went on before. Only once there is a next episode, and only until it's turned down.
        val pillLeft = remember(show, duration) { if (show == null) 0L else CreditsGuess.left(duration, SkipStore.taught(show)) }
        val nearEnd = pillLeft > 0 && position >= duration - pillLeft && position < duration
        var hasNext by remember { mutableStateOf(false) }
        var upNextDeclined by remember { mutableStateOf(false) }
        LaunchedEffect(nearEnd) { if (nearEnd && !hasNext) hasNext = lookUpNext()?.await() != null }
        val offerNext = nearEnd && hasNext && outroAt < 0 && !ended && !upNextDeclined
        // Or seen: lettering on a dark picture for ten seconds near the end. The prompt goes away again by
        // itself when the story comes back (a scene between the credits).
        var creditsSeen by remember { mutableStateOf(false) }
        val lookForCredits = show != null && req.next != null && outroAt < 0 && !ended && !upNextDeclined && duration > 0 && position >= CreditsLook.lookFrom(duration)
        LaunchedEffect(lookForCredits) {
            if (!lookForCredits) return@LaunchedEffect
            val watch = CreditsLook.Watch()
            var at = -1L
            while (true) {
                delay(CreditsLook.EVERY_MS)
                if (!player.isPlaying || scrub.from != null || scrub.frozen != null) continue
                // A jump: what was seen before says nothing about here.
                val now = player.currentPosition
                if (at >= 0 && kotlin.math.abs(now - at) > 15_000) { watch.reset(); creditsSeen = false }
                at = now
                val t = System.nanoTime()
                val picture = (pictureForTests?.invoke() ?: ScrubPreview.copyOf(playerView?.videoSurfaceView, CreditsLook.WIDTH)) ?: continue
                val took = (System.nanoTime() - t) / 1_000_000
                val kind = withContext(Dispatchers.Default) {
                    val px = IntArray(picture.width * picture.height)
                    picture.getPixels(px, 0, picture.width, 0, 0, picture.width, picture.height)
                    CreditsLook.kindOf(px, picture.width, picture.height)
                }
                val seen = watch.add(kind)
                if (seen && !creditsSeen) com.novabox.tv.data.PlaybackLog.add(com.novabox.tv.data.LogKind.SKIP, "Credits seen on screen ${(duration - now) / 1000} s before the end (a look took $took ms)")
                creditsSeen = seen
                // A TV that is slow to copy the picture is asked half as often.
                if (took > 40) delay(CreditsLook.EVERY_MS)
            }
        }
        LaunchedEffect(creditsSeen) {
            creditsFrom = if (creditsSeen) player.currentPosition else -1L
            if (creditsSeen) {
                val n = lookUpNext()?.await() ?: return@LaunchedEffect
                if (!ended && upNext == null) { fromCredits = true; upNext = n }
            } else if (fromCredits && outroAt < 0 && !ended) { upNext = null; fromCredits = false }
        }
        // The Up next prompt has the remote while it's up: nothing else may be open, or take the focus back later.
        LaunchedEffect(upNext) { if (upNext != null) { controls = false; panel = null } }

        // Best version: better copies of this film the portal also carries ("… - 4K"), tried first.
        var copies by remember { mutableStateOf<List<String>>(emptyList()) }
        var copyIndex by remember { mutableIntStateOf(0) }
        // Subtitles found online earlier for this film or episode come back with it.
        LaunchedEffect(req) {
            // The last episode's found ones had switched the stream's own off: back to what was picked.
            if (found?.on == true) {
                val picked = req.item?.id?.let { ShowTracks.get(this@PlayerActivity, it).second } ?: AppGraph.settings.subtitleLang
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, picked == SettingsStore.SUBS_OFF).build()
            }
            found = null
            val f = withContext(Dispatchers.IO) { AppGraph.subtitles.load(req.key) }
            if (f != null) { found = f; if (f.on) muteOwnSubtitles() }
        }
        // The connection dropped (the router restarting, say): how often it was picked up again since it last played steadily.
        var drops by remember { mutableIntStateOf(0) }
        var fixStep by remember { mutableIntStateOf(0) }
        // It won't play: why, on a card with Try again (2.13). [refused]: the provider said no to the link.
        var failed by remember { mutableStateOf<String?>(null) }
        var refused by remember { mutableStateOf<String?>(null) }
        var attempt by remember { mutableIntStateOf(0) }
        // Where Try again carries on from; null for the usual start.
        var retryAt by remember { mutableStateOf<Long?>(null) }
        fun giveUp(why: String, byProvider: Boolean = false) {
            status = null; controls = false; panel = null
            if (byProvider) refused = why else failed = why
        }
        fun tryAgain() {
            if (position > 0) retryAt = position
            failed = null; refused = null; fixStep = 0; status = "Loading…"; attempt++
        }
        LaunchedEffect(req, attempt) {
            // Shared by a show's episodes, like its audio language.
            soundFor(req.item?.let { "${it.kind}:${it.id}" } ?: SkipStore.showOf(req) ?: req.key.ifBlank { null })
            try {
                // The languages picked last time for this show or film (2.3), else the general ones.
                req.item?.id?.let { id ->
                    val (a, t) = ShowTracks.get(this@PlayerActivity, id)
                    if (a != null || t != null) player.trackSelectionParameters = preferredTracks(player.trackSelectionParameters, a, t)
                    if (found?.on == true) muteOwnSubtitles()
                }
                val saved = req.key.takeIf { it.isNotBlank() }?.let { AppGraph.watch.get(it) }
                val startAt = retryAt ?: req.startAtMs ?: saved?.takeIf { it.inProgress }?.positionMs ?: 0L
                if (req.direct) play(req.cmd)
                else {
                    val client = AppGraph.client ?: error("Not connected")
                    val better = betterFilmCopies(req)
                    copies = better.map { it.cmd } + req.cmd
                    copyIndex = 0
                    badgeNote = better.firstOrNull()?.name.orEmpty()
                    monitor?.asking()
                    play(firstWorkingLink(client, copies, req.episode) { i -> copyIndex = i; badgeNote = if (i < better.size) better[i].name else "" })
                }
                if (startAt > 0) { seekVideo(startAt); resumedAt = startAt }
                status = null
                // Slow portals can take seconds to answer: count the 5 s from now, not from opening.
                hideAt = System.currentTimeMillis() + 5000
            } catch (e: Exception) {
                android.util.Log.w("NovaPlay", "vod start failed: ${e.message}")
                if (e is kotlinx.coroutines.CancellationException) throw e
                if (e is com.novabox.tv.data.LinkRefused) giveUp(e.reason, byProvider = true)
                else giveUp(startProblem(e))
            }
        }
        LaunchedEffect(Unit) {
            while (true) {
                position = scrub.from ?: player.currentPosition.coerceAtLeast(0)
                duration = player.duration.takeIf { it > 0 } ?: 0
                if (duration > 0) skipTap.durationMs = duration
                playing = if (scrub.from != null) scrub.resume else player.isPlaying || (player.playWhenReady && player.playbackState == Player.STATE_BUFFERING)
                if (controls && panel == null && scrub.from == null && System.currentTimeMillis() > hideAt && player.isPlaying) controls = false
                if (req.next != null && nextLookup == null && duration > 0 && position >= duration - 120_000) lookUpNext()
                delay(500)
            }
        }
        LaunchedEffect(Unit) {
            while (true) { delay(10_000); if (player.isPlaying) saveProgress() }
        }
        // Playing for a while again: the next lost connection gets all its tries.
        LaunchedEffect(drops) {
            var steady = 0
            while (drops > 0) { delay(1000); steady = if (player.isPlaying) steady + 1 else 0; if (steady >= 60) drops = 0 }
        }
        DisposableEffect(Unit) {
            val l = object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_ENDED && scrub.from == null) {
                        saveProgress(ended = true)
                        if (req.next == null) finish() else ended = true
                    }
                }
            }
            player.addListener(l)
            onDispose { player.removeListener(l) }
        }
        LaunchedEffect(controls, upNext == null) { if (!controls && upNext == null) runCatching { rootFocus.requestFocus() } }
        LaunchedEffect(ended) {
            if (!ended) return@LaunchedEffect
            status = "Looking for the next episode…"
            controls = false
            // Nothing found may only have been a request that failed: asked once more before giving up (2.16.2).
            val n = lookUpNext()?.await() ?: run { nextLookup = null; lookUpNext()?.await() }
            if (n == null) finish() else { status = null; upNext = n }
        }
        usePlayerError {
            if (Reconnect.isNetwork(it)) {
                val at = player.currentPosition
                val offline = !Reconnect.online(this@PlayerActivity)
                // Online, only a film that was already going: one that never started may just be a dead copy.
                if (drops < Reconnect.MAX_TRIES && (offline || at > 0)) {
                    drops++
                    android.util.Log.w("NovaPlay", "connection lost at $at ms (offline: $offline), try $drops")
                    status = Reconnect.MESSAGE
                    scope.launch {
                        if (Reconnect.wait(this@PlayerActivity)) {
                            skipTap.jumpTo(player.currentPosition.coerceAtLeast(0))
                            player.prepare()
                            status = null
                        } else giveUp("${streamProblem(it)} (${detailed(it)})")
                    }
                    return@usePlayerError
                }
            } else if (drops > 0 && "BAD_HTTP_STATUS" in it && !req.direct) {
                // The link ran out while the connection was down: carry on from here with a new one.
                drops = 0
                tryAgain()
                return@usePlayerError
            }
            // A better copy that won't play gives way to the next, then to the film as picked.
            if (!req.direct && copyIndex < copies.size - 1) {
                copyIndex++
                val at = player.currentPosition.coerceAtLeast(0).takeIf { it > 0 } ?: resumedAt
                status = "That copy isn't playing. Trying another…"
                badgeNote = ""
                scope.launch {
                    runCatching {
                        play((AppGraph.client ?: error("Not connected")).vodLink(copies[copyIndex], req.episode))
                        if (at > 0) seekVideo(at)
                        status = null
                    }.onFailure { giveUp(it.message ?: "the provider didn't answer") }
                }
                return@usePlayerError
            }
            // "Format isn't supported" (2.0.3): before giving up, try the usual ways round it, one at a time.
            val code = it
            android.util.Log.w("NovaPlay", "vod error $code on $lastUrl (fix step $fixStep)")
            val formatProblem = "PARSING" in code || "DECODER" in code || "DECODING" in code || "UNSUPPORTED" in code
            val decoderProblem = "DECODER" in code || "DECODING" in code
            if (formatProblem && fixStep < 5) {
                val at = player.currentPosition.coerceAtLeast(0).takeIf { p -> p > 0 } ?: resumedAt
                status = "Trying another way to play this…"
                scope.launch {
                    while (fixStep < 5) {
                        val step = fixStep++
                        val tried = runCatching {
                            when (step) {
                                // 1. A decoder that won't start on the small picture view may start on the full-screen one.
                                0 -> if (decoderProblem && !hdrSurface && !forceSurface) {
                                    forceSurface = true; delay(300); play(lastUrl); true
                                } else false
                                // 2. Without the sharpen filter, which some TVs can't run on every video.
                                1 -> if (sharpenOn) {
                                    sharpenOn = false; player.setVideoEffects(emptyList()); play(lastUrl); true
                                } else false
                                // 3. A stream address that doesn't say it's HLS but is.
                                2 -> if (!decoderProblem && lastUrl.isNotBlank() && !lastUrl.contains(".m3u8", true)) { play(lastUrl, forceHls = true); true } else false
                                // 4. Another file of the episode, when the portal has more than one (a lower quality may suit the TV).
                                3 -> if (!req.direct && req.cmd.startsWith(com.novabox.tv.data.StalkerClient.EPISODE_PREFIX)) {
                                    val client = AppGraph.client ?: error("Not connected")
                                    play(client.vodLink(req.cmd, req.episode, withSeries = false, filePick = 1)); true
                                } else false
                                // 5. A fresh link without the episode number, for portals that mix it into a file's link.
                                else -> if (!req.direct) {
                                    val client = AppGraph.client ?: error("Not connected")
                                    play(client.vodLink(copies.getOrNull(copyIndex) ?: req.cmd, req.episode, withSeries = req.episode == null)); true
                                } else false
                            }
                        }.getOrDefault(false)
                        if (tried) { if (at > 0) seekVideo(at); status = null; return@launch }
                    }
                    giveUp("${streamProblem(code)} (${detailed(code)})")
                }
                return@usePlayerError
            }
            giveUp("${streamProblem(it)} (${detailed(code)})")
        }

        // ◀ ▶ with the controls hidden open them on the timeline and start scrubbing that way (2.6.2).
        var scrubStart by remember { mutableStateOf(0) }
        // Every other way of showing the controls (play/pause keys, closing the audio/subtitle panel…) must not
        // repeat the last ◀ ▶ opening step: that jumped the video 10 s on its own.
        fun poke(scrub: Int = 0) { scrubStart = scrub; controls = true; hideAt = System.currentTimeMillis() + 5000 }
        fun seek(deltaMs: Long) {
            val max = if (duration > 0) duration else Long.MAX_VALUE
            seekVideo((player.currentPosition + deltaMs).coerceIn(0, max))
            position = player.currentPosition
            poke()
        }
        // Loading counts as playing: it can be paused too (2.16.2).
        fun playPause() {
            val on = player.playWhenReady && (player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING)
            if (on) player.pause() else player.play()
            playing = !on
        }
        fun toggle() { playPause(); poke() }
        val inIntro = introSpan?.let { position >= it.first - 500 && position < it.last - 1500 } == true
        fun skipIntro() { introSpan?.let { seekVideo(it.last); position = it.last } }

        // Next episode (2.13), from the controls: the one autoplay would go on to.
        var findingNext by remember { mutableStateOf(false) }
        fun nextNow() {
            if (findingNext) return
            findingNext = true
            val left = duration - position
            val credits = offerNext || outroAt in 0..position
            scope.launch {
                poke()
                status = "Looking for the next episode…"
                val n = lookUpNext()?.await()
                if (n != null) {
                    // From the credits on, the episode counts as watched.
                    saveProgress(ended = credits)
                    if (show != null && outroAt < 0) SkipStore.teach(show, duration, left)
                    onNext(n); return@launch
                }
                nextLookup = null
                status = "There is no next episode yet"
                delay(3000)
                if (failed == null && refused == null) status = null
                findingNext = false
            }
        }

        BackHandler(enabled = controls && panel == null) { controls = false }

        Box(
            Modifier.fillMaxSize().background(Color.Black)
                .focusRequester(rootFocus)
                .focusable()
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    // While scrubbing these belong to the timeline: the player is only looking ahead.
                    if (scrub.from != null && e.key in setOf(Key.MediaPlayPause, Key.MediaPlay, Key.MediaFastForward, Key.MediaRewind)) return@onPreviewKeyEvent false
                    if (scrub.from != null && e.key == Key.MediaPause) { scrub.resume = false; return@onPreviewKeyEvent true }
                    // At the Up next prompt they hold or go on with the video and its countdown, without opening anything over it.
                    if (upNext != null) when (e.key) {
                        Key.MediaPlayPause -> { if (!ended) playPause(); return@onPreviewKeyEvent true }
                        Key.MediaPlay -> { if (!ended) player.play(); return@onPreviewKeyEvent true }
                        Key.MediaPause -> { player.pause(); return@onPreviewKeyEvent true }
                        Key.MediaFastForward, Key.MediaRewind, Key.MediaAudioTrack, Key.Captions -> return@onPreviewKeyEvent true
                    }
                    when (e.key) {
                        Key.MediaPlayPause -> { toggle(); true }
                        Key.MediaPlay -> { player.play(); poke(); true }
                        Key.MediaPause -> { player.pause(); poke(); true }
                        Key.MediaFastForward -> { seek(30_000); true }
                        Key.MediaRewind -> { seek(-10_000); true }
                        // The remote's own audio-language and subtitle buttons, where it has them.
                        Key.MediaAudioTrack -> { panel = C.TRACK_TYPE_AUDIO; true }
                        Key.Captions -> { panel = C.TRACK_TYPE_TEXT; true }
                        else -> { if (controls) hideAt = System.currentTimeMillis() + 5000; false }
                    }
                }
                .onKeyEvent { e ->
                    // The controls open when OK is let go, so the same press can't also press a button.
                    if (e.type == KeyEventType.KeyUp && okDown && e.key in setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter)) {
                        okDown = false; if (inIntro) skipIntro() else if (offerNext) nextNow() else poke(); return@onKeyEvent true
                    }
                    if (e.type != KeyEventType.KeyDown || controls || panel != null || upNext != null || failed != null || refused != null || reminderShowing()) return@onKeyEvent false
                    when (e.key) {
                        Key.DirectionLeft -> { poke(scrub = -1); true }
                        Key.DirectionRight -> { poke(scrub = 1); true }
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> { scrubStart = 0; okDown = true; true }
                        Key.DirectionUp, Key.DirectionDown, Key.Menu -> { scrubStart = 0; poke(); true }
                        else -> false
                    }
                }
        ) {
            androidx.compose.runtime.key(forceSurface) { Video(useController = false, texture = !hdrSurface && !forceSurface, liftSubtitles = controls) }
            found?.takeIf { it.on && it.lines.isNotEmpty() }?.let { f -> FoundSubtitlesOverlay(f, subtitleSize, lifted = controls && panel == null) { player.currentPosition } }
            // Hides the player looking ahead while scrubbing, then the wait for the spot chosen.
            scrub.frozen?.let { still ->
                Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                    Image(still.asImageBitmap(), null, Modifier.fillMaxSize())
                    if (scrub.from == null) CircularProgressIndicator(Modifier.size(48.dp), color = Color.White)
                }
            }
            ResolutionBadge(Modifier.align(Alignment.TopEnd))
            status?.let {
                Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                    // The controls already name the video at the bottom: once is enough (2.4.1).
                    if (!controls) {
                        Text(req.title, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                        if (req.subtitle.isNotBlank()) Text(req.subtitle, color = Palette.muted)
                        Spacer(Modifier.height(10.dp))
                    }
                    Text(it, color = Palette.muted)
                }
            }
            AnimatedVisibility(controls && panel == null && failed == null && refused == null, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter)) {
                VodControls(req, playing, position, duration, resumedAt, scrubStart,
                    onBack10 = { seek(-10_000) }, onToggle = { toggle() }, onFwd30 = { seek(30_000) },
                    onStartOver = { seekVideo(0); position = 0; resumedAt = 0; poke() },
                    onTracks = { panel = it }, onExit = { finish() },
                    onSeekTo = { t -> scrub.commit(t); position = t; poke() },
                    onSkipIntro = if (inIntro) ({ skipIntro(); poke() }) else null, preview = scrub,
                    onNextEpisode = if (req.next != null) ({ nextNow() }) else null, onHide = { controls = false })
            }
            failed?.let { why ->
                StreamStuck(req.title, why, Modifier.align(Alignment.Center), onRetry = { tryAgain() }, onExit = { finish() }, film = true)
            }
            refused?.let { why ->
                ProviderRefused(req.title, why, Modifier.align(Alignment.Center), film = true, onExit = { finish() }) { tryAgain() }
            }
            AnimatedVisibility(inIntro && !controls && upNext == null && panel == null, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomEnd)) {
                OkPill("Skip intro")
            }
            AnimatedVisibility(offerNext && !inIntro && !controls && upNext == null && panel == null && status == null && failed == null && refused == null,
                enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomEnd)) { OkPill("Next episode") }
            TrackPanelHost(panel, Modifier.align(Alignment.CenterEnd)) { panel = null; poke() }
            upNext?.let { n ->
                UpNext(n, Modifier.align(Alignment.BottomEnd), seconds = if (fromCredits && outroAt < 0) 15 else 10,
                    holding = { fromCredits && !ended && !player.playWhenReady },
                    onPlay = { if (fromCredits) saveProgress(ended = true); onNext(n) },
                    onCancel = { if (fromCredits && !ended) { upNext = null; fromCredits = false; upNextDeclined = true } else finish() })
            }
            Reminders { runCatching { rootFocus.requestFocus() } }
        }
    }

    /** True while a guide reminder is up and has the remote. */
    private fun reminderShowing() = com.novabox.tv.ui.DueReminders.queue.value.isNotEmpty()

    /** Guide reminders while this screen is in front; "Watch now" opens the channel. */
    @Composable
    private fun Reminders(onLiveSwitch: ((com.novabox.tv.data.Reminder) -> Boolean)? = null, onClosed: () -> Unit) {
        val state by androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle.currentStateAsState()
        com.novabox.tv.ui.ReminderPopup(
            visible = state.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED),
            onWatch = { r ->
                if (onLiveSwitch?.invoke(r) != true) {
                    saveProgress()
                    PlaybackHolder.request = com.novabox.tv.ui.reminderRequest(r)
                    startActivity(android.content.Intent(this, PlayerActivity::class.java))
                    finish()
                }
            },
            onClosed = onClosed,
        )
    }

    /** Skip intro, or Next episode at the end: shown while the controls are hidden, when OK does just that. */
    @Composable
    private fun OkPill(label: String) {
        Row(
            Modifier.padding(48.dp).background(Palette.focus, Palette.buttonShape)
                .padding(horizontal = 22.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.SkipNext, null, Modifier.size(24.dp), tint = Palette.onFocus)
            Spacer(Modifier.width(8.dp))
            Text(label, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Palette.onFocus)
        }
    }

    /** "Up next" with a countdown; OK plays now, Back or Cancel leaves the player. It waits while [holding] (paused) or off the screen. */
    @Composable
    private fun UpNext(next: PlayRequest.Vod, modifier: Modifier, seconds: Int = 10, holding: () -> Boolean = { false }, onPlay: () -> Unit, onCancel: () -> Unit) {
        var left by remember { mutableIntStateOf(seconds) }
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            delay(60); runCatching { first.requestFocus() }
            while (left > 0) {
                delay(1000)
                if (!holding() && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) left--
            }
            onPlay()
        }
        Column(
            modifier.padding(40.dp).width(420.dp).background(Palette.panel, Palette.shape)
                .padding(22.dp).onBackKey(onCancel)
        ) {
            Text("UP NEXT", fontSize = 12.sp, color = Palette.accent, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
            Text(next.title, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("Starts in $left s", fontSize = 14.sp, color = Palette.muted)
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = RowGap) {
                NovaButton("Play now", onPlay, Modifier.focusRequester(first), icon = Icons.Filled.PlayArrow, primary = true)
                NovaButton("Cancel", onCancel)
            }
        }
    }

    /** The Audio or Subtitles panel on the right, when [type] is set. */
    @Composable
    private fun TrackPanelHost(type: Int?, modifier: Modifier, onClose: () -> Unit) {
        BackHandler(enabled = type != null) { onClose() }
        AnimatedVisibility(
            type != null, modifier = modifier,
            enter = slideInHorizontally { it } + fadeIn(), exit = slideOutHorizontally { it } + fadeOut(),
        ) {
            // Keep the last type while the panel slides out.
            var shown by remember { mutableIntStateOf(C.TRACK_TYPE_AUDIO) }
            if (type != null) shown = type
            TrackPanel(shown, onClose)
        }
    }

    @Composable
    private fun TrackPanel(type: Int, onClose: () -> Unit) {
        val options = trackOptions(tracks, type)
        val subs = type == C.TRACK_TYPE_TEXT
        // Films and episodes can look for subtitles online; live channels only have their own.
        val vod = vodReq?.takeIf { subs }
        var finding by remember(type) { mutableStateOf(false) }
        val first = remember { FocusRequester() }
        LaunchedEffect(type, finding) { delay(60); runCatching { first.requestFocus() } }
        Column(
            Modifier.width(400.dp).fillMaxHeight().background(Palette.panel).padding(24.dp).onBackKey { if (finding) finding = false else onClose() }
        ) {
            Text(if (finding) "Find subtitles" else if (subs) "Subtitles" else "Audio", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(
                if (finding) "From OpenSubtitles.com. Pick the closest match." else if (subs) "Your choice is used for the next videos too." else if (options.size < 2) "This stream has only one audio track." else "Lodestar picks this language first next time.",
                fontSize = 13.sp, color = Palette.muted,
            )
            Spacer(Modifier.height(14.dp))
            if (finding && vod != null) {
                FindSubtitles(remember(vod) { SubQuery.of(vod) }, remember { OpenSubtitles(AppGraph.settings) }) { label, text ->
                    AppGraph.subtitles.save(vod.key, label, text)
                    found = FoundSubtitles.Found(label, SubParser.parse(text), 0, true)
                    muteOwnSubtitles()
                    onClose()
                }
                return@Column
            }
            val timing = remember { FocusRequester() }
            var generalSaved by remember { mutableIntStateOf(0) }
            val f = found?.takeIf { vod != null }
            val showing = f?.on == true
            if (subs && options.isEmpty() && f == null) Text(if (vod != null) "This video has no subtitles of its own." else "This channel has no subtitles.", color = Palette.muted, fontSize = 15.sp, modifier = Modifier.padding(bottom = 10.dp))
            fun pick(o: TrackOption) {
                if (f != null && f.on) changeFound(f.copy(on = false))
                // The sound restarts from here: the intro/credits listener must know where it is.
                skipTap.jumpTo(player.currentPosition)
                applyTrack(player, type, o)
                if (!subs) o.lang?.let { AppGraph.settings.audioLang = it }
                else if (o.lang != null) AppGraph.settings.subtitleLang = o.lang
                // …and for this show or film in particular.
                val showId = vodReq?.item?.id
                if (showId != null && o.lang != null) ShowTracks.save(this@PlayerActivity, showId, type, o.lang)
                // Also for the next channel or episode in this player, not only the next time it opens.
                player.trackSelectionParameters = preferredTracks(player.trackSelectionParameters,
                    if (!subs) o.lang else null, if (subs) o.lang else null)
                onClose()
            }
            val focusIndex = if (showing) -1 else options.indexOfFirst { it.selected }.coerceAtLeast(0)
            val generalDelay = remember(generalSaved) { AudioDelay.general(this@PlayerActivity) }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(4.dp)) {
                if (subs || options.size > 1) itemsIndexed(options) { i, o ->
                    // While found ones show, the stream's own are switched off, but "Off" isn't what's on.
                    PanelRow(o.label, o.selected && !showing, if (i == focusIndex) first else null) { pick(o) }
                }
                if (!subs) {
                    item(key = "timing") {
                        Column(Modifier.padding(top = if (options.size < 2) 0.dp else 14.dp)) {
                            Text("Sound timing", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            Text(
                                "Voices before the lips move? Press ▶ until they match. After the lips? Press ◀. " +
                                    "Remembered for this ${if (vodReq == null) "channel" else if (vodReq?.episode != null) "show" else "title"}.",
                                fontSize = 13.sp, color = Palette.muted, modifier = Modifier.padding(top = 2.dp, bottom = 8.dp),
                            )
                            SoundTiming(soundDelay, if (options.size < 2) first else timing, { changeSoundDelay(it) }, onClose)
                        }
                    }
                    // Either row can vanish when used, so the remote goes back to the timing first.
                    fun backToTiming() { runCatching { (if (options.size < 2) first else timing).requestFocus() } }
                    if (soundDelay != 0) item(key = "instep") { PanelRow("Put back in step", false, null) { backToTiming(); changeSoundDelay(0) } }
                    if (soundDelay != generalDelay) item(key = "everywhere") {
                        PanelRow("Use for all channels and films", false, null) {
                            backToTiming()
                            AudioDelay.setGeneral(this@PlayerActivity, soundKey, soundDelay)
                            generalSaved++
                        }
                    }
                }
                if (subs) {
                    if (f != null) {
                        if (options.isEmpty()) item(key = "off") { PanelRow("Off", !f.on, if (!f.on) first else null) { changeFound(f.copy(on = false)); onClose() } }
                        item(key = "found") { PanelRow(f.label, f.on, if (f.on) first else null) { muteOwnSubtitles(); changeFound(f.copy(on = true)); onClose() } }
                        if (f.on) item(key = "timing") {
                            Column(Modifier.padding(start = 14.dp, top = 8.dp, bottom = 6.dp)) {
                                Text("Timing: ${shiftLabel(f.shiftMs)}", fontSize = 14.sp, color = Palette.muted, modifier = Modifier.padding(bottom = 8.dp))
                                Row(horizontalArrangement = RowGap) {
                                    NovaButton("Earlier", { changeFound(f.copy(shiftMs = f.shiftMs - 500)) })
                                    NovaButton("Later", { changeFound(f.copy(shiftMs = f.shiftMs + 500)) })
                                }
                            }
                        }
                    }
                    if (vod != null) item(key = "find") {
                        PanelRow(if (f == null) "Find subtitles online" else "Find other subtitles", false, if (options.isEmpty() && f == null) first else null) { finding = true }
                    }
                    item(key = "size") {
                        PanelRow("Size: ${SettingsStore.SUBTITLE_SIZES[subtitleSize]}", false, if (options.isEmpty() && vod == null) first else null) {
                            subtitleSize = (subtitleSize + 1) % SettingsStore.SUBTITLE_SIZES.size
                            AppGraph.settings.subtitleSize = subtitleSize
                        }
                    }
                }
            }
        }
    }

    /** One line of the Audio or Subtitles panel. */
    @Composable
    private fun PanelRow(label: String, selected: Boolean, focus: FocusRequester?, onClick: () -> Unit) {
        FocusSurface(onClick, Modifier.fillMaxWidth().then(if (focus != null) Modifier.focusRequester(focus) else Modifier), selected = selected, focusedScale = 1.02f) { f ->
            Row(Modifier.padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.weight(1f), fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (selected) Text("✓", color = if (f) Palette.onFocus else Palette.accent, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
        }
    }

    /**
     * A stream link for the first copy the portal will hand one out for (2.4.1). The portal's
     * create_link can fail for one copy (HTTP 404 when its file is gone from the provider's storage,
     * or a passing hiccup), which used to stop playback even when another copy was fine. Each copy is
     * tried in turn, the film as picked twice, a second apart. [onCopy] is told which copy is used.
     */
    private suspend fun firstWorkingLink(
        client: com.novabox.tv.data.StalkerClient, cmds: List<String>, episode: Int?, onCopy: (Int) -> Unit,
    ): String {
        var last: Exception? = null
        for ((i, cmd) in cmds.withIndex()) {
            repeat(if (i == cmds.lastIndex) 2 else 1) { attempt ->
                if (attempt > 0) delay(1000)
                try {
                    val link = client.vodLink(cmd, episode)
                    onCopy(i)
                    return link
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: com.novabox.tv.data.LinkRefused) {
                    // The whole account was refused: other copies would be too, and asking again only
                    // makes the provider hold the block longer (2.5.1).
                    android.util.Log.w("NovaPlay", "create_link refused for copy $i: ${e.reason}")
                    if (e.waitMs > 0) throw e
                    last = e
                    return@repeat
                } catch (e: Exception) {
                    android.util.Log.w("NovaPlay", "create_link failed for copy $i (try ${attempt + 1}): ${e.message}")
                    last = e
                }
            }
        }
        throw last ?: IllegalStateException("No copy to play")
    }

    /** What went wrong asking the portal for a film, in words. */
    private fun startProblem(e: Exception): String {
        val m = e.message.orEmpty()
        return when {
            "HTTP 404" in m -> "the provider couldn't find this video's file (HTTP 404). It may have been removed; try another copy or try again later"
            Regex("HTTP 5\\d\\d").containsMatchIn(m) -> "the provider's server had a problem ($m). Try again in a few minutes"
            else -> m
        }
    }

    /**
     * Best version, for films: asks the portal for the film's name and keeps better-quality copies of
     * it (same name and year, "4K" or "FHD" in the title), best first. The film's page has usually asked
     * already (2.16). Gives up after 4 s so a slow
     * search never holds up playback.
     */
    private suspend fun betterFilmCopies(req: PlayRequest.Vod): List<com.novabox.tv.data.VodItem> {
        val item = req.item ?: return emptyList()
        if (req.episode != null || req.cmd != item.cmd) return emptyList()
        val client = AppGraph.client ?: return emptyList()
        val query = com.novabox.tv.data.Variants.queryFor(item) ?: return emptyList()
        val found = kotlinx.coroutines.withTimeoutOrNull(4000) {
            runCatching { client.filmsNamed(query) }.getOrNull()
        } ?: return emptyList()
        return com.novabox.tv.data.Variants.betterFilms(item, found, variantMaxRank(client.profile.resolution))
    }

    // ---------------------------------------------------------------- live

    @Composable
    private fun LivePlayer(req: PlayRequest.Live) {
        var channels by remember { mutableStateOf(req.channels) }
        var index by remember { mutableIntStateOf(req.index.coerceIn(0, (channels.size - 1).coerceAtLeast(0))) }
        // The channel watched before this one, for "Last channel". Starts from the recent list.
        var lastChannel by remember {
            mutableStateOf(if (req.direct) null else AppGraph.recent.channels.value.firstOrNull { it.id != req.channels.getOrNull(req.index)?.id })
        }
        var panel by remember { mutableStateOf<Int?>(null) }
        var showMenu by remember { mutableStateOf(false) }
        // OK was pressed with the menu closed; the menu opens when it is let go.
        var okDown by remember { mutableStateOf(false) }
        var showList by remember { mutableStateOf(false) }
        var bannerUntil by remember { mutableLongStateOf(System.currentTimeMillis() + 5000) }
        var showBanner by remember { mutableStateOf(true) }
        var status by remember { mutableStateOf<String?>(null) }
        var epg by remember { mutableStateOf<List<EpgEntry>>(emptyList()) }
        val favs by AppGraph.favorites.channels.collectAsState()
        val scope = rememberCoroutineScope()
        val rootFocus = remember { FocusRequester() }
        val channel = channels.getOrNull(index)
        var retries by remember { mutableIntStateOf(0) }
        // Set (to the reason) when three tries failed: the viewer is asked whether to try again.
        var stuck by remember { mutableStateOf<String?>(null) }
        // 2.5.1: the provider refused the stream link, in its own words. No automatic retries: the
        // viewer is told why, and a retry waits out the hold-off so the provider isn't hammered.
        var refused by remember { mutableStateOf<String?>(null) }
        // Free TV lists the same channel more than once (other feeds or qualities); when one feed
        // fails, the next one is tried before giving up.
        val triedFeeds = remember { mutableSetOf<String>() }
        // Best version: the copies of this channel (SD, HD, 4K), best first, and which one is playing.
        var copies by remember { mutableStateOf<List<Channel>>(emptyList()) }
        var copyIndex by remember { mutableIntStateOf(0) }
        // Fit to screen (2.0.2): offered for a few seconds when the picture isn't the TV's shape.
        var fit by remember(channel?.id) { mutableStateOf(channel != null && FitScreen.isOn(this@PlayerActivity, channel.id)) }
        var fitOfferUntil by remember { mutableLongStateOf(0L) }
        var fitAsk by remember { mutableStateOf(false) }
        val screen = androidx.compose.ui.platform.LocalConfiguration.current
        DisposableEffect(channel?.id) {
            // Offered once per tune: a stream that switches quality changes size every few seconds, and
            // each offer used to bring the chip back and take over OK (the menu wouldn't open).
            var offered = false
            val l = object : Player.Listener {
                override fun onVideoSizeChanged(v: VideoSize) {
                    val c = channel ?: return
                    if (offered || v.width <= 0 || v.height <= 0) return
                    if (FitScreen.isOn(this@PlayerActivity, c.id) ||
                        FitScreen.mismatch(v.width, v.height, v.pixelWidthHeightRatio, screen.screenWidthDp.toFloat(), screen.screenHeightDp.toFloat())) {
                        offered = true
                        fitOfferUntil = System.currentTimeMillis() + 8000
                    }
                }
            }
            player.addListener(l)
            onDispose { player.removeListener(l); fitOfferUntil = 0L }
        }
        LaunchedEffect(fitOfferUntil) {
            val wait = fitOfferUntil - System.currentTimeMillis()
            if (wait > 0) { delay(wait); fitOfferUntil = 0L }
        }
        val fitOffered = fitOfferUntil > 0L

        // What is on screen now. Anything that waits (a retry, a link from the portal) must ask this again
        // afterwards: [channel] in there is still the one from before the wait (2.13).
        fun current() = channels.getOrNull(index)
        val waiting = remember { mutableListOf<kotlinx.coroutines.Job>() }
        fun later(block: suspend kotlinx.coroutines.CoroutineScope.() -> Unit) {
            waiting.removeAll { it.isCompleted }
            waiting += scope.launch(block = block)
        }
        // The channel the player was last given a stream for: a failure before that is the previous one's.
        var tuned by remember { mutableStateOf<String?>(null) }

        // On the channel rather than its place in the list, which another list can share (2.13).
        LaunchedEffect(channel?.id) {
            val c = channel ?: return@LaunchedEffect
            // Retries for the channel left behind must not bring it back.
            waiting.forEach { it.cancel() }; waiting.clear()
            copies = emptyList(); copyIndex = 0
            tuned = c.id.takeIf { adoptedChannelId == it }
            liveName = c.name
            soundFor("live:${c.id}")
            if (adoptedChannelId == c.id) AudioDelay.ms = soundDelay
            status = "Tuning…"
            retries = 0
            stuck = null; refused = null
            epg = emptyList()
            showBanner = true
            bannerUntil = System.currentTimeMillis() + 5000
            com.novabox.tv.data.LastWatched.saveLive(this@PlayerActivity, AppGraph.profiles.activeId, c, req.direct)
            if (req.direct) {
                triedFeeds.clear(); triedFeeds += c.cmd
                tuned = c.id
                play(c.cmd)
                status = null
                return@LaunchedEffect
            }
            liveChannel = c
            AppGraph.settings.lastChannelId = c.id
            val before = AppGraph.recent.channels.value.firstOrNull()
            if (before != null && before.id != c.id) lastChannel = before
            AppGraph.recent.add(c)
            // Off the main thread: with thousands of channels this used to hold up each zap.
            val best = if (AppGraph.settings.bestVariant) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                com.novabox.tv.data.Variants.forChannel(c, AppGraph.channels, variantMaxRank(AppGraph.client?.profile?.resolution))
            } else listOf(c)
            copies = best; copyIndex = 0
            badgeNote = best.first().takeIf { it.id != c.id }?.name.orEmpty()
            try {
                val client = AppGraph.client ?: error("Not connected")
                // The preview left playing is kept only when it's already the copy we want.
                if (adoptedChannelId == c.id && best.first().id == c.id) { adoptedChannelId = null; monitor?.carryOn(c.name) }
                else {
                    adoptedChannelId = null
                    monitor?.asking()
                    val link = client.liveLink(best.first(), fast = true)
                    tuned = c.id
                    play(link)
                    // Best version shouldn't cost zapping speed: a better copy that hasn't started
                    // within 4 s gives way to the channel picked (it used to wait for an error).
                    if (best.first().id != c.id) later {
                        delay(4000)
                        if (current()?.id == c.id && copyIndex == 0 && !player.isPlaying) {
                            copyIndex = best.indexOfFirst { it.id == c.id }.coerceAtLeast(0)
                            badgeNote = ""
                            val own = runCatching { client.liveLink(c, fast = true) }.getOrNull()
                            if (own != null && current()?.id == c.id) play(own)
                        }
                    }
                }
                status = null
                epg = runCatching { client.shortEpg(c.id, 3) }.getOrDefault(emptyList())
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: com.novabox.tv.data.LinkRefused) {
                // Only this copy was refused (off air, not in the package): the channel as picked may still play.
                val client = AppGraph.client
                if (e.waitMs == 0L && best.first().id != c.id && client != null) {
                    copyIndex = best.indexOfFirst { it.id == c.id }.coerceAtLeast(0); badgeNote = ""
                    try { val own = client.liveLink(c, fast = true); tuned = c.id; play(own); status = null; return@LaunchedEffect }
                    catch (e2: kotlinx.coroutines.CancellationException) { throw e2 }
                    catch (e2: com.novabox.tv.data.LinkRefused) { status = null; refused = e2.reason; return@LaunchedEffect }
                    catch (e2: Exception) { status = "Couldn't tune: ${e2.message}"; return@LaunchedEffect }
                }
                status = null
                refused = e.reason
            } catch (e: Exception) {
                status = "Couldn't tune: ${e.message}"
            }
        }
        LaunchedEffect(bannerUntil) {
            delay((bannerUntil - System.currentTimeMillis()).coerceAtLeast(0))
            showBanner = false
        }
        LaunchedEffect(showMenu, showList, panel) {
            if (!showMenu && !showList && panel == null) runCatching { rootFocus.requestFocus() }
        }
        // Waits for the stream to start, then clears the message; a steady stream earns fresh retries.
        fun watchStart() {
            later {
                repeat(60) { delay(500); if (player.isPlaying) { status = null; delay(30_000); if (player.isPlaying) retries = 0; return@later } }
            }
        }
        fun retune(c: Channel, forceHls: Boolean = false) {
            val on = current()?.id
            later {
                if (req.direct) { tuned = on; play(c.cmd, forceHls) }
                else {
                    val link = try { AppGraph.client?.liveLink(c) }
                    catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (e: com.novabox.tv.data.LinkRefused) { status = null; refused = e.reason; return@later }
                    catch (e: Exception) { null }
                    if (current()?.id != on) return@later
                    if (link == null) { status = null; stuck = streamProblem("NETWORK"); return@later }
                    tuned = on; play(link)
                }
                watchStart()
            }
        }
        usePlayerError { code ->
            val c = current() ?: return@usePlayerError
            if (tuned != c.id) return@usePlayerError
            // No network at all (the router restarting, say): nothing is wrong with the channel, so wait for it.
            if (Reconnect.isNetwork(code) && !Reconnect.online(this@PlayerActivity)) {
                status = Reconnect.MESSAGE
                later {
                    if (Reconnect.wait(this@PlayerActivity)) retune(copies.getOrNull(copyIndex) ?: c)
                    else { status = null; stuck = streamProblem(code) }
                }
                return@usePlayerError
            }
            // Best version: a copy that won't play (the TV can't decode it, or it's down) gives way
            // to the next best before any retries.
            if (!req.direct && copyIndex < copies.size - 1) {
                val was = copies[copyIndex]
                copyIndex++
                val next = copies[copyIndex]
                badgeNote = next.takeIf { it.id != c.id }?.name.orEmpty()
                status = "${was.name} isn't playing. Trying ${next.name}…"
                retune(next)
                return@usePlayerError
            }
            // Free TV: another feed of the same channel is tried first.
            val backup = channels.takeIf { req.direct }?.firstOrNull { it.name.equals(c.name, ignoreCase = true) && it.cmd !in triedFeeds }
            if (backup != null) {
                triedFeeds += backup.cmd
                status = "This feed isn't working. Trying another feed for ${backup.name}…"
                play(backup.cmd)
                watchStart()
                return@usePlayerError
            }
            // Three tries, then the viewer decides whether to keep trying.
            if (retries >= MAX_RETRIES) {
                status = null
                stuck = streamProblem(code)
                return@usePlayerError
            }
            retries++
            status = "This stream isn't loading. Trying again ($retries of $MAX_RETRIES)…"
            // Some streams are HLS behind an address without .m3u8; the second try says so explicitly.
            val hls = req.direct && ("UNRECOGNIZED" in code || "PARSING" in code)
            later { delay(2000); if (current()?.id == c.id) retune(copies.getOrNull(copyIndex) ?: c, forceHls = hls) }
        }

        fun zap(delta: Int) {
            if (channels.isEmpty()) return
            index = (index + delta + channels.size) % channels.size
        }
        fun jumpBack() {
            val target = lastChannel ?: return
            var i = channels.indexOfFirst { it.id == target.id }
            if (i < 0) {
                // Not in this category: switch to the full list, which has it.
                val all = AppGraph.channels
                i = all.indexOfFirst { it.id == target.id }
                if (i < 0) return
                channels = all
            }
            index = i
        }

        BackHandler(enabled = (showMenu || showList) && panel == null) { showMenu = false; showList = false }

        Box(
            Modifier.fillMaxSize().background(Color.Black)
                .focusRequester(rootFocus)
                .focusable()
                .onKeyEvent { e ->
                    if (e.type == KeyEventType.KeyUp && okDown && e.key in setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter)) {
                        okDown = false; showMenu = true; return@onKeyEvent true
                    }
                    if (e.type != KeyEventType.KeyDown || showMenu || showList || panel != null || fitAsk || reminderShowing()) return@onKeyEvent false
                    // While "fit to screen" is offered, OK changes the shape (then asks whether to keep it).
                    if (fitOffered && channel != null && e.key in setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter)) {
                        fit = !fit; fitOfferUntil = 0L; fitAsk = true
                        return@onKeyEvent true
                    }
                    when (e.key) {
                        Key.LastChannel -> { jumpBack(); true }
                        Key.DirectionUp, Key.ChannelUp -> { zap(+1); true }
                        Key.DirectionDown, Key.ChannelDown -> { zap(-1); true }
                        Key.DirectionLeft -> { showList = true; true }
                        // The menu opens when OK is let go, so the same press can't also press its first button.
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> { okDown = true; true }
                        Key.Menu, Key.DirectionRight -> { showMenu = true; true }
                        Key.Info -> { showBanner = true; bannerUntil = System.currentTimeMillis() + 5000; true }
                        Key.MediaAudioTrack -> { panel = C.TRACK_TYPE_AUDIO; true }
                        Key.Captions -> { panel = C.TRACK_TYPE_TEXT; true }
                        else -> false
                    }
                }
        ) {
            Video(useController = false, liftSubtitles = showMenu || showBanner, fill = fit)
            ResolutionBadge(Modifier.align(Alignment.TopEnd))
            if (fitOffered && !fitAsk && !showMenu && !showList) FitOffer(fit, Modifier.align(Alignment.TopCenter).padding(top = 48.dp))
            if (fitAsk && channel != null) FitConfirm(
                onKeep = { if (fitAsk) { fitAsk = false; FitScreen.set(this@PlayerActivity, channel.id, fit); runCatching { rootFocus.requestFocus() } } },
                onUndo = { fitAsk = false; fit = !fit; runCatching { rootFocus.requestFocus() } },
                modifier = Modifier.align(Alignment.Center),
            )

            status?.let {
                Text(it, color = Color.White, modifier = Modifier.align(Alignment.Center).background(Color(0xAA000000), androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).padding(18.dp))
            }

            AnimatedVisibility((showBanner || showMenu) && panel == null, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter)) {
                if (channel != null) InfoBar(channel, epg, favs.any { it.id == channel.id }, showMenu, canFavourite = !req.direct,
                    lastChannel = lastChannel?.takeIf { it.id != channel.id },
                    audioChoices = trackOptions(tracks, C.TRACK_TYPE_AUDIO).size,
                    subtitleChoices = trackOptions(tracks, C.TRACK_TYPE_TEXT).size,
                    onFav = { AppGraph.favorites.toggle(channel) },
                    onList = { showMenu = false; showList = true },
                    onLast = { jumpBack() },
                    onTracks = { panel = it },
                    onPrev = { zap(-1) }, onNext = { zap(+1) },
                    onClose = { showMenu = false },
                    onMulti = {
                        // The stream is let go first: many portals allow only so many at once.
                        liveChannel = null
                        player.stop()
                        MultiView.open(this@PlayerActivity, channel, if (req.direct) channels else null)
                        finish()
                    },
                )
            }
            TrackPanelHost(panel, Modifier.align(Alignment.CenterEnd)) { panel = null; showMenu = false }

            LaunchedEffect(refused) { if (refused != null) player.stop() }
            refused?.let { why ->
                ProviderRefused(channel?.name.orEmpty(), why, Modifier.align(Alignment.Center), onExit = { finish() }) {
                    refused = null; retries = 0
                    channel?.let { c ->
                        status = "Asking your provider for ${c.name} again…"
                        copyIndex = 0
                        val f = copies.firstOrNull() ?: c
                        badgeNote = f.takeIf { it.id != c.id }?.name.orEmpty()
                        retune(f)
                    }
                }
            }
            stuck?.let { why ->
                StreamStuck(channel?.name.orEmpty(), why, Modifier.align(Alignment.Center),
                    onRetry = {
                        stuck = null; retries = 0
                        channel?.let { c ->
                            triedFeeds.clear(); triedFeeds += c.cmd; status = "Trying ${c.name} again…"
                            // From the best copy again: what failed may have been a passing hiccup.
                            copyIndex = 0
                            val f = copies.firstOrNull() ?: c
                            badgeNote = f.takeIf { it.id != c.id }?.name.orEmpty()
                            retune(f)
                        }
                    },
                    onExit = { finish() })
            }

            AnimatedVisibility(
                showList,
                enter = slideInHorizontally { -it } + fadeIn(), exit = slideOutHorizontally { -it } + fadeOut(),
                modifier = Modifier.align(Alignment.CenterStart),
            ) {
                ChannelDrawer(channels, index, req.direct, req.all, onClose = { showList = false }) { list, i ->
                    // ▲ ▼ go on within the category picked from.
                    channels = list; index = i; showList = false
                }
            }
            // A guide reminder: "Watch now" changes channel here, in place.
            Reminders(onLiveSwitch = { r ->
                if (req.direct) return@Reminders false
                var i = channels.indexOfFirst { it.id == r.channel.id }
                if (i < 0) {
                    val all = AppGraph.channels
                    i = all.indexOfFirst { it.id == r.channel.id }
                    channels = if (i >= 0) all else listOf(r.channel)
                    if (i < 0) i = 0
                }
                showMenu = false; showList = false; panel = null
                index = i
                true
            }) { if (!showMenu && !showList && panel == null) runCatching { rootFocus.requestFocus() } }
        }
    }


    /** After three failed tries: try again, or leave. ▲ ▼ still change channel. */
    @Composable
    private fun StreamStuck(name: String, why: String, modifier: Modifier, onRetry: () -> Unit, onExit: () -> Unit, film: Boolean = false) {
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) { delay(60); runCatching { first.requestFocus() } }
        Column(
            modifier.width(560.dp).background(Palette.panel, Palette.shape).padding(26.dp).onBackKey(onExit),
        ) {
            Text(if (film) "${name.ifBlank { "This video" }} couldn't play" else "${name.ifBlank { "This channel" }} isn't loading", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            if (film) Text("What went wrong: $why. Try again carries on from the same spot. Back leaves.", fontSize = 15.sp, color = Palette.muted)
            else Text("It didn't start after $MAX_RETRIES tries: $why. Try loading it again, press ▲ ▼ for another channel, or Back to leave.", fontSize = 15.sp, color = Palette.muted)
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = RowGap) {
                NovaButton("Try again", onRetry, Modifier.focusRequester(first), icon = RestartIcon, primary = true)
            }
        }
    }

    @Composable
    internal fun InfoBar(
        c: Channel, epg: List<EpgEntry>, isFav: Boolean, menu: Boolean, canFavourite: Boolean,
        lastChannel: Channel?, audioChoices: Int, subtitleChoices: Int,
        onFav: () -> Unit, onList: () -> Unit, onLast: () -> Unit, onTracks: (Int) -> Unit,
        onPrev: () -> Unit, onNext: () -> Unit, onClose: () -> Unit,
        onMulti: () -> Unit = {},
    ) {
        val first = remember { FocusRequester() }
        LaunchedEffect(menu) { if (menu) runCatching { first.requestFocus() } }
        val now = epg.currentProgramme()
        val next = epg.getOrNull(epg.indexOf(now) + 1)
        Column(
            Modifier.fillMaxWidth()
                // One Back closes the menu; left to Compose, the first only took focus off its button (2.13).
                .then(if (menu) Modifier.onBackKey(onClose) else Modifier)
                // Wide margins: many TVs crop the picture's edges (overscan).
                .padding(start = 80.dp, end = 80.dp, bottom = 36.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Logo(c.logo, c.name, 64.dp)
                Spacer(Modifier.width(18.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PictureText("${c.number}", color = Palette.accent, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(12.dp))
                        PictureText(c.name, Modifier.weight(1f, fill = false), fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        if (isFav) { Spacer(Modifier.width(10.dp)); FavMark(true, 22.dp) }
                    }
                    if (c.note.isNotBlank()) PictureText(c.note, fontSize = 14.sp)
                    if (now != null) {
                        PictureText("Now: ${now.title}", fontSize = 16.sp)
                        ProgressBar(now.progressSafe(), Modifier.width(420.dp).padding(vertical = 6.dp).background(Color(0x99000000), androidx.compose.foundation.shape.RoundedCornerShape(2.dp)))
                    }
                    if (next != null) PictureText("Next: ${next.title}", fontSize = 14.sp)
                }
            }
            if (menu) {
                Spacer(Modifier.height(12.dp))
                // The padding inside the scroll leaves room for the focused button to grow without being clipped.
                val menuRow = rememberScrollState()
                val scope = rememberCoroutineScope()
                Row(Modifier.offset(x = (-12).dp).horizontalScroll(menuRow).padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = RowGap) {
                    // Channel up/down and leaving are the remote's own ▲ ▼ and Back, so they aren't repeated here.
                    NovaButton("Channel list", onList, Modifier.focusRequester(first), icon = Icons.AutoMirrored.Filled.List)
                    if (lastChannel != null) NovaButton("Back to ${lastChannel.name.let { if (it.length > 14) it.take(13).trimEnd() + "…" else it }}", onLast, icon = RestartIcon)
                    // Always offered, so it's easy to find; the count shows when there's a choice of languages.
                    NovaButton(if (audioChoices > 1) "Audio and sync ($audioChoices)" else "Audio and sync", { onTracks(C.TRACK_TYPE_AUDIO) }, icon = AudioIcon)
                    if (subtitleChoices > 0) NovaButton("Subtitles", { onTracks(C.TRACK_TYPE_TEXT) }, icon = SubtitlesIcon)
                    // Up to four channels at once.
                    NovaButton("Multi-view", onMulti, icon = Icons.Filled.GridView)
                    // Just a heart: filled red when it's a favourite, outlined when not.
                    if (canFavourite) NovaButton("", onFav, icon = if (isFav) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, tint = if (isFav) Palette.heart else null,
                        name = if (isFav) "Remove from favourites" else "Add to favourites", nameAt = 1f,
                        // The last button: scrolled all the way, or its right side is cut off.
                        modifier = Modifier.onFocusChanged { if (it.isFocused) scope.launch { delay(60); menuRow.animateScrollTo(menuRow.maxValue) } })
                }
            } else {
                Spacer(Modifier.height(10.dp))
                PictureText("OK: menu   ·   ▲▼: change channel   ·   ◀: channel list   ·   Back: exit", fontSize = 13.sp)
            }
        }
    }

    /**
     * The player's channel list (◀): categories on the left, their channels on the right (2.13). It opens on the
     * channel playing; ◀ reaches the categories, and moving along them shows their channels.
     */
    @kotlin.OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
    @Composable
    private fun ChannelDrawer(channels: List<Channel>, current: Int, direct: Boolean, all: List<Channel>, onClose: () -> Unit, onPick: (List<Channel>, Int) -> Unit) {
        val favs by AppGraph.favorites.channels.collectAsState()
        val favIds = remember(favs) { favs.map { it.id }.toSet() }
        val playing = channels.getOrNull(current)
        // As they were when the list opened, so nothing moves under the remote.
        val groups = remember { withPlaying(if (direct) freeGroups(all) else liveGroups(AppGraph.channels), channels) }
        var group by remember { mutableIntStateOf(groups.indexOfFirst { g -> sameChannels(g.channels, channels) }.coerceAtLeast(0)) }
        val list = groups[group].channels
        fun startAt(l: List<Channel>) = l.indexOfFirst { it.id == playing?.id }.coerceAtLeast(0)
        // The channel ▶ goes to: the one playing, then wherever you were in this category.
        var at by remember { mutableIntStateOf(startAt(list)) }
        val state = remember(group) { androidx.compose.foundation.lazy.LazyListState(firstVisibleItemIndex = (startAt(list) - 3).coerceAtLeast(0)) }
        val spot = remember { com.novabox.tv.ui.GridSpot() }
        val catSpot = remember { com.novabox.tv.ui.GridSpot() }
        val catState = rememberLazyListState(initialFirstVisibleItemIndex = (group - 3).coerceAtLeast(0))
        LaunchedEffect(Unit) { repeat(10) { delay(50); if (runCatching { spot.req.requestFocus() }.isSuccess) return@LaunchedEffect } }
        fun show(i: Int) { if (i != group) { group = i; at = startAt(groups[i].channels) } }
        Row(
            Modifier.fillMaxHeight().background(Palette.panel).padding(start = 40.dp, end = 20.dp, top = 24.dp, bottom = 20.dp).onBackKey(onClose),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(Modifier.width(210.dp)) {
                Text("Categories", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
                LazyColumn(
                    Modifier.focusProperties { enter = { if (catSpot.attached) catSpot.req else FocusRequester.Default } }.focusGroup(),
                    state = catState, verticalArrangement = Arrangement.spacedBy(4.dp), contentPadding = PaddingValues(4.dp),
                ) {
                    itemsIndexed(groups) { i, g ->
                        FocusSurface(
                            onClick = { show(i); runCatching { spot.req.requestFocus() } }, onFocus = { show(i) }, selected = i == group, focusedScale = 1.02f,
                            shape = Palette.buttonShape, container = Color.Transparent,
                            modifier = Modifier.fillMaxWidth().spotItem(catSpot, i == group),
                        ) { f ->
                            Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(g.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 15.sp)
                                Text("${g.channels.size}", fontSize = 12.sp, color = if (f) Palette.onFocusMuted else Palette.muted)
                            }
                        }
                    }
                }
            }
            Column(Modifier.width(400.dp)) {
                Text(groups[group].title, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(12.dp))
                LazyColumn(
                    Modifier.focusProperties { enter = { if (spot.attached) spot.req else FocusRequester.Default } }.focusGroup(),
                    state = state, verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(4.dp),
                ) {
                    itemsIndexed(list, key = { _, c -> c.id }) { i, c ->
                        FocusSurface(
                            onClick = { onPick(list, i) }, onFocus = { at = i }, selected = c.id == playing?.id, focusedScale = 1.02f,
                            modifier = Modifier.fillMaxWidth().spotItem(spot, i == at),
                        ) { f ->
                            Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("${c.number}", Modifier.width(44.dp), fontSize = 13.sp)
                                Logo(c.logo, c.name, 34.dp)
                                Spacer(Modifier.width(12.dp))
                                Text(c.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 15.sp)
                                if (c.id in favIds) FavMark(true, 18.dp, tint = if (f) null else Palette.heart)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun EpgEntry.progressSafe(): Float {
    val now = System.currentTimeMillis()
    return if (end > start && start > 0) ((now - start).toFloat() / (end - start)).coerceIn(0f, 1f) else 0f
}


/** "4K", "1080p", "720p"… judged mainly by width so letterboxed films (1920×800) still read as 1080p. */
internal fun resolutionLabel(width: Int, height: Int): String {
    val w = maxOf(width, height); val h = minOf(width, height)
    return when {
        w >= 3800 || h >= 2100 -> "4K"
        w >= 2500 || h >= 1400 -> "1440p"
        w >= 1900 || h >= 1060 -> "1080p"
        w >= 1260 || h >= 700 -> "720p"
        else -> "${h}p"
    }
}

/**
 * The provider refused the stream link (2.5.1): its reason in plain words. "Try again" waits out
 * the hold-off (counting down on the button) and then asks once. ▲ ▼ still change channel.
 */
@Composable
internal fun ProviderRefused(name: String, why: String, modifier: Modifier, waitSeconds: () -> Int = { AppGraph.client?.linkWaitSeconds() ?: 0 }, film: Boolean = false, onExit: (() -> Unit)? = null, onRetry: () -> Unit) {
    val first = remember { FocusRequester() }
    var wait by remember { mutableIntStateOf(waitSeconds()) }
    var queued by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(60); runCatching { first.requestFocus() } }
    LaunchedEffect(Unit) {
        while (true) {
            wait = waitSeconds()
            if (wait <= 0 && queued) { queued = false; onRetry(); break }
            delay(1000)
        }
    }
    Column(
        modifier.width(600.dp).background(Palette.panel, Palette.shape).padding(26.dp)
            .then(if (onExit != null) Modifier.onBackKey(onExit) else Modifier),
    ) {
        Text("Your provider won't play ${name.ifBlank { "this channel" }}", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White)
        Spacer(Modifier.height(10.dp))
        Text(why, fontSize = 16.sp, color = Color.White)
        Spacer(Modifier.height(10.dp))
        val orElse = if (film) "or Back to leave" else "▲ ▼ for another channel, or Back to leave"
        Text(
            if (wait > 0) "Your internet and the TV are fine. Lodestar is giving the provider a rest before asking again, so it doesn't block the box for longer. Wait, ${if (film) "or press Back to leave" else "press ▲ ▼ for another channel, or Back to leave"}."
            else "Your internet and the TV are fine. Press Try again to ask once more, $orElse.",
            fontSize = 14.sp, color = Palette.muted,
        )
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = RowGap) {
            val label = when {
                queued -> "Trying in ${formatWait(wait)}…"
                wait > 0 -> "Try again (wait ${formatWait(wait)})"
                else -> "Try again"
            }
            NovaButton(label, { if (wait > 0) queued = !queued else onRetry() }, Modifier.focusRequester(first), icon = RestartIcon, primary = true)
        }
    }
}

private fun formatWait(s: Int) = "%d:%02d".format(s / 60, s % 60)

/** Plain words for a Media3 error code name, for the on-screen message. */
/** Automatic tries before the viewer is asked whether to keep trying. */
private const val MAX_RETRIES = 3

internal fun streamProblem(code: String): String = when {
    "BAD_HTTP_STATUS" in code || "FILE_NOT_FOUND" in code -> "the stream is offline"
    "NETWORK" in code || "TIMEOUT" in code -> "it couldn't be reached"
    "PARSING" in code || "DECODER" in code || "DECODING" in code || "UNSUPPORTED" in code -> "its format isn't supported on this TV"
    "DRM" in code -> "it's copy-protected"
    else -> "the stream failed"
}
