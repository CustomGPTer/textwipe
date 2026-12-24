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
import uk.jj.textwipe.engine.ResetRoute

data class AccessItem(val id: String, val title: String, val summary: String, val explanation: String, val ready: Boolean, val optional: Boolean = false)

class AccessManager(private val context: Context) {
    companion object { const val RESET_HELP = "https://github.com/CustomGPTer/textwipe/blob/main/TextWipe/FACTORY_RESET.md" }
    val admin = ComponentName(context, TextWipeAdmin::class.java)
    val policy: DevicePolicyManager = context.getSystemService(DevicePolicyManager::class.java)
    private fun has(permission: String) = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    /** Android 13 and later hold back some access for apps installed from a file, until the owner allows it once. */
    private fun restricted(from: Int) = if (Build.VERSION.SDK_INT >= from) "\n\nIf Android says Restricted setting: open App info for TextWipe, tap the three dots at the top right, choose Allow restricted settings, then try again." else ""
    fun items(messageAccess: Boolean): List<AccessItem> = listOf(
        AccessItem("sms", "Receive SMS", "Owner command delivery", "Allows TextWipe to receive plain SMS, including message content and sender. Any number is accepted when the command PIN is correct. Messages are considered only while command input is enabled. PINs and raw message content are not saved.\n\nChat messages (RCS) do not arrive as SMS. The sender may have to switch chat features off, or send it as SMS.${restricted(35)}", has(Manifest.permission.RECEIVE_SMS)),
        AccessItem("reply", "Send SMS replies", "Confirmations & trusted-contact alerts", "Allows SMS confirmations, location links and alerts to leave your phone. Your mobile provider may charge for texts. Live commands can send SMS; test mode never does. Replies use the SIM that received the command. LOCATE and RESET need this.${restricted(35)}", has(Manifest.permission.SEND_SMS)),
        AccessItem("location", "Precise location", "Offline satellite coordinates", "Allows a location fix for a live command confirmation. Satellite GPS can work offline, but the recipient needs connectivity to open a map link. GPS waits up to 30 seconds. A cached fix is accepted only up to two minutes old, with its age and accuracy disclosed.", has(Manifest.permission.ACCESS_FINE_LOCATION)),
        AccessItem("background", "Background location", "Location when the app is closed", "Needed for remote location and GPS replies while the app is closed. First grant precise location, then select Allow all the time in the system permission screen. Test mode requests no location.", has(Manifest.permission.ACCESS_BACKGROUND_LOCATION)),
        AccessItem("gps", "Location services", "Phone location switch", "The phone's Location switch must be on for a GPS fix. TextWipe cannot turn this system switch on silently.", context.getSystemService(LocationManager::class.java).isLocationEnabled),
        AccessItem("storage", "Folder access", if (Build.VERSION.SDK_INT >= 30) "All files access" else "Shared storage access", "Broad shared-storage permission is needed for explicitly selected folders. It cannot reach other apps' private data, Android/data or protected system folders. A live WIPE overwrites once and deletes only the regular files it listed, after an alarm that your app PIN cancels.${if (Build.VERSION.SDK_INT == 29) " Android 10 does not let apps change an SD card, so only the phone's own storage can be wiped." else ""}", storageReady()),
        AccessItem("admin", "Device Admin", "Screen lock and supported reset capability", "This administrator requests lock and wipe-data policies. Device Admin permits screen lock; Android 14+ full factory reset additionally requires Device Owner setup. Live RESET has a separate app PIN arming switch and permanent-erasure consent. Android system settings can remove Device Admin without your TextWipe PIN.${restricted(35)}", policy.isAdminActive(admin)),
        AccessItem("reset", "Factory reset capability", when { resetReady() -> "Supported management route detected"; CommandCapabilities.resetRoute(context) != ResetRoute.UNAVAILABLE -> "Remove the SD card first"; else -> "Management setup required" }, resetHelp(), resetReady(), true),
        AccessItem("notifications", "App notifications", "Visible alarms & status", "Allows the visible WIPE countdown and foreground status. Live wiping is blocked if warning notifications are disabled. A permission grant alone does not enable command input.", NotificationManagerCompat.from(context).areNotificationsEnabled()),
        AccessItem("fullscreen", "Full-screen alerts", if (Build.VERSION.SDK_INT >= 34) "Special access · Android 14+" else "Available on this Android version", "Allows urgent countdown alerts over the lock screen where Android permits. Android may show a heads-up notification while you are using the phone. This cannot be guaranteed on every device.", Build.VERSION.SDK_INT < 34 || context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()),
        AccessItem("alarms", "Alarms & reminders", "Second try if Android delays a command", "Commands start as soon as they arrive. This lets TextWipe try again at an exact time if Android holds one back. Required for live RING, WIPE and RESET; dry runs do not schedule alarms.", Build.VERSION.SDK_INT < 31 || context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()),
        AccessItem("dnd", "Do Not Disturb access", "Alarm readiness · silent ringer supported", "Ordinary silent mode is bypassed by using maximum alarm-stream volume. Do Not Disturb must allow alarms. Android 15+ does not let this app turn off global DND; allow alarms in your DND settings. RING stops within five minutes or with your app PIN. Warning/ring volume is restored afterwards.", context.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted),
        AccessItem("battery", "Battery exemption", "Keep command delivery available", "Asks Android to exclude TextWipe from battery optimisation. Visible command services may increase battery use. Also add TextWipe to Samsung Never sleeping apps. Force stop still prevents background delivery until you reopen the app.", batteryReady()),
        AccessItem("unused", "Keep access when unused", "Stops Android removing permissions", "Android takes permissions away from an app that has not been opened for a few months, and TextWipe is meant to sit unopened. An active Device Admin or notification access also prevents this.\n\n${if (Build.VERSION.SDK_INT >= 31) "On the App info screen, turn off Pause app activity if unused, which some phones call Manage app if unused." else "Turn off Remove permissions if app isn't used."}", unusedReady()),
        AccessItem("listener", "Message notifications", if (messageAccess) "Optional input enabled in settings" else "Optional · switched off", "Optional, off by default. System notification access can expose sensitive notifications. Only recent incoming message notifications from WhatsApp / Business, Google Messages, Samsung Messages or the default SMS app are considered while this toggle and command input are enabled. This is also how a chat message (RCS) can reach TextWipe. RCS/WhatsApp may hide content or sender phone numbers, so a reply destination is not always available. Historical, summary, hidden-content and outgoing notifications are ignored.${restricted(33)}", messageAccess && CommandCapabilities.listenerGranted(context), true)
    ).filter { it.id != "unused" || Build.VERSION.SDK_INT >= 30 }
    private fun resetReady() = CommandCapabilities.resetRoute(context) != ResetRoute.UNAVAILABLE && !CommandCapabilities.portableCardPresent(context)
    private fun resetHelp(): String = (if (Build.VERSION.SDK_INT >= 34) "Android 14 and later lets only a Device Owner app reset the phone. Device Admin is not enough. Making TextWipe the Device Owner is a one-time step with a computer and a USB cable, on a phone with no accounts added. Continue opens the instructions in your browser. LOCK, RING, LOCATE and WIPE do not need it." else "Factory reset needs Device Admin on the phone's main user.") +
        "\n\nA portable SD card blocks RESET, so remove it and erase it separately. Android is also asked to erase adopted storage. RESET needs separate arming with your app PIN, a 15-second alarm, usable GPS and radio acknowledgement of its location SMS. The previous Google account may still be required."
    private fun batteryReady() = context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)
    private fun unusedReady() = Build.VERSION.SDK_INT < 30 || context.packageManager.isAutoRevokeWhitelisted || policy.isAdminActive(admin) || CommandCapabilities.listenerGranted(context)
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
        // Android's own grant screens close at once when the access is already given, so each opens the place that manages it instead.
        "admin" -> if (policy.isAdminActive(admin)) Intent(Settings.ACTION_SECURITY_SETTINGS) else addAdmin()
        "reset" -> if (resetReady()) Intent(Settings.ACTION_SECURITY_SETTINGS)
            else if (Build.VERSION.SDK_INT >= 34 && CommandCapabilities.resetRoute(context) == ResetRoute.UNAVAILABLE) Intent(Intent.ACTION_VIEW, RESET_HELP.toUri()).addCategory(Intent.CATEGORY_BROWSABLE)
            else if (!policy.isAdminActive(admin)) addAdmin()
            else Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)
        "unused" -> if (Build.VERSION.SDK_INT == 30) Intent(Intent.ACTION_AUTO_REVOKE_PERMISSIONS, "package:${context.packageName}".toUri()) else appSettings()
        "storage" -> if (Build.VERSION.SDK_INT >= 30) Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, "package:${context.packageName}".toUri()) else appSettings()
        "battery" -> if (batteryReady()) Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS) else Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, "package:${context.packageName}".toUri())
        "dnd" -> Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
        "listener" -> Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        "gps" -> Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
        "fullscreen" -> if (Build.VERSION.SDK_INT >= 34) Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, "package:${context.packageName}".toUri()) else appSettings()
        "alarms" -> if (Build.VERSION.SDK_INT >= 31) Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, "package:${context.packageName}".toUri()) else appSettings()
        "notifications" -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        else -> appSettings()
    }
    private fun addAdmin() = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin).putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, "Enable screen lock and supported wipe-data policy. Factory reset also needs separate consent with your app PIN inside TextWipe, and Device Owner setup on Android 14+.")
    fun appSettings() = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())
}
