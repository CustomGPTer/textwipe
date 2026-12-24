// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import org.json.JSONObject
import java.io.File
import java.io.ByteArrayOutputStream
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Authenticated, bounded, atomic records. Corruption is an error, never an empty log. */
class EncryptedJsonFile(private val context: Context, name: String, private val alias: String, private val limit: Int = 16 * 1024 * 1024) {
    private val file = AtomicFile(File(context.noBackupFilesDir, name))
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    @Synchronized fun read(): JSONObject {
        if (!file.baseFile.exists() && !File(file.baseFile.path + ".bak").exists()) return JSONObject()
        val bytes = file.openRead().use { stream ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val count = stream.read(buffer, 0, minOf(buffer.size, limit + 1 - output.size()))
                if (count < 0) break
                output.write(buffer, 0, count)
                check(output.size() <= limit) { "Encrypted record exceeds its size limit" }
            }
            val value = output.toByteArray()
            check(value.size <= limit) { "Encrypted record exceeds its size limit" }; value
        }
        check(bytes.size >= 32 && bytes.copyOfRange(0, 4).contentEquals(byteArrayOf(84, 87, 50, 0))) { "Invalid encrypted record" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOfRange(4, 16)))
        cipher.updateAAD(alias.toByteArray())
        return JSONObject(String(cipher.doFinal(bytes, 16, bytes.size - 16), Charsets.UTF_8))
    }
    /**
     * For records the app can work without. One that cannot be read is moved aside, not deleted,
     * and an empty record is used, so a damaged log never stops commands.
     */
    @Synchronized fun readOrSetAside(): Pair<JSONObject, Boolean> = try { read() to false } catch (_: Exception) {
        val aside = File(file.baseFile.path + ".damaged")
        runCatching { aside.delete(); file.baseFile.renameTo(aside) }
        file.delete()
        JSONObject() to true
    }
    @Synchronized fun write(value: JSONObject) {
        val plain = value.toString().toByteArray(Charsets.UTF_8)
        check(plain.size + 32 <= limit) { "Encrypted record exceeds its size limit" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()); updateAAD(alias.toByteArray()) }
        val encrypted = cipher.doFinal(plain)
        try { store(cipher.iv, encrypted) } catch (error: Exception) {
            // Storage may be full. Give up the reserve and try once more.
            if (!StorageReserve.release(context)) throw error
            store(cipher.iv, encrypted)
        }
    }
    private fun store(iv: ByteArray, encrypted: ByteArray) {
        val stream = file.startWrite()
        try {
            stream.write(byteArrayOf(84, 87, 50, 0)); stream.write(iv); stream.write(encrypted)
            file.finishWrite(stream)
        } catch (error: Exception) { file.failWrite(stream); throw error }
    }
    @Synchronized fun delete() = file.delete()
    /** Delete the record, or revoke its key so an old pending action cannot revive. */
    @Synchronized fun discardSafely(): Boolean {
        file.delete()
        if (!file.baseFile.exists() && !File(file.baseFile.path + ".bak").exists()) return true
        return runCatching {
            KeyStore.getInstance("AndroidKeyStore").apply { load(null); deleteEntry(alias) }.containsAlias(alias).not()
        }.getOrDefault(false)
    }
}
