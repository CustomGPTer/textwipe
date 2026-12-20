// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.engine

import android.content.Context
import uk.jj.textwipe.platform.WipeScheduler
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

object CommandGateway {
    private val executor = ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS, ArrayBlockingQueue(32))
    fun submit(context: Context, incoming: IncomingCommand, finished: () -> Unit = {}) {
        try { executor.execute { try { receive(context.applicationContext, incoming) } catch (_: Exception) { /* Fail closed: no executable fallback. */ } finally { finished() } } }
        catch (_: java.util.concurrent.RejectedExecutionException) { finished() }
    }
    private fun receive(context: Context, incoming: IncomingCommand) {
        val repo = CommandRepository.get(context)
        if (!repo.settings.onboarded || !repo.settings.bool("engineEnabled")) return
        if (incoming.transport == Transport.NOTIFICATION && !repo.settings.bool("messageAccess")) return
        val now = System.currentTimeMillis()
        val crossFingerprint = uk.jj.textwipe.security.MessageFingerprint.of("cross-${incoming.parsed.command.name}", incoming.parsed.pin)
        val lastSms = org.json.JSONObject(repo.settings.text("lastSmsEnvelope", "{}"))
        // A plain-SMS notification must not count as a second command or PIN failure.
        if (incoming.transport == Transport.NOTIFICATION && incoming.smsApplication && crossFingerprint == lastSms.optString("signature") && now - lastSms.optLong("time") in 0..15_000) return
        if (incoming.transport == Transport.SMS) repo.settings.put("lastSmsEnvelope", org.json.JSONObject().put("signature", crossFingerprint).put("time", now).toString())
        var guard = repo.guard()
        val fingerprint = uk.jj.textwipe.security.MessageFingerprint.of(incoming.fingerprint, incoming.parsed.pin)
        if (fingerprint in guard.fingerprints) return
        guard = guard.remember(fingerprint)
        if (guard.attempts.blocked(now)) {
            repo.saveGuard(guard)
            repo.record(incoming.parsed.command.name, incoming.transport.name, incoming.sender, "REMOTE INPUT LOCKED", "Remote command input is locked until ${guard.attempts.until}. Further commands are ignored during the one-hour lockout.")
            return
        }
        val pinEpoch = repo.settings.text("pinEpoch", "0")
        if (!repo.settings.verifyPin(incoming.parsed.pin)) {
            guard = guard.failed(now); repo.saveGuard(guard)
            repo.record(incoming.parsed.command.name, incoming.transport.name, incoming.sender, "WRONG PIN", if (guard.attempts.blocked(now)) "Three failures: remote input locked for one hour." else "Incorrect PIN. Message content and PIN were not saved.")
            if (guard.attempts.blocked(now)) uk.jj.textwipe.platform.SmsReplies.alert(context, repo.settings.text("trustedContact"), repo.settings.bool("testMode", true))
            return
        }
        repo.saveGuard(guard.success())
        if (repo.settings.bool("testMode", true)) {
            preview(context, incoming.parsed.command, incoming.transport.name, incoming.sender)
            return
        }
        val command = incoming.parsed.command
        val blockers = uk.jj.textwipe.platform.CommandCapabilities.blockers(context, repo, command).toMutableList()
        if (command == Command.RESET && incoming.replyNumber == null) blockers += "RESET requires an explicit sender number; a notification display name is not a reply address."
        if (repo.job.value?.active == true || uk.jj.textwipe.platform.FolderWipeService.running || uk.jj.textwipe.platform.ActionService.running) blockers += "Another owner command is still running."
        if (blockers.isNotEmpty()) {
            repo.record(command.name, incoming.transport.name, incoming.sender, "BLOCKED", blockers.joinToString("\n"))
            uk.jj.textwipe.platform.SmsReplies.replyLater(context, incoming.replyNumber, "TextWipe ${command.name} blocked: ${blockers.joinToString(" ")}", command.name)
            return
        }
        var queued: String? = null
        try {
            repo.record(command.name, incoming.transport.name, incoming.sender, "AUTHENTICATED", "Queued for a visible owner command. WIPE and RESET require a full 15-second PIN-cancellable alarm.")
            val pending = repo.queue(incoming, pinEpoch); queued = pending.id
            WipeScheduler.schedule(context, pending.id)
        } catch (_: Exception) {
            repo.record(command.name, incoming.transport.name, incoming.sender, "BLOCKED", "Command controls changed, or pending-state/alarm scheduling failed. No fallback action was attempted.")
            queued?.let { id -> repo.updateActive(id) { it.copy(phase = WipePhase.FAILED, detail = "Scheduling failed. No fallback action.") } }
        }
    }
    fun preview(context: Context, command: Command, source: String = "LOCAL PREVIEW", sender: String = "Owner"): CommandPreview {
        val repo = CommandRepository.get(context)
        val blockers = mutableListOf<String>()
        var plan: WipePlan? = null
        if (command == Command.WIPE) {
            blockers += WipeScheduler.blockers(context, repo)
            if (repo.storageGranted() && repo.roots().isNotEmpty()) {
                runCatching { repo.wiper().scan(repo.roots()) }.onSuccess { plan = it; blockers += it.problems }.onFailure { blockers += "Folder scan unavailable. Review the selected folders and storage access." }
            }
        } else blockers += uk.jj.textwipe.platform.CommandCapabilities.blockers(context, repo, command)
        val value = CommandPreview(command, PreviewSteps.forCommand(command), plan?.files?.size ?: 0, plan?.bytes ?: 0, repo.roots(), blockers.distinct())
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
