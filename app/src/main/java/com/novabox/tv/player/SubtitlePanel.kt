package com.novabox.tv.player

import androidx.annotation.OptIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.SubtitleView
import androidx.tv.material3.Text
import com.novabox.tv.data.AppGraph
import com.novabox.tv.data.FoundSubtitles
import com.novabox.tv.data.OpenSubtitles
import com.novabox.tv.data.SubLanguages
import com.novabox.tv.data.SubLine
import com.novabox.tv.data.SubParser
import com.novabox.tv.data.SubQuery
import com.novabox.tv.data.SubResult
import com.novabox.tv.data.SubtitleProblem
import com.novabox.tv.ui.FocusSurface
import com.novabox.tv.ui.NovaButton
import com.novabox.tv.ui.Palette
import com.novabox.tv.ui.TextInputDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** How much bigger each of [com.novabox.tv.data.SettingsStore.SUBTITLE_SIZES] is than normal. */
private val SIZE_SCALE = listOf(0.75f, 1f, 1.4f, 1.8f)

/** Applies the viewer's subtitle size (2.10). Normal leaves the TV's own caption settings in charge. */
@OptIn(UnstableApi::class)
internal fun SubtitleView.applySize(size: Int) {
    if (size == 1) { setApplyEmbeddedFontSizes(true); setUserDefaultTextSize() }
    else {
        // Sizes written into the subtitles themselves would win otherwise.
        setApplyEmbeddedFontSizes(false)
        setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * SIZE_SCALE[size.coerceIn(0, 3)])
    }
}

/** Subtitles found online, drawn over the video in the same style as the stream's own. */
@OptIn(UnstableApi::class)
@Composable
internal fun FoundSubtitlesOverlay(found: FoundSubtitles.Found, size: Int, lifted: Boolean, position: () -> Long) {
    var lines by remember { mutableStateOf<List<SubLine>>(emptyList()) }
    LaunchedEffect(found) {
        while (true) {
            val now = SubParser.at(found.lines, position() - found.shiftMs)
            if (now != lines) lines = now
            delay(100)
        }
    }
    AndroidView(
        factory = { SubtitleView(it).apply { setUserDefaultStyle() } },
        update = { v ->
            v.applySize(size)
            v.setBottomPaddingFraction(if (lifted) 0.36f else SubtitleView.DEFAULT_BOTTOM_PADDING_FRACTION)
            v.setCues(if (lines.isEmpty()) emptyList() else listOf(Cue.Builder().setText(lines.joinToString("\n") { it.text }).build()))
        },
        modifier = Modifier.fillMaxSize(),
    )
}

/** "In step", "1.5 s later", "0.5 s earlier". */
internal fun shiftLabel(ms: Long): String = when {
    ms == 0L -> "In step"
    ms > 0 -> "${ms / 1000.0} s later"
    else -> "${-ms / 1000.0} s earlier"
}

/**
 * The online search inside the Subtitles panel: matches for this film or episode straight away, with
 * the language and the words searched for changeable above them. OK downloads one and shows it.
 */
