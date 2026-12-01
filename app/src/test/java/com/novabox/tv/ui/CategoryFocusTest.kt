package com.novabox.tv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The Movies/Series category list selects a category as soon as it gets focus. Pressing ◀ from a
 * poster used to land on whichever category was level with that poster, which switched the
 * category and made the whole screen jump. It must go back to the selected one.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
class CategoryFocusTest {
    @get:Rule val rule = createComposeRule()

    private val cats = listOf("English TV Show", "English TV Show | UK", "English TV Show | AU", "English TV Show | NZ", "English Web Series", "Netflix")
    private var selected by mutableStateOf(cats[0])
    private val first = FocusRequester()

    @OptIn(ExperimentalTestApi::class)
    @Test fun leftFromPosterGoesBackToSelectedCategory() {
        rule.setContent {
            NovaTheme {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    Column(Modifier.width(210.dp)) {
                        LazyColumn(Modifier.categoryRestorer(), verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(4.dp)) {
                            items(cats, key = { it }) { c ->
                                FocusSurface(onClick = { selected = c }, onFocus = { selected = c }, selected = c == selected,
                                    modifier = Modifier.fillMaxWidth().then(if (c == cats[0]) Modifier.focusRequester(first) else Modifier)) { _ ->
                                    Text(c, modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp))
                                }
                            }
                        }
                    }
                    Column {
                        // The poster sits beside the third/fourth category, like a scrolled grid.
                        Spacer(Modifier.height(110.dp))
                        FocusSurface(onClick = {}) { _ -> Text("Poster", modifier = Modifier.size(120.dp, 180.dp)) }
                    }
                }
            }
        }
        rule.waitForIdle()
        rule.runOnIdle { first.requestFocus() }
        rule.waitForIdle()
        rule.onNodeWithText(cats[0]).assertIsFocused()
        rule.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionRight) }
        rule.waitForIdle()
        rule.onNodeWithText("Poster").assertIsFocused()
        rule.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionLeft) }
        rule.waitForIdle()
        assertEquals(cats[0], selected)
        rule.onNodeWithText(cats[0]).assertIsFocused()
    }

}
