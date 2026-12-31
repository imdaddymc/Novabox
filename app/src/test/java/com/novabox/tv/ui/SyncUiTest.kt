package com.novabox.tv.ui

import android.content.Context
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.novabox.tv.data.AppGraph
import com.novabox.tv.data.Profile
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
class SyncUiTest {
    @get:Rule val rule = createComposeRule()
    private val ctx: Context = ApplicationProvider.getApplicationContext()

    private fun shows(text: String) = rule.onNodeWithText(text, substring = true).assertExists()

    @Test fun settingsSyncOn() {
        AppGraph.resetForTests(); AppGraph.init(ctx)
        val p = Profile(name = "Living room", portalUrl = "http://z1.example.net/stalker_portal/c/", mac = "00:1A:79:4F:22:10")
        AppGraph.profiles.upsert(p); AppGraph.profiles.activeId = p.id
        ctx.getSharedPreferences("sync", Context.MODE_PRIVATE).edit().putString("code", "K7QM2XRA").putString("server", "https://lodestar-r33n.onrender.com").putLong("last", System.currentTimeMillis() - 120000).commit()
        AppGraph.resetForTests(); AppGraph.init(ctx)
        val vm = AppViewModel().apply { settingsSection = SettingsSection.SYNC }
        rule.setContent { NovaTheme { ScreenBackground { androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.padding(40.dp)) { SettingsScreen(vm) } } } }
        shows("K7QM-2XRA"); shows("Sync now"); shows("Turn off sync"); shows("Server: lodestar-r33n.onrender.com")
    }

    @Test fun settingsSyncOff() {
        AppGraph.resetForTests(); AppGraph.init(ctx)
        val p = Profile(name = "Living room", portalUrl = "http://z1.example.net/stalker_portal/c/", mac = "00:1A:79:4F:22:10")
        AppGraph.profiles.upsert(p); AppGraph.profiles.activeId = p.id
        val vm = AppViewModel().apply { settingsSection = SettingsSection.SYNC }
        rule.setContent { NovaTheme { ScreenBackground { androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.padding(40.dp)) { SettingsScreen(vm) } } } }
        shows("Turn on sync"); shows("Enter a code")
    }

    @Test fun firstRun() {
        AppGraph.resetForTests(); AppGraph.init(ctx)
        val vm = AppViewModel()
        rule.setContent { NovaTheme { ScreenBackground { ProfileEditScreen(vm, null, firstRun = true) } } }
        shows("Restore from a sync code")
    }
}
