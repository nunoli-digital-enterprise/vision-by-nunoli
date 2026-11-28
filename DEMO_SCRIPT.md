# VISION by NUNOLI — 3-Minute YouTube Demo Script

**Total Target Time:** 2:45 (under 3:00 limit)

---

### 0:00 – 0:30 | Problem & Intro
- **Show**: Title + blind-first UI on Android / `http://localhost:3000`.
- **Say**: "2.2 billion people live with vision impairment, and in India most regional speakers mix Tamil or Hindi with English. Existing tools force rigid English commands or cluttered screens. **VISION by NUNOLI** is a hands-free, voice-activated smart eye."

### 0:30 – 1:15 | Live Smart Eye (Camera + Voice, Zero Typing)
- **Show**: Tap **START SMART EYE (Voice + Camera)** on `http://localhost:3000` (or **SPEAK TO VISION** on Android).
- **Say**: Ask *"Munnadi enna irukku?"* / *"Saamne kya hai?"* -> show live camera frame analysis and spoken Tamil/Hindi reply.
- **Show**: Tap **READ TEXT** (offline ML Kit OCR) and **LIGHT / COLOR** (real-time luminance + color).

### 1:15 – 2:00 | Campus Walking Journey + Entrance Check + WhatsApp
- **Show** (Android APK): Say *"Library-ku polam"* -> VISION asks *"Which library?"* -> say *"the one near the canteen"* -> confirm -> show step-motion auto-start & *"Find the entrance"* aiming cues.
- **Show**: Receive a WhatsApp message -> hear it read aloud -> say *"Reply to that message"* -> confirm with *"Send"* (`RemoteInput` reply submitted).

### 2:00 – 2:45 | Settings → Integrations, SOS & Zero-Key Docker
- **Show**: Open **Caregiver Setup → Settings → Integrations** on Android: masked Keystore tokens, provider **Test** buttons, and **Reset & Sign Out**.
- **Show**: Trigger **SOS HELP** (5-second spoken countdown) and **Cancel**.
- **Close**: Show `docker compose up --build` starting on port `3000` with zero `.env` or secret keys.
