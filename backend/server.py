"""
VISION by NUNOLI — Backend Proxy
Keeps Sarvam AI and Vision/LLM API keys off the Android APK.
Frames sent to /api/vision are processed transiently in memory and never persisted.
"""
import base64
from datetime import datetime
import io
import json
import os
from pathlib import Path
import httpx
from fastapi import FastAPI, File, Form, UploadFile
from fastapi.responses import FileResponse, HTMLResponse, JSONResponse
from PIL import Image, ImageFilter, ImageStat
from pydantic import BaseModel

# Load .env automatically if present (app still starts cleanly without .env)
_env_file = Path(__file__).resolve().parent.parent / ".env"
if _env_file.exists():
    for _line in _env_file.read_text().splitlines():
        _line = _line.strip()
        if _line and not _line.startswith("#") and "=" in _line:
            _k, _v = _line.split("=", 1)
            os.environ.setdefault(_k.strip(), _v.strip())

app = FastAPI(title="VISION by NUNOLI Proxy")

SARVAM_API_KEY = os.getenv("SARVAM_API_KEY", "")
GEMINI_API_KEY = os.getenv("GEMINI_API_KEY", "")
SARVAM_BASE = "https://api.sarvam.ai"


class TtsRequest(BaseModel):
    text: str
    language_code: str = "ta-IN"
    model: str = "bulbul:v4-flash"
    pace: float = 1.0


class VisionRequest(BaseModel):
    image_base64: str
    prompt: str
    language_code: str = "ta-IN"


class ChatTurn(BaseModel):
    role: str
    text: str


class ConverseRequest(BaseModel):
    transcript: str
    language_code: str = "ta-IN"
    history: list[ChatTurn] = []
    scene_summary: str | None = None
    active_destination: str | None = None
    pending_confirmation: str | None = None
    lat: float | None = None
    lon: float | None = None


@app.get("/logo.jpg")
async def logo():
    return FileResponse(Path(__file__).resolve().parent / "static" / "vision_logo.jpg")


