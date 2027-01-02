package com.novabox.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.novabox.tv.data.AppGraph
import com.novabox.tv.data.Profile
import com.novabox.tv.data.StalkerClient
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch

/** The parts of Settings, in the order they are listed. App updates stays first (2.9.1). */
enum class SettingsSection(val label: String) {
    UPDATES("App updates"), PROFILES("Portal profiles"), SYNC("Sync and backup"), ACCOUNT("Account"),
    CATEGORIES("Categories"), START("Starting up"), COLOURS("Colours"), PICTURE("Picture and playback"), SUBTITLES("Subtitles"),
    NETWORK("Network"), DEVELOPER("Developer tools"),
}

@Composable
fun SettingsScreen(vm: AppViewModel) {
    val profiles by AppGraph.profiles.profiles.collectAsState()
    var confirmDelete by remember { mutableStateOf<Profile?>(null) }
    var vpnNote by remember { mutableStateOf<String?>(null) }
    var pickVpn by remember { mutableStateOf(false) }
    vpnNote?.let { InfoDialog(it) { vpnNote = null } }
    if (pickVpn) VpnPickerDialog(vm) { pickVpn = false }
    val addFocus = remember { FocusRequester() }
    LaunchedEffect(vm.activeProfile?.id) { if (vm.account == null) vm.loadAccount() }

    val entry = rememberContentEntry { vm.settingsSection }
    val cf = remember { CategoryFocus() }
    val sections = SettingsSection.entries
    cf.selectedIndex = sections.indexOf(vm.settingsSection)
    // Sections on the left, the one you're on at the right, like the categories elsewhere (2.13).
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
        LazyColumn(
            // ▶ goes to the section's first button, like OK, not to whichever one sits level with its name.
            Modifier.width(230.dp).fillMaxHeight().onPreviewKeyEvent { e ->
                if (e.key != Key.DirectionRight) return@onPreviewKeyEvent false
                if (e.type == KeyEventType.KeyDown) entry.enter(vm.settingsSection)
                true
            }.categoryList(cf), state = cf.list,
            verticalArrangement = Arrangement.spacedBy(4.dp), contentPadding = PaddingValues(4.dp),
        ) {
            itemsIndexed(sections, key = { _, s -> s.name }) { i, s ->
                val on = s == vm.settingsSection
                FocusSurface(
                    onClick = { vm.settingsSection = s; entry.enter(s) }, onFocus = { vm.settingsSection = s },
                    selected = on, focusedScale = 1.03f, shape = Palette.buttonShape, container = Color.Transparent,
                    modifier = Modifier.fillMaxWidth().categoryItem(cf, i, on),
                ) { _ ->
                    Text(s.label, Modifier.padding(horizontal = 16.dp, vertical = 10.dp), fontSize = 15.sp, maxLines = 1,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxHeight().backToCategory(cf).contentEntry(entry)) {
            // The profiles are a list of their own; every other section is one scrolling page.
            if (vm.settingsSection == SettingsSection.PROFILES) Column(Modifier.fillMaxSize()) {
                SectionTitle("Portal profiles")
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(4.dp)) {
                    items(profiles, key = { it.id }) { p ->
                        val active = p.id == vm.activeProfile?.id
                        Column(
                            Modifier.fillMaxWidth().background(if (active) Palette.selected else Palette.panel, Palette.shape).padding(18.dp),
                        ) {
                            Column(Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
                                Text(p.name.ifBlank { "Unnamed profile" } + if (active) "  · active" else "", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                                Text(p.portalUrl, fontSize = 13.sp, color = Palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("MAC ${p.mac} · ${p.stbModel}", fontSize = 13.sp, color = Palette.muted)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                NovaButton(if (active) "Reconnect" else "Connect", { vm.connect(p) }, icon = if (active) Icons.Filled.Refresh else Icons.Filled.Check, primary = !active)
                                NovaButton("Edit", { vm.push(Route.EditProfile(p)) }, icon = Icons.Filled.Edit)
                                NovaButton("Delete", { confirmDelete = p }, icon = Icons.Filled.Delete)
                            }
                        }
                    }
                    item {
                        NovaButton("Add profile", { vm.push(Route.EditProfile(null)) }, icon = Icons.Filled.Add, modifier = Modifier.padding(top = 6.dp).focusRequester(addFocus))
                    }
                }
            } else androidx.compose.runtime.key(vm.settingsSection) {
                Column(
                    Modifier.widthIn(max = 560.dp).fillMaxWidth().background(Palette.panel, Palette.shape)
                        .verticalScroll(rememberScrollState()).padding(22.dp)
                ) {
                    when (vm.settingsSection) {
                        SettingsSection.UPDATES -> UpdatesSection(vm)
                        SettingsSection.PROFILES -> {}
                        SettingsSection.SYNC -> SyncSection(vm)
                        SettingsSection.ACCOUNT -> {
                            SectionTitle("Account")
                            val acc = vm.account
                            if (acc == null) Text("No account details from this portal", color = Palette.muted, fontSize = 14.sp)
                            else (listOf("Plan ends" to planEndLine(acc.endsAt)) + acc.fields.take(10)).forEach { (k, v) ->
                                Row(Modifier.padding(vertical = 4.dp)) {
                                    Text(k, color = Palette.muted, fontSize = 14.sp, modifier = Modifier.width(140.dp))
                                    Text(v, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            Spacer(Modifier.height(20.dp))
                            SectionTitle("Device")
                            vm.client?.let {
                                Text("Serial: ${it.serial}", fontSize = 13.sp, color = Palette.muted)
                            }
                            Text("Channels loaded: ${vm.channels.size}", fontSize = 13.sp, color = Palette.muted)
                        }
                        SettingsSection.CATEGORIES -> {
                            SectionTitle("Categories")
                            Text("Hide the categories you never use, and put the rest in your own order.", fontSize = 13.sp, color = Palette.muted)
                            Spacer(Modifier.height(10.dp))
                            NovaButton("Hide or reorder categories", { vm.push(Route.EditCategories(com.novabox.tv.data.CategorySection.LIVE)) }, icon = Icons.Filled.Edit)
                        }
                        SettingsSection.START -> StartSection()
                        SettingsSection.COLOURS -> ColoursSection()
                        SettingsSection.PICTURE -> PictureSection()
                        SettingsSection.SUBTITLES -> SubtitleSection()
                        SettingsSection.NETWORK -> {
                            SectionTitle("Network")
                            Text("Tests the TV's connection, your provider's server and a live stream, then says what to fix.", fontSize = 13.sp, color = Palette.muted)
                            Spacer(Modifier.height(10.dp))
                            NovaButton("Run network check", { vm.push(Route.NetworkCheck) }, icon = Icons.Filled.Refresh)
                            Spacer(Modifier.height(22.dp))
                            Text("The playback log shows when videos stopped to buffer and the likely cause. It stays on this TV.", fontSize = 13.sp, color = Palette.muted)
                            Spacer(Modifier.height(10.dp))
                            NovaButton("Playback log", { vm.push(Route.PlaybackLog) }, icon = Icons.Filled.Info)
                        }
                        SettingsSection.DEVELOPER -> {
                            SectionTitle("Developer tools")
                            Text(
                                if (vm.devTools) "Unlocked. The Debrid tab (wrench icon) plays films and episodes from your own Real-Debrid account."
                                else "Unlock to add a Debrid tab for playing films and episodes from your own Real-Debrid account.",
                                fontSize = 13.sp, color = Palette.muted,
                            )
                            Spacer(Modifier.height(10.dp))
                            // One button whose label flips, so focus stays put when pressed.
                            NovaButton(
                                if (vm.devTools) "Hide developer tools" else "Unlock developer tools",
                                { vm.setDeveloperTools(!vm.devTools) },
                                icon = Icons.Filled.Build,
                            )
                            if (vm.devTools) {
                                Spacer(Modifier.height(20.dp))
                                SectionTitle("VPN app")
                                LaunchedEffect(Unit) { while (true) { vm.refreshVpn(); kotlinx.coroutines.delay(5000) } }
                                Text(
                                    when {
                                        vm.vpnApp == null -> "Optional. Pick the VPN app you use (like Surfshark) and Lodestar can open it for you. Debrid works with or without a VPN."
                                        vm.vpnOn -> "${vm.vpnApp!!.name} · a VPN is on."
                                        else -> "${vm.vpnApp!!.name} · no VPN is on right now."
                                    },
                                    fontSize = 13.sp, color = if (vm.vpnApp != null && vm.vpnOn) Palette.accent else Palette.muted,
                                )
                                Spacer(Modifier.height(10.dp))
                                vm.vpnApp?.let { a ->
                                    NovaButton("Open ${a.name}", { vpnNote = vm.openVpnApp() }, icon = Icons.Filled.Lock)
                                    Spacer(Modifier.height(8.dp))
                                }
                                NovaButton(if (vm.vpnApp == null) "Choose VPN app" else "Change VPN app", { pickVpn = true }, icon = Icons.Filled.Edit)
                            }
                        }
                    }
                }
            }
        }
    }

    confirmDelete?.let { p ->
        ConfirmDialog("Delete “${p.name.ifBlank { p.portalUrl }}”?", onYes = {
            vm.deleteProfile(p); confirmDelete = null
            vm.viewModelScope.launch { kotlinx.coroutines.delay(150); runCatching { addFocus.requestFocus() } }
        }, onNo = { confirmDelete = null })
    }
}

/**
 * Settings → Sync and backup. One code keeps favourites, watchlist, Continue watching, profiles and
 * settings the same here, on Lodestar Web and on other TVs, and brings them back on a new TV.
 */
@Composable
private fun SyncSection(vm: AppViewModel) {
    val s by AppGraph.sync.status.collectAsState()
    var typing by remember { mutableStateOf<String?>(null) } // "code" or "server"
    var text by remember { mutableStateOf("") }
    SectionTitle("Sync and backup")
    if (s.code.isEmpty()) {
        Text("Keep favourites, watchlist, Continue watching, profiles and settings the same on this TV, Lodestar Web and other TVs. The code is your backup too: enter it on a new TV to get everything back.", fontSize = 13.sp, color = Palette.muted)
        Spacer(Modifier.height(10.dp))
        NovaButton("Turn on sync", { if (s.server.isEmpty()) { text = ""; typing = "server+new" } else vm.syncStart(null) }, icon = Icons.Filled.Refresh, primary = true)
        Spacer(Modifier.height(8.dp))
        NovaButton("Enter a code", { text = ""; typing = if (s.server.isEmpty()) "server+code" else "code" }, icon = Icons.Filled.Edit)
    } else {
        Text(com.novabox.tv.data.SyncFormat.format(s.code), fontSize = 34.sp, fontWeight = FontWeight.Bold, color = Palette.accent, letterSpacing = 3.sp)
        val line = when {
            s.busy -> "Syncing…"
            s.error != null -> s.error.orEmpty()
            s.lastSync > 0 -> "Synced " + android.text.format.DateUtils.getRelativeTimeSpanString(s.lastSync, System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS) + ". Enter this code on Lodestar Web (Settings) or another TV."
            else -> "Enter this code on Lodestar Web (Settings) or another TV."
        }
        Text(line, fontSize = 13.sp, color = if (s.error != null && !s.busy) Palette.danger else Palette.muted, modifier = Modifier.padding(top = 4.dp, bottom = 10.dp))
        NovaButton(if (s.busy) "Syncing…" else "Sync now", { if (!s.busy) vm.syncNow() }, icon = Icons.Filled.Refresh)
        Spacer(Modifier.height(8.dp))
        NovaButton("Turn off sync", { vm.syncStop() }, icon = Icons.Filled.Close)
    }
    Spacer(Modifier.height(8.dp))
    NovaButton("Server: " + s.server.removePrefix("https://").removePrefix("http://").ifEmpty { "not set" }, { text = s.server; typing = "server" }, icon = Icons.Filled.Build)
    Text("The Lodestar Web address that keeps the codes.", fontSize = 12.sp, color = Palette.muted, modifier = Modifier.padding(top = 6.dp))

    typing?.let { what ->
        val server = what.startsWith("server")
        androidx.compose.runtime.key(what) { TextInputDialog(
            if (server) "Lodestar Web address, like lodestar.onrender.com" else "Sync code (8 letters and numbers)", text,
            onValue = { text = it },
            onDismiss = {
                typing = null
                val v = text.trim()
                if (v.isNotEmpty()) when (what) {
                    "server" -> AppGraph.sync.setServer(v)
                    "server+new" -> { AppGraph.sync.setServer(v); vm.syncStart(null) }
                    "server+code" -> { AppGraph.sync.setServer(v); text = ""; typing = "code" }
                    "code" -> vm.syncStart(v)
                }
            },
            keyboardType = if (server) KeyboardType.Uri else KeyboardType.Ascii,
        ) }
    }
}

/** Settings → Starting up. */
/** The colour schemes (2.15). OK on one changes the whole app at once, this page included. */
@Composable
private fun ColoursSection() {
    val picked = Schemes.of(AppGraph.settings.scheme.collectAsState().value)
    SectionTitle("Colours")
    Text("Press OK on one to use it everywhere in Lodestar.", fontSize = 13.sp, color = Palette.muted, modifier = Modifier.padding(bottom = 12.dp))
    Schemes.all.forEach { s ->
        FocusSurface({ AppGraph.settings.pickScheme(s.id) }, Modifier.fillMaxWidth().padding(bottom = 10.dp), selected = s == picked, focusedScale = 1.02f) { f ->
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                SchemeSample(s)
                Column(Modifier.weight(1f).padding(start = 16.dp)) {
                    Text(s.label, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    Text(s.about, fontSize = 13.sp, color = if (f) Palette.onFocusMuted else Palette.muted)
                }
                if (s == picked) androidx.tv.material3.Icon(Icons.Filled.Check, "In use", Modifier.padding(start = 10.dp, end = 4.dp).size(24.dp))
            }
        }
    }
}

/** A tiny screen in the scheme's colours: the menu, a highlighted poster and two others. */
@Composable
private fun SchemeSample(s: Scheme) {
    Row(
        Modifier.size(104.dp, 58.dp).clip(RoundedCornerShape(6.dp)).background(s.bg).border(1.dp, s.muted.copy(alpha = 0.5f), RoundedCornerShape(6.dp)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.width(20.dp).fillMaxHeight().background(s.panel).padding(5.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf(s.mark, s.muted, s.muted).forEach { Box(Modifier.size(10.dp, 6.dp).background(it, RoundedCornerShape(2.dp))) }
        }
        Row(Modifier.weight(1f).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val corner = RoundedCornerShape((s.posterCorner.value / 3).dp)
            listOf(s.focus, s.raised, s.raised).forEach { Box(Modifier.weight(1f).height(32.dp).background(it, corner)) }
        }
    }
}

@Composable
private fun StartSection() {
    val st = AppGraph.settings
    var start by remember { mutableStateOf(START_TABS.firstOrNull { it.name == st.startTab } ?: HomeTab.LIVE) }
    SectionTitle("Starting up")
    NovaButton("Open on: ${start.label}", {
        start = START_TABS[(START_TABS.indexOf(start) + 1) % START_TABS.size]; st.startTab = start.name
    }, icon = Icons.Filled.Check)
    Text("The tab Lodestar shows when it starts. Press OK to go through them. If you were watching something when Lodestar closed, it still reopens that first.",
        fontSize = 12.sp, color = Palette.muted, modifier = Modifier.padding(top = 6.dp, bottom = 12.dp))
    // Android 8 and up have the home-screen list this uses.
    if (android.os.Build.VERSION.SDK_INT >= 26) {
        val ctx = androidx.compose.ui.platform.LocalContext.current
        var homeRow by remember { mutableStateOf(st.homeRow) }
        NovaButton("Show on TV home screen: ${if (homeRow) "On" else "Off"}", {
            homeRow = !homeRow; st.homeRow = homeRow; com.novabox.tv.data.HomeRow.refresh(ctx)
        }, icon = if (homeRow) Icons.Filled.Check else Icons.Filled.Close)
        Text("Puts your unfinished films and episodes in the Continue watching row on the TV's own home screen. Some TVs only show the big streaming services in that row.",
            fontSize = 12.sp, color = Palette.muted, modifier = Modifier.padding(top = 6.dp, bottom = 12.dp))
    }
}

/** Settings → Picture. Each button flips its own setting; the player reads them when it opens. */
@Composable
private fun PictureSection() {
    val st = AppGraph.settings
    var best by remember { mutableStateOf(st.bestQuality) }
    var match by remember { mutableStateOf(st.matchFrameRate) }
    var hdr by remember { mutableStateOf(st.hdrOutput) }
    var sharpen by remember { mutableStateOf(st.sharpenLevel) }
    var variant by remember { mutableStateOf(st.bestVariant) }
    var skip by remember { mutableStateOf(st.skipIntros) }
    var preview by remember { mutableStateOf(st.livePreview) }
    SectionTitle("Picture and playback")
    @Composable fun toggle(label: String, on: Boolean, note: String, flip: () -> Unit) {
        NovaButton("$label: ${if (on) "On" else "Off"}", flip, icon = if (on) Icons.Filled.Check else Icons.Filled.Close)
        Text(note, fontSize = 12.sp, color = Palette.muted, modifier = Modifier.padding(top = 6.dp, bottom = 12.dp))
    }
    toggle("Best quality", best, "When a stream comes in several qualities, always play the highest. Turn off if it keeps buffering.") {
        best = !best; st.bestQuality = best
    }
    toggle("Best version", variant, "Some providers carry the same channel or film more than once, like CP24, CP24 HD and CP24 4K. Lodestar plays the best one your TV can show, and falls back to the next if it won't play.") {
        variant = !variant; st.bestVariant = variant
    }
    toggle("Match frame rate", match, "Switches the TV to the video's frame rate, so films don't judder. The screen may go dark for a second.") {
        match = !match; st.matchFrameRate = match
    }
    toggle("HDR output", hdr, "Sends HDR films to the TV as HDR when the TV supports it.") {
        hdr = !hdr; st.hdrOutput = hdr
    }
    val levels = listOf("Off", "Low", "Medium", "High")
    NovaButton("Sharpen picture: ${levels[sharpen]}", { sharpen = (sharpen + 1) % levels.size; st.sharpenLevel = sharpen },
        icon = if (sharpen > 0) Icons.Filled.Check else Icons.Filled.Close)
    Text("A light sharpen filter for soft 720p and 1080p channels, run on the TV's graphics chip. It can't add detail that isn't in the stream, and 4K is left alone. If the picture stutters, turn it down or off; your TV's own Sharpness setting costs nothing.",
        fontSize = 12.sp, color = Palette.muted, modifier = Modifier.padding(top = 6.dp, bottom = 12.dp))
    toggle("Skip intro and credits", skip, "After two or three episodes of a show, Lodestar recognises its intro and end credits by their sound. It then offers Skip intro, and the next episode when the credits start. It also looks for credits on the screen. When it can't tell, Next episode comes up near the end, or where you went on last time. It all stays on this TV.") {
        skip = !skip; st.skipIntros = skip
    }
    toggle("Live preview", preview, "A small, silent picture of the channel you're on in the Live TV list. Turn it off if your provider allows only one stream at a time and the full player struggles to start.") {
        preview = !preview; st.livePreview = preview
    }
}

/** Settings → Subtitles (2.10): their size, and the OpenSubtitles key the player's online search uses. */
@Composable
private fun SubtitleSection() {
    val st = AppGraph.settings
    val sizes = com.novabox.tv.data.SettingsStore.SUBTITLE_SIZES
    var size by remember { mutableStateOf(st.subtitleSize) }
    var key by remember { mutableStateOf(st.openSubsKey) }
    var user by remember { mutableStateOf(st.openSubsUser) }
    var pass by remember { mutableStateOf(st.openSubsPassword) }
    var typing by remember { mutableStateOf<String?>(null) }
    var text by remember { mutableStateOf("") }
    SectionTitle("Subtitles")
    NovaButton("Subtitle size: ${sizes[size]}", { size = (size + 1) % sizes.size; st.subtitleSize = size }, icon = Icons.Filled.Check)
    Text("Subtitles that a channel sends as pictures keep their own size.", fontSize = 12.sp, color = Palette.muted, modifier = Modifier.padding(top = 6.dp, bottom = 12.dp))
    NovaButton(if (key.isBlank()) "Add OpenSubtitles key" else "OpenSubtitles key: saved", { text = key; typing = "key" }, icon = Icons.Filled.Edit)
    Text("Lets the player's Subtitles panel find missing subtitles online. " + com.novabox.tv.player.KEY_STEPS, fontSize = 12.sp, color = Palette.muted, modifier = Modifier.padding(top = 6.dp, bottom = 12.dp))
    if (key.isNotBlank()) {
        NovaButton(if (user.isBlank()) "Username (optional)" else "Username: $user", { text = user; typing = "user" }, icon = Icons.Filled.Edit)
        Spacer(Modifier.height(8.dp))
        NovaButton(if (pass.isBlank()) "Password (optional)" else "Password: saved", { text = ""; typing = "pass" }, icon = Icons.Filled.Lock)
        Text("Signing in to your free account allows more downloads a day. The password stays on this TV.", fontSize = 12.sp, color = Palette.muted, modifier = Modifier.padding(top = 6.dp))
    }
    typing?.let { what ->
        TextInputDialog(
            when (what) { "key" -> "OpenSubtitles API key"; "user" -> "OpenSubtitles username"; else -> "OpenSubtitles password" }, text,
            onValue = { text = it },
            onDismiss = {
                typing = null
                when (what) {
                    "key" -> { st.openSubsKey = text; key = st.openSubsKey }
                    "user" -> { st.openSubsUser = text; user = st.openSubsUser }
                    else -> if (text.isNotEmpty()) { st.openSubsPassword = text; pass = text }
                }
            },
            password = what == "pass", keyboardType = if (what == "pass") KeyboardType.Password else KeyboardType.Ascii,
        )
    }
}

/** "Jan 5, 2027 (in 14 days)" for Settings → Account. */
internal fun planEndLine(endsAt: Long?, now: Long = System.currentTimeMillis()): String {
    if (endsAt == null) return "Your provider doesn't say"
    val date = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(endsAt))
    return "$date (${com.novabox.tv.data.PlanEnd.inWords(com.novabox.tv.data.PlanEnd.daysLeft(endsAt, now))})"
}

@Composable
private fun UpdatesSection(vm: AppViewModel) {
    val installError by com.novabox.tv.data.Updater.installError.collectAsState()
    LaunchedEffect(installError) { installError?.let { vm.updateInstallFailed(it); com.novabox.tv.data.Updater.installError.value = null } }
    SectionTitle("App updates")
    Text("Lodestar ${com.novabox.tv.data.Updater.currentVersion}", fontSize = 14.sp)
    Spacer(Modifier.height(6.dp))
    val s = vm.update
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // After the user allows installs in Android's screen and comes back, carry on by itself.
    LaunchedEffect(s) {
        if (s is AppViewModel.UpdateState.NeedsPermission) {
            while (!com.novabox.tv.data.Updater.canInstall(ctx)) kotlinx.coroutines.delay(1000)
            vm.installUpdate(s.info)
        }
    }
    val line = when (s) {
        AppViewModel.UpdateState.Idle -> "Your profiles and favourites are kept when you update."
        AppViewModel.UpdateState.Checking -> "Checking…"
        AppViewModel.UpdateState.UpToDate -> "You have the latest version."
        is AppViewModel.UpdateState.Available -> "Version ${s.info.versionName} is available." + (if (s.info.notes.isNotBlank()) " ${s.info.notes}" else "")
        is AppViewModel.UpdateState.NeedsPermission -> "Allow Lodestar to install apps in the screen that opened, then press Back. The update continues by itself."
        is AppViewModel.UpdateState.Downloading -> if (s.progress >= 0) "Downloading… ${(s.progress * 100).toInt()}%" else "Downloading…"
        is AppViewModel.UpdateState.Installing -> "Choose \"Update\" on the screen Android shows. Lodestar then closes to update; open it again from your apps. Your profiles and favourites are kept."
        is AppViewModel.UpdateState.Failed -> s.message
    }
    Text(line, fontSize = 13.sp, color = if (s is AppViewModel.UpdateState.Failed) Palette.danger else Palette.muted, maxLines = 4, overflow = TextOverflow.Ellipsis)
    if (s is AppViewModel.UpdateState.Downloading && s.progress >= 0) ProgressBar(s.progress, Modifier.padding(top = 8.dp))
    Spacer(Modifier.height(10.dp))
    // One button whose label changes, rather than a different button per state, so the
    // remote's focus stays on it while the state moves along.
    val (label, action) = when (s) {
        is AppViewModel.UpdateState.Available -> "Download and install" to { vm.installUpdate(s.info) }
        is AppViewModel.UpdateState.NeedsPermission -> "Download and install" to { vm.installUpdate(s.info) }
        is AppViewModel.UpdateState.Failed ->
            if (s.info != null) "Try again" to { vm.installUpdate(s.info) } else "Check for updates" to { vm.checkForUpdates() }
        AppViewModel.UpdateState.Checking -> "Checking…" to {}
        is AppViewModel.UpdateState.Downloading -> "Downloading…" to {}
        is AppViewModel.UpdateState.Installing -> "Install again" to { vm.installUpdate(s.info) }
        else -> "Check for updates" to { vm.checkForUpdates() }
    }
    val ready = s is AppViewModel.UpdateState.Available || s is AppViewModel.UpdateState.NeedsPermission
    NovaButton(label, action, icon = if (ready) Icons.Filled.Check else Icons.Filled.Refresh, primary = ready)
    Spacer(Modifier.height(10.dp))
    // One button whose label flips, so focus stays on it.
    NovaButton(
        if (vm.autoUpdate) "Automatic updates: On" else "Automatic updates: Off",
        { vm.setAutoUpdates(!vm.autoUpdate) },
        icon = if (vm.autoUpdate) Icons.Filled.Check else Icons.Filled.Close,
    )
    Text(
        if (vm.autoUpdate) "Checks once a day and downloads new versions. They install when the TV next starts up."
        else "Turn on to check once a day and install new versions when the TV starts up.",
        fontSize = 12.sp, color = Palette.muted, modifier = Modifier.padding(top = 6.dp),
    )
}

/** Shown when NovaBox opens and the daily check has an update downloaded and waiting. */
@Composable
fun UpdateReadyDialog(vm: AppViewModel) {
    val version = vm.readyToInstall ?: return
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(100); runCatching { fr.requestFocus() } }
    androidx.compose.ui.window.Dialog(onDismissRequest = { vm.postponeReadyUpdate() }) {
        Column(Modifier.width(520.dp).background(Palette.panel, Palette.shape).padding(28.dp)) {
            Text("Lodestar $version is ready", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text("It downloaded automatically. Install it now? Lodestar closes to update; your profiles and favourites are kept.", fontSize = 14.sp, color = Palette.muted)
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = RowGap) {
                NovaButton("Install now", { vm.installReadyUpdate() }, Modifier.focusRequester(fr), icon = Icons.Filled.Check, primary = true)
                NovaButton("Later", { vm.postponeReadyUpdate() })
            }
        }
    }
}

@Composable
fun ConfirmDialog(title: String, onYes: () -> Unit, onNo: () -> Unit, yesLabel: String = "Delete") {
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { fr.requestFocus() } }
    androidx.compose.ui.window.Dialog(onDismissRequest = onNo) {
        Column(Modifier.background(Palette.panel, Palette.shape).padding(28.dp)) {
            Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = RowGap) {
                NovaButton("Cancel", onNo, Modifier.focusRequester(fr))
                NovaButton(yesLabel, onYes, primary = true)
            }
        }
    }
}

@Composable
fun InfoDialog(message: String, onDismiss: () -> Unit) {
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { fr.requestFocus() } }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.background(Palette.panel, Palette.shape).padding(28.dp).width(460.dp)) {
            Text(message, fontSize = 17.sp)
            Spacer(Modifier.height(20.dp))
            NovaButton("OK", onDismiss, Modifier.focusRequester(fr), primary = true)
        }
    }
}

