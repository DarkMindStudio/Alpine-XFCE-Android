package org.nanomuse.alpine.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.DisplayMetrics
import android.view.WindowManager
import org.nanomuse.alpine.R
import org.nanomuse.alpine.core.AppLog
import org.nanomuse.alpine.distro.DistroManager
import org.nanomuse.alpine.distro.DistroSpec
import org.nanomuse.alpine.distro.DistroState
import org.nanomuse.alpine.distro.SessionRegistry
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.util.UUID

/**
 * Runs the installed distribution with proot and serves its XFCE session over
 * noVNC on loopback.
 *
 * The service is the only component allowed to declare a session RUNNING, and
 * it does so exclusively after the local noVNC endpoint answered successfully.
 */
class DesktopService : Service() {

    private var worker: Thread? = null

    @Volatile
    private var proot: Process? = null

    @Volatile
    private var sessionPid: Int = 0

    @Volatile
    private var webPort: Int = 0

    @Volatile
    private var runningId: String? = null

    /** Incremented on every start request so stale workers cannot publish state. */
    @Volatile
    private var sessionToken: Int = 0

    /**
     * Unique marker exported into every guest process. It is how a stop finds
     * proot's reparented children (Xvnc, LXDE, apt, websockify) reliably.
     */
    @Volatile
    private var sessionTag: String? = null

    /**
     * Keeps the CPU (and the guest's apt/dpkg work) alive while the screen is
     * off. Without it MIUI suspends the app during the long Debian first start
     * and the desktop never becomes ready.
     */
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            // A notification action can deliver this through startService while
            // the app is in the background. Promote first so no Android version
            // can reject the start, then tear the session down completely.
            try {
                startForeground(NOTIF_ID, buildNotification(getString(R.string.notif_stopping)))
            } catch (_: Exception) {
                // Already foreground or start not allowed; shutdown still runs.
            }
            shutdown()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val manager = DistroManager.get(this)
        val id = intent?.getStringExtra(EXTRA_DISTRO_ID)
            ?: manager.settings.lastDistroId
        if (id == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        manager.settings.lastDistroId = id

        isServiceAlive = true
        startForeground(NOTIF_ID, buildNotification(getString(R.string.notif_starting)))
        acquireWakeLock()

        // Switching distributions replaces the running session instead of
        // silently ignoring the request. The token makes the previous worker
        // abandon its own result without touching the new session's state.
        val previous = runningId
        if (previous != null && previous != id) {
            manager.onSessionEnded(previous)
        }
        // A second tap on "start" while the same distribution is already
        // booting must not kill the half-finished guest session: Debian's first
        // start is interrupted in the middle of dpkg, which used to leave the
        // distribution permanently stuck. Rotation asks for ACTION_RESTART.
        if (intent?.action != ACTION_RESTART && previous == id && worker?.isAlive == true) {
            return START_STICKY
        }
        sessionToken += 1
        val token = sessionToken
        runningId = id
        shutdownProcess()
        worker = Thread({ bootstrap(id, token) }, "linux-session").also { it.start() }
        return START_STICKY
    }

    override fun onDestroy() {
        shutdown()
        super.onDestroy()
    }

    // --------------------------------------------------------------- bootstrap