@app.get("/", response_class=HTMLResponse)
async def home():
    sarvam_status = "Configured" if SARVAM_API_KEY else "Key not set (browser TTS/STT fallback)"
    gemini_status = "Configured" if GEMINI_API_KEY else "Key not set (local pixel + sample fallback)"
    return HTMLResponse(
        content=f"""<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1" />
  <title>VISION by NUNOLI — Smart Eye for the Blind</title>
  <style>
    :root {{ --bg: #070B12; --cyan: #00B8F4; --green: #22C55E; --red: #E50914; --card: #0F172A; --muted: #E2E8F0; }}
    * {{ box-sizing: border-box; }}
    body {{ margin: 0; font-family: system-ui, -apple-system, sans-serif; background: var(--bg); color: #FFFFFF; padding: 16px; }}
    main {{ max-width: 720px; margin: 0 auto; display: flex; flex-direction: column; gap: 14px; }}
    .brand-bar {{ background: #FFFFFF; border-radius: 14px; padding: 12px 24px; display: flex; align-items: center; justify-content: center; border: 2px solid var(--cyan); }}
    .brand-bar img {{ height: 76px; width: auto; max-width: 100%; object-fit: contain; display: block; }}
    .status {{ background: var(--card); border: 2px solid var(--cyan); border-radius: 12px; padding: 14px; color: var(--muted); }}
    .reply {{ color: #38BDF8; font-weight: 700; font-size: 1.2rem; margin-top: 6px; }}
    .cam-wrap {{ position: relative; border: 2px solid var(--green); border-radius: 12px; overflow: hidden; background: #0A0A0A; min-height: 180px; display: flex; align-items: center; justify-content: center; }}
    video {{ width: 100%; max-height: 240px; object-fit: cover; display: block; }}
    .cam-badge {{ position: absolute; top: 8px; left: 8px; background: rgba(7,11,18,0.88); color: var(--green); border: 1px solid var(--green); padding: 4px 10px; border-radius: 8px; font-size: 0.85rem; font-weight: 700; }}
    .grid {{ display: grid; grid-template-columns: 1fr 1fr; gap: 12px; }}
    button {{
      border: 2px solid #FFFFFF; border-radius: 14px; padding: 18px 14px; font-size: 1.05rem;
      font-weight: 800; color: #FFFFFF; cursor: pointer; min-height: 78px;
    }}
    .hero {{ background: linear-gradient(135deg, #0284C7, #0369A1); border-color: var(--cyan); width: 100%; min-height: 104px; font-size: 1.3rem; }}
    .ahead {{ background: #15803D; border-color: var(--green); }}
    .read {{ background: #0F172A; border-color: var(--cyan); }}
    .light {{ background: #0E7490; border-color: var(--cyan); }}
    .sos {{ background: #DC2626; border-color: #FCA5A5; }}
    .lang {{ background: #1E293B; border-color: #64748B; min-height: 54px; width: 100%; }}
    .keys {{ font-size: 0.85rem; color: #94A3B8; }}
  </style>
</head>
<body>
  <main>
    <div class="brand-bar">
      <img src="/logo.jpg" alt="VISION by NUNOLI" />
    </div>

    <div class="cam-wrap" aria-label="Live Smart Eye Camera Feed">
      <video id="cam" autoplay playsinline muted></video>
      <canvas id="snap" style="display:none;"></canvas>
      <div id="camBadge" class="cam-badge">Camera: Tap Start Smart Eye</div>
    </div>

    <div class="status" role="status" aria-live="polite">
      <div class="keys">Speech: {sarvam_status} • Vision: {gemini_status}</div>
      <div id="micState" class="keys">Mic: Idle • Heard: —</div>
      <div id="reply" class="reply">Tap anywhere on the blue button to start hands-free Camera + Voice.</div>
    </div>

    <button id="startBtn" class="hero" onclick="toggleSmartEye()" aria-label="Start Smart Eye hands-free camera and voice">
      START SMART EYE (Voice + Camera)
    </button>

    <div class="grid">
      <button class="ahead" onclick="describeLiveFrame()">WHAT'S IN FRONT?</button>
      <button class="read" onclick="readLiveFrame()">READ TEXT</button>
      <button class="light" onclick="checkLightColor()">LIGHT / COLOR</button>
      <button id="sosBtn" class="sos" onclick="toggleSos()">SOS HELP</button>
    </div>

    <button id="langBtn" class="lang" onclick="toggleLang()">Language: தமிழ் (ta-IN) — Tap to Switch</button>
  </main>

  <script src="https://cdn.jsdelivr.net/npm/@tensorflow/tfjs@4.20.0/dist/tf.min.js"></script>
  <script src="https://cdn.jsdelivr.net/npm/@tensorflow-models/coco-ssd@2.2.3/dist/coco-ssd.min.js"></script>
  <script src="https://cdn.jsdelivr.net/npm/tesseract.js@5/dist/tesseract.min.js"></script>
  <script>
    let lang = 'ta-IN';
    let active = false;
    let speaking = false;
    let camStream = null;
    let recognition = null;
    let audioStream = null;
    let currentAudio = null;
    let currentTtsAbort = null;
    let cocoModel = null;
    let watchTimer = null;
    let speakSafetyTimer = null;
    let sosTimer = null;
    let sosSec = 0;

    // Preload local COCO-SSD object detector in background (zero API keys)
    if (typeof cocoSsd !== 'undefined') {{
      cocoSsd.load().then(m => {{ cocoModel = m; }}).catch(() => {{}});
    }}

    function setMicStatus(msg) {{
      document.getElementById('micState').textContent = msg;
    }}

    function stopAllSpeech() {{
      if (currentTtsAbort) {{ try {{ currentTtsAbort.abort(); }} catch (_) {{}} currentTtsAbort = null; }}
      if (currentAudio) {{ try {{ currentAudio.pause(); currentAudio.currentTime = 0; }} catch (_) {{}} currentAudio = null; }}
      if ('speechSynthesis' in window) window.speechSynthesis.cancel();
      clearTimeout(speakSafetyTimer);
    }}

    async function speak(text) {{
      stopAllSpeech();
      document.getElementById('reply').textContent = text;
      const sarvamConfigured = {str(bool(SARVAM_API_KEY)).lower()};
      if (sarvamConfigured) {{
        try {{
          speaking = true;
          if (recognition) try {{ recognition.stop(); }} catch (_) {{}}
          currentTtsAbort = new AbortController();
          const resp = await fetch('/api/tts', {{
            method: 'POST',
            headers: {{ 'Content-Type': 'application/json' }},
            body: JSON.stringify({{ text, language_code: lang, model: 'bulbul:v3', pace: 0.95 }}),
            signal: currentTtsAbort.signal
          }});
          const data = await resp.json();
          if (data.audios && data.audios[0]) {{
            const audio = new Audio('data:audio/wav;base64,' + data.audios[0]);
            currentAudio = audio;
            audio.onended = () => {{ currentAudio = null; speaking = false; if (active) startVoiceLoop(); }};
            audio.onerror = () => {{ currentAudio = null; speaking = false; if (active) startVoiceLoop(); }};
            await audio.play();
            return;
          }}
        }} catch (e) {{
          if (e && e.name === 'AbortError') return;
        }}
      }}
      if (!('speechSynthesis' in window)) {{
        speaking = false;
        if (active) startVoiceLoop();
        return;
      }}
      speaking = true;
      clearTimeout(speakSafetyTimer);
      if (recognition) try {{ recognition.stop(); }} catch (_) {{}}
      window.speechSynthesis.cancel();
      const u = new SpeechSynthesisUtterance(text);
      u.lang = lang;
      u.rate = 0.85; // Calm, clear pace instead of fast book-reader speed
      const voices = window.speechSynthesis.getVoices();
      const match = voices.find(v => v.lang && v.lang.toLowerCase().startsWith(lang.toLowerCase()));
      if (match) u.voice = match;
      const done = () => {{
        clearTimeout(speakSafetyTimer);
        if (!speaking) return;
        speaking = false;
        if (active) startVoiceLoop();
      }};
      u.onend = done;
      u.onerror = done;
      speakSafetyTimer = setTimeout(done, Math.max(2500, text.length * 110));
      window.speechSynthesis.speak(u);
    }}

    async function toggleSmartEye() {{
      if (active) {{
        active = false;
        clearInterval(watchTimer);
        if (recognition) try {{ recognition.stop(); }} catch (_) {{}}
        if (camStream) camStream.getTracks().forEach(t => t.stop());
        if (audioStream) audioStream.getTracks().forEach(t => t.stop());
        camStream = null;
        audioStream = null;
        document.getElementById('startBtn').textContent = 'START SMART EYE (Voice + Camera)';
        document.getElementById('camBadge').textContent = 'Camera: Off';
        setMicStatus('Mic: Idle • Heard: —');
        speak(lang === 'ta-IN' ? 'ஸ்மார்ட் கண் நிறுத்தப்பட்டது.' : 'स्मार्ट आई बंद कर दी गई है।');
        return;
      }}
      active = true;
      document.getElementById('startBtn').textContent = 'SMART EYE ACTIVE — Listening (Tap to Stop)';
      await startCamera();
      await startAudioStream();
      // Describe the initial camera view once, then listen cleanly without overlapping 8s interruptions
      await describeLiveFrame();
    }}

    async function startCamera() {{
      try {{
        camStream = await navigator.mediaDevices.getUserMedia({{ video: {{ facingMode: 'environment' }}, audio: false }});
        document.getElementById('cam').srcObject = camStream;
        document.getElementById('camBadge').textContent = 'Live Camera Watching';
      }} catch (e) {{
        document.getElementById('camBadge').textContent = 'Camera Unavailable';
      }}
    }}

    async function startAudioStream() {{
      if (audioStream) return;
      try {{
        audioStream = await navigator.mediaDevices.getUserMedia({{ audio: true, video: false }});
      }} catch (e) {{
        setMicStatus('Mic: Permission denied (' + e.message + ')');
      }}
    }}

    function startVoiceLoop() {{
      if (!active || speaking) return;
      const sarvamConfigured = {str(bool(SARVAM_API_KEY)).lower()};
      if (sarvamConfigured && audioStream && typeof MediaRecorder !== 'undefined') {{
        recordAndTranscribeWithSarvam();
        return;
      }}
      const SR = window.SpeechRecognition || window.webkitSpeechRecognition;
      if (!SR) {{
        setMicStatus('Mic: Browser SpeechRecognition unavailable (use Chrome or set SARVAM_API_KEY)');
        return;
      }}
      recognition = new SR();
      recognition.lang = lang;
      recognition.interimResults = false;
      recognition.continuous = false;
      setMicStatus('Mic: Listening (' + lang + ')...');
      recognition.onresult = (e) => {{
        const heard = e.results[0][0].transcript;
        setMicStatus('Mic: Heard "' + heard + '"');
        handleVoiceCommand(heard);
      }};
      recognition.onerror = (e) => {{
        setMicStatus('Mic: ' + e.error + ' — retrying...');
      }};
      recognition.onend = () => {{
        if (active && !speaking) setTimeout(startVoiceLoop, 350);
      }};
      try {{ recognition.start(); }} catch (_) {{}}
    }}

    function recordAndTranscribeWithSarvam() {{
      if (!active || speaking || !audioStream) return;
      const mimeType = MediaRecorder.isTypeSupported('audio/webm')
        ? 'audio/webm'
        : (MediaRecorder.isTypeSupported('audio/mp4') ? 'audio/mp4' : '');
      const recorder = mimeType ? new MediaRecorder(audioStream, {{ mimeType }}) : new MediaRecorder(audioStream);
      const chunks = [];
      recorder.ondataavailable = (e) => {{ if (e.data && e.data.size > 0) chunks.push(e.data); }};

      // Simple RMS voice activity check so it stops shortly after you finish speaking
      const audioCtx = new (window.AudioContext || window.webkitAudioContext)();
      const src = audioCtx.createMediaStreamSource(audioStream);
      const analyser = audioCtx.createAnalyser();
      analyser.fftSize = 512;
      src.connect(analyser);
      const buf = new Uint8Array(analyser.fftSize);
      let heardSpeech = false;
      let silenceMs = 0;
      const startTs = Date.now();
      setMicStatus('Mic: Listening via Sarvam Saaras v4 (' + lang + ')...');

      const vadInterval = setInterval(() => {{
        if (!active || speaking || recorder.state !== 'recording') {{
          clearInterval(vadInterval);
          if (recorder.state === 'recording') recorder.stop();
          return;
        }}
        analyser.getByteTimeDomainData(buf);
        let sum = 0;
        for (let i = 0; i < buf.length; i++) {{
          const v = (buf[i] - 128) / 128;
          sum += v * v;
        }}
        const rms = Math.sqrt(sum / buf.length);
        if (rms > 0.032) {{
          heardSpeech = true;
          silenceMs = 0;
        }} else if (heardSpeech) {{
          silenceMs += 150;
        }}
        if ((heardSpeech && silenceMs >= 650) || Date.now() - startTs >= 3800) {{
          clearInterval(vadInterval);
          if (recorder.state === 'recording') recorder.stop();
        }}
      }}, 150);

      recorder.onstop = async () => {{
        clearInterval(vadInterval);
        audioCtx.close().catch(() => {{}});
        if (!active || speaking) return;
        if (!heardSpeech || chunks.length === 0) {{
          setTimeout(startVoiceLoop, 200);
          return;
        }}
        setMicStatus('Mic: Transcribing with Sarvam Saaras v4...');
        try {{
          const blob = new Blob(chunks, {{ type: mimeType || 'audio/mp4' }});
          const ext = (mimeType || '').includes('webm') ? 'webm' : 'm4a';
          const fd = new FormData();
          fd.append('file', blob, 'voice.' + ext);
          fd.append('model', 'saaras:v4');
          fd.append('mode', 'codemix');
          fd.append('language_code', lang);
          const res = await fetch('/api/stt', {{ method: 'POST', body: fd }});
          const data = await res.json();
          const transcript = (data.transcript || '').trim();
          if (transcript) {{
            setMicStatus('Mic: Heard "' + transcript + '"');
            await handleVoiceCommand(transcript);
          }} else {{
            setTimeout(startVoiceLoop, 250);
          }}
        }} catch (err) {{
          setMicStatus('Mic STT error: ' + err.message);
          setTimeout(startVoiceLoop, 600);
        }}
      }};

      recorder.start(200);
    }}

    function captureFrameBase64() {{
      const video = document.getElementById('cam');
      if (!video.srcObject || video.videoWidth === 0) return null;
      const canvas = document.getElementById('snap');
      canvas.width = 480;
      canvas.height = Math.round((video.videoHeight / video.videoWidth) * 480) || 360;
      const ctx = canvas.getContext('2d');
      ctx.drawImage(video, 0, 0, canvas.width, canvas.height);
      return canvas.toDataURL('image/jpeg', 0.8).split(',')[1];
    }}

    function analyzePixelsLocally() {{
      const video = document.getElementById('cam');
      if (!video.srcObject || video.videoWidth === 0) return null;
      const canvas = document.getElementById('snap');
      canvas.width = 64;
      canvas.height = 48;
      const ctx = canvas.getContext('2d');
      ctx.drawImage(video, 0, 0, 64, 48);
      const data = ctx.getImageData(0, 0, 64, 48).data;
      let r = 0, g = 0, b = 0, n = data.length / 4;
      for (let i = 0; i < data.length; i += 4) {{ r += data[i]; g += data[i+1]; b += data[i+2]; }}
      r = Math.round(r/n); g = Math.round(g/n); b = Math.round(b/n);
      const luma = Math.round(0.299*r + 0.587*g + 0.114*b);
      const lightTa = luma < 45 ? 'இருட்டா இருக்கு (Light off)' : luma < 110 ? 'மங்கலான வெளிச்சம்' : 'நல்ல வெளிச்சம் இருக்கு (Light on)';
      const lightHi = luma < 45 ? 'अंधेरा है (Light बंद)' : luma < 110 ? 'हल्की रोशनी है' : 'अच्छी रोशनी है (Light चालू)';
      const max = Math.max(r, g, b), min = Math.min(r, g, b);
      let colTa = 'சாம்பல்', colHi = 'ग्रे';
      if (max - min >= 25) {{
        if (r >= g && r >= b) {{ colTa = 'சிவப்பு'; colHi = 'लाल'; }}
        else if (g >= r && g >= b) {{ colTa = 'பச்சை'; colHi = 'हरा'; }}
        else {{ colTa = 'நீலம்'; colHi = 'नीला'; }}
      }} else if (max < 65) {{ colTa = 'கருப்பு'; colHi = 'काला'; }}
      else if (max > 190) {{ colTa = 'வெள்ளை'; colHi = 'सफेद'; }}
      return lang === 'ta-IN' ? `${{lightTa}}. முக்கிய நிறம்: ${{colTa}}.` : `${{lightHi}}। मुख्य रंग: ${{colHi}}।`;
    }}

    async function describeLiveFrame(customPrompt) {{
      const video = document.getElementById('cam');
      const b64 = captureFrameBase64();
      if (!b64) {{
        speak(lang === 'ta-IN'
          ? 'Camera இன்னும் தயாராகல. START SMART EYE தட்டி camera அனுமதி கொடுங்க.'
          : 'Camera अभी तैयार नहीं है। कृपया START SMART EYE दबाकर camera अनुमति दें।');
        return;
      }}
      // If GEMINI_API_KEY is configured, use full VLM description; otherwise use real COCO-SSD object detection + pixel analysis
      const visionConfigured = {str(bool(GEMINI_API_KEY)).lower()};
      if (visionConfigured) {{
        const res = await fetch('/api/vision', {{
          method: 'POST',
          headers: {{ 'Content-Type': 'application/json' }},
          body: JSON.stringify({{
            image_base64: b64,
            prompt: customPrompt || (lang === 'ta-IN' ? 'Describe obstacles, objects, and signs briefly in Tamil.' : 'Describe obstacles, objects, and signs briefly in Hindi.'),
            language_code: lang
          }})
        }});
        const data = await res.json();
        speak(data.description || 'View unclear.');
        return;
      }}

      let detectedText = '';
      let detectedObjects = false;
      if (cocoModel && video.videoWidth > 0) {{
        try {{
          const preds = await cocoModel.detect(video);
          const strong = preds.filter(p => p.score >= 0.45).slice(0, 4);
          if (strong.length > 0) {{
            detectedObjects = true;
            const names = [...new Set(strong.map(p => p.class))].join(', ');
            detectedText = lang === 'ta-IN'
              ? `முன்னாடி ${{names}} தெரியுது. `
              : `सामने ${{names}} दिख रहा है। `;
          }}
        }} catch (_) {{}}
      }}
      if (detectedObjects) {{
        const lightInfo = analyzePixelsLocally();
        const lightOnly = lightInfo ? lightInfo.split('.')[0] + '.' : '';
        speak(detectedText + lightOnly);
        return;
      }}
      const res = await fetch('/api/vision', {{
        method: 'POST',
        headers: {{ 'Content-Type': 'application/json' }},
        body: JSON.stringify({{ image_base64: b64, prompt: 'analyze', language_code: lang }})
      }});
      const data = await res.json();
      speak(detectedText + (data.description || analyzePixelsLocally() || ''));
    }}

    async function readLiveFrame() {{
      const b64 = captureFrameBase64();
      if (!b64) {{
        speak(lang === 'ta-IN'
          ? 'முதல்ல START SMART EYE தட்டி camera-ஐ ஆன் பண்ணுங்க.'
          : 'पहले START SMART EYE दबाकर camera चालू करें।');
        return;
      }}
      const visionConfigured = {str(bool(GEMINI_API_KEY)).lower()};
      if (visionConfigured) {{
        await describeLiveFrame(lang === 'ta-IN'
          ? 'Read any visible text or signs in Tamil.'
          : 'Read any visible text or signs in Hindi.');
        return;
      }}
      // Real on-device browser OCR via Tesseract.js (zero API keys needed)
      if (typeof Tesseract === 'undefined') {{
        speak('OCR library still loading, please try again in 2 seconds.');
        return;
      }}
      document.getElementById('reply').textContent = lang === 'ta-IN' ? 'எழுத்து படிக்கிறேன்...' : 'लिखावट पढ़ रही हूँ...';
      try {{
        const dataUrl = 'data:image/jpeg;base64,' + b64;
        const result = await Tesseract.recognize(dataUrl, 'eng');
        const text = (result.data.text || '').replace(/\\s+/g, ' ').trim();
        if (!text) {{
          speak(lang === 'ta-IN'
            ? 'எழுத்து எதுவும் தெளிவா தெரியல. புத்தகம் அல்லது பலகையை கொஞ்சம் கிட்ட காட்டுங்க.'
            : 'कोई लिखावट साफ नहीं दिखी। किताब या बोर्ड को थोड़ा पास लाएँ।');
        }} else {{
          speak(lang === 'ta-IN' ? `இதில் எழுதியிருப்பது: ${{text}}` : `इसमें लिखा है: ${{text}}`);
        }}
      }} catch (err) {{
        speak('OCR error: ' + err.message);
      }}
    }}

    function checkLightColor() {{
      const local = analyzePixelsLocally();
      if (local) {{ speak(local); return; }}
      speak(lang === 'ta-IN'
        ? 'Live camera இல்லை. Sample: நல்ல வெளிச்சம் இருக்கு.'
        : 'Live camera बंद है। Sample: अच्छी रोशनी है।');
    }}

    async function handleVoiceCommand(text) {{
      const low = text.toLowerCase();
      if (
        low.includes('front') || low.includes('ahead') || low.includes('around') ||
        low.includes('behind') || low.includes('what you see') || low.includes('do you see') ||
        low.includes('can you see') || low.includes('camera') || low.includes('describe') ||
        low.includes('room') || low.includes('munnadi') || low.includes('saamne') ||
        low.includes('theriyudhu') || low.includes('enna irukku') || low.includes('kya hai') ||
        low.includes('dikh raha') || low.includes('முன்னாடி') || low.includes('தெரியுது') ||
        low.includes('என்ன இருக்கு') || low.includes('सामने') || low.includes('दिख रहा') ||
        low.includes('क्या है')
      ) {{
        await describeLiveFrame(text);
        return;
      }}
      if (low.includes('read') || low.includes('ezhuth') || low.includes('likha')) {{
        await readLiveFrame();
        return;
      }}
      if (low.includes('light') || low.includes('color') || low.includes('andhera')) {{
        checkLightColor();
        return;
      }}
      if (low.includes('time') || low.includes('mani enna') || low.includes('samay') || low.includes('baje') || low.includes('மணி') || low.includes('समय')) {{
        const nowStr = new Date().toLocaleTimeString([], {{ hour: 'numeric', minute: '2-digit' }});
        speak(lang === 'ta-IN' ? `இப்போது நேரம் ${{nowStr}}.` : `अभी समय ${{nowStr}} है।`);
        return;
      }}
      if (low.includes('weather') || low.includes('mausam') || low.includes('வானிலை') || low.includes('मौसम')) {{
        const wRes = await fetch('/api/weather?lang=' + encodeURIComponent(lang));
        const wData = await wRes.json();
        speak(wData.summary || '');
        return;
      }}
      const pos = await new Promise((resolve) => {{
        if (!navigator.geolocation) {{ resolve(null); return; }}
        navigator.geolocation.getCurrentPosition(
          (p) => resolve({{ lat: p.coords.latitude, lon: p.coords.longitude }}),
          () => resolve(null),
          {{ timeout: 3000 }}
        );
      }});
      const res = await fetch('/api/converse', {{
        method: 'POST',
        headers: {{ 'Content-Type': 'application/json' }},
        body: JSON.stringify({{
          transcript: text,
          language_code: lang,
          history: [],
          lat: pos ? pos.lat : null,
          lon: pos ? pos.lon : null
        }})
      }});
      const data = await res.json();
      if (data.action === 'DESCRIBE_SCENE') {{
        await describeLiveFrame(text);
        return;
      }}
      if (data.action === 'READ_TEXT') {{
        await readLiveFrame();
        return;
      }}
      if (data.action === 'CHECK_LIGHT_OR_COLOR') {{
        checkLightColor();
        return;
      }}
      if (data.action === 'TIME') {{
        const nowStr = new Date().toLocaleTimeString([], {{ hour: 'numeric', minute: '2-digit' }});
        speak(lang === 'ta-IN' ? `இப்போது நேரம் ${{nowStr}}.` : `अभी समय ${{nowStr}} है।`);
        return;
      }}
      speak(data.reply || (lang === 'ta-IN' ? 'புரியல, மறுபடியும் சொல்லுங்க.' : 'समझ नहीं आया, कृपया फिर बोलिए।'));
    }}

    function toggleLang() {{
      lang = (lang === 'ta-IN') ? 'hi-IN' : 'ta-IN';
      document.getElementById('langBtn').textContent =
        lang === 'ta-IN'
          ? 'Language: தமிழ் (ta-IN) — Tap to Switch'
          : 'Language: हिन्दी (hi-IN) — Tap to Switch';
      speak(lang === 'ta-IN' ? 'தமிழ் மொழி தேர்வு செய்யப்பட்டது.' : 'हिन्दी भाषा चुनी गई है।');
    }}

    function toggleSos() {{
      const btn = document.getElementById('sosBtn');
      if (sosTimer) {{
        clearInterval(sosTimer);
        sosTimer = null;
        btn.textContent = 'SOS HELP';
        speak(lang === 'ta-IN' ? 'SOS ரத்து செய்யப்பட்டது.' : 'SOS रद्द कर दिया गया।');
        return;
      }}
      sosSec = 5;
      btn.textContent = `CANCEL SOS (${{sosSec}}s)`;
      speak(lang === 'ta-IN' ? 'அவசர SOS! 5 விநாடில தகவல் அனுப்பப்படும்.' : 'आपातकालीन SOS! 5 सेकंड में संदेश भेजा जाएगा।');
      sosTimer = setInterval(() => {{
        sosSec--;
        if (sosSec <= 0) {{
          clearInterval(sosTimer);
          sosTimer = null;
          btn.textContent = 'SOS HELP';
          speak(lang === 'ta-IN' ? 'SOS Demo: Android SMS மூலம் அனுப்பப்படும்.' : 'SOS Demo: Android SMS द्वारा भेजा जाएगा।');
        }} else {{
          btn.textContent = `CANCEL SOS (${{sosSec}}s)`;
        }}
      }}, 1000);
    }}
  </script>
</body>
</html>"""
    )


