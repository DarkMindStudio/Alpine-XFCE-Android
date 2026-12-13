package org.nanomuse.alpine.distro

import android.content.Context
import android.content.Intent
import org.nanomuse.alpine.core.AppError
import org.nanomuse.alpine.core.AppLog
import org.nanomuse.alpine.core.AppSettings
import org.nanomuse.alpine.service.DesktopService

/**
 * Single entry point used by the UI and the desktop service.
 *
 * Owns every lifecycle decision and guarantees that:
 *  - only one download/installation/session can run at a time;
 *  - every state shown by the UI is read back from disk (never assumed);
 *  - a verified archive is installed automatically and an installed system is
 *    never reported as "running" before the service verified it.
 */
class DistroManager private constructor(private val app: Context) {

    val catalog: DistroCatalog = try {
        DistroCatalog.loadFromAssets(app)
    } catch (e: Exception) {
        AppLog.e(TAG, "catalog load failed", e)
        throw e
    }

    val repository = DistroRepository(app)
    val downloader = DownloadManager(repository)
    val installer = RootFsManager(repository)
    val storage = StorageManager(repository)
    val settings = AppSettings(app)

    fun primaryDistroOrNull(): DistroSpec? = enabledDistros().firstOrNull()

    fun primaryDistro(): DistroSpec = primaryDistroOrNull()
        ?: throw AppError.Catalog("هیچ توزیع فعال و سازگاری برای این معماری وجود ندارد.")

    /** Enabled distributions that can actually run on this device's ABIs. */
    fun enabledDistros(): List<DistroSpec> =
        catalog.enabledDistros().filter { spec ->
            spec.architectures.any { it in android.os.Build.SUPPORTED_ABIS }
        }

    fun spec(id: String): DistroSpec? = catalog.find(id)

    // ---------------------------------------------------------------- progress

    @Volatile
    var downloadProgress: DownloadManager.Progress? = null
        private set

    @Volatile
    var installPercent: Int = 0
        private set

    @Volatile
    var phaseFa: String = ""
        private set

    @Volatile
    var lastErrorFa: String? = null
        private set

    @Volatile
    private var operationRunning = false

    fun isBusy(): Boolean = operationRunning || downloader.isActive()

    fun status(id: String): DistroStatus {
        val status = repository.loadStatus(id)
        val running = SessionRegistry.isActive(id) && DesktopService.isServiceAlive
        return when (status.state) {
            DistroState.RUNNING, DistroState.STARTING -> {
                if (running) status else DistroStatus(
                    id,
                    if (repository.isInstalled(id)) DistroState.INSTALLED else DistroState.NOT_INSTALLED,
                    status.errorFa,
                    status.updatedAt
                )
            }
            else -> status
        }
    }

    /** Startup reconciliation: interrupted work must never look successful. */
    fun reconcile() {
        // Never touch an installation that this process is running right now.
        if (operationRunning || downloader.isActive()) return
        AppLog.init(app.filesDir)
        repository.cleanupTemporaryFiles()
        catalog.distros.forEach { spec ->
            val current = repository.loadStatus(spec.id)
            val installed = repository.isInstalled(spec.id)
            if (current.state == DistroState.INSTALLING && !installed) {
                // An installation thread died with the previous process. The
                // staging folder and any unmarked rootfs are incomplete; the
                // verified archive (when still present) allows a clean retry.
                repository.clearStaging(spec.id)
                repository.discardRootFs(spec.id)
            } else {
                repository.clearStaging(spec.id)
            }
            val target: DistroState? = when (current.state) {
                DistroState.DOWNLOADING -> when {
                    repository.archiveFile(spec.id).isFile -> DistroState.DOWNLOADED
                    else -> DistroState.NOT_INSTALLED
                }
                DistroState.INSTALLING -> when {
                    repository.isInstalled(spec.id) -> DistroState.INSTALLED
                    repository.archiveFile(spec.id).isFile -> DistroState.DOWNLOADED
                    else -> DistroState.NOT_INSTALLED
                }
                DistroState.STARTING, DistroState.RUNNING, DistroState.STOPPING ->
                    if (installed) DistroState.INSTALLED else DistroState.NOT_INSTALLED
                else -> null
            }
            if (target != null && target != current.state) {
                repository.forceStatus(
                    spec.id,
                    target,
                    if (current.state == DistroState.INSTALLING && target != DistroState.INSTALLED) {
                        "نصب قبلی نیمه‌تمام ماند و برای تلاش دوباره پاک‌سازی شد."
                    } else {
                        null
                    }
                )
            }
            // Keep the derived truth for a fresh installation folder.
            if (installed && repository.loadStatus(spec.id).state == DistroState.NOT_INSTALLED) {
                repository.forceStatus(spec.id, DistroState.INSTALLED)
            }
        }
        operationRunning = false
        downloadProgress = null
        installPercent = 0
    }