    private fun bootstrap(id: String, token: Int) {
        val manager = DistroManager.get(this)
        val spec = manager.spec(id) ?: run {
            fail(id, "توزیع درخواستی در فهرست وجود ندارد.")
            return
        }
        val repo = manager.repository
        val webDir = File(filesDir, "log").apply { mkdirs() }
        val libDir = File(filesDir, "toolchain/lib").apply { mkdirs() }
        val binDir = File(filesDir, "toolchain/bin").apply { mkdirs() }
        val tmpDir = File(filesDir, "tmp").apply { mkdirs() }

        val isConsole = spec.desktop.kind == "console"

        try {
            AppLog.init(filesDir)
            if (!repo.isInstalled(id)) {
                fail(id, "توزیع نصب نشده است.")
                return
            }

            // Our slim noVNC page is served by the distribution's own
            // websockify (document root /usr/share/novnc), so it must live
            // inside the rootfs. It is always refreshed from the APK. A copy is
            // also bound into every desktop session so a distribution that
            // installs noVNC during its first start can copy the page itself.
            val lmPage = File(filesDir, "novnc/lm.html")
            copyAssetAlways("vnc/lm.html", lmPage)
            val rootfsDir = repo.rootfsDir(id)
            if (!isConsole) {
                val webRoot = File(rootfsDir, "usr/share/novnc")
                if (webRoot.isDirectory) {
                    copyAssetAlways("vnc/lm.html", File(webRoot, "lm.html"))
                }
                // PRoot needs the bind target to exist. On Debian's first start
                // /usr/share/novnc does not exist yet, so the launcher copies
                // this bound file after installing noVNC.
                File(rootfsDir, "usr/local/share/lm.html").apply {
                    parentFile?.mkdirs()
                    if (!exists()) createNewFile()
                }
            } else {
                File(rootfsDir, "usr/local/bin/ttyd").apply {
                    parentFile?.mkdirs()
                    if (!exists()) createNewFile()
                }
            }

            val ttyd = File(binDir, "ttyd")
            if (isConsole) {
                copyAsset("toolchain/bin/ttyd", ttyd)
                ttyd.setExecutable(true, false)
            }

            copyAsset("toolchain/lib/libtalloc.so.2", File(libDir, "libtalloc.so.2"))
            copyAsset("toolchain/lib/libandroid-shmem.so", File(libDir, "libandroid-shmem.so"))

            val nativeDir = applicationInfo.nativeLibraryDir
            val prootBin = File(nativeDir, "libproot.so")
            val loader = File(nativeDir, "libproot-loader.so")
            if (!prootBin.exists() || !loader.exists()) {
                fail(id, "فایل‌های اجرایی proot داخل برنامه پیدا نشد. نصب برنامه را دوباره انجام دهید.")
                return
            }

            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
            val nativeWidth = if (metrics.widthPixels > 200) metrics.widthPixels else 720
            val nativeHeight = if (metrics.heightPixels > 200) metrics.heightPixels else 1520
            val nativeDpi = if (metrics.densityDpi > 100) metrics.densityDpi else 108
            val light = manager.settings.lightMode
            val geometry = sessionGeometry(nativeWidth, nativeHeight, light)
            val dpi = sessionDpi(nativeWidth, nativeHeight, nativeDpi, light).toString()
            val depth = 24

            val random = SecureRandom()
            webPort = 56000 + random.nextInt(4000)
            val rfbPort = 52000 + random.nextInt(3500)
            val tag = UUID.randomUUID().toString()
            sessionTag = tag

            val startCommand = when {
                isConsole -> spec.launch.startCommand
                spec.id == "debian-12" -> ensureDebianLauncher(repo.rootfsDir(id))
                else -> ensureXfceLauncher(repo.rootfsDir(id), spec)
            }
            val firstDesktopStart = !isConsole && spec.id == "debian-12" &&
                !File(repo.rootfsDir(id), "var/lib/lm-desktop-ready").exists()
            if (firstDesktopStart) {
                notify(
                    getString(R.string.notif_preparing),
                    getString(R.string.notif_preparing_text)
                )
            }

            val command = buildProotCommand(
                spec = spec,
                rootfs = repo.rootfsDir(id),
                prootBin = prootBin,
                loader = loader,
                libDir = libDir,
                tmpDir = tmpDir,
                geometry = geometry,
                dpi = dpi,
                rfbPort = rfbPort,
                webPort = webPort,
                ttyd = ttyd,
                startCommand = startCommand,
                depth = depth,
                light = light,
                sessionTag = tag
            )

            AppLog.i(TAG, "starting session: rfb=$rfbPort web=$webPort geometry=$geometry")
            val pidFile = File(tmpDir, "session.pid").apply { delete() }
            // `sh -c 'echo $$; exec ...'` keeps a stable PID across exec, which is
            // how the whole guest process tree is terminated later.
            val script = "echo \$\$ > '${pidFile.absolutePath}'; exec \"\$@\""
            val wrapped = ArrayList<String>(command.size + 4)
            wrapped += "/system/bin/sh"
            wrapped += "-c"
            wrapped += script
            wrapped += "sh"
            wrapped.addAll(command)

            if (token != sessionToken) return

            // Each attempt gets a fresh log: an old "[session exited]" marker
            // must never make a later healthy start look failed.
            File(webDir, "session.log").delete()

            val builder = ProcessBuilder(wrapped)
            val env = builder.environment()
            env.clear()
            env["PROOT_LOADER"] = loader.absolutePath
            env["PROOT_TMP_DIR"] = tmpDir.absolutePath
            env["LD_LIBRARY_PATH"] = libDir.absolutePath
            env["HOME"] = filesDir.absolutePath
            env["PATH"] = "/system/bin:/system/xbin"
            System.getenv("ANDROID_ROOT")?.let { env["ANDROID_ROOT"] = it }
            builder.redirectErrorStream(true)
            builder.redirectOutput(
                ProcessBuilder.Redirect.appendTo(File(webDir, "session.log"))
            )

            val process = builder.start()
            proot = process
            sessionPid = readPid(pidFile)

            var ready = false
            // The first Debian start installs roughly 700 MB of packages inside
            // the guest, and Iranian mobile networks often deliver that at a few
            // hundred kilobytes per second. A fixed timeout would kill a healthy
            // installation, so the wait is bounded by *progress* instead: as long
            // as the session log keeps growing (apt is downloading or unpacking)
            // the deadline moves forward, and it only expires after a long stall.
            val sessionLog = File(webDir, "session.log")
            val stallLimit = if (firstDesktopStart) 30 * 60 * 2 else 240
            var stalled = 0
            var lastLogSize = -1L
            var attempt = 0
            while (true) {
                if (token != sessionToken) return
                if (probe(webPort, isConsole)) {
                    ready = true
                    break
                }
                // ttyd can outlive the proot wrapper that launched it, so a
                // dead wrapper is not proof of a dead session. Give the
                // endpoint a fair chance before giving up.
                if (!process.isAlive && attempt >= 24) break
                if (attempt >= 60 && attempt % 10 == 0 &&
                    tailOf(sessionLog, 4).contains("[session exited]")
                ) {
                    break
                }
                val size = sessionLog.length()
                if (size != lastLogSize) {
                    lastLogSize = size
                    stalled = 0
                } else {
                    stalled++
                }
                if (stalled >= stallLimit) break
                if (firstDesktopStart && attempt > 0 && attempt % 120 == 0) {
                    notify(
                        getString(R.string.notif_preparing),
                        getString(R.string.notif_preparing_text) +
                            " (" + (attempt / 120) + " دقیقه)"
                    )
                }
                attempt++
                Thread.sleep(500)
            }
            if (token != sessionToken) return

            if (ready) {
                SessionRegistry.markRunning(id, sessionUrl(isConsole))
                DistroManager.get(this).repository.forceStatus(id, DistroState.RUNNING)
                showReady(id)
            } else {
                val tail = tailOf(File(webDir, "session.log"), 10)
                fail(id, "دسکتاپ لینوکس بالا نیامد." + if (tail.isBlank()) "" else "\n$tail")
                shutdownProcess()
            }
        } catch (e: Exception) {
            if (token != sessionToken) return
            AppLog.e(TAG, "bootstrap failed", e)
            fail(id, "خطا در اجرای دسکتاپ: ${e.message}")
            shutdownProcess()
        }
    }

