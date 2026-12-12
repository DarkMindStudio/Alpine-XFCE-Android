package org.nanomuse.alpine.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.google.android.material.bottomnavigation.BottomNavigationView
import org.nanomuse.alpine.R
import org.nanomuse.alpine.core.AppLog

class MainActivity : BaseActivity() {

    private lateinit var nav: BottomNavigationView

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* optional */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        AppLog.init(filesDir)
        requestNotificationPermission()

        nav = findViewById(R.id.nav)
        nav.setOnItemSelectedListener { item ->
            showTab(item.itemId)
            true
        }

        val initial = savedInstanceState?.getInt(KEY_TAB) ?: R.id.tab_home
        nav.selectedItemId = initial
        showTab(initial)

        val settings = org.nanomuse.alpine.distro.DistroManager.get(this).settings
        if (!settings.onboardingFinished && savedInstanceState == null) {
            OnboardingActivity.open(this)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt(KEY_TAB, nav.selectedItemId)
        super.onSaveInstanceState(outState)
    }

    fun selectTab(itemId: Int) {
        nav.selectedItemId = itemId
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun showTab(itemId: Int) {
        val tag = when (itemId) {
            R.id.tab_distros -> TAG_DISTROS
            R.id.tab_storage -> TAG_STORAGE
            R.id.tab_settings -> TAG_SETTINGS
            else -> TAG_HOME
        }
        val fragmentManager = supportFragmentManager
        val transaction = fragmentManager.beginTransaction()
            .setReorderingAllowed(true)
            .setCustomAnimations(android.R.anim.fade_in, android.R.anim.fade_out)
        fragmentManager.fragments.forEach { fragment ->
            if (fragment.tag != tag) transaction.hide(fragment)
        }
        val existing = fragmentManager.findFragmentByTag(tag)
        if (existing == null) {
            val fragment: Fragment = when (tag) {
                TAG_DISTROS -> DistrosFragment()
                TAG_STORAGE -> StorageFragment()
                TAG_SETTINGS -> SettingsFragment()
                else -> HomeFragment()
            }
            transaction.add(R.id.container, fragment, tag)
        } else {
            transaction.show(existing)
        }
        transaction.commit()
    }

    private companion object {
        const val KEY_TAB = "selected_tab"
        const val TAG_HOME = "home"
        const val TAG_DISTROS = "distros"
        const val TAG_STORAGE = "storage"
        const val TAG_SETTINGS = "settings"
    }
}