    // ------------------------------------------------------------------ setup

    /** Downloads (if necessary) and installs the distribution. */
    fun setup(specId: String) {
        val spec = spec(specId) ?: return
        if (spec.architectures.none { it in android.os.Build.SUPPORTED_ABIS }) {
            lastErrorFa = "این توزیع برای معماری گوشی شما ساخته نشده است."
            return
        }
        synchronized(this) {
            if (operationRunning || downloader.isActive()) return
            operationRunning = true
        }
        lastErrorFa = null
        phaseFa = "آماده‌سازی…"

        if (repository.archiveFile(spec.id).isFile) {
            startInstall(spec)
            return
        }

        val current = repository.loadStatus(spec.id)
        if (current.state != DistroState.DOWNLOADING) {
            transition(spec.id, DistroState.DOWNLOADING, force = true)
        }
        phaseFa = "دانلود RootFS…"

        val started = downloader.start(spec, object : DownloadManager.Listener {
            override fun onProgress(progress: DownloadManager.Progress) {
                downloadProgress = progress
                phaseFa = if (progress.total > 0) {
                    "دانلود " + (progress.percent) + "٪"
                } else {
                    "دانلود…"
                }
            }

            override fun onVerified(file: java.io.File) {
                downloadProgress = null
                transition(spec.id, DistroState.DOWNLOADED, force = true)
                startInstall(spec)
            }

            override fun onFailed(error: AppError) {
                downloadProgress = null
                operationRunning = false
                lastErrorFa = error.message
                transition(spec.id, DistroState.FAILED, error.message, force = true)
                AppLog.e(TAG, "download failed", error)
            }

            override fun onCancelled() {
                downloadProgress = null
                operationRunning = false
                phaseFa = "دانلود لغو شد."
                transition(spec.id, DistroState.NOT_INSTALLED, force = true)
            }
        })
        if (!started) {
            operationRunning = false
            lastErrorFa = "یک عملیات دیگر در حال اجراست."
        }
    }

    private fun startInstall(spec: DistroSpec) {
        operationRunning = true
        installPercent = 0
        phaseFa = "آماده‌سازی نصب…"
        transition(spec.id, DistroState.INSTALLING, force = true)

        Thread({
            installer.install(spec, repository.archiveFile(spec.id), object : RootFsManager.Listener {
                override fun onProgress(percent: Int, detail: String) {
                    installPercent = percent
                    phaseFa = detail
                }

                override fun onInstalled() {
                    installPercent = 100
                    phaseFa = "نصب کامل شد."
                    operationRunning = false
                    transition(spec.id, DistroState.INSTALLED, force = true)
                }

                override fun onFailed(error: AppError) {
                    operationRunning = false
                    lastErrorFa = error.message
                    phaseFa = "نصب ناموفق بود."
                    transition(spec.id, DistroState.FAILED, error.message, force = true)
                    AppLog.e(TAG, "install failed", error)
                }
            })
        }, "install-${spec.id}").start()
    }

    fun cancelDownload() {
        downloader.cancel()
    }

    fun uninstall(specId: String): Boolean {
        stopDesktop()
        val removed = repository.uninstall(specId)
        repository.forceStatus(
            specId,
            if (removed) DistroState.NOT_INSTALLED else DistroState.FAILED,
            if (removed) null else "حذف توزیع ممکن نشد."
        )
        downloadProgress = null
        installPercent = 0
        lastErrorFa = null
        phaseFa = ""
        return removed
    }

