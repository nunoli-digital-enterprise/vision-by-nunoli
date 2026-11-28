package com.nunoli.vision

import com.nunoli.vision.model.AppLanguage
import com.nunoli.vision.model.ConversationContext
import com.nunoli.vision.model.IntentAction
import com.nunoli.vision.model.PendingClarification
import com.nunoli.vision.model.PendingClarificationType
import com.nunoli.vision.model.PendingConfirmation
import com.nunoli.vision.model.PendingConfirmationType
import com.nunoli.vision.voice.ConversationalNluClient
import com.nunoli.vision.voice.MultilingualIntentParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MultilingualIntentParserTest {

    private val parser = MultilingualIntentParser()

    @Test
    fun `tamil and hindi library navigation commands extract destination and ask disambiguation`() {
        val ta = parser.parse("Library-ku polam", AppLanguage.TAMIL)
        assertEquals(IntentAction.NAVIGATE, ta.action)
        assertEquals("Library", ta.destination)
        assertTrue(ta.needsClarification)

        val hi = parser.parse("Library chalo", AppLanguage.HINDI)
        assertEquals(IntentAction.NAVIGATE, hi.action)
        assertEquals("Library", hi.destination)
        assertTrue(hi.needsClarification)
    }

    @Test
    fun `follow up clarification resolves canteen library`() {
        val base = parser.parse("Library-ku polam", AppLanguage.TAMIL)
        val ctx = ConversationContext(
            pendingClarification = PendingClarification(
                type = PendingClarificationType.DESTINATION_DISAMBIGUATION,
                baseIntent = base
            )
        )
        val resolved = parser.parse("the one near the canteen", AppLanguage.TAMIL, ctx)
        assertEquals(IntentAction.NAVIGATE, resolved.action)
        assertEquals("Library near Canteen", resolved.destination)
        assertFalse(resolved.needsClarification)
    }

    @Test
    fun `tamil and hindi call commands preserve contact names`() {
        val ta = parser.parse("Amma-ku call podu", AppLanguage.TAMIL)
        assertEquals(IntentAction.CALL, ta.action)
        assertEquals("Amma", ta.contact)

        val hi = parser.parse("Mummy ko call lagao", AppLanguage.HINDI)
        assertEquals(IntentAction.CALL, hi.action)
        assertEquals("Mummy", hi.contact)
    }

    @Test
    fun `scene description and entrance check work in tamil hindi and english`() {
        val taScene = parser.parse("Munnadi enna irukku?", AppLanguage.TAMIL)
        assertEquals(IntentAction.DESCRIBE_SCENE, taScene.action)

        val hiScene = parser.parse("Saamne kya hai?", AppLanguage.HINDI)
        assertEquals(IntentAction.DESCRIBE_SCENE, hiScene.action)

        val entrance = parser.parse("Find the entrance", AppLanguage.TAMIL)
        assertEquals(IntentAction.FIND_ENTRANCE, entrance.action)
    }

    @Test
    fun `repeat cancel stop confirm and sos are prioritized`() {
        assertEquals(IntentAction.REPEAT, parser.parse("Thirumba sollu", AppLanguage.TAMIL).action)
        assertEquals(IntentAction.CANCEL, parser.parse("Cancel", AppLanguage.HINDI).action)
        assertEquals(IntentAction.STOP, parser.parse("Ruko", AppLanguage.HINDI).action)
        assertEquals(IntentAction.SOS, parser.parse("I need help", AppLanguage.TAMIL).action)

        val confirmCtx = ConversationContext(
            pendingConfirmation = PendingConfirmation(
                type = PendingConfirmationType.NAVIGATE,
                intent = parser.parse("Canteen-ku polam", AppLanguage.TAMIL),
                spokenPrompt = "Confirm?"
            )
        )
        assertEquals(IntentAction.CONFIRM, parser.parse("Aamam", AppLanguage.TAMIL, confirmCtx).action)
    }

    @Test
    fun `blind accessibility commands read text light color and speech pace work`() {
        assertEquals(IntentAction.READ_TEXT, parser.parse("Idhu enna ezhuthirukku?", AppLanguage.TAMIL).action)
        assertEquals(IntentAction.READ_TEXT, parser.parse("Isme kya likha hai?", AppLanguage.HINDI).action)

        assertEquals(IntentAction.CHECK_LIGHT_OR_COLOR, parser.parse("Light eriyutha?", AppLanguage.TAMIL).action)
        assertEquals(IntentAction.CHECK_LIGHT_OR_COLOR, parser.parse("Andhera hai kya?", AppLanguage.HINDI).action)

        val slower = parser.parse("Dheere bolo", AppLanguage.HINDI)
        assertEquals(IntentAction.SPEECH_PACE, slower.action)
        assertEquals("slower", slower.query)
    }

    @Test
    fun `conversational NLU parses open ended tamil and english chat and validates allowlist`() {
        val nlu = ConversationalNluClient({ "http://localhost:8787" }, parser)
        val chatJson = """{"action":"CHAT","reply":"இப்போது மதிய உணவு நேரம், அருகில் கேண்டீன் இருக்கு."}"""
        val parsed = nlu.parseBackendJson(chatJson, "Enna saapdalam?")
        assertEquals(IntentAction.CHAT, parsed.action)
        assertTrue(parsed.spokenReply!!.contains("கேண்டீன்"))

        val unknownActionJson = """{"action":"ARBITRARY_HACK","reply":"Safe fallback"}"""
        val safeParsed = nlu.parseBackendJson(unknownActionJson, "hello")
        assertEquals(IntentAction.CHAT, safeParsed.action)
    }
}
