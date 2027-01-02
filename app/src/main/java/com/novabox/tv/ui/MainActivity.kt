package com.novabox.tv.ui

import kotlinx.coroutines.flow.first

import android.content.Intent
import android.os.Bundle
import androidx.compose.ui.graphics.toArgb
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.novabox.tv.data.AppGraph
import com.novabox.tv.data.PlayRequest
import com.novabox.tv.data.PlaybackHolder
import com.novabox.tv.player.PlayerActivity
import kotlinx.coroutines.delay
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/** The splash goes as soon as there is something to show (2.16), but never as a mere flash. */
private const val SPLASH_MIN_MS = 500L
private const val SPLASH_MAX_MS = 1800L

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()
    private suspend fun splashGone() { androidx.compose.runtime.snapshotFlow { splashIntro }.first { !it } }
    /** The splash always shows for a moment at launch; keys pressed meanwhile would move focus unseen underneath. */
    private var splashIntro by androidx.compose.runtime.mutableStateOf(true)
    /** What to reopen once connected, read at a fresh start. */
    private var resumeAtStart: com.novabox.tv.data.LastWatched.Saved? = null
    /** Corner cards wait while the player (or anything else) covers the app. */
    private var resumed by androidx.compose.runtime.mutableStateOf(false)

    override fun onResume() { super.onResume(); resumed = true; AppGraph.sync.onAppResumed() }
    override fun onPause() { resumed = false; super.onPause() }
    override fun onStop() { super.onStop(); com.novabox.tv.data.HomeRow.refresh(this) }

    /** A Continue watching card picked on the TV's home screen, waiting to be played (2.7). */
    private var homePick by androidx.compose.runtime.mutableStateOf<com.novabox.tv.data.HomeRow.Pick?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        com.novabox.tv.data.HomeRow.pick(intent)?.let { homePick = it }
    }

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean =
        if (splashIntro) true else super.dispatchKeyEvent(event)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Not again when the TV recreates the activity (e.g. a resolution change).
        if (savedInstanceState != null) splashIntro = false
        else {
            homePick = com.novabox.tv.data.HomeRow.pick(intent)
            // A title picked on the home screen wins over what was playing last.
            if (homePick == null) resumeAtStart = com.novabox.tv.data.LastWatched.load(this)
        }
        AppGraph.init(this)
        vm.start()
        // Until the first frame is drawn, the window itself is what shows.
        window.decorView.setBackgroundColor(Schemes.of(AppGraph.settings.scheme.value).bg.toArgb())
        setContent {
            NovaTheme {
                ScreenBackground {
                    AppRoot(vm, onPlay = ::play, onExit = ::finish)
                    NoticeCard(vm, visible = resumed && !splashIntro, onPlay = ::play)
                    // A programme with a reminder has started: offer to switch to it.
                    ReminderPopup(
                        visible = resumed && !splashIntro && vm.route !is Route.Connecting,
                        onWatch = { r -> PreviewPlayer.stop(); play(reminderRequest(r)) },
                        onClosed = { vm.refocus++ },
                    )
                    Toast(vm)
                    // Gone once the saved lists are in. A slower first connection carries on with the same look (Connecting).
                    LaunchedEffect(Unit) {
                        delay(SPLASH_MIN_MS)
                        kotlinx.coroutines.withTimeoutOrNull(SPLASH_MAX_MS - SPLASH_MIN_MS) {
                            androidx.compose.runtime.snapshotFlow { vm.route }.first { it !is Route.Connecting }
                        }
                        splashIntro = false
                    }
                    homePick?.let { p ->
                        LaunchedEffect(p) {
                            resumeAtStart = null
                            splashGone()
                            val e = vm.openPick(p)
                            if (e != null) openContinue(vm, e, ::play)
                            homePick = null
                        }
                    }
                    // Starting again: back to what was playing when the app closed (2.0.2).
                    if (resumeAtStart != null) LaunchedEffect(Unit) {
                        val saved = resumeAtStart ?: return@LaunchedEffect
                        resumeAtStart = null
                        splashGone()
                        val home = kotlinx.coroutines.withTimeoutOrNull(30_000) {
                            androidx.compose.runtime.snapshotFlow { vm.route }.first { it == Route.Home }
                        } ?: return@LaunchedEffect
                        // A portal channel waits (a little) for the channel list, so ▲ ▼ work in the player.
                        if (saved is com.novabox.tv.data.LastWatched.Saved.Live && !saved.direct) {
                            kotlinx.coroutines.withTimeoutOrNull(20_000) { androidx.compose.runtime.snapshotFlow { vm.channels }.first { it.isNotEmpty() } }
                        }
                        val req = vm.resumeRequest(saved, com.novabox.tv.data.AppGraph.profiles.activeId, (saved as? com.novabox.tv.data.LastWatched.Saved.Live)?.let { vm.zapList(it.channel.id) } ?: vm.channels) ?: return@LaunchedEffect
                        if (home == Route.Home && vm.route == Route.Home && homePick == null) {
                            vm.showToast("Picking up where you left off")
                            play(req)
                        }
                    }
                    androidx.compose.animation.AnimatedVisibility(
                        visible = splashIntro, enter = fadeIn(), exit = fadeOut(androidx.compose.animation.core.tween(250)),
                    ) { SplashScreen() }
                }
            }
        }
    }

    private fun play(req: PlayRequest) {
        PlaybackHolder.request = req
        // The small Live preview lets go of its stream first: many providers allow one at a time (2.3.1).
        PreviewPlayer.stop()
        // The channel left playing after Back stops, unless it's the one asked for (taken back to full screen).
        if (!LiveHandoff.keepsPlayingFor(req)) LiveHandoff.stop()
        startActivity(Intent(this, PlayerActivity::class.java))
    }
}

