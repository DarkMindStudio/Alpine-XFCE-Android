package org.nanomuse.alpine.ui

import android.content.Context
import android.os.Bundle
import android.view.View
import android.view.inputmethod.InputMethodManager
import androidx.annotation.ColorRes
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import org.nanomuse.alpine.R
import org.nanomuse.alpine.core.Space
import org.nanomuse.alpine.distro.DistroSpec
import org.nanomuse.alpine.distro.DistroState
import java.util.Locale

/** Every activity is forced to Persian + RTL, independent of the device locale. */
open class BaseActivity : AppCompatActivity() {

    override fun attachBaseContext(newBase: Context) {
        val configuration = android.content.res.Configuration(newBase.resources.configuration)
        val locale = Locale("fa", "IR")
        Locale.setDefault(locale)
        configuration.setLocale(locale)
        configuration.setLayoutDirection(locale)
        super.attachBaseContext(newBase.createConfigurationContext(configuration))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.layoutDirection = View.LAYOUT_DIRECTION_RTL
    }

    protected fun hideKeyboard() {
        val input = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        currentFocus?.let { input.hideSoftInputFromWindow(it.windowToken, 0) }
    }
}

object UiKit {

    fun stateLabel(context: Context, state: DistroState): String = context.getString(
        when (state) {
            DistroState.NOT_INSTALLED -> R.string.state_not_installed
            DistroState.DOWNLOADING -> R.string.state_downloading
            DistroState.DOWNLOADED -> R.string.state_downloaded
            DistroState.INSTALLING -> R.string.state_installing
            DistroState.INSTALLED -> R.string.state_installed
            DistroState.STARTING -> R.string.state_starting
            DistroState.RUNNING -> R.string.state_running
            DistroState.STOPPING -> R.string.state_stopping
            DistroState.STOPPED -> R.string.state_stopped
            DistroState.FAILED -> R.string.state_failed
        }
    )

    @ColorRes
    fun stateColor(state: DistroState): Int = when (state) {
        DistroState.RUNNING -> R.color.accent
        DistroState.INSTALLED, DistroState.STOPPED -> R.color.brand
        DistroState.DOWNLOADING, DistroState.INSTALLING, DistroState.STARTING, DistroState.STOPPING -> R.color.warn
        DistroState.FAILED -> R.color.danger
        else -> R.color.text_secondary
    }

    /** Persian digits for user-facing numbers; technical strings stay ASCII. */
    fun faNumbers(text: String): String {
        val builder = StringBuilder(text.length)
        for (character in text) {
            builder.append(
                when (character) {
                    '0' -> '۰'; '1' -> '۱'; '2' -> '۲'; '3' -> '۳'; '4' -> '۴'
                    '5' -> '۵'; '6' -> '۶'; '7' -> '۷'; '8' -> '۸'; '9' -> '۹'
                    else -> character
                }
            )
        }
        return builder.toString()
    }

    fun humanBytes(bytes: Long): String = faNumbers(Space.human(bytes))

    fun etaSeconds(seconds: Long?): String {
        if (seconds == null || seconds <= 0) return ""
        return when {
            seconds < 60 -> faNumbers("$seconds ثانیه")
            seconds < 3600 -> faNumbers("${seconds / 60} دقیقه")
            else -> faNumbers("${seconds / 3600} ساعت و ${(seconds % 3600) / 60} دقیقه")
        }
    }

    /** Human name of the graphical environment shipped by a distro. */
    fun desktopLabel(spec: DistroSpec): String = when (spec.desktop.kind) {
        "console" -> "ترمینال وب"
        "icewm" -> "IceWM • VNC"
        "lxde" -> "LXDE • VNC"
        else -> "XFCE • VNC"
    }

    @StringRes
    fun stateDetailResource(state: DistroState): Int = when (state) {
        DistroState.NOT_INSTALLED -> R.string.state_not_installed
        DistroState.DOWNLOADING -> R.string.state_downloading
        DistroState.DOWNLOADED -> R.string.state_downloaded
        DistroState.INSTALLING -> R.string.state_installing
        DistroState.INSTALLED -> R.string.state_installed
        DistroState.STARTING -> R.string.state_starting
        DistroState.RUNNING -> R.string.state_running
        DistroState.STOPPING -> R.string.state_stopping
        DistroState.STOPPED -> R.string.state_stopped
        DistroState.FAILED -> R.string.state_failed
    }
}
