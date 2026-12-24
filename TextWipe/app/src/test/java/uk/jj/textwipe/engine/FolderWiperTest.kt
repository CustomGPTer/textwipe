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
    @Test fun moreFilesThanOneBatchAreAllErased() {
        repeat(7) { Files.write(chosen.resolve("f$it"), byteArrayOf(5)) }
        val wiper = FolderWiper(safety, 3); val paths = listOf(chosen.toString()); val plan = wiper.scan(paths)
        assertEquals(3, plan.files.size); assertEquals(4, plan.more); assertEquals(7, plan.total); assertEquals(7L, plan.bytes)
        val seen = mutableListOf<Int>()
        val result = wiper.wipeAll(paths, plan, { false }) { files, _ -> seen += files }
        assertEquals(7, result.deleted); assertEquals((1..7).toList(), seen); assertEquals(0L, Files.list(chosen).use { it.count() })
    }
    @Test fun filesThatCannotBeErasedDoNotHoldUpLaterBatches() {
        val keep = Files.write(outside.resolve("shared"), byteArrayOf(1))
        repeat(2) { Files.createLink(chosen.resolve("a-linked$it"), keep) }
        repeat(6) { Files.write(chosen.resolve("f$it"), byteArrayOf(5)) }
        val wiper = FolderWiper(safety, 2); val paths = listOf(chosen.toString()); val plan = wiper.scan(paths)
        Files.write(chosen.resolve(plan.files.first().relative), byteArrayOf(1, 2, 3))
        val result = wiper.wipeAll(paths, plan, { false })
        assertEquals(5, result.deleted); assertEquals("two links and one changed file", 3, result.skipped); assertFalse(result.stopped)
        assertArrayEquals(byteArrayOf(1), Files.readAllBytes(keep))
    }
    @Test fun aMissingFolderIsReportedAndTheOthersAreErased() {
        val file = Files.write(chosen.resolve("photo"), byteArrayOf(1))
        val gone = volume.resolve("Gone")
        val wiper = FolderWiper(safety); val paths = listOf(gone.toString(), chosen.toString()); val plan = wiper.scan(paths)
        assertEquals(1, plan.files.size); assertTrue(plan.problems.single().contains("Gone"))
        val result = wiper.wipeAll(paths, plan, { false })
        assertEquals(1, result.deleted); assertFalse(Files.exists(file)); assertTrue(result.notes.any { it.contains("Gone") })
        assertThrows(IllegalStateException::class.java) { wiper.scan(listOf(gone.toString())) }
    }
    @Test fun aFolderRemovedAfterTheScanDoesNotStopTheOthers() {
        val first = Files.createDirectory(volume.resolve("First")); Files.write(first.resolve("a"), byteArrayOf(1))
        val file = Files.write(chosen.resolve("b"), byteArrayOf(1))
        val wiper = FolderWiper(safety); val paths = listOf(first.toString(), chosen.toString()); val plan = wiper.scan(paths)
        Files.delete(first.resolve("a")); Files.delete(first)
        val result = wiper.wipeAll(paths, plan, { false })
        assertEquals(1, result.deleted); assertEquals(1, result.failed); assertFalse(Files.exists(file))
    }
    @Test fun filesThatComeAndGoWhileListingDoNotStopTheWipe() {
        repeat(1500) { Files.write(chosen.resolve("keep$it"), byteArrayOf(1)) }
        val stop = java.util.concurrent.atomic.AtomicBoolean(false)
        val busy = Thread { var i = 0; while (!stop.get()) { runCatching { Files.write(chosen.resolve("tmp${i % 300}.part"), byteArrayOf(1)) }; runCatching { Files.delete(chosen.resolve("tmp${(i + 150) % 300}.part")) }; i++ } }.apply { start() }
        val wiper = FolderWiper(safety); val paths = listOf(chosen.toString())
        try { repeat(8) { assertTrue(wiper.scan(paths).files.size >= 1500) } ; val result = wiper.wipeAll(paths, wiper.scan(paths), { false }); assertTrue(result.deleted >= 1500) }
        finally { stop.set(true); busy.join() }
        assertEquals(0, Files.list(chosen).use { all -> all.filter { it.fileName.toString().startsWith("keep") }.count() }.toInt())
    }
    @Test fun aMemoryCardThatRenumbersItsFilesIsStillErased() {
        val card = Files.createTempDirectory("textwipe-test-card-").toRealPath()
        try {
            val folder = Files.createDirectory(card.resolve("DCIM")); val file = Files.write(folder.resolve("p"), byteArrayOf(1))
            fun renumber(plan: WipePlan) = plan.copy(roots = plan.roots.map { it.copy(key = "(dev=1,ino=1)") }, files = plan.files.map { it.copy(key = "(dev=1,ino=2)") })
            val asCard = FolderWiper(FolderSafety(listOf(volume, card)))
            val asPhone = FolderWiper(FolderSafety(listOf(card)))
            assertEquals("the phone's own storage keeps strict identity checks", 0, asPhone.execute(renumber(asPhone.scan(listOf(folder.toString()))), { false }).deleted)
            assertTrue(Files.exists(file))
            assertEquals(1, asCard.execute(renumber(asCard.scan(listOf(folder.toString()))), { false }).deleted)
        } finally { Files.walk(card).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) } } }
    }
}
