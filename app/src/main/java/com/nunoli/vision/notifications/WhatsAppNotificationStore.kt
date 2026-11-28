package com.nunoli.vision.notifications

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

data class WhatsAppMessageRecord(
    val notificationKey: String,
    val sender: String,
    val messageText: String?,
    val previewHidden: Boolean,
    val postTimeMs: Long,
    val replyAction: Notification.Action? = null,
    val replyRemoteInput: RemoteInput? = null
) {
    val fingerprint: String
        get() = "$notificationKey:$postTimeMs:${messageText.orEmpty().hashCode()}"
}

enum class WhatsAppReadMode {
    READ_ALOUD,
    SENDER_ONLY,
    OFF
}

sealed interface ReplySubmitResult {
    data class Submitted(val recipient: String) : ReplySubmitResult
    data object DuplicateBlocked : ReplySubmitResult
    data object ExpiredOrUnavailable : ReplySubmitResult
    data class Failed(val reason: String) : ReplySubmitResult
}

/**
 * In-memory store for active WhatsApp notifications and RemoteInput reply actions.
 * Message content is never written to disk or diagnostic logs.
 */
object WhatsAppNotificationStore {

    private val _latestMessage = MutableStateFlow<WhatsAppMessageRecord?>(null)
    val latestMessage: StateFlow<WhatsAppMessageRecord?> = _latestMessage.asStateFlow()

    private val _incomingEvents = MutableSharedFlow<WhatsAppMessageRecord>(extraBufferCapacity = 8)
    val incomingEvents: SharedFlow<WhatsAppMessageRecord> = _incomingEvents.asSharedFlow()

    private val _listenerConnected = MutableStateFlow(false)
    val listenerConnected: StateFlow<Boolean> = _listenerConnected.asStateFlow()

    private val activeByKey = linkedMapOf<String, WhatsAppMessageRecord>()
    private val announcedFingerprints = linkedSetOf<String>()
    private val repliedFingerprints = linkedSetOf<String>()

    fun setListenerConnected(connected: Boolean) {
        _listenerConnected.value = connected
    }

    @Synchronized
    fun onNotificationPosted(record: WhatsAppMessageRecord) {
        activeByKey[record.notificationKey] = record
        _latestMessage.value = record
        if (announcedFingerprints.add(record.fingerprint)) {
            if (announcedFingerprints.size > 200) {
                announcedFingerprints.iterator().let { it.next(); it.remove() }
            }
            _incomingEvents.tryEmit(record)
        }
    }

    @Synchronized
    fun onNotificationRemoved(notificationKey: String) {
        activeByKey.remove(notificationKey)
        if (_latestMessage.value?.notificationKey == notificationKey) {
            _latestMessage.value = activeByKey.values.lastOrNull()
        }
    }

    @Synchronized
    fun getMessageForReply(notificationKey: String?): WhatsAppMessageRecord? {
        if (notificationKey != null) {
            return activeByKey[notificationKey]
        }
        return _latestMessage.value
    }

    @Synchronized
    fun sendReply(context: Context, target: WhatsAppMessageRecord, replyText: String): ReplySubmitResult {
        if (!activeByKey.containsKey(target.notificationKey)) {
            return ReplySubmitResult.ExpiredOrUnavailable
        }
        if (repliedFingerprints.contains(target.fingerprint)) {
            return ReplySubmitResult.DuplicateBlocked
        }
        val action = target.replyAction ?: return ReplySubmitResult.ExpiredOrUnavailable
        val remoteInput = target.replyRemoteInput ?: return ReplySubmitResult.ExpiredOrUnavailable

        return try {
            val fillInIntent = Intent()
            val results = Bundle().apply {
                putCharSequence(remoteInput.resultKey, replyText)
            }
            RemoteInput.addResultsToIntent(arrayOf(remoteInput), fillInIntent, results)
            action.actionIntent.send(context, 0, fillInIntent)
            repliedFingerprints.add(target.fingerprint)
            ReplySubmitResult.Submitted(target.sender)
        } catch (_: PendingIntent.CanceledException) {
            ReplySubmitResult.ExpiredOrUnavailable
        } catch (e: Exception) {
            ReplySubmitResult.Failed(e.javaClass.simpleName)
        }
    }

    @Synchronized
    fun clearForTesting() {
        activeByKey.clear()
        announcedFingerprints.clear()
        repliedFingerprints.clear()
        _latestMessage.value = null
    }
}