    private fun buildProotCommand(
        spec: DistroSpec,
        rootfs: File,
        prootBin: File,
        loader: File,
        libDir: File,
        tmpDir: File,
        geometry: String,
        dpi: String,
        rfbPort: Int,
        webPort: Int,
        ttyd: File,
        startCommand: String,
        depth: Int,
        light: Boolean,
        sessionTag: String
    ): List<String> {
        val isConsole = spec.desktop.kind == "console"
        val command = mutableListOf<String>()
        command += prootBin.absolutePath
        command += "--link2symlink"
        command += "-0"
        command += "-r"
        command += rootfs.absolutePath
        val binds = spec.launch.binds.ifEmpty { listOf("/dev", "/proc", "/sys") }
        binds.forEach { path ->
            command += "-b"
            command += path
        }
        if (isConsole) {
            // The static terminal server is injected from the APK; the guest
            // never needs to download or trust an extra binary.
            command += "-b"
            command += "${ttyd.absolutePath}:/usr/local/bin/ttyd"
        } else {
            val lmPage = File(filesDir, "novnc/lm.html")
            if (lmPage.isFile) {
                command += "-b"
                command += "${lmPage.absolutePath}:/usr/local/share/lm.html"
            }
        }
        val shared = File("/storage/emulated/0")
        if (shared.canRead()) {
            command += "-b"
            command += "${shared.absolutePath}:/sdcard"
        }
        command += "-w"
        command += spec.launch.workDir.ifBlank { "/root" }

        command += "/usr/bin/env"
        command += "-i"
        val environment = LinkedHashMap<String, String>()
        environment.putAll(spec.launch.env)
        environment["DESKTOP_GEOMETRY"] = geometry
        environment["DESKTOP_DPI"] = dpi
        environment["DESKTOP_RFB_PORT"] = rfbPort.toString()
        environment["DESKTOP_WEB_PORT"] = webPort.toString()
        environment["PROOT_LOADER"] = loader.absolutePath
        environment["LD_LIBRARY_PATH"] = libDir.absolutePath
        environment["TMPDIR"] = "/tmp"
        environment["DESKTOP_DEPTH"] = depth.toString()
        environment["LM_SESSION_TAG"] = sessionTag
        if (light) environment["LM_LIGHT_MODE"] = "1"
        environment.forEach { (key, value) -> command += "$key=$value" }

        if (isConsole) {
            command += "/usr/local/bin/ttyd"
            command += "-p"
            command += webPort.toString()
            command += "-i"
            command += "127.0.0.1"
            command += "-W"
            command += "-t"
            command += "theme={\"background\":\"#0d1117\",\"foreground\":\"#e6edf7\",\"cursor\":\"#4c8dff\"}"
            command += "/bin/bash"
            command += "-l"
        } else {
            command += "/bin/sh"
            command += "-c"
            // A failing launcher is reported immediately. A healthy launcher
            // leaves daemons behind and exits; the wrapper then blocks on a
            // FIFO instead of a `sleep` loop, because `clock_nanosleep` is not
            // implemented by proot for every guest and a failing `sleep` would
            // spin at 100% CPU and flood the session log.
            command += startCommand + "; lm_rc=\$?;" +
                " [ \"\$lm_rc\" -eq 0 ] || echo \"[session exited] rc=\$lm_rc\";" +
                " rm -f /tmp/lm-hold; mkfifo /tmp/lm-hold 2>/dev/null &&" +
                " exec 3<>/tmp/lm-hold && read -r _ <&3"
        }
        return command
    }

