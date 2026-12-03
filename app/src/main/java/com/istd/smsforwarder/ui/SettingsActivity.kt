package com.istd.smsforwarder.ui

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import com.istd.smsforwarder.BuildConfig
import com.istd.smsforwarder.R
import com.istd.smsforwarder.databinding.ActivitySettingsBinding
import com.istd.smsforwarder.util.AppPrefs
import com.istd.smsforwarder.util.MonitoringState
import com.istd.smsforwarder.util.PermissionUtils

class SettingsActivity : AppCompatActivity() {

    private lateinit var b: ActivitySettingsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(b.root)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        val prefs = AppPrefs(this)

        b.swMonitoring.isChecked = prefs.monitoringEnabled
        b.swMonitoring.setOnCheckedChangeListener { _, checked -> MonitoringState.setEnabled(this, checked) }

        b.swShowContent.isChecked = prefs.showContentInNotification
        b.swShowContent.setOnCheckedChangeListener { _, checked -> prefs.showContentInNotification = checked }

        b.swDirectWhatsApp.isChecked = prefs.openWhatsAppDirectly
        b.swDirectWhatsApp.setOnCheckedChangeListener { _, checked -> prefs.openWhatsAppDirectly = checked }

        b.etGroupName.setText(prefs.targetGroupName)
        b.etGroupName.doAfterTextChanged { prefs.targetGroupName = it?.toString().orEmpty() }

        b.btnNotifSettings.setOnClickListener { PermissionUtils.openNotificationSettings(this) }
        b.btnBatterySettings.setOnClickListener { PermissionUtils.openBatterySettings(this) }
        b.btnAppInfo.setOnClickListener { PermissionUtils.openAppDetails(this) }

        b.tvVersion.text = getString(R.string.version_format, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)
    }

    override fun onResume() {
        super.onResume()
        b.swMonitoring.isChecked = MonitoringState.isEnabled(this)
    }

    override fun onSupportNavigateUp(): Boolean {
        finish(); return true
    }
}
