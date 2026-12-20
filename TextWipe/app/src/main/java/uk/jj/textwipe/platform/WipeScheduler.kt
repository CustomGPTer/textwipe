// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.platform

import android.Manifest
import android.annotation.SuppressLint
import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import uk.jj.textwipe.engine.CommandRepository

object WipeScheduler {
    const val ALARM_CHANNEL = "textwipe_wipe_alarm_v2"
    const val STATUS_CHANNEL = "textwipe_status_v2"
    const val NOTIFICATION_ID = 2401
    fun channels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(ALARM_CHANNEL, "Owner safety alerts", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "A visible 15-second warning before an explicitly armed WIPE or RESET"
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setSound(null, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
        })
        manager.createNotificationChannel(NotificationChannel(STATUS_CHANNEL, "Command status", NotificationManager.IMPORTANCE_LOW))
    }
    fun blockers(context: Context, repo: CommandRepository): List<String> = CommandCapabilities.blockers(context, repo, uk.jj.textwipe.engine.Command.WIPE)
    fun commonBlockers(context: Context, warning: Boolean): List<String> {
        channels(context)
        val manager = context.getSystemService(NotificationManager::class.java)
        val result = mutableListOf<String>()
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) result += "Allow app notifications."
        if (Build.VERSION.SDK_INT >= 31 && !context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()) result += "Allow Alarms & reminders."
        if (warning) {
            if ((manager.getNotificationChannel(ALARM_CHANNEL)?.importance ?: 0) < NotificationManager.IMPORTANCE_HIGH) result += "Set the countdown notification channel to High / allow pop-ups."
            if (Build.VERSION.SDK_INT >= 34 && !manager.canUseFullScreenIntent()) result += "Allow full-screen alerts."
            if (!CommandCapabilities.alarmsAllowed(context)) result += "Allow alarms in Do Not Disturb, or turn Do Not Disturb off."
        }
        return result
    }
    private fun alarmIntent(context: Context, id: String) = PendingIntent.getBroadcast(context, 2401,
        Intent(context, WipeAlarmReceiver::class.java).setAction("uk.jj.textwipe.RUN_PENDING_WIPE").setData("textwipe://pending/$id".toUri()).putExtra("id", id), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    @SuppressLint("ScheduleExactAlarm") // Checked special access; alarm fulfils the owner's authenticated WIPE request.
    fun schedule(context: Context, id: String) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        check(Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()) { "Alarm permission missing" }
        alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + 1000, alarmIntent(context, id))
    }
    fun cancel(context: Context, id: String) { context.getSystemService(AlarmManager::class.java).cancel(alarmIntent(context, id)) }
    fun ownerCancel(context: Context, id: String) {
        val repo = CommandRepository.get(context)
        val old = repo.job.value?.takeIf { it.id == id }?.oldVolume ?: -1
        try { repo.cancel(id) } finally { cancel(context, id) }
        if (!FolderWipeService.running && !ActionService.running && old >= 0) {
            val audio = context.getSystemService(AudioManager::class.java)
            if (audio.getStreamVolume(AudioManager.STREAM_ALARM) == audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)) audio.setStreamVolume(AudioManager.STREAM_ALARM, old, 0)
        }
    }
    fun activity(context: Context): PendingIntent = PendingIntent.getActivity(context, 2402,
        Intent(context, WipeCountdownActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    fun notification(context: Context, text: String, urgent: Boolean): Notification = NotificationCompat.Builder(context, if (urgent) ALARM_CHANNEL else STATUS_CHANNEL)
        .setSmallIcon(uk.jj.textwipe.R.drawable.ic_shield_monochrome)
        .setContentTitle(if (urgent) "TextWipe • Owner safety alert" else "TextWipe • Command status")
        .setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
        .setCategory(if (urgent) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_SERVICE)
        .setOngoing(true).setOnlyAlertOnce(true).setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setContentIntent(activity(context)).apply { if (urgent) setFullScreenIntent(activity(context), true) }.build()
}

class WipeAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra("id") ?: return
        runCatching {
            val repo = CommandRepository.get(context)
            if (repo.job.value?.let { it.id == id && it.active } != true) return
            ContextCompat.startForegroundService(context, Intent(context, if (repo.job.value?.command == uk.jj.textwipe.engine.Command.WIPE) FolderWipeService::class.java else ActionService::class.java).putExtra("id", id))
        }.onFailure {
            runCatching {
                val repo = CommandRepository.get(context)
                repo.record(repo.job.value?.command?.name ?: "COMMAND", "SYSTEM", "Phone", "START BLOCKED", "Android did not allow the foreground service. Open TextWipe to review or cancel the pending command.")
            }
        }
    }
}
