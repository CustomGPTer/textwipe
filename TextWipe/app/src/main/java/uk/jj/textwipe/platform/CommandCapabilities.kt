// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.platform

import android.Manifest
import android.app.NotificationManager
import android.app.admin.DeviceAdminInfo
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.os.Environment
import android.os.UserManager
import android.os.storage.StorageManager
import androidx.core.content.ContextCompat
import uk.jj.textwipe.engine.*

object CommandCapabilities {
    fun has(context: Context, permission: String) = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    fun locationAllowed(context: Context) = has(context, Manifest.permission.ACCESS_FINE_LOCATION) && has(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION) && context.getSystemService(LocationManager::class.java).isLocationEnabled
    fun sharedStorageAccess(context: Context): Boolean = try {
        if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else has(context, Manifest.permission.READ_EXTERNAL_STORAGE) && has(context, Manifest.permission.WRITE_EXTERNAL_STORAGE)
    } catch (_: RuntimeException) {
        // An unavailable storage volume is a readiness failure, not a screen failure.
        false
    }
    fun resetRoute(context: Context): ResetRoute = try {
        val policy = context.getSystemService(DevicePolicyManager::class.java)
        val admin = ComponentName(context, TextWipeAdmin::class.java)
        // Android rejects policy queries for inactive admins. Revocation can also
        // happen between these calls, so unreadable authority must stay unavailable.
        if (!policy.isAdminActive(admin)) ResetRoute.UNAVAILABLE
        else ResetPolicy.route(Build.VERSION.SDK_INT, context.getSystemService(UserManager::class.java).isSystemUser,
            true, policy.hasGrantedPolicy(admin, DeviceAdminInfo.USES_POLICY_WIPE_DATA), policy.isDeviceOwnerApp(context.packageName))
    } catch (_: RuntimeException) {
        ResetRoute.UNAVAILABLE
    }
    fun portableCardPresent(context: Context) = context.getSystemService(StorageManager::class.java).storageVolumes.any { it.isRemovable && !it.isPrimary && !it.isEmulated }
    fun blockers(context: Context, repo: CommandRepository, command: Command): List<String> {
        val result = WipeScheduler.commonBlockers(context, command in setOf(Command.WIPE, Command.RESET, Command.RING)).toMutableList()
        when (command) {
            Command.WIPE -> {
                if (repo.roots().isEmpty()) result += "Select at least one shared folder."
                if (!repo.storageGranted()) result += "Grant shared-folder access."
            }
            Command.LOCK -> if (!context.getSystemService(DevicePolicyManager::class.java).isAdminActive(ComponentName(context, TextWipeAdmin::class.java))) result += "Enable Device Admin to lock the screen."
            Command.LOCATE -> if (!locationAllowed(context)) result += "Grant precise and background location, and turn Location on."
            Command.RING -> if (context.getSystemService(android.media.AudioManager::class.java).isVolumeFixed) result += "This device does not allow alarm volume control."
            Command.RESET -> {
                if (!repo.settings.bool("resetConsent")) result += "Arm factory reset separately with your PIN."
                if (resetRoute(context) == ResetRoute.UNAVAILABLE) result += "Reset unavailable: Android 14+ requires Device Owner provisioning; older Android requires primary-user wipe-capable Device Admin."
                if (portableCardPresent(context)) result += "Remove and separately erase the portable SD card. Android cannot guarantee its erasure; RESET is blocked while a removable public volume is present."
                if (!locationAllowed(context)) result += "A location fix must be available before RESET: grant precise/background location and turn Location on."
                if (!has(context, Manifest.permission.SEND_SMS)) result += "Allow SMS sending before RESET."
            }
        }
        return result.distinct()
    }
    fun alarmsAllowed(context: Context): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java)
        val filter = manager.currentInterruptionFilter
        return filter in setOf(NotificationManager.INTERRUPTION_FILTER_ALL, NotificationManager.INTERRUPTION_FILTER_ALARMS) ||
            filter == NotificationManager.INTERRUPTION_FILTER_PRIORITY && manager.isNotificationPolicyAccessGranted &&
            manager.notificationPolicy.priorityCategories and NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS != 0
    }
}
