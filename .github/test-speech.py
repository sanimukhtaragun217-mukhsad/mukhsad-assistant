# Speaks each command with a computer voice and checks what the offline engine hears.
# This finds words the engine does not know; it cannot judge a real person's accent.
import json, subprocess, sys, wave
from vosk import Model, KaldiRecognizer

lines = [l.strip() for l in open("app/src/main/assets/commands.txt") if l.strip()]
apps = ["whats app", "facebook", "g mail", "you tube", "tick tock", "chrome", "phone", "camera"]
phrases = lines + ["open " + a for a in apps]
model = Model(sys.argv[1])
grammar = json.dumps(phrases + ["[unk]"])
wrong = 0
for phrase in phrases:
    subprocess.run(["espeak-ng", "-v", "en-us", "-s", "140", "-w", "/tmp/a.wav", phrase], check=True)
    subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-i", "/tmp/a.wav", "-af", "apad=pad_dur=1",
                    "-ar", "16000", "-ac", "1", "/tmp/b.wav"], check=True)
    w = wave.open("/tmp/b.wav")
    rec = KaldiRecognizer(model, 16000, grammar)
    heard = []
    while data := w.readframes(4000):
        if rec.AcceptWaveform(data):
            heard.append(json.loads(rec.Result())["text"])
    heard.append(json.loads(rec.FinalResult())["text"])
    text = " ".join(t for t in heard if t)
    if text != phrase:
        wrong += 1
        print(f"HEARD {text!r} FOR {phrase!r}")
print(f"SPEECH RESULT: {len(phrases) - wrong} of {len(phrases)} correct")
