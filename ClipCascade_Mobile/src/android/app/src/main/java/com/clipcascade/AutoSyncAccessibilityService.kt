// android\app\src\main\java\com\clipcascade\AutoSyncAccessibilityService.kt
package com.clipcascade

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.UserManager
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Optional helper, active only if the user turns it on in Accessibility settings.
 * 1. Restarts sync after a reboot or if the app process died.
 * 2. Accepts the system "log access" dialog, only when it is about this app.
 * It reads nothing else and sends nothing anywhere.
 */
class AutoSyncAccessibilityService : AccessibilityService() {
    companion object {
        private const val TAG = "AutoSyncA11y"
        private const val CHECK_INTERVAL_MS = 60_000L
        // Wait between restart attempts while sync keeps failing (server down,
        // wrong password...), so the app does not jump to the front every minute.
        private val RETRY_GAPS_MS = longArrayOf(0L, 2 * 60_000L, 5 * 60_000L, 15 * 60_000L, 30 * 60_000L)
        // The app UI checks for a live service for ~3.5 s after opening and would
        // stop a run started during that window, so wait for it to finish.
        private const val HEADLESS_DELAY_MS = 10_000L
        private const val RETURN_HOME_AFTER_MS = 3_000L
        // If no log dialog shows up (permission already granted), leave the app anyway.
        private const val LEAVE_APP_AFTER_MS = 30_000L
        private val DIALOG_PACKAGES = setOf(
            "android",
            "com.android.systemui",
            "com.google.android.permissioncontroller",
            "com.android.permissioncontroller",
        )
    }

    private val handler = Handler(Looper.getMainLooper())
    private var lastStartAttempt = 0L
    private var failedAttempts = 0
    private var returnHomeDeadline = 0L

    private val periodicCheck = object : Runnable {
        override fun run() {
            ensureSyncRunning()
            handler.postDelayed(this, CHECK_INTERVAL_MS)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        handler.removeCallbacks(periodicCheck)
        handler.postDelayed(periodicCheck, 5_000L)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun onInterrupt() {}

    // ---- 1. keep sync alive -------------------------------------------------

    private fun ensureSyncRunning() {
        try {
            if (ServiceRunRegistry.currentId() != null) {
                failedAttempts = 0
                lastStartAttempt = 0L
                return
            }
            val user = getSystemService(Context.USER_SERVICE) as UserManager
            if (!user.isUserUnlocked) return
            val now = System.currentTimeMillis()
            val gap = RETRY_GAPS_MS[minOf(failedAttempts, RETRY_GAPS_MS.size - 1)]
            if (now - lastStartAttempt < gap) return
            val bridge = AsyncStorageBridge(applicationContext)
            if (!bridge.isSyncRequested()) {
                failedAttempts = 0
                lastStartAttempt = 0L
                return
            }
            if (bridge.getValue("server_url").isNullOrEmpty()) return
            // Sync is still off after a previous attempt: that attempt failed.
            if (lastStartAttempt != 0L) failedAttempts++
            lastStartAttempt = now

            Log.i(TAG, "Sync is not running, restarting it")
            returnHomeDeadline = now + 60_000L
            startActivity(
                Intent(this, MainActivity::class.java).addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                )
            )
            handler.postDelayed({
                try {
                    startService(
                        Intent(this, HeadlessTaskService::class.java)
                            .putExtra("event", "ACCESSIBILITY_START")
                    )
                } catch (e: Exception) {
                    Log.e(TAG, "Could not start sync", e)
                }
            }, HEADLESS_DELAY_MS)
            handler.postDelayed({
                if (returnHomeDeadline != 0L &&
                    rootInActiveWindow?.packageName?.toString() == packageName) {
                    returnHomeDeadline = 0L
                    performGlobalAction(GLOBAL_ACTION_HOME)
                }
            }, LEAVE_APP_AFTER_MS)
        } catch (e: Exception) {
            Log.e(TAG, "Sync check failed", e)
        }
    }

    // ---- events -------------------------------------------------------------

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        try {
            when (event.eventType) {
                AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                    if (event.packageName?.toString() in DIALOG_PACKAGES) handleLogDialog()
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Event handling failed", e)
        }
    }

    // ---- 2. log access dialog ----------------------------------------------

    private fun handleLogDialog() {
        val root = rootInActiveWindow ?: return
        try {
            if (root.packageName?.toString() !in DIALOG_PACKAGES) return
            val texts = ArrayList<String>()
            collectTexts(root, texts, 0)
            val aboutUs = texts.any { it.contains("ClipCascade", ignoreCase = true) }
            if (!aboutUs) return
            val button = root.findAccessibilityNodeInfosByViewId("android:id/log_access_dialog_allow_button")
                .firstOrNull()
                ?: findNode(root, 0) { it.text?.toString()?.contains("one-time", ignoreCase = true) == true &&
                    it.isClickable }
                ?: return
            // Only accept if the dialog really is the logs one.
            if (texts.none { it.contains("log", ignoreCase = true) }) return
            if (button.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                Log.i(TAG, "Accepted log access dialog")
                if (System.currentTimeMillis() < returnHomeDeadline) {
                    returnHomeDeadline = 0L
                    handler.postDelayed({ performGlobalAction(GLOBAL_ACTION_HOME) }, RETURN_HOME_AFTER_MS)
                }
            }
        } finally {
            root.recycle()
        }
    }

    private fun collectTexts(node: AccessibilityNodeInfo, out: MutableList<String>, depth: Int) {
        if (depth > 12) return
        node.text?.let { out.add(it.toString()) }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collectTexts(child, out, depth + 1)
        }
    }

    private fun findNode(
        node: AccessibilityNodeInfo, depth: Int, match: (AccessibilityNodeInfo) -> Boolean
    ): AccessibilityNodeInfo? {
        if (depth > 12) return null
        if (match(node)) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            findNode(child, depth + 1, match)?.let { return it }
        }
        return null
    }
}
