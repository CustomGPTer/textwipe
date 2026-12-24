// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.core.net.toUri
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.jj.textwipe.platform.AccessItem
import uk.jj.textwipe.platform.AccessManager
import uk.jj.textwipe.platform.ActionService
import uk.jj.textwipe.platform.CommandCapabilities
import uk.jj.textwipe.platform.WipeScheduler
import uk.jj.textwipe.platform.FolderWipeService
import uk.jj.textwipe.engine.CommandRepository
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import uk.jj.textwipe.security.BiometricGate
import uk.jj.textwipe.security.SecureSettings
import uk.jj.textwipe.security.StorageReserve
import uk.jj.textwipe.ui.*

class MainActivity : FragmentActivity() {
    companion object { @JvmStatic var openingOff = false }
    private var unlocked by mutableStateOf(false)
    private var revision by mutableIntStateOf(0)
    private lateinit var access: AccessManager
    private var pendingItem by mutableStateOf<AccessItem?>(null)
    private var notice by mutableStateOf("")
    private var vault by mutableStateOf<SecureSettings?>(null)
    private var loading by mutableStateOf(true)
    private var restrictedHelp by mutableStateOf(false)
    private var confirmOwnerRemoval by mutableStateOf(false)
    private var requestedItem = ""
    private var settingsOpenedAt = 0L
    private var graceUntil = 0L
    private val permissionRequest = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        revision++
        // Android 15 blocks SMS access for apps installed from a file until the owner allows it once in App info.
        if (Build.VERSION.SDK_INT >= 35 && requestedItem in setOf("sms", "reply") && result.isNotEmpty() && result.values.none { it }) restrictedHelp = true
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()
        access = AccessManager(this)
        // Opening the encrypted settings can take a while on a slow phone, so it is done off the main thread.
        CommandRepository.peek()?.let { vault = it.settings; loading = false }
        if (loading) lifecycleScope.launch {
            vault = withContext(Dispatchers.IO) { runCatching { CommandRepository.get(applicationContext).settings }.getOrNull() }
            loading = false
            resumePending()
        }
        lifecycleScope.launch(Dispatchers.IO) { StorageReserve.prepare(applicationContext) }
        runCatching { WipeScheduler.channels(this) }
        val biometrics = BiometricGate(this)
        val firstStart = savedInstanceState == null && !openingOff
        setContent {
            var opening by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(firstStart) }
            // Reading revision subscribes the theme and all saved preferences to changes.
            val current = revision
            val settings = vault
            TextWipeTheme(settings?.text("theme", "dark") ?: "dark") {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    if (loading) {
                        Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) { CircularProgressIndicator() }
                    } else if (settings == null) {
                        Column(Modifier.safeDrawingPadding().padding(28.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                            Shield(Modifier.size(120.dp)); Text("Settings are protected", style = MaterialTheme.typography.headlineLarge)
                            Text("Encrypted settings or command state could not be opened. Access and execution stay locked. If the device key or encrypted data was lost, remove Device Admin in Android settings, then clear TextWipe storage and set up again.")
                            PrimaryButton("Open Android app settings") { startSafely(access.appSettings()) }
                        }
                    } else if (!settings.onboarded) {
                        var onboarding by remember { mutableStateOf(false) }
                        Box(Modifier.safeDrawingPadding()) {
                            if (onboarding) OnboardingScreen(settings, { grantForegroundSession() }, { onboarding = false })
                            else WelcomeScreen { onboarding = true }
                        }
                    } else if (!unlocked) {
                        Box(Modifier.safeDrawingPadding()) { UnlockScreen(settings, biometrics) { grantForegroundSession() } }
                    } else if (!settings.hasAppPin) {
                        Box(Modifier.safeDrawingPadding()) { AppPinScreen(settings) { revision++ } }
                    } else {
                        AppShell(settings, biometrics, current)
                    }
                    pendingItem?.let { item ->
                        AlertDialog(onDismissRequest = { pendingItem = null }, icon = { Icon(accessIcon(item.id), null) }, title = { Text(item.title) }, text = { Text(item.explanation, Modifier.verticalScroll(rememberScrollState())) }, confirmButton = {
                            TextButton(onClick = {
                                pendingItem = null
                                if (item.id == "listener" && runCatching { settings?.put("messageAccess", true) }.onFailure { notice = it.message ?: "Could not save. Try again." }.isFailure) return@TextButton
                                revision++
                                requestAccess(item)
                            }) { Text(if (item.ready) "Open system settings" else "Continue") }
                        }, dismissButton = { TextButton(onClick = { pendingItem = null }) { Text("Not now") } })
                    }
                    if (restrictedHelp) AlertDialog(onDismissRequest = { restrictedHelp = false }, title = { Text("Android did not allow it") }, text = { Text("If Android said Restricted setting: open App info, tap the three dots at the top right, choose Allow restricted settings, then come back and tap Set up again.\n\nAndroid 15 and later asks for this once for apps installed from a file.") },
                        confirmButton = { TextButton(onClick = { restrictedHelp = false; startSafely(access.appSettings()) }) { Text("Open App info") } }, dismissButton = { TextButton(onClick = { restrictedHelp = false }) { Text("Not now") } })
                    if (confirmOwnerRemoval) AlertDialog(onDismissRequest = { confirmOwnerRemoval = false }, title = { Text("Remove Device Owner too?") }, text = { Text("TextWipe is this phone's Device Owner, so Android does not let Device Admin be removed by itself. Removing both stops LOCK and RESET. Setting up Device Owner again needs a computer and a phone with no accounts.") },
                        confirmButton = { TextButton(onClick = { confirmOwnerRemoval = false; removeAdmin(owner = true) }) { Text("Remove both") } }, dismissButton = { TextButton(onClick = { confirmOwnerRemoval = false }) { Text("Keep") } })
                    if (notice.isNotEmpty()) AlertDialog(onDismissRequest = { notice = "" }, title = { Text("Android access") }, text = { Text(notice) }, confirmButton = { TextButton(onClick = { notice = "" }) { Text("OK") } })
                }
                // Animated opening on a cold start (2.5 s), then the welcome, PIN or main screen underneath.
                if (opening) OpeningScreen("TextWipe", "Quietly private. Clearly yours.", androidx.compose.ui.graphics.Color(0xFF090D16),
                    androidx.compose.ui.graphics.Color.White, androidx.compose.ui.graphics.Color(0xFFFFBA70), androidx.compose.ui.graphics.Color(0xFF121C2D),
                    onFinished = { opening = false })
            }
        }
    }
    override fun onResume() {
        super.onResume()
        // Returning from an Android screen that TextWipe opened keeps the session only
        // within the short grace window; anything later locks as before.
        if (graceUntil != 0L && SystemClock.elapsedRealtime() > graceUntil) unlocked = false
        graceUntil = 0L; settingsOpenedAt = 0L
        revision++
        resumePending()
    }
    /** A recent request that lost its service continues. An old one waits for the Resume button in Commands. */
    private fun resumePending() {
        val job = CommandRepository.peek()?.job?.value ?: return
        if (!job.active || FolderWipeService.running || ActionService.running || System.currentTimeMillis() - job.created !in 0..10 * 60_000L) return
        lifecycleScope.launch(Dispatchers.IO) { runCatching { WipeScheduler.launch(applicationContext, job.id) } }
    }
    private fun removeAdmin(owner: Boolean) {
        val policy = access.policy
        if (!policy.isAdminActive(access.admin)) { notice = "Device Admin is already off."; return }
        if (!owner && policy.isDeviceOwnerApp(packageName)) { confirmOwnerRemoval = true; return }
        @Suppress("DEPRECATION")
        val asked = runCatching { if (owner) policy.clearDeviceOwnerApp(packageName) else policy.removeActiveAdmin(access.admin) }
        lifecycleScope.launch {
            // Android does this in the background, and sometimes refuses without saying so.
            for (attempt in 1..20) { if (asked.isFailure || !policy.isAdminActive(access.admin)) break; delay(250) }
            notice = if (policy.isAdminActive(access.admin)) "Device Admin is still on. Android did not remove it. Open Device admin apps in Android settings to turn it off." else "Device Admin is off. LOCK and RESET no longer work."
            revision++
        }
    }
    private fun grantForegroundSession() {
        // A background PIN calculation must not undo the onStop session lock.
        unlocked = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        revision++
    }
    override fun onStop() {
        super.onStop()
        val now = SystemClock.elapsedRealtime()
        if (unlocked && settingsOpenedAt != 0L && now - settingsOpenedAt < 5_000L) {
            // The owner just tapped a TextWipe button that opens an Android permission
            // screen. Keep the session for two minutes so setup does not ask for the PIN
            // after every permission. Any other trip away locks the app straight away.
            graceUntil = now + 120_000L
        } else {
            unlocked = false
            graceUntil = 0L
        }
        settingsOpenedAt = 0L
        pendingItem = null
    }
    private fun startSafely(intent: Intent) {
        settingsOpenedAt = SystemClock.elapsedRealtime()
        runCatching { startActivity(intent) }.onFailure { settingsOpenedAt = 0L; notice = "This Android settings screen is unavailable. Open Settings → Apps → TextWipe to manage access." }
    }
    /** Websites open in the phone's browser. TextWipe has no internet permission of its own. */
    private fun openWeb(url: String) {
        if (url.startsWith("mailto:")) {
            runCatching { startActivity(Intent(Intent.ACTION_SENDTO, url.toUri())) }.onFailure { notice = "No email app is available. Write to ${url.removePrefix("mailto:")}" }
            return
        }
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addCategory(Intent.CATEGORY_BROWSABLE)) }
            .onFailure { notice = "No browser is available to open $url" }
    }
    private fun requestAccess(item: AccessItem) {
        if (item.id == "background" && access.items(false).none { it.id == "location" && it.ready }) {
            notice = "First grant precise location, then return to Background location and choose Allow all the time."
            return
        }
        val permissions = access.permissions(item.id)
        if (!item.ready && permissions.isNotEmpty()) {
            val asked = vault?.bool("asked_${item.id}") == true
            if (asked && permissions.all { !ActivityCompat.shouldShowRequestPermissionRationale(this, it) }) startSafely(access.appSettings())
            else { requestedItem = item.id; runCatching { vault?.put("asked_${item.id}", true) }; permissionRequest.launch(permissions) }
        } else startSafely(access.settingsIntent(item.id))
    }
    @Composable private fun AppShell(settings: SecureSettings, biometrics: BiometricGate, current: Int) {
        val repo = remember { CommandRepository.get(this) }
        val eventRevision by repo.revision.collectAsStateWithLifecycle()
        val job by repo.job.collectAsStateWithLifecycle()
        // Only the hourly limit on wrong command PINs needs a clock. Ticking every second otherwise
        // recomposed every screen and re-ran all readiness checks once a second.
        val lockedUntil = remember(current, eventRevision) { runCatching { repo.guard().slowedUntil(System.currentTimeMillis()) }.getOrDefault(0L) }
        val remoteLocked by produceState(lockedUntil > System.currentTimeMillis(), lockedUntil) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    val left = lockedUntil - System.currentTimeMillis()
                    value = left > 0
                    if (left <= 0) break
                    delay(left.coerceIn(250L, 1000L))
                }
            }
        }
        var tab by remember { mutableIntStateOf(0) }
        var page by remember { mutableStateOf<String?>(null) }
        val items = remember(current, eventRevision) { access.items(settings.bool("messageAccess")) }
        val inputReady = remember(current, eventRevision) { WipeScheduler.commonBlockers(this@MainActivity, false, settings.bool("messageAccess")).isEmpty() }
        val ime = WindowInsets.ime
        val density = LocalDensity.current
        val typing by remember(ime, density) { derivedStateOf { ime.getBottom(density) > 0 } }
        BackHandler(tab != 0 || page != null) { if (page != null) page = null else tab = 0 }
        Scaffold(containerColor = MaterialTheme.colorScheme.background, contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal), bottomBar = {
            // Solid, full-width and flush to the bottom. Material 3 supplies icon pills.
            // It makes way for the keyboard, so the box being typed in stays in view.
            if (!typing) TextWipeNavigationBar(tab) { tab = it; page = null }
        }) { padding ->
            Box(Modifier.padding(padding).consumeWindowInsets(padding).imePadding()) {
                if (page == "folders") FolderSelectionScreen(repo) { page = null }
                else if (page == "guide") GuideScreen { startSafely(access.appSettings()) }
                else Crossfade(tab, label = "Navigation") { selected ->
                    when (selected) {
                        0 -> Dashboard(items, { tab = 3 }, { page = "guide" }, { pendingItem = it }, settings.bool("engineEnabled"), settings.bool("testMode", true), inputReady, job, repo.roots().size, remoteLocked) { tab = 1 }
                        1 -> CommandControlsScreen(repo, { page = "folders" }, { tab = 3 }, { pendingItem = items.first { it.id == "listener" } }, { tab = 4 }, remoteLocked, current)
                        2 -> HistoryScreen(repo)
                        3 -> AccessScreen(items) { pendingItem = it }
                        else -> SettingsScreen(settings, biometrics, { revision++; repo.changed() }, { unlocked = false }, { pendingItem = items.first { it.id == "listener" } }, { removeAdmin(owner = false) }, { startSafely(access.appSettings()) }, { tab = 1 }, { page = "guide" }, { openWeb(APPS_HUB) }, { openWeb(it) }, remember(current, eventRevision) { CommandCapabilities.listenerGranted(this@MainActivity) })
                    }
                }
            }
        }
    }
}
