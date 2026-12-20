// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.engine

import android.content.Context
import android.app.Application
import android.os.Environment
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import uk.jj.textwipe.security.AttemptState
import uk.jj.textwipe.security.EncryptedJsonFile
import uk.jj.textwipe.security.SecureSettings
import java.io.File
import java.nio.file.Paths
import java.util.UUID

enum class WipePhase { PENDING, COUNTDOWN, WIPING, COMPLETE, PARTIAL, CANCELLED, FAILED }
data class PendingWipe(val id: String, val phase: WipePhase, val created: Long, val sender: String, val source: String, val files: Int, val bytes: Long, val completed: Int = 0, val completedBytes: Long = 0, val remaining: Int = 15, val detail: String = "", val oldVolume: Int = -1, val command: Command = Command.WIPE, val replyNumber: String? = null) {
    val active get() = phase in setOf(WipePhase.PENDING, WipePhase.COUNTDOWN, WipePhase.WIPING)
}

class CommandRepository private constructor(private val context: Application) {
    companion object {
        @Volatile private var instance: CommandRepository? = null
        fun get(context: Context): CommandRepository = instance ?: synchronized(this) {
            instance ?: CommandRepository(context.applicationContext as Application).also { instance = it }
        }
    }
    val settings = SecureSettings.get(context).also { it.migrateStage2() }
    private val upgraded = settings.migrateStage3()
    private val historyFile = EncryptedJsonFile(context, "command-history.bin", "textwipe.history.v1", 2 * 1024 * 1024)
    private val jobFile = EncryptedJsonFile(context, "pending-wipe.bin", "textwipe.pending.v1")
    private val planFile = EncryptedJsonFile(context, "wipe-manifest.bin", "textwipe.manifest.v1")
    private val _events = MutableStateFlow(decodeHistory(historyFile.read()))
    val events = _events.asStateFlow()
    private val _job = MutableStateFlow(decodeJob(jobFile.read()))
    val job = _job.asStateFlow()
    private val _preview = MutableStateFlow<CommandPreview?>(null)
    val preview = _preview.asStateFlow()
    private val _revision = MutableStateFlow(0)
    val revision = _revision.asStateFlow()
    init { if (upgraded) _job.value?.takeIf { it.active }?.let { cancel(it.id) } }
    fun changed() { _revision.update { it + 1 } }
    @Synchronized fun changeControls(enabled: Boolean, test: Boolean) {
        check(job.value?.active != true || !enabled) { "Cancel the pending wipe first" }
        if (!enabled) job.value?.takeIf { it.active }?.let { uk.jj.textwipe.platform.WipeScheduler.ownerCancel(context, it.id) }
        settings.updateControls(enabled, test)
        changed()
    }
    @Synchronized fun changePin(pin: String) {
        changeControls(false, true)
        settings.setPin(pin)
        settings.put("remoteGuard", "{}")
        changed()
    }
    @Synchronized fun changeResetConsent(enabled: Boolean) {
        if (!enabled) job.value?.takeIf { it.active && it.command == Command.RESET }?.let { uk.jj.textwipe.platform.WipeScheduler.ownerCancel(context, it.id) }
        check(!enabled || job.value?.active != true) { "Finish or cancel the pending command first" }
        check(!enabled || settings.bool("engineEnabled") && !settings.bool("testMode", true)) { "Enable live input before arming RESET" }
        settings.put("resetConsent", enabled); changed()
    }
    @Synchronized fun sendIfLive(transmit: () -> Unit): Boolean {
        if (!settings.bool("engineEnabled") || settings.bool("testMode", true)) return false
        transmit(); return true
    }

    @Suppress("DEPRECATION") fun volumes(): List<File> = (listOf(Environment.getExternalStorageDirectory()) + context.getExternalFilesDirs(null).filterNotNull().mapNotNull {
        val marker = it.absolutePath.indexOf("/Android/data/")
        if (marker > 0) File(it.absolutePath.substring(0, marker)) else null
    }).filter { it.isDirectory }.map { it.canonicalFile }.distinctBy { it.path }
    fun safety() = FolderSafety(volumes().map { it.toPath() })
    fun wiper() = FolderWiper(safety())
    fun roots(): List<String> = JSONArray(settings.text("wipeRoots", "[]")).let { a -> (0 until a.length()).map { a.getString(it) } }
    @Synchronized fun setRoots(paths: List<String>) {
        check(job.value?.active != true) { "Cancel the pending wipe with your PIN before changing folders" }
        require(paths.size <= 24) { "Select at most 24 folders" }
        val clean = if (paths.isEmpty()) emptyList() else safety().normalise(paths).map { it.toString() }
        settings.saveRoots(JSONArray(clean).toString()); changed()
    }
    fun preset(name: String): List<String> {
        val base = volumes().firstOrNull() ?: return emptyList()
        val names = when (name) {
            "DCIM & Photos" -> listOf("DCIM", "Pictures")
            "Downloads" -> listOf("Download")
            "Documents" -> listOf("Documents")
            else -> listOf("WhatsApp/Media", "Android/media/com.whatsapp/WhatsApp/Media", "Android/media/com.whatsapp.w4b/WhatsApp Business/Media")
        }
        return names.map { File(base, it) }.filter { it.isDirectory }.map { safety().validate(it.toPath()).toString() }
    }
    fun storageGranted(): Boolean = uk.jj.textwipe.platform.CommandCapabilities.sharedStorageAccess(context)

