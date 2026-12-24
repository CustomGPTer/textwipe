// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.ui

import androidx.compose.material.icons.rounded.Email
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.jj.textwipe.BuildConfig
import uk.jj.textwipe.security.BiometricGate
import uk.jj.textwipe.security.SecureSettings

@OptIn(ExperimentalLayoutApi::class)
@Composable fun SettingsScreen(vault: SecureSettings, biometrics: BiometricGate, refresh: () -> Unit, onLock: () -> Unit, onListener: () -> Unit, onAdminRemove: () -> Unit, onAppSettings: () -> Unit, onCommands: () -> Unit, onGuide: () -> Unit, onMoreApps: () -> Unit = {}, onOpenWeb: (String) -> Unit = {}, listenerGranted: Boolean = false) {
    var protectedAction by remember { mutableStateOf<String?>(null) }
    var editor by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf("") }
    var showNotices by remember { mutableStateOf(false) }
    var showUpdates by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    fun save(block: () -> Unit) = runCatching(block).onFailure { message = it.message ?: "Could not save. Try again." }.isSuccess
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(22.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        item { PageHeading("MAKE IT YOURS", "Settings", "Secure access, clear preferences, and privacy by default.") }
        item {
            GlassCard {
                Eyebrow("ACCESS & SECURITY")
                ActionRow("Change app PIN", "Opens TextWipe and cancels a warning. Never text it.", Icons.Rounded.Lock) { protectedAction = "app" }
                ActionRow("Change command PIN", "The PIN you text after a command word", Icons.Rounded.Password) { protectedAction = "command" }
                ToggleRow("Fingerprint access", if (biometrics.available()) "Optional alternative to your app PIN. Uses a strong biometric." else "Set up a strong biometric in Android first.", vault.bool("biometric")) {
                    // It can always be turned off, even after every fingerprint has been removed from the phone.
                    if (!it) protectedAction = "biometricOff"
                    else if (biometrics.available()) protectedAction = "biometricOn"
                    else message = "Add a fingerprint in Android settings first."
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                ActionRow("Lock TextWipe now", "The app also locks when sent to the background", Icons.Rounded.Lock, onLock)
            }
        }
        item {
            GlassCard {
                Eyebrow("COMMAND PREFERENCES")
                ActionRow("Command controls", "Input, test mode, chosen folders and previews", Icons.Rounded.Terminal, onCommands)
                ToggleRow("Message notifications", if (vault.bool("messageAccess") && !listenerGranted) "Waiting for Android notification access. Tap to finish." else "Optional RCS / WhatsApp input. Off by default.", vault.bool("messageAccess") && listenerGranted) {
                    if (it) onListener() else if (save { vault.put("messageAccess", false) }) { refresh(); message = "Optional input switched off. You can also revoke system notification access in Permission centre." }
                }
                ActionRow("Trusted contact", if (vault.text("trustedContact").isBlank()) "Add a number for wrong-PIN alerts" else vault.text("trustedContact"), Icons.Rounded.ContactPhone) { protectedAction = "contact" }
                Text("Three wrong command PINs lock out that sender for one hour and attempt an SMS alert to this contact. Other senders still work. Test mode logs the alert without sending. The app PIN limit is separate.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            GlassCard {
                Eyebrow("APPEARANCE")
                Text("Choose your atmosphere", style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("dark" to "Dark", "light" to "Light", "system" to "System").forEach { (value, label) -> FilterChip(selected = vault.text("theme", "dark") == value, onClick = { if (save { vault.put("theme", value) }) refresh() }, label = { Text(label) }) }
                }
            }
        }
        item {
            GlassCard {
                Eyebrow("ADMINISTRATION")
                ActionRow("Remove Device Admin", "In-app removal requires your app PIN", Icons.Rounded.AdminPanelSettings) { protectedAction = "admin" }
                Text("Android system settings can remove Device Admin independently of your app PIN. TextWipe cannot override that control.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                ActionRow("Android app settings", "Permissions, battery and uninstall controls", Icons.Rounded.Settings, onAppSettings)
                ActionRow("Help & guidance", "Samsung setup, command behaviour and limitations", Icons.Rounded.Info, onGuide)
            }
        }
        item {
            GlassCard {
                Eyebrow("TEXTWIPE")
                Text("Quietly private. Clearly yours.", style = MaterialTheme.typography.titleLarge)
                Text("Version ${BuildConfig.VERSION_NAME}\nAndroid 10+ · uk.jj.textwipe", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Developed by Jonathan Jackson ©", style = MaterialTheme.typography.titleMedium)
                Text("TextWipe by Jonathan Jackson – torusapps.com. Free software under GPL-3.0.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                CheckLine("No internet permission or analytics")
                CheckLine("Encrypted on-device settings")
                CheckLine("Cloud backup & device transfer disabled")
                ActionRow("Check for updates", "You have version ${BuildConfig.VERSION_NAME}. Opens the TextWipe page on TorusApps.com", Icons.Rounded.Refresh) { showUpdates = true }
                ActionRow("Website", RELEASES_PAGE.removePrefix("https://"), Icons.Rounded.Home) { onOpenWeb(RELEASES_PAGE) }
                ActionRow("More apps", "All Jonathan Jackson's apps on torusapps.com", AppsGridIcon, onMoreApps)
                ActionRow("Privacy policy", PRIVACY_PAGE.removePrefix("https://"), Icons.Rounded.Lock) { onOpenWeb(PRIVACY_PAGE) }
                ActionRow("Email", CONTACT_EMAIL, Icons.Rounded.Email) { onOpenWeb("mailto:" + CONTACT_EMAIL) }
                ActionRow("Open source (GPL-3.0)", "View source and licence", Icons.Rounded.Info) { onOpenWeb("https://github.com/CustomGPTer/textwipe") }
                ActionRow("Open-source notices", "Material icons and licence text", Icons.Rounded.Info) { showNotices = true }
            }
        }
    }
    if (showNotices) {
        val notices = remember { context.assets.open("THIRD_PARTY_NOTICES.txt").bufferedReader().use { it.readText() } }
        AlertDialog(onDismissRequest = { showNotices = false }, title = { Text("Open-source notices") }, text = {
            Text(notices, modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), style = MaterialTheme.typography.bodySmall)
        }, confirmButton = { TextButton(onClick = { showNotices = false }) { Text("Close") } })
    }
    if (showUpdates) {
        AlertDialog(onDismissRequest = { showUpdates = false }, icon = { Icon(Icons.Rounded.Refresh, null) }, title = { Text("Check for updates") }, text = {
            Text("You have TextWipe ${BuildConfig.VERSION_NAME}. TextWipe has no internet access, so it cannot check by itself. This opens the TextWipe page on TorusApps.com in your browser, which shows the newest version.\n\nTo update, download the new TextWipe.apk and install it over this one. Your PINs, folders and history are kept. RESET has to be armed again.")
        }, confirmButton = { TextButton(onClick = { showUpdates = false; onOpenWeb(RELEASES_PAGE) }) { Text("Open TextWipe page") } },
            dismissButton = { TextButton(onClick = { showUpdates = false }) { Text("Not now") } })
    }
    protectedAction?.let { action ->
        PinConfirmDialog(vault, when (action) { "admin" -> "Remove Device Admin?"; "app" -> "Change app PIN"; "command" -> "Change command PIN"; "contact" -> "Edit trusted contact"; else -> "Biometric settings" }, { protectedAction = null }) {
            protectedAction = null
            when (action) {
                "app", "command", "contact" -> editor = action
                "admin" -> onAdminRemove()
                "biometricOn" -> biometrics.authenticate(true, { save { vault.put("biometric", true) }; refresh() }) { message = it }
                "biometricOff" -> { runCatching { biometrics.invalidate() }; save { vault.put("biometric", false) }; refresh() }
            }
        }
    }
    editor?.let { type ->
        var value by remember(type) { mutableStateOf(if (type == "contact") vault.text("trustedContact") else "") }
        var confirmation by remember(type) { mutableStateOf("") }
        var saving by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf("") }
        val phoneValid = value.isBlank() || value.matches(Regex("\\+?[0-9]{7,15}"))
        val minimum = if (type == "command") SecureSettings.COMMAND_PIN_MIN else 4
        val ready = !saving && if (type == "contact") phoneValid else newPinReady(value, confirmation, minimum)
        val submit = {
            saving = true
            scope.launch {
                runCatching { withContext(Dispatchers.IO) {
                    when (type) {
                        // The texted PIN must never also open the app or cancel a warning.
                        "app" -> if (vault.verifyCommandPin(value)) "This is your command PIN. Choose a different one." else { vault.setAppPin(value); runCatching { biometrics.invalidate() }; vault.put("biometric", false); "" }
                        "command" -> if (vault.verifyAppPin(value)) "This is your app PIN. Choose a different one." else { uk.jj.textwipe.engine.CommandRepository.get(context).changeCommandPin(value); "" }
                        else -> { vault.put("trustedContact", value); "" }
                    }
                } }.onSuccess { problem ->
                    if (problem.isEmpty()) { value = ""; confirmation = ""; editor = null } else error = problem
                    refresh()
                }.onFailure { error = it.message ?: "Could not save changes. Try again." }
                saving = false
            }
            Unit
        }
        AlertDialog(onDismissRequest = { if (!saving) editor = null }, title = { Text(when (type) { "app" -> "New app PIN"; "command" -> "New command PIN"; else -> "Trusted contact" }) }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (type != "contact") {
                    NewPinFields(value, confirmation, { value = it; error = "" }, { confirmation = it; error = "" }, "$type PIN", minimum, !saving) { if (ready) submit() }
                    Text(if (type == "app") "Use 4–12 digits. Never text this PIN. Commands stay as they are. Fingerprint access has to be turned on again." else "Use 6–12 digits. Tell anyone who sends commands for you. Input is paused, and RESET has to be armed again.", style = MaterialTheme.typography.bodyMedium)
                } else {
                    OutlinedTextField(value, { value = it.filter { c -> c in '0'..'9' || c == '+' } }, label = { Text("Mobile number") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
                    Text("Use international format, for example +447700900123. Leave blank to remove. Live mode can send wrong-PIN SMS alerts to this number; charges may apply.", style = MaterialTheme.typography.bodyMedium)
                    if (!phoneValid) Text("Enter 7–15 digits with an optional leading +.", color = MaterialTheme.colorScheme.error)
                }
                if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
            }
        }, confirmButton = { TextButton(enabled = ready, onClick = submit) { Text(if (saving) "Saving…" else "Save") } }, dismissButton = { TextButton(onClick = { editor = null }, enabled = !saving) { Text("Cancel") } })
    }
    if (message.isNotEmpty()) AlertDialog(onDismissRequest = { message = "" }, title = { Text("TextWipe") }, text = { Text(message) }, confirmButton = { TextButton(onClick = { message = "" }) { Text("OK") } })
}
