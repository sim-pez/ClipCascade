// android\app\src\main\java\com\clipcascade\OtpNotificationListener.kt
package com.clipcascade

import android.app.Notification
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.os.PersistableBundle
import android.provider.Telephony
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log

/**
 * Optional: active only if the user grants notification access.
 * Looks for a one-time code in new SMS notifications and copies it to the clipboard,
 * then hands it to sync directly (with the phone locked the app cannot read it back).
 */
class OtpNotificationListener : NotificationListenerService() {
    companion object {
        @Volatile var connected = false
            private set

        // Android sometimes unbinds the listener (after an update, under memory pressure)
        // and does not bind it again by itself.
        fun rebind(context: Context) {
            try {
                requestRebind(ComponentName(context, OtpNotificationListener::class.java))
            } catch (e: Exception) {
                Log.e("OtpListener", "Could not ask to rebind", e)
            }
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        connected = true
    }

    override fun onListenerDisconnected() {
        connected = false
        super.onListenerDisconnected()
        rebind(this)
    }

    private var lastCode: String? = null
    private var lastTime = 0L

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        try {
            if (sbn.packageName != smsPackage()) return
            val extras = sbn.notification?.extras ?: return
            val text = buildString {
                for (key in listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TEXT,
                    Notification.EXTRA_BIG_TEXT, Notification.EXTRA_SUB_TEXT)) {
                    extras.getCharSequence(key)?.let { append(it).append(' ') }
                }
                extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.forEach { append(it).append(' ') }
            }
            Log.d("OtpListener", "Notification from ${sbn.packageName}, ${text.length} chars")
            val code = OtpExtractor.extract(text) ?: return
            // The same notification is often posted again as it updates.
            val now = System.currentTimeMillis()
            if (code == lastCode && now - lastTime < 30_000L) return
            lastCode = code
            lastTime = now
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = ClipData.newPlainText("OTP", code).apply {
                description.extras = PersistableBundle().apply {
                    putBoolean("android.content.extra.IS_SENSITIVE", true)
                }
            }
            clipboard.setPrimaryClip(clip)
            ClipboardListenerModule.deliverOwnClip(clip)
            Log.i("OtpListener", "Copied one-time code (${code.length} digits)")
        } catch (e: Exception) {
            Log.e("OtpListener", "Could not read notification", e)
        }
    }

    // Only SMS: chat messages often contain "code" or "PIN" next to unrelated numbers.
    private fun smsPackage(): String =
        Telephony.Sms.getDefaultSmsPackage(this) ?: "com.google.android.apps.messaging"
}
