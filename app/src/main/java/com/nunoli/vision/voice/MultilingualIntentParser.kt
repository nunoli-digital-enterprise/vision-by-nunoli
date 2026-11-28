package com.nunoli.vision.voice

import com.nunoli.vision.model.AppLanguage
import com.nunoli.vision.model.ConversationContext
import com.nunoli.vision.model.IntentAction
import com.nunoli.vision.model.ParsedIntent
import com.nunoli.vision.model.PendingClarification
import com.nunoli.vision.model.PendingClarificationType

/**
 * Multilingual intent parser with an allowlist of actions.
 * Accepts Tamil, Hindi, Tanglish, Hinglish, and code-mixed English phrases without fixed templates.
 * Preserves contact names, place names, and dictated messages.
 */
class MultilingualIntentParser {

    fun parse(
        transcript: String,
        currentLanguage: AppLanguage,
        context: ConversationContext = ConversationContext()
    ): ParsedIntent {
        val raw = transcript.trim()
        if (raw.isEmpty()) {
            return ParsedIntent(
                action = IntentAction.UNKNOWN,
                needsClarification = true,
                clarificationPrompt = BilingualResponses.didNotUnderstand(currentLanguage),
                rawTranscript = raw
            )
        }

        val lower = raw.lowercase()

        // 1. Always prioritize global control & emergency commands
        if (matchesAny(lower, sosKeywords)) {
            return ParsedIntent(action = IntentAction.SOS, confidence = 0.98f, rawTranscript = raw)
        }
        if (matchesAny(lower, stopKeywords)) {
            return ParsedIntent(action = IntentAction.STOP, confidence = 0.95f, rawTranscript = raw)
        }
        if (matchesAny(lower, cancelKeywords)) {
            return ParsedIntent(action = IntentAction.CANCEL, confidence = 0.95f, rawTranscript = raw)
        }
        if (matchesAny(lower, repeatKeywords)) {
            return ParsedIntent(action = IntentAction.REPEAT, confidence = 0.95f, rawTranscript = raw)
        }
        if (matchesAny(lower, changeKeywords)) {
            return ParsedIntent(action = IntentAction.CHANGE, confidence = 0.95f, rawTranscript = raw)
        }

        // 2. If waiting for a Yes/No/Send confirmation
        if (context.pendingConfirmation != null && matchesAny(lower, confirmKeywords)) {
            return ParsedIntent(action = IntentAction.CONFIRM, confidence = 0.95f, rawTranscript = raw)
        }

        // 3. If answering a pending clarification (e.g. "the one near the canteen" for "Which library?")
        val pendingClarification = context.pendingClarification
        if (pendingClarification != null) {
            return resolveClarification(raw, lower, pendingClarification, currentLanguage)
        }

        // 4. Language switching
        if (matchesAny(lower, switchToHindiKeywords)) {
            return ParsedIntent(
                action = IntentAction.SWITCH_LANGUAGE,
                targetLanguage = AppLanguage.HINDI,
                confidence = 0.92f,
                rawTranscript = raw
            )
        }
        if (matchesAny(lower, switchToTamilKeywords)) {
            return ParsedIntent(
                action = IntentAction.SWITCH_LANGUAGE,
                targetLanguage = AppLanguage.TAMIL,
                confidence = 0.92f,
                rawTranscript = raw
            )
        }

        // 5. Find entrance (must check before generic scene description / navigation)
        if (matchesAny(lower, entranceKeywords)) {
            return ParsedIntent(
                action = IntentAction.FIND_ENTRANCE,
                destination = context.lastDestination,
                confidence = 0.92f,
                rawTranscript = raw
            )
        }

        // 5b. Read printed text / medicine label / signboard (on-device OCR)
        if (matchesAny(lower, readTextKeywords)) {
            return ParsedIntent(
                action = IntentAction.READ_TEXT,
                confidence = 0.92f,
                rawTranscript = raw
            )
        }

        // 5c. Check room lighting or object color
        if (matchesAny(lower, lightColorKeywords)) {
            return ParsedIntent(
                action = IntentAction.CHECK_LIGHT_OR_COLOR,
                query = raw,
                confidence = 0.90f,
                rawTranscript = raw
            )
        }

        // 5d. Speech pace adjustment ("speak slower" / "speak faster")
        if (matchesAny(lower, slowerKeywords)) {
            return ParsedIntent(
                action = IntentAction.SPEECH_PACE,
                query = "slower",
                confidence = 0.92f,
                rawTranscript = raw
            )
        }
        if (matchesAny(lower, fasterKeywords)) {
            return ParsedIntent(
                action = IntentAction.SPEECH_PACE,
                query = "faster",
                confidence = 0.92f,
                rawTranscript = raw
            )
        }

        // 6. Scene description & visual follow-ups ("Munnadi enna irukku?", "Saamne kya hai?")
        if (matchesAny(lower, sceneKeywords) ||
            (context.lastSceneSummary != null && matchesAny(lower, visualFollowUpKeywords))
        ) {
            return ParsedIntent(
                action = IntentAction.DESCRIBE_SCENE,
                query = raw,
                confidence = 0.90f,
                rawTranscript = raw
            )
        }

        // 7. Navigation queries ("Where am I?", "What's the next turn?")
        if (matchesAny(lower, whereAmIKeywords)) {
            return ParsedIntent(action = IntentAction.WHERE_AM_I, confidence = 0.92f, rawTranscript = raw)
        }
        if (matchesAny(lower, nextTurnKeywords)) {
            return ParsedIntent(action = IntentAction.NEXT_TURN, confidence = 0.92f, rawTranscript = raw)
        }

        // 8. Navigate intent ("Library-ku polam", "Library chalo", "Canteen poganum")
        if (matchesAny(lower, navigateKeywords)) {
            val destination = extractDestination(raw)
            if (destination.isNullOrBlank()) {
                return ParsedIntent(
                    action = IntentAction.NAVIGATE,
                    confidence = 0.70f,
                    needsClarification = true,
                    clarificationPrompt = BilingualResponses.askDestination(currentLanguage),
                    rawTranscript = raw
                )
            }
            if (destination.equals("library", ignoreCase = true)) {
                return ParsedIntent(
                    action = IntentAction.NAVIGATE,
                    destination = destination,
                    confidence = 0.85f,
                    needsClarification = true,
                    clarificationPrompt = BilingualResponses.disambiguateLibrary(currentLanguage),
                    rawTranscript = raw
                )
            }
            return ParsedIntent(
                action = IntentAction.NAVIGATE,
                destination = destination,
                confidence = 0.90f,
                rawTranscript = raw
            )
        }

        // 9. Call intent ("Amma-ku call podu", "Mummy ko call lagao")
        if (matchesAny(lower, callKeywords)) {
            val contact = extractContact(raw)
            return ParsedIntent(
                action = IntentAction.CALL,
                contact = contact,
                confidence = if (contact != null) 0.90f else 0.70f,
                needsClarification = contact.isNullOrBlank(),
                clarificationPrompt = if (contact.isNullOrBlank()) {
                    if (currentLanguage == AppLanguage.TAMIL) "யாருக்கு call பண்ணணும்?" else "किसको call लगाना है?"
                } else null,
                rawTranscript = raw
            )
        }

        // 10. WhatsApp Read / Reply (hands-free NotificationListenerService + RemoteInput)
        if (matchesAny(lower, readWhatsAppKeywords)) {
            return ParsedIntent(action = IntentAction.READ_WHATSAPP, confidence = 0.92f, rawTranscript = raw)
        }
        if (matchesAny(lower, replyWhatsAppKeywords)) {
            val msg = extractReplyText(raw)
            return ParsedIntent(
                action = IntentAction.REPLY_WHATSAPP,
                message = msg,
                confidence = if (msg != null) 0.90f else 0.80f,
                needsClarification = msg.isNullOrBlank(),
                clarificationPrompt = if (msg.isNullOrBlank()) {
                    if (currentLanguage == AppLanguage.TAMIL) "என்ன reply அனுப்பணும்? சொல்லுங்க." else "क्या reply भेजना है? बोलिए।"
                } else null,
                rawTranscript = raw
            )
        }
        if (matchesAny(lower, whatsappKeywords)) {
            val (contact, message) = extractWhatsAppFields(raw)
            val missingContact = contact.isNullOrBlank()
            return ParsedIntent(
                action = IntentAction.WHATSAPP_DRAFT,
                contact = contact,
                message = message,
                confidence = if (!missingContact) 0.88f else 0.70f,
                needsClarification = missingContact,
                clarificationPrompt = if (missingContact) {
                    if (currentLanguage == AppLanguage.TAMIL) "யாருக்கு WhatsApp அனுப்பணும்?" else "किसको WhatsApp भेजना है?"
                } else null,
                rawTranscript = raw
            )
        }

        // 11. Everyday actions: Time, Weather, Traffic, Spotify Music, Location
        if (matchesAny(lower, timeKeywords)) {
            return ParsedIntent(action = IntentAction.TIME, confidence = 0.94f, rawTranscript = raw)
        }
        if (matchesAny(lower, weatherKeywords)) {
            return ParsedIntent(action = IntentAction.WEATHER, confidence = 0.90f, rawTranscript = raw)
        }
        if (matchesAny(lower, trafficKeywords)) {
            return ParsedIntent(action = IntentAction.TRAFFIC, confidence = 0.90f, rawTranscript = raw)
        }
        if (matchesAny(lower, pauseMusicKeywords)) {
            return ParsedIntent(action = IntentAction.SPOTIFY_PAUSE, confidence = 0.92f, rawTranscript = raw)
        }
        if (matchesAny(lower, resumeMusicKeywords)) {
            return ParsedIntent(action = IntentAction.SPOTIFY_RESUME, confidence = 0.92f, rawTranscript = raw)
        }
        if (matchesAny(lower, musicKeywords)) {
            val query = extractMusicQuery(raw)
            return ParsedIntent(action = IntentAction.MUSIC, query = query, confidence = 0.88f, rawTranscript = raw)
        }
        if (matchesAny(lower, locationKeywords)) {
            return ParsedIntent(action = IntentAction.LOCATION, confidence = 0.88f, rawTranscript = raw)
        }

        // 12. Bare confirm if user says yes without pending confirmation
        if (matchesAny(lower, confirmKeywords)) {
            return ParsedIntent(action = IntentAction.CONFIRM, confidence = 0.75f, rawTranscript = raw)
        }

        return ParsedIntent(
            action = IntentAction.UNKNOWN,
            confidence = 0.20f,
            needsClarification = true,
            clarificationPrompt = BilingualResponses.didNotUnderstand(currentLanguage),
            rawTranscript = raw
        )
    }

