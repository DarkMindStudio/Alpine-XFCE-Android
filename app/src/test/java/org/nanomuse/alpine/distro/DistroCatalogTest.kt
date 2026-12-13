package org.nanomuse.alpine.distro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.nanomuse.alpine.core.AppError
import java.io.File

class DistroCatalogTest {

    private val validUrl =
        "https://github.com/DarkMindStudio/Alpine-XFCE-Android/releases/download/v1.0.0/alpine-xfce-arm64-rootfs.tar.gz"

    private fun distroJson(
        id: String = "alpine-xfce",
        enabled: Boolean = true,
        url: String = validUrl,
        sha: String = "a".repeat(64),
        arch: String = "arm64-v8a",
        name: String = "Alpine XFCE"
    ) = """
        {
          "id": "$id",
          "name": "$name",
          "description": "توضیح کافی و معتبر برای این توزیع آزمایشی.",
          "version": "1.0.0",
          "architectures": ["$arch"],
          "rootfs": {
            "url": "$url",
            "sha256": "$sha",
            "downloadBytes": 1000,
            "installedBytes": null,
            "format": "tar.gz",
            "supportsRange": true
          },
          "desktop": { "kind": "xfce", "vnc": true, "resolution": "device" },
          "launch": {
            "workDir": "/root",
            "startCommand": "/usr/local/bin/start-desktop",
            "env": { "HOME": "/root" },
            "binds": ["/dev"],
            "geometry": "device",
            "dpi": "device"
          },
          "minResources": { "storageBytes": 2000, "memoryBytes": 1024 },
          "enabled": $enabled
        }
    """.trimIndent()

    private fun catalogJson(vararg distros: String, schema: Int = 1) =
        """{"schemaVersion": $schema, "distros": [${distros.joinToString(",")}]}"""

    @Test
    fun `real shipped catalog is valid and both distros are verified`() {
        val candidates = listOf(
            File("src/main/assets/catalog/distros.json"),
            File("app/src/main/assets/catalog/distros.json")
        )
        val file = candidates.firstOrNull { it.exists() }
        assertNotNull("asset catalog must exist", file)

        val catalog = DistroCatalog.parse(file!!.readText())
        val enabled = catalog.enabledDistros()
        assertEquals(2, enabled.size)
        val alpine = enabled.first()
        assertEquals("alpine-xfce", alpine.id)
        assertEquals(312_772_759L, alpine.rootfs.downloadBytes)
        assertEquals(
            "ff49148fe65ec9545c81b0fd38f6fa1baf84691535bc0e368465f3007bdc5507",
            alpine.rootfs.sha256
        )
        assertTrue(alpine.rootfs.url.startsWith("https://"))
        assertEquals(listOf("arm64-v8a"), alpine.architectures)

        val debian = catalog.find("debian-12")
        assertNotNull(debian)
        assertEquals(42_912_980L, debian!!.rootfs.downloadBytes)
        assertEquals(
            "3a841a794ae5999b33e33b329582ed0379d4f54ca62c6ce5a8eb9cff5ef8900b",
            debian.rootfs.sha256
        )
        assertEquals("tar.xz", debian.rootfs.format)
        assertEquals(1, debian.rootfs.stripComponents)
        assertEquals("icewm", debian.desktop.kind)
    }

    @Test
    fun `duplicate ids are rejected`() {
        val error = assertThrows(AppError.Catalog::class.java) {
            DistroCatalog.parse(catalogJson(distroJson(), distroJson()))
        }
        assertTrue(error.message!!.contains("تکراری"))
    }

    @Test
    fun `enabling an unverified distro is rejected`() {
        val error = assertThrows(AppError.Catalog::class.java) {
            DistroCatalog.parse(catalogJson(distroJson(id = "ubuntu-xfce")))
        }
        assertTrue(error.message!!.contains("تأییدنشده"))
    }

    @Test
    fun `disabled extra distro is allowed but not exposed`() {
        val catalog = DistroCatalog.parse(
            catalogJson(distroJson(), distroJson(id = "arch-xfce", enabled = false))
        )
        assertEquals(2, catalog.distros.size)
        assertEquals(1, catalog.enabledDistros().size)
        assertNotNull(catalog.find("arch-xfce"))
        assertNull(catalog.enabledDistros().firstOrNull { it.id == "arch-xfce" })
    }

    @Test
    fun `plain http url is rejected`() {
        val error = assertThrows(AppError.Catalog::class.java) {
            DistroCatalog.parse(catalogJson(distroJson(url = "http://example.com/a.tar.gz")))
        }
        assertTrue(error.message!!.contains("HTTPS"))
    }

    @Test
    fun `invalid checksum is rejected`() {
        val error = assertThrows(AppError.Catalog::class.java) {
            DistroCatalog.parse(catalogJson(distroJson(sha = "not-a-sha")))
        }
        assertTrue(error.message!!.contains("SHA256"))
    }

    @Test
    fun `unsupported architecture is rejected`() {
        val error = assertThrows(AppError.Catalog::class.java) {
            DistroCatalog.parse(catalogJson(distroJson(arch = "mips")))
        }
        assertTrue(error.message!!.contains("پشتیبانی نمی‌شود"))
    }

    @Test
    fun `empty catalog is rejected`() {
        assertThrows(AppError.Catalog::class.java) {
            DistroCatalog.parse("""{"schemaVersion":1,"distros":[]}""")
        }
    }

    @Test
    fun `schema mismatch is rejected`() {
        assertThrows(AppError.Catalog::class.java) {
            DistroCatalog.parse(catalogJson(distroJson(), schema = 99))
        }
    }

    @Test
    fun `catalog with no enabled distro is rejected`() {
        assertThrows(AppError.Catalog::class.java) {
            DistroCatalog.parse(catalogJson(distroJson(enabled = false)))
        }
    }
}
