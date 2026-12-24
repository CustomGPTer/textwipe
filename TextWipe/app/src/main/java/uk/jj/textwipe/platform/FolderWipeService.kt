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
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import uk.jj.textwipe.engine.*
import uk.jj.textwipe.security.StorageReserve
import java.io.File
import java.util.concurrent.Executors

class FolderWipeService : Service() {
    companion object { @Volatile var running = false; private set }
    private val worker = Executors.newSingleThreadExecutor()
    private var alarm = AlarmAudio()
    private var lock: PowerManager.WakeLock? = null
    @Volatile private var activeId: String? = null
    @Volatile private var destroyed = false
    @Volatile private var shown = "Checking the selected folders. Enter your app PIN to cancel."
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val requested = intent?.getStringExtra("id")
        // Always shown first: Android ends the app if this service returns without it.
        try {
            WipeScheduler.channels(this)
            // Android 15 refuses a data-sync service soon after a restart, when a waiting WIPE resumes.
            val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            startForeground(WipeScheduler.WIPE_NOTICE, WipeScheduler.notification(this, shown, CommandRepository.peek()?.job?.value?.active != false), type)
        } catch (_: Exception) {
            val app = applicationContext
            worker.execute { runCatching { (requested ?: CommandRepository.get(app).job.value?.id)?.let { WipeScheduler.retryOrFail(app, it) } }; stopSelf(startId) }
            return START_NOT_STICKY
        }
        worker.execute {
            try {
                val repo = CommandRepository.get(this)
                repo.job.value?.takeIf { it.active && it.command == Command.WIPE && (requested == null || it.id == requested) }?.let { running = true; activeId = it.id; runWipe(repo, it) }
            } catch (_: Exception) { /* Without readable settings there is nothing to run. */ }
            finally { running = false; StorageReserve.prepare(applicationContext); if (stopSelfResult(startId)) stopForeground(STOP_FOREGROUND_REMOVE) }
        }
        return START_STICKY
    }
    private fun show(text: String, urgent: Boolean) { shown = text; getSystemService(NotificationManager::class.java).notify(WipeScheduler.WIPE_NOTICE, WipeScheduler.notification(this, text, urgent)) }
    /** Just after a restart, gives shared storage and any SD card up to two minutes to appear. */
    private fun waitForStorage(folders: List<String>, stopped: () -> Boolean) {
        val limit = System.nanoTime() + 120_000_000_000L
        while (CommandCapabilities.justStarted() && System.nanoTime() < limit && !stopped() && !folders.all { File(it).isDirectory }) Thread.sleep(500)
    }
    @SuppressLint("WakelockTimeout")
    private fun runWipe(repo: CommandRepository, job: PendingWipe) {
        val id = job.id
        val interrupted = { destroyed || Thread.currentThread().isInterrupted }
        alarm = AlarmAudio()
        try {
            check(repo.settings.bool("engineEnabled") && !repo.settings.bool("testMode", true)) { "Command input paused" }
            WipeScheduler.blockers(this, repo).let { check(it.isEmpty()) { it.joinToString("\n") } }
            lock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "TextWipe:FolderWipe").apply { acquire(2 * 60 * 60 * 1000L) }
            val folders = repo.plannedFolders(id)
            waitForStorage(folders) { interrupted() || repo.stopped(id) }
            val wiper = repo.wiper()
            // Listed afresh for every warning. Lists from before a restart cannot be trusted.
            val plan = wiper.scan(folders)
            if (interrupted() || repo.stopped(id)) return
            check(plan.files.isNotEmpty()) { "No files were found to erase. Nothing was deleted. ${plan.problems.joinToString("; ")}".trim() }
            val audio = getSystemService(AudioManager::class.java)
            check(!audio.isVolumeFixed) { "Alarm volume cannot be controlled on this device" }
            val old = repo.job.value?.oldVolume?.takeIf { it >= 0 } ?: audio.getStreamVolume(AudioManager.STREAM_ALARM)
            if (repo.updateActive(id) { it.copy(phase = WipePhase.COUNTDOWN, files = plan.total, bytes = plan.bytes, remaining = 15, oldVolume = old) } == null) return
            if (interrupted() || repo.stopped(id)) return
            alarm.start(this, old) { !interrupted() && !repo.stopped(id) }
            repo.record("WIPE", job.source, job.sender, "COUNTDOWN", "${plan.total} files / ${plan.bytes} bytes listed. A fresh 15-second alarm also applies after an interruption. Changed files and non-regular items are kept.${if (plan.problems.isEmpty()) "" else "\nPassed over: ${plan.problems.joinToString("; ")}"}")
            for (remaining in 15 downTo 1) {
                if (repo.stopped(id)) return
                repo.tick(id, remaining)
                show("Folder wipe in $remaining seconds. Enter your app PIN to cancel.", true)
                Thread.sleep(1000)
            }
            if (repo.stopped(id)) return
            check(WipeScheduler.blockers(this, repo).isEmpty()) { "Required permission or alarm access changed during countdown" }
            alarm.stop(this)
            if (repo.updateActive(id) { it.copy(phase = WipePhase.WIPING, remaining = 0) } == null) return
            show("Overwriting once, flushing and deleting selected files. Open to stop remaining work with your app PIN.", false)
            val result = wiper.wipeAll(folders, plan, { repo.stopped(id) || interrupted() }) { files, bytes -> repo.progress(id, files, bytes) }
            // Android ended the service part way through. The request stays, and starts again with a full warning.
            if (result.stopped && interrupted()) return
            if (repo.stopped(id)) return
            val phase = if (result.stopped) WipePhase.CANCELLED else if (result.failed > 0 || result.skipped > 0 || result.notes.isNotEmpty()) WipePhase.PARTIAL else WipePhase.COMPLETE
            val summary = "Deleted ${result.deleted}/${maxOf(plan.total, result.deleted)} files; ${result.bytes} bytes overwritten and deleted. Skipped ${result.skipped}; failed ${result.failed}. ${result.notes.joinToString("\n")}".trim()
            repo.updateActive(id) { it.copy(phase = phase, files = maxOf(plan.total, result.deleted), completed = result.deleted, completedBytes = result.bytes, detail = summary) }
            repo.record("WIPE", job.source, job.sender, phase.name, summary)
            val missing = plan.problems.count { it.startsWith("Folder not available") }
            ReplyService.start(this, ReplyRequest("WIPE", job.replyNumber, job.subscription, "WIPE ${phase.name}: deleted ${result.deleted}/${maxOf(plan.total, result.deleted)} selected files. Skipped ${result.skipped}; failed ${result.failed}.${if (missing > 0) " $missing chosen folder(s) not found." else ""}", job.source, job.sender, System.currentTimeMillis()))
        } catch (_: InterruptedException) {
            // Android may restart this pending job; it must begin another full countdown.
        } catch (error: Exception) {
            val done = repo.job.value?.takeIf { it.id == id }?.completed ?: 0
            val detail = "Stopped safely: ${error.message?.take(500)?.trimEnd('.') ?: "Storage or alarm failure"}. $done files were completed in this session; completed overwrites cannot be undone."
            // Free the slot first, so that nothing later can leave this request blocking others.
            if (runCatching { repo.updateActive(id) { it.copy(phase = WipePhase.FAILED, detail = detail) } }.getOrNull() == null) return
            repo.record("WIPE", job.source, job.sender, "FAILED", detail)
            if (!repo.settings.bool("testMode", true) && repo.settings.bool("engineEnabled")) SmsReplies.replyLater(this, job.replyNumber, "TextWipe WIPE stopped: ${error.message?.take(200)?.trimEnd('.') ?: "storage or alarm failure"}. $done files completed this session. Review History.", "WIPE", job.subscription)
        } finally {
            alarm.stop(this)
            if (!alarm.started) AlarmAudio.restoreLevel(this, job.oldVolume)
            releaseWake()
        }
    }
    @Synchronized private fun releaseWake() { val current = lock; lock = null; current?.let { if (it.isHeld) it.release() } }
    override fun onTimeout(startId: Int, fgsType: Int) {
        activeId?.let { id -> runCatching { CommandRepository.peek()?.updateActive(id) { it.copy(phase = WipePhase.FAILED, detail = "Android stopped the foreground task. Already completed files cannot be recovered.") } } }
        worker.shutdownNow(); stopSelf()
    }
    override fun onDestroy() {
        destroyed = true
        worker.shutdownNow()
        alarm.stop(this)
        releaseWake()
        running = false; super.onDestroy()
    }
}