    private fun resolveClarification(
        raw: String,
        lower: String,
        pending: PendingClarification,
        lang: AppLanguage
    ): ParsedIntent {
        val base = pending.baseIntent
        return when (pending.type) {
            PendingClarificationType.DESTINATION_DISAMBIGUATION -> {
                val resolved = when {
                    lower.contains("canteen") || lower.contains("கேண்டீன்") || lower.contains("कैंटीन") ->
                        "Library near Canteen"
                    lower.contains("main") || lower.contains("மெயின்") || lower.contains("मुख्य") ->
                        "Main Library"
                    else -> "${base.destination ?: "Library"} ($raw)"
                }
                base.copy(
                    destination = resolved,
                    needsClarification = false,
                    clarificationPrompt = null,
                    confidence = 0.92f,
                    rawTranscript = raw
                )
            }
            PendingClarificationType.DESTINATION -> {
                val dest = extractDestination(raw) ?: raw
                base.copy(
                    destination = dest,
                    needsClarification = false,
                    clarificationPrompt = null,
                    confidence = 0.88f,
                    rawTranscript = raw
                )
            }
            PendingClarificationType.CONTACT -> {
                val contact = extractContact(raw) ?: raw
                base.copy(
                    contact = contact,
                    needsClarification = false,
                    clarificationPrompt = null,
                    confidence = 0.88f,
                    rawTranscript = raw
                )
            }
            PendingClarificationType.MESSAGE -> {
                base.copy(
                    message = raw,
                    needsClarification = false,
                    clarificationPrompt = null,
                    confidence = 0.88f,
                    rawTranscript = raw
                )
            }
        }
    }

