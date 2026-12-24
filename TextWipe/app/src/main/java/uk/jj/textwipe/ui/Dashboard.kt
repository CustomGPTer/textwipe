// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import uk.jj.textwipe.platform.AccessItem
import uk.jj.textwipe.engine.PendingWipe

fun accessIcon(id: String) = when (id) {
    "sms" -> Icons.Rounded.Sms
    "reply" -> Icons.AutoMirrored.Rounded.Send
    "location", "background" -> Icons.Rounded.MyLocation
    "gps" -> Icons.Rounded.LocationOn
    "storage" -> Icons.Rounded.Folder
    "admin", "reset" -> Icons.Rounded.AdminPanelSettings
    "notifications", "listener" -> Icons.Rounded.Notifications
    "fullscreen" -> Icons.Rounded.Fullscreen
    "alarms" -> Icons.Rounded.History
    "unused" -> Icons.Rounded.VerifiedUser
    "dnd" -> Icons.AutoMirrored.Rounded.VolumeUp
    else -> Icons.Rounded.BatteryChargingFull
}

@Composable fun PageHeading(kicker: String, title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Eyebrow(kicker)
        Text(title, style = MaterialTheme.typography.headlineLarge)
        Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable fun Dashboard(items: List<AccessItem>, onPermissions: () -> Unit, onGuide: () -> Unit, onFix: (AccessItem) -> Unit,
    engineEnabled: Boolean = false, testMode: Boolean = true, readyForWipe: Boolean = false, pending: PendingWipe? = null, rootCount: Int = 0, remoteLocked: Boolean = false, onCommands: () -> Unit = {}) {
    val required = items.filter { !it.optional }
    val ready = required.count { it.ready }
    val colors = MaterialTheme.colorScheme
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(22.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        item {
            FlowRow(Modifier.fillMaxWidth(), itemVerticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Column { Eyebrow("TEXTWIPE"); Text("Protection", style = MaterialTheme.typography.headlineLarge) }
                StatusPill(if (!engineEnabled) "INPUT PAUSED" else if (remoteLocked) "INPUT LOCKED" else if (testMode) "TEST MODE" else if (readyForWipe) "ARMED" else "CHECK ACCESS", engineEnabled && !remoteLocked && !testMode && readyForWipe)
            }
        }
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Shield(Modifier.size(180.dp))
                    Text(if (!engineEnabled) "Your control. On your terms." else if (remoteLocked) "Slowed after wrong PINs." else if (testMode) "Test with confidence." else if (readyForWipe) "Your commands are armed." else "Review command access.", style = MaterialTheme.typography.headlineMedium)
                    Spacer(Modifier.height(9.dp))
                    Text(if (!engineEnabled) "Command input is paused. No commands will be accepted." else if (remoteLocked) "Many wrong command PINs were received. For now only your trusted contact and known numbers are accepted. Your app PIN can still cancel a pending warning." else if (testMode) "Received commands produce a dry run. Nothing is changed." else if (readyForWipe) "Each command uses its own access checks. Factory reset needs separate arming." else "Something in Access is missing, so commands may not arrive or run.", style = MaterialTheme.typography.bodyMedium, color = colors.primary)
                }
                Spacer(Modifier.height(2.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Permission readiness", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    Text("$ready / ${required.size}", style = MaterialTheme.typography.labelLarge)
                }
                LinearProgressIndicator(progress = { ready.toFloat() / required.size }, Modifier.fillMaxWidth().height(5.dp), color = colors.primary, trackColor = colors.outlineVariant)
                Text("An enabled permission is a setup check, not a guarantee of background delivery.", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                PrimaryButton(if (pending?.active == true) "Review pending command" else "Open command controls", onClick = onCommands)
            }
        }
        item {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GlassCard(Modifier.weight(1f).fillMaxHeight()) { Icon(Icons.Rounded.WifiOff, null, tint = colors.secondary); Text("100% local", style = MaterialTheme.typography.titleMedium); Text("No internet permission", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant) }
                GlassCard(Modifier.weight(1f).fillMaxHeight()) { Icon(Icons.Rounded.Folder, null, tint = colors.primary); Text("$rootCount selected", style = MaterialTheme.typography.titleMedium); Text("Explicit folder scope", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant) }
            }
        }
        item { Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) { Text("Health checks", style = MaterialTheme.typography.titleLarge); TextButton(onPermissions) { Text("View all") } } }
        items(items, key = { it.id }) { item -> AccessCard(item, onFix) }
        if (ready == required.size) item { GlassCard { CheckLine("All setup permissions granted"); Text(if (!engineEnabled) "Review chosen folders and test mode in Commands. Input remains paused until you explicitly enable it with your app PIN." else if (testMode) "Input is enabled in test mode. Turn test mode off in Commands when you are ready for live commands." else "Input is enabled and live. Check in Commands that a command has reached this phone.", style = MaterialTheme.typography.bodyMedium) } }
        item {
            GlassCard {
                Eyebrow("BEFORE YOU RELY ON IT")
                ActionRow("Samsung setup", "Never sleeping apps & background access", Icons.Rounded.BatteryChargingFull, onGuide)
                Text("Test with dummy files and a second phone before relying on remote commands.", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable fun AccessCard(item: AccessItem, onFix: (AccessItem) -> Unit) {
    val color = if (item.ready) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
    GlassCard(Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBadge(accessIcon(item.id), color)
            Column(Modifier.weight(1f)) {
                Text(item.title, style = MaterialTheme.typography.titleMedium)
                Text(item.summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Box(Modifier.size(26.dp).background(color.copy(alpha = 0.13f), CircleShape), contentAlignment = Alignment.Center) {
                Icon(if (item.ready) Icons.Rounded.Check else Icons.Rounded.PriorityHigh, if (item.ready) "Granted" else "Needs attention", Modifier.size(16.dp), tint = color)
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(if (item.ready) "Granted" else if (item.optional) "Optional" else "Needs attention", style = MaterialTheme.typography.labelLarge, color = color)
            TextButton(onClick = { onFix(item) }) { Text(if (item.ready) "Review" else "Set up"); Spacer(Modifier.width(3.dp)); Icon(Icons.Rounded.ChevronRight, null, Modifier.size(18.dp)) }
        }
    }
}

@Composable fun AccessScreen(items: List<AccessItem>, onFix: (AccessItem) -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(22.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { PageHeading("DEVICE READINESS", "Permission centre", "Every permission has a purpose. Review it, then choose whether to grant access.") }
        item { GlassCard { Text("You stay in control", style = MaterialTheme.typography.titleMedium); Text("Nothing is required to explore read-only previews. Use Set up to read a consent explanation and open the relevant Android control. Status refreshes when you return.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) } }
        items(items, key = { it.id }) { AccessCard(it, onFix) }
        item { GlassCard { CheckLine("Boot receiver included"); Text("A generic reminder can appear before first unlock. Pending WIPE or RESET resumes after first phone unlock with a fresh 15-second alarm. No idle command service runs.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) } }
    }
}

@Composable fun GuideScreen(onAppSettings: () -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(22.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        item { PageHeading("A LITTLE GUIDANCE", "Confidence, built in.", "Clear steps for setup, commands and recovery.") }
        item {
            GlassCard {
                IconBadge(Icons.Rounded.BatteryChargingFull)
                Text("Samsung: keep it awake", style = MaterialTheme.typography.titleLarge)
                Text("1. Open Settings → Battery → Background usage limits. On some One UI versions, start at Battery and device care.")
                Text("2. Open Never sleeping apps → + → TextWipe → Add.")
                Text("3. In TextWipe's app info → Battery, choose Unrestricted if available. Grant the battery exemption in Permission centre too.")
                Text("Names differ by One UI version. New apps may take time to appear. Never sleeping is a manual check; Android does not expose a reliable status for it.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onAppSettings, Modifier.fillMaxWidth()) { Text("Open TextWipe app info") }
            }
        }
        item {
            GlassCard {
                IconBadge(Icons.Rounded.Notifications)
                Text("Access blocked by Android?", style = MaterialTheme.typography.titleLarge)
                Text("Android holds back some access for apps installed from a file. From Android 13 that covers notification access, and from Android 15 also SMS and Device Admin. If Android says Restricted setting, open Settings → Apps → TextWipe → the three-dot menu → Allow restricted settings, and authenticate if asked. The menu item appears after the first refusal.")
                Text("Only do this if you choose to trust TextWipe. Then return to Permission centre and tap Set up again.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onAppSettings, Modifier.fillMaxWidth()) { Text("Open app info") }
            }
        }
        item {
            GlassCard {
                Eyebrow("OWNER COMMANDS")
                Text("A word. A space. Your command PIN.", style = MaterialTheme.typography.titleLarge)
                Text("LOCK 482196", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
                Text("Example PIN only. Commands ignore letter case, and the right command PIN is accepted from any number. Your app PIN is separate: never text it.", style = MaterialTheme.typography.bodyMedium)
                val commands = listOf("LOCK" to "Lock the screen", "RING" to "Sound a loud alarm, subject to Android sound controls", "LOCATE" to "Reply with a location map link", "WIPE" to "Overwrite once and delete chosen folders", "RESET" to "Request a device reset, subject to Android management access")
                commands.forEach { (name, detail) -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) { Text(name, Modifier.width(64.dp), fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.primary); Text(detail, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium) } }
                HorizontalDivider()
                Text("Live commands require input enabled and test mode off. WIPE and RESET have a 15-second alarm that your app PIN cancels. RESET also requires separate arming, supported management, usable GPS and radio acknowledgement of its location SMS. Three wrong command PINs lock out that sender for one hour and attempt an alert to your trusted contact. A newer RING, WIPE or RESET replaces a ring that is still sounding.", style = MaterialTheme.typography.bodyMedium)
            }
        }
        item {
            GlassCard {
                Text("Important limits", style = MaterialTheme.typography.titleLarge)
                Text("• Force stop blocks future receivers until the app is opened again. SMS may be delayed until the first phone unlock after restarting.")
                Text("• Full-screen alarms depend on Android permission and lock-screen behaviour. A restart cannot make the app run while the phone is powered off.")
                Text("• A chat message (RCS) is not an SMS. Ask senders to choose Send as SMS, or turn on Message notifications.")
                Text("• RCS and WhatsApp notifications can hide message content and the sender's phone number. A direct SMS reply may be impossible.")
                Text("• A single overwrite is best effort on flash storage. Private app folders and cloud copies are outside shared-folder access.")
                Text("• Device Admin can be disabled in Android settings. Android 14+ full reset needs a one-time Device Owner setup. Portable public SD volumes block RESET; adopted-storage erasure is requested from Android. Factory Reset Protection may require the previously synced Google account.")
                Text("• Command history is encrypted on this phone and capped at 300 events / 1 MB. Sender numbers, outcomes and location results may be logged. PINs and message bodies are never saved. Notification triggers need visible recent message text from supported apps.")
            }
        }
        item { GlassCard { Eyebrow("BEFORE YOU ARM IT"); CheckLine("Choose a strong command PIN and a trusted contact"); Text("Preview commands, grant needed access, then test a dummy folder from a second phone.", style = MaterialTheme.typography.bodyMedium); Text("Keep your Google account name and password safe. They may be needed after a factory reset.", style = MaterialTheme.typography.bodyMedium) } }
    }
}
