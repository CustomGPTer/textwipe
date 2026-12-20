// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.ui

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.jj.textwipe.engine.*
import uk.jj.textwipe.platform.CommandCapabilities
import uk.jj.textwipe.platform.ActionService
import uk.jj.textwipe.platform.FolderWipeService
import uk.jj.textwipe.platform.WipeCountdownActivity
import uk.jj.textwipe.platform.WipeScheduler
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

fun bytesLabel(bytes: Long): String = when { bytes >= 1_073_741_824 -> String.format(Locale.UK, "%.2f GB", bytes / 1_073_741_824.0); bytes >= 1_048_576 -> String.format(Locale.UK, "%.1f MB", bytes / 1_048_576.0); bytes >= 1024 -> String.format(Locale.UK, "%.1f KB", bytes / 1024.0); else -> "$bytes bytes" }
private data class ControlChange(val enabled: Boolean, val test: Boolean)

@Composable fun CommandControlsScreen(repo: CommandRepository, onFolders: () -> Unit, onAccess: () -> Unit, onListener: () -> Unit, onSettings: () -> Unit = {}, remoteLocked: Boolean = false) {
    val context = LocalContext.current
    val revision by repo.revision.collectAsStateWithLifecycle()
    val job by repo.job.collectAsStateWithLifecycle()
    val preview by repo.preview.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var change by remember { mutableStateOf<ControlChange?>(null) }
    var resetChange by remember { mutableStateOf<Boolean?>(null) }
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    var openedPreview by remember { mutableStateOf<CommandPreview?>(null) }
    val enabled = remember(revision) { repo.settings.bool("engineEnabled") }
    val testing = remember(revision) { repo.settings.bool("testMode", true) }
    val blockers = remember(revision) { WipeScheduler.blockers(context, repo) }
    val baseReady = remember(revision) { WipeScheduler.commonBlockers(context, false).isEmpty() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(22.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        item { PageHeading("OWNER COMMANDS", "Deliberate control.", "A command word, a space, and your PIN. Input is accepted from any number only after you enable it.") }
        item {
            GlassCard {
                StatusPill(if (!enabled) "INPUT PAUSED" else if (remoteLocked) "INPUT LOCKED" else if (testing) "TEST MODE" else if (baseReady) "ARMED" else "NEEDS ATTENTION", enabled && !remoteLocked && !testing && baseReady)
                if (remoteLocked) Text("Remote input unlocks at ${Instant.ofEpochMilli(repo.guard().attempts.until).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm, dd MMM"))}. The correct PIN still cancels a pending warning.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f)) { Text("Receive commands", style = MaterialTheme.typography.titleMedium); Text("A fresh PIN is required to change this control.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    Switch(enabled, { change = ControlChange(it, if (!it) true else testing) })
                }
                HorizontalDivider()
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f)) { Text("Test mode", style = MaterialTheme.typography.titleMedium); Text("Every command becomes a read-only preview. No alarms, volume changes, GPS, SMS or deletion.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    Switch(testing, { change = ControlChange(enabled, it) }, enabled = job?.active != true)
                }
                Text("LOCK, RING and LOCATE use their own readiness checks. WIPE affects only chosen folders. RESET needs separate arming below. SMS charges may apply; GPS and radio delivery are subject to reception.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            }
        }
        job?.takeIf { it.active }?.let { current -> item {
            GlassCard {
                Eyebrow("PENDING OWNER REQUEST", MaterialTheme.colorScheme.error)
                Text("${current.command.name} · ${if (current.phase == WipePhase.WIPING) "In progress" else "Pending"}", style = MaterialTheme.typography.titleLarge)
                Text("Open the warning to cancel or stop remaining work with your PIN. Closing the warning does not cancel it.")
                PrimaryButton("Open command controls") { context.startActivity(Intent(context, WipeCountdownActivity::class.java)) }
                if (!FolderWipeService.running && !ActionService.running) OutlinedButton(onClick = { runCatching { WipeScheduler.schedule(context, current.id) }.onFailure { notice = "Restore alarm permission in Access before resuming. Your PIN can still cancel the pending request." } }, Modifier.fillMaxWidth()) { Text("Resume pending request") }
            }
        } }
        item {
            GlassCard {
                ActionRow("Chosen folders", "${repo.roots().size} explicitly selected · none selected by default", Icons.Rounded.Folder, onFolders)
                Text("Folder changes pause command input and turn test mode back on. Protected Android folders and storage roots cannot be selected.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (blockers.isNotEmpty()) { Text("Before live WIPE", style = MaterialTheme.typography.titleMedium); blockers.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }; TextButton(onAccess) { Text("Review permissions") } }
            }
        }
        item {
            GlassCard {
                Eyebrow("CAPABILITIES")
                Command.entries.forEach { command ->
                    val missing = CommandCapabilities.blockers(context, repo, command)
                    if (missing.isEmpty()) CheckLine("${command.name} · Ready when live input is enabled")
                    else Text("${command.name} · ${missing.first()}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                }
                TextButton(onAccess) { Text("Review all access") }
                ActionRow("Trusted contact", if (repo.settings.text("trustedContact").isBlank()) "Not set · add a number for wrong-PIN alerts" else "Configured · live alerts use SMS", Icons.Rounded.ContactPhone, onSettings)
            }
        }
        item {
            GlassCard {
                Eyebrow("FACTORY RESET", MaterialTheme.colorScheme.error)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Allow RESET command", style = MaterialTheme.typography.titleMedium)
                        Text("Separate PIN consent. Off after an update, a PIN change, pausing input or enabling test mode.", style = MaterialTheme.typography.bodyMedium)
                    }
                    Switch(repo.settings.bool("resetConsent"), { resetChange = it }, enabled = enabled && !testing)
                }
                Text("Android 14+ needs Device Owner provisioning. A removable public SD volume blocks RESET. Usable GPS and a radio-acknowledged location SMS are required before the reset request. The previous Google account may be required afterwards.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            GlassCard {
                ActionRow("Message notifications", if (repo.settings.bool("messageAccess")) "Optional input enabled" else "Optional · switched off", Icons.Rounded.Notifications, onListener)
                Text("Incoming message notifications from WhatsApp / Business, Google Messages, Samsung Messages or the default SMS app only. Hidden content and older notifications are ignored. Sender phone numbers may be unavailable.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            GlassCard {
                Eyebrow("SAFE TO EXPLORE")
                Text("Try a command", style = MaterialTheme.typography.titleLarge)
                Text("These buttons always run a dry run, even while live commands are armed.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Command.entries.forEach { command -> OutlinedButton(onClick = {
                    busy = true
                    scope.launch {
                        runCatching { withContext(Dispatchers.IO) { CommandGateway.preview(context, command) } }.onSuccess { openedPreview = it }.onFailure { notice = "The preview could not be saved. No command was executed." }
                        busy = false
                    }
                }, Modifier.fillMaxWidth(), enabled = !busy) { Text(if (busy) "Preparing preview…" else "Preview ${command.name}", fontFamily = FontFamily.Monospace) } }
            }
        }
        preview?.let { item { PreviewCard(it) } }
    }
    change?.let { requested ->
        val live = requested.enabled && !requested.test
        PinConfirmDialog(repo.settings, if (live) "Arm live commands?" else if (!requested.enabled) "Pause command input?" else "Save command controls?", { change = null },
            explanation = if (live) "Any sender with your PIN can lock, ring or locate your phone, or overwrite and delete selected files after a 15-second alarm. SMS replies may cost money. Completed overwrites cannot be undone. RESET remains disabled until separately armed." else if (job?.active == true && !requested.enabled) "This also cancels the pending wipe / stops remaining work. Completed overwrites cannot be restored." else "Test mode records a preview and performs no phone action.") {
            change = null
            runCatching {
                if (live) check(baseReady) { "Allow notifications and Alarms & reminders first. Each command has additional readiness checks." }
                repo.changeControls(requested.enabled, requested.test)
            }.onFailure { notice = it.message ?: "Could not change command controls." }
        }
    }
    resetChange?.let { requested ->
        PinConfirmDialog(repo.settings, if (requested) "Arm permanent factory reset?" else "Disable factory reset?", { resetChange = null },
            explanation = if (requested) "Any sender with your PIN may permanently erase this phone after a 15-second warning. Android is asked to erase adopted storage. Portable public SD cards must be separately erased and removed. Know your previous Google account credentials; Factory Reset Protection is not bypassed. Reset proceeds only after usable GPS and radio acknowledgement of the pre-reset SMS." else "This cancels any pending RESET before its irreversible Android commitment.") {
            resetChange = null
            runCatching {
                if (requested) check(CommandCapabilities.blockers(context, repo, Command.RESET).filterNot { it.startsWith("Arm factory reset") }.isEmpty()) { "RESET is not ready. Review its capability checks and Access guidance." }
                repo.changeResetConsent(requested)
            }.onFailure { notice = it.message ?: "Could not change reset consent." }
        }
    }
    if (notice.isNotEmpty()) AlertDialog(onDismissRequest = { notice = "" }, title = { Text("Command controls") }, text = { Text(notice) }, confirmButton = { TextButton({ notice = "" }) { Text("OK") } })
    openedPreview?.let { value -> AlertDialog(onDismissRequest = { openedPreview = null }, title = { Text("${value.command.name} preview") }, text = { Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) { PreviewCard(value) } }, confirmButton = { TextButton({ openedPreview = null }) { Text("Close") } }) }
}

