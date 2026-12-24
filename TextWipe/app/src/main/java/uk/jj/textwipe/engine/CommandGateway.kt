// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.engine

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.os.SystemClock
import uk.jj.textwipe.platform.ActionService
import uk.jj.textwipe.platform.AlarmAudio
import uk.jj.textwipe.platform.CommandCapabilities
import uk.jj.textwipe.platform.FolderWipeService
import uk.jj.textwipe.platform.ReplyRequest
import uk.jj.textwipe.platform.ReplyService
import uk.jj.textwipe.platform.SmsReplies
import uk.jj.textwipe.platform.WipeScheduler
import uk.jj.textwipe.security.MessageFingerprint
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Every incoming command passes through here, one at a time and away from the main thread.
 *
 * LOCK and LOCATE act at once and never wait for another command. RING, WIPE and RESET share one
 * slot: a newer command replaces a ring, but nothing replaces a WIPE or RESET that is running.
 */
object CommandGateway {
    private val executor = ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS, ArrayBlockingQueue(32))
    fun task(finished: () -> Unit = {}, block: () -> Unit) {
        try { executor.execute { try { block() } catch (_: Exception) { /* Fail closed: no executable fallback. */ } finally { finished() } } }
        catch (_: java.util.concurrent.RejectedExecutionException) { finished() }
    }
    fun submit(context: Context, incoming: IncomingCommand, finished: () -> Unit = {}) = task(finished) { receive(context.applicationContext, incoming) }

    private fun clock(time: Long) = DateTimeFormatter.ofPattern("HH:mm, dd MMM").withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(time))
    private fun receive(context: Context, incoming: IncomingCommand) {
        val repo = CommandRepository.get(context)
        if (!repo.settings.onboarded || !repo.settings.bool("engineEnabled")) return
        if (incoming.transport == Transport.NOTIFICATION && !repo.settings.bool("messageAccess")) return
        val now = System.currentTimeMillis()
        val command = incoming.parsed.command
        val route = incoming.transport.name
        val crossFingerprint = MessageFingerprint.of("cross-${command.name}", incoming.parsed.pin)
        val lastSms = org.json.JSONObject(repo.settings.text("lastSmsEnvelope", "{}"))
        var guard = repo.guard()
        val fingerprint = MessageFingerprint.of(incoming.fingerprint, incoming.parsed.pin)
        if (fingerprint in guard.fingerprints) return
        guard = guard.remember(fingerprint)
        // A plain-SMS notification must not count as a second command or PIN failure. It is remembered,
        // so it is still ignored if the messaging app shows the same notification again later.
        if (incoming.transport == Transport.NOTIFICATION && incoming.smsApplication && crossFingerprint == lastSms.optString("signature") && now - lastSms.optLong("time") in 0..15_000) { repo.saveGuard(guard); return }
        if (incoming.transport == Transport.SMS) repo.settings.putRunning("lastSmsEnvelope", org.json.JSONObject().put("signature", crossFingerprint).put("time", now).toString())
        val sender = SenderKey.of(incoming.sender)
        val contact = repo.settings.text("trustedContact")
        val until = guard.blockedUntil(sender, now, contact.takeIf { it.isNotBlank() }?.let(SenderKey::of))
        if (until > now) {
            repo.saveGuard(guard)
            repo.record(command.name, route, incoming.sender, "REMOTE INPUT LOCKED", "Too many wrong PINs. Commands from this sender are ignored until ${clock(until)}.")
            return
        }
        val pinEpoch = repo.settings.text("pinEpoch", "0")
        if (!repo.settings.verifyCommandPin(incoming.parsed.pin)) {
            guard = guard.failed(sender, now)
            val locked = guard.senders[sender]?.blocked(now) == true
            val alert = (locked || guard.slowedUntil(now) > now) && now - guard.alerted !in 0 until RemoteGuard.HOUR
            if (alert) guard = guard.copy(alerted = now)
            repo.saveGuard(guard)
            repo.record(command.name, route, incoming.sender, "WRONG PIN", if (locked) "Three wrong PINs. This sender is locked out for one hour. Other senders are not affected." else "Incorrect PIN. Message content and PIN were not saved.")
            if (alert) SmsReplies.alert(context, contact, incoming.sender, repo.settings.bool("testMode", true))
            return
        }
        repo.saveGuard(guard.success(sender))
        repo.noteArrival(incoming.transport, now)
        if (repo.settings.bool("testMode", true)) {
            preview(context, command, route, incoming.sender)
            return
        }
        // Only if Android paused the app in the middle of the check. Hours later, nobody expects it to run.
        if (incoming.received > 0 && SystemClock.elapsedRealtime() - incoming.received > 15 * 60_000L) {
            repo.record(command.name, route, incoming.sender, "TOO LATE", "Android paused TextWipe for more than 15 minutes while it checked this command, so it was not run.")
            SmsReplies.replyLater(context, incoming.replyNumber, "TextWipe ${command.name} was not run, because Android held it back for more than 15 minutes. Send it again.", command.name, incoming.subscription)
            return
        }
        val blockers = CommandCapabilities.blockers(context, repo, command, incoming.subscription).toMutableList()
        if (command == Command.RESET && incoming.replyNumber == null) blockers += "RESET requires an explicit sender number; a notification display name is not a reply address."
        val slotted = command in setOf(Command.RING, Command.WIPE, Command.RESET)
        if (slotted && blockers.isEmpty() && !freeSlot(context, repo, command, now)) blockers += "A ${repo.job.value?.command?.name ?: "WIPE"} is already running."
        if (blockers.isNotEmpty()) {
            repo.record(command.name, route, incoming.sender, "BLOCKED", blockers.joinToString("\n"))
            SmsReplies.replyLater(context, incoming.replyNumber, "TextWipe ${command.name} blocked: ${blockers.joinToString(" ")}", command.name, incoming.subscription)
            return
        }
        if (!repo.stillLive(pinEpoch)) return
        when (command) {
            Command.LOCK -> lock(context, repo, incoming)
            Command.LOCATE -> {
                repo.record(command.name, route, incoming.sender, "AUTHENTICATED", "Finding this phone by satellite GPS, for up to 30 seconds.")
                ReplyService.start(context, ReplyRequest(command.name, incoming.replyNumber, incoming.subscription, "", route, incoming.sender, now))
            }
            else -> begin(context, repo, incoming, pinEpoch)
        }
    }
    /** Locks first. Finding the phone and sending the reply follow separately and hold nothing up. */
    private fun lock(context: Context, repo: CommandRepository, incoming: IncomingCommand) {
        val route = incoming.transport.name
        try { context.getSystemService(DevicePolicyManager::class.java).lockNow() } catch (_: Exception) {
            repo.record("LOCK", route, incoming.sender, "FAILED", "Android refused to lock the screen. Check Device Admin.")
            SmsReplies.replyLater(context, incoming.replyNumber, "TextWipe LOCK failed. Android refused the screen-lock request.", "LOCK", incoming.subscription)
            return
        }
        repo.record("LOCK", route, incoming.sender, "LOCK REQUESTED", "Android accepted the screen-lock request.")
        ReplyService.start(context, ReplyRequest("LOCK", incoming.replyNumber, incoming.subscription, "LOCK: Android accepted the screen-lock request.", route, incoming.sender, System.currentTimeMillis()))
    }
    /** Makes room for a new RING, WIPE or RESET. Returns false if one that must not be replaced is running. */
    private fun freeSlot(context: Context, repo: CommandRepository, command: Command, now: Long): Boolean {
        val running = { ActionService.running || FolderWipeService.running }
        repo.job.value?.takeIf { it.active }?.let { old ->
            val neverRan = !running() && now - old.created !in 0..CommandRepository.START_LIMIT
            if (old.command != Command.RING && !neverRan) return false
            repo.retire(old.id, if (neverRan) "This request never ran. A newer ${command.name} replaced it." else "Stopped by a newer ${command.name} command.")
            WipeScheduler.cancel(context, old.id)
            if (!running()) AlarmAudio.restoreLevel(context, old.oldVolume)
        }
        // Let a ring put the alarm volume back before the next command raises it.
        val limit = System.nanoTime() + 3_000_000_000L
        while (running() && System.nanoTime() < limit) Thread.sleep(50)
        return !running()
    }
    private fun begin(context: Context, repo: CommandRepository, incoming: IncomingCommand, pinEpoch: String) {
        val command = incoming.parsed.command
        var queued: String? = null
        try {
            repo.record(command.name, incoming.transport.name, incoming.sender, "AUTHENTICATED", if (command == Command.RING) "Starting the alarm." else "Starting. A full 15-second warning comes first, and the app PIN cancels it.")
            val pending = repo.queue(incoming, pinEpoch); queued = pending.id
            WipeScheduler.launch(context, pending.id)
        } catch (_: Exception) {
            repo.record(command.name, incoming.transport.name, incoming.sender, "BLOCKED", "Command controls changed, or the command could not be started. No fallback action was attempted.")
            queued?.let { id -> repo.updateActive(id) { it.copy(phase = WipePhase.FAILED, detail = "The command could not be started. No fallback action.") } }
        }
    }
    fun preview(context: Context, command: Command, source: String = "LOCAL PREVIEW", sender: String = "Owner"): CommandPreview {
        val repo = CommandRepository.get(context)
        val blockers = mutableListOf<String>()
        var plan: WipePlan? = null
        if (command == Command.WIPE) {
            blockers += WipeScheduler.blockers(context, repo)
            if (repo.storageGranted() && repo.roots().isNotEmpty()) {
                runCatching { repo.wiper().scan(repo.roots()) }.onSuccess { plan = it; blockers += it.problems }.onFailure { blockers += it.message ?: "The chosen folders could not be read. Review the folders and storage access." }
            }
        } else blockers += uk.jj.textwipe.platform.CommandCapabilities.blockers(context, repo, command)
        val value = CommandPreview(command, PreviewSteps.forCommand(command), plan?.total ?: 0, plan?.bytes ?: 0, repo.roots(), blockers.distinct())
        val detail = buildString {
            append("DRY RUN ONLY. No files overwritten/deleted, no alarm, no volume changes, no GPS, no SMS and no device action.\n")
            value.steps.forEachIndexed { index, text -> append("${index + 1}. $text\n") }
            if (command == Command.WIPE) append("Snapshot: ${value.files} files / ${value.bytes} bytes.\nFolders:\n${value.folders.joinToString("\n")}\n")
            if (value.blockers.isNotEmpty()) append("Readiness:\n${value.blockers.joinToString("\n")}")
        }
        repo.record(command.name, source, sender, "DRY RUN", detail); repo.showPreview(value)
        return value
    }
}
