package com.novabox.tv.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ApplicationProvider
import com.novabox.tv.data.AppGraph
import com.novabox.tv.data.Channel
import com.novabox.tv.data.EpgEntry
import com.novabox.tv.data.PlayRequest
import com.novabox.tv.data.Profile
import com.novabox.tv.data.Reminder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
class RemindersUiTest {
    @get:Rule val rule = createComposeRule()
    private val news = Channel("1", "Demo News", 1, "cmd", "", "1", false)
    private val sport = Channel("2", "Demo Sport", 2, "cmd", "", "1", false)
    private var played: PlayRequest? = null
    private lateinit var profile: String

    @Before fun setUp() {
        AppGraph.init(ApplicationProvider.getApplicationContext())
        val p = Profile(name = "Test", portalUrl = "http://p.example/c/")
        AppGraph.profiles.upsert(p); AppGraph.profiles.activeId = p.id
        profile = p.id
        AppGraph.reminders.all.value.forEach { AppGraph.reminders.remove(it) }
        DueReminders.queue.value = emptyList()
        AppGraph.channels = listOf(news, sport)
    }

    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    private fun press(key: Key) {
        rule.onNode(isFocused()).performKeyInput { pressKey(key) }
        rule.mainClock.advanceTimeBy(600)
    }

    @Test fun okOnALaterProgrammeSetsAReminder() {
        val now = System.currentTimeMillis()
        val vm = AppViewModel().apply {
            channels = listOf(news, sport)
            epg["1"] = listOf(
                EpgEntry("Morning Bulletin", "", now - 10 * 60_000, now + 20 * 60_000),
                EpgEntry("The Big Debate", "Two sides, one hour.", now + 20 * 60_000, now + 80 * 60_000),
            )
        }
        val entry = FocusRequester()
        rule.mainClock.autoAdvance = false
        rule.setContent { NovaTheme { ScreenBackground { Box(Modifier.fillMaxSize()) { TvGuide(vm, vm.channels, { played = it }, entry = entry) } } } }
        rule.mainClock.advanceTimeBy(1_000)
        rule.runOnIdle { entry.requestFocus() }
        rule.mainClock.advanceTimeBy(600)
        rule.onNode(isFocused()).assertTextContains("Morning Bulletin")
        press(Key.DirectionRight)
        rule.onNode(isFocused()).assertTextContains("The Big Debate")
        press(Key.DirectionCenter)
        // The dialog is its own window; Robolectric doesn't hand it focus, so its button is clicked.
        rule.onNodeWithText("Remind me").assertExists()
        rule.onNodeWithText("Watch Demo News now").assertExists()
        rule.onNodeWithText("Remind me").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        rule.mainClock.advanceTimeBy(600)
        val saved = AppGraph.reminders.all.value.single()
        assertEquals("The Big Debate", saved.title)
        assertEquals("1", saved.channel.id)
        assertEquals(profile, saved.profileId)
        assertEquals(null, played)
        // OK again offers to cancel it.
        rule.onNodeWithText("REMINDER SET", substring = true).assertExists()
        press(Key.DirectionCenter)
        rule.onNodeWithText("Cancel reminder").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        rule.mainClock.advanceTimeBy(600)
        assertTrue(AppGraph.reminders.all.value.isEmpty())
        // OK on the programme on now still plays the channel.
        press(Key.DirectionLeft)
        press(Key.DirectionCenter)
        assertEquals("1", (played as PlayRequest.Live).let { it.channels[it.index].id })
    }

    @Test fun popupAtStartSwitchesToTheChannel() {
        val now = System.currentTimeMillis()
        AppGraph.reminders.add(Reminder(profile, sport, "Cup Final", now - 5_000, now + 3_600_000))
        rule.mainClock.autoAdvance = false
        rule.setContent { NovaTheme { ScreenBackground { ReminderPopup(true, onWatch = { played = reminderRequest(it) }) } } }
        rule.mainClock.advanceTimeBy(1_000)
        rule.onNodeWithText("STARTING NOW").assertExists()
        rule.onNodeWithText("Cup Final").assertExists()
        rule.onNode(isFocused()).assertTextContains("Watch now")
        press(Key.DirectionCenter)
        val r = played as PlayRequest.Live
        assertEquals("2", r.channels[r.index].id)
        assertEquals(2, r.channels.size)
        assertTrue(AppGraph.reminders.all.value.isEmpty())
        assertTrue(DueReminders.queue.value.isEmpty())
    }

    @Test fun popupClosesByItselfAfterAMinute() {
        val now = System.currentTimeMillis()
        AppGraph.reminders.add(Reminder(profile, news, "Late News", now - 5_000, now + 3_600_000))
        rule.mainClock.autoAdvance = false
        rule.setContent { NovaTheme { ScreenBackground { ReminderPopup(true, onWatch = { played = it.let(::reminderRequest) }) } } }
        rule.mainClock.advanceTimeBy(1_000)
        rule.onNodeWithText("Late News").assertExists()
        rule.mainClock.advanceTimeBy(REMINDER_MS + 1_000)
        rule.onNodeWithText("Late News").assertDoesNotExist()
        assertEquals(null, played)
    }
}
