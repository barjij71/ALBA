package com.alba.assistant.notify

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.alba.assistant.diag.AlbaLog

/**
 * Her ear on the shade (Phase 12). With Hassan's explicit
 * grant in Android's notification-access settings, every
 * notification that lands is triaged on-device and kept in
 * her local record — nothing is uploaded, nothing is acted
 * on, and notification content never enters her log (only
 * the category is recorded there).
 */
class AlbaNotificationListener : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val posted = sbn ?: return
        if (posted.packageName == packageName) return
        val notification = posted.notification ?: return
        if (notification.flags and Notification.FLAG_ONGOING_EVENT != 0) return
        if (notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return

        val extras = notification.extras
        val title = extras?.getCharSequence(Notification.EXTRA_TITLE)
            ?.toString()?.trim().orEmpty()
        val text = listOf(
            extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
            extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
        ).filterNotNull().maxByOrNull { it.length }?.trim().orEmpty()
        if (title.isEmpty() && text.isEmpty()) return

        // Per-app tracking (Hassan 2026-12-11): a muted app is
        // neither captured nor counted, but stays listed in
        // Settings so he can unmute it.
        val filter = NotificationAppFilter(applicationContext)
        filter.recordSeen(posted.packageName, appLabel(posted.packageName))
        if (filter.isMuted(posted.packageName)) return

        val category = NotificationTriage.classify(posted.packageName, title, text)
        val entry = CapturedNotification(
            timestampMs = posted.postTime,
            packageName = posted.packageName,
            appLabel = appLabel(posted.packageName),
            title = title.take(200),
            text = text.take(500),
            category = category,
            scamFlags = NotificationTriage.scamFlags(title, text),
            expense = if (category == NotificationTriage.Category.MONEY) {
                NotificationTriage.parseExpense(title, text)
            } else {
                null
            },
        )
        NotificationStore(applicationContext).add(entry)
        // Only meaningful categories log; "other" reposts every
        // few seconds on his phone and flooded the log.
        if (category.name != "OTHER") {
            AlbaLog.info("Notify", "captured ${category.name.lowercase()} notification")
        }
    }

    private fun appLabel(packageName: String): String = try {
        val info = packageManager.getApplicationInfo(packageName, 0)
        packageManager.getApplicationLabel(info).toString()
    } catch (e: Exception) {
        packageName.substringAfterLast('.')
    }

    companion object {
        /** True when Hassan has granted notification access in system settings. */
        fun isEnabled(context: Context): Boolean {
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                "enabled_notification_listeners",
            ) ?: return false
            val mine = ComponentName(
                context,
                AlbaNotificationListener::class.java,
            ).flattenToString()
            return enabled.split(":").any { it == mine }
        }
    }
}
