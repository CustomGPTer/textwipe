// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Run on a fresh install or after clearing app storage. */
@RunWith(AndroidJUnit4::class)
class StageOneTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    @Test fun firstLaunchExplainsStageBoundaryBeforeSetup() {
        compose.onNodeWithText("Set up TextWipe").assertIsDisplayed().performClick()
        compose.onNodeWithText("Powerful protection.\nClear boundaries.").assertIsDisplayed()
    }
}
