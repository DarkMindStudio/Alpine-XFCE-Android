package org.nanomuse.alpine.distro

import org.nanomuse.alpine.TarGz
import org.nanomuse.alpine.core.AppError
import org.nanomuse.alpine.core.AppLog
import org.nanomuse.alpine.core.Space
import java.io.File

/**
 * Installs a verified RootFS archive into the app-private distribution folder.
 *
 * Installation is staged and atomic: nothing becomes visible as "installed"
 * until every file has been extracted, the expected system paths exist, and
 * the completion marker + manifest are written last. Any failure removes the
 * staging directory and leaves the previous installation untouched.
 */
class RootFsManager(private val repo: DistroRepository) {

    interface Listener {
        fun onProgress(percent: Int, detail: String)
        fun onInstalled()
        fun onFailed(error: AppError)
    }

    fun install(spec: DistroSpec, archive: File, listener: Listener) {
        val id = spec.id
        val staging = repo.stagingDir(id)
        val rootfs = repo.rootfsDir(id)
        val old = File(repo.distroDir(id), "rootfs.old")

        try {
            if (!archive.isFile || archive.length() <= 0) {
                throw AppError.Storage("فایل RootFS برای نصب پیدا نشد.")
            }

            val free = Space.freeBytes(repo.distroDir(id))
            val required = maxOf(spec.minResources.storageBytes, spec.rootfs.downloadBytes)
            if (free in 0 until required) {
                throw AppError.Storage(
                    "فضای کافی برای نصب وجود ندارد. حداقل " + Space.human(required) + " آزاد لازم است."
                )
            }

            repo.distroDir(id).mkdirs()
            if (staging.exists()) staging.deleteRecursively()
            if (!staging.mkdirs()) throw AppError.Storage("ساخت پوشه نصب موقت ممکن نشد.")
            if (old.exists()) old.deleteRecursively()

            listener.onProgress(1, "باز کردن آرشیو…")
            var lastPercent = 0
            archive.inputStream().use { input ->
                TarGz.extract(
                    input,
                    staging,
                    spec.rootfs.downloadBytes,
                    spec.rootfs.stripComponents
                ) { count, last ->
                    val percent = ((count % 200) * 100 / 200).coerceIn(1, 99)
                    if (percent != lastPercent) {
                        lastPercent = percent
                        listener.onProgress(percent, "استخراج فایل‌ها… ($count فایل)")
                    } else if (count % 2000 == 0) {
                        listener.onProgress(percent, last)
                    }
                }
            }

            listener.onProgress(99, "بررسی ساختار سیستم…")
            validate(spec, staging)

            // Atomic swap: keep the working installation until the new one is
            // fully ready.
            if (rootfs.exists() && !rootfs.renameTo(old)) {
                throw AppError.Storage("آماده‌سازی جایگزینی نصب قبلی ممکن نشد.")
            }
            if (!staging.renameTo(rootfs)) {
                if (old.exists()) old.renameTo(rootfs)
                throw AppError.Storage("جایگزینی نصب جدید ممکن نشد.")
            }
            old.deleteRecursively()

            repo.writeManifest(id, spec)
            archive.delete()
            AppLog.i("RootFsManager", "installed $id size=${repo.installedBytes(id)}")
            listener.onInstalled()
        } catch (e: AppError) {
            cleanup(staging, old, rootfs)
            listener.onFailed(e)
        } catch (e: Exception) {
            cleanup(staging, old, rootfs)
            listener.onFailed(AppError.Archive("نصب RootFS ناموفق بود.", e))
        }
    }

    private fun cleanup(staging: File, old: File, rootfs: File) {
        try {
            if (staging.exists()) staging.deleteRecursively()
            if (old.exists() && !rootfs.exists()) old.renameTo(rootfs)
            if (old.exists() && rootfs.exists()) old.deleteRecursively()
        } catch (e: Exception) {
            AppLog.e("RootFsManager", "cleanup failed", e)
        }
    }

    /** Verifies that critical paths of the distribution really exist. */
    private fun validate(spec: DistroSpec, root: File) {
        // The launch command itself is not part of the archive for distributions
        // whose desktop is provisioned by the app (Debian): the service writes
        // the launcher into the rootfs right before starting it. Only paths that
        // must exist for proot to boot the guest are required here.
        val required = listOf(
            "bin/sh",
            "usr/bin/env"
        )
        // Absolute symlinks (e.g. /bin/sh -> /bin/busybox) deliberately stay
        // absolute in the archive: proot resolves them inside the guest root.
        // Host-side File.exists() would follow them to the Android root, so a
        // symlink itself also counts as present.
        val missing = required.filter { path ->
            val file = File(root, path)
            !file.exists() && !java.nio.file.Files.isSymbolicLink(file.toPath())
        }
        if (missing.isNotEmpty()) {
            throw AppError.Archive(
                "سیستم استخراج‌شده کامل نیست؛ مسیرهای ضروری یافت نشد: " + missing.joinToString(", ")
            )
        }
    }
}
