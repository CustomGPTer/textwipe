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
import android.os.SystemClock
import android.os.UserManager
import android.os.storage.StorageManager
import androidx.core.app.NotificationManagerCompat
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
    /** Android says it has started before shared storage is there, so folders may still be on their way. */
    fun justStarted() = SystemClock.elapsedRealtime() < 5 * 60_000L
    fun listenerGranted(context: Context) = NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
    fun adminActive(context: Context) = context.getSystemService(DevicePolicyManager::class.java).isAdminActive(ComponentName(context, TextWipeAdmin::class.java))
    /** What stops [command] from working at all. LOCK and LOCATE need no alarm, so they do not wait for alarm access. */
    fun blockers(context: Context, repo: CommandRepository, command: Command, subscription: Int = -1): List<String> {
        val messageAccess = repo.settings.bool("messageAccess")
        val result = (if (command in setOf(Command.LOCK, Command.LOCATE)) WipeScheduler.inputBlockers(context, messageAccess) else WipeScheduler.commonBlockers(context, true, messageAccess)).toMutableList()
        when (command) {
            Command.WIPE -> {
                val chosen = repo.roots()
                if (chosen.isEmpty()) result += "Select at least one shared folder."
                if (!repo.storageGranted()) result += "Grant shared-folder access."
                else if (chosen.isNotEmpty() && !justStarted() && repo.missingRoots().size == chosen.size) result += "None of the chosen folders is available. Choose the folders again."
            }
            Command.LOCK -> if (!adminActive(context)) result += "Enable Device Admin to lock the screen."
            Command.LOCATE -> {
                if (!locationAllowed(context)) result += "Grant precise and background location, and turn Location on."
                result += replyBlockers(context, subscription, "LOCATE")
            }
            Command.RING -> if (context.getSystemService(android.media.AudioManager::class.java).isVolumeFixed) result += "This device does not allow alarm volume control."
            Command.RESET -> {
                if (!repo.settings.bool("resetConsent")) result += "Arm factory reset separately with your app PIN."
                if (resetRoute(context) == ResetRoute.UNAVAILABLE) result += if (Build.VERSION.SDK_INT >= 34) "Reset unavailable: Android 14 and later needs the one-time Device Owner setup. See Access, Factory reset capability." else "Reset unavailable: enable Device Admin for the phone's main user."
                if (portableCardPresent(context)) result += "Remove and separately erase the portable SD card. Android cannot guarantee its erasure; RESET is blocked while a removable public volume is present."
                if (!locationAllowed(context)) result += "A location fix must be available before RESET: grant precise/background location and turn Location on."
                result += replyBlockers(context, subscription, "RESET")
            }
        }
        return result.distinct()
    }
    private fun replyBlockers(context: Context, subscription: Int, command: String): List<String> = when {
        !has(context, Manifest.permission.SEND_SMS) -> listOf("Allow Send SMS replies. $command answers by text.")
        SmsReplies.simFor(subscription) == null -> listOf("No active SIM. $command answers by text.")
        else -> emptyList()
    }
    /** Things that do not stop a command but that the owner should know about before relying on it. */
    fun warnings(context: Context, repo: CommandRepository, command: Command): List<String> {
        val result = mutableListOf<String>()
        if (command == Command.WIPE && repo.storageGranted()) repo.missingRoots().let { gone -> if (gone.isNotEmpty() && gone.size < repo.roots().size) result += "Not found now, so they would be passed over: ${gone.joinToString { it.substringAfterLast('/') }}." }
        if (command in setOf(Command.LOCK, Command.RING, Command.WIPE) && !has(context, Manifest.permission.SEND_SMS)) result += "This works, but TextWipe cannot text back. Allow Send SMS replies."
        return result
    }
    fun alarmsAllowed(context: Context): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java)
        val filter = manager.currentInterruptionFilter
        return filter in setOf(NotificationManager.INTERRUPTION_FILTER_ALL, NotificationManager.INTERRUPTION_FILTER_ALARMS) ||
            filter == NotificationManager.INTERRUPTION_FILTER_PRIORITY && manager.isNotificationPolicyAccessGranted &&
            manager.notificationPolicy.priorityCategories and NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS != 0
    }
}