@Composable fun PreviewCard(preview: CommandPreview) {
    GlassCard(Modifier.fillMaxWidth()) {
        StatusPill("DRY RUN · NOTHING CHANGED", true)
        Text(preview.command.name, style = MaterialTheme.typography.headlineMedium, fontFamily = FontFamily.Monospace)
        if (preview.command == Command.WIPE) { Text("${preview.files} files · ${bytesLabel(preview.bytes)}", style = MaterialTheme.typography.titleMedium); preview.folders.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) } }
        preview.steps.forEachIndexed { index, step -> Text("${index + 1}. $step", style = MaterialTheme.typography.bodyMedium) }
        if (preview.blockers.isNotEmpty()) { HorizontalDivider(); Text("Readiness / availability", style = MaterialTheme.typography.titleMedium); preview.blockers.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary) } }
    }
}

@Composable fun FolderSelectionScreen(repo: CommandRepository, onBack: () -> Unit) {
    val revision by repo.revision.collectAsStateWithLifecycle()
    val job by repo.job.collectAsStateWithLifecycle()
    var directory by remember { mutableStateOf<Path?>(null) }
    var query by remember { mutableStateOf("") }
    var folders by remember { mutableStateOf<List<Path>>(emptyList()) }
    var pending by remember { mutableStateOf<List<String>?>(null) }
    var error by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var presets by remember { mutableStateOf<Map<String, List<String>>>(emptyMap()) }
    val selected = remember(revision) { repo.roots() }
    LaunchedEffect(directory, query, revision) {
        loading = true
        runCatching { withContext(Dispatchers.IO) {
            val volumes = repo.volumes().map { it.toPath() }
            val current = directory
            val paths = if (current == null) volumes else Files.newDirectoryStream(current).use { stream -> stream.filter { Files.isDirectory(it, LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(it) && it.fileName.toString().contains(query, true) }.filter { path ->
                val volume = volumes.firstOrNull { path.startsWith(it) } ?: return@filter false
                val parts = volume.relativize(path).map { it.toString() }
                !(parts.size >= 2 && parts[0].equals("Android", true) && !parts[1].equals("media", true))
            }.sortedBy { it.fileName.toString().lowercase(Locale.ROOT) }.take(1000).toList() }
            paths to listOf("DCIM & Photos", "Downloads", "Documents", "WhatsApp Media").associateWith { runCatching { repo.preset(it) }.getOrDefault(emptyList()) }
        } }.onSuccess { folders = it.first; presets = it.second; error = "" }.onFailure { folders = emptyList(); error = "This folder cannot be read. Grant folder access in the Access tab, or choose a different folder." }
        loading = false
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(22.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { Row(verticalAlignment = Alignment.CenterVertically) { IconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }; Text("Chosen folders", style = MaterialTheme.typography.headlineMedium) } }
        item { GlassCard {
            Text("Only what you choose", style = MaterialTheme.typography.titleLarge)
            Text("No folders are preselected. Adding or removing folders requires your PIN, pauses input and restores test mode. Root folders and all directory containers are retained; only snapshotted regular files are overwritten and deleted.", style = MaterialTheme.typography.bodyMedium)
            Text("All Android file erasers face flash wear-levelling limits. One overwrite is best effort; it cannot promise forensic erasure or remove cloud copies.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Up to 24 selected folders and 50,000 files per command. Split larger collections. Symbolic links, hard links and changed files are retained and reported.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (job?.active == true) Text("Cancel the pending wipe with your PIN before changing folders.", color = MaterialTheme.colorScheme.error)
        } }
        item { Text("Selected · ${selected.size}", style = MaterialTheme.typography.titleLarge) }
        items(selected, key = { "selected:$it" }) { path -> GlassCard { Text(path, style = MaterialTheme.typography.bodyMedium); TextButton(onClick = { pending = selected - path }, enabled = job?.active != true) { Text("Remove folder") } } }
        item { GlassCard {
            Eyebrow("PRESET GROUPS")
            presets.forEach { (name, roots) -> Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(roots.isNotEmpty() && roots.all { it in selected }, onCheckedChange = { checked -> pending = if (checked) selected + roots else selected.filterNot { it in roots } }, enabled = roots.isNotEmpty() && job?.active != true)
                Column(Modifier.weight(1f)) { Text(name, style = MaterialTheme.typography.titleMedium); Text(if (roots.isEmpty()) "Not present or access unavailable" else "${roots.size} folders present", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            } }
        } }
        item { GlassCard {
            Eyebrow("BROWSE SHARED STORAGE")
            Text(directory?.toString() ?: "Choose a storage volume", style = MaterialTheme.typography.bodyMedium)
            Text("This browser supports Downloads without relying on the system document picker's root-folder restrictions.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            directory?.let { path ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TextButton(onClick = { directory = if (repo.volumes().any { it.toPath() == path }) null else path.parent; query = "" }) { Text("Up") }
                    Button(onClick = { runCatching { repo.safety().validate(path) }.onSuccess { pending = selected + it.toString() }.onFailure { error = it.message ?: "This folder cannot be selected." } }, enabled = job?.active != true) { Text("Choose this folder") }
                }
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("Filter child folders") }, singleLine = true)
            }
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
        } }
        items(folders, key = { "browse:$it" }) { path -> GlassCard(Modifier.fillMaxWidth().clickable { directory = path; query = "" }) { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) { IconBadge(Icons.Rounded.Folder); Text(path.fileName?.toString() ?: path.toString(), Modifier.weight(1f)); Icon(Icons.Rounded.ChevronRight, null) } } }
        if (folders.size >= 1000) item { Text("Showing the first 1,000 matching folders. Narrow the filter to find another folder.") }
    }
    pending?.let { paths -> PinConfirmDialog(repo.settings, "Save selected folders?", { pending = null }, explanation = "Input will pause and test mode will turn on. Review these folders before arming live WIPE again.") {
        runCatching { repo.setRoots(paths) }.onFailure { error = it.message ?: "Could not save folders." }; pending = null
    } }
}

