package org.nanomuse.alpine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.nanomuse.alpine.core.AppError
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.GZIPOutputStream

/**
 * Security tests for the archive extractor. They build TAR archives in memory
 * and prove that hostile entries cannot escape the destination directory.
 */
class TarGzTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val progress: (Int, String) -> Unit = { _, _ -> }

    @Test
    fun `relative symlink whose target appears later is accepted`() {
        val dest = temp.newFolder("mtab")
        val archive = tar(
            entry("./etc", type = '5', mode = 493),
            entry("./etc/mtab", type = '2', link = "../proc/mounts"),
            entry("./proc", type = '5', mode = 493),
            entry("./proc/mounts", data = "rootfs / rootfs rw 0 0\n".toByteArray())
        )

        TarGz.extract(ByteArrayInputStream(archive), dest, 0L, onProgress = progress)

        val link = File(dest, "etc/mtab")
        assertTrue(Files.isSymbolicLink(link.toPath()))
        assertEquals("../proc/mounts", Files.readSymbolicLink(link.toPath()).toString().replace('\\', '/'))
    }

    @Test
    fun `stripComponents removes the archive wrapper directory`() {
        val dest = temp.newFolder("stripped")
        val archive = tar(
            entry("debian-bookworm-aarch64/", type = '5', mode = 493),
            entry("debian-bookworm-aarch64/etc/", type = '5', mode = 493),
            entry("debian-bookworm-aarch64/etc/debian_version", data = "12.0\n".toByteArray())
        )

        TarGz.extract(ByteArrayInputStream(archive), dest, 0L, stripComponents = 1, onProgress = progress)

        assertEquals("12.0\n", File(dest, "etc/debian_version").readText())
        assertFalse(File(dest, "debian-bookworm-aarch64").exists())
    }

    @Test
    fun `xz compressed tar is detected and extracted`() {
        val dest = temp.newFolder("xz")
        val plain = tar(entry("./file.txt", data = "xz".toByteArray()))
        val out = java.io.ByteArrayOutputStream()
        org.tukaani.xz.XZOutputStream(out, org.tukaani.xz.LZMA2Options()).use { it.write(plain) }

        TarGz.extract(ByteArrayInputStream(out.toByteArray()), dest, 0L, onProgress = progress)

        assertEquals("xz", File(dest, "file.txt").readText())
    }

    @Test
    fun `normal entries are extracted with their content`() {
        val dest = temp.newFolder("rootfs")
        val archive = tar(
            entry("./etc", type = '5', mode = 493),
            entry("./etc/motd", data = "welcome\n".toByteArray(), mode = 420),
            entry("./usr/bin/tool", data = byteArrayOf(1, 2, 3), mode = 493)
        )

        TarGz.extract(ByteArrayInputStream(archive), dest, archive.size.toLong(), onProgress = progress)

        assertEquals("welcome\n", File(dest, "etc/motd").readText())
        assertTrue(File(dest, "etc").isDirectory)
        assertTrue(File(dest, "usr/bin/tool").isFile)
        assertEquals(3, File(dest, "usr/bin/tool").length())
    }

    @Test
    fun `gzip tar is detected and extracted`() {
        val dest = temp.newFolder("gz")
        val plain = tar(entry("./file.txt", data = "ok".toByteArray()))

        TarGz.extract(ByteArrayInputStream(gzip(plain)), dest, 0L, onProgress = progress)

        assertEquals("ok", File(dest, "file.txt").readText())
    }

    @Test
    fun `parent directory traversal is rejected`() {
        val dest = temp.newFolder("safe")
        val outside = File(dest.parentFile, "escaped.txt")
        val archive = tar(entry("../escaped.txt", data = "bad".toByteArray()))

        assertThrows(AppError.Archive::class.java) {
            TarGz.extract(ByteArrayInputStream(archive), dest, 0L, onProgress = progress)
        }
        assertFalse(outside.exists())
    }

    @Test
    fun `absolute entry path is rejected`() {
        val dest = temp.newFolder("absolute")
        val archive = tar(entry("/etc/passwd", data = "bad".toByteArray()))

        assertThrows(AppError.Archive::class.java) {
            TarGz.extract(ByteArrayInputStream(archive), dest, 0L, onProgress = progress)
        }
    }

    @Test
    fun `symlink escaping the destination is rejected before creation`() {
        val dest = temp.newFolder("symlink")
        val archive = tar(entry("./breakout", type = '2', link = "../../outside"))

        assertThrows(AppError.Archive::class.java) {
            TarGz.extract(ByteArrayInputStream(archive), dest, 0L, onProgress = progress)
        }
        assertFalse(Files.isSymbolicLink(File(dest, "breakout").toPath()))
    }

    @Test
    fun `writing through a pre-existing symlink outside the destination is rejected`() {
        val dest = temp.newFolder("prelink")
        val outsideDir = temp.newFolder("outside")
        try {
            Files.createSymbolicLink(File(dest, "pivot").toPath(), outsideDir.toPath())
        } catch (_: Exception) {
            // Symlink creation is not always permitted on the host; the test
            // is still meaningful on CI/Linux where it is.
            return
        }
        val archive = tar(entry("./pivot/evil.txt", data = "bad".toByteArray()))

        assertThrows(AppError.Archive::class.java) {
            TarGz.extract(ByteArrayInputStream(archive), dest, 0L, onProgress = progress)
        }
        assertFalse(File(outsideDir, "evil.txt").exists())
    }

    @Test
    fun `hardlink pointing outside the destination is rejected`() {
        val dest = temp.newFolder("hardlink")
        val archive = tar(entry("./link", type = '1', link = "../../etc/passwd"))

        assertThrows(AppError.Archive::class.java) {
            TarGz.extract(ByteArrayInputStream(archive), dest, 0L, onProgress = progress)
        }
        assertFalse(File(dest, "link").exists())
    }

    @Test
    fun `device and fifo entries are skipped`() {
        val dest = temp.newFolder("devices")
        val archive = tar(
            entry("./devnull", type = '3'),
            entry("./fifo", type = '6'),
            entry("./kept.txt", data = "x".toByteArray())
        )

        TarGz.extract(ByteArrayInputStream(archive), dest, 0L, onProgress = progress)

        assertTrue(File(dest, "kept.txt").isFile)
        assertFalse(File(dest, "devnull").exists())
        assertFalse(File(dest, "fifo").exists())
    }

    @Test
    fun `pax path record overrides the truncated header name`() {
        val dest = temp.newFolder("pax")
        val longName = "very/" + "deep/".repeat(30) + "file.txt"
        val record = "path=$longName"
        var length = record.length + 2
        while (length != ("$length".length + 1 + record.length + 1)) {
            length = "$length".length + 1 + record.length + 1
        }
        val pax = "$length $record\n".toByteArray()
        val archive = tar(
            entry("./PaxHeader", type = 'x', data = pax),
            entry("./ignored", data = "pax".toByteArray())
        )

        TarGz.extract(ByteArrayInputStream(archive), dest, 0L, onProgress = progress)

        assertTrue(File(dest, longName).isFile)
    }

    @Test
    fun `declared size budget stops decompression bombs`() {
        val dest = temp.newFolder("budget")
        val block = ByteArray(1024 * 1024) { 'a'.code.toByte() }
        val archive = tar(
            entry("./big-1", data = block),
            entry("./big-2", data = block)
        )

        // expectedBytes=1024 means the budget is 8192 bytes.
        assertThrows(AppError.Archive::class.java) {
            TarGz.extract(ByteArrayInputStream(archive), dest, 1024L, onProgress = progress)
        }
    }

    @Test
    fun `real archive from disk extracts when requested`() {
        val path = System.getenv("LM_REAL_ROOTFS") ?: return
        val source = File(path)
        if (!source.isFile) return
        val dest = temp.newFolder("real")
        source.inputStream().use {
            TarGz.extract(it, dest, source.length(), onProgress = progress)
        }
        assertTrue(File(dest, "bin/sh").exists() || Files.isSymbolicLink(File(dest, "bin/sh").toPath()))
        assertTrue(File(dest, "usr/bin/env").exists() || Files.isSymbolicLink(File(dest, "usr/bin/env").toPath()))
    }

    // ------------------------------------------------------------ tar builders

    private fun entry(
        name: String,
        type: Char = '0',
        data: ByteArray = ByteArray(0),
        link: String = "",
        mode: Int = 420
    ): ByteArray {
        val header = ByteArray(512)
        put(header, 0, 100, name)
        putOctal(header, 100, 8, mode.toLong())
        putOctal(header, 108, 8, 0)
        putOctal(header, 116, 8, 0)
        putOctal(header, 124, 12, data.size.toLong())
        putOctal(header, 136, 12, 0)
        header[156] = type.code.toByte()
        put(header, 157, 100, link)
        put(header, 257, 6, "ustar\u0000")
        put(header, 263, 2, "00")

        for (index in 148..155) header[index] = ' '.code.toByte()
        var checksum = 0
        for (byte in header) checksum += byte.toInt() and 0xFF
        val octal = String.format("%06o", checksum)
        put(header, 148, octal.length, octal)
        header[154] = 0
        header[155] = ' '.code.toByte()

        val out = java.io.ByteArrayOutputStream()
        out.write(header)
        if (data.isNotEmpty()) {
            out.write(data)
            val remainder = data.size % 512
            if (remainder != 0) out.write(ByteArray(512 - remainder))
        }
        return out.toByteArray()
    }

    private fun tar(vararg entries: ByteArray): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        entries.forEach { out.write(it) }
        out.write(ByteArray(1024))
        return out.toByteArray()
    }

    private fun gzip(data: ByteArray): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(data) }
        return out.toByteArray()
    }

    private fun put(buffer: ByteArray, offset: Int, length: Int, value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        val count = minOf(bytes.size, length)
        System.arraycopy(bytes, 0, buffer, offset, count)
    }

    private fun putOctal(buffer: ByteArray, offset: Int, length: Int, value: Long) {
        val text = String.format("%0${length - 1}o", value)
        put(buffer, offset, length - 1, text)
        buffer[offset + length - 1] = 0
    }
}
