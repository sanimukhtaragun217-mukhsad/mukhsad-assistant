package com.mukhsad.assistant

import android.app.Notification
import android.service.notification.NotificationListenerService

// Reads what is in the notification shade, only when asked. Nothing is stored or sent.
class Notifications : NotificationListenerService() {
    override fun onListenerConnected() { live = this }
    override fun onListenerDisconnected() { live = null }

    companion object {
        private var live: Notifications? = null

        // null means the user has not given notification access
        fun latest(kind: String): List<String>? {
            val service = live ?: return null
            return service.activeNotifications.orEmpty()
                .filter { !it.isOngoing && matches(kind, it.packageName) }
                .sortedByDescending { it.postTime }
                .mapNotNull {
                    val extras = it.notification.extras
                    val title = extras.getCharSequence(Notification.EXTRA_TITLE) ?: return@mapNotNull null
                    val text = extras.getCharSequence(Notification.EXTRA_TEXT) ?: ""
                    "$title. ${text.take(100)}"
                }
                .distinct()
        }

        private fun matches(kind: String, app: String) = when (kind) {
            "email" -> app == "com.google.android.gm" || "mail" in app || "outlook" in app
            "message" -> "messag" in app || "mms" in app || "whatsapp" in app || "telegram" in app
            else -> true
        }
    }
}
