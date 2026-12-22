package com.novabox.tv.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ApplicationProvider
import com.novabox.tv.data.AppGraph
import com.novabox.tv.data.Channel
import com.novabox.tv.data.EpgEntry
import com.novabox.tv.data.Genre
import com.novabox.tv.data.Profile
import com.novabox.tv.data.Reminder
import com.novabox.tv.data.VodItem
import com.novabox.tv.data.VodKind
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

// Mock-up screenshots of the 1.10.0 look; asserts nothing. Run by hand with SHOTS=1.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
class LookShotsTest {
    @get:Rule val rule = androidx.compose.ui.test.junit4.createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private val on = System.getenv("SHOTS") == "1"

    private fun vm(): AppViewModel {
        AppGraph.init(ApplicationProvider.getApplicationContext())
        val p = Profile(name = "Living room", portalUrl = "http://portal.example/c/")
        AppGraph.profiles.profiles.value.forEach { AppGraph.profiles.delete(it.id) }
        AppGraph.profiles.upsert(p); AppGraph.profiles.activeId = p.id
        AppGraph.favorites.switchProfile(p.id); AppGraph.recent.switchProfile(p.id)
        AppGraph.client = com.novabox.tv.data.StalkerClient(p)
        return AppViewModel().apply {
            val names = listOf("CBC Toronto HD", "CTV", "Global", "TSN 1", "Sportsnet ONE", "CP24", "Discovery", "History", "Treehouse", "Much")
            genres = listOf(Genre("1", "Canadian TV"), Genre("2", "Sports"), Genre("3", "News"))
            channels = names.mapIndexed { i, n -> Channel("$i", n, 101 + i, "cmd", "", "${i % 3 + 1}", false) }
            AppGraph.channels = channels
            val now = System.currentTimeMillis()
            val h = now - Math.floorMod(now, 30 * 60_000L)
            val shows = listOf("The National", "Hockey Night", "Murdoch Mysteries", "SportsCentre", "Raptors Live", "Breaking News", "Gold Rush", "Forged in Fire", "PAW Patrol", "Video Hits")
            channels.forEachIndexed { i, c ->
                epg[c.id] = listOf(
                    EpgEntry(shows[i], "Tonight's top stories from across the country, with live reports and analysis.", h - 20 * 60_000, h + (20 + i * 5) * 60_000L),
                    EpgEntry(shows[(i + 3) % 10] + " Special", "An evening special.", h + (20 + i * 5) * 60_000L, h + (80 + i * 5) * 60_000L),
                    EpgEntry(shows[(i + 6) % 10], "", h + (80 + i * 5) * 60_000L, h + 200 * 60_000L),
                )
            }
            backStack.add(Route.Home)
        }
    }

