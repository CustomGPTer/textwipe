// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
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

/** [onSubmit] runs from the keyboard's Done key. Without one, the key moves to the next field. */
@Composable fun PinField(value: String, onChange: (String) -> Unit, label: String = "Your app PIN", enabled: Boolean = true, focus: Boolean = false, onSubmit: (() -> Unit)? = null) {
    val requester = remember { FocusRequester() }
    val latest by rememberUpdatedState(onSubmit)
    if (focus) LaunchedEffect(Unit) { runCatching { requester.requestFocus() } }
    OutlinedTextField(value, { if (it.length <= 12 && it.all { c -> c in '0'..'9' }) onChange(it) },
        Modifier.fillMaxWidth().focusRequester(requester), label = { Text(label) }, enabled = enabled,
        visualTransformation = PasswordVisualTransformation(), singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = if (onSubmit == null) ImeAction.Next else ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { latest?.invoke() }),
        shape = RoundedCornerShape(15.dp), leadingIcon = { Icon(Icons.Rounded.Lock, null) })
}

/** Two boxes for a new PIN, with the reason it cannot be saved yet shown under them. */
@Composable fun NewPinFields(pin: String, repeat: String, onPin: (String) -> Unit, onRepeat: (String) -> Unit, name: String, minimum: Int, enabled: Boolean = true, onSubmit: () -> Unit) {
    PinField(pin, onPin, "New $name", enabled)
    PinField(repeat, onRepeat, "Repeat $name", enabled, onSubmit = onSubmit)
    val hint = when {
        pin.isNotEmpty() && pin.length < minimum && repeat.isNotEmpty() -> "Use at least $minimum digits."
        repeat.length >= pin.length && repeat.isNotEmpty() && pin != repeat -> "The two PINs do not match."
        else -> ""
    }
    if (hint.isNotEmpty()) Text(hint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
}
fun newPinReady(pin: String, repeat: String, minimum: Int) = PinSecurity.valid(pin) && pin.length >= minimum && pin == repeat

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
    // Neither PIN is ever put in saved state.
    var appPin by remember { mutableStateOf("") }
    var appRepeat by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val back = { if (!busy) { error = ""; if (step > 0) step-- else onBackToWelcome() } }
    BackHandler { back() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            Spacer(Modifier.weight(1f)); Eyebrow("SETUP 0${step + 1} / 04")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { repeat(4) { i -> Box(Modifier.weight(1f).height(3.dp).background(if (i <= step) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(2.dp))) } }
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
                            Text("Commands are texts from any phone, and any number is accepted if the command PIN is right. Texts and location replies pass through your mobile provider or messaging app.", style = MaterialTheme.typography.bodyMedium)
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Text("Input starts paused and test mode starts on. Live commands need your app PIN to enable them. RESET also needs separate arming and supported Android management.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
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
                            Text("System settings can remove Device Admin without the app PIN. Android 14 and later needs a one-time Device Owner setup before RESET can work. Overwriting files once cannot guarantee forensic erasure on flash storage.", style = MaterialTheme.typography.bodyMedium)
                            Text("Offline has limits", style = MaterialTheme.typography.titleMedium)
                            Text("No internet permission, servers or analytics. SMS still needs a working SIM and signal. RCS chat messages do not arrive as SMS, so the sender may have to send as SMS. Delivery stops after Force stop until you reopen the app, and may wait for the first unlock after reboot.", style = MaterialTheme.typography.bodyMedium)
                        }
                        ConsentCheck(limits, { limits = it }, "I understand data loss, account lock and Android limitations.")
                        PrimaryButton("Create my PINs", limits) { step++ }
                    }
                    2 -> {
                        IconBadge(Icons.Rounded.Lock)
                        Text("Your app PIN.\nNever text it.", style = MaterialTheme.typography.headlineLarge)
                        Text("It opens TextWipe, changes settings and cancels a WIPE or RESET warning. Use 4–12 digits. Avoid birthdays and repeated digits.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        GlassCard {
                            NewPinFields(appPin, appRepeat, { appPin = it }, { appRepeat = it }, "app PIN", 4) { if (newPinReady(appPin, appRepeat, 4)) step++ }
                            Text("No recovery service. If you forget it, remove Device Admin in system settings and clear app storage to set up again.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        PrimaryButton("Continue", newPinReady(appPin, appRepeat, 4)) { step++ }
                    }
                    else -> {
                        val same = pin.isNotEmpty() && pin == appPin
                        val ready = !busy && !same && newPinReady(pin, repeat, SecureSettings.COMMAND_PIN_MIN)
                        val finish = {
                            busy = true
                            scope.launch {
                                runCatching { withContext(Dispatchers.IO) { vault.finishOnboarding(appPin, pin) } }.onSuccess { appPin = ""; appRepeat = ""; pin = ""; repeat = ""; onDone() }.onFailure { error = "Could not save your PINs. Free some storage space and try again." }
                                busy = false
                            }
                            Unit
                        }
                        IconBadge(Icons.Rounded.Sms)
                        Text("Your command PIN.\nThe one you text.", style = MaterialTheme.typography.headlineLarge)
                        Text("It goes after the command word, for example LOCATE 482196. Anyone holding this phone may see that text, so it must differ from your app PIN. Use 6–12 digits.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        GlassCard {
                            NewPinFields(pin, repeat, { pin = it; error = "" }, { repeat = it; error = "" }, "command PIN", SecureSettings.COMMAND_PIN_MIN, !busy) { if (ready) finish() }
                            if (same) Text("This is your app PIN. Choose a different one.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                        }
                        if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
                        PrimaryButton(if (busy) "Securing your setup…" else "Finish secure setup", ready, finish)
                        Text("Enable fingerprint access later in Settings. The app PIN remains your fallback.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

/** Shown once after updating from a version that used one PIN for everything. */
@Composable fun AppPinScreen(vault: SecureSettings, onDone: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val save = {
        busy = true
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { if (vault.verifyCommandPin(pin)) false else { vault.setAppPin(pin); true } } }
                .onSuccess { if (it) { pin = ""; repeat = ""; onDone() } else error = "This is the PIN you text. Choose a different one." }
                .onFailure { error = "Could not save your app PIN. Free some storage space and try again." }
            busy = false
        }
        Unit
    }
    val ready = !busy && newPinReady(pin, repeat, 4)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Eyebrow("NEW IN THIS VERSION")
        IconBadge(Icons.Rounded.Lock)
        Text("Choose your\napp PIN.", style = MaterialTheme.typography.headlineLarge)
        Text("Until now one PIN did everything. The text that starts a WIPE showed it to whoever was holding the phone, who could then cancel the WIPE.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        GlassCard {
            Text("Your existing PIN is now your command PIN. Keep using it in texts.", style = MaterialTheme.typography.bodyMedium)
            Text("The new app PIN opens TextWipe, changes settings and cancels a warning. Never text it.", style = MaterialTheme.typography.bodyMedium)
            NewPinFields(pin, repeat, { pin = it; error = "" }, { repeat = it; error = "" }, "app PIN", 4, !busy) { if (ready) save() }
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }
        PrimaryButton(if (busy) "Saving…" else "Save app PIN", ready, save)
        Text("If your command PIN has fewer than six digits, a longer one is harder to guess. Change it in Settings.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable private fun ConsentCheck(checked: Boolean, onChange: (Boolean) -> Unit, text: String) {
    Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox, onValueChange = onChange).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Checkbox(checked, null); Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable fun UnlockScreen(vault: SecureSettings, biometrics: BiometricGate, onUnlock: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }
    val blocked = vault.attempts.blocked(now)
    val unlock = {
        busy = true
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { vault.authenticate(pin) } }.onSuccess { ok -> if (ok) { pin = ""; onUnlock() } else { pin = ""; error = "Incorrect PIN. Three failed attempts lock PIN access for one hour." } }.onFailure { error = "Could not verify the PIN. Try again." }
            now = System.currentTimeMillis(); busy = false
        }
        Unit
    }
    val ready = !busy && !blocked && PinSecurity.valid(pin)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Spacer(Modifier.height(18.dp)); Eyebrow("TEXTWIPE  /  PRIVATE ACCESS")
        Shield(Modifier.size(192.dp))
        Text("Your control centre.", style = MaterialTheme.typography.headlineLarge)
        Text("Unlock to review your protection settings.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        GlassCard(Modifier.fillMaxWidth()) {
            PinField(pin, { pin = it; error = "" }, if (vault.hasAppPin) "Your app PIN" else "Your PIN", enabled = !busy && !blocked) { if (ready) unlock() }
            if (blocked) Text("PIN access locked for ${(vault.attempts.remainingSeconds(now) + 59) / 60} minutes. This app-unlock limit is separate from remote command input.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            PrimaryButton(if (busy) "Checking…" else "Unlock TextWipe", ready, unlock)
            if (vault.bool("biometric") && biometrics.available()) OutlinedButton(onClick = { biometrics.authenticate(false, onUnlock) { error = it } }, Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = RoundedCornerShape(15.dp)) {
                Icon(Icons.Rounded.Fingerprint, null); Spacer(Modifier.width(8.dp)); Text("Use fingerprint")
            }
        }
        Text("Your app PIN also protects sensitive settings. Android system administration remains under your control.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable fun PinConfirmDialog(vault: SecureSettings, title: String, onDismiss: () -> Unit, explanation: String? = null, onSuccess: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val ready = !busy && PinSecurity.valid(pin)
    val confirm = {
        busy = true
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { vault.authenticate(pin) } }.onSuccess { ok ->
                if (ok) { pin = ""; onSuccess() } else { pin = ""; error = if (vault.attempts.blocked(System.currentTimeMillis())) "PIN access is locked for one hour." else "Incorrect PIN. Try again." }
            }.onFailure { error = "Could not verify PIN." }
            busy = false
        }
        Unit
    }
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() }, title = { Text(title) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            explanation?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            Text("Enter your app PIN to continue.")
            PinField(pin, { pin = it; error = "" }, enabled = !busy) { if (ready) confirm() }
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
        }
    }, confirmButton = { TextButton(enabled = ready, onClick = confirm) { Text(if (busy) "Checking…" else "Confirm") } },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("Cancel") } })
}
