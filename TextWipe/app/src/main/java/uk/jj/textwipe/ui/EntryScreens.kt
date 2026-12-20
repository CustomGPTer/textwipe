// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.jj.textwipe.security.BiometricGate
import uk.jj.textwipe.security.SecureSettings
import uk.jj.textwipe.security.PinSecurity

@Composable fun PinField(value: String, onChange: (String) -> Unit, label: String = "Your PIN", enabled: Boolean = true) {
    OutlinedTextField(value, { if (it.length <= 12 && it.all { c -> c in '0'..'9' }) onChange(it) },
        Modifier.fillMaxWidth(), label = { Text(label) }, enabled = enabled,
        visualTransformation = PasswordVisualTransformation(), singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        shape = RoundedCornerShape(15.dp), leadingIcon = { Icon(Icons.Rounded.Lock, null) })
}

@Composable fun WelcomeScreen(onBegin: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(colors.primary.copy(alpha = 0.035f), colors.background, colors.background)))) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp).padding(top = 18.dp, bottom = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("TEXTWIPE", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.ExtraBold)
                StatusPill("ON-DEVICE")
            }
            Spacer(Modifier.height(20.dp))
            Shield(Modifier.size(196.dp))
            Text("Privacy by design", style = MaterialTheme.typography.titleMedium, color = colors.secondary)
            Spacer(Modifier.height(10.dp))
            Eyebrow("YOUR PHONE. YOUR CONTROL.")
            Spacer(Modifier.height(15.dp))
            Text("Protection.\nIn a message.", style = MaterialTheme.typography.displayLarge, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(18.dp))
            Text("A private safety net for the phone\nyou own. Built to stay in your hands.", style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(22.dp))
            GlassCard(Modifier.fillMaxWidth()) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconBadge(Icons.Rounded.Shield)
                    Column { Text("Private by design", style = MaterialTheme.typography.titleMedium); Text("No servers. No accounts. No tracking.", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant) }
                }
            }
            Spacer(Modifier.height(20.dp))
            PrimaryButton("Set up TextWipe", onClick = onBegin)
            Spacer(Modifier.height(12.dp))
            Text("PRIVACY BY DESIGN  /  OWNER CONTROL", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            Text("Input stays paused until you enable it.", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
    }
}

