// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.security

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uk.jj.textwipe.testing.TestApp

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TwoPinTest {
    @Test fun eachPinDoesOnlyItsOwnJob() {
        val settings = TestApp.ready().settings
        assertTrue(settings.authenticate(TestApp.APP_PIN)); assertFalse(settings.authenticate(TestApp.COMMAND_PIN))
        assertTrue(settings.verifyCommandPin(TestApp.COMMAND_PIN)); assertFalse(settings.verifyCommandPin(TestApp.APP_PIN))
        assertThrows(IllegalArgumentException::class.java) { settings.finishOnboarding("482196", "482196") }
    }
    @Test fun anUpdatedPhoneKeepsItsOldPinUntilAnAppPinIsChosen() {
        val settings = TestApp.ready().settings
        // As 1.0.4 left it: one PIN, stored as salt and pinHash.
        val salt = PinSecurity.salt(); val encode = { bytes: ByteArray -> android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP) }
        val field = SecureSettings::class.java.getDeclaredField("data").apply { isAccessible = true }
        (field.get(settings) as org.json.JSONObject).apply { remove("appSalt"); remove("appPinHash"); put("salt", encode(salt)); put("pinHash", encode(PinSecurity.derive("1234", salt))) }
        settings.put("schema3", true)
        val updated = TestApp.restart().settings
        assertFalse(updated.hasAppPin); assertTrue(updated.authenticate("1234")); assertTrue(updated.verifyCommandPin("1234")); assertTrue("commands stay live", updated.bool("engineEnabled"))
        updated.setAppPin("9071")
        assertTrue(updated.hasAppPin); assertTrue(updated.authenticate("9071")); assertFalse(updated.verifyAppPin("1234")); assertTrue(updated.verifyCommandPin("1234"))
    }
    @Test fun aNewCommandPinPausesInputAndLeavesTheAppPin() {
        val repo = TestApp.ready(); repo.changeCommandPin("905511")
        assertFalse(repo.settings.bool("engineEnabled")); assertTrue(repo.settings.authenticate(TestApp.APP_PIN)); assertTrue(repo.settings.verifyCommandPin("905511")); assertFalse(repo.settings.verifyCommandPin(TestApp.COMMAND_PIN))
    }
    @Test fun fullStorageDoesNotLockTheOwnerOut() {
        val settings = TestApp.ready().settings; TestApp.fillStorage()
        try {
            assertFalse(settings.authenticate("0000")); assertEquals(1, settings.attempts.failures)
            assertTrue(settings.authenticate(TestApp.APP_PIN))
            assertThrows(IllegalStateException::class.java) { settings.put("theme", "light") }
        } finally { TestApp.freeStorage() }
    }
    @Test fun aReserveIsHeldBackForFullStorage() {
        TestApp.ready(); val app = TestApp.app
        StorageReserve.prepare(app)
        val file = java.io.File(app.noBackupFilesDir, "reserve.bin")
        assertEquals(3L * 1024 * 1024, file.length()); assertTrue(StorageReserve.release(app)); assertFalse(file.exists()); assertFalse(StorageReserve.release(app))
    }
}
