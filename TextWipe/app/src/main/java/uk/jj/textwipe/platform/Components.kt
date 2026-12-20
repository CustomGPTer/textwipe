// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.platform

import android.app.admin.DeviceAdminReceiver
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import uk.jj.textwipe.R
import uk.jj.textwipe.security.SecureSettings

class TextWipeAdmin : DeviceAdminReceiver() {
    override fun onDisableRequested(context: Context, intent: Intent): CharSequence = context.getString(R.string.admin_warning)
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_LOCKED_BOOT_COMPLETED) { runCatching { BootCheckpoint.notifyBeforeUnlock(context) }; return }
        if (intent.action !in setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_USER_UNLOCKED)) return
        if (!context.getSystemService(android.os.UserManager::class.java).isUserUnlocked) return
        // Credential-encrypted settings are available only after the first unlock.
        runCatching {
            if (intent.action == Intent.ACTION_BOOT_COMPLETED) SecureSettings.get(context).markBoot()
            val repo = uk.jj.textwipe.engine.CommandRepository.get(context)
            repo.job.value?.takeIf { it.active }?.let { WipeScheduler.schedule(context, it.id) }
        }
    }
}
