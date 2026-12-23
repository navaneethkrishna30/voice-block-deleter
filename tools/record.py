"""Shows block names one at a time and records you saying them. Ctrl+C stops early and keeps what you did.

Everything stays on this computer, in the "voice" folder next to this one.
"""
import json
import pathlib
import subprocess
import time

ROOT = pathlib.Path(__file__).resolve().parent.parent
OUT = ROOT / "voice"
OUT.mkdir(exist_ok=True)
SECONDS = 2.2

FIRST = ["andesite", "diorite", "granite", "tuff", "calcite", "dripstone", "amethyst", "basalt", "blackstone", "ore",
         "copper", "clay", "mud", "ice", "obsidian", "crafting table", "furnace", "chest", "bed", "torch", "glass"]
SENTENCES = ["where are you guys", "come here bro", "okay let's go", "I'm going back home", "help me I'm dying",
             "what are you doing", "wait for me", "yeah yeah I know", "that was so close", "do you have any food",
             "there is an enderman", "we need more iron ore", "look at this andesite", "dig through the tuff",
             "I found some diorite here"]

data = json.loads((ROOT / "src/main/resources/voice-block-deleter-default.json").read_text())
names = [(w.get("say") or w["soundsLike"])[0] for w in data["words"]]
todo = FIRST + [n for n in names if n not in FIRST]
mic = subprocess.run(["pactl", "get-default-source"], capture_output=True, text=True).stdout.strip()

print(f"\nMicrophone: {mic}")
print(f"Say each word once, normally, when it appears. {len(todo)} words, then {len(SENTENCES)} short sentences.")
print(f"About {round((len(todo) * SECONDS + len(SENTENCES) * 3.5) / 60)} minutes. Ctrl+C stops early and still counts.\n")
input("Press Enter to start...")

stamp = time.strftime("%H%M%S")
audio = OUT / f"{stamp}.raw"
marks = []
rec = subprocess.Popen(["parecord", "--raw", "--rate=16000", "--channels=1", "--format=s16le", "--latency-msec=30",
                        str(audio)])
while not audio.exists() or audio.stat().st_size == 0:
    if rec.poll() is not None:
        raise SystemExit("Could not open the microphone.")
    time.sleep(0.05)
start = time.monotonic()
try:
    for i, text in enumerate(todo + SENTENCES):
        marks.append({"text": text, "sentence": i >= len(todo), "at": time.monotonic() - start})
        print(f"\033[2J\033[H\n\n\n        \033[1;32m{text.upper()}\033[0m\n\n\n        {i + 1} of {len(todo) + len(SENTENCES)}")
        time.sleep(3.5 if i >= len(todo) else SECONDS)
except KeyboardInterrupt:
    pass
end = time.monotonic() - start
time.sleep(0.5)
rec.terminate()
rec.wait()
(OUT / f"{stamp}.json").write_text(json.dumps({"mic": mic, "end": end, "marks": marks}))

peak = 0
raw = audio.read_bytes()
for i in range(0, len(raw) - 1, 32):
    peak = max(peak, abs(int.from_bytes(raw[i:i + 2], "little", signed=True)))
print("\033[2J\033[H\nSaved. Thank you!" if peak > 1000 else "\nSaved, but it is very quiet. Is the right microphone selected?")