/** Lists the VPN apps on the TV; picking one saves it, "None" clears it. */
@Composable
fun VpnPickerDialog(vm: AppViewModel, onDismiss: () -> Unit) {
    // Reading every app's services can take a moment on a TV with many apps, so do it off the main thread.
    val found by androidx.compose.runtime.produceState<List<com.novabox.tv.data.VpnApps.VpnApp>?>(null) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { vm.installedVpnApps() }
    }
    val apps = found.orEmpty()
    val fr = remember { FocusRequester() }
    LaunchedEffect(found) { if (found != null) { kotlinx.coroutines.delay(50); runCatching { fr.requestFocus() } } }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.background(Palette.panel, Palette.shape).padding(28.dp).width(460.dp)) {
            Text("Choose your VPN app", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text(
                if (found == null) "Looking for VPN apps on this TV…"
                else if (apps.isEmpty()) "No VPN apps are installed on this TV. Install one (for example Surfshark) from the Google Play Store, then come back here."
                else "Lodestar will open it for you from Settings and the Debrid tab, so you can check it's connected.",
                fontSize = 14.sp, color = Palette.muted,
            )
            Spacer(Modifier.height(16.dp))
            androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(apps.size) { i ->
                    val a = apps[i]
                    NovaButton(a.name, { vm.chooseVpnApp(a); onDismiss() }, if (i == 0) Modifier.focusRequester(fr) else Modifier,
                        icon = if (vm.vpnApp?.pkg == a.pkg) Icons.Filled.Check else Icons.Filled.Lock)
                }
                item {
                    NovaButton(if (vm.vpnApp == null) "Close" else "Don't use a VPN app", { vm.chooseVpnApp(null); onDismiss() },
                        if (apps.isEmpty()) Modifier.focusRequester(fr) else Modifier, icon = Icons.Filled.Close)
                }
            }
        }
    }
}

