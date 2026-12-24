// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.engine

import android.Manifest
import android.media.AudioManager
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import uk.jj.textwipe.platform.ActionService
import uk.jj.textwipe.platform.CommandCapabilities
import uk.jj.textwipe.platform.FolderWipeService
import uk.jj.textwipe.platform.SmsReplies
import uk.jj.textwipe.platform.WipeScheduler
import uk.jj.textwipe.security.SecureSettings
import uk.jj.textwipe.testing.AllFilesAllowed
import uk.jj.textwipe.testing.FullScreenAllowed
import uk.jj.textwipe.testing.TestApp
import uk.jj.textwipe.testing.TestApp.app
import uk.jj.textwipe.testing.TestApp.send
import java.io.File

/** Faults found in 1.0.4, each checked on the path a real text takes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, 35], shadows = [FullScreenAllowed::class, AllFilesAllowed::class])
class CommandPathTest {
    private lateinit var repo: CommandRepository
    private val latest get() = repo.events.value.first()
    private fun started() = generateSequence { shadowOf(app).nextStartedService }.map { it.component?.className?.substringAfterLast('.') }.toList()
    private fun job(command: Command, phase: WipePhase, age: Long, volume: Int = -1) = PendingWipe("old", phase, System.currentTimeMillis() - age, TestApp.OWNER, "SMS", 0, 0, command = command, replyNumber = TestApp.OWNER, oldVolume = volume)
    @Before fun setUp() { repo = TestApp.ready() }

    @Test fun nothingLooksReadyWhenNoTextCanArrive() {
        shadowOf(app).denyPermissions(Manifest.permission.RECEIVE_SMS)
        assertTrue(WipeScheduler.commonBlockers(app, false, false).any { it.contains("Receive SMS") })
        Command.entries.forEach { command -> assertTrue(command.name, CommandCapabilities.blockers(app, repo, command).any { it.contains("Receive SMS") }) }
    }
    @Test fun locateNeedsAWayToAnswer() {
        assertEquals(emptyList<String>(), CommandCapabilities.blockers(app, repo, Command.LOCATE))
        shadowOf(app).denyPermissions(Manifest.permission.SEND_SMS)
        assertTrue(CommandCapabilities.blockers(app, repo, Command.LOCATE).single().contains("Send SMS"))
        assertEquals("LOCK still works without a reply", emptyList<String>(), CommandCapabilities.blockers(app, repo, Command.LOCK))
        assertTrue(CommandCapabilities.warnings(app, repo, Command.LOCK).single().contains("cannot text back"))
    }
    @Test fun lockAndLocateDoNotWaitForAnotherCommand() {
        repo.setJob(job(Command.RING, WipePhase.PENDING, 5_000)); started()
        send(Command.LOCK); send(Command.LOCATE)
        assertEquals(listOf("ReplyService", "ReplyService"), started())
        assertTrue(repo.events.value.any { it.command == "LOCK" && it.outcome == "LOCK REQUESTED" })
        assertTrue("the ring is left alone", repo.job.value!!.active)
    }
    @Test fun aRequestThatNeverRanIsReplaced() {
        repo.setJob(job(Command.RESET, WipePhase.PENDING, 48 * 3_600_000L)); started()
        send(Command.RING)
        assertEquals(Command.RING, repo.job.value!!.command); assertTrue(repo.job.value!!.active); assertEquals(listOf("ActionService"), started())
        assertTrue(repo.events.value.any { it.command == "RESET" && it.outcome == "REPLACED" })
    }
    @Test fun aWipeThatIsStartingIsNotReplaced() {
        repo.setJob(job(Command.WIPE, WipePhase.PENDING, 5_000)); started()
        send(Command.RING)
        assertEquals("BLOCKED", latest.outcome); assertEquals(Command.WIPE, repo.job.value!!.command); assertEquals(emptyList<String>(), started())
    }
    @Test fun aNewRingReplacesTheOldOneAndRestoresTheVolume() {
        val audio = app.getSystemService(AudioManager::class.java); val max = audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)
        audio.setStreamVolume(AudioManager.STREAM_ALARM, max, 0)
        repo.setJob(job(Command.RING, WipePhase.WIPING, 20_000, volume = 2))
        send(Command.RING)
        assertEquals(2, audio.getStreamVolume(AudioManager.STREAM_ALARM)); assertNotEquals("old", repo.job.value!!.id)
    }
    @Test fun wrongPinsFromOneNumberDoNotLockOutTheOwner() {
        repeat(3) { send(Command.LOCK, "111111", "+447700900987") }
        send(Command.LOCK, sender = "+447700900987"); assertEquals("REMOTE INPUT LOCKED", latest.outcome)
        send(Command.LOCK); assertTrue(repo.events.value.any { it.sender == TestApp.OWNER && it.outcome == "LOCK REQUESTED" })
    }
    @Test fun theSameSmsNotificationNeverCountsAgain() {
        repo.settings.put("messageAccess", true)
        val sender = "+447700900987"; val key = SenderKey.of(sender)
        send(Command.LOCK, "111111", sender)
        send(Command.LOCK, "111111", sender, Transport.NOTIFICATION, "notice", smsApp = true)
        assertEquals(1, repo.guard().senders.getValue(key).failures)
        // The messaging app shows the same notification again 20 seconds later.
        val envelope = org.json.JSONObject(repo.settings.text("lastSmsEnvelope")); envelope.put("time", envelope.getLong("time") - 20_000); repo.settings.put("lastSmsEnvelope", envelope.toString())
        send(Command.LOCK, "111111", sender, Transport.NOTIFICATION, "notice", smsApp = true)
        assertEquals(1, repo.guard().senders.getValue(key).failures)
    }
    @Test fun damagedHistoryOrRequestDoesNotDisableTheApp() {
        repo.record("LOCK", "SMS", "x", "y", "z"); repo.setJob(job(Command.WIPE, WipePhase.PENDING, 0))
        File(app.noBackupFilesDir, "command-history.bin").writeBytes(ByteArray(64) { 7 }); File(app.noBackupFilesDir, "pending-wipe.bin").writeBytes(ByteArray(64) { 7 })
        repo = TestApp.restart()
        assertNull(repo.job.value); assertTrue(repo.events.value.any { it.outcome == "SET ASIDE" })
        assertTrue("the damaged log is kept, not deleted", File(app.noBackupFilesDir, "command-history.bin.damaged").exists())
        send(Command.LOCK); assertTrue(repo.events.value.any { it.outcome == "LOCK REQUESTED" })
    }
    @Test fun fullStorageDoesNotStopACommand() {
        TestApp.fillStorage(); started()
        try { send(Command.LOCK); assertTrue(repo.events.value.any { it.outcome == "LOCK REQUESTED" }); assertEquals(listOf("ReplyService"), started()) } finally { TestApp.freeStorage() }
    }
    @Test fun aFinishedRequestThatCouldNotBeSavedDoesNotComeBack() {
        repo.setJob(job(Command.WIPE, WipePhase.WIPING, 0))
        val file = File(app.noBackupFilesDir, "pending-wipe.bin"); val blocker = File(app.noBackupFilesDir, "pending-wipe.bin.new").apply { mkdirs(); File(this, "x").writeText("x") }
        repo.updateActive("old") { it.copy(phase = WipePhase.COMPLETE) }
        blocker.deleteRecursively()
        assertFalse(file.exists() && TestApp.restart().job.value?.active == true)
    }
    @Test fun resetIsDisarmedByAnUpdateAndByAFolderChange() {
        repo.changeResetConsent(true); assertTrue(TestApp.restart().settings.bool("resetConsent"))
        SecureSettings.get(app).disarmResetAfterUpdate(uk.jj.textwipe.BuildConfig.VERSION_CODE + 1); assertFalse(SecureSettings.get(app).bool("resetConsent"))
        repo = CommandRepository.get(app); repo.changeResetConsent(true); repo.setRoots(listOf(TestApp.folder("DCIM").path)); assertFalse(repo.settings.bool("resetConsent"))
    }
    @Test fun aFolderListWithMissingFoldersCanStillBeEdited() {
        val kept = TestApp.folder("DCIM", "p.jpg"); val first = TestApp.folder("Pictures"); val second = TestApp.folder("Music")
        repo.setRoots(listOf(kept.path, first.path, second.path)); first.deleteRecursively(); second.deleteRecursively()
        repo.setRoots(repo.roots() - first.path); repo.setRoots(repo.roots() - second.path)
        assertEquals(listOf(kept.path), repo.roots())
    }
    @Test fun noTrustedContactIsSaidPlainly() {
        SmsReplies.alert(app, "", TestApp.OWNER, false)
        assertEquals("NO TRUSTED CONTACT", latest.outcome)
    }
    @Test fun arrivalIsRemembered() {
        assertNull(repo.lastArrival()); send(Command.LOCK); assertEquals("SMS", repo.lastArrival()?.first)
        assertEquals("SMS", TestApp.restart().lastArrival()?.first)
    }
    @Test fun textedPinCannotCancelAndGuessingIsSlowed() {
        repo.setJob(job(Command.WIPE, WipePhase.COUNTDOWN, 0))
        assertFalse(repo.tryCancel("old", TestApp.COMMAND_PIN).accepted); assertTrue(repo.job.value!!.active)
        assertEquals(0, repo.tryCancel("old", "0001").wait); assertEquals(2, repo.tryCancel("old", "0002").wait)
        assertFalse("still waiting", repo.tryCancel("old", TestApp.APP_PIN).accepted)
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofSeconds(3))
        assertTrue(repo.tryCancel("old", TestApp.APP_PIN).accepted); assertFalse(repo.job.value!!.active)
    }
    @Test fun aLiveCommandStartsItsServiceAtOnce() {
        val folder = TestApp.folder("DCIM", "p.jpg")
        repo.setRoots(listOf(folder.path)); repo.settings.updateControls(true, false); started()
        send(Command.WIPE); assertEquals(latest.detail, listOf("FolderWipeService"), started())
        assertFalse(ActionService.running || FolderWipeService.running)
        assertEquals("no alarm delay", 0, shadowOf(app.getSystemService(android.app.AlarmManager::class.java)).scheduledAlarms.size)
    }
}
