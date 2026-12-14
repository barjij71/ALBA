#!/usr/bin/env python3
"""ALBA Termux voice service (Hassan 2026-12-13).
Localhost-only: Alba POSTs text, gets MP3 back (edge-tts).
Delta updates: Alba installs this file only when VERSION changes.
"""
import asyncio, json
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import edge_tts

VERSION = "6"
PORT = 8765
ALLOWED_VOICES = {
    "ar-SA-ZariyahNeural",
    "ar-MA-MounaNeural",
    "ar-EG-SalmaNeural",
    "ar-LB-LaylaNeural",
    "ar-AE-FatimaNeural",
    "ar-DZ-AminaNeural",
    "ar-TN-ReemNeural",
    "ar-JO-SanaNeural",
    "ar-KW-NouraNeural",
    "ar-QA-AmalNeural",
    "ar-SY-AmanyNeural",
    "ar-IQ-RanaNeural",
    "ar-BH-LailaNeural",
    "ar-OM-AyshaNeural",
    "ar-LY-ImanNeural",
    "ar-YE-MaryamNeural",
    "en-US-AriaNeural", "fr-FR-DeniseNeural",
}
VOICES = {"ar": "ar-SA-ZariyahNeural", "en": "en-US-AriaNeural", "fr": "fr-FR-DeniseNeural"}

_nabra = None
def synth_nabra(text):
    """Local Nabra Arabic female voice (Hassan 2026-12-14)."""
    global _nabra
    import io, struct, wave
    if _nabra is None:
        import sherpa_onnx
        base = "/data/data/com.termux/files/home/nabra-82m-arabic-int8"
        cfg = sherpa_onnx.OfflineTtsConfig(model=sherpa_onnx.OfflineTtsModelConfig(
            kokoro=sherpa_onnx.OfflineTtsKokoroModelConfig(
                model=base + "/model.int8.onnx", voices=base + "/voices.bin",
                tokens=base + "/tokens.txt", data_dir=base + "/espeak-ng-data",
                lang="ar"), num_threads=4))
        _nabra = sherpa_onnx.OfflineTts(cfg)
    text = text.replace("ألبا", "أَلْبَا").replace("البا", "أَلْبَا")
    audio = _nabra.generate(text, sid=0, speed=0.9)
    buf = io.BytesIO()
    with wave.open(buf, "wb") as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(audio.sample_rate)
        w.writeframes(b"".join(struct.pack("<h", max(-32767, min(32767, int(x * 32767)))) for x in audio.samples))
    return buf.getvalue()

_tiny = None
TINY_VOICES = {"tiny-a000": 0, "tiny-nf2": 2, "tiny-sf1": 4, "tiny-pf4": 6}
def synth_tiny(text, voice):
    """Local tiny-voca Arabic female voices (Hassan 2026-12-14)."""
    global _tiny
    import io, struct, sys, wave
    if _tiny is None:
        sys.path.insert(0, "/data/data/com.termux/files/home/tiny-voca")
        from code import text as tx
        import numpy as np, onnxruntime as ort
        sess = ort.InferenceSession(
            "/data/data/com.termux/files/home/tiny-voca/onnx/model.onnx",
            providers=["CPUExecutionProvider"])
        _tiny = (tx, np, sess)
    tx, np, sess = _tiny
    ph = tx.phonemize(text.replace("ألبا", "أَلْبَا"))
    out = sess.run(None, {
        "tokens": np.array([ph.ids], dtype=np.int64),
        "stress": np.array([ph.stress], dtype=np.int64),
        "voice": np.array([TINY_VOICES[voice]], dtype=np.int64),
        "speed": np.array([1.0], dtype=np.float32),
        "pitch_shift": np.array([0.0], dtype=np.float32),
        "pitch_range": np.array([1.0], dtype=np.float32)})[0]
    buf = io.BytesIO()
    with wave.open(buf, "wb") as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(24000)
        w.writeframes(b"".join(struct.pack("<h", max(-32767, min(32767, int(x * 32767)))) for x in out.flatten()))
    return buf.getvalue()

async def synth(text, voice, rate):
    audio = b""
    async for chunk in edge_tts.Communicate(text, voice, rate=rate).stream():
        if chunk["type"] == "audio":
            audio += chunk["data"]
    return audio

class Handler(BaseHTTPRequestHandler):
    def log_message(self, *a): pass
    def do_GET(self):
        if self.path == "/version":
            body = json.dumps({"service": "alba-voice", "version": VERSION}).encode()
            self.send_response(200); self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(body))); self.end_headers()
            self.wfile.write(body)
        else:
            self.send_response(404); self.end_headers()
    def do_POST(self):
        if self.path != "/speak":
            self.send_response(404); self.end_headers(); return
        try:
            data = json.loads(self.rfile.read(int(self.headers.get("Content-Length", 0))))
            text = (data.get("text") or "").strip()
            lang = data.get("lang", "ar")
            # Arabic text always gets the Arabic voice, whatever
            # lang the caller sent (app language en + Arabic
            # sample made the English voice fail, 2026-12-14).
            if any("\u0600" <= ch <= "\u06ff" for ch in text):
                lang = "ar"
            rate = data.get("rate", "+0%")
            if not text: raise ValueError("empty text")
            voice = data.get("voice") or ""
            if voice == "nabra":
                audio = synth_nabra(text)
            elif voice in TINY_VOICES:
                audio = synth_tiny(text, voice)
            else:
                if voice not in ALLOWED_VOICES:
                    voice = VOICES.get(lang, VOICES["ar"])
                audio = asyncio.run(asyncio.wait_for(synth(text, voice, rate), timeout=25))
            if not audio: raise ValueError("no audio")
            self.send_response(200); self.send_header("Content-Type", "audio/mpeg")
            self.send_header("Content-Length", str(len(audio))); self.end_headers()
            self.wfile.write(audio)
        except Exception as e:
            body = json.dumps({"error": str(e)}).encode()
            self.send_response(500); self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(body))); self.end_headers()
            self.wfile.write(body)

if __name__ == "__main__":
    ThreadingHTTPServer(("127.0.0.1", PORT), Handler).serve_forever()
