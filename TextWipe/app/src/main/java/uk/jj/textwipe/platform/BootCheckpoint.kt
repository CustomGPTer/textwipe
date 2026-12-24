// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.platform

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import org.json.JSONObject
import uk.jj.textwipe.MainActivity
import uk.jj.textwipe.R
import uk.jj.textwipe.security.EncryptedJsonFile

/** Direct Boot contains only a sealed pending-work boolean, never a PIN, sender or folder. */
object BootCheckpoint {
    private fun file(context: Context) = EncryptedJsonFile(context.createDeviceProtectedStorageContext(), "resume-marker.bin", "textwipe.boot-marker.v1", 4096)
    fun save(context: Context, active: Boolean) {
        if (!active) clearReminder(context)
        file(context).write(JSONObject().put("active", active))
    }
    /** The reminder is only true until the phone is unlocked. */
    fun clearReminder(context: Context) = context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
    private const val NOTIFICATION_ID = 2404
    @SuppressLint("MissingPermission") // Runtime notification permission checked before posting.
    fun notifyBeforeUnlock(context: Context) {
        if (!file(context).read().optBoolean("active")) return
        if (android.os.Build.VERSION.SDK_INT >= 33 && !CommandCapabilities.has(context, Manifest.permission.POST_NOTIFICATIONS)) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("textwipe_boot", "Pending work after restart", NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(context, NOTIFICATION_ID, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        manager.notify(NOTIFICATION_ID, NotificationCompat.Builder(context, "textwipe_boot").setSmallIcon(R.drawable.ic_shield_monochrome).setContentTitle("TextWipe • Pending owner request")
            .setContentText("Unlock your phone once. Any pending WIPE or RESET starts a fresh 15-second warning before proceeding.").setContentIntent(open).setAutoCancel(true).setVisibility(NotificationCompat.VISIBILITY_PUBLIC).build())
    }
}
