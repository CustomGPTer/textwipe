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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.jj.textwipe.engine.Command
import uk.jj.textwipe.engine.CommandRepository
import uk.jj.textwipe.engine.WipePhase
import uk.jj.textwipe.security.PinSecurity
import uk.jj.textwipe.ui.*

class WipeCountdownActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setShowWhenLocked(true); setTurnScreenOn(true); enableEdgeToEdge()
        val repo = runCatching { CommandRepository.get(this) }.getOrNull()
        setContent {
            TextWipeTheme(repo?.settings?.text("theme", "dark") ?: "dark") {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    if (repo == null) {
                        Column(Modifier.safeDrawingPadding().padding(28.dp)) { Text("Protected command state unavailable."); Text("No fallback action will run."); TextButton({ finish() }) { Text("Close") } }
                    } else {
                        val job by repo.job.collectAsStateWithLifecycle()
                        var pin by remember { mutableStateOf("") }
                        var error by remember { mutableStateOf("") }
                        var busy by remember { mutableStateOf(false) }
                        val scope = rememberCoroutineScope()
                        BackHandler(job?.active == true) { }
                        Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
                            Eyebrow("TEXTWIPE  /  OWNER SAFETY", MaterialTheme.colorScheme.error)
                            Shield(Modifier.size(150.dp))
                            val current = job
                            when {
                                current == null -> Text("No command is pending.", style = MaterialTheme.typography.headlineLarge)
                                current.phase == WipePhase.COUNTDOWN -> {
                                    Text(current.remaining.toString().padStart(2, '0'), fontSize = 88.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                                    Text(if (current.command == Command.RESET) "Factory reset pending" else "Folder wipe pending", style = MaterialTheme.typography.headlineLarge)
                                    Text(if (current.command == Command.RESET) "Permanent device erasure is pending. Enter your PIN to cancel." else "${current.files} selected files. Enter your PIN to cancel before deletion starts.")
                                }
                                current.phase == WipePhase.WIPING -> {
                                    Text(when (current.command) { Command.WIPE -> "Wiping selected files"; Command.RING -> "Ringing your phone"; Command.RESET -> "Final reset checks"; else -> "${current.command.name} in progress" }, style = MaterialTheme.typography.headlineLarge)
                                    Text(if (current.command == Command.WIPE) "${current.completed} / ${current.files} files completed. A PIN stops remaining work; completed overwrites cannot be undone." else if (current.command == Command.RING) "Maximum alarm volume. Enter your PIN to stop, or wait for the five-minute limit." else "Enter your PIN to cancel before the irreversible Android reset commitment.")
                                    if (current.command == Command.WIPE) LinearProgressIndicator(progress = { if (current.files == 0) 0f else current.completed.toFloat() / current.files }, Modifier.fillMaxWidth())
                                }
                                current.active -> {
                                    Text(if (current.command == Command.WIPE) "Checking folders" else "${current.command.name} in progress", style = MaterialTheme.typography.headlineLarge)
                                    Text(if (current.command in setOf(Command.WIPE, Command.RESET)) "No destructive action starts before a full 15-second alarm. Your PIN can cancel this pending request." else "A live owner request is in progress. Your PIN can stop remaining work; actions already performed cannot be undone.")
                                    CircularProgressIndicator()
                                }
                                else -> {
                                    Text(when (current.phase) { WipePhase.CANCELLED -> "Command cancelled"; WipePhase.COMPLETE -> if (current.command == Command.RESET) "Reset requested" else "Command complete"; WipePhase.PARTIAL -> "Finished with exceptions"; else -> "Command stopped" }, style = MaterialTheme.typography.headlineLarge)
                                    Text("Open TextWipe and unlock it to read the encrypted history. Completed overwrites cannot be undone.")
                                }
                            }
                            if (current?.active == true) {
                                GlassCard(Modifier.fillMaxWidth()) {
                                    PinField(pin, { pin = it; error = "" }, "PIN to cancel / stop", !busy)
                                    PrimaryButton(if (busy) "Checking…" else if (current.phase == WipePhase.WIPING) "Stop remaining work" else "Cancel command", !busy && PinSecurity.valid(pin)) {
                                        busy = true
                                        scope.launch {
                                            runCatching { withContext(Dispatchers.IO) {
                                                if (repo.settings.verifyPin(pin)) { WipeScheduler.ownerCancel(this@WipeCountdownActivity, current.id); true } else false
                                            } }.onSuccess { if (!it) error = "Incorrect PIN. The warning continues." else pin = "" }.onFailure { error = it.message?.take(300) ?: "Could not confirm durable cancellation. Revoke folder access in Android settings before restarting." }
                                            busy = false
                                        }
                                    }
                                    Text("Remote-input lockout does not block cancellation with the correct PIN.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Text("Home can hide this screen; it does not cancel the command. Android may show this warning as a heads-up notification while the phone is in use.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else PrimaryButton("Close") { finish() }
                            if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
}
