package org.nanomuse.alpine.distro

import org.nanomuse.alpine.core.Space
import java.io.File

/**
 * Storage figures shown to the user.
 *
 * [installedBytes] is measured from disk. [downloadBytes] and
 * [estimatedInstallBytes] come from the catalog and are therefore labelled as
 * estimates in the UI — measured and estimated values are never mixed.
 */
data class StorageReport(
    val freeBytes: Long,
    val downloadBytes: Long,
    val installedBytes: Long,
    val partialBytes: Long,
    val stagingBytes: Long
) {
    val temporaryBytes: Long get() = partialBytes + stagingBytes
    val requiredFreeBytes: Long get() = if (installedBytes > 0) 0 else downloadBytes + 200L * 1024 * 1024
    val hasEnoughSpace: Boolean get() = freeBytes < 0 || freeBytes >= requiredFreeBytes
}

class StorageManager(private val repo: DistroRepository) {

    fun report(spec: DistroSpec): StorageReport {
        val installed = repo.installedBytes(spec.id)
        val partial = repo.partialFile(spec.id).takeIf { it.exists() }?.length() ?: 0L
        val staging = Space.dirSize(repo.stagingDir(spec.id))
        return StorageReport(
            freeBytes = Space.freeBytes(repo.distroDir(spec.id)),
            downloadBytes = spec.rootfs.downloadBytes,
            installedBytes = installed,
            partialBytes = partial,
            stagingBytes = staging
        )
    }

    fun appPrivateBytes(): Long = Space.dirSize(File(repo.downloadsDir().parentFile, "distros")) +
        Space.dirSize(repo.downloadsDir())
}
