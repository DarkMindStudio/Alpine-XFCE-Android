package org.nanomuse.alpine.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import org.nanomuse.alpine.R
import org.nanomuse.alpine.core.AppLog
import org.nanomuse.alpine.distro.DistroManager
import org.nanomuse.alpine.distro.DistroState

class AboutActivity : BaseActivity() {

    private var diagnostics = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_about)
        findViewById<MaterialToolbar>(R.id.toolbar).setNavigationOnClickListener { finish() }

        val packageInfo = packageManager.getPackageInfo(packageName, 0)
        val manager = DistroManager.get(this)
        val spec = manager.primaryDistroOrNull()
        val status = spec?.let { manager.status(it.id) }

        findViewById<TextView>(R.id.tvVersion).text = buildString {
            append("نسخه برنامه: ")
            append(packageInfo.versionName)
            append(" (")
            append(UiKit.faNumbers(packageInfo.longVersionCode.toString()))
            append(")")
        }
        findViewById<TextView>(R.id.tvDevice).text = buildString {
            append(Build.MANUFACTURER.replaceFirstChar { it.uppercase() })
            append(" ")
            append(Build.MODEL)
            append(" • اندروید ")
            append(UiKit.faNumbers(Build.VERSION.RELEASE))
            append(" • ")
            append(Build.SUPPORTED_ABIS.firstOrNull() ?: "نامشخص")
        }
        findViewById<TextView>(R.id.tvSupport).text = if (spec == null || status == null) {
            "هیچ توزیع سازگاری با معماری این گوشی در فهرست نیست."
        } else buildString {
            append("وضعیت توزیع: ")
            append(UiKit.stateLabel(this@AboutActivity, status.state))
            append("\nفضای آزاد: ")
            append(UiKit.humanBytes(manager.storage.report(spec).freeBytes))
        }

        diagnostics = buildString {
            append("app=")
            append(packageInfo.versionName)
            append(" state=")
            append(status?.state?.name ?: "none")
            append(" error=")
            append(status?.errorFa ?: "-")
            append("\n")
            append("device=")
            append(Build.MANUFACTURER)
            append("/")
            append(Build.MODEL)
            append("/android-")
            append(Build.VERSION.SDK_INT)
            append("/")
            append(Build.SUPPORTED_ABIS.firstOrNull() ?: "?")
            append("\n\n")
            append(AppLog.tail(80))
        }
        findViewById<TextView>(R.id.tvLog).text = diagnostics.ifBlank { "گزارشی ثبت نشده است." }

        findViewById<MaterialButton>(R.id.btnCopy).setOnClickListener {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("diagnostics", diagnostics))
            Toast.makeText(this, "گزارش کپی شد.", Toast.LENGTH_SHORT).show()
        }

        if (status?.state == DistroState.FAILED) {
            findViewById<TextView>(R.id.tvSupport).append("\n" + (status.errorFa ?: ""))
        }
    }
}
