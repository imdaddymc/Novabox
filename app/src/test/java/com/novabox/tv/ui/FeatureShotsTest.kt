package com.novabox.tv.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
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

// Mock-up screenshots of 1.8.0's features; asserts nothing. Run by hand with -Dshots=1.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
class FeatureShotsTest {
    @get:Rule val rule = androidx.compose.ui.test.junit4.createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private val on = System.getenv("SHOTS") == "1"

    private fun vm(): AppViewModel {
        AppGraph.init(ApplicationProvider.getApplicationContext())
        val p = Profile(name = "Living room", portalUrl = "http://portal.example/c/")
        AppGraph.profiles.upsert(p); AppGraph.profiles.activeId = p.id
        AppGraph.favorites.switchProfile(p.id); AppGraph.recent.switchProfile(p.id)
        AppGraph.client = com.novabox.tv.data.StalkerClient(p)
        return AppViewModel().apply {
            val names = listOf("CBC Toronto HD", "CTV", "Global", "TSN 1", "Sportsnet ONE", "CP24", "Discovery", "History", "Treehouse", "Much")
            genres = listOf(Genre("1", "Canada"), Genre("2", "Sports"), Genre("3", "News"))
            channels = names.mapIndexed { i, n -> Channel("$i", n, 101 + i, "cmd", "", "${i % 3 + 1}", false) }
            AppGraph.channels = channels
            val now = System.currentTimeMillis()
            val h = now - Math.floorMod(now, 30 * 60_000L)
            val shows = listOf("The National", "Hockey Night", "Murdoch Mysteries", "SportsCentre", "Raptors Live", "Breaking News", "Gold Rush", "Forged in Fire", "PAW Patrol", "Video Hits")
            channels.forEachIndexed { i, c ->
                epg[c.id] = listOf(
                    EpgEntry(shows[i], "", h - 20 * 60_000, h + (20 + i * 5) * 60_000L),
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

    @Test fun guideWithReminder() {
        if (!on) return
        val vm = vm()
        vm.selectedGenre = AppViewModel.GUIDE
        val now = System.currentTimeMillis()
        val e = vm.epg["1"]!![1]
        AppGraph.reminders.add(Reminder(AppGraph.profiles.activeId!!, vm.channels[1], e.title, e.start, e.end))
        rule.setContent { NovaTheme { ScreenBackground { HomeScreen(vm, {}, {}) } } }
        save("50-guide-reminder-bell")
    }

    @Test fun reminderPopup() {
        if (!on) return
        val vm = vm()
        val now = System.currentTimeMillis()
        DueReminders.queue.value = listOf(Reminder(AppGraph.profiles.activeId!!, vm.channels[3], "SportsCentre Special", now - 10_000, now + 3_600_000))
        rule.setContent { NovaTheme { ScreenBackground { Box { HomeScreen(vm, {}, {}); ReminderPopup(true, {}) } } } }
        save("51-reminder-popup")
    }

    @Test fun recentlyAdded() {
        if (!on) return
        val vm = vm()
        vm.tab = HomeTab.MOVIES
        vm.categories[VodKind.MOVIE] = listOf(Genre("*", "All"), Genre("1", "Action"), Genre("2", "Comedy"), Genre("3", "Drama"))
        vm.selectedCategory[VodKind.MOVIE] = AppViewModel.ADDED
        val l = vm.list(VodKind.MOVIE, AppViewModel.ADDED)
        l.hasMore = false
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
        l.items.addAll((1..10).map { VodItem("$it", VodKind.MOVIE, "New film $it", "", "", "", "2026", "7.1", "", "", "", "", emptyList(), "*", added = fmt.format(java.util.Date(System.currentTimeMillis() - it * 20 * 3_600_000L))) })
        rule.setContent { NovaTheme { ScreenBackground { HomeScreen(vm, {}, {}) } } }
        save("53-recently-added")
    }
}
