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
        repeat(3) { guard = guard.failed(1000L) }
        assertTrue(guard.attempts.blocked(1001))
        assertFalse(guard.success().attempts.blocked(1001))
        repeat(400) { guard = guard.remember("$it") }
        assertEquals(256, guard.fingerprints.size)
        assertTrue("399" in guard.fingerprints)
        assertFalse("0" in guard.fingerprints)
    }
    @Test fun everyPreviewStatesAReadOnlyStageBoundary() {
        Command.entries.forEach { assertTrue(PreviewSteps.forCommand(it).isNotEmpty()) }
        assertTrue(PreviewSteps.forCommand(Command.RESET).any { it.contains("Device Owner") })
    }
}
