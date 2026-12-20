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
import java.util.concurrent.atomic.AtomicBoolean

/** Short, visible owner commands. The only reset invocation is behind a persisted commit. */
class ActionService : Service() {
    companion object { @Volatile var running = false; private set }
    private val worker = Executors.newSingleThreadExecutor()
    private val busy = AtomicBoolean(false)
    private val alarm = AlarmAudio()
    private var wake: PowerManager.WakeLock? = null
    @Volatile private var destroyed = false
    private var activeId: String? = null
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val repo = runCatching { CommandRepository.get(this) }.getOrNull() ?: run { stopSelf(); return START_NOT_STICKY }
        val job = repo.job.value?.takeIf { it.active && it.command != Command.WIPE } ?: run { stopSelf(); return START_NOT_STICKY }
        if (intent?.getStringExtra("id")?.let { it != job.id } == true) return START_NOT_STICKY
        if (!busy.compareAndSet(false, true)) {
            if (activeId != job.id) runCatching { WipeScheduler.schedule(this, job.id) }
            return START_STICKY
        }
        activeId = job.id; running = true
        try {
            WipeScheduler.channels(this)
            var type = if (job.command == Command.RING) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
            if (CommandCapabilities.locationAllowed(this)) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            startForeground(WipeScheduler.NOTIFICATION_ID, WipeScheduler.notification(this, "${job.command.name}: preparing your authenticated request. Open for PIN controls.", job.command == Command.RESET), type)
            worker.execute { execute(repo, job) }
        } catch (_: Exception) {
            runCatching { repo.updateActive(job.id) { it.copy(phase = WipePhase.FAILED, detail = "Android refused the visible command service. No fallback action.") } }
            running = false; stopSelf(); return START_NOT_STICKY
        }
        return START_STICKY
    }
    private fun stopped(repo: CommandRepository, id: String) = destroyed || Thread.currentThread().isInterrupted || repo.stopped(id) || !repo.settings.bool("engineEnabled") || repo.settings.bool("testMode", true)
    private fun status(text: String, warning: Boolean = false) = getSystemService(NotificationManager::class.java).notify(WipeScheduler.NOTIFICATION_ID, WipeScheduler.notification(this, text, warning))
    private fun execute(repo: CommandRepository, job: PendingWipe) {
        try {
            check(!stopped(repo, job.id)) { "Command input is paused" }
            check(CommandCapabilities.blockers(this, repo, job.command).isEmpty()) { "Command permissions or readiness changed" }
            wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "TextWipe:OwnerCommand").apply { acquire(6 * 60_000L) }
            when (job.command) {
                Command.LOCK -> {
                    if (stopped(repo, job.id)) return
                    getSystemService(DevicePolicyManager::class.java).lockNow()
                    repo.record("LOCK", job.source, job.sender, "LOCK REQUESTED", "Android lockNow accepted the request. Preparing location confirmation.")
                    confirm(repo, job, "LOCK: Android accepted the screen-lock request.")
                    finish(repo, job, "Screen-lock request accepted. See SMS reply events for transmission status.")
                }
                Command.LOCATE -> {
                    status("LOCATE: obtaining an offline satellite fix (up to 30 seconds).")
                    val fix = runCatching { LocationFix.obtain(this) { stopped(repo, job.id) } }.getOrNull()
                    if (stopped(repo, job.id)) return
                    val text = fix?.message ?: "GPS location unavailable. Check precise/background location, the Location switch and satellite reception."
                    repo.record("LOCATE", job.source, job.sender, if (fix == null) "NO FIX" else "GPS FIX", text)
                    SmsReplies.send(this, job.replyNumber, "TextWipe LOCATE: $text", "LOCATE") { stopped(repo, job.id) }
                    finish(repo, job, text, if (fix == null) WipePhase.FAILED else WipePhase.COMPLETE)
                }
                Command.RING -> {
                    val remaining = (job.created + 5 * 60_000L - System.currentTimeMillis()).coerceIn(0L, 5 * 60_000L)
                    check(remaining > 0) { "Ring request expired after five minutes" }
                    val until = SystemClock.elapsedRealtime() + remaining
                    val old = job.oldVolume.takeIf { it >= 0 } ?: getSystemService(AudioManager::class.java).getStreamVolume(AudioManager.STREAM_ALARM)
                    if (repo.updateActive(job.id) { it.copy(phase = WipePhase.WIPING, oldVolume = old, detail = "Ringing at maximum alarm volume, for at most five minutes. Enter your PIN to stop.") } == null) return
                    if (stopped(repo, job.id)) return
                    alarm.start(this, old) { !stopped(repo, job.id) }
                    repo.record("RING", job.source, job.sender, "RINGING", "Maximum alarm stream volume. Ordinary silent mode is bypassed; DND must allow alarms. Automatic stop within five minutes of the original request.")
                    status("RING: maximum alarm volume. Open and enter your PIN to stop.", true)
                    confirm(repo, job, "RING: alarm started at maximum volume; automatically stops within five minutes.")
                    while (!stopped(repo, job.id) && SystemClock.elapsedRealtime() < until) {
                        check(CommandCapabilities.alarmsAllowed(this)) { "Do Not Disturb stopped allowing alarms" }
                        Thread.sleep(250)
                    }
                    finish(repo, job, "Ring time limit reached; alarm stopped and prior volume restored.")
                }
                Command.RESET -> reset(repo, job)
                Command.WIPE -> error("Folder wipes use their dedicated service")
            }
        } catch (_: InterruptedException) {
            // Unfinished destructive requests can only resume through another full warning.
        } catch (error: Exception) {
            runCatching {
                val detail = "Command stopped: ${error.message?.take(400) ?: "Android refused the request"}. No fallback reset was attempted."
                repo.record(job.command.name, job.source, job.sender, "FAILED", detail)
                repo.updateActive(job.id) { it.copy(phase = WipePhase.FAILED, detail = detail) }
                if (!repo.settings.bool("testMode", true) && repo.settings.bool("engineEnabled")) SmsReplies.replyLater(this, job.replyNumber, "TextWipe ${job.command.name} stopped. ${error.message?.take(250) ?: "Review History on the phone."}", job.command.name)
            }
        } finally {
            alarm.stop(this)
            releaseWake()
            running = false; stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
        }
    }
    private fun confirm(repo: CommandRepository, job: PendingWipe, confirmation: String) {
        val fix = runCatching { LocationFix.obtain(this) { stopped(repo, job.id) } }.getOrNull()
        if (!stopped(repo, job.id)) SmsReplies.send(this, job.replyNumber, "TextWipe $confirmation\n${fix?.message ?: "GPS location unavailable."}", job.command.name) { stopped(repo, job.id) }
    }
    private fun finish(repo: CommandRepository, job: PendingWipe, text: String, phase: WipePhase = WipePhase.COMPLETE) {
        if (repo.stopped(job.id)) return
        repo.record(job.command.name, job.source, job.sender, phase.name, text)
        repo.updateActive(job.id) { it.copy(phase = phase, detail = text) }
    }
    private fun reset(repo: CommandRepository, job: PendingWipe) {
        check(job.replyNumber != null) { "RESET requires an explicit sender phone number for the pre-reset location SMS" }
        val old = job.oldVolume.takeIf { it >= 0 } ?: getSystemService(AudioManager::class.java).getStreamVolume(AudioManager.STREAM_ALARM)
        if (repo.updateActive(job.id) { it.copy(phase = WipePhase.COUNTDOWN, remaining = 15, oldVolume = old) } == null) return
        if (stopped(repo, job.id)) return
        alarm.start(this, old) { !stopped(repo, job.id) }
        repo.record("RESET", job.source, job.sender, "COUNTDOWN", "Full 15-second PIN-cancellable alarm. Interrupted countdowns restart from 15 after first phone unlock. No reset before a radio-acknowledged location SMS.")
        for (seconds in 15 downTo 1) {
            if (stopped(repo, job.id)) return
            repo.tick(job.id, seconds); status("Factory reset in $seconds seconds, followed by location/SMS checks. Enter your PIN to cancel.", true)
            Thread.sleep(1000)
        }
        alarm.stop(this)
        if (stopped(repo, job.id)) return
        if (repo.updateActive(job.id) { it.copy(phase = WipePhase.WIPING, remaining = 0, detail = "Obtaining GPS and sending the pre-reset SMS. PIN cancellation remains available until the Android reset request is committed.") } == null) return
        status("RESET: sending GPS location before the factory-reset request. PIN cancellation remains available.")
        val fix = LocationFix.obtain(this) { stopped(repo, job.id) }
        if (stopped(repo, job.id)) return
        check(fix != null) { "No usable satellite fix; reset blocked so location cannot be lost before sending" }
        val sent = SmsReplies.send(this, job.replyNumber, "TextWipe RESET pending. ${fix.message}\nAndroid factory reset is next. Adopted storage erasure requested. The previous Google account may be required afterwards.", "RESET") { stopped(repo, job.id) }
        if (stopped(repo, job.id)) return
        check(sent) { "Pre-reset location SMS was not acknowledged by the radio; reset blocked" }
        repo.requestReset(job.id) {
            check(CommandCapabilities.blockers(this, repo, Command.RESET).isEmpty()) { "Reset readiness changed" }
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
