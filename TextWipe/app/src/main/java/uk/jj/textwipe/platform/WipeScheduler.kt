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
import android.os.Build
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import uk.jj.textwipe.MainActivity
import uk.jj.textwipe.engine.Command
import uk.jj.textwipe.engine.CommandRepository
import uk.jj.textwipe.engine.WipePhase
import kotlin.concurrent.thread

object WipeScheduler {
    const val ALARM_CHANNEL = "textwipe_wipe_alarm_v2"
    const val STATUS_CHANNEL = "textwipe_status_v2"
    // Android opens the full-screen warning only for a new notification, so each kind of command has its own.
    const val RING_NOTICE = 2401
    const val WIPE_NOTICE = 2407
    const val RESET_NOTICE = 2408
    fun channels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(ALARM_CHANNEL, "Owner safety alerts", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "A visible 15-second warning before an explicitly armed WIPE or RESET"
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setSound(null, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
        })
        manager.createNotificationChannel(NotificationChannel(STATUS_CHANNEL, "Command status", NotificationManager.IMPORTANCE_LOW))
    }
    fun blockers(context: Context, repo: CommandRepository): List<String> = CommandCapabilities.blockers(context, repo, Command.WIPE)
    /**
     * Commands can arrive by SMS or, if switched on, by message notifications. Either is enough.
     * Without one of them nothing can reach TextWipe, whatever else is ready.
     */
    fun inputBlockers(context: Context, messageAccess: Boolean): List<String> =
        if (CommandCapabilities.has(context, Manifest.permission.RECEIVE_SMS) || messageAccess && CommandCapabilities.listenerGranted(context)) emptyList()
        else listOf("Allow Receive SMS, or commands cannot arrive.")
    fun commonBlockers(context: Context, warning: Boolean, messageAccess: Boolean): List<String> {
        channels(context)
        val manager = context.getSystemService(NotificationManager::class.java)
        val result = inputBlockers(context, messageAccess).toMutableList()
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
    /** Starts a pending request now. If Android refuses, an exact alarm tries again shortly. */
    fun launch(context: Context, id: String) { if (runCatching { startService(context, id) }.isFailure) schedule(context, id) }
    fun startService(context: Context, id: String) {
        val job = CommandRepository.get(context).job.value?.takeIf { it.id == id && it.active } ?: return
        ContextCompat.startForegroundService(context, Intent(context, if (job.command == Command.WIPE) FolderWipeService::class.java else ActionService::class.java).putExtra("id", id))
    }
    @SuppressLint("ScheduleExactAlarm") // Checked special access; alarm fulfils the owner's authenticated request.
    fun schedule(context: Context, id: String, delay: Long = 1000L) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        check(Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()) { "Alarm permission missing" }
        alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + delay, alarmIntent(context, id))
    }
    /** Android refused the visible service. Try again twice, then end the request so that it cannot block later ones. */
    fun retryOrFail(context: Context, id: String) {
        val repo = CommandRepository.get(context)
        val job = repo.job.value?.takeIf { it.id == id && it.active } ?: return
        if (job.attempts < 2 && runCatching { repo.updateActive(id) { it.copy(attempts = it.attempts + 1) }; schedule(context, id, 20_000L) }.isSuccess) {
            repo.record(job.command.name, job.source, job.sender, "START DELAYED", "Android did not allow the visible service to start. Trying again in 20 seconds.")
            return
        }
        repo.updateActive(id) { it.copy(phase = WipePhase.FAILED, detail = "Android refused the visible service. Nothing was changed.") }
        AlarmAudio.restoreLevel(context, job.oldVolume)
        repo.record(job.command.name, job.source, job.sender, "START BLOCKED", "Android refused the visible service. Nothing was changed. Later commands are not affected.")
        SmsReplies.replyLater(context, job.replyNumber, "TextWipe ${job.command.name} could not start because Android refused it. Send the command again.", job.command.name, job.subscription)
    }
    fun cancel(context: Context, id: String) { context.getSystemService(AlarmManager::class.java).cancel(alarmIntent(context, id)) }
    fun ownerCancel(context: Context, id: String) {
        val repo = CommandRepository.get(context)
        val old = repo.job.value?.takeIf { it.id == id }?.oldVolume ?: -1
        try { repo.cancel(id) } finally { cancel(context, id) }
        if (!FolderWipeService.running && !ActionService.running) AlarmAudio.restoreLevel(context, old)
    }
    fun activity(context: Context): PendingIntent = PendingIntent.getActivity(context, 2402,
        Intent(context, WipeCountdownActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    private fun home(context: Context): PendingIntent = PendingIntent.getActivity(context, 2406,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    /** [command] is true for a request that the app PIN can cancel, so tapping opens the cancel screen. */
    fun notification(context: Context, text: String, urgent: Boolean, command: Boolean = true): Notification = NotificationCompat.Builder(context, if (urgent) ALARM_CHANNEL else STATUS_CHANNEL)
        .setSmallIcon(uk.jj.textwipe.R.drawable.ic_shield_monochrome)
        .setContentTitle(if (urgent) "TextWipe • Owner safety alert" else "TextWipe • Command status")
        .setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
        .setCategory(if (urgent) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_SERVICE)
        .setOngoing(true).setOnlyAlertOnce(true).setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setContentIntent(if (command) activity(context) else home(context)).apply { if (urgent) setFullScreenIntent(activity(context), true) }.build()
}

class WipeAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra("id") ?: return
        val pending = goAsync()
        // Its own thread: Android allows the service only for a few seconds after the alarm.
        thread(name = "TextWipe alarm") {
            try {
                if (runCatching { WipeScheduler.startService(context, id) }.isFailure) runCatching { WipeScheduler.retryOrFail(context, id) }
            } finally { pending?.finish() }
        }
    }
}
