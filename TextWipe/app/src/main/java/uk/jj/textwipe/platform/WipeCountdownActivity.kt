// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.platform

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.jj.textwipe.engine.CancelAttempt
import uk.jj.textwipe.engine.Command
import uk.jj.textwipe.engine.CommandRepository
import uk.jj.textwipe.engine.PendingWipe
import uk.jj.textwipe.engine.WipePhase
import uk.jj.textwipe.security.PinSecurity
import uk.jj.textwipe.ui.*

/** Shown over the lock screen while a command runs. There are only 15 seconds, so the PIN box is ready to type in. */
class WipeCountdownActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setShowWhenLocked(true); setTurnScreenOn(true); enableEdgeToEdge()
        setContent {
            // The service has normally loaded this already. Otherwise it is read off the main thread.
            var failed by remember { mutableStateOf(false) }
            val repo by produceState(CommandRepository.peek()) {
                if (value == null) value = withContext(Dispatchers.IO) { runCatching { CommandRepository.get(applicationContext) }.getOrNull() }.also { failed = it == null }
            }
            TextWipeTheme(repo?.settings?.text("theme", "dark") ?: "dark") {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    val loaded = repo
                    if (loaded != null) {
                        val job by loaded.job.collectAsStateWithLifecycle()
                        BackHandler(job?.active == true) { }
                        CountdownScreen(job, loaded.settings.hasAppPin, { id, pin -> loaded.tryCancel(id, pin) }) { finish() }
                    } else if (failed) Column(Modifier.safeDrawingPadding().padding(28.dp)) { Text("Protected command state unavailable."); Text("No fallback action will run."); TextButton({ finish() }) { Text("Close") } }
                }
            }
        }
    }
}

@Composable fun CountdownScreen(job: PendingWipe?, separatePin: Boolean, cancel: (String, String) -> CancelAttempt, onClose: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
        // With the keyboard open there is little height left, above all with the phone on its side.
        val wide = maxWidth > maxHeight && maxWidth >= 480.dp
        val scroll = Modifier.verticalScroll(rememberScrollState())
        if (job?.active != true) Column(Modifier.fillMaxSize().then(scroll).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Eyebrow("TEXTWIPE  /  OWNER SAFETY", MaterialTheme.colorScheme.error)
            Text(when (job?.phase) { null -> "No command is pending."; WipePhase.CANCELLED -> "Command cancelled"; WipePhase.COMPLETE -> if (job.command == Command.RESET) "Reset requested" else "Command complete"; WipePhase.PARTIAL -> "Finished with exceptions"; else -> "Command stopped" }, style = MaterialTheme.typography.headlineLarge)
            if (job != null) Text("Open TextWipe and unlock it to read the encrypted history.${if (job.command == Command.WIPE) " Completed overwrites cannot be undone." else ""}")
            PrimaryButton("Close", onClick = onClose)
        } else if (wide) Row(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Column(Modifier.weight(1f).then(scroll), verticalArrangement = Arrangement.spacedBy(8.dp)) { Status(job); Details(job) }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) { CancelBox(job, separatePin, cancel) }
        } else Column(Modifier.fillMaxSize().then(scroll).padding(horizontal = 24.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Status(job)
            CancelBox(job, separatePin, cancel)
            Details(job)
        }
    }
}

@Composable private fun Status(job: PendingWipe) {
    if (job.phase == WipePhase.COUNTDOWN) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(job.remaining.toString().padStart(2, '0'), fontSize = 60.sp, lineHeight = 64.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false)
        Text(if (job.command == Command.RESET) "Factory reset pending" else "Folder wipe pending", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
    } else {
        Text(when {
            job.phase == WipePhase.WIPING && job.command == Command.WIPE -> "Wiping selected files"
            job.phase == WipePhase.WIPING && job.command == Command.RING -> "Ringing your phone"
            job.phase == WipePhase.WIPING && job.command == Command.RESET -> "Final reset checks"
            job.command == Command.WIPE -> "Checking folders"
            else -> "${job.command.name} is starting"
        }, style = MaterialTheme.typography.titleLarge)
        if (job.phase == WipePhase.WIPING && job.command == Command.WIPE) LinearProgressIndicator(progress = { if (job.files == 0) 0f else (job.completed.toFloat() / job.files).coerceAtMost(1f) }, Modifier.fillMaxWidth())
    }
}

@Composable private fun Details(job: PendingWipe) {
    Text(when {
        job.phase == WipePhase.COUNTDOWN && job.command == Command.RESET -> "This phone will be erased for good when the countdown ends."
        job.phase == WipePhase.COUNTDOWN -> "${job.files} selected files will be overwritten and deleted when the countdown ends."
        job.phase == WipePhase.WIPING && job.command == Command.WIPE -> "${job.completed} / ${job.files} files completed. Stopping keeps the rest; completed overwrites cannot be undone."
        job.phase == WipePhase.WIPING && job.command == Command.RING -> "Maximum alarm volume. It stops by itself after five minutes."
        job.phase == WipePhase.WIPING -> "You can still cancel until Android is asked to reset the phone."
        job.command == Command.RING -> "The alarm is about to sound."
        else -> "Nothing is erased before a full 15-second alarm."
    }, style = MaterialTheme.typography.bodyMedium)
    Text("Home can hide this screen; it does not cancel the command.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable private fun CancelBox(job: PendingWipe, separatePin: Boolean, cancel: (String, String) -> CancelAttempt) {
    // Never put the PIN in saved state.
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var wait by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(wait) { if (wait > 0) { delay(1000); wait-- } }
    val ready = !busy && wait == 0 && PinSecurity.valid(pin)
    val submit = {
        busy = true
        // Emptied straight away, so the next try can be typed while this one is checked.
        val entered = pin; pin = ""
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { cancel(job.id, entered) } }
                .onSuccess { wait = it.wait; error = if (it.accepted) "" else if (separatePin) "Wrong PIN. Use your app PIN, not the one in the text." else "Wrong PIN. The command continues." }
                .onFailure { error = it.message?.take(300) ?: "Could not confirm the cancellation. Revoke folder access in Android settings before restarting." }
            busy = false
        }
        Unit
    }
    PinField(pin, { pin = it; error = "" }, if (separatePin) "App PIN" else "Your PIN", focus = true) { if (ready) submit() }
    PrimaryButton(if (busy) "Checking…" else if (wait > 0) "Try again in $wait s" else if (job.command == Command.RING) "Stop the alarm" else if (job.phase == WipePhase.WIPING) "Stop remaining work" else "Cancel command", ready, submit)
    if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
}