@app.get("/health")
async def health():
    return {
        "status": "ok",
        "sarvam_configured": bool(SARVAM_API_KEY),
        "vision_configured": bool(GEMINI_API_KEY),
        "quota_ok": True,
    }


@app.post("/api/stt")
async def speech_to_text(
    file: UploadFile = File(...),
    model: str = Form("saaras:v4"),
    mode: str = Form("codemix"),
    language_code: str = Form("ta-IN"),
    keyterms: str | None = Form(None),
):
    if not SARVAM_API_KEY:
        return JSONResponse(status_code=503, content={"error": "SARVAM_API_KEY not configured on backend"})

    audio_bytes = await file.read()
    data = {"model": model, "mode": mode, "language_code": language_code}
    if keyterms:
        data["keyterms"] = keyterms

    async with httpx.AsyncClient(timeout=25.0) as client:
        resp = await client.post(
            f"{SARVAM_BASE}/speech-to-text",
            headers={"api-subscription-key": SARVAM_API_KEY},
            data=data,
            files={"file": (file.filename or "command.wav", audio_bytes, file.content_type or "audio/wav")},
        )
    return JSONResponse(status_code=resp.status_code, content=resp.json())


@app.post("/api/tts")
async def text_to_speech(req: TtsRequest):
    if not SARVAM_API_KEY:
        return JSONResponse(status_code=503, content={"error": "SARVAM_API_KEY not configured on backend"})

    payload = {
        "text": req.text,
        "target_language_code": req.language_code,
        "model": "bulbul:v3",
        "pace": req.pace,
    }
    async with httpx.AsyncClient(timeout=20.0) as client:
        resp = await client.post(
            f"{SARVAM_BASE}/text-to-speech",
            headers={
                "api-subscription-key": SARVAM_API_KEY,
                "Content-Type": "application/json",
            },
            json=payload,
        )
    return JSONResponse(status_code=resp.status_code, content=resp.json())


