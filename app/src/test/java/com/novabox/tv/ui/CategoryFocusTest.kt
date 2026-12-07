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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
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
 * Movies/Series/Live/Free TV select a category as soon as it gets focus. Leaving the posters
 * (◀ or Back) used to land on whichever category sat level with the poster, which switched the
 * category and made the screen jump. It must always land on the category you were in, and OK on a
 * category must take you into it.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
class CategoryFocusTest {
    @get:Rule val rule = createComposeRule()

    private val cats = listOf("English TV Show", "English TV Show | UK", "English TV Show | AU", "English TV Show | NZ", "English Web Series", "Netflix") +
        (1..30).map { "Category $it" }
    private var selected by mutableStateOf(cats[0])
    private var loaded by mutableStateOf(true)
    private val start = FocusRequester()
    private lateinit var cfRef: CategoryFocus

    @Composable
    private fun Screen(startAt: String) {
        NovaTheme {
            val entry = rememberContentEntry { selected }
            val cf = rememberCategoryFocus().also { cfRef = it }
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Column(Modifier.width(210.dp)) {
                    LazyColumn(Modifier.categoryList(cf), state = cf.list, verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(4.dp)) {
                        itemsIndexed(cats, key = { _, c -> c }) { i, c ->
                            FocusSurface(
                                onClick = { selected = c; entry.enter(c) }, onFocus = { selected = c }, selected = c == selected,
                                modifier = Modifier.fillMaxWidth().categoryItem(cf, i, c == selected).then(if (c == startAt) Modifier.focusRequester(start) else Modifier),
                            ) { _ -> Text(c, modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp)) }
                        }
                    }
                }
                Column(Modifier.contentEntry(entry).backToCategory(cf)) {
                    // The posters sit level with other categories, like a scrolled grid.
                    Spacer(Modifier.height(110.dp))
                    if (loaded) {
                        FocusSurface(onClick = {}) { _ -> Text("Poster 1", modifier = Modifier.size(120.dp, 180.dp)) }
                        FocusSurface(onClick = {}) { _ -> Text("Poster 2", modifier = Modifier.size(120.dp, 180.dp)) }
                    } else Text("Loading…")
                }
            }
        }
    }

    private fun focusStart(c: String) {
        rule.waitForIdle()
        rule.runOnIdle { start.requestFocus() }
        rule.waitForIdle()
        rule.onNodeWithText(c).assertIsFocused()
    }

    @OptIn(ExperimentalTestApi::class)
    private fun press(key: Key) {
        rule.onNode(isFocused()).performKeyInput { pressKey(key) }
        rule.waitForIdle()
    }

    @Test fun leftFromPosterGoesBackToSelectedCategory() {
        rule.setContent { Screen(cats[0]) }
        focusStart(cats[0])
        press(Key.DirectionRight)
        rule.onNodeWithText("Poster 1").assertIsFocused()
        press(Key.DirectionDown)
        rule.onNodeWithText("Poster 2").assertIsFocused()
        press(Key.DirectionLeft)
        assertEquals(cats[0], selected)
        rule.onNodeWithText(cats[0]).assertIsFocused()
        // …so ▼ carries on down the list from there.
        press(Key.DirectionDown)
        rule.onNodeWithText(cats[1]).assertIsFocused()
    }

    @Test fun backFromPosterGoesBackToSelectedCategory() {
        rule.setContent { Screen(cats[0]) }
        focusStart(cats[0])
        press(Key.DirectionRight)
        press(Key.DirectionDown)
        rule.onNodeWithText("Poster 2").assertIsFocused()
        press(Key.Back)
        rule.onNodeWithText(cats[0]).assertIsFocused()
        assertEquals(cats[0], selected)
    }

    /** ◀ from the posters when the selected category has scrolled off the list (2.0.3: landed on the first one showing). */
    @Test fun leftReachesCategoryScrolledAway() {
        rule.setContent { Screen(cats[0]) }
        focusStart(cats[0])
        repeat(20) { press(Key.DirectionDown) }
        val far = selected
        press(Key.DirectionCenter)
        rule.onNodeWithText("Poster 1").assertIsFocused()
        rule.runOnIdle { kotlinx.coroutines.runBlocking { cfRef.list.scrollToItem(0) } }
        rule.waitForIdle()
        press(Key.DirectionLeft)
        rule.waitUntil(2000) { runCatching { rule.onNodeWithText(far).assertIsFocused() }.isSuccess }
        assertEquals(far, selected)
    }

    /** A category far down the list, scrolled off screen while you were in its posters. */
    @Test fun backReachesCategoryScrolledAway() {
        rule.setContent { Screen(cats[0]) }
        focusStart(cats[0])
        repeat(20) { press(Key.DirectionDown) }
        val far = selected
        assertEquals(cats[20], far)
        press(Key.DirectionCenter)
        rule.onNodeWithText("Poster 1").assertIsFocused()
        press(Key.Back)
        rule.onNodeWithText(far).assertIsFocused()
        assertEquals(far, selected)
    }

    /** OK on a category opens it: focus goes into its posters, even when they appear a moment later. */
    @Test fun okOnCategoryGoesIntoIt() {
        loaded = false
        selected = cats[2]
        rule.setContent { Screen(cats[2]) }
        focusStart(cats[2])
        press(Key.DirectionCenter)
        rule.mainClock.advanceTimeBy(200)
        rule.runOnIdle { loaded = true }
        rule.mainClock.advanceTimeBy(200)
        rule.waitForIdle()
        rule.onNodeWithText("Poster 1").assertIsFocused()
        assertEquals(cats[2], selected)
        press(Key.DirectionLeft)
        rule.onNodeWithText(cats[2]).assertIsFocused()
        assertEquals(cats[2], selected)
    }
}
