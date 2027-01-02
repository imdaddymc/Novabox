package com.novabox.tv.ui

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ApplicationProvider
import com.novabox.tv.data.AppGraph
import com.novabox.tv.data.Channel
import com.novabox.tv.data.EpgEntry
import com.novabox.tv.data.EpisodeText
import com.novabox.tv.data.Genre
import com.novabox.tv.data.Profile
import com.novabox.tv.data.Season
import com.novabox.tv.data.SyncFormat
import com.novabox.tv.data.VodItem
import com.novabox.tv.data.VodKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** 2.15: the flat colour schemes, their picker, and the screens' new layout. SHOTS=1 also saves every screen in every scheme. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
class SchemesTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Before fun start() {
        AppGraph.resetForTests(); AppGraph.init(ApplicationProvider.getApplicationContext())
        AppGraph.settings.pickScheme("")
    }

    private val titles = listOf("The Lighthouse at the End of the World", "Iron Valley", "Midnight Run to Halifax", "Glass City", "Red Horizon", "Quiet Waters", "Starfall", "The Long Road Home", "Wildfire", "Northern Lights")
    private val art = File("/tmp/art")
    private fun item(i: Int, kind: VodKind) = VodItem(
        "$i", kind, titles[i], "cmd", if (art.exists()) "file://$art/p$i.png" else "",
        "A keeper on a remote island finds a ship's log that was written a year from now, and has one winter to work out who sent it.",
        "202${i % 6}", "7.$i", "Drama, Mystery", "Ava Clarke", "Lee Park, Sam Reid", "1 h 52 min", emptyList(), "1")

    private fun vm() = AppViewModel().apply {
        val p = Profile(name = "Living room", portalUrl = "http://portal.example/c/")
        AppGraph.profiles.upsert(p); AppGraph.profiles.activeId = p.id
        AppGraph.client = com.novabox.tv.data.StalkerClient(p)
        val names = listOf("CBC Toronto HD", "CTV", "Global", "TSN 1", "Sportsnet ONE", "CP24", "Discovery", "History", "Treehouse", "Much")
        genres = listOf(Genre("1", "Canadian TV"), Genre("2", "Sports"), Genre("3", "News"))
        channels = names.mapIndexed { i, n -> Channel("$i", n, 101 + i, "cmd", "", "${i % 3 + 1}", false) }
        AppGraph.channels = channels
        val now = System.currentTimeMillis()
        val h = now - Math.floorMod(now, 30 * 60_000L)
        val shows = listOf("The National", "Hockey Night", "Murdoch Mysteries", "SportsCentre", "Raptors Live", "Breaking News", "Gold Rush", "Forged in Fire", "PAW Patrol", "Video Hits")
        channels.forEachIndexed { i, c ->
            epg[c.id] = listOf(
                EpgEntry(shows[i], "Tonight's top stories from across the country, with live reports and analysis.", h - 20 * 60_000, h + (35 + i % 4 * 15) * 60_000L),
                EpgEntry(shows[(i + 3) % 10] + " Special", "An evening special.", h + (35 + i % 4 * 15) * 60_000L, h + (90 + i % 3 * 10) * 60_000L),
                EpgEntry(shows[(i + 6) % 10], "", h + (90 + i % 3 * 10) * 60_000L, h + 200 * 60_000L),
            )
        }
        for (k in VodKind.entries) {
            categories[k] = listOf(Genre("*", "All"), Genre("1", "Action"), Genre("2", "Comedy"), Genre("3", "Drama"), Genre("4", "Family"), Genre("5", "Documentary"))
            selectedCategory[k] = "1"
            list(k, "1").let { l -> l.hasMore = false; l.items.addAll(titles.indices.map { item(it, k) }) }
        }
        backStack.add(Route.Home)
        told()
    }

    /** Compose's own watcher for state written outside a frame stays tied to the first test's main thread in a test run. */
    private fun told() = rule.runOnUiThread { androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications() }
    private fun press(k: Key) { told(); rule.onRoot().performKeyInput { pressKey(k) }; told(); rule.mainClock.advanceTimeBy(600) }
    private fun focusOn(text: String) = rule.onAllNodes(isFocused() and (hasText(text, substring = true) or hasAnyDescendant(hasText(text, substring = true))), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    @Test fun textIsReadableInEveryScheme() {
        fun contrast(a: Color, b: Color): Float { val (x, y) = listOf(a.luminance(), b.luminance()).sorted(); return (y + 0.05f) / (x + 0.05f) }
        for (s in (Schemes.all + Schemes.all.map(Schemes::overVideo)).distinct()) {
            for (on in listOf(s.bg, s.panel, s.raised, s.selected, s.block, s.blockNow)) {
                assertTrue("${s.id} text on $on", contrast(s.text, on) >= 7f)
                assertTrue("${s.id} muted on $on: ${contrast(s.muted, on)}", contrast(s.muted, on) >= 4f)
                // The highlight has to stand out from everything it can sit on or beside.
                assertTrue("${s.id} focus on $on: ${contrast(s.focus, on)}", contrast(s.focus, on) >= 2.9f)
            }
            // What's chosen, and a main button, can be told from an ordinary button; a warning from a tick.
            assertTrue("${s.id} selected is not raised", s.selected != s.raised)
            assertEquals("${s.id} good, warn and danger differ", 3, setOf(s.good, s.warn, s.danger).size)
            for (c in listOf(s.good, s.warn, s.danger)) assertTrue("${s.id} $c on a panel", contrast(c, s.panel) >= 4.5f)
            assertTrue("${s.id} focused text", contrast(s.onFocus, s.focus) >= 5f)
            assertTrue("${s.id} focused second line ${contrast(s.onFocusMuted, s.focus)}", contrast(s.onFocusMuted, s.focus) >= 4f)
            assertTrue("${s.id} live badge ${contrast(s.onLive, s.live)}", contrast(s.onLive, s.live) >= 4.4f)
        }
    }

    @Test fun aPickCountsWithoutTheListener() {
        // The release build once lost the preferences listener, so a pick must not depend on it (2.17.1).
        val s = AppGraph.settings
        val f = s.javaClass.getDeclaredField("schemeListener").apply { isAccessible = true }
        ApplicationProvider.getApplicationContext<android.content.Context>().getSharedPreferences("settings", 0)
            .unregisterOnSharedPreferenceChangeListener(f.get(s) as android.content.SharedPreferences.OnSharedPreferenceChangeListener)
        s.pickScheme("charcoal")
        assertEquals("charcoal", s.scheme.value)
    }

    @Test fun pickingColoursWithTheRemote() {
        var seen: Scheme? = null
        val vm = AppViewModel().apply { settingsSection = SettingsSection.COLOURS }
        told()
        rule.setContent { NovaTheme { seen = Palette.scheme; ScreenBackground { SettingsScreen(vm) } } }
        assertEquals("Starts on navy and gold", Schemes.NAVY, seen)
        press(Key.DirectionDown); press(Key.DirectionRight)
        rule.waitUntil(3000) { focusOn("Navy and gold") }
        for (s in Schemes.all.drop(1)) {
            press(Key.DirectionDown); assertTrue("Down reaches ${s.label}", focusOn(s.label))
            press(Key.DirectionCenter); rule.waitForIdle()
            assertEquals("OK changes the app at once", s, seen)
            assertTrue("and the highlight stays put", focusOn(s.label))
            rule.onNode(hasText(s.label)).assertIsDisplayed()
        }
        assertEquals("daylight", AppGraph.settings.scheme.value)
        assertTrue("It follows the sync code to other TVs", com.novabox.tv.data.SettingsStore.SCHEME in SyncFormat.SETTINGS)
        // Another TV's pick arriving with a sync is written straight to the preferences.
        ApplicationProvider.getApplicationContext<android.content.Context>().getSharedPreferences("settings", 0).edit().putString("scheme", "pine").commit()
        rule.waitForIdle()
        assertEquals(Schemes.PINE, seen)
    }

    @Test fun detailsFollowTheHighlightedPosterAndTheMenuFoldsToIcons() {
        val vm = vm().apply { tab = HomeTab.MOVIES }
        rule.setContent { NovaTheme { ScreenBackground { HomeScreen(vm, {}, {}) } } }
        rule.waitForIdle()
        press(Key.DirectionRight); press(Key.DirectionRight)
        rule.waitUntil(3000) { focusOn(titles[0]) }
        fun info(t: String) = rule.onAllNodes(hasText(t) and hasAnyAncestor(hasTestTag("posterInfo"))).fetchSemanticsNodes().isNotEmpty()
        assertTrue(info(titles[0]))
        press(Key.DirectionRight)
        assertTrue("The details move on with the highlight", info(titles[1]) && !info(titles[0]))
        // The icons are still there; ◀ past the first column opens the menu on the tab you're on.
        val logo = rule.onNode(androidx.compose.ui.test.hasContentDescription("Lodestar")).fetchSemanticsNode().boundsInRoot
        assertTrue("The strip stays on screen", logo.width > 60)
        press(Key.DirectionLeft); press(Key.DirectionLeft); press(Key.DirectionLeft)
        assertTrue(focusOn("Movies"))
    }

    @Test fun filmButtonsStayOnScreenWithLargeText() {
        val long = item(0, VodKind.MOVIE).let { it.copy(description = it.description.repeat(4)) }
        val vm = vm()
        rule.setContent { NovaTheme {
            val d = androidx.compose.ui.platform.LocalDensity.current
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density, 1.5f)) {
                ScreenBackground { DetailsScreen(vm, long, {}) }
            }
        } }
        rule.waitUntil(5000) { rule.onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty() }
        rule.mainClock.advanceTimeBy(1500); press(Key.DirectionRight); press(Key.DirectionLeft)
        if (on) shot("large-text-film")
        val button = rule.onAllNodes(isFocused()).fetchSemanticsNodes().first()
        val screen = rule.onRoot().fetchSemanticsNode().boundsInRoot
        assertEquals("The whole button is on screen", button.size.height.toFloat(), button.boundsInRoot.height, 2f)
        assertTrue(button.boundsInRoot.bottom <= screen.bottom)
    }

    // ---- Screenshots, by hand.
    private fun shot(name: String) {
        rule.mainClock.autoAdvance = false
        repeat(12) { rule.mainClock.advanceTimeBy(100); Thread.sleep(30); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle() }
        val v = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(android.graphics.Canvas(bmp)) }
        File(System.getenv("SHOTS_DIR") ?: "build/screens").apply { mkdirs() }.let { d ->
            File(d, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        rule.mainClock.autoAdvance = true
    }
    private val on = System.getenv("SHOTS") == "1"
    private fun each(name: String) {
        for (s in Schemes.all) { AppGraph.settings.pickScheme(s.id); rule.waitForIdle(); shot("${s.id}-$name") }
    }

    @Test fun shotMovies() {
        if (!on) return
        val vm = vm().apply { tab = HomeTab.MOVIES }
        rule.setContent { NovaTheme { ScreenBackground { HomeScreen(vm, {}, {}) } } }
        rule.waitForIdle(); each("menu")
        press(Key.DirectionRight); each("categories"); press(Key.DirectionRight); rule.waitUntil(3000) { focusOn(titles[0]) }; press(Key.DirectionRight)
        each("movies")
    }

    @Test fun shotGuide() {
        if (!on) return
        val vm = vm().apply { tab = HomeTab.LIVE }
        rule.setContent { NovaTheme { ScreenBackground { HomeScreen(vm, {}, {}) } } }
        rule.waitForIdle(); each("live-tab")
        vm.guideOpen = true
        rule.waitForIdle(); rule.mainClock.advanceTimeBy(1000); press(Key.DirectionDown)
        each("guide"); press(Key.DirectionLeft); each("guide-side")
    }

    private fun details(kind: VodKind): AppViewModel {
        val vm = vm()
        if (kind == VodKind.SERIES) {
            val text = (1..8).associateWith { EpisodeText("The ${listOf("Arrival", "Storm", "Signal", "Crossing", "Letter", "Wreck", "Visitor", "Thaw")[it - 1]}", "The island is cut off by ice and the radio answers in a voice the keeper knows.", if (art.exists()) "file://$art/e$it.png" else "") }
            vm.seasons = (1..3).map { s -> Season("s$s", "Season $s", "cmd", (1..8).toList(), episodeText = text) }
        }
        rule.setContent { NovaTheme { ScreenBackground { DetailsScreen(vm, item(0, kind), {}) } } }
        rule.waitForIdle()
        return vm
    }
    @Test fun shotSeries() { if (!on) return; details(VodKind.SERIES); each("series"); press(Key.DirectionDown); press(Key.DirectionDown); press(Key.DirectionRight); each("episodes") }
    @Test fun shotFilm() { if (!on) return; details(VodKind.MOVIE); each("film") }
    @Test fun shotSettings() {
        if (!on) return
        val vm = vm().apply { tab = HomeTab.SETTINGS; settingsSection = SettingsSection.COLOURS }
        told()
        rule.setContent { NovaTheme { ScreenBackground { HomeScreen(vm, {}, {}) } } }
        rule.waitForIdle(); press(Key.DirectionRight); press(Key.DirectionRight); press(Key.DirectionDown); each("settings")
    }
    @Test fun shotSplash() { if (!on) return; rule.mainClock.autoAdvance = false; rule.setContent { NovaTheme { SplashScreen() } }
        for (s in Schemes.all) { AppGraph.settings.pickScheme(s.id); rule.mainClock.advanceTimeBy(900); shot("${s.id}-splash"); rule.mainClock.autoAdvance = false } }
    @Test fun shotPlayer() {
        if (!on) return
        // A bright scene above a dark one: the controls have no panel behind them.
        var scene by androidx.compose.runtime.mutableStateOf(Color(0xFFE9EEF2))
        var live by androidx.compose.runtime.mutableIntStateOf(0)
        val activity = org.robolectric.Robolectric.buildActivity(com.novabox.tv.player.PlayerActivity::class.java).get()
        val now = System.currentTimeMillis()
        rule.setContent { NovaTheme(overVideo = true) {
            androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(scene), contentAlignment = androidx.compose.ui.Alignment.BottomCenter) {
                if (live == 0) com.novabox.tv.player.VodControls(
                    com.novabox.tv.data.PlayRequest.Vod(titles[0], "cmd", 2, "Season 1 · Episode 2"), true, 1_200_000, 3_000_000, 0, 0,
                    {}, {}, {}, {}, {}, {}, {}, onNextEpisode = {})
                else activity.InfoBar(Channel("1", "CBC Toronto HD", 101, "cmd", "", "1", false),
                    listOf(EpgEntry("The National", "", now - 1_200_000, now + 1_200_000), EpgEntry("Hockey Night", "", now + 1_200_000, now + 5_000_000)),
                    true, live == 2, true, null, 2, 1, {}, {}, {}, {}, {}, {}, {})
            }
        } }
        rule.waitForIdle(); told(); shot("play-bar-bright"); press(Key.DirectionDown); each("player")
        scene = Color(0xFF10151A); told(); shot("play-bar-dark")
        live = 1; scene = Color(0xFFE9EEF2); told(); shot("live-bright"); live = 2; told(); shot("live-menu-bright")
    }
}
