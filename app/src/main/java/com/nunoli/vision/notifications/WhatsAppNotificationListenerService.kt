package com.nunoli.vision.notifications

import android.app.Notification
import android.app.RemoteInput
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Listens for incoming WhatsApp chat notifications when explicit notification access
 * is granted by the user. Never logs message content.
 */
class WhatsAppNotificationListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        WhatsAppNotificationStore.setListenerConnected(true)
    }

    override fun onListenerDisconnected() {
        WhatsAppNotificationStore.setListenerConnected(false)
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val notif = sbn ?: return
        if (notif.packageName !in WHATSAPP_PACKAGES) return
        val n = notif.notification ?: return
        if ((n.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        val extras = n.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim()
        val body = bigText?.takeIf { it.isNotBlank() } ?: text?.takeIf { it.isNotBlank() }

        val isPreviewHidden = body.isNullOrBlank() ||
            n.visibility == Notification.VISIBILITY_SECRET ||
            isPlaceholderPreview(body)

        val (replyAction, replyInput) = findReplyAction(n)
        val sender = title.ifBlank { "WhatsApp contact" }

        WhatsAppNotificationStore.onNotificationPosted(
            WhatsAppMessageRecord(
                notificationKey = notif.key,
                sender = sender,
                messageText = if (isPreviewHidden) null else body,
                previewHidden = isPreviewHidden,
                postTimeMs = notif.postTime,
                replyAction = replyAction,
                replyRemoteInput = replyInput
            )
        )
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        val key = sbn?.key ?: return
        if (sbn.packageName in WHATSAPP_PACKAGES) {
            WhatsAppNotificationStore.onNotificationRemoved(key)
        }
    }

    private fun findReplyAction(notification: Notification): Pair<Notification.Action?, RemoteInput?> {
        val actions = notification.actions ?: return null to null
        for (action in actions) {
            val inputs = action.remoteInputs ?: continue
            val firstInput = inputs.firstOrNull { it.allowFreeFormInput } ?: inputs.firstOrNull()
            if (firstInput != null) {
                return action to firstInput
            }
        }
        return null to null
    }

    private fun isPlaceholderPreview(text: String): Boolean {
        val lower = text.lowercase().trim()
        return lower == "new message" ||
            lower == "messages" ||
            Regex("^\\d+ new messages?$").matches(lower) ||
            lower.contains("contents hidden")
    }

    companion object {
        private val WHATSAPP_PACKAGES = setOf("com.whatsapp", "com.whatsapp.w4b")
    }
}
