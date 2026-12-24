// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/** CryptoObject requires a fresh strong biometric to use the per-use key. */
class BiometricGate(private val activity: FragmentActivity) {
    private val alias = "textwipe.biometric.v1"
    fun available() = BiometricManager.from(activity).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS
    fun invalidate() {
        KeyStore.getInstance("AndroidKeyStore").apply { load(null); if (containsAlias(alias)) deleteEntry(alias) }
    }
    fun authenticate(enroll: Boolean, success: () -> Unit, error: (String) -> Unit) {
        try {
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            val key = if (enroll) {
                invalidate()
                KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
                    init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setUserAuthenticationRequired(true)
                        .setInvalidatedByBiometricEnrollment(true).build())
                }.generateKey()
            } else requireNotNull(store.getKey(alias, null) as? SecretKey)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
            val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    try {
                        requireNotNull(result.cryptoObject?.cipher).doFinal("unlock".toByteArray())
                        success()
                    } catch (_: Exception) { error("Biometric key unavailable. Unlock with your app PIN and enable biometrics again.") }
                }
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    // Choosing Use PIN or closing the prompt is not an error.
                    if (errorCode !in setOf(BiometricPrompt.ERROR_NEGATIVE_BUTTON, BiometricPrompt.ERROR_USER_CANCELED, BiometricPrompt.ERROR_CANCELED)) error(errString.toString())
                }
            })
            prompt.authenticate(BiometricPrompt.PromptInfo.Builder().setTitle(if (enroll) "Enable biometric access" else "Unlock TextWipe")
                .setSubtitle("Use your fingerprint or another strong biometric")
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .setNegativeButtonText("Use PIN").build(), BiometricPrompt.CryptoObject(cipher))
        } catch (_: Exception) { error("Biometric access needs to be set up again. Use your app PIN.") }
    }
}
