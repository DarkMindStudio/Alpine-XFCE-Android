package org.nanomuse.alpine.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.RadioGroup
import android.widget.TextView
import androidx.fragment.app.Fragment
import com.google.android.material.button.MaterialButton
import com.google.android.material.slider.Slider
import com.google.android.material.switchmaterial.SwitchMaterial
import org.nanomuse.alpine.R
import org.nanomuse.alpine.core.MouseMode
import org.nanomuse.alpine.distro.DistroManager

class SettingsFragment : Fragment(R.layout.fragment_settings) {

    private lateinit var manager: DistroManager

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        manager = DistroManager.get(requireContext())
        val settings = manager.settings

        val group = view.findViewById<RadioGroup>(R.id.groupMouse)
        val slider = view.findViewById<Slider>(R.id.sliderSensitivity)
        val label = view.findViewById<TextView>(R.id.tvSensitivity)

        val checked = when (settings.mouseMode) {
            MouseMode.TOUCHPAD -> R.id.radioTouchpad
            MouseMode.DIRECT -> R.id.radioDirect
            MouseMode.PHYSICAL -> R.id.radioPhysical
        }
        group.check(checked)
        group.setOnCheckedChangeListener { _, id ->
            settings.mouseMode = when (id) {
                R.id.radioDirect -> MouseMode.DIRECT
                R.id.radioPhysical -> MouseMode.PHYSICAL
                else -> MouseMode.TOUCHPAD
            }
        }

        slider.value = settings.sensitivity.toFloat()
        label.text = getString(R.string.settings_sensitivity) + " — " +
            getString(R.string.settings_sensitivity_value, settings.sensitivity)
        slider.addOnChangeListener { _, value, fromUser ->
            if (fromUser) {
                settings.sensitivity = value.toInt()
                label.text = getString(R.string.settings_sensitivity) + " — " +
                    getString(R.string.settings_sensitivity_value, settings.sensitivity)
            }
        }

        view.findViewById<SwitchMaterial>(R.id.switchLightMode).apply {
            isChecked = settings.lightMode
            setOnCheckedChangeListener { _, checked -> settings.lightMode = checked }
        }

        view.findViewById<MaterialButton>(R.id.btnOnboarding).setOnClickListener {
            OnboardingActivity.open(requireContext(), replay = true)
        }
        view.findViewById<MaterialButton>(R.id.btnHelp).setOnClickListener {
            startActivity(Intent(requireContext(), HelpActivity::class.java))
        }
        view.findViewById<MaterialButton>(R.id.btnAbout).setOnClickListener {
            startActivity(Intent(requireContext(), AboutActivity::class.java))
        }
    }
}
