package org.nanomuse.alpine

import org.nanomuse.alpine.core.AppError
import org.nanomuse.alpine.core.AppLog
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.util.zip.GZIPInputStream

/**
 * Streaming, hardened TAR / TAR.GZ extractor.
 *
 * Supports plain TAR, GZIP TAR, USTAR, GNU long names/links and PAX headers,
 * symlinks, hardlinks and Unix permissions.
 *
 * Security guarantees (verified by unit tests):
 *  - absolute or `..` entry paths are rejected;
 *  - no entry can be written outside the destination directory, even through
 *    pre-existing symlinks inside the archive;
 *  - hardlink sources must live inside the destination and must not be
 *    symlinks themselves;
 *  - symlink targets that are relative are resolved inside the rootfs and
 *    rejected when they escape it (absolute targets are kept as-is because the
 *    rootfs is later entered with proot, where `/` means the rootfs itself);
 *  - device nodes and FIFOs are skipped instead of being created;
 *  - extraction is bounded by an entry-count and total-size budget.
 */
object TarGz {

    private const val MAX_ENTRIES = 600_000
    private const val MAX_TOTAL_BYTES = 6L * 1024 * 1024 * 1024

    fun extract(
        input: InputStream,
        destDir: File,
        expectedBytes: Long = 0L,
        stripComponents: Int = 0,
        onProgress: (Int, String) -> Unit
    ) {
        destDir.mkdirs()
        val root = destDir.canonicalFile
        val budgetLimit = if (expectedBytes > 0) {
            (expectedBytes * 8).coerceAtMost(MAX_TOTAL_BYTES)
        } else {
            MAX_TOTAL_BYTES
        }

        val buffered = BufferedInputStream(input, 1 shl 16)
        buffered.mark(8)
        val magic = ByteArray(6)
        val magicRead = buffered.read(magic)
        buffered.reset()
        val isGzip = magicRead >= 2 && magic[0] == 0x1F.toByte() && magic[1] == 0x8B.toByte()
        val isXz = magicRead >= 6 &&
            magic[0] == 0xFD.toByte() && magic[1] == 0x37.toByte() &&
            magic[2] == 0x7A.toByte() && magic[3] == 0x58.toByte() &&
            magic[4] == 0x5A.toByte() && magic[5] == 0x00.toByte()

        val archive: InputStream = when {
            isGzip -> GZIPInputStream(buffered, 1 shl 16)
            isXz -> org.tukaani.xz.XZInputStream(buffered)
            else -> buffered
        }

        archive.use { tar ->
            val block = ByteArray(512)
            var longName: String? = null
            var longLink: String? = null
            var paxPath: String? = null
            var paxLink: String? = null
            var count = 0
            var totalWritten = 0L

            while (true) {
                if (!readFully(tar, block, 512)) break
                if (block.all { it.toInt() == 0 }) break

                val name = string(block, 0, 100)
                val prefix = string(block, 345, 155)
                val mode = octal(block, 100, 8, 511).toInt()
                val size = octalLong(block, 124, 12)
                val type = block[156].toInt().and(0xFF).toChar()
                val linkName = string(block, 157, 100)
                val pad = ((512 - (size % 512).toInt()) % 512).toLong()

                when (type) {
                    'L' -> {
                        longName = readBody(tar, size, pad).toString(Charsets.UTF_8).trimEnd('\u0000')
                        continue
                    }
                    'K' -> {
                        longLink = readBody(tar, size, pad).toString(Charsets.UTF_8).trimEnd('\u0000')
                        continue
                    }
                    'x', 'X' -> {
                        val records = parsePax(readBody(tar, size, pad).toString(Charsets.UTF_8))
                        records["path"]?.let { paxPath = it }
                        records["linkpath"]?.let { paxLink = it }
                        continue
                    }
                    'g' -> {
                        skipFully(tar, size + pad)
                        continue
                    }
                }

                val rawName = paxPath ?: longName ?: if (prefix.isEmpty()) name else "$prefix/$name"
                val link = paxLink ?: longLink ?: linkName
                longName = null
                longLink = null
                paxPath = null
                paxLink = null

                val out = safeTarget(rawName, root, stripComponents) ?: run {
                    skipFully(tar, size + pad)
                    null
                } ?: continue

                when (type) {
                    '5' -> {
                        out.mkdirs()
                        applyMode(out, mode)
                        skipFully(tar, size + pad)
                    }
                    '2' -> {
                        createSymlink(out, link, root)
                        skipFully(tar, size + pad)
                    }
                    '1' -> {
                        createHardlink(out, link, root, stripComponents)
                        skipFully(tar, size + pad)
                    }
                    '3', '4', '6' -> {
                        // Character device / block device / FIFO: never create
                        // these on Android. The entry body is skipped.
                        AppLog.w("TarGz", "skipping special entry type=$type name=$rawName")
                        skipFully(tar, size + pad)
                    }
                    else -> {
                        if (size < 0) throw AppError.Archive("آرشیو خراب است: اندازه فایل منفی.")
                        totalWritten += size
                        if (totalWritten > budgetLimit) {
                            throw AppError.Archive("محتوای آرشیو بیش از حد مجاز است.")
                        }
                        out.parentFile?.mkdirs()
                        deleteSafely(out)
                        out.outputStream().use { output -> copyExactly(tar, output, size) }
                        applyMode(out, mode)
                        skipFully(tar, pad)
                    }
                }

                count++
                if (count > MAX_ENTRIES) throw AppError.Archive("تعداد فایل‌های آرشیو بیش از حد مجاز است.")
                if (count % 250 == 0) onProgress(count, rawName)
            }

            onProgress(count, "done")
        }
    }

