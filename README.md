# VISION by NUNOLI — Android Prototype

A voice-activated smart-eye Android prototype for blind and low-vision users, built with **Kotlin**, **Jetpack Compose**, **Coroutines / StateFlow**, **DataStore**, **Sarvam Saaras v4 (`codemix`)**, **Sarvam Bulbul TTS**, **Meta Wearables Device Access Toolkit (Ray-Ban Meta Gen 2)**, and **Google Navigation SDK for Android**.

---

## Architecture Overview

- **Voice & Natural Language (`com.nunoli.vision.voice`)**
  - `WakeWordDetectorImpl` + `WakeWordForegroundService`: Dedicated `"Hey VISION"` wake-phrase detector kept separate from command transcription, with a foreground microphone service (`FOREGROUND_SERVICE_MICROPHONE`) and partial wake lock for locked-screen testing. Includes an explicit `wakeWhileLockedVerified` flag in DataStore so pocket mode is only claimed after on-device lock-screen verification.
  - `SarvamSpeechClient`: Calls `/api/stt` (`saaras:v4`, `mode=codemix`, `ta-IN` / `hi-IN`, `keyterms`) and `/api/tts` (`bulbul:v4-flash`) via the backend proxy. Automatically pauses wake/command recognition while VISION speaks (`isSpeaking`) and falls back to on-device Android TTS if the backend is offline.
  - `MultilingualIntentParser`: Allowlist-based parser handling Tamil, Hindi, Tanglish, Hinglish, and mixed English (e.g., `"Library-ku polam"`, `"Library chalo"`, `"Amma-ku call podu"`, `"Mummy ko call lagao"`, `"Munnadi enna irukku?"`, `"Saamne kya hai?"`), preserving names/places/messages and maintaining short context for follow-ups (`"the one near the canteen"`), confirmations, `repeat`, `cancel`, and `stop`.
- **Smart Glasses & Vision (`com.nunoli.vision.vision`)**
  - `GlassesCameraSource` interface with three implementations:
    1. `MetaWearablesCameraSource` (`mwdat-core` + `mwdat-camera`) for **Ray-Ban Meta Gen 2**.
    2. `RecordedFeedCameraSource` (labeled **Recorded Test Feed**) for deterministic testing without glasses.
    3. `GenericStreamCameraSource` for future lower-cost glasses with a documented SDK or local stream.
  - `SceneAnalyzer`: Transient-only frame handling (`isTransient = true`, never persisted to disk), scene description & follow-ups, and `"Find the entrance"` stationary head-panning + ML Kit OCR text-region aiming cues.
- **In-App Pedestrian Navigation (`com.nunoli.vision.navigation`)**
  - `WalkingNavigationEngine`: Phone GPS (`FusedLocationProviderClient`) + `Google Navigation SDK` (`TravelMode.WALKING`), step/acceleration motion trigger to start guidance automatically (plus manual `Start Guidance`), GPS accuracy guard (`>30m` pauses precise cues), `"Where am I?"`, `"What's the next turn?"`, and near-arrival entrance check offer. Includes a clearly labeled **Sample Campus Route** fallback when a live Maps Navigation API key is not yet provisioned.
- **Everyday Actions & SOS (`com.nunoli.vision.actions`, `com.nunoli.vision.sos`)**
  - Time, GPS location, weather (`/api/weather` with labeled sample fallback), traffic (labeled sample), phone calls (`READ_CONTACTS` + `CALL_PHONE`/`ACTION_DIAL`), WhatsApp drafts (announces final Send tap required in WhatsApp), and music search.
  - `SosManager`: Trusted contact, opt-in GPS location sharing, 5-second audible countdown, voice/touch cancellation, real `SmsManager` `SENT`/`DELIVERED` broadcast callbacks, and simulated fall check (`"Are you okay?"`) with automatic escalation disabled unless explicitly opted in.
- **Backend Proxy (`backend/server.py`)**
  - FastAPI proxy keeping `SARVAM_API_KEY` and `GEMINI_API_KEY` off the Android APK.

---

## Hardware vs. Simulated Status

| Component | Status in This Build |
|---|---|
| Android Kotlin + Compose build & unit tests | **Compiled & verified** via Gradle (`assembleDebug`, `testDebugUnitTest`) |
| Keystore-backed token storage & Settings → Integrations | **Implemented & compiled** (`KeystoreTokenStore`, `IntegrationsManager`) |
| Multilingual intent parser & campus journey | **Verified** in unit tests (Tamil + Hindi + code-mixed English) |
| WhatsApp hands-free read & `RemoteInput` reply | **Implemented** (`WhatsAppNotificationListenerService`); requires two phones + Notification Access to verify live |
| Sarvam Saaras v4 & Bulbul TTS integration | **Implemented** via `backend/server.py`; requires `SARVAM_API_KEY` at runtime |
| Live Weather (Open-Meteo) | **Implemented** via `backend/server.py` (no key needed) |
| Spotify playback & observed state | **Implemented** (`SpotifyController`); requires Spotify Client ID + OAuth token |
| Ray-Ban Meta Gen 2 (`mwdat-core` / `mwdat-camera`) | **Integrated** against official SDK; **blocked** on physical glasses pairing on-device |
| New WhatsApp chat without tap | **Blocked by Android/WhatsApp** (no documented hands-free send API for arbitrary new chats; app announces limitation) |
| Recorded Test Feed & Sample Campus Route | **Simulated (labeled)** for testing without glasses or live Maps Navigation API key |
| Locked-screen `"Hey VISION"` wake | **Implemented** with foreground service; **must be verified on physical phone** |
| Fall detection escalation | **Simulated** in safe non-dispatching mode; real auto-escalation requires opt-in + verified SMS delivery |

---

## Quick Start (One-Command Docker — Zero Keys Required)

```bash
docker compose up --build
```
Open **http://localhost:3000** in your browser to see the **VISION by NUNOLI** Eyes-Free Companion main screen immediately — **no `.env` file or secret keys required**. Optional keys can be copied from [`.env.example`](.env.example).

---

## How to Test on Your Phone

1. **Start the Backend Proxy** (on your Mac, same Wi-Fi as phone):
   ```bash
   cd backend
   python3 -m venv .venv && source .venv/bin/activate
   pip install -r requirements.txt
   export SARVAM_API_KEY="your_sarvam_key"
   export GEMINI_API_KEY="your_gemini_key"   # optional, for live VLM scene descriptions
   uvicorn server:app --host 0.0.0.0 --port 8787
   ```
   In the app's **Backend Proxy** card, set the URL to `http://<your-mac-local-ip>:8787` (or `http://10.0.2.2:8787` on an Android emulator).

2. **Install the Debug APK on Your Phone**:
   ```bash
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```
   *(If using Google Navigation SDK live routing, set `MAPS_API_KEY` in your environment before building.)*

3. **Run the Campus Journey & Locked-Phone Verification**:
   - Grant Microphone, Location, Activity Recognition, Bluetooth, Contacts/Phone, and SMS permissions.
   - Choose **தமிழ் (Tamil)** or **हिन्दी (Hindi)**.
   - Tap **Start Listening**, lock the phone screen, say **"Hey VISION"**, and verify you hear the listening tone before checking the *Verified 'Hey VISION' wake while phone locked* box.
   - Select **Recorded Test Feed (Labeled Sample)** (or **Ray-Ban Meta Gen 2** if paired) and tap **Connect Feed**.
   - Test **"Library-ku polam"** / **"Library chalo"** → **"the one near the canteen"** → **"Aamam"** / **"Haan"** → walk or tap **Start Guidance** → **Next Waypoint** → **"Find the entrance"**.
