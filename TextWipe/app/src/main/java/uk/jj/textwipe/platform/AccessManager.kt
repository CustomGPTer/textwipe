// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.platform

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri

data class AccessItem(val id: String, val title: String, val summary: String, val explanation: String, val ready: Boolean, val optional: Boolean = false)

class AccessManager(private val context: Context) {
    val admin = ComponentName(context, TextWipeAdmin::class.java)
    val policy: DevicePolicyManager = context.getSystemService(DevicePolicyManager::class.java)
    private fun has(permission: String) = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    fun items(messageAccess: Boolean): List<AccessItem> = listOf(
        AccessItem("sms", "Receive SMS", "Owner command delivery", "Allows TextWipe to receive plain SMS, including message content and sender. Any number will be accepted when the command PIN is correct. Messages are considered only while command input is enabled. PINs and raw message content are not saved.", has(Manifest.permission.RECEIVE_SMS)),
        AccessItem("reply", "Send SMS replies", "Confirmations & trusted-contact alerts", "Allows SMS confirmations, location links and alerts to leave your phone. Your mobile provider may charge for texts. Live commands can send SMS; test mode never does. Select an active default SMS SIM in Android settings.", has(Manifest.permission.SEND_SMS)),
        AccessItem("location", "Precise location", "Offline satellite coordinates", "Allows a location fix for a live command confirmation. Satellite GPS can work offline, but the recipient needs connectivity to open a map link. GPS waits up to 30 seconds. A cached fix is accepted only up to two minutes old, with its age and accuracy disclosed.", has(Manifest.permission.ACCESS_FINE_LOCATION)),
        AccessItem("background", "Background location", "Location when the app is closed", "Needed for remote location and GPS replies while the app is closed. First grant precise location, then select Allow all the time in the system permission screen. Test mode requests no location.", has(Manifest.permission.ACCESS_BACKGROUND_LOCATION)),
        AccessItem("gps", "Location services", "Phone location switch", "The phone's Location switch must be on for a GPS fix. TextWipe cannot turn this system switch on silently.", context.getSystemService(LocationManager::class.java).isLocationEnabled),
        AccessItem("storage", "Folder access", if (Build.VERSION.SDK_INT >= 30) "All files access" else "Shared storage access", "Broad shared-storage permission is needed for explicitly selected folders. It cannot reach other apps' private data, Android/data or protected system folders. A live WIPE overwrites once and deletes only snapshotted regular files after its PIN-cancellable alarm.", storageReady()),
        AccessItem("admin", "Device Admin", "Screen lock and supported reset capability", "This administrator requests lock and wipe-data policies. Device Admin permits screen lock; Android 14+ full factory reset additionally requires Device Owner provisioning. Live RESET has a separate PIN arming switch and permanent-erasure consent. Android system settings can remove Device Admin without your TextWipe PIN.", policy.isAdminActive(admin)),
        AccessItem("reset", "Factory reset capability", if (CommandCapabilities.resetRoute(context) == uk.jj.textwipe.engine.ResetRoute.UNAVAILABLE) "Management setup required" else "Supported management route detected", "On Android 14+ this app requires Device Owner provisioning, normally during initial device setup. A normal administrator grant cannot provide it. Do not reset a personal phone just to test this app. Portable public SD volumes block RESET; separately erase and remove them. The Android erase flag requests adopted-storage erasure. RESET also requires separate PIN arming, a 15-second alarm, usable GPS and radio acknowledgement of its location SMS. The previous Google account may still be required. Read the handover for managed-device setup.", CommandCapabilities.resetRoute(context) != uk.jj.textwipe.engine.ResetRoute.UNAVAILABLE && !CommandCapabilities.portableCardPresent(context), true),
        AccessItem("notifications", "App notifications", "Visible alarms & status", "Allows the visible WIPE countdown and foreground status. Live wiping is blocked if warning notifications are disabled. A permission grant alone does not enable command input.", NotificationManagerCompat.from(context).areNotificationsEnabled()),
        AccessItem("fullscreen", "Full-screen alerts", if (Build.VERSION.SDK_INT >= 34) "Special access · Android 14+" else "Available on this Android version", "Allows urgent countdown alerts over the lock screen where Android permits. Android may show a heads-up notification while you are using the phone. This cannot be guaranteed on every device.", Build.VERSION.SDK_INT < 34 || context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()),
        AccessItem("alarms", "Alarms & reminders", "Visible command scheduling", "Allows an exact alarm to start the visible foreground countdown for an authenticated owner command, including after a reboot and first unlock. Required for live commands; dry runs do not schedule alarms.", Build.VERSION.SDK_INT < 31 || context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()),
        AccessItem("dnd", "Do Not Disturb access", "Alarm readiness · silent ringer supported", "Ordinary silent mode is bypassed by using maximum alarm-stream volume. Do Not Disturb must allow alarms. Android 15+ does not let this app turn off global DND; allow alarms in your DND settings. RING stops within five minutes or with your PIN. Warning/ring volume is restored afterwards.", context.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted),
        AccessItem("battery", "Battery exemption", "Keep command delivery available", "Asks Android to exclude TextWipe from battery optimisation. Visible command services may increase battery use. Also add TextWipe to Samsung Never sleeping apps. Force stop still prevents background delivery until you reopen the app.", context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)),
        AccessItem("listener", "Message notifications", if (messageAccess) "Optional input enabled in settings" else "Optional · switched off", "Optional, off by default. System notification access can expose sensitive notifications. Only recent incoming message notifications from WhatsApp / Business, Google Messages, Samsung Messages or the default SMS app are considered while this toggle and command input are enabled. RCS/WhatsApp may hide content or sender phone numbers, so a reply destination is not always available. Historical, summary, hidden-content and outgoing notifications are ignored.", messageAccess && NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName), true)
    )
    private fun storageReady(): Boolean = CommandCapabilities.sharedStorageAccess(context)
    fun permissions(id: String): Array<String> = when (id) {
        "sms" -> arrayOf(Manifest.permission.RECEIVE_SMS)
        "reply" -> arrayOf(Manifest.permission.SEND_SMS)
        "location" -> arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        "background" -> if (Build.VERSION.SDK_INT == 29) arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION) else emptyArray()
        "storage" -> if (Build.VERSION.SDK_INT == 29) arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE) else emptyArray()
        "notifications" -> if (Build.VERSION.SDK_INT >= 33 && !has(Manifest.permission.POST_NOTIFICATIONS)) arrayOf(Manifest.permission.POST_NOTIFICATIONS) else emptyArray()
        else -> emptyArray()
    }
    // Owner-requested sideloaded protection needs prompt SMS delivery; this is a
    // consent screen only and does not start background work or change the setting.
    @SuppressLint("BatteryLife")
    fun settingsIntent(id: String): Intent = when (id) {
        "admin", "reset" -> Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin).putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, "Enable screen lock and supported wipe-data policy. Factory reset also requires separate PIN consent inside TextWipe, and Device Owner provisioning on Android 14+.")
        "storage" -> if (Build.VERSION.SDK_INT >= 30) Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, "package:${context.packageName}".toUri()) else appSettings()
        "battery" -> Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, "package:${context.packageName}".toUri())
        "dnd" -> Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
        "listener" -> Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        "gps" -> Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
        "fullscreen" -> if (Build.VERSION.SDK_INT >= 34) Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, "package:${context.packageName}".toUri()) else appSettings()
        "alarms" -> if (Build.VERSION.SDK_INT >= 31) Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, "package:${context.packageName}".toUri()) else appSettings()
        "notifications" -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        else -> appSettings()
    }
    fun appSettings() = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())
}
