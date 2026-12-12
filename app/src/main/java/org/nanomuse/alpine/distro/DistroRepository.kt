package org.nanomuse.alpine.distro

import android.content.Context
import org.json.JSONObject
import org.nanomuse.alpine.core.Space
import org.nanomuse.alpine.core.writeAtomic
import java.io.File

/**
 * Owns the on-disk layout of installed distributions and their persisted state.
 *
 * Layout (inside app-private storage):
 *   files/distros/<id>/rootfs/          installed root filesystem
 *   files/distros/<id>/rootfs.tmp/      staging directory during installation
 *   files/distros/<id>/manifest.json    install metadata (written after success)
 *   files/distros/<id>/status.json      lifecycle state
 *   files/downloads/<id>.rootfs.tar.gz[.part]
 */
class DistroRepository(context: Context) {

    private val baseDir = File(context.filesDir, "distros")
    private val downloadsDir = File(context.filesDir, "downloads")

    fun distroDir(id: String): File = File(baseDir, id)
    fun rootfsDir(id: String): File = File(distroDir(id), "rootfs")
    fun stagingDir(id: String): File = File(distroDir(id), "rootfs.tmp")
    fun manifestFile(id: String): File = File(distroDir(id), "manifest.json")
    fun statusFile(id: String): File = File(distroDir(id), "status.json")
    fun downloadsDir(): File = downloadsDir
    fun archiveFile(id: String): File = File(downloadsDir, "$id.rootfs.tar.gz")
    fun partialFile(id: String): File = File(downloadsDir, "$id.rootfs.tar.gz.part")

    fun ensureLayout(id: String) {
        rootfsDir(id).mkdirs()
        downloadsDir.mkdirs()
        File(distroDir(id), "log").mkdirs()
    }

    fun loadStatus(id: String): DistroStatus {
        val file = statusFile(id)
        if (file.exists()) {
            try {
                val json = JSONObject(file.readText())
                val state = DistroState.valueOf(json.optString("state"))
                return DistroStatus(
                    id = id,
                    state = state,
                    errorFa = json.optString("errorFa").takeIf { it.isNotBlank() },
                    updatedAt = json.optLong("updatedAt", 0L)
                )
            } catch (_: Exception) {
                // Corrupted state file: fall through to derived state.
            }
        }
        val derived = if (isInstalled(id)) DistroState.INSTALLED else DistroState.NOT_INSTALLED
        return DistroStatus(id, derived)
    }

    fun saveStatus(status: DistroStatus) {
        distroDir(status.id).mkdirs()
        val json = JSONObject()
            .put("id", status.id)
            .put("state", status.state.name)
            .put("errorFa", status.errorFa ?: "")
            .put("updatedAt", if (status.updatedAt > 0) status.updatedAt else System.currentTimeMillis())
        statusFile(status.id).writeAtomic(json.toString())
    }

    fun transition(id: String, to: DistroState, errorFa: String? = null): DistroStatus {
        val current = loadStatus(id)
        DistroStateMachine.requireTransition(current.state, to)
        val next = DistroStatus(id, to, errorFa, System.currentTimeMillis())
        saveStatus(next)
        return next
    }

    /** Recovery helper: used only by startup reconciliation, never by UI actions. */
    fun forceStatus(id: String, to: DistroState, errorFa: String? = null): DistroStatus {
        val next = DistroStatus(id, to, errorFa, System.currentTimeMillis())
        saveStatus(next)
        return next
    }

    fun isInstalled(id: String): Boolean {
        val marker = File(rootfsDir(id), ".lm-installed")
        return marker.exists() && manifestFile(id).exists()
    }

    fun installedBytes(id: String): Long = Space.dirSize(rootfsDir(id))

    fun writeManifest(id: String, spec: DistroSpec) {
        distroDir(id).mkdirs()
        val now = System.currentTimeMillis()
        val json = JSONObject()
            .put("id", spec.id)
            .put("version", spec.version)
            .put("sha256", spec.rootfs.sha256)
            .put("architecture", spec.architectures.joinToString(","))
            .put("installedAt", now)
            .put("downloadBytes", spec.rootfs.downloadBytes)
            .put("installedBytes", installedBytes(id))
        manifestFile(id).writeAtomic(json.toString())
        // Completion marker is written last: an interrupted install can never
        // be mistaken for a successful one.
        File(rootfsDir(id), ".lm-installed").writeAtomic("ok")
    }

    fun readManifest(id: String): JSONObject? = try {
        manifestFile(id).takeIf { it.exists() }?.let { JSONObject(it.readText()) }
    } catch (_: Exception) {
        null
    }

    /**
     * Removes only directories that live directly under our own base directory.
     * Returns false (and changes nothing) if the path is suspicious.
     */
    fun uninstall(id: String): Boolean {
        val target = distroDir(id).canonicalFile
        val base = baseDir.canonicalFile
        if (target == base || !target.path.startsWith(base.path + File.separator)) return false
        val removed = target.deleteRecursively()
        archiveFile(id).delete()
        partialFile(id).delete()
        return removed
    }

    fun clearStaging(id: String) {
        val staging = stagingDir(id)
        if (staging.exists()) staging.deleteRecursively()
    }

    /**
     * Removes only the extracted rootfs of [id], keeping the verified download
     * so a retry does not need the network. Used for installs interrupted by a
     * process death, where the completion marker was never written.
     */
    fun discardRootFs(id: String) {
        val target = rootfsDir(id).canonicalFile
        val base = baseDir.canonicalFile
        if (target == base || !target.path.startsWith(base.path + File.separator)) return
        if (!isInstalled(id) && target.exists()) target.deleteRecursively()
    }

    fun clearPartial(id: String) {
        partialFile(id).delete()
    }

    fun clearArchive(id: String) {
        archiveFile(id).delete()
    }

    /** Removes stale temporary files left behind by interrupted operations. */
    fun cleanupTemporaryFiles() {
        if (!downloadsDir.exists()) return
        downloadsDir.listFiles()?.forEach { file ->
            if (file.name.endsWith(".part") && file.lastModified() < System.currentTimeMillis() - 7L * 24 * 3600 * 1000) {
                file.delete()
            }
        }
    }
}
