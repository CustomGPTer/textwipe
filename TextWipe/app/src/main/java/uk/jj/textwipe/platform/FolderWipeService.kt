// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.platform

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.IBinder
import android.os.PowerManager
import uk.jj.textwipe.engine.*
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class FolderWipeService : Service() {
    companion object { @Volatile var running = false; private set }
    private val worker = Executors.newSingleThreadExecutor()
    private val busy = AtomicBoolean(false)
    private val alarm = AlarmAudio()
    private var lock: PowerManager.WakeLock? = null
    private var activeId: String? = null
    @Volatile private var destroyed = false
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val repo = runCatching { CommandRepository.get(this) }.getOrNull() ?: run { stopSelf(); return START_NOT_STICKY }
        val pending = repo.job.value?.takeIf { it.active && it.command == Command.WIPE } ?: run { stopSelf(); return START_NOT_STICKY }
        val id = intent?.getStringExtra("id") ?: pending.id
        if (id != pending.id) return START_NOT_STICKY
        if (!busy.compareAndSet(false, true)) {
            if (activeId != id) runCatching { WipeScheduler.schedule(this, id) }
            return START_STICKY
        }
        activeId = id; running = true
        WipeScheduler.channels(this)
        try {
            startForeground(WipeScheduler.NOTIFICATION_ID, WipeScheduler.notification(this, "Checking the selected folders. Enter your PIN to cancel.", true), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC or (if (CommandCapabilities.locationAllowed(this)) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0))
            worker.execute { runWipe(repo, id) }
        } catch (_: Exception) {
            runCatching {
                repo.record("WIPE", pending.source, pending.sender, "START BLOCKED", "Android refused the foreground task. No files were changed.")
                repo.updateActive(id) { it.copy(phase = WipePhase.FAILED, detail = "Android refused the foreground task. Nothing deleted.") }
            }
            running = false; stopSelf(); return START_NOT_STICKY
        }
        return START_STICKY
    }
    @SuppressLint("WakelockTimeout")
    private fun runWipe(repo: CommandRepository, id: String) {
        try {
            check(repo.settings.bool("engineEnabled") && !repo.settings.bool("testMode", true)) { "Command input paused" }
            val blockers = WipeScheduler.blockers(this, repo)
            check(blockers.isEmpty()) { blockers.joinToString("\n") }
            lock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "TextWipe:FolderWipe").apply { acquire(2 * 60 * 60 * 1000L) }
            var plan = repo.plan(id)
            if (plan.roots.any { it.key.isEmpty() }) {
                plan = repo.wiper().scan(plan.roots.map { it.path })
                check(plan.problems.isEmpty()) { plan.problems.joinToString("\n") }
                if (repo.stopped(id)) return
                repo.writePlan(id, plan)
            }
            if (repo.stopped(id)) return
            check(plan.files.isNotEmpty()) { "No regular files were found. Nothing was deleted." }
            if (destroyed || repo.stopped(id) || Thread.currentThread().isInterrupted) return
            val audio = getSystemService(AudioManager::class.java)
            check(!audio.isVolumeFixed) { "Alarm volume cannot be controlled on this device" }
            val old = repo.job.value?.oldVolume?.takeIf { it >= 0 } ?: audio.getStreamVolume(AudioManager.STREAM_ALARM)
            if (repo.updateActive(id) { it.copy(phase = WipePhase.COUNTDOWN, files = plan.files.size, bytes = plan.bytes, remaining = 15, oldVolume = old) } == null) return
            if (destroyed || Thread.currentThread().isInterrupted || repo.stopped(id)) return
            alarm.start(this, old) { !destroyed && !Thread.currentThread().isInterrupted && !repo.stopped(id) }
            repo.record("WIPE", repo.job.value?.source.orEmpty(), repo.job.value?.sender.orEmpty(), "COUNTDOWN", "${plan.files.size} snapshotted files / ${plan.bytes} bytes. A fresh 15-second alarm also applies after an interruption. New or changed files and non-regular items are retained.")
            for (remaining in 15 downTo 1) {
                if (repo.stopped(id)) return
                repo.tick(id, remaining)
                getSystemService(NotificationManager::class.java).notify(WipeScheduler.NOTIFICATION_ID, WipeScheduler.notification(this, "Folder wipe in $remaining seconds. Enter your PIN to cancel.", true))
                Thread.sleep(1000)
            }
            if (repo.stopped(id)) return
            check(WipeScheduler.blockers(this, repo).isEmpty()) { "Required permission or alarm access changed during countdown" }
            stopAlarm()
            if (repo.updateActive(id) { it.copy(phase = WipePhase.WIPING, remaining = 0) } == null) return
            getSystemService(NotificationManager::class.java).notify(WipeScheduler.NOTIFICATION_ID, WipeScheduler.notification(this, "Overwriting once, flushing and deleting selected files. Open to stop remaining work with your PIN.", false))
            val result = repo.wiper().execute(plan, { repo.stopped(id) || Thread.currentThread().isInterrupted }) { files, bytes -> repo.progress(id, files, bytes) }
            val summary = "Deleted ${result.deleted}/${plan.files.size} files; ${result.bytes} bytes overwritten and deleted. Skipped ${result.skipped}; failed ${result.failed}. ${result.notes.joinToString("\n")}".trim()
            val current = repo.job.value
            if (current?.id == id && current.active) {
                val phase = if (result.stopped) WipePhase.CANCELLED else if (result.failed > 0 || result.skipped > 0) WipePhase.PARTIAL else WipePhase.COMPLETE
                repo.record("WIPE", current.source, current.sender, phase.name, summary)
                repo.updateActive(id) { it.copy(phase = phase, completed = result.deleted, completedBytes = result.bytes, detail = summary) }
                val fix = runCatching { LocationFix.obtain(this) { destroyed || Thread.currentThread().isInterrupted || repo.settings.bool("testMode", true) || !repo.settings.bool("engineEnabled") } }.getOrNull()
                SmsReplies.send(this, current.replyNumber, "TextWipe WIPE ${phase.name}: deleted ${result.deleted}/${plan.files.size} selected files. Skipped ${result.skipped}; failed ${result.failed}.\n${fix?.message ?: "GPS location unavailable."}", "WIPE") { destroyed || Thread.currentThread().isInterrupted || repo.settings.bool("testMode", true) || !repo.settings.bool("engineEnabled") }
            }
            repo.clearPlan()
        } catch (_: InterruptedException) {
            // Android may restart this pending job; it must begin another full countdown.
        } catch (error: Exception) {
            runCatching {
                val current = repo.job.value?.takeIf { it.id == id && it.active } ?: return@runCatching
                val detail = "Stopped safely: ${error.message?.take(500) ?: "Storage or alarm failure"}. ${current.completed} files were completed in this session; completed overwrites cannot be undone."
                repo.record("WIPE", current.source, current.sender, "FAILED", detail)
                repo.updateActive(id) { it.copy(phase = WipePhase.FAILED, detail = detail) }
                if (!repo.settings.bool("testMode", true) && repo.settings.bool("engineEnabled")) SmsReplies.replyLater(this, current.replyNumber, "TextWipe WIPE stopped safely. ${current.completed} files completed this session; earlier completed overwrites cannot be undone. Review History.", "WIPE")
            }
        } finally {
            stopAlarm()
            releaseWake()
            running = false
            stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
        }
    }
    private fun stopAlarm() { alarm.stop(this) }
    @Synchronized private fun releaseWake() { val current = lock; lock = null; current?.let { if (it.isHeld) it.release() } }
    override fun onTimeout(startId: Int, fgsType: Int) {
        activeId?.let { id -> runCatching { CommandRepository.get(this).updateActive(id) { it.copy(phase = WipePhase.FAILED, detail = "Android stopped the foreground task. Already completed files cannot be recovered.") } } }
        worker.shutdownNow(); stopSelf()
    }
    override fun onDestroy() {
        destroyed = true
        worker.shutdownNow()
        stopAlarm()
        releaseWake()
        running = false; super.onDestroy()
    }
}