    @Synchronized fun record(command: String, source: String, sender: String, outcome: String, detail: String) {
        val event = HistoryEntry(UUID.randomUUID().toString(), System.currentTimeMillis(), command.take(16), source.take(80), sender.take(100), outcome.take(80), detail.take(12000))
        val next = (listOf(event) + _events.value).take(300).toMutableList()
        val encoded = next.map { JSONObject().put("id", it.id).put("time", it.time).put("command", it.command).put("source", it.source).put("sender", it.sender).put("outcome", it.outcome).put("detail", it.detail) }.toMutableList()
        val sizes = encoded.map { it.toString().toByteArray(Charsets.UTF_8).size }.toMutableList()
        var bytes = sizes.sum() + 1024
        while (bytes > 1_900_000 && next.size > 1) { bytes -= sizes.removeAt(sizes.lastIndex); next.removeAt(next.lastIndex); encoded.removeAt(encoded.lastIndex) }
        val array = JSONArray(encoded)
        historyFile.write(JSONObject().put("version", 1).put("entries", array)); _events.value = next
    }
    @Synchronized fun clearHistory() { check(job.value?.active != true) { "Cancel the pending wipe first" }; historyFile.write(JSONObject().put("version", 1).put("entries", JSONArray())); _events.value = emptyList() }
    private fun decodeHistory(value: JSONObject): List<HistoryEntry> {
        val entries = value.optJSONArray("entries") ?: return emptyList()
        return (0 until entries.length()).map { i -> entries.getJSONObject(i).let { HistoryEntry(it.getString("id"), it.getLong("time"), it.getString("command"), it.getString("source"), it.getString("sender"), it.getString("outcome"), it.getString("detail")) } }
    }

    @Synchronized fun guard(): RemoteGuard {
        val value = JSONObject(settings.text("remoteGuard", "{}"))
        val ids = value.optJSONArray("ids") ?: JSONArray()
        return RemoteGuard(AttemptState(value.optInt("failures"), value.optLong("until")), (0 until ids.length()).map { ids.getString(it) })
    }
    @Synchronized fun saveGuard(guard: RemoteGuard) {
        settings.put("remoteGuard", JSONObject().put("failures", guard.attempts.failures).put("until", guard.attempts.until).put("ids", JSONArray(guard.fingerprints)).toString()); changed()
    }

