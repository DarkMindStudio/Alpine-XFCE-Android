package org.nanomuse.alpine.distro

import android.content.Context
import org.json.JSONObject
import org.nanomuse.alpine.core.AppError

/**
 * Validated, read-only distribution catalog.
 *
 * Release policy: exactly one verified distribution (Alpine XFCE) may be
 * enabled. A future distribution can only become enabled after its RootFS,
 * checksum, launch profile and architecture have been verified — at that point
 * [ALLOWED_ENABLED_IDS] is intentionally extended in code review.
 */
class DistroCatalog(val distros: List<DistroSpec>) {

    private val byId: Map<String, DistroSpec> = distros.associateBy { it.id }

    fun enabledDistros(): List<DistroSpec> = distros.filter { it.enabled }

    fun find(id: String): DistroSpec? = byId[id]

    companion object {
        const val SCHEMA_VERSION = 1
        val ALLOWED_ENABLED_IDS = setOf("alpine-xfce", "debian-12")
        private const val ASSET_PATH = "catalog/distros.json"

        fun parse(json: String): DistroCatalog {
            val root = try {
                JSONObject(json)
            } catch (e: Exception) {
                throw AppError.Catalog("فایل فهرست توزیع‌ها قابل خواندن نیست.")
            }

            val schema = root.optInt("schemaVersion", -1)
            if (schema != SCHEMA_VERSION) {
                throw AppError.Catalog("نسخه ساختار فهرست پشتیبانی نمی‌شود: $schema")
            }

            val array = root.optJSONArray("distros")
                ?: throw AppError.Catalog("بخش distros در فهرست توزیع‌ها وجود ندارد.")
            if (array.length() == 0) {
                throw AppError.Catalog("فهرست توزیع‌ها خالی است.")
            }

            val result = ArrayList<DistroSpec>(array.length())
            val seen = HashSet<String>()

            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index)
                    ?: throw AppError.Catalog("ورودی شماره ${index + 1} در فهرست معتبر نیست.")
                val distro = DistroSpec.fromJson(item)
                val errors = distro.validationErrors()
                if (errors.isNotEmpty()) {
                    throw AppError.Catalog(
                        "توزیع «${distro.id.ifBlank { "#${index + 1}" }}» معتبر نیست: " + errors.joinToString(" ")
                    )
                }
                if (!seen.add(distro.id)) {
                    throw AppError.Catalog("شناسه توزیع تکراری است: ${distro.id}")
                }
                result.add(distro)
            }

            val enabled = result.filter { it.enabled }
            if (enabled.isEmpty()) {
                throw AppError.Catalog("هیچ توزیع فعالی برای نصب وجود ندارد.")
            }
            val unverified = enabled.map { it.id }.filterNot { it in ALLOWED_ENABLED_IDS }
            if (unverified.isNotEmpty()) {
                throw AppError.Catalog(
                    "توزیع‌های فعال تأییدنشده در این نسخه: " + unverified.joinToString(", ")
                )
            }

            return DistroCatalog(result)
        }

        fun loadFromAssets(context: Context): DistroCatalog {
            val json = try {
                context.assets.open(ASSET_PATH).bufferedReader().use { it.readText() }
            } catch (e: Exception) {
                throw AppError.Catalog("فهرست توزیع‌ها داخل برنامه پیدا نشد.")
            }
            return parse(json)
        }
    }
}