    private fun save(name: String) {
        if (!on) return
        rule.mainClock.autoAdvance = false
        repeat(20) { rule.mainClock.advanceTimeBy(100) }
        // captureToImage waits for a redraw that never comes under Robolectric: draw the window ourselves.
        val v = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(android.graphics.Canvas(bmp)) }
        File(System.getenv("SHOTS_DIR") ?: "build/screens").apply { mkdirs() }.let { d ->
            File(d, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }


    private fun movies(vm: AppViewModel, kind: VodKind) {
        vm.categories[kind] = listOf(Genre("*", "All"), Genre("1", "Action"), Genre("2", "Comedy"), Genre("3", "Drama"), Genre("4", "Family"), Genre("5", "Documentary"))
        vm.selectedCategory[kind] = "1"
        val l = vm.list(kind, "1"); l.hasMore = false
        val titles = listOf("Northern Lights", "The Last Harbour", "Iron Valley", "Midnight Run", "Glass City", "Red Horizon", "Quiet Waters", "Starfall", "The Long Road", "Wildfire")
        l.items.addAll(titles.mapIndexed { i, t -> VodItem("$i", kind, t, "", "", "A story told under northern skies.", "202${i % 6}", "7.${i}", "", "", "", "", emptyList(), "1") })
    }

    private fun home(vm: AppViewModel, name: String) {
        rule.setContent { NovaTheme { ScreenBackground { HomeScreen(vm, {}, {}) } } }
        save(name)
    }

    @Test fun a_live() { if (!on) return; val vm = vm(); AppGraph.favorites.toggle(vm.channels[3]); home(vm, "01-live") }

    @Test fun b_guideCategory() { if (!on) return; val vm = vm(); vm.selectedGenre = AppViewModel.GUIDE; home(vm, "02-live-guide-category") }

    @Test fun c_guide() {
        if (!on) return
        val vm = vm()
        val e = vm.epg["1"]!![1]
        AppGraph.reminders.add(Reminder(AppGraph.profiles.activeId!!, vm.channels[1], e.title, e.start, e.end))
        vm.guideOpen = true; vm.guideGenre = null
        home(vm, "03-tv-guide")
    }

    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    @Test fun d_guideFocusLater() {
        if (!on) return
        val vm = vm()
        vm.guideOpen = true
        rule.setContent { NovaTheme { ScreenBackground { HomeScreen(vm, {}, {}) } } }
        rule.mainClock.autoAdvance = false
        repeat(30) { rule.mainClock.advanceTimeBy(100) }
        // ▶ to the next programme, ▼ two rows.
        val root = rule.onRoot()
        root.performKeyInput { pressKey(androidx.compose.ui.input.key.Key.DirectionRight) }
        repeat(5) { rule.mainClock.advanceTimeBy(100) }
        root.performKeyInput { pressKey(androidx.compose.ui.input.key.Key.DirectionDown) }
        repeat(5) { rule.mainClock.advanceTimeBy(100) }
        root.performKeyInput { pressKey(androidx.compose.ui.input.key.Key.DirectionDown) }
        save("04-tv-guide-moving")
    }

    @Test fun d2_guideSearch() {
        if (!on) return
        val vm = vm()
        vm.guideOpen = true; vm.guideQuery = "sport"
        home(vm, "13-tv-guide-search")
    }

    @Test fun d3_fitToScreen() {
        if (!on) return
        rule.setContent { NovaTheme {
            Box(androidx.compose.ui.Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black)) {
                // A 4:3 picture in the middle of a 16:9 screen.
                Box(androidx.compose.ui.Modifier.align(androidx.compose.ui.Alignment.Center).fillMaxHeight().aspectRatio(4f / 3f)
                    .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(androidx.compose.ui.graphics.Color(0xFF3A6EA5), androidx.compose.ui.graphics.Color(0xFF1B2A44)))))
                com.novabox.tv.player.FitOffer(false, androidx.compose.ui.Modifier.align(androidx.compose.ui.Alignment.TopCenter).padding(top = 48.dp))
            }
        } }
        save("16-fit-offer")
    }

    @Test fun d4_fitConfirm() {
        if (!on) return
        rule.setContent { NovaTheme {
            Box(androidx.compose.ui.Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(androidx.compose.ui.graphics.Color(0xFF3A6EA5), androidx.compose.ui.graphics.Color(0xFF1B2A44))))) {
                com.novabox.tv.player.FitConfirm({}, {}, androidx.compose.ui.Modifier.align(androidx.compose.ui.Alignment.Center))
            }
        } }
        save("17-fit-keep-or-undo")
    }

    @Test fun e_movies() { if (!on) return; val vm = vm(); vm.tab = HomeTab.MOVIES; movies(vm, VodKind.MOVIE); home(vm, "05-movies") }

    @Test fun f_series() { if (!on) return; val vm = vm(); vm.tab = HomeTab.SERIES; movies(vm, VodKind.SERIES); home(vm, "06-series") }

    @Test fun g_details() {
        if (!on) return
        val vm = vm()
        val item = VodItem("9", VodKind.MOVIE, "Northern Lights", "", "", "A pilot stranded in the far north follows the aurora home, and finds more than she was looking for.", "2024", "7.8", "Drama, Adventure", "Ava Clarke, Sam Reid", "Lee Park", "118", emptyList(), "1")
        rule.setContent { NovaTheme { ScreenBackground { DetailsScreen(vm, item, {}) } } }
        save("07-film-details")
    }

    @Test fun h_favourites() {
        if (!on) return
        val vm = vm(); vm.tab = HomeTab.FAVORITES
        vm.channels.take(4).forEach { AppGraph.favorites.toggle(it) }
        home(vm, "08-favourites")
    }

    @Test fun i_freeTv() { if (!on) return; val vm = vm(); vm.tab = HomeTab.FREE_TV; home(vm, "09-free-tv") }

    @Test fun j_search() { if (!on) return; val vm = vm(); vm.tab = HomeTab.SEARCH; home(vm, "10-search") }

    @Test fun k_settings() { if (!on) return; val vm = vm(); vm.tab = HomeTab.SETTINGS; home(vm, "11-settings") }

    @Test fun l_reminderPopup() {
        if (!on) return
        val vm = vm()
        val now = System.currentTimeMillis()
        DueReminders.queue.value = listOf(Reminder(AppGraph.profiles.activeId!!, vm.channels[3], "SportsCentre Special", now - 10_000, now + 3_600_000))
        rule.setContent { NovaTheme { ScreenBackground { Box { HomeScreen(vm, {}, {}); ReminderPopup(true, {}) } } } }
        save("12-reminder-popup")
    }

    @Test fun m_planEnding() {
        if (!on) return
        val vm = vm(); vm.tab = HomeTab.MOVIES; movies(vm, VodKind.MOVIE)
        com.novabox.tv.data.Notices.clear()
        com.novabox.tv.data.Notices.post(com.novabox.tv.data.Notice.PlanEnding("shot", System.currentTimeMillis() + 7 * 86_400_000L))
        rule.setContent { NovaTheme { ScreenBackground { Box { HomeScreen(vm, {}, {}); NoticeCard(vm, true) {} } } } }
        save("21-plan-ending")
    }

    @Test fun n_accountEnd() {
        if (!on) return
        val vm = vm(); vm.tab = HomeTab.SETTINGS
        vm.account = com.novabox.tv.data.AccountInfo(listOf("MAC" to "00:1A:79:00:00:00"), System.currentTimeMillis() + 14 * 86_400_000L)
        home(vm, "22-settings-plan-ends")
    }
}
