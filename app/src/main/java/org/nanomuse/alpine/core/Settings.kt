package org.nanomuse.alpine.core

import android.content.Context

/** Mouse control modes required by the product specification. */
enum class MouseMode(val key: String, val titleFa: String, val descriptionFa: String) {
    TOUCHPAD("touchpad", "تاچ‌پد مجازی", "حرکت نسبی نشانگر با کشیدن انگشت روی صفحه"),
    DIRECT("direct", "لمس مستقیم", "لمس مستقیم دسکتاپ؛ هر لمس یک کلیک در همان نقطه"),
    PHYSICAL("physical", "ماوس فیزیکی", "ماوس USB یا بلوتوث با کلیک چپ، راست و اسکرول");

    companion object {
        fun from(value: String?): MouseMode =
            entries.firstOrNull { it.key == value } ?: TOUCHPAD
    }
}

/** User settings. Persisted by the platform, never hardcoded in the UI. */
class AppSettings(context: Context) {

    private val prefs = context.getSharedPreferences("linux_manager", Context.MODE_PRIVATE)

    var mouseMode: MouseMode
        get() = MouseMode.from(prefs.getString(KEY_MOUSE_MODE, MouseMode.TOUCHPAD.key))
        set(value) = prefs.edit().putString(KEY_MOUSE_MODE, value.key).apply()

    /** Pointer sensitivity, 20..200 (percent). */
    var sensitivity: Int
        get() = prefs.getInt(KEY_SENSITIVITY, 100).coerceIn(20, 200)
        set(value) = prefs.edit().putInt(KEY_SENSITIVITY, value.coerceIn(20, 200)).apply()

    var onboardingFinished: Boolean
        get() = prefs.getBoolean(KEY_ONBOARDING, false)
        set(value) = prefs.edit().putBoolean(KEY_ONBOARDING, value).apply()

    var lastDistroId: String?
        get() = prefs.getString(KEY_LAST_DISTRO, null)
        set(value) = prefs.edit().putString(KEY_LAST_DISTRO, value).apply()

    /**
     * Light mode keeps weak phones usable: a smaller VNC framebuffer, 16-bit
     * colour, no window compositing and no panel animations. Enabled by
     * default because a 1080x2400 desktop is too heavy for many devices.
     */
    var lightMode: Boolean
        get() = prefs.getBoolean(KEY_LIGHT_MODE, true)
        set(value) = prefs.edit().putBoolean(KEY_LIGHT_MODE, value).apply()

    private companion object {
        const val KEY_MOUSE_MODE = "mouse_mode"
        const val KEY_SENSITIVITY = "sensitivity"
        const val KEY_ONBOARDING = "onboarding_finished"
        const val KEY_LAST_DISTRO = "last_distro"
        const val KEY_LIGHT_MODE = "light_mode"
    }
}
