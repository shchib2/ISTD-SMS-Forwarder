package com.istd.smsforwarder.util

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import com.istd.smsforwarder.R

/**
 * Official, ban-safe sharing via standard Android ACTION_SEND intents.
 * WhatsApp does NOT allow third-party apps to send silently or to pre-select a
 * group, so the user picks the group and presses Send. The text is passed
 * exactly as received — nothing is added or removed.
 */
object ShareHelper {
    const val WHATSAPP_PACKAGE = "com.whatsapp"

    fun isWhatsAppInstalled(context: Context): Boolean = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageInfo(WHATSAPP_PACKAGE, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(WHATSAPP_PACKAGE, 0)
        }
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    /** @return true if a share screen was opened. */
    fun share(activity: Activity, text: String, preferWhatsApp: Boolean): Boolean {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        if (preferWhatsApp && isWhatsAppInstalled(activity)) {
            try {
                activity.startActivity(Intent(send).setPackage(WHATSAPP_PACKAGE))
                return true
            } catch (_: ActivityNotFoundException) {
                // fall through to the system share sheet
            }
        }
        return try {
            activity.startActivity(Intent.createChooser(send, activity.getString(R.string.share_chooser_title)))
            true
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(activity, R.string.share_failed, Toast.LENGTH_LONG).show()
            false
        }
    }

    fun copy(context: Context, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("ISTD SMS", text))
        // Android 13+ shows its own "copied" confirmation.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Toast.makeText(context, R.string.copied, Toast.LENGTH_SHORT).show()
        }
    }
}