    // ------------------------------------------------------------- path safety

    private fun safeTarget(rawName: String, root: File, stripComponents: Int = 0): File? {
        val name = rawName.replace('\\', '/').trim()
        if (name.isEmpty()) return null

        val allParts = name.split('/').filter { it.isNotEmpty() && it != "." }
        if (allParts.isEmpty()) return null
        if (name.startsWith("/")) {
            throw AppError.Archive("آرشیو شامل مسیر مطلق ناامن است: $rawName")
        }
        if (allParts.any { it == ".." }) {
            throw AppError.Archive("آرشیو شامل مسیر ناامن (..) است: $rawName")
        }
        val parts = if (stripComponents > 0) allParts.drop(stripComponents) else allParts
        if (parts.isEmpty()) return null

        val out = File(root, parts.joinToString("/"))
        val parent = out.parentFile ?: throw AppError.Archive("مسیر نامعتبر در آرشیو: $rawName")
        parent.mkdirs()
        val realRoot = try {
            root.toPath().toRealPath()
        } catch (e: Exception) {
            throw AppError.Archive("مسیر مقصد قابل استفاده نیست.", e)
        }
        val realParent = try {
            parent.toPath().toRealPath()
        } catch (e: Exception) {
            throw AppError.Archive("مسیر نامعتبر در آرشیو: $rawName", e)
        }
        if (realParent != realRoot && !realParent.startsWith(realRoot)) {
            throw AppError.Archive("آرشیو تلاش می‌کند خارج از مقصد بنویسد: $rawName")
        }
        return File(realParent.toFile(), out.name)
    }

    private fun createSymlink(out: File, target: String, root: File) {
        if (target.isBlank()) return
        out.parentFile?.mkdirs()
        deleteSafely(out)
        // Relative links are validated lexically: the target does not have to
        // exist yet (e.g. /etc/mtab -> ../proc/mounts is created before the
        // kernel fills /proc), but it may never climb above the rootfs.
        // Absolute links are kept as-is because proot later resolves them
        // against the guest root, not against the Android filesystem.
        if (!target.startsWith("/")) {
            val parent = out.parentFile ?: return
            val rootPath = root.toPath().toAbsolutePath().normalize()
            val candidate = parent.toPath().resolve(target.replace('\\', '/')).normalize()
            if (candidate != rootPath && !candidate.startsWith(rootPath)) {
                throw AppError.Archive("پیوند نمادین ناامن در آرشیو: ${out.name} → $target")
            }
        }
        try {
            Files.createSymbolicLink(out.toPath(), File(target).toPath())
        } catch (e: Exception) {
            // A rootfs without a usable symlink is broken; failing loudly is
            // safer than silently installing an incomplete system.
            throw AppError.Archive("ساخت پیوند نمادین ناموفق بود: ${out.name}", e)
        }
    }

