// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.security

import android.app.Application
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

/**
 * A single authenticated envelope. PINs are salted hashes, never recoverable text.
 *
 * There are two PINs. The command PIN is sent in texts, so anyone holding the phone may see it.
 * The app PIN is never texted: it opens TextWipe, changes settings and cancels a warning.
 */
class SecureSettings private constructor(private val context: Application) {
    companion object {
        @Volatile private var instance: SecureSettings? = null
        fun get(context: Context): SecureSettings = instance ?: synchronized(this) {
            instance ?: SecureSettings(context.applicationContext as Application).also { instance = it }
        }
        /** A command PIN is accepted from any number, so new ones need at least six digits. */
        const val COMMAND_PIN_MIN = 6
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
    private fun save(next: JSONObject): Boolean {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val sealed = encode(cipher.doFinal(next.toString().toByteArray(Charsets.UTF_8)))
        val iv = encode(cipher.iv)
        fun commit() = prefs.edit().putString("sealed", sealed).putString("iv", iv).commit()
        // A failed commit is usually full storage. Give up the reserve and try once more.
        return commit() || StorageReserve.release(context) && commit()
    }
    @Synchronized private fun update(block: (JSONObject) -> Unit) {
        val next = JSONObject(data.toString())
        block(next)
        check(save(next)) { "Could not save. Free some storage space and try again." }
        data = next
    }
    /**
     * For counters and records that must not stop an authenticated action. The new values always
     * apply for as long as TextWipe is running, even if they cannot be written to storage.
     */
    @Synchronized private fun updateRunning(block: (JSONObject) -> Unit): Boolean {
        val next = JSONObject(data.toString())
        block(next)
        val saved = runCatching { save(next) }.getOrDefault(false)
        data = next
        return saved
    }
    val configured get() = data.has("pinHash")
    val onboarded get() = data.optBoolean("onboarded", false)
    /** False after an update from a version that had one PIN for everything. */
    val hasAppPin get() = data.has("appPinHash")
    private fun putPin(target: JSONObject, app: Boolean, pin: String) {
        val salt = PinSecurity.salt()
        target.put(if (app) "appSalt" else "salt", encode(salt)); target.put(if (app) "appPinHash" else "pinHash", encode(PinSecurity.derive(pin, salt)))
    }
    fun finishOnboarding(appPin: String, commandPin: String) {
        require(PinSecurity.valid(appPin) && PinSecurity.valid(commandPin) && appPin != commandPin)
        update {
            putPin(it, true, appPin); putPin(it, false, commandPin)
            it.put("onboarded", true); it.put("consentVersion", 1); it.put("failures", 0); it.put("until", 0L)
        }
    }
    /** Changes the PIN sent in texts. Input pauses and nothing stays armed. */
    fun setCommandPin(pin: String) {
        require(PinSecurity.valid(pin))
        update {
            putPin(it, false, pin)
            it.put("pinEpoch", it.optLong("pinEpoch") + 1); it.put("engineEnabled", false); it.put("testMode", true); it.put("liveWipeConsent", false); it.put("resetConsent", false)
        }
    }
    /** Changes the private PIN. Commands stay as they are. */
    fun setAppPin(pin: String) {
        require(PinSecurity.valid(pin))
        update { putPin(it, true, pin); it.put("failures", 0); it.put("until", 0L) }
    }
    val attempts get() = AttemptState(data.optInt("failures"), data.optLong("until"))
    private fun matches(pin: String, salt: String, hash: String): Boolean {
        val now = data
        return now.has(hash) && PinSecurity.matches(pin, decode(now.getString(salt)), decode(now.getString(hash)))
    }
    /** The PIN sent in a text. */
    fun verifyCommandPin(pin: String): Boolean = matches(pin, "salt", "pinHash")
    /** The private PIN. Until one is chosen after an update, the old single PIN is accepted. */
    fun verifyAppPin(pin: String): Boolean = if (hasAppPin) matches(pin, "appSalt", "appPinHash") else verifyCommandPin(pin)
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
    /** RESET never stays armed across an update. */
    fun disarmResetAfterUpdate(versionCode: Int) {
        if (data.optInt("versionCode") != versionCode) updateRunning { it.put("versionCode", versionCode); it.put("resetConsent", false) }
    }
    fun updateControls(enabled: Boolean, test: Boolean) = update {
        it.put("engineEnabled", enabled); it.put("testMode", test)
        if (enabled) it.put("enabledSince", System.currentTimeMillis().toString())
        it.put("liveWipeConsent", enabled && !test)
        if (!enabled || test) it.put("resetConsent", false)
    }
    fun saveRoots(value: String) = update {
        it.put("wipeRoots", value); it.put("engineEnabled", false)
        it.put("testMode", true); it.put("liveWipeConsent", false); it.put("resetConsent", false)
    }
    /** Checks the app PIN and counts failures. Three failures lock PIN access for one hour. */
    fun authenticate(pin: String, now: Long = System.currentTimeMillis()): Boolean {
        if (!configured || attempts.blocked(now)) return false
        val ok = verifyAppPin(pin)
        synchronized(this) {
            val current = attempts
            if (current.blocked(now)) return false
            val next = if (ok) AttemptState() else current.failed(now)
            if (next != current) updateRunning { it.put("failures", next.failures); it.put("until", next.until) }
        }
        return ok
    }
    fun bool(key: String, default: Boolean = false) = data.optBoolean(key, default)
    fun text(key: String, default: String = "") = data.optString(key, default)
    fun put(key: String, value: Boolean) = update { it.put(key, value) }
    fun put(key: String, value: String) = update { it.put(key, value) }
    fun putRunning(key: String, value: String) = updateRunning { it.put(key, value) }
}