@Composable
internal fun FindSubtitles(query: SubQuery, api: OpenSubtitles, onFound: (label: String, text: String) -> Unit) {
    var q by remember { mutableStateOf(query) }
    var language by remember { mutableStateOf(AppGraph.settings.subsSearchLang) }
    var results by remember { mutableStateOf<List<SubResult>?>(null) }
    var problem by remember { mutableStateOf<SubtitleProblem?>(null) }
    var getting by remember { mutableStateOf<Long?>(null) }
    var pickLanguage by remember { mutableStateOf(false) }
    var typing by remember { mutableStateOf<String?>(null) } // "title" or "key"
    var text by remember { mutableStateOf("") }
    var attempt by remember { mutableIntStateOf(0) }
    val top = remember { FocusRequester() }
    val firstResult = remember { FocusRequester() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(q, language, attempt) {
        results = null; problem = null
        try {
            val r = api.search(q, language)
            results = r
            if (r.isNotEmpty() && !pickLanguage) { delay(60); runCatching { firstResult.requestFocus() } }
        } catch (e: SubtitleProblem) { problem = e }
    }
    LaunchedEffect(pickLanguage, problem?.needsKey) { delay(60); runCatching { top.requestFocus() } }

    if (pickLanguage) {
        val at = SubLanguages.ALL.indexOfFirst { it.first == language }.coerceAtLeast(0)
        val state = remember { androidx.compose.foundation.lazy.LazyListState((at - 3).coerceAtLeast(0)) }
        LazyColumn(state = state, verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(4.dp)) {
            itemsIndexed(SubLanguages.ALL) { i, (code, name) ->
                FocusSurface(
                    onClick = { language = code; AppGraph.settings.subsSearchLang = code; pickLanguage = false },
                    selected = code == language, focusedScale = 1.02f,
                    modifier = Modifier.fillMaxWidth().then(if (i == at) Modifier.focusRequester(top) else Modifier),
                ) { _ -> Text(name, Modifier.padding(horizontal = 14.dp, vertical = 11.dp), fontSize = 16.sp) }
            }
        }
        return
    }

    val p = problem
    if (p?.needsKey == true) {
        Text(p.message.orEmpty(), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text(KEY_STEPS, fontSize = 14.sp, color = Palette.muted, modifier = Modifier.padding(top = 8.dp, bottom = 14.dp))
        NovaButton("Enter key", { text = AppGraph.settings.openSubsKey; typing = "key" }, Modifier.focusRequester(top), icon = Icons.Filled.Edit, primary = true)
    } else {
        val what = q.title + when {
            q.isEpisode -> " · S${q.season ?: 1} E${q.episode}"
            q.year != null -> " (${q.year})"
            else -> ""
        }
        NovaButton("Language: ${SubLanguages.name(language)}", { pickLanguage = true }, Modifier.focusRequester(top))
        Spacer(Modifier.height(8.dp))
        FocusSurface(onClick = { text = q.title; typing = "title" }, focusedScale = 1.02f, modifier = Modifier.fillMaxWidth()) { _ ->
            Row(Modifier.padding(horizontal = 14.dp, vertical = 11.dp)) {
                androidx.tv.material3.Icon(Icons.Filled.Search, "Change the search")
                Text(what, Modifier.padding(start = 10.dp), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.height(12.dp))
        val r = results
        when {
            p != null -> {
                Text(p.message.orEmpty(), fontSize = 15.sp, color = Palette.danger)
                Spacer(Modifier.height(12.dp))
                NovaButton("Try again", { attempt++ })
            }
            r == null -> Text("Searching…", fontSize = 15.sp, color = Palette.muted)
            r.isEmpty() -> Text("No ${SubLanguages.name(language)} subtitles found. Try another language, or change the name searched for.", fontSize = 15.sp, color = Palette.muted)
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(4.dp)) {
                itemsIndexed(r, key = { _, s -> s.fileId }) { i, s ->
                    FocusSurface(
                        onClick = {
                            if (getting == null) {
                                getting = s.fileId
                                scope.launch {
                                    try {
                                        val body = api.download(s.fileId)
                                        if (SubParser.parse(body).isEmpty()) throw SubtitleProblem("That file had no readable subtitles in it. Try another one.")
                                        withContext(Dispatchers.Main) { onFound("${SubLanguages.name(s.language.lowercase().ifBlank { language })} · found online", body) } // it touches the player
                                    } catch (e: SubtitleProblem) { problem = e; delay(60); runCatching { top.requestFocus() } }
                                    finally { getting = null }
                                }
                            }
                        },
                        focusedScale = 1.02f, modifier = Modifier.fillMaxWidth().then(if (i == 0) Modifier.focusRequester(firstResult) else Modifier),
                    ) { f ->
                        Column(Modifier.padding(horizontal = 14.dp, vertical = 9.dp)) {
                            Text(if (getting == s.fileId) "Getting it…" else s.release, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(
                                listOfNotNull(s.title.ifBlank { null }, "%,d downloads".format(s.downloads), "hearing impaired".takeIf { s.hearingImpaired }, "machine translated".takeIf { s.auto }).joinToString(" · "),
                                fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (f) Palette.onFocusMuted else Palette.muted,
                            )
                        }
                    }
                }
            }
        }
    }
    typing?.let { what ->
        TextInputDialog(
            if (what == "key") "OpenSubtitles API key" else "Name to search for", text, onValue = { text = it },
            onDismiss = {
                typing = null
                if (what == "key") { AppGraph.settings.openSubsKey = text; attempt++ }
                else if (text.isNotBlank()) q = q.copy(title = text.trim(), year = if (text.trim() == q.title) q.year else null)
            },
            keyboardType = if (what == "key") KeyboardType.Ascii else KeyboardType.Text,
        )
    }
}

internal const val KEY_STEPS = "One-time setup: on your phone or laptop, sign up free at opensubtitles.com, open your profile, choose API consumers and make a new one. " +
    "Then type the key it shows here. The Google TV app on your phone can paste it."
