# VISION by NUNOLI — Pitch Deck (Text-First Outline for PDF)

> Export this outline to PDF (e.g., via Google Slides, Keynote, or Pandoc/Marp) keeping all key points as readable text.

---

## Slide 1: Title
**VISION by NUNOLI**
Voice-Activated Smart Eye for Blind & Low-Vision People
*Hands-free Tamil, Hindi, and English assistance on Android + Ray-Ban Meta Gen 2*

---

## Slide 2: Problem & Solution
**Problem**
- Blind and low-vision pedestrians struggle with last-10-meter entrance finding, reading printed labels/signs, and navigating noisy streets in regional languages.
- Most assistive apps force rigid English-only commands or cluttered visual menus.

**Solution**
- **VISION by NUNOLI** pairs an Android phone with camera-equipped glasses (**Ray-Ban Meta Gen 2** via Meta Wearables DAT).
- Speaks and understands natural **Tamil, Hindi, and code-mixed English** (*"Library-ku polam"*, *"Munnadi enna irukku?"*, *"Saamne kya hai?"*).
- Provides **spoken scene descriptions**, **offline printed text reading (ML Kit OCR)**, **in-app walking guidance** (Google Navigation SDK + motion-start), **stationary entrance aiming**, **hands-free WhatsApp read & RemoteInput reply**, **Spotify playback**, **real Open-Meteo weather**, **haptic feedback**, and **SOS with countdown & SMS delivery status**.

---

## Slide 3: Who It Is For & Market Size
**Target Users**
- Blind and low-vision commuters, college students, and elderly users in India and Tamil/Hindi-speaking communities.
- Caregivers and families configuring trusted SOS contacts and safety preferences.

**Scale of Need**
- Globally, **2.2 billion** people have vision impairment (WHO), including **~43 million** blind and **~295 million** with moderate-to-severe vision impairment.
- India alone has an estimated **~4.95 million** blind people and **~70 million** with vision impairment, where regional-language code-mixing (Tamil/Hindi + English) is the everyday norm.

---

## Slide 4: What It Depends On (Services, Costs & Fallbacks)
- **Speech & Conversational AI**: **Sarvam AI** (`saaras:v4` codemix STT, `sarvam-105b-conversations` chat NLU, `bulbul:v3` TTS).
  - *If costly or unavailable*: Automatic fallback to on-device Android `TextToSpeech` + browser `SpeechSynthesis`, local `MultilingualIntentParser`, and offline ML Kit / Tesseract.js OCR so core safety and reading still work.
- **Vision**: **Gemini 2.5 Flash** (optional backend VLM) + **on-device COCO-SSD object detection**, **ML Kit / Tesseract.js OCR**, and **pixel luminance/color analysis** (all working with zero API keys; frames remain transient in memory).
- **Wearable Camera**: **Meta Wearables Device Access Toolkit** (`mwdat-core`, `mwdat-camera`) for Ray-Ban Meta Gen 2, abstracted behind `GlassesCameraSource` so lower-cost glasses can be plugged in later.
- **Navigation & Weather**: **Google Navigation SDK** (Android) + **OpenStreetMap Nominatim / OSRM** (web companion) + **Open-Meteo** live weather (free, no key required).

---

## Slide 5: Launch Plan
1. **Campus & Blind-Association Pilot (Months 1–2)**: Partner with 20–30 blind/low-vision college students and local blind welfare associations in Tamil Nadu & NCR to test Tamil/Hindi code-mixed speech, locked-phone wake reliability, and campus entrance finding.
2. **Hardware Accessibility Expansion (Months 3–4)**: Support lower-cost camera glasses and phone-chest-mount mode via the `GlassesCameraSource` interface so users don't need expensive eyewear.
3. **Caregiver & Community Growth (Months 5–6)**: Launch caregiver onboarding packs, offline regional language packs, and NGO/university accessibility sponsorships.