    /**
     * Desktop geometry: the native screen in normal mode, or a frame that fits
     * a 1600px long side in light mode. A 1080x2400 XFCE framebuffer is far too
     * expensive for low-end devices; 720x1600 looks identical on a phone while
     * using less than half the pixels.
     */
    private fun sessionGeometry(width: Int, height: Int, light: Boolean): String {
        if (!light) return "${width}x$height"
        val longSide = maxOf(width, height)
        if (longSide <= 1600) return "${width}x$height"
        val scale = 1600.0 / longSide
        val w = (width * scale).toInt().coerceAtLeast(480)
        val h = (height * scale).toInt().coerceAtLeast(480)
        return "${w}x$h"
    }

    private fun sessionDpi(width: Int, height: Int, dpi: Int, light: Boolean): Int {
        if (!light) return dpi
        val longSide = maxOf(width, height)
        if (longSide <= 1600) return dpi
        return (dpi * 1600.0 / longSide).toInt().coerceAtLeast(96)
    }

    /**
     * Produces the launcher the session actually runs. The shipped
     * start-desktop script hardcodes 24-bit colour and starts xfwm4 with its
     * compositor, both of which are wasteful on phones. We generate a sibling
     * copy with those two lines parameterised; if the script is not the
     * expected shape, the original is used untouched.
     */
    /**
     * Debian ships no desktop in its base rootfs. The bundled launcher installs
     * a lightweight LXDE desktop with TigerVNC and noVNC on first start, then
     * boots it on every later start. The script lives in assets and is copied
     * into the rootfs so the guest can run it without network access to us.
     */
    private fun ensureDebianLauncher(rootfs: File): String {
        val target = File(rootfs, "usr/local/bin/start-desktop-lm")
        try {
            target.parentFile?.mkdirs()
            assets.open("debian/start-desktop.sh").use { input ->
                target.outputStream().use { output -> input.copyTo(output, 1 shl 16) }
            }
            target.setExecutable(true, false)
            return "/usr/local/bin/start-desktop-lm"
        } catch (e: Exception) {
            AppLog.w(TAG, "debian launcher install failed: ${e.message}")
            return "/usr/local/bin/start-desktop-lm"
        }
    }