    internal fun extractDestination(raw: String): String? {
        var cleaned = raw.trim()
        val trailingVerbs = listOf(
            "polam", "polaam", "poganum", "ponum", "poidalam", "ponga",
            "போலாம்", "போகணும்", "போகலாம்",
            "chalo", "jaana hai", "jana hai", "le chalo", "chalte hain", "जाना है", "चलो",
            "navigate", "directions", "walk to", "go to", "take me to"
        )
        // Strip leading phrases
        val leadingPhrases = listOf(
            "take me to ", "go to ", "walk to ", "navigate to ", "directions to ",
            "मुझे ", "என்னை "
        )
        for (lead in leadingPhrases) {
            if (cleaned.lowercase().startsWith(lead)) {
                cleaned = cleaned.substring(lead.length).trim()
            }
        }
        // Strip Tamil/Hindi dative suffixes attached to English/native place names
        cleaned = cleaned
            .replace(Regex("-(ku|kku|ukku)\\b", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\b(ko|ke paas|tak|ku|kku|ukku|க்கு|க்குப்|को|तक)\\b", RegexOption.IGNORE_CASE), " ")

        for (verb in trailingVerbs) {
            cleaned = cleaned.replace(Regex("\\b${Regex.escape(verb)}\\b", RegexOption.IGNORE_CASE), " ")
        }

        cleaned = cleaned.replace(Regex("[?.!,]+$"), "").replace(Regex("\\s+"), " ").trim()
        return cleaned.takeIf { it.isNotBlank() }
    }

    internal fun extractContact(raw: String): String? {
        var cleaned = raw.trim()
        cleaned = cleaned
            .replace(Regex("-(ku|kku|ukku)\\b", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\b(ko|ku|kku|ukku|call|podu|pannu|pannungga|lagao|karo|kijiye|ring|dial|phone|க்கு|கால்|पोडु|को|कॉल|लगाओ|करो)\\b", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("[?.!,]+$"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        return cleaned.takeIf { it.isNotBlank() }
    }

    internal fun extractWhatsAppFields(raw: String): Pair<String?, String?> {
        // Support "Amma-ku WhatsApp message: I reached safely" or "Mummy ko WhatsApp bhejo ki main pahunch gaya"
        val colonParts = raw.split(":", limit = 2)
        if (colonParts.size == 2) {
            val contact = extractContact(colonParts[0].replace(Regex("whatsapp|message|msg|draft|send|anuppu|bhejo", RegexOption.IGNORE_CASE), " "))
            val msg = colonParts[1].trim().takeIf { it.isNotBlank() }
            return contact to msg
        }
        val kiMatch = Regex("(.+?)\\s+(?:ki|nu|ன்னு|कि)\\s+(.+)", RegexOption.IGNORE_CASE).find(raw)
        if (kiMatch != null) {
            val contact = extractContact(kiMatch.groupValues[1].replace(Regex("whatsapp|message|msg|draft|send|anuppu|bhejo|sollu", RegexOption.IGNORE_CASE), " "))
            val msg = kiMatch.groupValues[2].trim().takeIf { it.isNotBlank() }
            return contact to msg
        }
        val contact = extractContact(raw.replace(Regex("whatsapp|message|msg|draft|send|anuppu|bhejo|அனுப்பு|भेजो", RegexOption.IGNORE_CASE), " "))
        return contact to null
    }

    private fun extractReplyText(raw: String): String? {
        val colonParts = raw.split(":", limit = 2)
        if (colonParts.size == 2 && colonParts[1].isNotBlank()) return colonParts[1].trim()
        val stripped = raw
            .replace(Regex("\\b(reply to that message|reply to that|reply|pannu|karo|sollu|bolo|ரிப்ளை|रिप्लाई)\\b", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return stripped.takeIf { it.isNotBlank() }
    }

    private fun extractMusicQuery(raw: String): String? {
        val cleaned = raw
            .replace(Regex("\\b(play|music|song|songs|paattu|paatu|gaana|bajao|podu|பாட்டு|गाना|चलाओ)\\b", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return cleaned.takeIf { it.isNotBlank() }
    }

    private fun matchesAny(text: String, keywords: List<String>): Boolean =
        keywords.any { text.contains(it) }

    companion object {
        private val sosKeywords = listOf(
            "i need help", "help me", "sos", "emergency",
            "udavi", "உதவி", "ஆபத்து",
            "bachao", "madad", "मदद", "बचाओ"
        )
        private val stopKeywords = listOf(
            "stop", "niruthu", "niruthunga", "நிறுத்து", "நிறுத்துங்க",
            "ruko", "band karo", "रोको", "बंद करो"
        )
        private val cancelKeywords = listOf(
            "cancel", "vendam", "venam", "வேண்டாம்",
            "nahi", "mat karo", "नहीं", "रद्द"
        )
        private val repeatKeywords = listOf(
            "repeat", "say again", "thirumba sollu", "marupadiyum sollu", "மறுபடியும்", "திரும்ப",
            "phir se bolo", "dobara bolo", "फिर से", "दोबारा"
        )
        private val changeKeywords = listOf(
            "change it", "change", "maathu", "maathunga", "மாத்து", "மாத்துங்க",
            "badlo", "change karo", "बदलो"
        )
        private val confirmKeywords = listOf(
            "yes", "yeah", "okay", "ok", "confirm", "start", "send",
            "aamam", "aama", "sari", "anuppu", "ஆமாம்", "சரி", "அனுப்பு",
            "haan", "ha", "theek hai", "bhejo", "हाँ", "ठीक है", "भेजो"
        )
        private val switchToHindiKeywords = listOf(
            "switch to hindi", "speak hindi", "hindi-la pesu", "hindi mein bolo", "हिन्दी में बोलो"
        )
        private val switchToTamilKeywords = listOf(
            "switch to tamil", "speak tamil", "tamil-la pesu", "tamil mein bolo", "தமிழில் பேசு"
        )
        private val entranceKeywords = listOf(
            "find the entrance", "where is the entrance", "entrance", "door", "gate",
            "vaasal", "vasal", "வாசல்", "நுழைவாயில்",
            "darwaza", "pravesh dwar", "दरवाजा", "प्रवेश"
        )
        private val readTextKeywords = listOf(
            "read this", "read text", "read the label", "what is written", "read sign",
            "enna ezhuthirukku", "idhu enna", "padichu sollu", "படிச்சு சொல்லு", "என்ன எழுதியிருக்கு",
            "kya likha hai", "padh ke batao", "पढ़ के बताओ", "क्या लिखा है"
        )
        private val lightColorKeywords = listOf(
            "light on", "lights on", "is it dark", "what color", "what colour", "color", "colour",
            "light eriyutha", "irutta irukka", "enna color", "லைட் எரியுதா", "என்ன கலர்",
            "light jal rahi", "andhera", "ujala", "kaun sa rang", "लाइट जल", "अंधेरा", "कौन सा रंग"
        )
        private val slowerKeywords = listOf(
            "speak slower", "slow down", "slower", "medhuva pesu", "மெதுவா பேசு", "dheere bolo", "धीरे बोलो"
        )
        private val fasterKeywords = listOf(
            "speak faster", "faster", "vegama pesu", "வேகமா பேசு", "tez bolo", "तेज बोलो"
        )
        private val sceneKeywords = listOf(
            "what's in front", "what is in front", "what's around", "describe", "around me", "in front of me",
            "munnadi enna", "munnadi", "enna irukku", "முன்னாடி என்ன", "என்ன இருக்கு",
            "saamne kya", "samne kya", "aage kya", "सामने क्या", "आगे क्या"
        )
        private val visualFollowUpKeywords = listOf(
            "is there", "any sign", "read the sign", "which side", "how far", "enna board", "kya likha", "board"
        )
        private val whereAmIKeywords = listOf(
            "where am i", "current location", "naan enga", "நான் எங்க", "main kahan", "मैं कहाँ"
        )
        private val nextTurnKeywords = listOf(
            "next turn", "adutha thiruppam", "அடுத்த திருப்பம்", "agla mod", "अगला मोड़"
        )
        private val navigateKeywords = listOf(
            "polam", "polaam", "poganum", "ponum", "poidalam", "போலாம்", "போகணும்",
            "chalo", "jaana hai", "jana hai", "le chalo", "चलो", "जाना है",
            "navigate", "directions", "walk to", "go to", "take me to"
        )
        private val callKeywords = listOf(
            "call", "ring", "dial", "phone", "கால்", "कॉल", "फोन"
        )
        private val whatsappKeywords = listOf(
            "whatsapp", "message", "msg", "text", "மெசேஜ்", "मैसेज"
        )
        private val readWhatsAppKeywords = listOf(
            "read my latest whatsapp", "read whatsapp", "latest whatsapp", "whatsapp message",
            "whatsapp padichu", "whatsapp padho", "வாட்ஸ்அப் படி", "व्हाट्सएप पढ़ो"
        )
        private val replyWhatsAppKeywords = listOf(
            "reply to that", "reply to message", "reply pannu", "reply karo", "ரிப்ளை", "रिप्लाई"
        )
        private val pauseMusicKeywords = listOf(
            "pause music", "pause song", "pause spotify", "paattu niruthu", "gaana roko", "பாட்டு நிறுத்து", "गाना रोको"
        )
        private val resumeMusicKeywords = listOf(
            "resume music", "resume song", "resume spotify", "continue music", "paattu podu", "gaana chalao"
        )
        private val timeKeywords = listOf(
            "time", "mani enna", "மணி என்ன", "samay", "kitne baje", "समय", "कितने बजे"
        )
        private val weatherKeywords = listOf(
            "weather", "rain", "temperature", "வானிலை", "மழை", "mausam", "मौसम", "बारिश"
        )
        private val trafficKeywords = listOf(
            "traffic", "டிராபிக்", "ट्रैफिक", "जांच"
        )
        private val musicKeywords = listOf(
            "music", "song", "songs", "paattu", "paatu", "பாட்டு", "gaana", "गाना"
        )
        private val locationKeywords = listOf(
            "location", "address", "enga irukken", "எங்க இருக்கேன்"
        )
    }
}
