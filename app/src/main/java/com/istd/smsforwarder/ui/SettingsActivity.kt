package com.istd.smsforwarder.ui

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.istd.smsforwarder.BuildConfig
import com.istd.smsforwarder.R
import com.istd.smsforwarder.auto.AutoSendService
import com.istd.smsforwarder.data.AppDatabase
import com.istd.smsforwarder.data.AutoStatus
import com.istd.smsforwarder.data.SmsMessageEntity
import com.istd.smsforwarder.databinding.ActivitySettingsBinding
import com.istd.smsforwarder.sms.AssembledSms
import com.istd.smsforwarder.sms.SmsAssembler
import com.istd.smsforwarder.util.AppPrefs
import com.istd.smsforwarder.util.MonitoringState
import com.istd.smsforwarder.util.PermissionUtils
import com.istd.smsforwarder.util.ShareHelper
import kotlinx.coroutines.launch

class SettingsActivity : AppCompatActivity() {

    private lateinit var b: ActivitySettingsBinding
    private lateinit var prefs: AppPrefs

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(b.root)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        prefs = AppPrefs(this)

        b.swMonitoring.isChecked = prefs.monitoringEnabled
        b.swMonitoring.setOnCheckedChangeListener { _, checked -> MonitoringState.setEnabled(this, checked) }

        b.swShowContent.isChecked = prefs.showContentInNotification
        b.swShowContent.setOnCheckedChangeListener { _, checked -> prefs.showContentInNotification = checked }

        b.swDirectWhatsApp.isChecked = prefs.openWhatsAppDirectly
        b.swDirectWhatsApp.setOnCheckedChangeListener { _, checked -> prefs.openWhatsAppDirectly = checked }

        b.etGroupName.setText(prefs.targetGroupName)
        b.etGroupName.doAfterTextChanged { prefs.targetGroupName = it?.toString().orEmpty() }

        b.swAutoSend.isChecked = prefs.autoSendEnabled
        b.swAutoSend.setOnCheckedChangeListener { button, checked ->
            if (checked && prefs.targetGroupName.isBlank()) {
                Toast.makeText(this, R.string.need_group_name, Toast.LENGTH_LONG).show()
                button.isChecked = false
                return@setOnCheckedChangeListener
            }
            prefs.autoSendEnabled = checked
            if (checked && !AutoSendService.isEnabledInSettings(this)) openAccessibilitySettings()
        }

        b.btnA11ySettings.setOnClickListener { openAccessibilitySettings() }
        b.btnTestAuto.setOnClickListener { runTest() }
        b.btnCopyDiag.setOnClickListener {
            val f = java.io.File(filesDir, AutoSendService.DIAG_FILE)
            if (f.exists()) {
                ShareHelper.copy(this, f.readText())
                Toast.makeText(this, R.string.diag_copied, Toast.LENGTH_LONG).show()
            } else {
                Toast.makeText(this, R.string.diag_empty, Toast.LENGTH_LONG).show()
            }
        }

        b.btnNotifSettings.setOnClickListener { PermissionUtils.openNotificationSettings(this) }
        b.btnBatterySettings.setOnClickListener { PermissionUtils.openBatterySettings(this) }
        b.btnAppInfo.setOnClickListener { PermissionUtils.openAppDetails(this) }

        b.tvVersion.text = getString(R.string.version_format, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)
    }

    override fun onResume() {
        super.onResume()
        b.swMonitoring.isChecked = MonitoringState.isEnabled(this)
        val on = AutoSendService.isEnabledInSettings(this)
        b.tvAutoService.setText(if (on) R.string.auto_service_on else R.string.auto_service_off)
        b.tvAutoService.setTextColor(
            ContextCompat.getColor(this, if (on) R.color.status_on else R.color.status_warn)
        )
    }

    private fun openAccessibilitySettings() {
        try {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        } catch (_: Exception) {
            PermissionUtils.openAppDetails(this)
        }
    }

    /** Queues a clearly-labelled test message so the user can check the whole flow. */
    private fun runTest() {
        if (prefs.targetGroupName.isBlank()) {
            Toast.makeText(this, R.string.need_group_name, Toast.LENGTH_LONG).show(); return
        }
        if (!AutoSendService.isRunning()) {
            Toast.makeText(this, R.string.need_a11y, Toast.LENGTH_LONG).show()
            openAccessibilitySettings(); return
        }
        prefs.autoSendEnabled = true
        b.swAutoSend.isChecked = true
        val now = System.currentTimeMillis()
        val sms = AssembledSms(getString(R.string.test_auto_sender), getString(R.string.test_auto_body), now)
        lifecycleScope.launch {
            val dao = AppDatabase.get(this@SettingsActivity).smsDao()
            val id = dao.insertAndTrim(
                SmsMessageEntity(
                    sender = sms.sender, body = sms.body, sentAt = now, receivedAt = now,
                    dedupKey = SmsAssembler.dedupKey(sms), autoStatus = AutoStatus.PENDING
                ),
                AppDatabase.MAX_MESSAGES
            )
            if (id > 0) {
                Toast.makeText(this@SettingsActivity, R.string.test_auto_started, Toast.LENGTH_LONG).show()
                AutoSendService.trigger()
            }
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        finish(); return true
    }
}
