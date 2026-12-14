package com.mukhsad.assistant

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

object Inbox {
    const val supported = true
    var onMessage: ((String, String) -> Unit)? = null
    internal var listener: Listener? = null

    // null means the user has not given notification access
    fun latest(kind: String): List<String>? {
        val service = listener ?: return null
        return service.activeNotifications.orEmpty()
            .filter { !it.isOngoing && matches(kind, it.packageName) && !summary(it) }
            .sortedByDescending { it.postTime }
            .mapNotNull {
                val extras = it.notification.extras
                val title = extras.getCharSequence(Notification.EXTRA_TITLE) ?: return@mapNotNull null
                val text = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
                    ?: extras.getCharSequence(Notification.EXTRA_TEXT) ?: ""
                "$title says: ${text.take(300)}"
            }
            .distinct()
    }

    internal fun summary(n: StatusBarNotification) =
        n.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0

    internal fun matches(kind: String, app: String) = when (kind) {
        "email" -> app == "com.google.android.gm" || "mail" in app || "outlook" in app
        "message" -> "messag" in app || "mms" in app || "whatsapp" in app || "telegram" in app
        else -> true
    }
}

// Notification contents stay on the phone; nothing is stored or sent
class Listener : NotificationListenerService() {
    private var last = ""

    override fun onListenerConnected() { Inbox.listener = this }
    override fun onListenerDisconnected() { Inbox.listener = null }

    override fun onNotificationPosted(n: StatusBarNotification) {
        if (n.isOngoing || Inbox.summary(n)) return
        if (!Inbox.matches("message", n.packageName) && !Inbox.matches("email", n.packageName)) return
        val extras = n.notification.extras
        val from = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: return
        val mark = n.key + extras.getCharSequence(Notification.EXTRA_TEXT)
        if (mark == last) return
        last = mark
        val app = packageManager.getApplicationLabel(
            packageManager.getApplicationInfo(n.packageName, 0)).toString()
        Inbox.onMessage?.invoke(from, app)
    }
}
