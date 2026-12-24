// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import uk.jj.textwipe.platform.AccessItem
import uk.jj.textwipe.engine.*
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VisualSmokeTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private fun capture(name: String) {
        val target = File("build/visual-checks/$name.png").apply { requireNotNull(parentFile).mkdirs() }
        compose.runOnIdle {
            val view = compose.activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            target.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        }
    }
    @Test fun openingDarkAndSetupButton() {
        val began = mutableStateOf(false)
        compose.setContent { TextWipeTheme { Surface(Modifier.fillMaxSize()) { if (began.value) androidx.compose.material3.Text("Setup started") else WelcomeScreen { began.value = true } } } }
        compose.onNodeWithText("Set up TextWipe").assertIsDisplayed()
        capture("opening-dark")
        compose.onNodeWithText("Set up TextWipe").performClick()
        compose.onNodeWithText("Setup started").assertIsDisplayed()
    }
    @Test fun openingLight() {
        compose.setContent { TextWipeTheme("light") { Surface(Modifier.fillMaxSize()) { WelcomeScreen {} } } }
        compose.onNodeWithText("Protection.\nIn a message.").assertIsDisplayed()
        capture("opening-light")
    }
    @Test fun pausedDashboardCannotClaimToBeArmed() {
        val items = listOf(AccessItem("sms", "Receive SMS", "Command delivery · Stage 2", "Consent", false), AccessItem("reply", "Send SMS replies", "Stage 3", "Consent", true))
        compose.setContent { TextWipeTheme { Scaffold(bottomBar = { TextWipeNavigationBar(0) {} }) { padding -> Column(Modifier.padding(padding)) { Dashboard(items, {}, {}, {}) } } } }
        compose.onNodeWithText("INPUT PAUSED").assertIsDisplayed()
        compose.onNodeWithText("Command input is paused. No commands will be accepted.").assertIsDisplayed()
        compose.onNodeWithText("Commands").assertIsDisplayed()
        capture("dashboard-dark")
    }
    @Test fun wipePreviewClearlyStatesNothingChanged() {
        val value = CommandPreview(Command.WIPE, PreviewSteps.forCommand(Command.WIPE), 42, 2_000_000, listOf("DCIM / Camera"))
        compose.setContent { TextWipeTheme { Surface(Modifier.fillMaxSize()) { Column(Modifier.verticalScroll(rememberScrollState())) { PreviewCard(value) } } } }
        compose.onNodeWithText("DRY RUN · NOTHING CHANGED").assertIsDisplayed()
        capture("wipe-preview")
    }
    @Test fun historyLabelsTheOutcomeAndSource() {
        val value = HistoryEntry("sample", 1_795_612_000_000, "WIPE", "SMS", "+447700900123", "DRY RUN", "No files changed")
        compose.setContent { TextWipeTheme { Surface(Modifier.fillMaxSize()) { HistoryCard(value) {} } } }
        compose.onNodeWithText("DRY RUN").assertIsDisplayed()
        capture("history-card")
    }
    @Test fun resetPreviewIsReadOnlyAndDisclosesItsManagementRequirement() {
        val value = CommandPreview(Command.RESET, PreviewSteps.forCommand(Command.RESET))
        compose.setContent { TextWipeTheme { Surface(Modifier.fillMaxSize()) { Column(Modifier.verticalScroll(rememberScrollState())) { PreviewCard(value) } } } }
        compose.onNodeWithText("DRY RUN · NOTHING CHANGED").assertIsDisplayed()
        compose.onNodeWithText("1. ${value.steps.first()}").performScrollTo().assertIsDisplayed()
        capture("reset-preview")
    }
    @Test fun lockedRemoteInputCannotClaimToBeArmed() {
        val items = listOf(AccessItem("sms", "Receive SMS", "Command input", "Consent", true))
        compose.setContent { TextWipeTheme { Surface(Modifier.fillMaxSize()) { Dashboard(items, {}, {}, {}, engineEnabled = true, testMode = false, readyForWipe = true, remoteLocked = true) } } }
        compose.onNodeWithText("INPUT LOCKED").assertIsDisplayed()
        compose.onNodeWithText("Slowed after wrong PINs.").assertIsDisplayed()
    }
}
