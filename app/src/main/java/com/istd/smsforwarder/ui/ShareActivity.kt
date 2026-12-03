package com.istd.smsforwarder.ui

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.istd.smsforwarder.R
import com.istd.smsforwarder.data.AppDatabase
import com.istd.smsforwarder.util.AppPrefs
import com.istd.smsforwarder.util.NotificationHelper
import com.istd.smsforwarder.util.ShareHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Transparent activity started from the notification: opens the share screen, then closes. */
class ShareActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getLongExtra(EXTRA_MESSAGE_ID, -1L)
        if (id <= 0) {
            finish(); return
        }
        lifecycleScope.launch {
            val dao = AppDatabase.get(this@ShareActivity).smsDao()
            val msg = withContext(Dispatchers.IO) { dao.getById(id) }
            NotificationHelper.cancel(this@ShareActivity, id)
            if (msg == null) {
                Toast.makeText(this@ShareActivity, R.string.message_not_found, Toast.LENGTH_LONG).show()
            } else if (ShareHelper.share(this@ShareActivity, msg.body, AppPrefs(this@ShareActivity).openWhatsAppDirectly)) {
                withContext(Dispatchers.IO) { dao.markShared(id, System.currentTimeMillis()) }
            }
            finish()
        }
    }

    companion object {
        const val EXTRA_MESSAGE_ID = "message_id"
    }
}
