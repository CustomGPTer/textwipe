// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.platform

import android.app.admin.DeviceAdminReceiver
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.UserManager
import uk.jj.textwipe.R
import uk.jj.textwipe.engine.Command
import uk.jj.textwipe.engine.CommandRepository
import uk.jj.textwipe.security.StorageReserve
import kotlin.concurrent.thread

class TextWipeAdmin : DeviceAdminReceiver() {
    override fun onDisableRequested(context: Context, intent: Intent): CharSequence = context.getString(R.string.admin_warning)
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val locked = intent.action == Intent.ACTION_LOCKED_BOOT_COMPLETED
        if (!locked && intent.action !in setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED)) return
        val pending = goAsync()
        thread(name = "TextWipe start") {
            try { if (locked) BootCheckpoint.notifyBeforeUnlock(context) else resume(context) }
            catch (_: Exception) { /* Unreadable state never runs anything. */ }
            finally { pending?.finish() }
        }
    }
    companion object {
        /** Continues a request that a restart interrupted. WIPE and RESET begin again with a full warning. */
        fun resume(context: Context) {
            // Credential-encrypted settings are available only after the first unlock.
            if (!context.getSystemService(UserManager::class.java).isUserUnlocked) return
            BootCheckpoint.clearReminder(context)
            StorageReserve.prepare(context)
            val repo = CommandRepository.get(context)
            val job = repo.job.value?.takeIf { it.active } ?: return
            if (job.command == Command.RING && System.currentTimeMillis() - job.created !in 0 until 5 * 60_000L) {
                repo.retire(job.id, "The five-minute limit passed while the phone was off.")
                AlarmAudio.restoreLevel(context, job.oldVolume)
            } else WipeScheduler.launch(context, job.id)
        }
    }
}
