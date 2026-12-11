
package org.nanomuse.alpine

import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.zip.GZIPInputStream

/**
 * Streaming TAR / TAR.GZ extractor.
 *
 * Supports:
 * - Plain TAR archives
 * - GZIP-compressed TAR archives
 * - USTAR headers
 * - GNU long names and long links
 * - PAX headers
 * - Symbolic links
 * - Hard links
 * - Unix executable permissions
 *
 * Automatically detects whether the incoming stream is GZIP-compressed.
 */
object TarGz {

    fun extract(
        input: InputStream,
        destDir: File,
        onProgress: (Int, String) -> Unit
    ) {
        destDir.mkdirs()

        val buffered = BufferedInputStream(input, 1 shl 16)

        // Detect GZIP using its magic bytes: 1F 8B.
        buffered.mark(2)

        val first = buffered.read()
        val second = buffered.read()

        buffered.reset()

        val isGzip = first == 0x1F && second == 0x8B

        val archiveStream: InputStream =
            if (isGzip) {
                GZIPInputStream(buffered, 1 shl 16)
            } else {
                buffered
            }

        archiveStream.use { tar ->

            val block = ByteArray(512)

            var longName: String? = null
            var longLink: String? = null
            var paxPath: String? = null
            var paxLink: String? = null

            var count = 0

            while (true) {

                if (!readFully(tar, block, 512)) {
                    break
                }

                var allZero = true

                for (b in block) {
                    if (b.toInt() != 0) {
                        allZero = false
                        break
                    }
                }

                if (allZero) {
                    break
                }

                val name = str(block, 0, 100)
                val prefix = str(block, 345, 155)

                val mode = octal(
                    block,
                    100,
                    8,
                    0b111111111
                ).toInt()

                val size = octalLong(
                    block,
                    124,
                    12
                )

                val type = block[156]
                    .toInt()
                    .and(0xFF)
                    .toChar()

                val linkName = str(block, 157, 100)

                val pad = (
                    (512 - (size % 512).toInt()) % 512
                )

                // GNU long names, long links and PAX headers.
                when (type) {

                    'L' -> {
                        longName = readBody(
                            tar,
                            size,
                            pad
                        ).toString(Charsets.UTF_8)
                            .trimEnd('\u0000')

                        continue
                    }

                    'K' -> {
                        longLink = readBody(
                            tar,
                            size,
                            pad
                        ).toString(Charsets.UTF_8)
                            .trimEnd('\u0000')

                        continue
                    }

                    'x', 'X' -> {
                        val records = parsePax(
                            readBody(
                                tar,
                                size,
                                pad
                            ).toString(Charsets.UTF_8)
                        )

                        records["path"]?.let {
                            paxPath = it
                        }

                        records["linkpath"]?.let {
                            paxLink = it
                        }

                        continue
                    }

                    'g' -> {
                        skipFully(tar, size + pad)
                        continue
                    }
                }

                var rel =
                    paxPath
                        ?: longName
                        ?: if (prefix.isEmpty()) {
                            name
                        } else {
                            "$prefix/$name"
                        }

                val link =
                    paxLink ?: longLink ?: linkName

                longName = null
                longLink = null
                paxPath = null
                paxLink = null

                rel = rel.trimStart('.', '/')

                if (rel.isEmpty()) {
                    skipFully(tar, size + pad)
                    continue
                }

                val out = File(destDir, rel)

                try {

                    when (type) {

                        // Directory.
                        '5' -> {
                            out.mkdirs()
                            applyMode(out, mode)
                        }

                        // Symbolic link.
                        '2' -> {
                            out.parentFile?.mkdirs()
                            out.delete()

                            try {
                                Files.createSymbolicLink(
                                    out.toPath(),
                                    File(link).toPath()
                                )
                            } catch (_: Exception) {
                                // Some Android ROMs may refuse symlinks.
                            }
                        }

                        // Hard link.
                        '1' -> {
                            out.parentFile?.mkdirs()

                            val src = File(
                                destDir,
                                link.trimStart('.', '/')
                            )

                            out.delete()

                            try {
                                Files.createLink(
                                    out.toPath(),
                                    src.toPath()
                                )

                            } catch (_: Exception) {

                                try {
                                    Files.copy(
                                        src.toPath(),
                                        out.toPath(),
                                        StandardCopyOption.REPLACE_EXISTING
                                    )

                                    applyMode(out, mode)

                                } catch (_: Exception) {
                                    // Ignore broken hard links.
                                }
                            }
                        }

                        // Regular files and other file entries.
                        else -> {
                            out.parentFile?.mkdirs()
                            out.delete()

                            out.outputStream().use { os ->
                                copyExactly(
                                    tar,
                                    os,
                                    size
                                )
                            }

                            applyMode(out, mode)

                            skipFully(
                                tar,
                                pad.toLong()
                            )
                        }
                    }

                } catch (_: Exception) {

                    // Keep extraction running when an unusual entry fails.
                    skipFully(
                        tar,
                        if (type == '0' || type == '7') {
                            0
                        } else {
                            size + pad
                        }
                    )
                }

                count++

                if (count % 250 == 0) {
                    onProgress(count, rel)
                }
            }

            onProgress(count, "done")
        }
    }

