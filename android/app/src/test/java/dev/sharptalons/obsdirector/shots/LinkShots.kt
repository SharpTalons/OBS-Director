package dev.sharptalons.obsdirector.shots

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.sharptalons.obsdirector.core.*
import dev.sharptalons.obsdirector.ui.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

private const val OUT = "/tmp/claude-0/s/450359670404/scratchpad/shots52"

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-night-xhdpi", application = android.app.Application::class)
class LinkShots {
    @get:Rule val rule = createComposeRule()

    private fun field(o: Any, n: String) = o.javaClass.getDeclaredField(n).apply { isAccessible = true }
    @Suppress("UNCHECKED_CAST")
    private fun <T> set(o: Any, n: String, v: T) { (field(o, n).get(o) as MutableStateFlow<T>).value = v }

    private fun shot(name: String, link: LinkState, looking: Boolean = false, closed: Boolean = false, more: () -> Unit = {}) {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        AppLog.init(ctx); Prefs.init(ctx); ClipStore.init(ctx)
        runCatching { if (field(Director, "router").get(Director) == null) field(Director, "router").set(Director, dev.sharptalons.obsdirector.audio.OutputRouter(ctx)) }
        field(Director, "app").set(Director, ctx)
        Prefs.update { it.copy(lastIp = "192.168.1.24", lastPcName = "BOOTH-PC", lastPcKnown = true, setupSeen = true, walkthroughSeen = true, backTipSeen = true, nameChosen = true, deviceName = "Booth phone") }
        Director.clearToast()
        set(Director, "linkState", link)
        set(Director, "lookingState", looking)
        set(Director, "obsClosedState", closed)
        set(Director, "statusSeenState", link == LinkState.CONNECTED)
        set(Director, "pcState", FoundPc("BOOTH-PC", "192.168.1.24", 4466, lastSeen = 0))
        rule.setContent { DirectorTheme { AppShell() } }
        rule.waitForIdle()
        more()
        rule.waitForIdle()
        File("$OUT/$name.png").outputStream().use { rule.onAllNodes(isRoot())[0].captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun listening() {
        rule.onNodeWithText("Settings").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Listening").performClick(); rule.waitForIdle()
    }

    // a spinner never settles, so the clock is held
    private fun still() { rule.mainClock.autoAdvance = false }

    @Test fun looking() { still(); shot("link-looking", LinkState.CONNECTING, looking = true) { rule.mainClock.advanceTimeBy(700) } }
    @Test fun lookingBig() { RuntimeEnvironment.setFontScale(2f); still(); shot("link-looking-200", LinkState.CONNECTING, looking = true) { rule.mainClock.advanceTimeBy(700) } }
    @Test fun closed() { still(); shot("link-closed", LinkState.CONNECTED, closed = true) { rule.mainClock.advanceTimeBy(700) } }
    @Test fun setting() = shot("link-setting", LinkState.DISCONNECTED) { listening() }
    @Test fun settingBig() { RuntimeEnvironment.setFontScale(2f); shot("link-setting-200", LinkState.DISCONNECTED) { listening() } }
}