@Composable fun HistoryScreen(repo: CommandRepository) {
    val events by repo.events.collectAsStateWithLifecycle()
    var detail by remember { mutableStateOf<HistoryEntry?>(null) }
    var clear by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(22.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { PageHeading("ON THIS PHONE ONLY", "Command history", "Encrypted at rest. Up to 300 events are kept within 2 MB. Message bodies and PINs are never stored.") }
        item { OutlinedButton({ clear = true }, enabled = events.isNotEmpty()) { Text("Clear history with PIN") } }
        if (events.isEmpty()) item { GlassCard { IconBadge(Icons.Rounded.History); Text("A clean start", style = MaterialTheme.typography.titleLarge); Text("Preview a command or enable input to see its authenticated, rejected or dry-run result here.") } }
        items(events, key = { it.id }) { event -> HistoryCard(event) { detail = event } }
    }
    detail?.let { event -> AlertDialog(onDismissRequest = { detail = null }, title = { Text("${event.command} · ${event.outcome}") }, text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) { Text("${event.source} · ${event.sender}"); Text(event.detail) } }, confirmButton = { TextButton({ detail = null }) { Text("Close") } }) }
    if (clear) PinConfirmDialog(repo.settings, "Clear encrypted history?", { clear = false }) { runCatching { repo.clearHistory() }.onFailure { error = it.message ?: "Could not clear history." }; clear = false }
    if (error.isNotEmpty()) AlertDialog(onDismissRequest = { error = "" }, title = { Text("History") }, text = { Text(error) }, confirmButton = { TextButton({ error = "" }) { Text("OK") } })
}

@Composable fun HistoryCard(event: HistoryEntry, onClick: () -> Unit) {
    GlassCard(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text(event.command, style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.Monospace); Icon(Icons.Rounded.ChevronRight, null) }
        Text(event.outcome, style = MaterialTheme.typography.labelLarge, color = if (event.outcome in listOf("DRY RUN", "COMPLETE")) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary)
        Text("${event.source} · ${event.sender}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss", Locale.UK).withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(event.time)), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