// ------------------------------------------------------------------ profile editor

private data class Field(val label: String, val get: (Profile) -> String, val set: (Profile, String) -> Profile, val hint: (Profile) -> String = { "" }, val password: Boolean = false, val type: KeyboardType = KeyboardType.Text)

/** One line of the profile editor: a section title, a text field, or a row of choices. */
private sealed interface EditRow {
    data class Title(val text: String, val note: String = "") : EditRow
    data class Text(val field: Field) : EditRow
    data class Choice(val label: String, val options: List<Pair<String, String>>, val get: (Profile) -> String, val set: (Profile, String) -> Profile) : EditRow
}

private fun auto(v: String) = "Auto: $v"

/** Laid out like a MAG box's own STB settings, so values from another app are easy to copy over. */
private val editRows: List<EditRow> = listOf(
    EditRow.Title("PORTAL"),
    EditRow.Text(Field("Profile name", { it.name }, { p, v -> p.copy(name = v) }, { "e.g. Living room" })),
    EditRow.Text(Field("Portal URL", { it.portalUrl }, { p, v -> p.copy(portalUrl = v.trim()) }, { "http://example.com:8080/c/" }, type = KeyboardType.Uri)),
    EditRow.Text(Field("Portal login", { it.login }, { p, v -> p.copy(login = v) }, { "Only if your portal asks for one" })),
    EditRow.Text(Field("Portal password", { it.password }, { p, v -> p.copy(password = v) }, { "Only if your portal asks for one" }, password = true)),
    EditRow.Title("STB SETTINGS", "Leave a field empty to use the value shown."),
    EditRow.Choice("STB model", Profile.MODELS.map { it to it }, { it.stbModel }, { p, v -> p.copy(stbModel = v) }),
    EditRow.Text(Field("Firmware", { it.firmware }, { p, v -> p.copy(firmware = v.trim()) }, { auto("MAG 0.2.18-r23 (Sep 2018)") })),
    EditRow.Text(Field("Image version", { it.imageVersion }, { p, v -> p.copy(imageVersion = v.trim()) }, { auto(Profile.DEFAULT_IMAGE_VERSION) })),
    EditRow.Text(Field("Hardware version", { it.hwVersion }, { p, v -> p.copy(hwVersion = v.trim()) }, { auto(Profile.DEFAULT_HW_VERSION) })),
    EditRow.Text(Field("User agent", { it.userAgent }, { p, v -> p.copy(userAgent = v) }, { auto(Profile.defaultUserAgent(it.stbModel.ifBlank { "MAG250" })) })),
    EditRow.Choice("Screen resolution", Profile.RESOLUTIONS, { it.resolution }, { p, v -> p.copy(resolution = v) }),
    EditRow.Text(Field("MAC address", { it.mac }, { p, v -> p.copy(mac = Profile.normalizeMac(v)) }, { "00:1A:79:XX:XX:XX (colons optional)" })),
    EditRow.Text(Field("Serial number", { it.serial }, { p, v -> p.copy(serial = v.trim()) }, { auto(StalkerClient.defaultSerial(it.mac)) })),
    EditRow.Text(Field("Device ID", { it.deviceId }, { p, v -> p.copy(deviceId = v.trim()) }, { auto(StalkerClient.defaultDeviceId(it.mac)) })),
    EditRow.Text(Field("Device ID 2", { it.deviceId2 }, { p, v -> p.copy(deviceId2 = v.trim()) }, { "Auto: same as Device ID" })),
    EditRow.Text(Field("Signature", { it.signature }, { p, v -> p.copy(signature = v.trim()) }, { "Auto: worked out from serial and MAC" })),
    EditRow.Title("REGION"),
    EditRow.Text(Field("Time zone", { it.timezone }, { p, v -> p.copy(timezone = v.trim()) }, { "e.g. Europe/London" })),
)

