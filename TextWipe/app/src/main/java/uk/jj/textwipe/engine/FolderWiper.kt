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
data class WipePlan(val roots: List<FolderRoot>, val files: List<WipeFile>, val bytes: Long, val skipped: Int, val problems: List<String>)
data class WipeResult(val deleted: Int, val bytes: Long, val skipped: Int, val failed: Int, val stopped: Boolean, val notes: List<String>)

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
    fun normalise(paths: List<String>): List<Path> {
        val roots = paths.map { validate(Paths.get(it)) }.distinct().sortedBy { it.nameCount }
        return roots.filterIndexed { index, path -> roots.take(index).none { path.startsWith(it) } }
    }
}

/** Relative directory handles keep every operation inside the selected directory tree. */
class FolderWiper(private val safety: FolderSafety, private val maxFiles: Int = 50_000) {
    private fun identity(attrs: BasicFileAttributes): String = requireNotNull(attrs.fileKey()) { "File identities unavailable" }.toString()
    private fun singleLink(path: Path): Boolean = (Files.getAttribute(path, "unix:nlink", LinkOption.NOFOLLOW_LINKS) as Number).toLong() == 1L
    fun scan(paths: List<String>): WipePlan {
        val roots = safety.normalise(paths)
        require(roots.isNotEmpty()) { "Choose at least one folder" }
        val entries = mutableListOf<WipeFile>()
        val selected = mutableListOf<FolderRoot>()
        val problems = mutableListOf<String>()
        var skipped = 0
        var bytes = 0L
        roots.forEachIndexed { index, root ->
            val attrs = Files.readAttributes(root, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
            selected += FolderRoot(root.toString(), identity(attrs))
            Files.newDirectoryStream(root).use { check(it is SecureDirectoryStream<*>) { "Safe directory operations are unavailable on this storage provider" } }
            Files.walkFileTree(root, object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                    check(!Thread.currentThread().isInterrupted) { "Scan interrupted" }
                    return FileVisitResult.CONTINUE
                }
                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    check(!Thread.currentThread().isInterrupted) { "Scan interrupted" }
                    if (!attrs.isRegularFile || attrs.isSymbolicLink) { skipped++; return FileVisitResult.CONTINUE }
                    if (!singleLink(file)) { skipped++; return FileVisitResult.CONTINUE }
                    check(entries.size < maxFiles) { "More than $maxFiles files; choose fewer folders for this command" }
                    entries += WipeFile(index, root.relativize(file).toString(), attrs.size(), attrs.lastModifiedTime().toMillis(), identity(attrs))
                    bytes = Math.addExact(bytes, attrs.size())
                    return FileVisitResult.CONTINUE
                }
                override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult {
                    if (problems.size < 20) problems += "Unreadable: ${root.relativize(file)}"
                    return FileVisitResult.CONTINUE
                }
            })
        }
        return WipePlan(selected, entries, bytes, skipped, problems)
    }

    private fun attrs(dir: SecureDirectoryStream<Path>, name: Path): BasicFileAttributes =
        requireNotNull(dir.getFileAttributeView(name, BasicFileAttributeView::class.java, LinkOption.NOFOLLOW_LINKS)).readAttributes()
    private fun matches(attrs: BasicFileAttributes, file: WipeFile): Boolean = attrs.isRegularFile && !attrs.isSymbolicLink &&
        identity(attrs) == file.key && attrs.size() == file.size && attrs.lastModifiedTime().toMillis() == file.modified

    fun execute(plan: WipePlan, stop: () -> Boolean, progress: (Int, Long) -> Unit = { _, _ -> }): WipeResult {
        require(plan.problems.isEmpty()) { "Fix scan errors before wiping" }
        var deleted = 0; var bytes = 0L; var failed = 0; var skipped = plan.skipped; var stopped = false
        val notes = mutableListOf<String>()
        fun note(text: String) { if (notes.size < 20) notes += text }
        for ((rootIndex, spec) in plan.roots.withIndex()) {
            if (stop()) { stopped = true; break }
            val root = safety.validate(Paths.get(spec.path))
            Files.newDirectoryStream(root).use { stream ->
                check(stream is SecureDirectoryStream<Path>) { "Safe directory operations unavailable" }
                val rootAttrs = requireNotNull(stream.getFileAttributeView(BasicFileAttributeView::class.java)).readAttributes()
                check(identity(rootAttrs) == spec.key) { "Selected folder identity changed; send a new command after review" }
                for (entry in plan.files.filter { it.root == rootIndex }) {
                    if (stop()) { stopped = true; break }
                    val relative = Paths.get(entry.relative)
                    require(!relative.isAbsolute && relative.nameCount > 0 && relative.none { it.toString() in setOf("..", ".") }) { "Invalid manifest path" }
                    val opened = mutableListOf<SecureDirectoryStream<Path>>()
                    try {
                        var parent: SecureDirectoryStream<Path> = stream
                        for (part in relative.toList().dropLast(1)) {
                            parent = parent.newDirectoryStream(part, LinkOption.NOFOLLOW_LINKS)
                            opened.add(parent)
                        }
                        val name = relative.fileName
                        val before = attrs(parent, name)
                        if (!matches(before, entry)) { skipped++; note("Changed; retained: ${entry.relative}"); continue }
                        if (!singleLink(root.resolve(relative))) { skipped++; note("Hard linked; retained: ${entry.relative}"); continue }
                        parent.newByteChannel(name, setOf(StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)).use { channel ->
                            check(channel is FileChannel) { "Durable file flushing unavailable" }
                            check(matches(attrs(parent, name), entry) && channel.size() == entry.size) { "File changed before overwrite" }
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
                        }
                        if (stop()) throw CancellationException("Stopped after overwrite; file retained")
                        val after = attrs(parent, name)
                        check(after.isRegularFile && identity(after) == entry.key && after.size() == entry.size) { "File replaced; deletion skipped" }
                        parent.deleteFile(name)
                        deleted++; bytes += entry.size; progress(deleted, bytes)
                    } catch (_: NoSuchFileException) {
                        skipped++; note("Already absent: ${entry.relative}")
                    } catch (_: CancellationException) {
                        stopped = true; note("Stopped; a partially overwritten file may remain"); break
                    } catch (_: Exception) {
                        failed++; note("Not fully erased: ${entry.relative}")
                    } finally { opened.asReversed().forEach { runCatching { it.close() } } }
                }
            }
            if (stopped) break
        }
        // Root and subdirectory containers are retained deliberately; no path outside the manifest is removed.
        return WipeResult(deleted, bytes, skipped, failed, stopped, notes)
    }
}