    fun clearDownload(specId: String) {
        repository.clearPartial(specId)
        repository.clearArchive(specId)
        repository.forceStatus(specId, DistroState.NOT_INSTALLED)
    }

    // ----------------------------------------------------------------- session

    fun startDesktop(specId: String): Boolean {
        val spec = spec(specId) ?: return false
        if (spec.architectures.none { it in android.os.Build.SUPPORTED_ABIS }) {
            lastErrorFa = "این توزیع برای معماری گوشی شما ساخته نشده است."
            return false
        }
        if (!repository.isInstalled(spec.id)) {
            lastErrorFa = "ابتدا باید توزیع نصب شود."
            return false
        }
        if (SessionRegistry.isActive(spec.id) && DesktopService.isServiceAlive) {
            // Already running: the caller only needs to open the viewer.
            return true
        }
        if (SessionRegistry.activeDistroId != null && SessionRegistry.activeDistroId != spec.id) {
            // A different distribution owns the session; drop its stale URL so
            // the viewer never loads the old desktop.
            SessionRegistry.clear()
        }
        transition(spec.id, DistroState.STARTING, force = true)
        val intent = Intent(app, DesktopService::class.java)
            .setAction(DesktopService.ACTION_START)
            .putExtra(DesktopService.EXTRA_DISTRO_ID, spec.id)
        DesktopService.start(app, intent)
        return true
    }

    /**
     * Restarts the session so a rotated screen gets a framebuffer matching the
     * new orientation. The service recomputes geometry from live display
     * metrics on every start.
     */
    fun restartDesktop(specId: String): Boolean {
        val spec = spec(specId) ?: return false
        if (!repository.isInstalled(spec.id)) return false
        if (SessionRegistry.activeDistroId != spec.id) return false
        SessionRegistry.clear()
        transition(spec.id, DistroState.STARTING, force = true)
        val intent = Intent(app, DesktopService::class.java)
            .setAction(DesktopService.ACTION_RESTART)
            .putExtra(DesktopService.EXTRA_DISTRO_ID, spec.id)
        DesktopService.start(app, intent)
        return true
    }

    /**
     * Stops the running session and immediately reflects that in persisted
     * state. The service also reaps the whole guest process tree in onDestroy;
     * this method only guarantees the user never sees a stuck "running" state.
     */
    fun stopDesktop() {
        val id = SessionRegistry.activeDistroId ?: findSessionDistroId()
        if (id != null) {
            transition(id, DistroState.STOPPING, force = true)
        }
        SessionRegistry.clear()
        DesktopService.stop(app)
        if (id != null) {
            onSessionEnded(id)
        } else {
            DesktopService.markStopped()
        }
    }

    /** The distro whose status still claims an active session, if any. */
    private fun findSessionDistroId(): String? = catalog.distros.firstOrNull { spec ->
        repository.loadStatus(spec.id).state in setOf(
            DistroState.STARTING, DistroState.RUNNING, DistroState.STOPPING
        ) && DesktopService.isServiceAlive
    }?.id

    fun onSessionEnded(id: String) {
        val installed = repository.isInstalled(id)
        repository.forceStatus(
            id,
            if (installed) DistroState.STOPPED else DistroState.NOT_INSTALLED
        )
        SessionRegistry.clear()
    }

    private fun transition(
        id: String,
        to: DistroState,
        errorFa: String? = null,
        force: Boolean = false
    ) {
        try {
            if (force) repository.forceStatus(id, to, errorFa)
            else repository.transition(id, to, errorFa)
        } catch (e: Exception) {
            AppLog.w(TAG, "state transition to $to failed: ${e.message}")
            repository.forceStatus(id, to, errorFa)
        }
    }

    companion object {
        private const val TAG = "DistroManager"

        @Volatile
        private var instance: DistroManager? = null

        fun get(context: Context): DistroManager =
            instance ?: synchronized(this) {
                instance ?: DistroManager(context.applicationContext).also {
                    instance = it
                    it.reconcile()
                }
            }
    }
}
