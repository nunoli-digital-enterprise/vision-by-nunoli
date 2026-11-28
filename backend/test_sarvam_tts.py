import os
from pathlib import Path
from sarvamai import SarvamAI
from sarvamai.play import save

env_path = Path(__file__).resolve().parent.parent / ".env"
if env_path.exists() and "SARVAM_API_KEY" not in os.environ:
    for line in env_path.read_text().splitlines():
        if line.startswith("SARVAM_API_KEY="):
            os.environ["SARVAM_API_KEY"] = line.split("=", 1)[1].strip()

client = SarvamAI(api_subscription_key=os.environ["SARVAM_API_KEY"])

response = client.text_to_speech.convert(
    text="வணக்கம்! VISION by NUNOLI தயார். முன்னாடி என்ன இருக்கு என்று கேளுங்க.",
    language_code="ta-IN",
    model="bulbul:v3",
)

out_file = Path(__file__).resolve().parent / "sarvam_test_ta.wav"
save(response, str(out_file))
print(f"Saved Tamil Bulbul audio to {out_file.name} ({out_file.stat().st_size} bytes)")
