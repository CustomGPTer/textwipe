// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.platform

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.media.AudioManager
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import uk.jj.textwipe.engine.*
import uk.jj.textwipe.testing.AllFilesAllowed
import uk.jj.textwipe.testing.FullScreenAllowed
import uk.jj.textwipe.testing.TestApp
import uk.jj.textwipe.testing.TestApp.app
import java.io.File

/** The countdown is real, so this takes a little while. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, 35], shadows = [FullScreenAllowed::class, AllFilesAllowed::class])
class ServicesTest {
    private lateinit var repo: CommandRepository
    private val audio get() = app.getSystemService(AudioManager::class.java)
    private fun job(command: Command, phase: WipePhase = WipePhase.PENDING, age: Long = 0, volume: Int = -1) = PendingWipe("j", phase, System.currentTimeMillis() - age, TestApp.OWNER, "SMS", 0, 0, command = command, replyNumber = TestApp.OWNER, oldVolume = volume)
    private fun waitUntil(seconds: Int, what: () -> Boolean) { val end = System.nanoTime() + seconds * 1_000_000_000L; while (!what() && System.nanoTime() < end) { shadowOf(android.os.Looper.getMainLooper()).idle(); Thread.sleep(20) } }
    private fun refusing(): Context = object : ContextWrapper(app) {
        override fun startForegroundService(service: Intent): android.content.ComponentName? = throw IllegalStateException("not allowed")
        override fun getApplicationContext(): Context = app
    }

    @Test fun everyServiceShowsItselfBeforeAnythingElse() {
        repo = TestApp.ready()
        // With nothing to do, each one must still have been shown, or Android ends the app.
        fun <T : Service> check(type: Class<T>) {
            val service = Robolectric.buildService(type, Intent()).create(); service.startCommand(0, 1)
            assertNotEquals(type.simpleName, 0, shadowOf(service.get()).lastForegroundNotificationId); service.destroy()
        }
        check(ActionService::class.java); check(FolderWipeService::class.java); check(ReplyService::class.java)
    }
    @Test fun aSlowCheckIsHeldOpenUntilItIsFinished() {
        repo = TestApp.ready()
        while (shadowOf(app).nextStartedService != null) Unit
        val finished = java.util.concurrent.CountDownLatch(1); ReplyService.hold(app, finished)
        val asked = shadowOf(app).nextStartedService; assertEquals("ReplyService", asked.component?.className?.substringAfterLast('.'))
        val service = Robolectric.buildService(ReplyService::class.java, asked).create(); service.startCommand(0, 1)
        assertNotNull(shadowOf(service.get()).lastForegroundNotification); Thread.sleep(200); assertFalse(shadowOf(service.get()).isStoppedBySelf)
        finished.countDown(); waitUntil(5) { shadowOf(service.get()).isStoppedBySelf }; assertTrue(shadowOf(service.get()).isStoppedBySelf); service.destroy()
    }
    @Test fun aCommandThatAndroidHeldBackForTooLongIsNotRun() {
        repo = TestApp.ready(); val done = java.util.concurrent.CountDownLatch(1)
        val old = android.os.SystemClock.elapsedRealtime() - 16 * 60_000L
        CommandGateway.submit(app, IncomingCommand(ParsedCommand(Command.RING, TestApp.COMMAND_PIN), Transport.SMS, TestApp.OWNER, "late", replyNumber = TestApp.OWNER, received = old)) { done.countDown() }
        assertTrue(done.await(20, java.util.concurrent.TimeUnit.SECONDS)); assertNull(repo.job.value); assertTrue(repo.events.value.any { it.outcome == "TOO LATE" })
    }
    @Test fun ringOpensItsPinScreenFromTheFirstNotification() {
        repo = TestApp.ready()
        repo.setJob(job(Command.RING))
        val service = Robolectric.buildService(ActionService::class.java, Intent().putExtra("id", "j")).create(); service.startCommand(0, 1)
        val first: Notification = shadowOf(service.get()).lastForegroundNotification
        assertEquals(WipeScheduler.ALARM_CHANNEL, first.channelId); assertNotNull(first.fullScreenIntent)
        service.destroy()
    }
    @Test fun anExpiredRingPutsTheVolumeBack() {
        repo = TestApp.ready()
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_ALARM); audio.setStreamVolume(AudioManager.STREAM_ALARM, max, 0)
        repo.setJob(job(Command.RING, WipePhase.WIPING, 10 * 60_000L, volume = 1))
        val service = Robolectric.buildService(ActionService::class.java, Intent().putExtra("id", "j")).create(); service.startCommand(0, 1)
        waitUntil(10) { repo.job.value?.active == false && audio.getStreamVolume(AudioManager.STREAM_ALARM) == 1 }
        assertEquals(WipePhase.FAILED, repo.job.value?.phase); assertEquals(1, audio.getStreamVolume(AudioManager.STREAM_ALARM)); service.destroy()
    }
    @Test fun aRefusedStartIsRetriedThenFreed() {
        repo = TestApp.ready()
        repo.setJob(job(Command.RING))
        WipeScheduler.launch(refusing(), "j")
        assertEquals("an exact alarm tries again", 1, shadowOf(app.getSystemService(AlarmManager::class.java)).scheduledAlarms.size)
        repeat(2) { WipeScheduler.retryOrFail(app, "j"); assertTrue(repo.job.value!!.active) }
        WipeScheduler.retryOrFail(app, "j")
        assertEquals(WipePhase.FAILED, repo.job.value!!.phase); assertTrue(repo.events.value.any { it.outcome == "START BLOCKED" })
    }
    @Test fun theRestartReminderGoesWhenThePhoneIsUnlocked() {
        repo = TestApp.ready()
        val notices = app.getSystemService(NotificationManager::class.java)
        BootCheckpoint.save(app, true); BootCheckpoint.notifyBeforeUnlock(app); assertEquals(1, shadowOf(notices).size())
        BootReceiver.resume(app); assertEquals(0, shadowOf(notices).size())
    }
    @Test fun aRingFromBeforeALongPowerOffDoesNotStart() {
        repo = TestApp.ready()
        while (shadowOf(app).nextStartedService != null) Unit
        repo.setJob(job(Command.RING, WipePhase.WIPING, 30 * 60_000L)); BootReceiver.resume(app)
        assertFalse(repo.job.value!!.active); assertNull(shadowOf(app).nextStartedService)
        repo.setJob(job(Command.WIPE, WipePhase.COUNTDOWN, 30 * 60_000L)); BootReceiver.resume(app)
        assertEquals("FolderWipeService", shadowOf(app).nextStartedService?.component?.className?.substringAfterLast('.'))
    }
    @Test fun aWipeErasesWhatIsThereAndReportsWhatIsNot() {
        repo = TestApp.ready()
        val photos = TestApp.folder("DCIM", "a.jpg", "b.jpg"); val gone = TestApp.folder("Pictures", "c.jpg"); val other = TestApp.folder("Music", "keep.mp3")
        repo.setRoots(listOf(photos.path, gone.path)); repo.settings.updateControls(true, false); gone.deleteRecursively()
        assertEquals(emptyList<String>(), CommandCapabilities.blockers(app, repo, Command.WIPE))
        while (shadowOf(app).nextStartedService != null) Unit
        TestApp.send(Command.WIPE); val id = repo.job.value!!.id
        // Taken after the text and before the warning: it must be erased as well.
        File(photos, "late.jpg").writeText("private")
        val before = audio.getStreamVolume(AudioManager.STREAM_ALARM)
        val service = Robolectric.buildService(FolderWipeService::class.java, Intent().putExtra("id", id)).create(); service.startCommand(0, 1)
        waitUntil(10) { repo.job.value?.phase == WipePhase.COUNTDOWN }
        assertEquals(3, repo.job.value!!.files); assertTrue("nothing is erased during the warning", File(photos, "a.jpg").exists())
        waitUntil(30) { repo.job.value?.active == false && !FolderWipeService.running }
        assertEquals(repo.job.value!!.detail, WipePhase.PARTIAL, repo.job.value!!.phase)
        assertEquals(emptyList<String>(), photos.list()!!.toList()); assertTrue(File(other, "keep.mp3").exists())
        assertTrue(repo.events.value.first { it.outcome == "PARTIAL" }.detail.contains("Pictures"))
        assertEquals(before, audio.getStreamVolume(AudioManager.STREAM_ALARM))
        val started = generateSequence { shadowOf(app).nextStartedService }.toList()
        assertEquals("the result is texted separately", "WIPE", started.last { it.component?.className?.endsWith("ReplyService") == true }.getStringExtra("command"))
        service.destroy()
    }
    @Test fun aWipeThatResumesBeforeStorageIsReadyWaitsForIt() {
        // As after a restart on Android 14, where this WIPE was found to fail.
        repo = TestApp.ready(minutesOn = 1)
        val photos = TestApp.folder("DCIM", "a.jpg"); repo.setRoots(listOf(photos.path)); repo.settings.updateControls(true, false)
        TestApp.send(Command.WIPE); val id = repo.job.value!!.id; val away = File(photos.parentFile, "away"); assertTrue(photos.renameTo(away))
        assertEquals(emptyList<String>(), CommandCapabilities.blockers(app, repo, Command.WIPE))
        val service = Robolectric.buildService(FolderWipeService::class.java, Intent().putExtra("id", id)).create(); service.startCommand(0, 1)
        waitUntil(2) { repo.job.value?.phase != WipePhase.PENDING }; assertEquals(WipePhase.PENDING, repo.job.value?.phase)
        assertTrue(away.renameTo(photos)); waitUntil(10) { repo.job.value?.phase == WipePhase.COUNTDOWN }
        assertEquals(WipePhase.COUNTDOWN, repo.job.value?.phase); service.destroy()
    }
    @Test fun theAppPinStopsAWipeBeforeAnythingIsErased() {
        repo = TestApp.ready()
        val photos = TestApp.folder("DCIM", "a.jpg"); repo.setRoots(listOf(photos.path)); repo.settings.updateControls(true, false)
        TestApp.send(Command.WIPE); val id = repo.job.value!!.id
        val service = Robolectric.buildService(FolderWipeService::class.java, Intent().putExtra("id", id)).create(); service.startCommand(0, 1)
        waitUntil(10) { repo.job.value?.phase == WipePhase.COUNTDOWN }
        assertFalse(repo.tryCancel(id, TestApp.COMMAND_PIN).accepted); assertTrue(repo.tryCancel(id, TestApp.APP_PIN).accepted)
        waitUntil(5) { !FolderWipeService.running }
        assertTrue(File(photos, "a.jpg").exists()); assertEquals(WipePhase.CANCELLED, repo.job.value!!.phase); service.destroy()
    }
    @Test fun anInterruptedWipeStaysPendingForAFreshWarning() {
        repo = TestApp.ready()
        val photos = TestApp.folder("DCIM", "a.jpg"); repo.setRoots(listOf(photos.path)); repo.settings.updateControls(true, false)
        TestApp.send(Command.WIPE); val id = repo.job.value!!.id
        val service = Robolectric.buildService(FolderWipeService::class.java, Intent().putExtra("id", id)).create(); service.startCommand(0, 1)
        waitUntil(10) { repo.job.value?.phase == WipePhase.COUNTDOWN }
        service.destroy(); Thread.sleep(500)
        repo = TestApp.restart()
        assertTrue(repo.job.value!!.active); assertEquals(listOf(photos.path), repo.plannedFolders(id)); assertTrue(File(photos, "a.jpg").exists())
    }
}