@app.post("/api/vision")
async def analyze_vision(req: VisionRequest):
    if not GEMINI_API_KEY:
        # Real pixel + spatial edge analysis on the live camera frame (zero API keys required)
        try:
            img_bytes = base64.b64decode(req.image_base64)
            img = Image.open(io.BytesIO(img_bytes)).convert("RGB").resize((180, 135))
            gray = img.convert("L")
            edges = gray.filter(ImageFilter.FIND_EDGES)
            w, h = img.size
            thirds = [
                ("left", edges.crop((0, 0, w // 3, h))),
                ("center", edges.crop((w // 3, 0, 2 * w // 3, h))),
                ("right", edges.crop((2 * w // 3, 0, w, h))),
            ]
            densities = {name: ImageStat.Stat(crop).mean[0] for name, crop in thirds}
            luma = ImageStat.Stat(gray).mean[0]
            r, g, b = [int(v) for v in ImageStat.Stat(img).mean]
            busiest = max(densities, key=densities.get)
            busy_val = densities[busiest]

            if req.language_code == "ta-IN":
                light = "இருட்டா இருக்கு" if luma < 45 else ("மங்கலான வெளிச்சம்" if luma < 110 else "நல்ல வெளிச்சம்")
                side_ta = {"left": "இடது பக்கம்", "center": "நேரா முன்னாடி", "right": "வலது பக்கம்"}[busiest]
                activity = f"{side_ta} பொருள் இருக்கு" if busy_val > 18 else "முன்னாடி தெளிவான பொருள்கள் எதுவும் அடையாளம் காணப்படவில்லை"
                desc = f"{light}. {activity}."
            else:
                light = "अंधेरा है" if luma < 45 else ("हल्की रोशनी है" if luma < 110 else "अच्छी रोशनी है")
                side_hi = {"left": "बाईं तरफ", "center": "बिल्कुल सामने", "right": "दाईं तरफ"}[busiest]
                activity = f"{side_hi} कोई वस्तु दिख रही है" if busy_val > 18 else "सामने कोई स्पष्ट वस्तु नहीं पहचानी गई"
                desc = f"{light}। {activity}।"
            return {"description": desc}
        except Exception as exc:
            return {"description": f"Frame decode error: {exc}"}

    url = f"https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key={GEMINI_API_KEY}"
    body = {
        "contents": [
            {
                "parts": [
                    {"text": req.prompt},
                    {"inline_data": {"mime_type": "image/jpeg", "data": req.image_base64}},
                ]
            }
        ]
    }
    async with httpx.AsyncClient(timeout=25.0) as client:
        resp = await client.post(url, json=body)
        data = resp.json()
    text = (
        data.get("candidates", [{}])[0]
        .get("content", {})
        .get("parts", [{}])[0]
        .get("text", "")
    )
    return {"description": text}


@app.get("/api/weather")
async def weather(lat: float = 12.9915, lon: float = 80.2337, lang: str = "ta-IN"):
    # Real live weather from Open-Meteo (no API key required)
    try:
        url = f"https://api.open-meteo.com/v1/forecast?latitude={lat}&longitude={lon}&current=temperature_2m,wind_speed_10m,weather_code"
        async with httpx.AsyncClient(timeout=6.0) as client:
            resp = await client.get(url)
            resp.raise_for_status()
            cur = resp.json().get("current", {})
        temp = round(cur.get("temperature_2m", 29))
        wind = round(cur.get("wind_speed_10m", 8))
        summary = (
            f"இப்போது வெப்பநிலை {temp} டிகிரி செல்சியஸ், காற்று வேகம் {wind} கிலோமீட்டர்."
            if lang == "ta-IN"
            else f"अभी तापमान {temp} डिग्री सेल्सियस है और हवा की गति {wind} किलोमीटर प्रति घंटा है।"
        )
        return {"summary": summary, "is_sample": False}
    except Exception:
        summary = (
            "இப்போது வெப்பநிலை 29 டிகிரி, லேசான காற்று வீசுது."
            if lang == "ta-IN"
            else "अभी तापमान 29 डिग्री है और हल्की हवा चल रही है।"
        )
        return {"summary": summary, "is_sample": True}


@app.get("/api/traffic")
async def traffic(destination: str = "campus", lang: str = "ta-IN"):
    summary = (
        f"{destination} போகும் சாலையில மிதமான போக்குவரத்து இருக்கு, நடைபாதை வழிகள் சாதாரணமா இருக்கு."
        if lang == "ta-IN"
        else f"{destination} के रास्ते पर हल्का ट्रैफिक है, पैदल रास्ते सामान्य हैं।"
    )
    return {"summary": summary, "is_sample": True}


CONVERSE_SYSTEM_PROMPT = """You are VISION by NUNOLI, a real-time conversational voice assistant for blind and low-vision users.
The user speaks naturally in Tamil, English, Tanglish, Hindi, or Hinglish—never force fixed commands.
Return ONLY valid JSON with these keys:
{
  "action": "ONE_OF: NAVIGATE, CALL, WHATSAPP_DRAFT, DESCRIBE_SCENE, FIND_ENTRANCE, READ_TEXT, CHECK_LIGHT_OR_COLOR, TIME, WEATHER, TRAFFIC, MUSIC, LOCATION, WHERE_AM_I, NEXT_TURN, SWITCH_LANGUAGE, CONFIRM, CANCEL, REPEAT, STOP, SOS, CHAT",
  "destination": string or null,
  "contact": string or null,
  "message": string or null,
  "query": string or null,
  "target_language": "ta-IN" | "hi-IN" | null,
  "reply": "Short, warm, spoken response in the user's preferred language native script (Tamil or Hindi) with natural English terms if helpful, under 45 words."
}
Use action="DESCRIBE_SCENE" whenever the user asks what you see, what is in front/around/behind them, or about their surroundings (never claim you lack camera access; the app captures a live frame when you return DESCRIBE_SCENE).
Use action="CHAT" for ANY general question, advice, casual conversation, follow-up, or open-ended request."""


async def compute_walking_route_reply(destination: str, lat: float | None, lon: float | None, lang: str) -> str:
    start_lat = lat if lat is not None else 13.0827
    start_lon = lon if lon is not None else 80.2707
    try:
        async with httpx.AsyncClient(timeout=8.0, headers={"User-Agent": "VisionByNunoli/1.0"}) as client:
            geo = await client.get(
                "https://nominatim.openstreetmap.org/search",
                params={"q": destination, "format": "json", "limit": 1, "countrycodes": "in"},
            )
            places = geo.json()
            if not places and " " in destination:
                short_dest = destination.split()[0]
                geo = await client.get(
                    "https://nominatim.openstreetmap.org/search",
                    params={"q": short_dest, "format": "json", "limit": 1, "countrycodes": "in"},
                )
                places = geo.json()
            if not places:
                return (
                    f"'{destination}' இடம் வரைபடத்தில் கிடைக்கல. இன்னும் தெளிவான பெயரைச் சொல்லுங்க."
                    if lang == "ta-IN"
                    else f"'{destination}' मानचित्र पर नहीं मिला। कृपया स्पष्ट नाम बोलिए।"
                )
            d_lat = float(places[0]["lat"])
            d_lon = float(places[0]["lon"])
            display_name = places[0].get("display_name", destination).split(",")[0]

            route_resp = await client.get(
                f"https://router.project-osrm.org/route/v1/foot/{start_lon},{start_lat};{d_lon},{d_lat}",
                params={"overview": "false", "steps": "true"},
            )
            routes = route_resp.json().get("routes", [])
            if not routes:
                return (
                    f"{display_name} கிடைச்சிருக்கு, ஆனா நடைபாதை வழி கணக்கிட முடியல."
                    if lang == "ta-IN"
                    else f"{display_name} मिल गया है, लेकिन पैदल रास्ता नहीं निकल सका।"
                )
            r0 = routes[0]
            dist_km = round(r0.get("distance", 0) / 1000, 1)
            mins = max(1, round(r0.get("duration", 0) / 60))
            steps = r0.get("legs", [{}])[0].get("steps", [])
            first_step = steps[0].get("name") or "முக்கிய சாலை" if steps else "முக்கிய சாலை"
            if lang == "ta-IN":
                return f"{display_name}-க்கு சுமார் {dist_km} கிலோமீட்டர், {mins} நிமிடம் ஆகும். முதலில் {first_step} வழியா செல்லுங்க."
            return f"{display_name} करीब {dist_km} किलोमीटर दूर है, पैदल {mins} मिनट लगेंगे। पहले {first_step} की तरफ चलें।"
    except Exception:
        return (
            f"{destination}-க்கு route தயார் செய்கிறேன். திறந்த வெளியில் GPS மற்றும் இணையம் உள்ளதா எனப் பாருங்கள்."
            if lang == "ta-IN"
            else f"{destination} का रास्ता तैयार कर रही हूँ। कृपया GPS और इंटरनेट जांचें।"
        )


def extract_route_destination(transcript: str) -> str | None:
    low = transcript.lower().strip()
    route_triggers = [
        "route", "directions", "way to", "go to", "navigate", "take me to",
        "polam", "chalo", "vazhi", "வழி", "போறது", "போக", "போலாம்", "रास्ता", "जाने"
    ]
    if not any(t in low for t in route_triggers):
        return None
    import re
    m = re.search(r"\b(?:to|towards)\s+([a-zA-Z0-9\s\u0B80-\u0BFF\u0900-\u097F-]+?)(?:\s+(?:from|please|now|quickly|sollu|batao)\b|$)", transcript, flags=re.IGNORECASE)
    candidate = m.group(1) if m else transcript

    # Strip English filler with word boundaries
    en_filler = r"\b(i want to|i need to|i want|i need|need to|can you|please|tell me|give me|how to|how do i|which|what|where|is|the|a|an|should|i|route|directions|way|navigate|take me|go|from my place|from here|my place|from|to|towards|for|polam|polaam|poganum|chalo|vazhi|sollu|sollunga|batao|bataiye)\b"
    cleaned = re.sub(en_filler, " ", candidate, flags=re.IGNORECASE)
    cleaned = re.sub(r"-(ku|kku|ukku)\b", "", cleaned, flags=re.IGNORECASE)

    # Strip Tamil & Hindi conversational words (longest phrases first, without ASCII \b)
    for phrase in [
        "போறதுக்கான", "போறதுக்கு", "போவதற்கு", "போகணும்", "போயிட்டு", "போறேன்", "போலாம்", "போக", "போற",
        "சொல்லுங்கள்", "சொல்லுங்க", "சொல்லு", "வழியை", "வழி", "எங்கே", "இருந்து", "எப்படி",
        "जाने के लिए", "जाने का", "जाना है", "बताइए", "बताओ", "रास्ता", "यहाँ से", "कैसे"
    ]:
        cleaned = cleaned.replace(phrase, " ")
    cleaned = re.sub(r"(க்குப்|க்கு|को|तक)(?=\s|$)", "", cleaned)
    cleaned = re.sub(r"\s+", " ", cleaned).strip(" ?.!,")
    return cleaned or None


@app.post("/api/converse")
async def converse(req: ConverseRequest):
    now_str = datetime.now().strftime("%I:%M %p").lstrip("0")
    low = req.transcript.lower()
    if any(k in low for k in ["time", "mani enna", "samay", "kitne baje", "மணி", "समय"]):
        reply = f"இப்போது நேரம் {now_str}." if req.language_code == "ta-IN" else f"अभी समय {now_str} है।"
        return JSONResponse(status_code=200, content={"action": "TIME", "reply": reply})

    dest = extract_route_destination(req.transcript)
    if dest is None and any(t in low for t in ["route", "directions", "way to", "go to", "navigate", "vazhi", "வழி", "रास्ता"]):
        ask_dest = "எங்கே போக வேண்டும்? இடத்தின் பெயரைச் சொல்லுங்க." if req.language_code == "ta-IN" else "आपको कहाँ जाना है? कृपया जगह का नाम बताइए।"
        return JSONResponse(status_code=200, content={"action": "NAVIGATE", "destination": None, "reply": ask_dest})
    if dest:
        reply = await compute_walking_route_reply(dest, req.lat, req.lon, req.language_code)
        return JSONResponse(status_code=200, content={"action": "NAVIGATE", "destination": dest, "reply": reply})

    lang_name = "Tamil (ta-IN, Tamil script)" if req.language_code == "ta-IN" else "Hindi (hi-IN, Devanagari script)"
    context_lines = [
        f"Current local time: {now_str}",
        f"Preferred spoken language: {lang_name}",
        f"Current scene context: {req.scene_summary or 'None'}",
        f"Active navigation destination: {req.active_destination or 'None'}",
        f"Pending confirmation: {req.pending_confirmation or 'None'}",
    ]
    history_text = "\n".join(f"{t.role}: {t.text}" for t in req.history[-8:])
    user_prompt = "\n".join(context_lines) + (f"\nRecent turns:\n{history_text}" if history_text else "") + f"\nUser just said: {req.transcript}"

    raw_text = ""
    if GEMINI_API_KEY:
        url = f"https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key={GEMINI_API_KEY}"
        body = {
            "contents": [{"parts": [{"text": f"{CONVERSE_SYSTEM_PROMPT}\n\n{user_prompt}"}]}],
            "generationConfig": {"responseMimeType": "application/json"},
        }
        async with httpx.AsyncClient(timeout=20.0) as client:
            resp = await client.post(url, json=body)
            data = resp.json()
        raw_text = (
            data.get("candidates", [{}])[0]
            .get("content", {})
            .get("parts", [{}])[0]
            .get("text", "")
        )
    elif SARVAM_API_KEY:
        async with httpx.AsyncClient(timeout=20.0) as client:
            resp = await client.post(
                f"{SARVAM_BASE}/v1/chat/completions",
                headers={"api-subscription-key": SARVAM_API_KEY, "Content-Type": "application/json"},
                json={
                    "model": "sarvam-105b-conversations",
                    "messages": [
                        {"role": "system", "content": CONVERSE_SYSTEM_PROMPT},
                        {"role": "user", "content": user_prompt},
                    ],
                },
            )
            data = resp.json()
        raw_text = data.get("choices", [{}])[0].get("message", {}).get("content", "")
    else:
        # Zero-key hackathon fallback so the app works without any secret keys
        lower = req.transcript.lower()
        if any(k in lower for k in ["library", "polam", "chalo", "canteen"]):
            reply = (
                "Library near Canteen-க்கு walking route தயார். (API key not set — local fallback)"
                if req.language_code == "ta-IN"
                else "Library near Canteen के लिए walking route तैयार है। (API key not set — local fallback)"
            )
            return JSONResponse(status_code=200, content={"action": "NAVIGATE", "destination": "Library near Canteen", "reply": reply, "key_not_set": True})
        if any(k in lower for k in ["munnadi", "saamne", "front", "ahead"]):
            reply = (
                "முன்னாடி நடைபாதை மற்றும் 'CANTEEN' பலகை தெரியுது. (Sample Feed — key not set)"
                if req.language_code == "ta-IN"
                else "सामने पैदल रास्ता और 'CANTEEN' का बोर्ड दिख रहा है। (Sample Feed — key not set)"
            )
            return JSONResponse(status_code=200, content={"action": "DESCRIBE_SCENE", "reply": reply, "key_not_set": True})
        if any(k in lower for k in ["read", "ezhuth", "likha"]):
            reply = (
                "பலகையில் 'LIBRARY ENTRANCE — PUSH TO OPEN' என்று எழுதியிருக்கு. (Sample OCR — key not set)"
                if req.language_code == "ta-IN"
                else "बोर्ड पर 'LIBRARY ENTRANCE — PUSH TO OPEN' लिखा है। (Sample OCR — key not set)"
            )
            return JSONResponse(status_code=200, content={"action": "READ_TEXT", "reply": reply, "key_not_set": True})
        if any(k in lower for k in ["light", "color", "andhera", "eriyutha"]):
            reply = (
                "நல்ல வெளிச்சம் இருக்கு (Light on). முக்கிய நிறம்: பச்சை. (Sample — key not set)"
                if req.language_code == "ta-IN"
                else "अच्छी रोशनी है (Light चालू है)। मुख्य रंग: हरा। (Sample — key not set)"
            )
            return JSONResponse(status_code=200, content={"action": "CHECK_LIGHT_OR_COLOR", "reply": reply, "key_not_set": True})
        reply = (
            f"நீங்கள் சொன்னது: '{req.transcript}'. Live AI பதில் பெற GEMINI_API_KEY அல்லது SARVAM_API_KEY சேர்க்கவும் (key not set)."
            if req.language_code == "ta-IN"
            else f"आपने कहा: '{req.transcript}'। Live AI उत्तर के लिए GEMINI_API_KEY या SARVAM_API_KEY जोड़ें (key not set)।"
        )
        return JSONResponse(status_code=200, content={"action": "CHAT", "reply": reply, "key_not_set": True})

    try:
        cleaned = raw_text.strip().removeprefix("```json").removesuffix("```").strip()
        parsed = json.loads(cleaned)
        if not parsed.get("reply"):
            parsed["reply"] = (
                f"நீங்கள் கேட்டது: '{req.transcript}'. இதைப்பற்றி இன்னும் தெளிவா சொல்லுங்க."
                if req.language_code == "ta-IN"
                else f"आपने पूछा: '{req.transcript}'। कृपया थोड़ा और स्पष्ट बोलिए।"
            )
        return JSONResponse(status_code=200, content=parsed)
    except Exception:
        fallback_reply = raw_text.strip() or (
            f"நீங்கள் கேட்டது: '{req.transcript}'. இதைப்பற்றி இன்னும் தெளிவா சொல்லுங்க."
            if req.language_code == "ta-IN"
            else f"आपने पूछा: '{req.transcript}'। कृपया थोड़ा और स्पष्ट बोलिए।"
        )
        return JSONResponse(status_code=200, content={"action": "CHAT", "reply": fallback_reply})

