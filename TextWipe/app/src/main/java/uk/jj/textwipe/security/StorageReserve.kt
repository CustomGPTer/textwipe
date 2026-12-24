// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.security

import android.annotation.SuppressLint
import android.content.Context
import java.io.File
import java.security.SecureRandom

/**
 * A few megabytes held back so that commands can still be saved when the phone's storage is full.
 * If a save fails, the reserve is given up and the save is tried once more.
 */
object StorageReserve {
    private const val SIZE = 3 * 1024 * 1024
    private const val SPARE = 64L * 1024 * 1024
    private fun file(context: Context) = File(context.noBackupFilesDir, "reserve.bin")
    fun release(context: Context): Boolean = runCatching { file(context).let { it.exists() && it.delete() } }.getOrDefault(false)
    /** Call away from the main thread. Random bytes, so the space is really taken. */
    @SuppressLint("UsableSpace") // Only space that is free already counts. Nothing is cleared to make room.
    @Synchronized fun prepare(context: Context) {
        runCatching {
            val file = file(context)
            if (file.length() >= SIZE || context.noBackupFilesDir.usableSpace < SPARE) return
            val block = ByteArray(64 * 1024)
            val random = SecureRandom()
            file.outputStream().use { out -> repeat(SIZE / block.size) { random.nextBytes(block); out.write(block) }; out.fd.sync() }
        }
    }
}
