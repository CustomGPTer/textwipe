// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.ui

import android.content.ComponentName
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import uk.jj.textwipe.MainActivity
import uk.jj.textwipe.engine.*
import uk.jj.textwipe.platform.CountdownScreen
import uk.jj.textwipe.platform.WipeCountdownActivity
import uk.jj.textwipe.security.SecureSettings
import uk.jj.textwipe.testing.AllFilesAllowed
import uk.jj.textwipe.testing.FakeAndroidKeyStore
import uk.jj.textwipe.testing.FullScreenAllowed
import uk.jj.textwipe.testing.TestApp
import java.io.File

private fun save(view: android.view.View, name: String) {
    val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888); view.draw(Canvas(bitmap))
    File("build/visual-checks/$name.png").apply { requireNotNull(parentFile).mkdirs() }.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
}

/** The whole app, from setup to settings. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xhdpi", shadows = [FullScreenAllowed::class, AllFilesAllowed::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreenRegressionTest {
    init { MainActivity.openingOff = true }
    @get:Rule val compose = createEmptyComposeRule()
    @Before fun setUp() { FakeAndroidKeyStore.install(); TestApp.forget() }
    private fun has(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun wait(text: String) = compose.waitUntil(30_000) { has(text) }
    private fun settle() { compose.mainClock.advanceTimeBy(1_500); compose.waitForIdle() }
    private fun press(text: String) { compose.onNodeWithText(text).performScrollTo().performClick(); settle() }
    private fun unlock(label: String = "Your app PIN", pin: String = TestApp.APP_PIN) { wait("Unlock TextWipe"); compose.onNodeWithText(label).performTextInput(pin); compose.onNodeWithText("Unlock TextWipe").performScrollTo().performClick() }
    private fun find(text: String) = compose.waitUntil(20_000) { runCatching { compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text, substring = true)) }.isSuccess }

    @Test fun setupAsksForTwoDifferentPins() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            wait("Set up TextWipe"); press("Set up TextWipe"); wait("SETUP 01")
            // The sentence itself is the tick box.
            press("I own this phone and consent to setting up TextWipe."); press("Continue"); wait("SETUP 02")
            press("I understand data loss, account lock and Android limitations."); press("Create my PINs"); wait("SETUP 03")
            compose.onNodeWithText("New app PIN").performTextInput("4821"); compose.onNodeWithText("Repeat app PIN").performTextInput("4821"); settle()
            scenario.onActivity { save(it.window.decorView, "setup-app-pin") }
            press("Continue"); wait("SETUP 04")
            // Android's Back goes back one step, not out of the app.
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }; settle(); wait("SETUP 03"); press("Continue"); wait("SETUP 04")
            compose.onNodeWithText("New command PIN").performTextInput("48219"); compose.onNodeWithText("Repeat command PIN").performTextInput("48219"); settle()
            assertTrue(has("Use at least 6 digits.")); compose.onNodeWithText("Finish secure setup").assertIsNotEnabled()
            compose.onNodeWithText("New command PIN").performTextReplacement("730264"); compose.onNodeWithText("Repeat command PIN").performTextReplacement("730264"); settle()
            scenario.onActivity { save(it.window.decorView, "setup-command-pin") }
            press("Finish secure setup"); wait("Permission readiness")
            val settings = CommandRepository.get(TestApp.app).settings
            assertTrue(settings.verifyAppPin("4821")); assertTrue(settings.verifyCommandPin("730264")); assertFalse(settings.bool("engineEnabled"))
        }
    }
    @Test fun anUpdatedPhoneIsAskedForAnAppPinOnce() {
        val settings = TestApp.ready().settings
        val field = SecureSettings::class.java.getDeclaredField("data").apply { isAccessible = true }
        (field.get(settings) as org.json.JSONObject).apply { remove("appSalt"); remove("appPinHash") }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            unlock("Your PIN", TestApp.COMMAND_PIN); wait("NEW IN THIS VERSION"); settle(); scenario.onActivity { save(it.window.decorView, "choose-app-pin") }
            compose.onNodeWithText("New app PIN").performTextInput(TestApp.COMMAND_PIN); compose.onNodeWithText("Repeat app PIN").performTextInput(TestApp.COMMAND_PIN); press("Save app PIN"); wait("This is the PIN you text")
            compose.onNodeWithText("New app PIN").performTextReplacement("9071"); compose.onNodeWithText("Repeat app PIN").performTextReplacement("9071"); press("Save app PIN"); wait("Permission readiness")
            assertTrue(settings.hasAppPin); assertTrue("live commands carry on", settings.bool("engineEnabled"))
        }
    }
    @Test fun switchesSpeakTheirNamesAndReachTheSettings() {
        val settings = TestApp.ready().settings; settings.put("biometric", true); settings.put("messageAccess", true)
        ActivityScenario.launch(MainActivity::class.java).use {
            unlock(); wait("Permission readiness"); compose.onAllNodesWithText("Settings").onLast().performClick(); wait("MAKE IT YOURS"); settle()
            compose.onAllNodes(isToggleable()).fetchSemanticsNodes().forEach { node -> assertTrue("a switch without a name", node.config.getOrElse(SemanticsProperties.Text) { emptyList() }.isNotEmpty()); assertEquals(Role.Switch, node.config[SemanticsProperties.Role]) }
            // No fingerprint is enrolled here, and the switch still shows the true setting.
            compose.onNode(isToggleable() and hasText("Fingerprint access")).assertIsOn().assertIsEnabled()
            // The switch is only on when Android's own access is on too.
            find("Message notifications"); compose.onNode(isToggleable() and hasText("Message notifications")).assertIsOff(); assertTrue(has("Waiting for Android notification access"))
        }
    }
    @Test fun aSettingThatCannotBeSavedSaysSo() {
        TestApp.ready()
        ActivityScenario.launch(MainActivity::class.java).use {
            unlock(); wait("Permission readiness"); compose.onAllNodesWithText("Settings").onLast().performClick(); wait("MAKE IT YOURS"); settle(); find("Light")
            TestApp.fillStorage()
            try { compose.onNodeWithText("Light").performClick(); wait("Free some storage space") } finally { TestApp.freeStorage() }
        }
    }
    @Test fun commandScreenShowsWhatIsReadyAndWhatHasArrived() {
        val repo = TestApp.ready(); val folder = TestApp.folder("DCIM", "p.jpg"); val gone = TestApp.folder("Pictures")
        repo.setRoots(listOf(folder.path, gone.path)); repo.settings.updateControls(true, false); gone.deleteRecursively()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            unlock(); wait("Permission readiness"); assertTrue(has("ARMED")); compose.onNodeWithText("Commands").performClick(); settle(); wait("No command has reached this phone yet")
            TestApp.send(Command.LOCK); wait("Last command received"); settle(); scenario.onActivity { save(it.window.decorView, "commands-live") }
            find("WIPE · Ready"); find("Pictures"); find("Send commands as SMS"); scenario.onActivity { save(it.window.decorView, "commands-rcs") }
        }
    }
    @Test fun turningThePhoneDoesNotRestartTheScreens() {
        listOf(MainActivity::class.java, WipeCountdownActivity::class.java).forEach { type ->
            val info = TestApp.app.packageManager.getActivityInfo(ComponentName(TestApp.app, type), 0)
            val kept = ActivityInfo.CONFIG_ORIENTATION or ActivityInfo.CONFIG_SCREEN_SIZE or ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE or ActivityInfo.CONFIG_SCREEN_LAYOUT or ActivityInfo.CONFIG_FONT_SCALE or ActivityInfo.CONFIG_DENSITY or ActivityInfo.CONFIG_UI_MODE or ActivityInfo.CONFIG_KEYBOARD_HIDDEN
            assertEquals(type.simpleName, kept, info.configChanges and kept)
        }
    }
}

/** The warning with the keyboard open, on small and sideways phones. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h740dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CountdownScreenTest {
    @get:Rule val compose = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private val job = PendingWipe("w", WipePhase.COUNTDOWN, 0, "x", "SMS", 1234, 3, remaining = 9)
    private fun show(width: Int, height: Int, name: String, value: PendingWipe = job, cancel: (String, String) -> CancelAttempt = { _, _ -> CancelAttempt(true) }) {
        compose.setContent { TextWipeTheme { Surface(Modifier.fillMaxSize()) { Box { Box(Modifier.requiredSizeIn(maxWidth = width.dp, maxHeight = height.dp)) { CountdownScreen(value, true, cancel) {} } } } } }
        compose.mainClock.advanceTimeBy(500); compose.runOnIdle { save(compose.activity.window.decorView, name) }
    }
    private fun inside(text: String, height: Int) { val box = compose.onNodeWithText(text).getUnclippedBoundsInRoot(); assertTrue("$text ends at ${box.bottom}", box.bottom <= height.dp && box.top >= 0.dp) }
    @Test fun theNumberPinAndButtonFitAboveTheKeyboard() { show(360, 400, "countdown-keyboard"); listOf("09", "App PIN", "Cancel command").forEach { inside(it, 400) } }
    @Test @Config(qualifiers = "w740dp-h360dp-land-xhdpi") fun theyFitSideways() { show(740, 170, "countdown-sideways"); listOf("09", "App PIN", "Cancel command").forEach { inside(it, 170) } }
    @Test fun theyFitWithLargeText() { RuntimeEnvironment.setFontScale(1.5f); show(360, 420, "countdown-large"); listOf("09", "App PIN", "Cancel command").forEach { inside(it, 420) } }
    @Test fun aWrongPinSaysWhichPinIsNeededAndWaits() {
        show(360, 400, "countdown-wrong", cancel = { _, _ -> CancelAttempt(false, 4) })
        compose.onNodeWithText("App PIN").assertIsFocused().performTextInput("730264"); compose.onNodeWithText("App PIN").performImeAction()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("not the one in the text", substring = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Try again in", substring = true).assertIsNotEnabled()
    }
}

/** Five tab names on the narrowest phone with the largest text. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w320dp-h640dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LargeTextTest {
    @get:Rule val compose = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    @Test fun tabNamesStayOnOneLine() {
        RuntimeEnvironment.setFontScale(2f)
        compose.setContent { TextWipeTheme { Surface(Modifier.fillMaxSize()) { Column { Dashboard(emptyList<uk.jj.textwipe.platform.AccessItem>().plus(uk.jj.textwipe.platform.AccessItem("sms", "Receive SMS", "x", "x", true)), {}, {}, {}, engineEnabled = true, testMode = false, readyForWipe = true) } ; Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.BottomCenter) { TextWipeNavigationBar(1) {} } } } }
        compose.mainClock.advanceTimeBy(500); compose.runOnIdle { save(compose.activity.window.decorView, "large-text") }
        val boxes = listOf("Overview", "Commands", "History", "Access", "Settings").map { compose.onNodeWithText(it, useUnmergedTree = true).getUnclippedBoundsInRoot() }
        boxes.forEach { assertTrue("height ${it.bottom - it.top}", it.bottom - it.top < 26.dp) }
        boxes.zipWithNext { a, b -> assertTrue("${a.right} meets ${b.left}", a.right <= b.left) }
        compose.onNodeWithText("ARMED").assertExists()
    }
}
