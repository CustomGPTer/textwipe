// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.engine

import android.content.Context
import android.app.Application
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import uk.jj.textwipe.BuildConfig
import uk.jj.textwipe.security.AttemptState
import uk.jj.textwipe.security.EncryptedJsonFile
import uk.jj.textwipe.security.SecureSettings
import java.io.File
import java.nio.file.Paths
import java.util.UUID

enum class WipePhase { PENDING, COUNTDOWN, WIPING, COMPLETE, PARTIAL, CANCELLED, FAILED }
data class PendingWipe(val id: String, val phase: WipePhase, val created: Long, val sender: String, val source: String, val files: Int, val bytes: Long, val completed: Int = 0, val completedBytes: Long = 0, val remaining: Int = 15, val detail: String = "", val oldVolume: Int = -1, val command: Command = Command.WIPE, val replyNumber: String? = null, val subscription: Int = -1, val attempts: Int = 0) {
    val active get() = phase in setOf(WipePhase.PENDING, WipePhase.COUNTDOWN, WipePhase.WIPING)
}
/** Result of a PIN typed on the cancel screen. [wait] is the pause in seconds before another try. */
data class CancelAttempt(val accepted: Boolean, val wait: Int = 0)

class CommandRepository private constructor(private val context: Application) {
    companion object {
        @Volatile private var instance: CommandRepository? = null
        fun get(context: Context): CommandRepository = instance ?: synchronized(this) {
            instance ?: CommandRepository(context.applicationContext as Application).also { instance = it }
        }
        /** The repository if it is already loaded. Safe on the main thread; [get] reads and decrypts files. */
        fun peek(): CommandRepository? = instance
        /** A job with no running service after this long never started or was killed. */
        const val START_LIMIT = 120_000L
    }
    val settings = SecureSettings.get(context).also { it.migrateStage2() }
    private val upgraded = settings.migrateStage3()
    init { settings.disarmResetAfterUpdate(BuildConfig.VERSION_CODE) }
    private val historyFile = EncryptedJsonFile(context, "command-history.bin", "textwipe.history.v1", 2 * 1024 * 1024)
    private val jobFile = EncryptedJsonFile(context, "pending-wipe.bin", "textwipe.pending.v1")
    private val planFile = EncryptedJsonFile(context, "wipe-manifest.bin", "textwipe.manifest.v1")
    // Only damaged settings lock the app. A damaged log or pending request is set aside.
    private val loadedHistory = load(historyFile, emptyList(), ::decodeHistory)
    private val loadedJob = load(jobFile, null, ::decodeJob)
    @Volatile private var plannedFolders: Pair<String, List<String>>? = null
    private val _events = MutableStateFlow(loadedHistory.first)
    val events = _events.asStateFlow()
    private val _job = MutableStateFlow(loadedJob.first)
    val job = _job.asStateFlow()
    private val _preview = MutableStateFlow<CommandPreview?>(null)
    val preview = _preview.asStateFlow()
    private val _revision = MutableStateFlow(0)
    val revision = _revision.asStateFlow()
    init {
        if (upgraded) _job.value?.takeIf { it.active }?.let { cancel(it.id) }
        if (loadedHistory.second) record("HISTORY", "SYSTEM", "Phone", "SET ASIDE", "The earlier history could not be read, so a new one was started. Commands are not affected.")
        if (loadedJob.second) record("COMMAND", "SYSTEM", "Phone", "DISCARDED", "A saved pending request could not be read. It will not run.")
    }
    private fun <T> load(file: EncryptedJsonFile, empty: T, decode: (JSONObject) -> T): Pair<T, Boolean> {
        val (value, damaged) = file.readOrSetAside()
        return try { decode(value) to damaged } catch (_: Exception) { file.delete(); empty to true }
    }
    fun changed() { _revision.update { it + 1 } }
    @Synchronized fun changeControls(enabled: Boolean, test: Boolean) {
        check(job.value?.active != true || !enabled) { "Cancel the pending command first" }
        if (!enabled) job.value?.takeIf { it.active }?.let { uk.jj.textwipe.platform.WipeScheduler.ownerCancel(context, it.id) }
        settings.updateControls(enabled, test)
        changed()
    }
    @Synchronized fun changeCommandPin(pin: String) {
        changeControls(false, true)
        settings.setCommandPin(pin)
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
        // Android 10 lets apps read an SD card by path but not change it, so nothing there could be erased.
        .let { if (Build.VERSION.SDK_INT == 29) it.take(1) else it }
    fun safety() = FolderSafety(volumes().map { it.toPath() })
    fun wiper() = FolderWiper(safety())
    fun roots(): List<String> = JSONArray(settings.text("wipeRoots", "[]")).let { a -> (0 until a.length()).map { a.getString(it) } }
    @Synchronized fun setRoots(paths: List<String>) {
        check(job.value?.active != true) { "Cancel the pending command with your app PIN before changing folders" }
        require(paths.distinct().size <= 24) { "Select at most 24 folders" }
        // Only new folders are checked. One that has gone must not stop the list being edited.
        val current = roots().toSet()
        val added = paths.filter { it !in current }.map { path ->
            try { safety().validate(Paths.get(path)) } catch (error: java.io.IOException) { throw IllegalArgumentException("This folder could not be opened: $path", error) }
        }
        val clean = FolderSafety.outermost(paths.filter { it in current }.map { Paths.get(it) } + added).map { it.toString() }
        settings.saveRoots(JSONArray(clean).toString()); changed()
    }
    /** Chosen folders that are not there now, such as one on a removed SD card. Reads storage. */
    fun missingRoots(): List<String> = if (!storageGranted()) emptyList() else volumes().map { it.path }.let { bases -> roots().filterNot { path -> File(path).isDirectory && bases.any { path.startsWith("$it/") } } }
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
        val event = HistoryEntry(UUID.randomUUID().toString(), System.currentTimeMillis(), command.take(16), source.take(80), sender.take(100), outcome.take(80), detail.take(4000))
        val next = (listOf(event) + _events.value).take(300).toMutableList()
        val encoded = next.map { JSONObject().put("id", it.id).put("time", it.time).put("command", it.command).put("source", it.source).put("sender", it.sender).put("outcome", it.outcome).put("detail", it.detail) }.toMutableList()
        val sizes = encoded.map { it.toString().toByteArray(Charsets.UTF_8).size }.toMutableList()
        var bytes = sizes.sum() + 1024
        while (bytes > 1_000_000 && next.size > 1) { bytes -= sizes.removeAt(sizes.lastIndex); next.removeAt(next.lastIndex); encoded.removeAt(encoded.lastIndex) }
        val array = JSONArray(encoded)
        _events.value = next
        // The log never decides whether a command runs, so a failed write is not an error here.
        runCatching { historyFile.write(JSONObject().put("version", 1).put("entries", array)) }
    }
    @Synchronized fun clearHistory() { check(job.value?.active != true) { "Cancel the pending command first" }; historyFile.write(JSONObject().put("version", 1).put("entries", JSONArray())); _events.value = emptyList() }
    private fun decodeHistory(value: JSONObject): List<HistoryEntry> {
        val entries = value.optJSONArray("entries") ?: return emptyList()
        return (0 until entries.length()).map { i -> entries.getJSONObject(i).let { HistoryEntry(it.getString("id"), it.getLong("time"), it.getString("command"), it.getString("source"), it.getString("sender"), it.getString("outcome"), it.getString("detail")) } }
    }

