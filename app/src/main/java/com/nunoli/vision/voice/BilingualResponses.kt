package com.nunoli.vision.voice

import com.nunoli.vision.model.AppLanguage

/**
 * Native-script spoken strings for Sarvam Bulbul TTS so pronunciation stays natural
 * even when English words (e.g. Library, WhatsApp, GPS) are embedded.
 */
object BilingualResponses {

    fun listeningReady(lang: AppLanguage): String = when (lang) {
        AppLanguage.TAMIL -> "சொல்லுங்க, நான் கேட்கிறேன்."
        AppLanguage.HINDI -> "बोलिए, मैं सुन रही हूँ।"
    }

    fun timeReply(lang: AppLanguage, formattedTime: String): String = when (lang) {
        AppLanguage.TAMIL -> "இப்போது நேரம் $formattedTime."
        AppLanguage.HINDI -> "अभी समय $formattedTime है।"
    }

    fun languageSwitched(lang: AppLanguage): String = when (lang) {
        AppLanguage.TAMIL -> "சரி, இனி தமிழ் மொழியில் பேசுவேன்."
        AppLanguage.HINDI -> "ठीक है, अब मैं हिन्दी में बात करूँगी।"
    }

    fun askDestination(lang: AppLanguage): String = when (lang) {
        AppLanguage.TAMIL -> "எங்கே போக வேண்டும்?"
        AppLanguage.HINDI -> "आपको कहाँ जाना है?"
    }

    fun disambiguateLibrary(lang: AppLanguage): String = when (lang) {
        AppLanguage.TAMIL -> "எந்த library? Main Library-யா, இல்லை canteen பக்கத்துல இருக்கிற library-யா?"
        AppLanguage.HINDI -> "कौन सी library? Main Library या canteen के पास वाली library?"
    }

    fun confirmNavigation(lang: AppLanguage, destination: String): String = when (lang) {
        AppLanguage.TAMIL -> "$destination-க்கு walking route போடட்டுமா? ஆமாம் அல்லது வேண்டாம் சொல்லுங்க."
        AppLanguage.HINDI -> "क्या मैं $destination के लिए walking route शुरू करूँ? हाँ या नहीं बोलिए।"
    }

    fun confirmCall(lang: AppLanguage, contact: String): String = when (lang) {
        AppLanguage.TAMIL -> "$contact-க்கு call பண்ணட்டுமா? ஆமாம் அல்லது வேண்டாம் சொல்லுங்க."
        AppLanguage.HINDI -> "क्या मैं $contact को call लगाऊँ? हाँ या नहीं बोलिए।"
    }

    fun confirmWhatsApp(lang: AppLanguage, contact: String, message: String): String = when (lang) {
        AppLanguage.TAMIL -> "$contact-க்கு WhatsApp-ல '$message' அப்படின்னு draft open பண்ணட்டுமா?"
        AppLanguage.HINDI -> "क्या मैं $contact के लिए WhatsApp पर '$message' draft खोलूँ?"
    }

    fun routeReadyWaitingMotion(lang: AppLanguage, destination: String, etaMinutes: Int): String = when (lang) {
        AppLanguage.TAMIL -> "$destination-க்கு route தயார். சுமார் $etaMinutes நிமிடம் நடக்கணும். நடக்க ஆரம்பிச்சதும் வழி சொல்றேன், அல்லது Start Guidance தட்டுங்க."
        AppLanguage.HINDI -> "$destination का route तैयार है, करीब $etaMinutes मिनट पैदल। चलना शुरू करते ही मार्गदर्शन शुरू होगा, या Start Guidance दबाएँ।"
    }

    fun walkingGuidanceCue(lang: AppLanguage, maneuver: String, distanceMeters: Int): String = when (lang) {
        AppLanguage.TAMIL -> "$distanceMeters மீட்டர்ல $maneuver. சாலை கடப்பதையும் தடைகளையும் நீங்க கவனமா பாருங்க."
        AppLanguage.HINDI -> "$distanceMeters मीटर में $maneuver। सड़क पार करते समय और रास्तों की बाधाओं पर खुद ध्यान दें।"
    }

