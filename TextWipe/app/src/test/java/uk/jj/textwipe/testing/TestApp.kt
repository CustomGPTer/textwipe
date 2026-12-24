// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.testing

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.location.LocationManager
import android.os.Environment
import androidx.test.core.app.ApplicationProvider
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowAlarmManager
import org.robolectric.shadows.ShadowEnvironment
import org.robolectric.shadows.ShadowMediaPlayer
import org.robolectric.shadows.ShadowNotificationManager
import org.robolectric.shadows.ShadowSystemClock
import uk.jj.textwipe.engine.Command
import uk.jj.textwipe.engine.CommandGateway
import uk.jj.textwipe.engine.CommandRepository
import uk.jj.textwipe.engine.IncomingCommand
import uk.jj.textwipe.engine.ParsedCommand
import uk.jj.textwipe.engine.Transport
import uk.jj.textwipe.platform.TextWipeAdmin
import uk.jj.textwipe.security.SecureSettings
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Special access that the test runtime cannot grant by itself: full-screen alerts and all files. */
@Implements(NotificationManager::class)
class FullScreenAllowed : ShadowNotificationManager() {
    @Implementation(minSdk = 34) fun canUseFullScreenIntent(): Boolean = true
}
@Implements(Environment::class)
class AllFilesAllowed : ShadowEnvironment() {
    companion object { @JvmStatic @Implementation(minSdk = 30) fun isExternalStorageManager(): Boolean = true }
}

/** A phone that has been set up, for tests that need the real settings, history and command path. */
object TestApp {
    const val APP_PIN = "4821"
    const val COMMAND_PIN = "730264"
    const val OWNER = "+447700900123"
    private var next = 0
    val app: Application get() = ApplicationProvider.getApplicationContext()
    fun forget() = listOf(CommandRepository::class.java, SecureSettings::class.java).forEach { type ->
        type.declaredFields.first { it.name == "instance" }.apply { isAccessible = true }.set(null, null)
    }
    fun restart(): CommandRepository { forget(); return CommandRepository.get(app) }
    fun ready(live: Boolean = true, minutesOn: Long = 20): CommandRepository {
        FakeAndroidKeyStore.install(); forget()
        ShadowSystemClock.advanceBy(java.time.Duration.ofMinutes(minutesOn))
        shadowOf(app).grantPermissions(Manifest.permission.RECEIVE_SMS, Manifest.permission.SEND_SMS, Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_BACKGROUND_LOCATION, Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        shadowOf(app.getSystemService(LocationManager::class.java)).setLocationEnabled(true)
        val notices = app.getSystemService(NotificationManager::class.java)
        shadowOf(notices).setNotificationPolicyAccessGranted(true); notices.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        shadowOf(app.getSystemService(DevicePolicyManager::class.java)).setActiveAdmin(ComponentName(app, TextWipeAdmin::class.java))
        org.robolectric.shadows.ShadowSubscriptionManager.setDefaultSmsSubscriptionId(1)
        ShadowMediaPlayer.setMediaInfoProvider { ShadowMediaPlayer.MediaInfo(5_000, 0) }
        return CommandRepository.get(app).also { it.settings.finishOnboarding(APP_PIN, COMMAND_PIN); if (live) it.settings.updateControls(true, false) }
    }
    fun folder(name: String, vararg files: String): File = File(Environment.getExternalStorageDirectory().apply { mkdirs() }.canonicalFile, name).apply { mkdirs(); files.forEach { File(this, it).writeText("private") } }
    /** Sends a command down the real path and waits until it has been dealt with. */
    fun send(command: Command, pin: String = COMMAND_PIN, sender: String = OWNER, route: Transport = Transport.SMS, id: String = "message-${next++}", smsApp: Boolean = false) {
        val done = CountDownLatch(1)
        CommandGateway.submit(app, IncomingCommand(ParsedCommand(command, pin), route, sender, id, smsApp, sender.takeIf { it.startsWith("+") })) { done.countDown() }
        check(done.await(30, TimeUnit.SECONDS))
    }
    fun fillStorage() { File(app.dataDir, "shared_prefs").let { it.deleteRecursively(); it.writeText("full") } }
    fun freeStorage() { File(app.dataDir, "shared_prefs").delete() }
}