    @Synchronized fun guard(): RemoteGuard {
        val value = JSONObject(settings.text("remoteGuard", "{}"))
        fun list(name: String) = value.optJSONArray(name) ?: JSONArray()
        fun strings(name: String) = list(name).let { a -> (0 until a.length()).map { a.getString(it) } }
        val senders = list("senders").let { a -> (0 until a.length()).associate { i -> a.getJSONObject(i).let { it.getString("key") to AttemptState(it.optInt("failures"), it.optLong("until")) } } }
        return RemoteGuard(senders, list("recent").let { a -> (0 until a.length()).map { a.getLong(it) } }, strings("known"), value.optLong("alerted"), strings("ids"))
    }
    /** Kept in memory even if storage is full, so one text can never run twice while TextWipe is running. */
    @Synchronized fun saveGuard(guard: RemoteGuard) {
        val senders = JSONArray()
        guard.senders.forEach { (key, state) -> senders.put(JSONObject().put("key", key).put("failures", state.failures).put("until", state.until)) }
        settings.putRunning("remoteGuard", JSONObject().put("senders", senders).put("recent", JSONArray(guard.recent)).put("known", JSONArray(guard.known))
            .put("alerted", guard.alerted).put("ids", JSONArray(guard.fingerprints)).toString()); changed()
    }
    /** Proof that commands really reach this phone, and by which route. */
    fun noteArrival(transport: Transport, now: Long) { settings.putRunning("lastArrival", JSONObject().put("route", transport.name).put("time", now).toString()); changed() }
    fun lastArrival(): Pair<String, Long>? = runCatching { JSONObject(settings.text("lastArrival", "{}")).let { if (it.has("time")) it.getString("route") to it.getLong("time") else null } }.getOrNull()
    /** True while the controls that authenticated a command are unchanged. */
    fun stillLive(pinEpoch: String) = settings.bool("engineEnabled") && !settings.bool("testMode", true) && settings.text("pinEpoch", "0") == pinEpoch

