package org.nanomuse.alpine.distro

import org.json.JSONObject
import java.net.URI

data class RootFsSpec(
    val url: String,
    val sha256: String,
    val downloadBytes: Long,
    val installedBytes: Long?,
    val format: String,
    val supportsRange: Boolean,
    val stripComponents: Int = 0
)

data class DesktopProfile(
    val kind: String,
    val vnc: Boolean,
    val resolution: String
)

data class LaunchProfile(
    val workDir: String,
    val startCommand: String,
    val env: Map<String, String>,
    val binds: List<String>,
    val geometry: String,
    val dpi: String
)

data class MinResources(
    val storageBytes: Long,
    val memoryBytes: Long
)

/**
 * Immutable description of one Linux distribution.
 * Nothing here is hardcoded in application logic: all values come from the
 * validated catalog so future distributions only need new metadata.
 */
data class DistroSpec(
    val id: String,
    val name: String,
    val description: String,
    val version: String,
    val architectures: List<String>,
    val rootfs: RootFsSpec,
    val desktop: DesktopProfile,
    val launch: LaunchProfile,
    val minResources: MinResources,
    val enabled: Boolean
) {
    fun validationErrors(): List<String> {
        val errors = ArrayList<String>()
        if (!ID_REGEX.matches(id)) errors.add("شناسه نامعتبر است؛ فقط حروف کوچک انگلیسی، رقم و خط تیره مجاز است.")
        if (name.isBlank()) errors.add("نام توزیع خالی است.")
        if (description.trim().length < 10) errors.add("توضیحات توزیع کوتاه است.")
        if (version.isBlank()) errors.add("نسخه توزیع مشخص نیست.")
        if (architectures.isEmpty()) errors.add("معماری پشتیبانی‌شده مشخص نیست.")
        architectures.filterNot { it in SUPPORTED_ARCHITECTURES }.forEach {
            errors.add("معماری «$it» در این نسخه از برنامه پشتیبانی نمی‌شود.")
        }
        if (!rootfs.url.startsWith("https://")) errors.add("آدرس دانلود باید HTTPS باشد.")
        else {
            val host = try {
                URI(rootfs.url).host
            } catch (_: Exception) {
                null
            }
            if (host.isNullOrBlank()) errors.add("آدرس دانلود معتبر نیست.")
        }
        if (!rootfs.sha256.matches(SHA256_REGEX)) errors.add("قالب SHA256 معتبر نیست.")
        if (rootfs.downloadBytes <= 0) errors.add("حجم دانلود مشخص نیست.")
        rootfs.installedBytes?.let { if (it <= 0) errors.add("حجم نصب‌شده معتبر نیست.") }
        if (rootfs.format !in SUPPORTED_FORMATS) errors.add("فرمت آرشیو «${rootfs.format}» پشتیبانی نمی‌شود.")
        if (rootfs.stripComponents !in 0..2) errors.add("تعداد لایه‌های حذف‌شده از مسیر آرشیو معتبر نیست.")
        if (desktop.kind !in SUPPORTED_DESKTOPS) errors.add("محیط دسکتاپ «${desktop.kind}» پشتیبانی نمی‌شود.")
        if (!launch.workDir.startsWith("/")) errors.add("مسیر کاری اجرای توزیع معتبر نیست.")
        if (!launch.startCommand.startsWith("/")) errors.add("دستور اجرای توزیع باید مسیر مطلق باشد.")
        if (launch.geometry.isBlank() || launch.dpi.isBlank()) errors.add("تنظیمات نمایش دسکتاپ کامل نیست.")
        if (minResources.storageBytes <= 0) errors.add("حداقل فضای ذخیره‌سازی مشخص نیست.")
        if (minResources.memoryBytes <= 0) errors.add("حداقل حافظه مشخص نیست.")
        if (minResources.storageBytes < rootfs.downloadBytes) errors.add("حداقل فضا از حجم دانلود کمتر است.")
        return errors
    }

    fun isValid(): Boolean = validationErrors().isEmpty()

    companion object {
        private val ID_REGEX = Regex("^[a-z0-9][a-z0-9-]{1,31}$")
        private val SHA256_REGEX = Regex("^[a-fA-F0-9]{64}$")
        val SUPPORTED_ARCHITECTURES = setOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
        val SUPPORTED_FORMATS = setOf("tar.gz", "tar", "tar.xz")
        val SUPPORTED_DESKTOPS = setOf("xfce", "lxde", "icewm", "console")

        fun fromJson(o: JSONObject): DistroSpec {
            val rootfs = o.optJSONObject("rootfs") ?: JSONObject()
            val desktop = o.optJSONObject("desktop") ?: JSONObject()
            val launch = o.optJSONObject("launch") ?: JSONObject()
            val min = o.optJSONObject("minResources") ?: JSONObject()

            val arch = o.optJSONArray("architectures")
            val architectures = if (arch == null) emptyList() else List(arch.length()) { arch.optString(it) }

            val envJson = launch.optJSONObject("env")
            val env = LinkedHashMap<String, String>()
            if (envJson != null) {
                for (key in envJson.keys()) env[key] = envJson.optString(key)
            }
            val bindsArr = launch.optJSONArray("binds")
            val binds = if (bindsArr == null) emptyList() else List(bindsArr.length()) { bindsArr.optString(it) }

            return DistroSpec(
                id = o.optString("id"),
                name = o.optString("name"),
                description = o.optString("description"),
                version = o.optString("version"),
                architectures = architectures,
                rootfs = RootFsSpec(
                    url = rootfs.optString("url"),
                    sha256 = rootfs.optString("sha256"),
                    downloadBytes = rootfs.optLong("downloadBytes", 0L),
                    installedBytes = if (rootfs.has("installedBytes") && !rootfs.isNull("installedBytes")) {
                        rootfs.optLong("installedBytes")
                    } else {
                        null
                    },
                    format = rootfs.optString("format"),
                    supportsRange = rootfs.optBoolean("supportsRange", true),
                    stripComponents = rootfs.optInt("stripComponents", 0)
                ),
                desktop = DesktopProfile(
                    kind = desktop.optString("kind"),
                    vnc = desktop.optBoolean("vnc", false),
                    resolution = desktop.optString("resolution")
                ),
                launch = LaunchProfile(
                    workDir = launch.optString("workDir"),
                    startCommand = launch.optString("startCommand"),
                    env = env,
                    binds = binds,
                    geometry = launch.optString("geometry"),
                    dpi = launch.optString("dpi")
                ),
                minResources = MinResources(
                    storageBytes = min.optLong("storageBytes", 0L),
                    memoryBytes = min.optLong("memoryBytes", 0L)
                ),
                enabled = o.optBoolean("enabled", false)
            )
        }
    }
}
