// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.engine

import org.junit.Assert.*
import org.junit.Test

class ActionPolicyTest {
    @Test fun normalSmsReplyNumbersArePreservedAndFormattingIsRemoved() {
        assertEquals("+447700900123", ReplyAddress.fromSms("+44 (7700) 900-123"))
        assertEquals("07700900123", ReplyAddress.fromSms("07700900123"))
    }
    @Test fun displayNamesShortCodesAndAddressInjectionCannotBecomeReplyDestinations() {
        listOf("Jonathan", "12345", "+447700900123;body=RESET", "++447700900123", "447700900123\n", "1234567890123456", "tel:+447700900123").forEach { assertNull(it, ReplyAddress.fromSms(it)) }
    }
    @Test fun notificationReplyRequiresAnExplicitTelPersonUri() {
        assertEquals("+447700900123", ReplyAddress.fromPerson("tel:+447700900123"))
        listOf(null, "+447700900123", "mailto:jon@example.com", "https://example.com/+447700900123", "tel:Jonathan", "tel:%2B447700900123").forEach { assertNull(ReplyAddress.fromPerson(it)) }
    }
    @Test fun modernOrdinaryAdminCannotSelectFactoryReset() {
        listOf(34, 35, 36).forEach { assertEquals(ResetRoute.UNAVAILABLE, ResetPolicy.route(it, true, true, true, false)) }
    }
    @Test fun modernDeviceOwnerStillNeedsActiveWipePolicy() {
        assertEquals(ResetRoute.DEVICE_OWNER, ResetPolicy.route(36, true, true, true, true))
        assertEquals(ResetRoute.UNAVAILABLE, ResetPolicy.route(36, true, true, false, true))
        assertEquals(ResetRoute.UNAVAILABLE, ResetPolicy.route(36, true, false, true, true))
    }
    @Test fun olderPrimaryUserHasALegacyRouteButAProfileDoesNot() {
        listOf(29, 30, 31, 32, 33).forEach {
            assertEquals(ResetRoute.LEGACY_PRIMARY, ResetPolicy.route(it, true, true, true, false))
            assertEquals(ResetRoute.UNAVAILABLE, ResetPolicy.route(it, false, true, true, false))
        }
    }
    @Test fun missingAdminOrWipePolicyAlwaysFailsClosed() {
        assertEquals(ResetRoute.UNAVAILABLE, ResetPolicy.route(29, true, false, true, false))
        assertEquals(ResetRoute.UNAVAILABLE, ResetPolicy.route(33, true, true, false, true))
    }
    @Test fun multipartSmsNeedsEveryPartAcknowledged() {
        val parts = SmsParts(3)
        assertFalse(parts.accept(2, true)); assertFalse(parts.succeeded())
        assertFalse(parts.accept(0, true)); assertFalse(parts.succeeded())
        assertTrue(parts.accept(1, true)); assertTrue(parts.succeeded())
    }
    @Test fun duplicateAcknowledgementsCannotHideAMissingPart() {
        val parts = SmsParts(2)
        repeat(4) { assertFalse(parts.accept(0, true)) }
        assertFalse(parts.succeeded())
        assertFalse(parts.accept(9, true)); assertFalse(parts.accept(-1, true))
        assertFalse(parts.succeeded())
    }
    @Test fun failureCannotBeOverwrittenByADuplicateSuccess() {
        val parts = SmsParts(2)
        assertFalse(parts.accept(0, false)); assertFalse(parts.accept(0, true))
        assertTrue(parts.accept(1, true)); assertFalse(parts.succeeded())
    }
    @Test fun cachedGpsMustBeRecentFiniteAccurateAndNotMocked() {
        assertTrue(GpsPolicy.usable(120_000, 2000f, 90.0, -180.0, false))
        assertFalse(GpsPolicy.usable(120_001, 5f, 53.0, -2.0, false))
        assertFalse(GpsPolicy.usable(-1, 5f, 53.0, -2.0, false))
        assertFalse(GpsPolicy.usable(0, 2001f, 53.0, -2.0, false))
        assertFalse(GpsPolicy.usable(0, Float.NaN, 53.0, -2.0, false))
        assertFalse(GpsPolicy.usable(0, 5f, Double.NaN, -2.0, false))
        assertFalse(GpsPolicy.usable(0, 5f, 91.0, -2.0, false))
        assertFalse(GpsPolicy.usable(0, 5f, 53.0, 181.0, false))
        assertFalse(GpsPolicy.usable(0, 5f, 53.0, -2.0, true))
    }
    @Test fun resetPreviewDisclosesManagementRadioAndStorageRequirements() {
        val text = PreviewSteps.forCommand(Command.RESET).joinToString(" ")
        listOf("Device Owner", "15-second", "radio acknowledgement", "adopted", "Google account").forEach { assertTrue(it, text.contains(it)) }
    }
}
