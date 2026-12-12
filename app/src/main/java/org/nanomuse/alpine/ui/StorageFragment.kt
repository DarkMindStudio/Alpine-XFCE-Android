package org.nanomuse.alpine.ui

import android.os.Bundle
import android.text.SpannableStringBuilder
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.nanomuse.alpine.R
import org.nanomuse.alpine.distro.DistroManager
import org.nanomuse.alpine.distro.DistroState

class StorageFragment : Fragment(R.layout.fragment_storage) {

    private lateinit var manager: DistroManager

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        manager = DistroManager.get(requireContext())

        view.findViewById<MaterialButton>(R.id.btnCleanup).setOnClickListener {
            val spec = manager.primaryDistroOrNull() ?: return@setOnClickListener
            manager.repository.clearPartial(spec.id)
            manager.repository.clearStaging(spec.id)
            if (!manager.repository.isInstalled(spec.id)) {
                manager.repository.clearArchive(spec.id)
            }
            Toast.makeText(requireContext(), R.string.storage_cleanup_done, Toast.LENGTH_SHORT).show()
            refresh()
        }

        view.findViewById<MaterialButton>(R.id.btnUninstall).setOnClickListener {
            val spec = manager.primaryDistroOrNull() ?: return@setOnClickListener
            if (!manager.repository.isInstalled(spec.id) && manager.repository.archiveFile(spec.id).length() == 0L) {
                Toast.makeText(requireContext(), "چیزی برای حذف وجود ندارد.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.storage_uninstall_title)
                .setMessage(R.string.storage_uninstall_message)
                .setNegativeButton(R.string.dialog_cancel, null)
                .setPositiveButton(R.string.action_uninstall) { _, _ ->
                    if (manager.uninstall(spec.id)) {
                        Toast.makeText(requireContext(), "توزیع حذف شد.", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(requireContext(), "حذف توزیع ممکن نشد.", Toast.LENGTH_LONG).show()
                    }
                    refresh()
                }
                .show()
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        val view = view ?: return
        val spec = manager.primaryDistroOrNull()
        if (spec == null) {
            view.findViewById<TextView>(R.id.tvSpaceHint).text =
                "هیچ توزیع سازگاری با معماری این گوشی در فهرست نیست."
            view.findViewById<MaterialButton>(R.id.btnUninstall).isEnabled = false
            return
        }
        val report = manager.storage.report(spec)

        view.findViewById<TextView>(R.id.tvFree).text = UiKit.humanBytes(report.freeBytes)
        view.findViewById<TextView>(R.id.tvDownload).text =
            UiKit.humanBytes(report.downloadBytes) + " (" + getString(R.string.label_estimated) + ")"
        view.findViewById<TextView>(R.id.tvInstalled).text = if (report.installedBytes > 0) {
            UiKit.humanBytes(report.installedBytes) + " (" + getString(R.string.label_measured) + ")"
        } else {
            getString(R.string.label_no_data)
        }
        view.findViewById<TextView>(R.id.tvTemp).text = UiKit.humanBytes(report.temporaryBytes)
        view.findViewById<TextView>(R.id.tvTotal).text = UiKit.humanBytes(manager.storage.appPrivateBytes())

        val hint = SpannableStringBuilder()
        hint.append(
            if (report.hasEnoughSpace) getString(R.string.storage_sufficient)
            else getString(R.string.storage_insufficient)
        )
        hint.append("\n")
        hint.append("برای نصب به حداقل ")
        hint.append(UiKit.humanBytes(spec.minResources.storageBytes))
        hint.append(" فضای آزاد نیاز است.")
        view.findViewById<TextView>(R.id.tvSpaceHint).text = hint

        val installed = manager.repository.isInstalled(spec.id)
        val status = manager.status(spec.id)
        view.findViewById<MaterialButton>(R.id.btnUninstall).isEnabled =
            installed || status.state == DistroState.DOWNLOADED || status.state == DistroState.FAILED
    }
}
