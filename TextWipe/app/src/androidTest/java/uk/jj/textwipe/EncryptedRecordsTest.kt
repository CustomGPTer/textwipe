// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import android.content.Context
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import uk.jj.textwipe.security.EncryptedJsonFile
import uk.jj.textwipe.security.MessageFingerprint
import java.io.File
import java.security.KeyStore
import java.util.UUID

/** Device-only checks: run on a fresh debug installation, never a live armed phone. */
@RunWith(AndroidJUnit4::class)
class EncryptedRecordsTest {
    @Test fun encryptedRecordsRoundTripAndRejectModifiedCiphertext() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "record-test-${UUID.randomUUID()}.bin"
        val alias = "textwipe.test.${UUID.randomUUID()}"
        val record = EncryptedJsonFile(context, name, alias)
        try {
            record.write(JSONObject().put("value", "private-record-example"))
            assertEquals("private-record-example", record.read().getString("value"))
            val file = File(context.noBackupFilesDir, name)
            val encrypted = file.readBytes()
            assertFalse(String(encrypted, Charsets.ISO_8859_1).contains("private-record-example"))
            encrypted[encrypted.lastIndex] = (encrypted.last().toInt() xor 1).toByte()
            file.writeBytes(encrypted)
            assertThrows(Exception::class.java) { record.read() }
        } finally {
            record.delete()
            KeyStore.getInstance("AndroidKeyStore").apply { load(null); deleteEntry(alias) }
        }
    }
    @Test fun correctedPinHasDifferentUnforgeableDeliveryFingerprint() {
        val first = MessageFingerprint.of("same-sender-and-second", "4821")
        assertEquals(first, MessageFingerprint.of("same-sender-and-second", "4821"))
        assertNotEquals(first, MessageFingerprint.of("same-sender-and-second", "4822"))
    }
}
