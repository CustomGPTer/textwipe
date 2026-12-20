// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.security

import org.junit.Assert.*
import org.junit.Test

class PinSecurityTest {
    @Test fun pinMustBeAsciiDigitsAndHaveBoundedLength() {
        assertTrue(PinSecurity.valid("4821"))
        assertTrue(PinSecurity.valid("123456789012"))
        listOf("", "123", "1234567890123", "123a", "１２３４", "12 34").forEach { assertFalse(PinSecurity.valid(it)) }
    }
    @Test fun saltedHashVerifiesOnlyCorrectPin() {
        val salt = PinSecurity.salt()
        val hash = PinSecurity.derive("4821", salt)
        assertTrue(PinSecurity.matches("4821", salt, hash))
        assertFalse(PinSecurity.matches("4822", salt, hash))
        assertFalse(PinSecurity.derive("4821", PinSecurity.salt()).contentEquals(hash))
        assertEquals(32, hash.size)
    }
    @Test fun thirdFailureBlocksForExactlyOneHour() {
        val start = 1000L
        val first = AttemptState().failed(start)
        val second = first.failed(start + 1)
        val third = second.failed(start + 2)
        assertFalse(second.blocked(start + 1))
        assertTrue(third.blocked(start + 2))
        assertEquals(start + 2 + 3_600_000L, third.until)
        assertEquals(third, third.failed(start + 10))
        assertFalse(third.blocked(third.until))
        assertEquals(AttemptState(1, 0L), third.failed(third.until))
    }
    @Test fun remainingSecondsRoundsUpAndNeverGoesNegative() {
        val state = AttemptState(until = 2000L)
        assertEquals(1L, state.remainingSeconds(1999L))
        assertEquals(0L, state.remainingSeconds(2001L))
    }
}