@Composable
private fun AppRoot(vm: AppViewModel, onPlay: (PlayRequest) -> Unit, onExit: () -> Unit) {
    val route = vm.route
    BackHandler(enabled = vm.backStack.size > 1) { vm.pop() }
    // The page left goes at once and the new one fades in (2.16): two pages drawn over each other made slow TVs stutter.
    AnimatedContent(targetState = route, transitionSpec = { EnterTransition.None togetherWith ExitTransition.None }, label = "route") { r ->
        Box(Modifier.fillMaxSize().then(if (r == Route.Connecting) Modifier else Modifier.appear(r))) { when (r) {
            Route.Connecting -> Connecting(vm)
            Route.Home -> HomeScreen(vm, onPlay, onExit)
            is Route.Details -> DetailsScreen(vm, r.item, onPlay)
            is Route.EditProfile -> ProfileEditScreen(vm, r.profile, r.firstRun)
            is Route.Error -> ErrorScreen(vm, r.message)
            Route.NetworkCheck -> NetworkCheckScreen(vm)
            Route.PlaybackLog -> PlaybackLogScreen()
            is Route.EditCategories -> EditCategoriesScreen(vm, r.section)
        } }
    }
}

@Composable
private fun Connecting(vm: AppViewModel) {
    // Same look as the splash, so a slow first connection carries straight on from it.
    val name = vm.activeProfile?.name?.ifBlank { null } ?: vm.activeProfile?.portalUrl ?: "portal"
    SplashScreen(if (vm.liveLoading) "Loading channels…" else "Connecting to $name…")
}

@Composable
private fun ErrorScreen(vm: AppViewModel, message: String) {
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { fr.requestFocus() } }
    Column(Modifier.fillMaxSize().padding(80.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
        Text("Couldn't connect", fontSize = 36.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        val m = message.lowercase()
        val summary = when {
            "unable to resolve host" in m || "unknownhost" in m -> "The portal address couldn't be found. Check the portal URL in your profile, and that the TV is online."
            "timeout" in m || "timed out" in m -> "The portal didn't answer in time. It may be busy or down; try again in a few minutes."
            "failed to connect" in m || "refused" in m -> "The portal refused the connection. Check the address and port in the portal URL."
            "portal says" in m || ("mac" in m && ("not found" in m || "blocked" in m || "denied" in m || "not authorized" in m || "registered" in m)) ->
                "The portal didn't accept this MAC address. Ask your provider to register it, or enter the MAC they already have on file."
            else -> message.lineSequence().first()
        }
        Text(summary, color = Palette.text, fontSize = 20.sp)
        // Providers authorize one MAC address; show it big so it can be read out or compared.
        vm.activeProfile?.let { p ->
            Spacer(Modifier.height(14.dp))
            Text("MAC address sent:  ${p.mac.uppercase()}", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Palette.accent)
            Text("Your provider must have this exact MAC registered. To use the MAC from another app or box, choose Edit profile.",
                color = Palette.muted, fontSize = 14.sp)
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "Details: " + message.lineSequence().drop(if (summary == message.lineSequence().first()) 1 else 0).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { message },
            color = Palette.muted, fontSize = 13.sp, maxLines = 3, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(32.dp))
        Row(horizontalArrangement = RowGap) {
            NovaButton("Try again", { vm.activeProfile?.let(vm::connect) }, Modifier.focusRequester(fr), primary = true)
            NovaButton("Edit profile", { vm.push(Route.EditProfile(vm.activeProfile)) })
            NovaButton("Check network", { vm.push(Route.NetworkCheck) })
            NovaButton("Free TV", { vm.openFreeTvOnly() })
            NovaButton("Other profiles", {
                vm.backStack.clear(); vm.push(Route.Home); vm.tab = HomeTab.SETTINGS
            })
        }
    }
}

@Composable
private fun Toast(vm: AppViewModel) {
    val msg = vm.toast ?: return
    LaunchedEffect(msg) { delay(2500); vm.toast = null }
    Box(Modifier.fillMaxSize().padding(40.dp), contentAlignment = Alignment.BottomCenter) {
        Text(
            msg, color = Palette.text, fontSize = 16.sp,
            modifier = Modifier.clip(Palette.buttonShape).background(Palette.raised).padding(horizontal = 24.dp, vertical = 12.dp),
        )
    }
}
