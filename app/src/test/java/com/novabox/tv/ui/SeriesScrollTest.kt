package com.novabox.tv.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ApplicationProvider
import com.novabox.tv.data.AppGraph
import com.novabox.tv.data.Genre
import com.novabox.tv.data.Profile
import com.novabox.tv.data.VodItem
import com.novabox.tv.data.VodKind
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 2.1: deep in a long category list and far down its shows, Back, ◀, ▶ and a trip to a show's page
 * always come back to the same category and the same show; the category never switches by itself.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
@OptIn(ExperimentalTestApi::class)
class SeriesScrollTest {
    @get:Rule val rule = androidx.compose.ui.test.junit4.createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private val kind = VodKind.SERIES

    private fun vm(): AppViewModel {
        AppGraph.init(ApplicationProvider.getApplicationContext())
        val p = Profile(name = "Living room", portalUrl = "http://portal.example/c/")
        AppGraph.profiles.profiles.value.forEach { AppGraph.profiles.delete(it.id) }
        AppGraph.profiles.upsert(p); AppGraph.profiles.activeId = p.id
        AppGraph.watchlist.items.value.forEach { AppGraph.watchlist.remove(it) }
        AppGraph.client = com.novabox.tv.data.StalkerClient(p)
        return AppViewModel().apply {
            backStack.add(Route.Home)
            tab = HomeTab.SERIES
            categories[kind] = (1..40).map { Genre("$it", "Shows $it") }
            selectedCategory[kind] = "1"
            (1..40).forEach { c ->
                val l = list(kind, "$c"); l.hasMore = false
                l.items.addAll((1..40).map { VodItem("$c-$it", kind, "C$c Show $it", "", "", "", "2020", "7", "", "", "", "", emptyList(), "$c") })
            }
        }
    }

    /**
     * What the app's own Compose does for real: every change to state is announced from the main thread. In a long
     * test run that stops after the first classes, and a change made by a screen that is opening leaves it "busy".
     */
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private val announcer = androidx.compose.runtime.snapshots.Snapshot.registerGlobalWriteObserver {
        if (!main.hasMessages(1)) main.sendMessage(android.os.Message.obtain(main) { androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications() }.apply { what = 1 })
    }
    @org.junit.After fun stopAnnouncing() = announcer.dispose()

    /** Nothing else tells Compose about a change made outside a frame in a long test run. */
    private fun told() = rule.runOnUiThread { androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications() }
    private fun press(k: Key) { told(); rule.onNode(isFocused()).performKeyInput { pressKey(k) }; rule.waitForIdle() }
    private fun focused(text: String) {
        val ok = runCatching { rule.waitUntil(3000) { runCatching { rule.onNode(isFocused() and androidx.compose.ui.test.hasText(text)).assertIsFocused() }.isSuccess } }.isSuccess
        if (!ok) {
            val n = runCatching { rule.onNode(isFocused()).fetchSemanticsNode().let { it.config.toString() } }.getOrElse { "none" }
            throw AssertionError("wanted $text focused; focused: $n")
        }
    }

    @Test fun staysOnCategoryAndShow() {
        val vm = vm()
        rule.setContent { NovaTheme { ScreenBackground { if (vm.route == Route.Home) HomeScreen(vm, {}, {}) else androidx.tv.material3.Text("Details page") } } }
        rule.waitForIdle()
        press(Key.DirectionRight)                    // tab menu → categories
        repeat(24) { press(Key.DirectionDown) }      // from "Shows 1" down to "Shows 25"
        focused("Shows 25")
        assertEquals("25", vm.selectedCategory[kind])
        press(Key.DirectionRight)                    // into its shows
        repeat(5) { press(Key.DirectionDown) }       // five rows down
        press(Key.DirectionRight)
        focused("C25 Show 27")

        // Back → the same category; ▶ → the same show.
        press(Key.Back); focused("Shows 25"); assertEquals("25", vm.selectedCategory[kind])
        press(Key.DirectionRight); focused("C25 Show 27")

        // ◀ from a show in the first column, many rows down.
        press(Key.DirectionLeft); focused("C25 Show 26")
        press(Key.DirectionLeft); focused("Shows 25"); assertEquals("25", vm.selectedCategory[kind])
        press(Key.DirectionRight); focused("C25 Show 26")

        // A show's page and back: the same show, then Back → the same category.
        press(Key.DirectionCenter)
        rule.waitUntil(3000) { vm.route is Route.Details }
        rule.runOnUiThread { vm.pop() }; told()
        rule.waitForIdle()
        focused("C25 Show 26")
        press(Key.Back); focused("Shows 25"); assertEquals("25", vm.selectedCategory[kind])
        press(Key.DirectionRight); focused("C25 Show 26")
    }
}