    fun showPreview(value: CommandPreview) { _preview.value = value; changed() }
    @Synchronized fun queue(incoming: IncomingCommand, pinEpoch: String): PendingWipe {
        check(job.value?.active != true) { "Another wipe is already pending" }
        check(settings.bool("engineEnabled") && !settings.bool("testMode", true) && settings.text("pinEpoch", "0") == pinEpoch) { "Command controls changed during authentication" }
        val command = incoming.parsed.command
        check(command != Command.RESET || settings.bool("resetConsent")) { "Factory reset is not armed" }
        val selected = if (command == Command.WIPE) roots().also { check(it.isNotEmpty() && settings.bool("liveWipeConsent")) { "No armed folders" } } else emptyList()
        val id = UUID.randomUUID().toString()
        if (command == Command.WIPE) writePlan(id, WipePlan(selected.map { FolderRoot(it, "") }, emptyList(), 0, 0, emptyList()))
        return PendingWipe(id, WipePhase.PENDING, System.currentTimeMillis(), incoming.sender, incoming.transport.name, 0, 0, command = command, replyNumber = incoming.replyNumber).also { setJob(it) }
    }
    @Synchronized fun writePlan(id: String, plan: WipePlan) {
        val files = JSONArray()
        plan.files.forEach { files.put(JSONObject().put("root", it.root).put("path", it.relative).put("size", it.size).put("modified", it.modified).put("key", it.key)) }
        val roots = JSONArray()
        plan.roots.forEach { roots.put(JSONObject().put("path", it.path).put("key", it.key)) }
        planFile.write(JSONObject().put("id", id).put("roots", roots).put("files", files).put("bytes", plan.bytes).put("skipped", plan.skipped))
    }
    @Synchronized fun plan(id: String): WipePlan {
        val value = planFile.read(); check(value.getString("id") == id) { "Pending manifest identity mismatch" }
        val roots = value.getJSONArray("roots"); val files = value.getJSONArray("files")
        return WipePlan((0 until roots.length()).map { roots.getJSONObject(it).let { r -> FolderRoot(r.getString("path"), r.getString("key")) } },
            (0 until files.length()).map { files.getJSONObject(it).let { f -> WipeFile(f.getInt("root"), f.getString("path"), f.getLong("size"), f.getLong("modified"), f.getString("key")) } }, value.getLong("bytes"), value.getInt("skipped"), emptyList())
    }
    @Synchronized fun setJob(job: PendingWipe) {
        jobFile.write(JSONObject().put("id", job.id).put("phase", job.phase.name).put("created", job.created).put("sender", job.sender).put("source", job.source).put("files", job.files).put("bytes", job.bytes).put("completed", job.completed).put("completedBytes", job.completedBytes).put("detail", job.detail).put("oldVolume", job.oldVolume).put("command", job.command.name).put("replyNumber", job.replyNumber ?: JSONObject.NULL))
        _job.value = job; changed()
        runCatching { uk.jj.textwipe.platform.BootCheckpoint.save(context, job.active) }
    }
    @Synchronized fun updateActive(id: String, transform: (PendingWipe) -> PendingWipe): PendingWipe? {
        val current = _job.value?.takeIf { it.id == id && it.active } ?: return null
        return transform(current).also { setJob(it) }
    }
    @Synchronized fun tick(id: String, seconds: Int) { _job.value?.takeIf { it.id == id && it.active }?.let { _job.value = it.copy(remaining = seconds) } }
    @Synchronized fun progress(id: String, completed: Int, bytes: Long) { _job.value?.takeIf { it.id == id && it.active }?.let { _job.value = it.copy(completed = completed, completedBytes = bytes) } }
    @Synchronized fun cancel(id: String) {
        val current = _job.value?.takeIf { it.id == id && it.active } ?: return
        // Stop the writer immediately. Audit or disk failure must never deny a valid cancellation.
        val cancelled = current.copy(phase = WipePhase.CANCELLED, detail = "Cancelled by the owner PIN. Completed files cannot be restored.")
        _job.value = cancelled; changed()
        if (runCatching { setJob(cancelled) }.isFailure) {
            val durable = jobFile.discardSafely()
            planFile.delete()
            check(durable) { "Work stopped in this session, but cancellation could not be persisted. Revoke folder access / Device Admin in Android settings before restarting." }
        }
        runCatching { uk.jj.textwipe.platform.BootCheckpoint.save(context, false) }
        runCatching { record(current.command.name, current.source, current.sender, "CANCELLED", "Owner PIN accepted. Remaining work stopped. Already completed actions cannot be undone.") }
    }
    fun stopped(id: String) = _job.value?.let { it.id != id || !it.active } != false
    fun clearPlan() = planFile.delete()
    @Synchronized fun requestReset(id: String, request: () -> Unit): Boolean {
        val current = _job.value?.takeIf { it.id == id && it.active && it.command == Command.RESET } ?: return false
        check(settings.bool("engineEnabled") && !settings.bool("testMode", true) && settings.bool("resetConsent")) { "Reset controls changed" }
        record("RESET", current.source, current.sender, "REQUESTED", "PIN warning completed; location SMS acknowledged by radio. Requesting Android factory reset with adopted-storage erasure. No protection-data bypass or silent flag.")
        // Persist at-most-once commitment before handing control to Android. Never replay a reset after a crash.
        setJob(current.copy(phase = WipePhase.COMPLETE, detail = "Factory reset requested from Android; completion cannot be observed by this app."))
        try { request() } catch (error: Exception) {
            setJob(current.copy(phase = WipePhase.FAILED, detail = "Android refused the reset request.")); throw error
        }
        return true
    }
    private fun decodeJob(value: JSONObject): PendingWipe? = if (!value.has("id")) null else PendingWipe(value.getString("id"), WipePhase.valueOf(value.getString("phase")), value.getLong("created"), value.getString("sender"), value.getString("source"), value.getInt("files"), value.getLong("bytes"), value.optInt("completed"), value.optLong("completedBytes"), detail = value.optString("detail"), oldVolume = value.optInt("oldVolume", -1), command = Command.valueOf(value.optString("command", "WIPE")), replyNumber = if (value.isNull("replyNumber")) null else value.optString("replyNumber").takeIf { it.isNotEmpty() })
}
