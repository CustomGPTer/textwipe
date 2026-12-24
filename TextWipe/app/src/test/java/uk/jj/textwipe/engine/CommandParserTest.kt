// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.engine

import org.junit.Assert.*
import org.junit.Test

class CommandParserTest {
    @Test fun commandsAreCaseInsensitiveAndWholeMessagesOnly() {
        Command.entries.forEach { command -> assertEquals(command, CommandParser.parse("  ${command.name.lowercase()} 4821  ")?.command) }
        listOf("please WIPE 4821", "WIPE 4821 now", "WIPE\n4821", "WIPE 123", "WIPE １２３４", "WIPE 1234567890123", "RESET", "WIPE 4821\nLOCK 4821").forEach { assertNull(it, CommandParser.parse(it)) }
    }
    @Test fun pinDoesNotAppearInPrintableCommandOrFingerprint() {
        val parsed = requireNotNull(CommandParser.parse("WIPE 4821"))
        assertFalse(parsed.toString().contains("4821"))
        val a = CommandParser.fingerprint("SMS", "+447700900123", 1000, parsed.command)
        assertEquals(64, a.length)
        assertEquals(a, CommandParser.fingerprint("SMS", "+447700900123", 1000, Command.WIPE))
        assertNotEquals(a, CommandParser.fingerprint("SMS", "+447700900123", 1001, Command.WIPE))
    }
    @Test fun remoteLockoutAndReplayCacheAreSeparateAndBounded() {
        var guard = RemoteGuard()
        val stranger = SenderKey.of("+447700900987"); val owner = SenderKey.of("+447700900123")
        repeat(3) { guard = guard.failed(stranger, 1000L) }
        assertTrue(guard.blockedUntil(stranger, 1001, null) > 1001)
        assertEquals("one stranger must not lock out the owner", 0L, guard.blockedUntil(owner, 1001, null))
        assertEquals(1, guard.lockedSenders(1001))
        assertEquals(0L, guard.success(stranger).blockedUntil(stranger, 1001, null))
        repeat(400) { guard = guard.remember("$it") }
        assertEquals(256, guard.fingerprints.size)
        assertTrue("399" in guard.fingerprints)
        assertFalse("0" in guard.fingerprints)
    }
    @Test fun guessingFromManyNumbersIsSlowedWithoutShuttingOutKnownSenders() {
        var guard = RemoteGuard().success(SenderKey.of("+447700900123"))
        repeat(10) { guard = guard.failed(SenderKey.of("+4477009100%02d".format(it)), 5_000L + it) }
        val now = 6_000L
        assertTrue(guard.blockedUntil(SenderKey.of("+447700920000"), now, null) > now)
        assertEquals(0L, guard.blockedUntil(SenderKey.of("07700900123"), now, null))
        assertEquals(0L, guard.blockedUntil(SenderKey.of("+447700900555"), now, SenderKey.of("07700 900555")))
        assertEquals("the limit eases after an hour", 0L, guard.blockedUntil(SenderKey.of("+447700920000"), 5_000L + RemoteGuard.HOUR, null))
    }
    @Test fun oneNumberWrittenTwoWaysIsOneSender() {
        assertEquals(SenderKey.of("+447700900123"), SenderKey.of("07700 900123"))
        assertNotEquals(SenderKey.of("+447700900123"), SenderKey.of("+447700900124"))
        assertNotEquals(SenderKey.of("Mum"), SenderKey.of("Dad"))
    }
    @Test fun everyPreviewStatesAReadOnlyStageBoundary() {
        Command.entries.forEach { assertTrue(PreviewSteps.forCommand(it).isNotEmpty()) }
        assertTrue(PreviewSteps.forCommand(Command.RESET).any { it.contains("Device Owner") })
    }
}