    private var cancelFailures = 0
    private var cancelReadyAt = 0L
    /**
     * Checks the app PIN on the cancel screen. The owner is never locked out, but after three wrong
     * tries each further one has to wait a little longer.
     */
    fun tryCancel(id: String, pin: String): CancelAttempt {
        val before = synchronized(this) { ((cancelReadyAt - SystemClock.elapsedRealtime() + 999) / 1000).toInt() }
        if (before > 0) return CancelAttempt(false, before)
        if (settings.verifyAppPin(pin)) {
            synchronized(this) { cancelFailures = 0; cancelReadyAt = 0L }
            uk.jj.textwipe.platform.WipeScheduler.ownerCancel(context, id)
            return CancelAttempt(true)
        }
        return synchronized(this) {
            cancelFailures++
            val pause = if (cancelFailures < 3) 0 else minOf(15, 2 shl minOf(cancelFailures - 3, 3))
            cancelReadyAt = SystemClock.elapsedRealtime() + pause * 1000L
            CancelAttempt(false, pause)
        }
    }

    fun showPreview(value: CommandPreview) { _preview.value = value; changed() }
    @Synchronized fun queue(incoming: IncomingCommand, pinEpoch: String): PendingWipe {
        check(job.value?.active != true) { "Another command is already pending" }
        check(stillLive(pinEpoch)) { "Command controls changed during authentication" }
        val command = incoming.parsed.command
        check(command != Command.RESET || settings.bool("resetConsent")) { "Factory reset is not armed" }
        val selected = if (command == Command.WIPE) roots().also { check(it.isNotEmpty() && settings.bool("liveWipeConsent")) { "No armed folders" } } else emptyList()
        val id = UUID.randomUUID().toString()
        if (command == Command.WIPE) saveFolders(id, selected)
        return PendingWipe(id, WipePhase.PENDING, System.currentTimeMillis(), incoming.sender, incoming.transport.name, 0, 0, command = command, replyNumber = incoming.replyNumber, subscription = incoming.subscription).also { setJob(it) }
    }
    /** Only the folders are saved. Files are listed afresh for every warning, because file numbers can change when storage is mounted again. */
    private fun saveFolders(id: String, folders: List<String>) {
        plannedFolders = id to folders
        val roots = JSONArray()
        folders.forEach { roots.put(JSONObject().put("path", it).put("key", "")) }
        runCatching { planFile.write(JSONObject().put("id", id).put("roots", roots)) }
    }
    @Synchronized fun plannedFolders(id: String): List<String> {
        plannedFolders?.takeIf { it.first == id }?.let { return it.second }
        val value = planFile.read(); check(value.optString("id") == id) { "The saved folder list does not match this request" }
        val roots = value.getJSONArray("roots")
        return (0 until roots.length()).map { roots.getJSONObject(it).getString("path") }
    }
    /**
     * [strict] is for steps that must be on disk before anything else happens. Otherwise full storage
     * must not stop an authenticated command: it runs, but could not resume after a restart.
     */
    @Synchronized fun setJob(job: PendingWipe, strict: Boolean = false) {
        val saved = runCatching { jobFile.write(JSONObject().put("id", job.id).put("phase", job.phase.name).put("created", job.created).put("sender", job.sender).put("source", job.source).put("files", job.files).put("bytes", job.bytes).put("completed", job.completed).put("completedBytes", job.completedBytes).put("detail", job.detail).put("oldVolume", job.oldVolume).put("command", job.command.name).put("replyNumber", job.replyNumber ?: JSONObject.NULL).put("subscription", job.subscription).put("attempts", job.attempts)) }
        if (strict) saved.getOrThrow()
        // A finished request that could not be saved must not come back as a pending one after a restart.
        if (saved.isFailure && !job.active) runCatching { jobFile.discardSafely() }
        _job.value = job; changed()
        runCatching { uk.jj.textwipe.platform.BootCheckpoint.save(context, job.active) }
        if (!job.active) clearPlan()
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
        val cancelled = current.copy(phase = WipePhase.CANCELLED, detail = "Cancelled with the app PIN. Completed files cannot be restored.")
        _job.value = cancelled; changed()
        if (runCatching { setJob(cancelled, strict = true) }.isFailure) {
            val durable = jobFile.discardSafely()
            planFile.delete()
            check(durable) { "Work stopped in this session, but cancellation could not be persisted. Revoke folder access / Device Admin in Android settings before restarting." }
        }
        runCatching { uk.jj.textwipe.platform.BootCheckpoint.save(context, false) }
        runCatching { record(current.command.name, current.source, current.sender, "CANCELLED", "App PIN accepted. Remaining work stopped. Already completed actions cannot be undone.") }
    }
    fun stopped(id: String) = _job.value?.let { it.id != id || !it.active } != false
    private fun clearPlan() { plannedFolders = null; runCatching { planFile.delete() } }
    /** Ends a request that a newer command replaces, or one that never ran. */
    @Synchronized fun retire(id: String, reason: String) {
        val current = updateActive(id) { it.copy(phase = WipePhase.FAILED, detail = reason) } ?: return
        record(current.command.name, current.source, current.sender, "REPLACED", reason)
    }
    @Synchronized fun requestReset(id: String, request: () -> Unit): Boolean {
        val current = _job.value?.takeIf { it.id == id && it.active && it.command == Command.RESET } ?: return false
        check(settings.bool("engineEnabled") && !settings.bool("testMode", true) && settings.bool("resetConsent")) { "Reset controls changed" }
        record("RESET", current.source, current.sender, "REQUESTED", "PIN warning completed; location SMS acknowledged by radio. Requesting Android factory reset with adopted-storage erasure. No protection-data bypass or silent flag.")
        // Persist at-most-once commitment before handing control to Android. Never replay a reset after a crash.
        setJob(current.copy(phase = WipePhase.COMPLETE, detail = "Factory reset requested from Android; completion cannot be observed by this app."), strict = true)
        try { request() } catch (error: Exception) {
            setJob(current.copy(phase = WipePhase.FAILED, detail = "Android refused the reset request.")); throw error
        }
        return true
    }
    private fun decodeJob(value: JSONObject): PendingWipe? = if (!value.has("id")) null else PendingWipe(value.getString("id"), WipePhase.valueOf(value.getString("phase")), value.getLong("created"), value.getString("sender"), value.getString("source"), value.getInt("files"), value.getLong("bytes"), value.optInt("completed"), value.optLong("completedBytes"), detail = value.optString("detail"), oldVolume = value.optInt("oldVolume", -1), command = Command.valueOf(value.optString("command", "WIPE")), replyNumber = if (value.isNull("replyNumber")) null else value.optString("replyNumber").takeIf { it.isNotEmpty() }, subscription = value.optInt("subscription", -1), attempts = value.optInt("attempts"))
}
