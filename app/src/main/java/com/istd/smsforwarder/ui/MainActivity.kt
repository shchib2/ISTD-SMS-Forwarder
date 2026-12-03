package com.istd.smsforwarder.ui

import android.Manifest
import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.istd.smsforwarder.R
import com.istd.smsforwarder.auto.AutoSendService
import com.istd.smsforwarder.util.AppPrefs
import com.istd.smsforwarder.data.AppDatabase
import com.istd.smsforwarder.data.SmsMessageEntity
import com.istd.smsforwarder.databinding.ActivityMainBinding
import com.istd.smsforwarder.util.Formats
import com.istd.smsforwarder.util.MonitoringState
import com.istd.smsforwarder.util.NotificationHelper
import com.istd.smsforwarder.util.PermissionUtils
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var b: ActivityMainBinding
    private val dao by lazy { AppDatabase.get(this).smsDao() }

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            val smsDenied = result[Manifest.permission.RECEIVE_SMS] == false
            if (smsDenied && !shouldShowRequestPermissionRationale(Manifest.permission.RECEIVE_SMS)) {
                showOpenSettingsDialog()
            }
            refreshStatus()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)

        b.btnToggle.setOnClickListener {
            val nowEnabled = !MonitoringState.isEnabled(this)
            MonitoringState.setEnabled(this, nowEnabled)
            if (nowEnabled) requestMissingPermissions()
            refreshStatus()
        }
        b.btnPermissions.setOnClickListener { requestMissingPermissions() }
        b.btnHistory.setOnClickListener { startActivity(Intent(this, HistoryActivity::class.java)) }
        b.btnSettings.setOnClickListener { startActivity(Intent(this, SettingsActivity::class.java)) }
        b.btnBattery.setOnClickListener { PermissionUtils.openBatterySettings(this) }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    dao.observeCount().collect {
                        b.tvCount.text = getString(R.string.saved_count, it, AppDatabase.MAX_MESSAGES)
                    }
                }
                launch { dao.observeNewest().collect { showLatest(it) } }
            }
        }

        if (savedInstanceState == null && MonitoringState.isEnabled(this) &&
            PermissionUtils.missingPermissions(this).isNotEmpty()
        ) {
            requestMissingPermissions()
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    private fun requestMissingPermissions() {
        val missing = PermissionUtils.missingPermissions(this)
        if (missing.isNotEmpty()) permissionLauncher.launch(missing.toTypedArray())
    }

    private fun refreshStatus() {
        val enabled = MonitoringState.isEnabled(this)
        val hasSms = PermissionUtils.hasSmsPermission(this)
        val notifOk = NotificationHelper.canPost(this)
        val batteryOk = PermissionUtils.isIgnoringBatteryOptimizations(this)

        val (textRes, colorRes) = when {
            !enabled -> R.string.status_stopped to R.color.status_off
            !hasSms -> R.string.status_need_permission to R.color.status_warn
            else -> R.string.status_running to R.color.status_on
        }
        b.tvStatus.setText(textRes)
        b.tvStatus.setTextColor(ContextCompat.getColor(this, colorRes))
        b.btnToggle.setText(if (enabled) R.string.btn_stop else R.string.btn_start)

        b.btnPermissions.visibility =
            if (PermissionUtils.missingPermissions(this).isNotEmpty()) View.VISIBLE else View.GONE
        b.tvNotifWarning.visibility = if (notifOk) View.GONE else View.VISIBLE
        val prefs = AppPrefs(this)
        val autoOk = AutoSendService.isEnabledInSettings(this)
        when {
            !prefs.autoSendEnabled -> {
                b.tvAutoSend.setText(R.string.main_auto_off)
                b.tvAutoSend.setTextColor(ContextCompat.getColor(this, R.color.status_off))
            }
            autoOk -> {
                b.tvAutoSend.text = getString(R.string.main_auto_on, prefs.targetGroupName)
                b.tvAutoSend.setTextColor(ContextCompat.getColor(this, R.color.status_on))
            }
            else -> {
                b.tvAutoSend.setText(R.string.main_auto_broken)
                b.tvAutoSend.setTextColor(ContextCompat.getColor(this, R.color.status_warn))
            }
        }
        b.tvBattery.setText(if (batteryOk) R.string.battery_ok else R.string.battery_restricted)
        b.tvBattery.setTextColor(
            ContextCompat.getColor(this, if (batteryOk) R.color.status_on else R.color.status_warn)
        )
    }

    private fun showLatest(msg: SmsMessageEntity?) {
        if (msg == null) {
            b.tvLastMeta.text = ""
            b.tvLastBody.setText(R.string.no_messages_yet)
        } else {
            b.tvLastMeta.text = getString(R.string.meta_format, msg.sender, Formats.dateTime(msg.receivedAt))
            b.tvLastBody.text = msg.body
        }
    }

    private fun showOpenSettingsDialog() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.perm_denied_title)
            .setMessage(R.string.perm_denied_msg)
            .setPositiveButton(R.string.open_settings) { _, _ -> PermissionUtils.openAppDetails(this) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }
}
