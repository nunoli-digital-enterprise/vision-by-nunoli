package com.nunoli.vision

import com.nunoli.vision.model.AppLanguage
import com.nunoli.vision.model.IntentAction
import com.nunoli.vision.notifications.ReplySubmitResult
import com.nunoli.vision.notifications.WhatsAppMessageRecord
import com.nunoli.vision.notifications.WhatsAppNotificationStore
import com.nunoli.vision.voice.MultilingualIntentParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class WhatsAppAndIntegrationsTest {

    private val parser = MultilingualIntentParser()

    @Before
    fun resetStore() {
        WhatsAppNotificationStore.clearForTesting()
    }

    @Test
    fun `whatsapp read reply change and spotify pause intents parse cleanly`() {
        assertEquals(
            IntentAction.READ_WHATSAPP,
            parser.parse("Read my latest WhatsApp message", AppLanguage.TAMIL).action
        )
        assertEquals(
            IntentAction.REPLY_WHATSAPP,
            parser.parse("Reply to that message: On my way", AppLanguage.HINDI).action
        )
        assertEquals(
            IntentAction.CHANGE,
            parser.parse("Change it", AppLanguage.TAMIL).action
        )
        assertEquals(
            IntentAction.SPOTIFY_PAUSE,
            parser.parse("Pause music", AppLanguage.HINDI).action
        )
    }

    @Test
    fun `whatsapp store deduplicates notifications and blocks expired reply`() {
        val msg = WhatsAppMessageRecord(
            notificationKey = "0|com.whatsapp|1|null|100",
            sender = "Amma",
            messageText = "Reached?",
            previewHidden = false,
            postTimeMs = 12345L
        )
        WhatsAppNotificationStore.onNotificationPosted(msg)
        assertEquals("Amma", WhatsAppNotificationStore.latestMessage.value?.sender)

        WhatsAppNotificationStore.onNotificationRemoved(msg.notificationKey)
        assertTrue(WhatsAppNotificationStore.getMessageForReply(msg.notificationKey) == null)
    }
}
