package com.novabox.tv.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.Text
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class HighlightTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    /** The highlight and the text on it change together, also for what is highlighted as a screen opens. */
    @Test fun textFollowsTheHighlightFromTheStart() {
        var text = Color.Unspecified
        var wanted = Color.Unspecified
        var focus = false
        com.novabox.tv.data.AppGraph.init(androidx.test.core.app.ApplicationProvider.getApplicationContext())
        rule.setContent {
            NovaTheme {
                val first = remember { FocusRequester() }
                wanted = Palette.onFocus
                // Asked for before the button has started listening, as the home screen does.
                LaunchedEffect(Unit) { first.requestFocus() }
                FocusSurface(onClick = {}, modifier = Modifier.focusRequester(first)) { f ->
                    val c = LocalContentColor.current
                    SideEffect { text = c; focus = f }
                    Text("Movies")
                }
            }
        }
        rule.waitForIdle()
        assertEquals(true, focus)
        assertEquals(wanted, text)
    }
}