    private fun ensureXfceLauncher(rootfs: File, spec: DistroSpec): String {
        val relative = spec.launch.startCommand.trimStart('/')
        val original = File(rootfs, relative)
        if (!original.isFile) return spec.launch.startCommand
        return try {
            val text = original.readText()
            val patched = text
                .replace("-depth 24", "-depth \${DESKTOP_DEPTH:-24}")
                .replace("xfwm4       >", "xfwm4 --compositor=off >")
            if (patched == text) return spec.launch.startCommand
            val target = File(original.parentFile, "start-desktop-lm")
            target.writeText(patched)
            target.setExecutable(true, false)
            "/usr/local/bin/start-desktop-lm"
        } catch (e: Exception) {
            AppLog.w(TAG, "launcher patch skipped: ${e.message}")
            spec.launch.startCommand
        }
    }

    private fun probe(port: Int, isConsole: Boolean): Boolean = try {
        // Probe the exact page the viewer loads, so a missing page is a failure
        // instead of a session that reports RUNNING with a blank viewer.
        val path = if (isConsole) "/" else "/lm.html"
        val connection = URL("http://127.0.0.1:$port$path").openConnection() as HttpURLConnection
        connection.connectTimeout = 900
        connection.readTimeout = 900
        connection.requestMethod = "GET"
        val code = connection.responseCode
        connection.disconnect()
        code in 200..399
    } catch (_: Exception) {
        false
    }

    // ------------------------------------------------------------------ control

    fun vncUrl(): String = "http://127.0.0.1:$webPort/lm.html"

    private fun sessionUrl(isConsole: Boolean): String =
        if (isConsole) "http://127.0.0.1:$webPort/" else vncUrl()

    private fun fail(id: String, messageFa: String) {
        AppLog.e(TAG, "session failed: $messageFa")
        SessionRegistry.clear()
        DistroManager.get(this).repository.forceStatus(id, DistroState.FAILED, messageFa)
        notify(getString(R.string.notif_failed), messageFa.take(120))
        isServiceAlive = false
        stopSelf()
    }

