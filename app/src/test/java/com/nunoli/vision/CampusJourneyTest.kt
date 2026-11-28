package com.nunoli.vision

import com.nunoli.vision.model.AppLanguage
import com.nunoli.vision.model.CameraFeedMode
import com.nunoli.vision.model.ConversationContext
import com.nunoli.vision.model.GlassesFrame
import com.nunoli.vision.model.IntentAction
import com.nunoli.vision.model.PendingClarification
import com.nunoli.vision.model.PendingClarificationType
import com.nunoli.vision.model.TextRegion
import com.nunoli.vision.vision.SceneAnalyzer
import com.nunoli.vision.voice.MultilingualIntentParser
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * End-to-end verification of the campus journey in both Tamil and Hindi:
 * "Library-ku polam" / "Library chalo" -> "the one near the canteen" -> entrance aiming check.
 */
class CampusJourneyTest {

    private val parser = MultilingualIntentParser()
    private val analyzer = SceneAnalyzer { "http://localhost:8787" }

    @Test
    fun `tamil and hindi campus journey reaches library entrance`() = runTest {
        for (lang in listOf(AppLanguage.TAMIL, AppLanguage.HINDI)) {
            val navPhrase = if (lang == AppLanguage.TAMIL) "Library-ku polam" else "Library chalo"
            val step1 = parser.parse(navPhrase, lang)
            assertEquals(IntentAction.NAVIGATE, step1.action)
            assertTrue(step1.needsClarification)

            val ctx = ConversationContext(
                pendingClarification = PendingClarification(
                    PendingClarificationType.DESTINATION_DISAMBIGUATION,
                    step1
                )
            )
            val step2 = parser.parse("the one near the canteen", lang, ctx)
            assertEquals("Library near Canteen", step2.destination)

            val leftFrame = GlassesFrame(
                id = "f1",
                width = 1280,
                height = 720,
                timestampMs = 1L,
                sourceMode = CameraFeedMode.RECORDED_FEED,
                detectedTextBlocks = listOf(
                    TextRegion("LIBRARY ENTRANCE", centerXNormalized = 0.20f, centerYNormalized = 0.4f, areaNormalized = 0.08f)
                )
            )
            val aimLeft = analyzer.evaluateEntranceAim(leftFrame, step2.destination!!, lang)
            assertTrue(aimLeft.foundMatch)
            assertTrue(!aimLeft.centered)

            val centerFrame = leftFrame.copy(
                id = "f2",
                detectedTextBlocks = listOf(
                    TextRegion("LIBRARY ENTRANCE", centerXNormalized = 0.50f, centerYNormalized = 0.4f, areaNormalized = 0.14f)
                )
            )
            val aimCenter = analyzer.evaluateEntranceAim(centerFrame, step2.destination!!, lang)
            assertTrue(aimCenter.foundMatch && aimCenter.centered)
        }
    }
}
