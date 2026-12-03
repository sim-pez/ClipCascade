// android\app\src\main\java\com\clipcascade\OtpNotificationListener.kt
package com.clipcascade

import android.app.Notification
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log

/**
 * Optional: active only if the user grants notification access.
 * Looks for a one-time code in each new notification and copies it to the clipboard.
 * Nothing is stored or sent from here (the normal sync then handles the copy).
 */
class OtpNotificationListener : NotificationListenerService() {
    private var lastCode: String? = null
    private var lastTime = 0L

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        if (sbn.packageName == packageName) return
        try {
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
            Log.i("OtpListener", "Copied one-time code (${code.length} digits)")
        } catch (e: Exception) {
            Log.e("OtpListener", "Could not read notification", e)
        }
    }
}