    fun gpsUnreliablePaused(lang: AppLanguage): String = when (lang) {
        AppLanguage.TAMIL -> "GPS signal சரியா இல்லை. துல்லியமான வழி சொல்வதை தற்காலிகமா நிறுத்தியிருக்கேன்."
        AppLanguage.HINDI -> "GPS signal कमजोर है। सटीक दिशा बताना अभी रोका गया है।"
    }

    fun nearArrivalEntranceOffer(lang: AppLanguage, destination: String): String = when (lang) {
        AppLanguage.TAMIL -> "நீங்க $destination பக்கத்துல வந்துட்டீங்க. நின்னு 'Find the entrance' சொன்னீங்கன்னா வாசல் கண்டுபிடிக்க உதவுறேன்."
        AppLanguage.HINDI -> "आप $destination के पास पहुँच गए हैं। रुक कर 'Find the entrance' बोलें, मैं प्रवेश द्वार ढूँढने में मदद करूँगी।"
    }

    fun askStopAndPanHead(lang: AppLanguage, destination: String): String = when (lang) {
        AppLanguage.TAMIL -> "தயவுசெய்து அங்கேயே நின்னு, தலையை மெதுவா இடது பக்கம் இருந்து வலது பக்கம் திருப்புங்க. $destination board தேடுறேன்."
        AppLanguage.HINDI -> "कृपया वहीं रुकें और सिर को धीरे-धीरे बाएँ से दाएँ घुमाएँ। मैं $destination का board देख रही हूँ।"
    }

    fun viewUnclear(lang: AppLanguage): String = when (lang) {
        AppLanguage.TAMIL -> "படம் தெளிவா இல்லை. கொஞ்சம் வெளிச்சமான இடத்துக்கு அல்லது நேரா நின்னு மறுபடியும் கேளுங்க."
        AppLanguage.HINDI -> "दृश्य साफ नहीं है। कृपया थोड़ा रुककर या रोशनी में फिर से पूछें।"
    }

    fun cancelled(lang: AppLanguage): String = when (lang) {
        AppLanguage.TAMIL -> "சரி, ரத்து பண்ணிட்டேன்."
        AppLanguage.HINDI -> "ठीक है, रद्द कर दिया।"
    }

    fun stopped(lang: AppLanguage): String = when (lang) {
        AppLanguage.TAMIL -> "சரி, நிறுத்திட்டேன்."
        AppLanguage.HINDI -> "ठीक है, रोक दिया।"
    }

    fun didNotUnderstand(lang: AppLanguage): String = when (lang) {
        AppLanguage.TAMIL -> "மன்னிக்கவும், புரியல. மறுபடியும் தெளிவா சொல்லுங்க."
        AppLanguage.HINDI -> "माफ कीजिए, समझ नहीं आया। कृपया फिर से बोलिए।"
    }

    fun serviceFailure(lang: AppLanguage, detail: String): String = when (lang) {
        AppLanguage.TAMIL -> "சேவை இணைப்புல சிக்கல்: $detail. கீழே உள்ள touch button-ஐயும் பயன்படுத்தலாம்."
        AppLanguage.HINDI -> "सेवा से जुड़ने में समस्या: $detail। आप नीचे दिए touch buttons भी इस्तेमाल कर सकते हैं।"
    }

    fun sosCountdown(lang: AppLanguage, seconds: Int, contactName: String): String = when (lang) {
        AppLanguage.TAMIL -> "அவசர SOS! $seconds விநாடில $contactName-க்கு தகவல் அனுப்பப்படும். நிறுத்த Cancel சொல்லுங்க."
        AppLanguage.HINDI -> "आपातकालीन SOS! $seconds सेकंड में $contactName को संदेश भेजा जाएगा। रोकने के लिए Cancel बोलें।"
    }

    fun fallCheckPrompt(lang: AppLanguage): String = when (lang) {
        AppLanguage.TAMIL -> "விழுந்த மாதிரி தெரியுது. நீங்க நலமா இருக்கீங்களா? 'I am okay' சொல்லுங்க."
        AppLanguage.HINDI -> "लगता है आप गिर गए हैं। क्या आप ठीक हैं? 'I am okay' बोलिए।"
    }
}
