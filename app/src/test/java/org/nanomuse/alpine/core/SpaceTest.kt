package org.nanomuse.alpine.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class SpaceTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `dirSize sums nested regular files`() {
        val root = temp.newFolder("rootfs")
        File(root, "bin").mkdirs()
        File(root, "usr/lib").mkdirs()
        File(root, "bin/sh").writeBytes(ByteArray(100))
        File(root, "usr/lib/libc.so").writeBytes(ByteArray(250))
        File(root, "readme").writeBytes(ByteArray(7))

        assertEquals(357L, Space.dirSize(root))
    }

    @Test
    fun `dirSize ignores symlinks instead of following them`() {
        val root = temp.newFolder("rootfs")
        val real = File(root, "real").apply { mkdirs() }
        File(real, "data").writeBytes(ByteArray(64))
        val link = File(root, "link")
        try {
            Files.createSymbolicLink(link.toPath(), real.toPath())
        } catch (e: Exception) {
            org.junit.Assume.assumeTrue("symlinks unavailable: ${e.message}", false)
        }

        // The link itself must not be counted twice and must not be walked.
        assertEquals(64L, Space.dirSize(root))
    }

    @Test
    fun `dirSize never throws when the directory disappears`() {
        val root = temp.newFolder("vanishing")
        assertEquals(0L, Space.dirSize(File(root, "missing")))
        assertTrue(Space.dirSize(root) >= 0L)
    }

    @Test
    fun `human stays Persian and never invents units`() {
        assertTrue(Space.human(-1).contains("نامشخص"))
        assertTrue(Space.human(512).contains("بایت"))
        assertTrue(Space.human(2048).contains("کیلوبایت"))
    }
}