    private fun createHardlink(out: File, link: String, root: File, stripComponents: Int) {
        val source = safeTarget(link, root, stripComponents)
            ?: throw AppError.Archive("پیوند سخت نامعتبر: $link")
        if (!source.exists() || Files.isSymbolicLink(source.toPath())) {
            throw AppError.Archive("منبع پیوند سخت معتبر نیست: $link")
        }
        val realRoot = root.toPath().toRealPath()
        val canonicalSource = try {
            source.toPath().toRealPath()
        } catch (e: Exception) {
            throw AppError.Archive("منبع پیوند سخت معتبر نیست: $link", e)
        }
        if (!canonicalSource.startsWith(realRoot)) {
            throw AppError.Archive("پیوند سخت خارج از مقصد است: $link")
        }
        out.parentFile?.mkdirs()
        deleteSafely(out)
        try {
            Files.createLink(out.toPath(), canonicalSource)
        } catch (_: Exception) {
            Files.copy(canonicalSource, out.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun deleteSafely(file: File) {
        if (!file.exists() && !Files.isSymbolicLink(file.toPath())) return
        try {
            if (Files.isSymbolicLink(file.toPath())) {
                Files.deleteIfExists(file.toPath())
            } else {
                file.delete()
            }
        } catch (_: Exception) {
            // Overwriting a directory with a file is a broken archive.
        }
    }

    // ------------------------------------------------------------ permissions

    private fun applyMode(file: File, mode: Int) {
        val readable = mode and 0b100000000 != 0
        val writable = mode and 0b010000000 != 0
        val executable = mode and 0b001000000 != 0
        file.setReadable(readable || file.isDirectory, false)
        file.setWritable(writable || file.isDirectory, false)
        if (file.isDirectory) file.setExecutable(true, false)
        else file.setExecutable(executable, false)
    }

    // --------------------------------------------------------------- PAX data

    private fun parsePax(text: String): Map<String, String> {
        val result = HashMap<String, String>()
        var i = 0
        while (i < text.length) {
            val space = text.indexOf(' ', i)
            if (space < 0) break
            val length = text.substring(i, space).toIntOrNull() ?: break
            if (length <= 0 || i + length > text.length) break
            val record = text.substring(space + 1, i + length - 1)
            val eq = record.indexOf('=')
            if (eq > 0) result[record.substring(0, eq)] = record.substring(eq + 1)
            i += length
        }
        return result
    }

    // --------------------------------------------------------------- TAR data

    private fun string(b: ByteArray, offset: Int, length: Int): String {
        var end = offset
        while (end < offset + length && b[end].toInt() != 0) end++
        return String(b, offset, end - offset, Charsets.UTF_8).trim()
    }

    private fun octal(b: ByteArray, offset: Int, length: Int, default: Int): Long {
        if (length > 0 && (b[offset].toInt() and 0x80) != 0) {
            var value = 0L
            for (i in 1 until length) value = (value shl 8) or (b[offset + i].toLong() and 0xFF)
            return value
        }
        val text = String(b, offset, length, Charsets.US_ASCII).trim('\u0000', ' ')
        return if (text.isEmpty()) default.toLong() else text.toLongOrNull(8) ?: default.toLong()
    }

    private fun octalLong(b: ByteArray, offset: Int, length: Int): Long = octal(b, offset, length, 0)

    private fun readBody(stream: InputStream, size: Long, pad: Long): ByteArray {
        require(size in 0..Int.MAX_VALUE.toLong()) { "Invalid TAR header size: $size" }
        val buffer = ByteArray(size.toInt())
        if (!readFully(stream, buffer, buffer.size)) throw java.io.EOFException("Unexpected end of TAR header")
        skipFully(stream, pad)
        return buffer
    }

    private fun copyExactly(stream: InputStream, out: OutputStream, size: Long) {
        var left = size
        val buffer = ByteArray(1 shl 16)
        while (left > 0) {
            val want = if (left < buffer.size) left.toInt() else buffer.size
            val read = stream.read(buffer, 0, want)
            if (read < 0) throw java.io.EOFException("Unexpected end of TAR file data")
            out.write(buffer, 0, read)
            left -= read
        }
    }

    private fun skipFully(stream: InputStream, count: Long) {
        var left = count
        while (left > 0) {
            val skipped = stream.skip(left)
            if (skipped <= 0) {
                if (stream.read() < 0) return
                left -= 1
            } else {
                left -= skipped
            }
        }
    }

    private fun readFully(stream: InputStream, buffer: ByteArray, length: Int): Boolean {
        var offset = 0
        while (offset < length) {
            val read = stream.read(buffer, offset, length - offset)
            if (read < 0) return false
            offset += read
        }
        return true
    }
}
