// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.platform

import android.app.NotificationManager
import android.app.Service
import android.app.admin.DevicePolicyManager
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import uk.jj.textwipe.engine.*
import java.util.concurrent.Executors

/** RING and RESET. The only reset invocation is behind a persisted commit. */
class ActionService : Service() {
    companion object { @Volatile var running = false; private set }
    private val worker = Executors.newSingleThreadExecutor()
    private var alarm = AlarmAudio()
    private var wake: PowerManager.WakeLock? = null
    @Volatile private var destroyed = false
    @Volatile private var notice = WipeScheduler.RESET_NOTICE
    @Volatile private var shown = "Preparing your authenticated request. Enter your app PIN to stop it."
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val requested = intent?.getStringExtra("id")
        // Android ends the app if a service it was asked to show returns without doing so, so this
        // comes before every check.
        try {
            WipeScheduler.channels(this)
            val waiting = CommandRepository.peek()?.job?.value
            val ringing = waiting?.command == Command.RING
            var type = if (ringing) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
            if (Build.VERSION.SDK_INT >= 34) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            if (!ringing && CommandCapabilities.locationAllowed(this)) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            notice = if (ringing) WipeScheduler.RING_NOTICE else WipeScheduler.RESET_NOTICE
            startForeground(notice, WipeScheduler.notification(this, shown, waiting?.active != false), type)
        } catch (_: Exception) {
            val app = applicationContext
            worker.execute { runCatching { (requested ?: CommandRepository.get(app).job.value?.id)?.let { WipeScheduler.retryOrFail(app, it) } }; stopSelf(startId) }
            return START_NOT_STICKY
        }
        worker.execute {
            try {
                val repo = CommandRepository.get(this)
                repo.job.value?.takeIf { it.active && it.command in setOf(Command.RING, Command.RESET) && (requested == null || it.id == requested) }?.let { running = true; execute(repo, it) }
            } catch (_: Exception) { /* Without readable settings there is nothing to run. */ }
            finally { running = false; if (stopSelfResult(startId)) stopForeground(STOP_FOREGROUND_REMOVE) }
        }
        return START_STICKY
    }
    private fun stopped(repo: CommandRepository, id: String) = destroyed || Thread.currentThread().isInterrupted || repo.stopped(id) || !repo.settings.bool("engineEnabled") || repo.settings.bool("testMode", true)
    private fun status(text: String, warning: Boolean = false) { shown = text; getSystemService(NotificationManager::class.java).notify(notice, WipeScheduler.notification(this, text, warning)) }
    private fun execute(repo: CommandRepository, job: PendingWipe) {
        alarm = AlarmAudio()
        try {
            check(!stopped(repo, job.id)) { "Command input is paused" }
            CommandCapabilities.blockers(this, repo, job.command, job.subscription).let { check(it.isEmpty()) { it.joinToString(" ") } }
            wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "TextWipe:OwnerCommand").apply { acquire(6 * 60_000L) }
            if (job.command == Command.RING) ring(repo, job) else reset(repo, job)
        } catch (_: InterruptedException) {
            // Unfinished destructive requests can only resume through another full warning.
        } catch (error: Exception) {
            // Free the slot first, so that nothing later can leave this request blocking others.
            val detail = "Command stopped: ${error.message?.take(400)?.trimEnd('.') ?: "Android refused the request"}. No fallback reset was attempted."
            runCatching { repo.updateActive(job.id) { it.copy(phase = WipePhase.FAILED, detail = detail) } }
            repo.record(job.command.name, job.source, job.sender, "FAILED", detail)
            if (!repo.settings.bool("testMode", true) && repo.settings.bool("engineEnabled")) SmsReplies.replyLater(this, job.replyNumber, "TextWipe ${job.command.name} stopped. ${error.message?.take(250) ?: "Review History on the phone."}", job.command.name, job.subscription)
        } finally {
            alarm.stop(this)
            // A request that was interrupted while ringing knows the earlier volume, even if this run never made a sound.
            if (!alarm.started) AlarmAudio.restoreLevel(this, job.oldVolume)
            releaseWake()
        }
    }
    private fun ring(repo: CommandRepository, job: PendingWipe) {
        val remaining = (job.created + 5 * 60_000L - System.currentTimeMillis()).coerceIn(0L, 5 * 60_000L)
        check(remaining > 0) { "Ring request expired after five minutes" }
        val until = SystemClock.elapsedRealtime() + remaining
        val old = job.oldVolume.takeIf { it >= 0 } ?: getSystemService(AudioManager::class.java).getStreamVolume(AudioManager.STREAM_ALARM)
        if (repo.updateActive(job.id) { it.copy(phase = WipePhase.WIPING, oldVolume = old, detail = "Ringing at maximum alarm volume, for at most five minutes. Enter your app PIN to stop.") } == null) return
        if (stopped(repo, job.id)) return
        alarm.start(this, old) { !stopped(repo, job.id) }
        repo.record("RING", job.source, job.sender, "RINGING", "Maximum alarm stream volume. Ordinary silent mode is bypassed; DND must allow alarms. Automatic stop within five minutes of the original request.")
        status("RING: maximum alarm volume. Open and enter your app PIN to stop.", true)
        ReplyService.start(this, ReplyRequest("RING", job.replyNumber, job.subscription, "RING: alarm started at maximum volume; automatically stops within five minutes.", job.source, job.sender, System.currentTimeMillis()))
        while (!stopped(repo, job.id) && SystemClock.elapsedRealtime() < until) {
            check(CommandCapabilities.alarmsAllowed(this)) { "Do Not Disturb stopped allowing alarms" }
            Thread.sleep(250)
        }
        finish(repo, job, "Ring time limit reached; alarm stopped and prior volume restored.")
    }
    private fun finish(repo: CommandRepository, job: PendingWipe, text: String) {
        if (stopped(repo, job.id)) return
        repo.updateActive(job.id) { it.copy(phase = WipePhase.COMPLETE, detail = text) }
        repo.record(job.command.name, job.source, job.sender, WipePhase.COMPLETE.name, text)
    }
    private fun reset(repo: CommandRepository, job: PendingWipe) {
        check(job.replyNumber != null) { "RESET requires an explicit sender phone number for the pre-reset location SMS" }
        val old = job.oldVolume.takeIf { it >= 0 } ?: getSystemService(AudioManager::class.java).getStreamVolume(AudioManager.STREAM_ALARM)
        if (repo.updateActive(job.id) { it.copy(phase = WipePhase.COUNTDOWN, remaining = 15, oldVolume = old) } == null) return
        if (stopped(repo, job.id)) return
        alarm.start(this, old) { !stopped(repo, job.id) }
        repo.record("RESET", job.source, job.sender, "COUNTDOWN", "Full 15-second alarm that the app PIN cancels. Interrupted countdowns restart from 15 after first phone unlock. No reset before a radio-acknowledged location SMS.")
        for (seconds in 15 downTo 1) {
            if (stopped(repo, job.id)) return
            repo.tick(job.id, seconds); status("Factory reset in $seconds seconds, followed by location/SMS checks. Enter your app PIN to cancel.", true)
            Thread.sleep(1000)
        }
        alarm.stop(this)
        if (stopped(repo, job.id)) return
        if (repo.updateActive(job.id) { it.copy(phase = WipePhase.WIPING, remaining = 0, detail = "Obtaining GPS and sending the pre-reset SMS. The app PIN can still cancel until the Android reset request is committed.") } == null) return
        status("RESET: sending GPS location before the factory-reset request. Your app PIN can still cancel.")
        val fix = LocationFix.obtain(this) { stopped(repo, job.id) }
        if (stopped(repo, job.id)) return
        check(fix != null) { "No usable satellite fix; reset blocked so location cannot be lost before sending" }
        val sent = SmsReplies.send(this, job.replyNumber, "TextWipe RESET pending. ${fix.message}\nAndroid factory reset is next. Adopted storage erasure requested. The previous Google account may be required afterwards.", "RESET", job.subscription) { stopped(repo, job.id) }
        if (stopped(repo, job.id)) return
        check(sent) { "Pre-reset location SMS was not acknowledged by the radio; reset blocked" }
        repo.requestReset(job.id) {
            check(CommandCapabilities.blockers(this, repo, Command.RESET, job.subscription).isEmpty()) { "Reset readiness changed" }
            val policy = getSystemService(DevicePolicyManager::class.java)
            when (CommandCapabilities.resetRoute(this)) {
                ResetRoute.DEVICE_OWNER -> if (Build.VERSION.SDK_INT >= 34) policy.wipeDevice(DevicePolicyManager.WIPE_EXTERNAL_STORAGE) else error("Unsupported reset route")
                ResetRoute.LEGACY_PRIMARY -> policy.wipeData(DevicePolicyManager.WIPE_EXTERNAL_STORAGE)
                ResetRoute.UNAVAILABLE -> error("Device management does not permit a full reset")
            }
        }
    }
    override fun onTimeout(startId: Int, fgsType: Int) { worker.shutdownNow(); stopSelf() }
    @Synchronized private fun releaseWake() { val current = wake; wake = null; current?.let { if (it.isHeld) it.release() } }
    override fun onDestroy() {
        destroyed = true; worker.shutdownNow(); alarm.stop(this)
        releaseWake()
        running = false; super.onDestroy()
    }
}
