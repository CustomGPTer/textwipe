// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.engine

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.*
import java.nio.file.attribute.BasicFileAttributeView
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.CancellationException

data class FolderRoot(val path: String, val key: String)
data class WipeFile(val root: Int, val relative: String, val size: Long, val modified: Long, val key: String)
/** [files] is the batch to erase now. [more] counts the files left for later batches. */
data class WipePlan(val roots: List<FolderRoot>, val files: List<WipeFile>, val bytes: Long, val skipped: Int, val problems: List<String>, val more: Int = 0) {
    val total: Int get() = files.size + more
}
data class WipeResult(val deleted: Int, val bytes: Long, val skipped: Int, val failed: Int, val stopped: Boolean, val notes: List<String>, val retained: List<String> = emptyList())

class FolderSafety(private val volumes: List<Path>) {
    fun validate(path: Path): Path {
        val absolute = path.toAbsolutePath().normalize()
        val real = absolute.toRealPath()
        require(real == absolute) { "Symbolic-link folder paths are not allowed" }
        val volume = volumes.map { it.toRealPath() }.firstOrNull { real.startsWith(it) } ?: error("Choose a folder in shared storage")
        require(real != volume) { "Storage roots cannot be selected" }
        val parts = volume.relativize(real).map { it.toString() }
        if (parts.first().equals("Android", true)) {
            require(parts.size >= 4 && parts[1].equals("media", true)) { "Protected Android folders cannot be selected" }
        }
        require(Files.isDirectory(real, LinkOption.NOFOLLOW_LINKS)) { "The selected folder is unavailable" }
        return real
    }
    fun normalise(paths: List<String>): List<Path> = outermost(paths.map { validate(Paths.get(it)) })

    /** SD cards usually make up their file numbers as they are read, so those numbers cannot identify a file. */
    fun stableFileNumbers(path: Path): Boolean = volumes.drop(1).none { runCatching { path.startsWith(it.toRealPath()) }.getOrDefault(false) }

    companion object {
        /** Removes folders that sit inside another folder in the list. Reads nothing from storage. */
        fun outermost(paths: List<Path>): List<Path> {
            val roots = paths.distinct().sortedBy { it.nameCount }
            return roots.filterIndexed { index, path -> roots.take(index).none { path.startsWith(it) } }
        }
    }
}

/** Relative directory handles keep every operation inside the selected directory tree. */
class FolderWiper(private val safety: FolderSafety, private val maxFiles: Int = 50_000) {
    private fun identity(attrs: BasicFileAttributes): String = requireNotNull(attrs.fileKey()) { "File identities unavailable" }.toString()
    private fun singleLink(path: Path): Boolean = (Files.getAttribute(path, "unix:nlink", LinkOption.NOFOLLOW_LINKS) as Number).toLong() == 1L