@Composable
fun ProfileEditScreen(vm: AppViewModel, initial: Profile?, firstRun: Boolean) {
    var p by remember { mutableStateOf(initial ?: Profile(name = "My portal")) }
    var editing by remember { mutableStateOf<Field?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var restoreStep by remember { mutableStateOf<String?>(null) }
    var restoreText by remember { mutableStateOf("") }
    var restoreNote by remember { mutableStateOf<String?>(null) }
    var restoring by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }

    fun validate(): Boolean {
        error = when {
            p.portalUrl.isBlank() -> "Enter the portal URL"
            !Profile.isValidMac(p.mac) -> "The MAC address should look like 00:1A:79:12:34:56"
            p.mac.equals(Profile.DEFAULT_MAC, ignoreCase = true) -> "00:1A:79:00:00:00 is only a placeholder. Enter the MAC address your IPTV provider registered for you"
            else -> null
        }
        return error == null
    }

    Row(Modifier.fillMaxSize().padding(56.dp), horizontalArrangement = Arrangement.spacedBy(40.dp)) {
        Column(Modifier.width(360.dp)) {
            Text(if (firstRun) "Welcome to Lodestar" else if (initial == null) "New profile" else "Edit profile", fontSize = 34.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            Text(
                "Enter the portal URL and MAC address your IPTV provider gave you. Use the D-pad to pick a field and press OK to type.",
                color = Palette.muted, fontSize = 15.sp,
            )
            Spacer(Modifier.height(24.dp))
            error?.let { Text(it, color = Palette.danger, fontSize = 15.sp); Spacer(Modifier.height(12.dp)) }
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                NovaButton("Save and connect", { if (validate()) vm.saveProfile(p, connectNow = true) }, primary = true, icon = Icons.Filled.Check)
                if (!firstRun) {
                    NovaButton("Save", { if (validate()) vm.saveProfile(p, connectNow = false) })
                    NovaButton("Cancel", { vm.pop() })
                } else {
                    NovaButton("Skip and watch Free TV", { vm.openFreeTvOnly() })
                    NovaButton("Restore from a sync code", { restoreStep = if (AppGraph.sync.server.isEmpty()) "server" else "code"; restoreText = "" }, icon = Icons.Filled.Refresh)
                    restoreNote?.let { Text(it, color = if (restoring) Palette.muted else Palette.danger, fontSize = 14.sp) }
                }
            }
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(6.dp)) {
            items(editRows.size) { i ->
                when (val row = editRows[i]) {
                    is EditRow.Title -> Column(Modifier.padding(top = if (i == 0) 0.dp else 14.dp)) {
                        SectionTitle(row.text)
                        if (row.note.isNotEmpty()) Text(row.note, color = Palette.muted, fontSize = 13.sp)
                    }
                    is EditRow.Text -> Column {
                        val f = row.field
                        FieldRow(f.label, f.get(p).let { if (f.password && it.isNotEmpty()) "••••••" else it }, f.hint(p),
                            Modifier.then(if (i == 1) Modifier.focusRequester(first) else Modifier)) { editing = f }
                        if (f.label == "MAC address") {
                            Row(Modifier.padding(top = 10.dp), horizontalArrangement = RowGap) {
                                NovaButton("Random MAC", { p = p.copy(mac = Profile.randomMac()) })
                            }
                        }
                    }
                    is EditRow.Choice -> Column {
                        Text(row.label, fontSize = 15.sp, color = Palette.muted, modifier = Modifier.padding(start = 4.dp, bottom = 4.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                            items(row.options) { (value, label) ->
                                FocusSurface(onClick = { p = row.set(p, value) }, selected = row.get(p) == value, shape = Palette.buttonShape) { _ ->
                                    Text(label, Modifier.padding(horizontal = 16.dp, vertical = 9.dp), fontSize = 14.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    restoreStep?.let { step -> androidx.compose.runtime.key(step) {
        TextInputDialog(
            if (step == "server") "Lodestar Web address, like lodestar.onrender.com" else "Sync code from Lodestar Web or your other TV", restoreText,
            onValue = { restoreText = it },
            onDismiss = {
                restoreStep = null
                val v = restoreText.trim()
                if (v.isNotEmpty()) {
                    if (step == "server") { AppGraph.sync.setServer(v); restoreText = ""; restoreStep = "code" }
                    else {
                        restoring = true; restoreNote = "Restoring… a free server can take a minute to wake up."
                        vm.restoreFromCode(v) { err -> restoring = false; restoreNote = err }
                    }
                }
            },
            keyboardType = if (step == "server") KeyboardType.Uri else KeyboardType.Ascii,
        )
    } }

    editing?.let { f ->
        TextInputDialog(
            f.label, f.get(p),
            onValue = { p = f.set(p, it) },
            onDismiss = { editing = null },
            password = f.password, keyboardType = f.type,
        )
    }
}

@Composable
private fun FieldRow(label: String, value: String, hint: String, modifier: Modifier, onClick: () -> Unit) {
    FocusSurface(onClick = onClick, modifier = modifier.fillMaxWidth(), focusedScale = 1.02f) { focused ->
        Row(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, fontSize = 15.sp, modifier = Modifier.width(200.dp), color = if (focused) Palette.onFocusMuted else Palette.muted)
            Text(
                value.ifBlank { hint }, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (value.isBlank()) (if (focused) Palette.onFocusMuted else Palette.muted.copy(alpha = 0.6f)) else Color.Unspecified,
                fontWeight = if (value.isBlank()) FontWeight.Normal else FontWeight.SemiBold,
            )
        }
    }
}