    private fun showReady(id: String) {
        notify(getString(R.string.notif_running), getString(R.string.notif_running_text))
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val power = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "linux-on-android:session").apply {
            setReferenceCounted(false)
            try {
                acquire()
            } catch (e: Exception) {
                AppLog.w(TAG, "wake lock: ${e.message}")
            }
        }
    }

    private fun releaseWakeLock() {
        try {
            wakeLock?.takeIf { it.isHeld }?.release()
        } catch (e: Exception) {
            AppLog.w(TAG, "wake lock release: ${e.message}")
        }
        wakeLock = null
    }

    private fun shutdown() {
        sessionToken += 1
        shutdownProcess()
        releaseWakeLock()
        val id = SessionRegistry.activeDistroId ?: runningId
        isServiceAlive = false
        runningId = null
        if (id != null) {
            DistroManager.get(this).onSessionEnded(id)
        } else {
            SessionRegistry.clear()
        }
        worker = null
    }

    private fun shutdownProcess() {
        val tag = sessionTag
        sessionTag = null
        val process = proot
        proot = null
        if (process != null) {
            try {
                killProcessTree(process)
            } catch (e: Exception) {
                AppLog.w(TAG, "process cleanup: ${e.message}")
            }
            try {
                process.destroy()
            } catch (_: Exception) {
                // Already gone.
            }
        }
        // PRoot may have reparented Xvnc/LXDE/apt/websockify if the wrapper
        // died first. Sweep our own UID for leftovers so "stop" really stops.
        killOrphanSessionProcesses(tag, allowMarkers = true)
        // A process that was forking while we swept can appear a moment later.
        // Only tagged processes may be killed here: a restart may already have
        // launched the next session by the time this runs.
        Thread({
            try {
                Thread.sleep(900)
            } catch (_: InterruptedException) {
                return@Thread
            }
            if (sessionTag == null) killOrphanSessionProcesses(tag, allowMarkers = false)
        }, "session-sweep").apply { isDaemon = true }.start()
    }

    private fun killOrphanSessionProcesses(tag: String?, allowMarkers: Boolean) {
        val uid = android.os.Process.myUid()
        // Fallback markers, used when /proc/<pid>/environ is unreadable.
        val markers = listOf(
            "libproot.so", "ttyd", "/rootfs/", "websockify", "Xvnc", "Xvfb",
            "start-desktop", "startlxde", "startxfce4", "xfwm4", "lxpanel",
            "icewm", "pcmanfm", "lxterminal",
            "apt-get", "dpkg"
        )
        try {
            File("/proc").listFiles()?.forEach { dir ->
                val pid = dir.name.toIntOrNull() ?: return@forEach
                if (pid <= 1 || pid == android.os.Process.myPid()) return@forEach
                val owner = try {
                    File(dir, "status").readLines()
                        .firstOrNull { it.startsWith("Uid:") }
                        ?.removePrefix("Uid:")
                        ?.trim()
                        ?.split(Regex("\\s+"))
                        ?.firstOrNull()
                        ?.toIntOrNull()
                } catch (_: Exception) {
                    null
                }
                if (owner != uid) return@forEach
                val cmdline = try {
                    File(dir, "cmdline").readText().replace('\u0000', ' ').trim()
                } catch (_: Exception) {
                    ""
                }
                // The session tag is inherited by every guest process, even
                // ones whose command line does not mention the rootfs.
                val hasTag = tag != null && try {
                    File(dir, "environ").readBytes().toString(Charsets.ISO_8859_1)
                        .contains("LM_SESSION_TAG=$tag")
                } catch (_: Exception) {
                    false
                }
                val hasMarker = allowMarkers && cmdline.isNotEmpty() &&
                    markers.any { cmdline.contains(it) }
                if (hasTag || hasMarker) signal(pid, "-9")
            }
        } catch (e: Exception) {
            AppLog.w(TAG, "orphan sweep: ${e.message}")
        }
    }

    private fun killProcessTree(process: Process) {
        val pid = sessionPid
        if (pid > 0) {
            val children = ArrayList<Int>()
            collectChildren(pid, children, 0)
            children.asReversed().forEach { child -> signal(child, "-9") }
            signal(pid, "-9")
        }
        sessionPid = 0
        process.destroy()
        if (!process.waitFor(3, java.util.concurrent.TimeUnit.SECONDS)) {
            process.destroyForcibly()
        }
    }

    private fun readPid(file: File): Int {
        repeat(40) {
            if (file.exists()) {
                val pid = file.readText().trim().toIntOrNull() ?: 0
                if (pid > 0) return pid
            }
            try {
                Thread.sleep(50)
            } catch (_: InterruptedException) {
                return 0
            }
        }
        return 0
    }

    private fun collectChildren(pid: Int, out: MutableList<Int>, depth: Int) {
        if (depth > 8 || pid <= 0) return
        try {
            val tasks = File("/proc/$pid/task").listFiles() ?: return
            tasks.forEach { task ->
                val childrenFile = File(task, "children")
                if (!childrenFile.exists()) return@forEach
                childrenFile.readText().trim().split(" ").forEach { text ->
                    val child = text.toIntOrNull() ?: return@forEach
                    if (child > 1) {
                        out.add(child)
                        collectChildren(child, out, depth + 1)
                    }
                }
            }
        } catch (_: Exception) {
            // /proc is not always readable; the direct kill below still applies.
        }
    }

    private fun signal(pid: Int, signal: String) {
        if (pid <= 0) return
        try {
            ProcessBuilder("/system/bin/kill", signal, pid.toString())
                .redirectErrorStream(true)
                .start()
                .waitFor(2, java.util.concurrent.TimeUnit.SECONDS)
        } catch (_: Exception) {
            // Best effort: process may already be gone.
        }
    }

    // ------------------------------------------------------------------ helpers

    private fun copyAsset(name: String, out: File) {
        if (out.exists() && out.length() > 0) return
        copyAssetAlways(name, out)
    }

    private fun copyAssetAlways(name: String, out: File) {
        out.parentFile?.mkdirs()
        assets.open(name).use { input ->
            out.outputStream().use { output -> input.copyTo(output, 1 shl 16) }
        }
    }

    private fun tailOf(file: File, lines: Int): String = try {
        file.readLines().takeLast(lines).joinToString("\n")
    } catch (_: Exception) {
        ""
    }

    // ------------------------------------------------------------ notifications

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.channel_name),
                NotificationManager.IMPORTANCE_LOW
            )
            channel.description = getString(R.string.channel_description)
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(channel)
        }
    }

    private fun notify(title: String, text: String) {
        try {
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager)
                .notify(NOTIF_ID, buildNotification(text, title))
        } catch (e: Exception) {
            AppLog.w(TAG, "notification: ${e.message}")
        }
    }

    private fun buildNotification(text: String, title: String = getString(R.string.notif_title)): Notification {
        // A manifest broadcast is reliable from a notification even when the
        // app is in the background, where starting a service can be refused.
        val stopIntent = Intent(this, StopReceiver::class.java).setAction(StopReceiver.ACTION_STOP)
        val stopPending = PendingIntent.getBroadcast(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val openIntent = Intent(this, Class.forName("org.nanomuse.alpine.ui.DesktopActivity"))
        val openPending = PendingIntent.getActivity(
            this,
            2,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_menu_manage)
            .setContentIntent(openPending)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, getString(R.string.notif_stop), stopPending).build())
            .build()
    }

    companion object {
        private const val TAG = "DesktopService"
        const val ACTION_START = "org.nanomuse.alpine.START"
        const val ACTION_RESTART = "org.nanomuse.alpine.RESTART"
        const val ACTION_STOP = "org.nanomuse.alpine.STOP"
        const val EXTRA_DISTRO_ID = "distro_id"
        const val CHANNEL_ID = "linux-desktop"
        const val NOTIF_ID = 42

        @Volatile
        var isServiceAlive: Boolean = false
            private set

        fun start(context: Context, intent: Intent) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        /**
         * Stops the session synchronously at the Android service level.
         *
         * [Context.stopService] is exempt from the background-start rules that
         * can otherwise make a "stop" button silently do nothing, and it always
         * reaches [onDestroy] where the process tree is reaped.
         */
        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, DesktopService::class.java))
            } catch (_: Exception) {
                // Service already stopped.
            }
        }

        /** Called by the UI when it has already ended the session state. */
        fun markStopped() {
            isServiceAlive = false
        }
    }
}