    // ------------------------------------------------------------ permissions

    private fun applyMode(
        f: File,
        mode: Int
    ) {
        val r = mode and 0b100000000 != 0
        val w = mode and 0b010000000 != 0
        val x = mode and 0b001000000 != 0

        f.setReadable(r, false)
        f.setWritable(w, false)
        f.setExecutable(x && !f.isDirectory, false)

        if (f.isDirectory) {
            f.setExecutable(true, false)
        }
    }

    // --------------------------------------------------------------- PAX data

    private fun parsePax(
        text: String
    ): Map<String, String> {

        val res = HashMap<String, String>()
        var i = 0

        while (i < text.length) {

            val sp = text.indexOf(' ', i)

            if (sp < 0) {
                break
            }

            val len = text.substring(i, sp)
                .toIntOrNull() ?: break

            if (len <= 0 || i + len > text.length) {
                break
            }

            val rec = text.substring(
                sp + 1,
                i + len - 1
            )

            val eq = rec.indexOf('=')

            if (eq > 0) {
                res[rec.substring(0, eq)] =
                    rec.substring(eq + 1)
            }

            i += len
        }

        return res
    }

    // --------------------------------------------------------------- TAR data

    private fun str(
        b: ByteArray,
        off: Int,
        len: Int
    ): String {

        var end = off

        while (
            end < off + len &&
            b[end].toInt() != 0
        ) {
            end++
        }

        return String(
            b,
            off,
            end - off,
            Charsets.UTF_8
        ).trim()
    }

    private fun octal(
        b: ByteArray,
        off: Int,
        len: Int,
        def: Int
    ): Long {

        if (
            len > 0 &&
            (b[off].toInt() and 0x80) != 0
        ) {
            var v = 0L

            for (i in 1 until len) {
                v = (v shl 8) or
                    (b[off + i].toLong() and 0xFF)
            }

            return v
        }

        val s = String(
            b,
            off,
            len,
            Charsets.US_ASCII
        ).trim('\u0000', ' ')

        return if (s.isEmpty()) {
            def.toLong()
        } else {
            s.toLongOrNull(8) ?: def.toLong()
        }
    }

    private fun octalLong(
        b: ByteArray,
        off: Int,
        len: Int
    ): Long {
        return octal(b, off, len, 0)
    }

    // -------------------------------------------------------------- TAR bodies

    private fun readBody(
        s: InputStream,
        size: Long,
        pad: Int
    ): ByteArray {

        require(size >= 0 && size <= Int.MAX_VALUE) {
            "Invalid TAR header size: $size"
        }

        val buf = ByteArray(size.toInt())

        if (!readFully(s, buf, buf.size)) {
            throw java.io.EOFException("Unexpected end of TAR header")
        }

        skipFully(s, pad.toLong())

        return buf
    }

    private fun copyExactly(
        s: InputStream,
        out: OutputStream,
        size: Long
    ) {

        var left = size

        val buf = ByteArray(1 shl 16)

        while (left > 0) {

            val want = if (left < buf.size) {
                left.toInt()
            } else {
                buf.size
            }

            val n = s.read(
                buf,
                0,
                want
            )

            if (n < 0) {
                throw java.io.EOFException(
                    "Unexpected end of TAR file data"
                )
            }

            out.write(buf, 0, n)

            left -= n
        }
    }

    private fun skipFully(
        s: InputStream,
        n: Long
    ) {

        var left = n

        while (left > 0) {

            val skipped = s.skip(left)

            if (skipped <= 0) {

                if (s.read() < 0) {
                    return
                }

                left -= 1

            } else {
                left -= skipped
            }
        }
    }

    private fun readFully(
        s: InputStream,
        b: ByteArray,
        len: Int
    ): Boolean {

        var off = 0

        while (off < len) {

            val n = s.read(
                b,
                off,
                len - off
            )

            if (n < 0) {
                return false
            }

            off += n
        }

        return true
    }
}
