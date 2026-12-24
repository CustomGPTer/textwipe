// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.ui

import android.Manifest
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Environment
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import org.json.JSONArray
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import uk.jj.textwipe.MainActivity
import uk.jj.textwipe.engine.*
import uk.jj.textwipe.security.SecureSettings
import uk.jj.textwipe.testing.FakeAndroidKeyStore
import java.io.File

private fun resetSingletons() {
    listOf(CommandRepository::class.java, SecureSettings::class.java).forEach { type ->
        val companion = type.declaredFields.first { it.name == "instance" }
        companion.isAccessible = true; companion.set(null, null)
    }
}

private fun shot(view: android.view.View, name: String) {
    val dir = File(System.getProperty("textwipe.shots") ?: "build/shots").apply { mkdirs() }
    val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
    view.draw(Canvas(bitmap))
    File(dir, "$name.png").outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
}

/** 1.0.2 regression: the folder chooser crashed when a chosen folder also appeared in the folder browser. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FolderChooserRegressionTest {
    init { uk.jj.textwipe.MainActivity.openingOff = true }
    @get:Rule val compose = createComposeRule()
    @Before fun setUp() { FakeAndroidKeyStore.install(); resetSingletons() }

    /** The folder list loads in the background, so keep trying until the row exists. */
    private fun scrollTo(text: String) = compose.waitUntil(15_000) {
        runCatching { compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text)) }.isSuccess
    }

    @Test fun chosenFolderCanBeBrowsedWithoutCrashing() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Environment.getExternalStorageDirectory().mkdirs()
        val repo = CommandRepository.get(app)
        // Use the first storage volume exactly as the folder browser lists it.
        val volume = repo.volumes().first()
        val dcim = File(volume, "DCIM").apply { mkdirs() }.canonicalFile
        File(volume, "Documents").mkdirs()
        repo.settings.saveRoots(JSONArray(listOf(dcim.path)).toString())
        compose.setContent { TextWipeTheme { Surface(Modifier.fillMaxSize()) { FolderSelectionScreen(repo) {} } } }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Selected · 1").fetchSemanticsNodes().isNotEmpty() }
        compose.mainClock.advanceTimeBy(1_000); compose.waitForIdle()
        // Opening the storage volume lists DCIM, which is also in the chosen list: 1.0.1 threw
        // "Key ... was already used" here and closed the app.
        scrollTo(volume.name)
        compose.onAllNodesWithText(volume.name).onLast().performClick()
        compose.mainClock.advanceTimeBy(1_000); compose.waitForIdle()
        scrollTo("Documents")
        scrollTo("DCIM")
        compose.onAllNodesWithText("DCIM").assertCountEquals(1)
    }
}

/** Real app screens drawn with made-up history, for the website. Run with -Dtextwipe.shots=<folder>. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppScreensTest {
    init { uk.jj.textwipe.MainActivity.openingOff = true }
    @get:Rule val compose = createEmptyComposeRule()
    private val pin = "482915"
    private lateinit var scenario: ActivityScenario<MainActivity>

    @Before fun setUp() {
        FakeAndroidKeyStore.install(); resetSingletons()
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).grantPermissions(Manifest.permission.RECEIVE_SMS, Manifest.permission.SEND_SMS, Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_BACKGROUND_LOCATION, Manifest.permission.POST_NOTIFICATIONS)
        val repo = CommandRepository.get(app)
        repo.settings.finishOnboarding(pin, "730264")
        val volume = Environment.getExternalStorageDirectory().apply { mkdirs() }.canonicalFile
        val roots = listOf("DCIM", "Download", "Documents").map { File(volume, it).apply { mkdirs() }.canonicalFile.path }
        repo.settings.saveRoots(JSONArray(roots).toString())
        repo.settings.put("trustedContact", "+447700900123")
        repo.record("WIPE", "LOCAL PREVIEW", "Owner", "DRY RUN", "DRY RUN ONLY. Snapshot: 248 files.")
        repo.record("LOCATE", "SMS", "+447700900123", "DRY RUN", "Test mode: no GPS or SMS.")
        repo.record("LOCK", "SMS", "+447700900987", "WRONG PIN", "Incorrect PIN. Message content and PIN were not saved.")
        repo.record("RING", "SMS", "+447700900123", "DRY RUN", "Test mode: no alarm.")
        repo.record("LOCK", "SMS", "+447700900123", "DRY RUN", "Test mode: the screen was not locked.")
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }
    @org.junit.After fun tearDown() { scenario.close() }

    private fun capture(name: String) {
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
        scenario.onActivity { shot(it.window.decorView, name) }
    }

    @Test fun screens() {
        runCatching { compose.waitUntil(10_000) { compose.onAllNodesWithText("Unlock TextWipe").fetchSemanticsNodes().isNotEmpty() } }.onFailure { println(runCatching { compose.onRoot(useUnmergedTree = true).printToString() }.getOrElse { e -> "no root: $e" }); throw it }
        capture("20_unlock")
        compose.onNodeWithText("Your app PIN").performTextInput(pin)
        compose.onNodeWithText("Unlock TextWipe").performClick()
        compose.waitUntil(30_000) { compose.onAllNodesWithText("Permission readiness").fetchSemanticsNodes().isNotEmpty() }
        capture("10_overview")
        compose.onNodeWithText("Commands").performClick(); capture("30_commands")
        compose.onNodeWithText("History").performClick(); capture("40_history")
        compose.onNodeWithText("Access").performClick(); capture("50_access")
        compose.onAllNodesWithText("Settings").onLast().performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("MAKE IT YOURS").fetchSemanticsNodes().isNotEmpty() }
        capture("60_settings")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Developed by Jonathan Jackson ©"))
        capture("61_settings_about")
        compose.onNodeWithText("hello@torusapps.com").assertExists()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OpeningScreenTest {
    @get:Rule val compose = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    @Test fun opening() {
        compose.setContent { TextWipeTheme { Surface(Modifier.fillMaxSize()) { WelcomeScreen {} } } }
        compose.onNodeWithText("Privacy by design").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(2_000)
        compose.runOnIdle { shot(compose.activity.window.decorView, "00_opening") }
    }
}
