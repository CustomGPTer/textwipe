// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.security

import android.content.Context
import android.annotation.SuppressLint
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** A single authenticated envelope. PINs are salted hashes, never recoverable text. */
class SecureSettings private constructor(context: Context) {
    companion object {
        @Volatile private var instance: SecureSettings? = null
        fun get(context: Context): SecureSettings = instance ?: synchronized(this) {
            instance ?: SecureSettings(context.applicationContext).also { instance = it }
        }
    }
    private val prefs = context.getSharedPreferences("vault", Context.MODE_PRIVATE)
    private val alias = "textwipe.settings.v1"
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    private fun encode(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)
    private fun decode(value: String) = Base64.decode(value, Base64.NO_WRAP)
    @Volatile private var data: JSONObject = run {
        val sealed = prefs.getString("sealed", null)
        if (sealed == null) {
            check(!prefs.contains("iv")) { "Settings are incomplete. Clear app storage to set up again." }
            JSONObject()
        } else {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, decode(requireNotNull(prefs.getString("iv", null)))))
            JSONObject(String(cipher.doFinal(decode(sealed)), Charsets.UTF_8))
        }
    }
    // KTX edit(commit=true) returns Unit; retain commit's result to fail closed
    // when credential storage cannot be written.
    @SuppressLint("UseKtx")
    @Synchronized private fun update(block: (JSONObject) -> Unit) {
        val next = JSONObject(data.toString())
        block(next)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val sealed = encode(cipher.doFinal(next.toString().toByteArray(Charsets.UTF_8)))
        check(prefs.edit().putString("sealed", sealed).putString("iv", encode(cipher.iv)).commit()) { "Could not save settings" }
        data = next
    }
    val configured get() = data.has("pinHash")
    val onboarded get() = data.optBoolean("onboarded", false)
    fun finishOnboarding(pin: String) {
        require(PinSecurity.valid(pin))
        val salt = PinSecurity.salt()
        val hash = PinSecurity.derive(pin, salt)
        update { it.put("salt", encode(salt)); it.put("pinHash", encode(hash)); it.put("onboarded", true); it.put("consentVersion", 1); it.put("failures", 0); it.put("until", 0L) }
    }
    fun setPin(pin: String) {
        require(PinSecurity.valid(pin))
        val salt = PinSecurity.salt()
        val hash = PinSecurity.derive(pin, salt)
        update {
            it.put("salt", encode(salt)); it.put("pinHash", encode(hash)); it.put("failures", 0); it.put("until", 0L)
            it.put("pinEpoch", it.optLong("pinEpoch") + 1); it.put("engineEnabled", false); it.put("testMode", true); it.put("liveWipeConsent", false); it.put("resetConsent", false)
        }
    }
    val attempts get() = AttemptState(data.optInt("failures"), data.optLong("until"))
    @Synchronized fun verifyPin(pin: String): Boolean = configured &&
        PinSecurity.matches(pin, decode(data.getString("salt")), decode(data.getString("pinHash")))
    fun migrateStage2() {
        if (data.optInt("schema") < 2) update {
            it.put("schema", 2); it.put("engineEnabled", false); it.put("testMode", true)
            it.put("liveWipeConsent", false); it.put("messageAccess", false)
        }
    }
    fun migrateStage3(): Boolean {
        if (data.optInt("schema") >= 3) return false
        update {
            it.put("schema", 3); it.put("engineEnabled", false); it.put("testMode", true)
            it.put("liveWipeConsent", false); it.put("resetConsent", false); it.put("messageAccess", false)
        }
        return true
    }
    fun updateControls(enabled: Boolean, test: Boolean) = update {
        it.put("engineEnabled", enabled); it.put("testMode", test)
        if (enabled) it.put("enabledSince", System.currentTimeMillis().toString())
        it.put("liveWipeConsent", enabled && !test)
        if (!enabled || test) it.put("resetConsent", false)
    }
    fun saveRoots(value: String) = update {
        it.put("wipeRoots", value); it.put("engineEnabled", false)
        it.put("testMode", true); it.put("liveWipeConsent", false)
    }
    @Synchronized fun authenticate(pin: String, now: Long = System.currentTimeMillis()): Boolean {
        if (!configured || attempts.blocked(now)) return false
        val ok = PinSecurity.matches(pin, decode(data.getString("salt")), decode(data.getString("pinHash")))
        val next = if (ok) AttemptState() else attempts.failed(now)
        update { it.put("failures", next.failures); it.put("until", next.until) }
        return ok
    }
    fun bool(key: String, default: Boolean = false) = data.optBoolean(key, default)
    fun text(key: String, default: String = "") = data.optString(key, default)
    fun put(key: String, value: Boolean) = update { it.put(key, value) }
    fun put(key: String, value: String) = update { it.put(key, value) }
    fun markBoot() = update { it.put("lastBoot", System.currentTimeMillis().toString()) }
}
