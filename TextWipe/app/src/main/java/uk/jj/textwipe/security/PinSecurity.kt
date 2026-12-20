// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.security

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

object PinSecurity {
    const val ITERATIONS = 210_000
    fun valid(pin: String): Boolean = pin.length in 4..12 && pin.all { it in '0'..'9' }
    fun salt(): ByteArray = ByteArray(32).also { SecureRandom().nextBytes(it) }
    fun derive(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, ITERATIONS, 256)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded }
        finally { spec.clearPassword() }
    }
    fun matches(pin: String, salt: ByteArray, expected: ByteArray): Boolean =
        valid(pin) && MessageDigest.isEqual(derive(pin, salt), expected)
}

data class AttemptState(val failures: Int = 0, val until: Long = 0L) {
    fun blocked(now: Long): Boolean = now < until
    fun remainingSeconds(now: Long): Long = ((until - now + 999) / 1000).coerceAtLeast(0)
    fun failed(now: Long): AttemptState {
        if (blocked(now)) return this
        val count = if (until != 0L) 1 else failures + 1
        return if (count >= 3) AttemptState(0, now + 3_600_000L) else AttemptState(count, 0)
    }
}