    /**
     * Lists the files to erase. A folder or file that is missing or unreadable is reported and
     * passed over; it never stops the other files from being erased. [exclude] holds the full
     * paths of files that an earlier batch already tried and kept.
     */
    fun scan(paths: List<String>, exclude: Set<String> = emptySet()): WipePlan {
        require(paths.isNotEmpty()) { "Choose at least one folder" }
        val problems = mutableListOf<String>()
        fun problem(text: String) { if (problems.size < 20) problems += text }
        val found = paths.mapNotNull { path ->
            try { safety.validate(Paths.get(path)) } catch (_: Exception) { problem("Folder not available: $path"); null }
        }
        val roots = FolderSafety.outermost(found)
        check(roots.isNotEmpty()) { "None of the chosen folders is available" }
        val entries = mutableListOf<WipeFile>()
        val selected = mutableListOf<FolderRoot>()
        var skipped = 0
        var bytes = 0L
        var more = 0
        roots.forEach { root ->
            val index = selected.size
            try {
                val key = identity(Files.readAttributes(root, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS))
                Files.newDirectoryStream(root).use { check(it is SecureDirectoryStream<*>) { "Safe directory operations are unavailable on this storage provider" } }
                selected += FolderRoot(root.toString(), key)
                Files.walkFileTree(root, object : SimpleFileVisitor<Path>() {
                    override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                        check(!Thread.currentThread().isInterrupted) { "Scan interrupted" }
                        return FileVisitResult.CONTINUE
                    }
                    override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                        check(!Thread.currentThread().isInterrupted) { "Scan interrupted" }
                        if (file.toString() in exclude) return FileVisitResult.CONTINUE
                        if (!attrs.isRegularFile || attrs.isSymbolicLink) { skipped++; return FileVisitResult.CONTINUE }
                        val single = try { singleLink(file) } catch (_: NoSuchFileException) { return FileVisitResult.CONTINUE } catch (_: IOException) { skipped++; problem("Unreadable: ${root.relativize(file)}"); return FileVisitResult.CONTINUE }
                        if (!single) { skipped++; return FileVisitResult.CONTINUE }
                        bytes = Math.addExact(bytes, attrs.size())
                        if (entries.size < maxFiles) entries += WipeFile(index, root.relativize(file).toString(), attrs.size(), attrs.lastModifiedTime().toMillis(), identity(attrs))
                        else more++
                        return FileVisitResult.CONTINUE
                    }
                    override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult {
                        // A file that has already gone needs no erasing.
                        if (exc !is NoSuchFileException) { skipped++; problem("Unreadable: ${root.relativize(file)}") }
                        return FileVisitResult.CONTINUE
                    }
                    override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult {
                        if (exc != null) problem("Not fully read: ${root.relativize(dir)}")
                        return FileVisitResult.CONTINUE
                    }
                })
            } catch (_: IOException) { problem("Folder not available: $root") }
        }
        return WipePlan(selected, entries, bytes, skipped, problems, more)
    }

    private fun attrs(dir: SecureDirectoryStream<Path>, name: Path): BasicFileAttributes =
        requireNotNull(dir.getFileAttributeView(name, BasicFileAttributeView::class.java, LinkOption.NOFOLLOW_LINKS)).readAttributes()
    private fun matches(attrs: BasicFileAttributes, file: WipeFile, numbered: Boolean): Boolean = attrs.isRegularFile && !attrs.isSymbolicLink &&
        (!numbered || identity(attrs) == file.key) && attrs.size() == file.size && attrs.lastModifiedTime().toMillis() == file.modified

    /** Erases [first], then scans again for the next batch until nothing is left or nothing more can be erased. */
    fun wipeAll(paths: List<String>, first: WipePlan, stop: () -> Boolean, progress: (Int, Long) -> Unit = { _, _ -> }): WipeResult {
        var plan = first
        var deleted = 0; var bytes = 0L; var skipped = 0; var failed = 0; var stopped = false
        val notes = mutableListOf<String>()
        val kept = HashSet<String>()
        // Every file in a batch ends up erased, gone or kept, so each pass moves on. The limit is
        // only a guard against another app creating files without end.
        for (pass in 1..1000) {
            val before = deleted; val beforeBytes = bytes
            val result = execute(plan, stop) { files, size -> progress(before + files, beforeBytes + size) }
            deleted += result.deleted; bytes += result.bytes; failed += result.failed
            skipped += result.skipped - plan.skipped
            notes += result.notes
            kept += result.retained
            stopped = result.stopped
            if (stopped || plan.more == 0) break
            val next = try { scan(paths, kept) } catch (_: IllegalStateException) { stopped = stop(); break }
            plan = next
            if (plan.files.isEmpty()) break
        }
        return WipeResult(deleted, bytes, skipped + plan.skipped, failed, stopped, (plan.problems + notes).distinct().take(20), kept.toList())
    }

    fun execute(plan: WipePlan, stop: () -> Boolean, progress: (Int, Long) -> Unit = { _, _ -> }): WipeResult {
        plan.files.forEach { entry ->
            val relative = Paths.get(entry.relative)
            require(!relative.isAbsolute && relative.nameCount > 0 && relative.none { it.toString() in setOf("..", ".") }) { "Invalid manifest path" }
        }
        var deleted = 0; var bytes = 0L; var failed = 0; var skipped = plan.skipped; var stopped = false
        val notes = mutableListOf<String>()
        val retained = mutableListOf<String>()
        fun note(text: String) { if (notes.size < 20) notes += text }
        val byRoot = plan.files.groupBy { it.root }
        for ((rootIndex, spec) in plan.roots.withIndex()) {
            if (stop()) { stopped = true; break }
            val batch = byRoot[rootIndex].orEmpty()
            var handled = 0
            fun keep(entry: WipeFile) { retained += Paths.get(spec.path).resolve(entry.relative).toString() }
            // One folder that has gone or changed must not stop the others.
            try {
                val root = safety.validate(Paths.get(spec.path))
                val numbered = safety.stableFileNumbers(root)
                Files.newDirectoryStream(root).use { stream ->
                    check(stream is SecureDirectoryStream<Path>) { "Safe directory operations unavailable" }
                    val rootAttrs = requireNotNull(stream.getFileAttributeView(BasicFileAttributeView::class.java)).readAttributes()
                    check(!numbered || identity(rootAttrs) == spec.key) { "Selected folder identity changed" }
                    for (entry in batch) {
                        if (stop()) { stopped = true; break }
                        val relative = Paths.get(entry.relative)
                        val opened = mutableListOf<SecureDirectoryStream<Path>>()
                        handled++
                        try {
                            var parent: SecureDirectoryStream<Path> = stream
                            for (part in relative.toList().dropLast(1)) {
                                parent = parent.newDirectoryStream(part, LinkOption.NOFOLLOW_LINKS)
                                opened.add(parent)
                            }
                            val name = relative.fileName
                            val before = attrs(parent, name)
                            if (!matches(before, entry, numbered)) { skipped++; keep(entry); note("Changed; retained: ${entry.relative}"); continue }
                            if (!singleLink(root.resolve(relative))) { skipped++; keep(entry); note("Hard linked; retained: ${entry.relative}"); continue }
                            parent.newByteChannel(name, setOf(StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)).use { channel ->
                                check(channel is FileChannel) { "Durable file flushing unavailable" }
                                val opening = attrs(parent, name)
                                check(matches(opening, entry, numbered) && channel.size() == entry.size) { "File changed before overwrite" }
                                val zero = ByteBuffer.allocate(64 * 1024)
                                channel.position(0)
                                var remaining = entry.size
                                while (remaining > 0) {
                                    if (stop()) throw CancellationException("Stopped during overwrite; file retained")
                                    zero.clear(); zero.limit(minOf(remaining, zero.capacity().toLong()).toInt())
                                    while (zero.hasRemaining()) { check(channel.write(zero) > 0) { "Storage write stalled" } }
                                    remaining -= zero.limit()
                                }
                                channel.force(true)
                                check(channel.size() == entry.size) { "File size changed during overwrite" }
                                // Compared while the file is still open, so its number cannot be reused.
                                val after = attrs(parent, name)
                                check(after.isRegularFile && identity(after) == identity(opening) && after.size() == entry.size) { "File replaced; deletion skipped" }
                            }
                            if (stop()) throw CancellationException("Stopped after overwrite; file retained")
                            parent.deleteFile(name)
                            deleted++; bytes += entry.size; progress(deleted, bytes)
                        } catch (_: NoSuchFileException) {
                            skipped++; note("Already absent: ${entry.relative}")
                        } catch (_: CancellationException) {
                            stopped = true; note("Stopped; a partially overwritten file may remain"); break
                        } catch (_: Exception) {
                            failed++; keep(entry); note("Not fully erased: ${entry.relative}")
                        } finally { opened.asReversed().forEach { runCatching { it.close() } } }
                    }
                }
            } catch (_: Exception) {
                val left = batch.drop(handled)
                failed += left.size; left.forEach(::keep)
                note("Folder not available: ${spec.path}")
            }
            if (stopped) break
        }
        // Root and subdirectory containers are retained deliberately; no path outside the manifest is removed.
        return WipeResult(deleted, bytes, skipped, failed, stopped, notes, retained)
    }
}
