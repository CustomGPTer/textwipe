// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey

/** Keyed fingerprints distinguish corrected PINs without saving a PIN or a guessable PIN digest. */
object MessageFingerprint {
    private const val ALIAS = "textwipe.message-fingerprint.v1"
    @Synchronized fun of(base: String, pin: String): String {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val key = (store.getKey(ALIAS, null) as? SecretKey) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN).setDigests(KeyProperties.DIGEST_SHA256).build())
        }.generateKey()
        return Mac.getInstance("HmacSHA256").run {
            init(key); doFinal("$base\u0000$pin".toByteArray()).joinToString("") { "%02x".format(it) }
        }
    }
}
