// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.engine

import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.nio.file.*
import java.nio.file.attribute.FileTime
import java.util.concurrent.atomic.AtomicInteger

class FolderWiperTest {
    private lateinit var volume: Path
    private lateinit var chosen: Path
    private lateinit var outside: Path
    private lateinit var safety: FolderSafety
    @Before fun setup() {
        volume = Files.createTempDirectory("textwipe-test-volume-").toRealPath()
        chosen = Files.createDirectory(volume.resolve("Chosen"))
        outside = Files.createDirectory(volume.resolve("Keep"))
        safety = FolderSafety(listOf(volume))
        Files.newDirectoryStream(chosen).use { assumeTrue(it is SecureDirectoryStream<*>) }
    }
    @After fun cleanup() {
        if (::volume.isInitialized) Files.walk(volume).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) } }
    }
    @Test fun scanIsReadOnlyAndRemovesOverlappingSelections() {
        val child = Files.createDirectory(chosen.resolve("Child"))
        val file = Files.write(child.resolve("photo.bin"), byteArrayOf(10, 20, 30, 40))
        val before = Files.readAllBytes(file)
        val plan = FolderWiper(safety).scan(listOf(chosen.toString(), child.toString(), chosen.toString()))
        assertEquals(1, plan.roots.size); assertEquals(1, plan.files.size); assertEquals(4L, plan.bytes)
        assertArrayEquals(before, Files.readAllBytes(file))
    }
    @Test fun overwriteAndDeleteNeverTouchesUnselectedFilesOrSymlinkTargets() {
        Files.write(chosen.resolve("selected.bin"), ByteArray(150_000) { 55 })
        val keep = Files.write(outside.resolve("keep.bin"), byteArrayOf(8, 9))
        Files.createSymbolicLink(chosen.resolve("link.bin"), keep)
        val wiper = FolderWiper(safety); val plan = wiper.scan(listOf(chosen.toString()))
        val result = wiper.execute(plan, { false })
        assertEquals(1, result.deleted); assertEquals(1, result.skipped); assertEquals(0, result.failed)
        assertFalse(Files.exists(chosen.resolve("selected.bin"))); assertTrue(Files.isDirectory(chosen))
        assertArrayEquals(byteArrayOf(8, 9), Files.readAllBytes(keep)); assertTrue(Files.isSymbolicLink(chosen.resolve("link.bin")))
    }
    @Test fun changedFilesAreRetained() {
        val file = Files.write(chosen.resolve("changed.bin"), byteArrayOf(1, 2))
        val wiper = FolderWiper(safety); val plan = wiper.scan(listOf(chosen.toString()))
        Files.write(file, byteArrayOf(3, 4)); Files.setLastModifiedTime(file, FileTime.fromMillis(plan.files.single().modified + 5000))
        val result = wiper.execute(plan, { false })
        assertEquals(0, result.deleted); assertEquals(1, result.skipped); assertArrayEquals(byteArrayOf(3, 4), Files.readAllBytes(file))
    }
    @Test fun hardLinksCannotOverwriteAnUnselectedName() {
        val keep = Files.write(outside.resolve("shared.bin"), byteArrayOf(7, 8, 9))
        Files.createLink(chosen.resolve("linked.bin"), keep)
        val wiper = FolderWiper(safety); val plan = wiper.scan(listOf(chosen.toString()))
        assertEquals(0, plan.files.size); assertEquals(1, plan.skipped)
        val result = wiper.execute(plan, { false })
        assertEquals(0, result.deleted); assertArrayEquals(byteArrayOf(7, 8, 9), Files.readAllBytes(keep))
    }
    @Test fun parentDirectoryReplacedBySymlinkCannotEscapeChosenRoot() {
        val child = Files.createDirectory(chosen.resolve("Child"))
        Files.write(child.resolve("target"), byteArrayOf(1))
        val keep = Files.write(outside.resolve("target"), byteArrayOf(9))
        val wiper = FolderWiper(safety); val plan = wiper.scan(listOf(chosen.toString()))
        Files.delete(child.resolve("target")); Files.delete(child); Files.createSymbolicLink(child, outside)
        val result = wiper.execute(plan, { false })
        assertEquals(0, result.deleted); assertEquals(1, result.failed)
        assertArrayEquals(byteArrayOf(9), Files.readAllBytes(keep))
    }
    @Test fun rootAndProtectedAndroidDirectoriesAreRejected() {
        assertThrows(IllegalArgumentException::class.java) { safety.validate(volume) }
        val data = Files.createDirectories(volume.resolve("Android/data/private"))
        assertThrows(IllegalArgumentException::class.java) { safety.validate(data) }
        val media = Files.createDirectories(volume.resolve("Android/media/com.whatsapp/WhatsApp/Media"))
        assertEquals(media, safety.validate(media))
    }
    @Test fun cancellationBeforeWorkLeavesFilesIntact() {
        val file = Files.write(chosen.resolve("keep.bin"), byteArrayOf(2, 4))
        val wiper = FolderWiper(safety); val result = wiper.execute(wiper.scan(listOf(chosen.toString())), { true })
        assertTrue(result.stopped); assertEquals(0, result.deleted); assertArrayEquals(byteArrayOf(2, 4), Files.readAllBytes(file))
    }
    @Test fun cancellationDuringOverwriteNeverDeletesPartiallyOverwrittenFile() {
        val file = Files.write(chosen.resolve("stop.bin"), ByteArray(1_000_000) { 99 })
        val wiper = FolderWiper(safety); val plan = wiper.scan(listOf(chosen.toString()))
        val checks = AtomicInteger()
        val result = wiper.execute(plan, { checks.incrementAndGet() > 5 })
        assertTrue(result.stopped); assertEquals(0, result.deleted); assertTrue(Files.exists(file)); assertEquals(1_000_000, Files.size(file).toInt())
    }
    @Test fun traversalInTamperedManifestIsRejected() {
        val file = Files.write(chosen.resolve("normal"), byteArrayOf(1))
        val keep = Files.write(outside.resolve("keep"), byteArrayOf(7))
        val wiper = FolderWiper(safety); val plan = wiper.scan(listOf(chosen.toString()))
        val bad = plan.copy(files = listOf(plan.files.single().copy(relative = "../Keep/keep")))
        assertThrows(IllegalArgumentException::class.java) { wiper.execute(bad, { false }) }
        assertArrayEquals(byteArrayOf(7), Files.readAllBytes(keep)); assertTrue(Files.exists(file))
    }
    @Test fun scanLimitFailsBeforeAnyOverwrite() {
        val file = Files.write(chosen.resolve("a"), byteArrayOf(5))
        Files.write(chosen.resolve("b"), byteArrayOf(6))
        assertThrows(IllegalStateException::class.java) { FolderWiper(safety, 1).scan(listOf(chosen.toString())) }
        assertArrayEquals(byteArrayOf(5), Files.readAllBytes(file))
    }
}