@Composable fun OnboardingScreen(vault: SecureSettings, onDone: () -> Unit, onBackToWelcome: () -> Unit) {
    var step by remember { mutableIntStateOf(0) }
    var owner by remember { mutableStateOf(false) }
    var limits by remember { mutableStateOf(false) }
    var pin by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { if (step > 0) step-- else onBackToWelcome() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            Spacer(Modifier.weight(1f)); Eyebrow("SETUP 0${step + 1} / 03")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { repeat(3) { i -> Box(Modifier.weight(1f).height(3.dp).background(if (i <= step) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(2.dp))) } }
        AnimatedContent(step, label = "Setup steps") { page ->
            Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                when (page) {
                    0 -> {
                        Shield(Modifier.size(118.dp), compact = true)
                        Text("Powerful protection.\nClear boundaries.", style = MaterialTheme.typography.headlineLarge)
                        Text("TextWipe is for a phone you own and control. You choose which permissions to grant, one at a time.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        GlassCard {
                            Eyebrow("THE FINISHED APP")
                            Text("LOCK · RING · LOCATE · WIPE · RESET", style = MaterialTheme.typography.titleMedium)
                            Text("Commands will accept a correct PIN from any number. Keep your PIN private. Messages and location replies pass through your mobile provider or messaging app.", style = MaterialTheme.typography.bodyMedium)
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Text("Input starts paused and test mode starts on. Live commands require your PIN to enable them. RESET also needs separate arming and supported Android management.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                        }
                        ConsentCheck(owner, { owner = it }, "I own this phone and consent to setting up TextWipe.")
                        PrimaryButton("Continue", owner) { step++ }
                    }
                    1 -> {
                        IconBadge(Icons.Rounded.Info)
                        Text("Know what\nprotection means.", style = MaterialTheme.typography.headlineLarge)
                        GlassCard {
                            Text("A reset is permanent", style = MaterialTheme.typography.titleMedium)
                            Text("A supported, armed RESET command will erase device data. Portable public SD volumes block RESET; adopted-storage erasure is requested from Android. Your Google account may still be required after reset because of Factory Reset Protection. Know your account credentials.", style = MaterialTheme.typography.bodyMedium)
                            Text("Android keeps the final say", style = MaterialTheme.typography.titleMedium)
                            Text("System settings can remove Device Admin without the app PIN. Modern full-device reset may need Device Owner provisioning. Overwriting files once cannot guarantee forensic erasure on flash storage.", style = MaterialTheme.typography.bodyMedium)
                            Text("Offline has limits", style = MaterialTheme.typography.titleMedium)
                            Text("No internet permission, servers or analytics. SMS still needs a working SIM and signal; RCS/WhatsApp need their own connectivity. Delivery stops after Force stop until you reopen the app, and may wait for the first unlock after reboot.", style = MaterialTheme.typography.bodyMedium)
                        }
                        ConsentCheck(limits, { limits = it }, "I understand data loss, account lock and Android limitations.")
                        PrimaryButton("Create my PIN", limits) { step++ }
                    }
                    else -> {
                        IconBadge(Icons.Rounded.Password)
                        Text("One PIN.\nKeep it yours.", style = MaterialTheme.typography.headlineLarge)
                        Text("Use 4–12 digits. A longer PIN is safer because commands are accepted from any number. Avoid birthdays and repeated digits.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        GlassCard {
                            PinField(pin, { pin = it; error = "" }, "Create a PIN", !busy)
                            PinField(repeat, { repeat = it; error = "" }, "Confirm your PIN", !busy)
                            Text("No recovery service. If you forget your PIN, remove Device Admin in system settings and clear app storage to set up again.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
                        PrimaryButton(if (busy) "Securing your setup…" else "Finish secure setup", !busy && PinSecurity.valid(pin) && pin == repeat) {
                            busy = true
                            scope.launch {
                                runCatching { withContext(Dispatchers.IO) { vault.finishOnboarding(pin) } }.onSuccess { pin = ""; repeat = ""; onDone() }.onFailure { error = "Could not save your PIN. Please try again." }
                                busy = false
                            }
                        }
                        Text("Enable fingerprint access later in Settings. The PIN remains your fallback.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable private fun ConsentCheck(checked: Boolean, onChange: (Boolean) -> Unit, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(checked, onChange); Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium) }
}

@Composable fun UnlockScreen(vault: SecureSettings, biometrics: BiometricGate, onUnlock: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }
    val blocked = vault.attempts.blocked(now)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Spacer(Modifier.height(18.dp)); Eyebrow("TEXTWIPE  /  PRIVATE ACCESS")
        Shield(Modifier.size(192.dp))
        Text("Your control centre.", style = MaterialTheme.typography.headlineLarge)
        Text("Unlock to review your protection settings.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        GlassCard(Modifier.fillMaxWidth()) {
            PinField(pin, { pin = it; error = "" }, enabled = !busy && !blocked)
            if (blocked) Text("PIN access locked for ${(vault.attempts.remainingSeconds(now) + 59) / 60} minutes. This app-unlock limit is separate from remote command input.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            PrimaryButton(if (busy) "Checking…" else "Unlock TextWipe", !busy && !blocked && PinSecurity.valid(pin)) {
                busy = true
                scope.launch {
                    runCatching { withContext(Dispatchers.IO) { vault.authenticate(pin) } }.onSuccess { ok -> if (ok) { pin = ""; onUnlock() } else { pin = ""; error = "Incorrect PIN. Three failed attempts lock PIN access for one hour." } }.onFailure { error = "Could not verify the PIN. Try again." }
                    now = System.currentTimeMillis(); busy = false
                }
            }
            if (vault.bool("biometric") && biometrics.available()) OutlinedButton(onClick = { biometrics.authenticate(false, onUnlock) { error = it } }, Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = RoundedCornerShape(15.dp)) {
                Icon(Icons.Rounded.Fingerprint, null); Spacer(Modifier.width(8.dp)); Text("Use fingerprint")
            }
        }
        Text("Your PIN also protects sensitive settings. Android system administration remains under your control.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable fun PinConfirmDialog(vault: SecureSettings, title: String, onDismiss: () -> Unit, explanation: String? = null, onSuccess: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() }, title = { Text(title) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            explanation?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            Text("Enter your TextWipe PIN to continue.")
            PinField(pin, { pin = it; error = "" }, enabled = !busy)
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
        }
    }, confirmButton = {
        TextButton(enabled = !busy && PinSecurity.valid(pin), onClick = {
            busy = true
            scope.launch {
                runCatching { withContext(Dispatchers.IO) { vault.authenticate(pin) } }.onSuccess { ok ->
                    if (ok) { pin = ""; onSuccess() } else { pin = ""; error = if (vault.attempts.blocked(System.currentTimeMillis())) "PIN access is locked for one hour." else "Incorrect PIN. Try again." }
                }.onFailure { error = "Could not verify PIN." }
                busy = false
            }
        }) { Text(if (busy) "Checking…" else "Confirm") }
    }, dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("Cancel") } })
}
