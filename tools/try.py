"""Say anything: this shows what was heard and which blocks it would delete, and you mark it right or wrong.

Run: python3 tools/try.py
Nothing leaves this computer. Answers and audio go to voice/try/.
"""
import collections
import glob
import json
import os
import pathlib
import queue
import re
import subprocess
import sys
import threading
import time

CACHE = pathlib.Path.home() / ".cache/voice-block-deleter-test"
VENV = CACHE / "venv/bin/python"
if pathlib.Path(sys.prefix) != CACHE / "venv":
    os.execv(VENV, [str(VENV), *sys.argv])

import numpy as np
import sherpa_onnx

ROOT = pathlib.Path(__file__).resolve().parent.parent
OUT = ROOT / "voice/try"
FRAME = 320
START, END = 3.0, 2.0  # times louder than the background noise
UNBREAKABLE = set("""air cave_air void_air barrier bedrock light end_portal end_portal_frame end_gateway nether_portal
spawner trial_spawner vault dragon_egg command_block chain_command_block repeating_command_block structure_block
structure_void jigsaw test_block test_instance_block reinforced_deepslate item_frame glow_item_frame""".split())


def clean(text):
    return re.sub("[^a-z]+", " ", re.sub("['’]", "", text.lower())).strip()


class Matcher:
    """Same rules as WordMatcher.java, plus "alone" words that must be the whole phrase."""

    def __init__(self):
        words = json.loads((ROOT / "src/main/resources/voice-block-deleter-default.json").read_text())["words"]
        self.group, self.alone, triggers, patterns = {}, {}, {}, []
        for w in words:
            name = (w.get("say") or w["soundsLike"])[0]
            patterns += w["blocks"]
            for s in w.get("say", []):
                triggers[clean(s)] = " " not in s
                self.group[clean(s)] = name
            for s in w.get("soundsLike", []):
                for form in {s, s if s.endswith("s") else s + "s"}:
                    if clean(form) not in self.group:
                        triggers[clean(form)] = False
                        self.group[clean(form)] = name
            for s in w.get("alone", []):
                self.alone[clean(s)] = name
        covered = re.compile("|".join("(?:" + re.escape(p).replace(r"\*", ".*") + ")" for p in patterns))
        for b in (ROOT / "tools/blocks.txt").read_text().split():
            name = b.replace("_", " ")
            if b not in UNBREAKABLE and not covered.fullmatch(b) and name not in self.group:
                for form in {name, name if name.endswith("s") else name + "s"}:
                    triggers[form] = False
                    self.group[form] = name
        self.triggers = sorted(triggers.items(), key=lambda t: -len(t[0]))

    def find(self, spoken):
        """Returns [(block group, the word that caused it)]."""
        text = clean(spoken)
        if text in self.alone:
            return [(self.alone[text], text)]
        original = f" {text} "
        left, hits = original, {}
        for trigger, inside in self.triggers:
            needle, pad = (trigger, 0) if inside else (f" {trigger} ", 1)
            at = left.find(needle)
            while at >= 0:
                a, b = at + pad, at + pad + len(trigger)
                said = original[original.rfind(" ", 0, a + 1) + 1:original.find(" ", b)]
                hits.setdefault(self.group[trigger], said)
                left = left[:a] + "|" * (b - a) + left[b:]
                at = left.find(needle, at + 1)
        return list(hits.items())


class Segmenter:
    """Same rules as SpeechSegmenter.java, without the 6 second cut finesse."""

    def __init__(self):
        self.recent = collections.deque(maxlen=150)  # loudness of the last 3 seconds
        self.reset()

    def reset(self):
        self.frames, self.speaking = collections.deque(), False
        self.loud = self.quiet = self.voiced = 0

    def feed(self, frame):
        rms = float(np.sqrt(np.mean(frame ** 2)))
        self.recent.append(rms)
        # Background noise: the quietest tenth of the last 3 seconds, so speech barely moves it.
        noise = sorted(self.recent)[len(self.recent) // 10]
        loud = rms > max(0.004, noise * (END if self.speaking else START))
        self.frames.append(frame)
        self.loud, self.quiet = (self.loud + 1, 0) if loud else (0, self.quiet + 1)
        if not self.speaking:
            if self.loud >= 4:
                self.speaking, self.voiced = True, self.loud
            else:
                while len(self.frames) > 15:
                    self.frames.popleft()
            return None
        self.voiced += loud
        if self.quiet >= 20 or len(self.frames) >= 300:
            phrase = np.concatenate(self.frames) if self.voiced >= 7 else None
            self.reset()
            return phrase
        return None


class Speech:
    def __init__(self):
        m = glob.glob(str(CACHE / "sherpa-onnx-nemo-parakeet*"))[0] + "/"
        self.r = sherpa_onnx.OfflineRecognizer.from_transducer(
            encoder=m + "encoder.int8.onnx", decoder=m + "decoder.int8.onnx", joiner=m + "joiner.int8.onnx",
            tokens=m + "tokens.txt", num_threads=4, model_type="nemo_transducer")

    def text(self, x):
        x = x * min(20, 0.7 / max(float(np.abs(x).max()), 1e-3))
        s = self.r.create_stream()
        s.accept_waveform(16000, np.concatenate([x, np.zeros(4800, np.float32)]).astype(np.float32))
        self.r.decode_stream(s)
        return s.result.text.strip()


def replay(meta):
    """Plays a whole recording from record.py through, and checks which block each word would delete."""
    sentences = {"there is an enderman": "end stone", "we need more iron ore": "iron", "look at this andesite": "andesite",
                 "dig through the tuff": "tuff", "I found some diorite here": "diorite"}
    marks = json.loads(pathlib.Path(meta).read_text())["marks"]
    x = np.fromfile(meta.replace(".json", ".raw"), "<i2").astype(np.float32) / 32768
    speech, matcher, seg = Speech(), Matcher(), Segmenter()
    heard = [[] for _ in marks]
    joined = 0
    for i in range(0, len(x) - FRAME, FRAME):
        phrase = seg.feed(x[i:i + FRAME])
        if phrase is not None:
            begin = (i - len(phrase)) / 16000 + 0.3
            text, end = speech.text(phrase), i / 16000 - 0.4
            on = [k for k, m in enumerate(marks) if begin <= m["at"] + 0.2 < end or k == max([0] + [j for j, n in enumerate(marks) if n["at"] <= begin])]
            joined += len(on) > 1
            for k in on:
                heard[k].append(text)
    ok = silent = 0
    for m, h in zip(marks, heard):
        want = sentences.get(m["text"], "none") if m["sentence"] else m["text"]
        got = {name for t in h for name, _ in matcher.find(t)}
        good = not got if want == "none" else want in got
        ok += good
        silent += not h
        if not good:
            print("ok  " if good else "MISS", m["text"], "| heard:", h, "| deletes:", sorted(got))
    print(f"{ok} of {len(marks)} right, {silent} not heard at all, {joined} joined phrases")


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    print("Loading the speech model...")
    speech, matcher = Speech(), Matcher()
    speech.text(np.zeros(16000, np.float32))
    rec = subprocess.Popen(["parecord", "--raw", "--rate=16000", "--channels=1", "--format=s16le",
                            "--latency-msec=30"], stdout=subprocess.PIPE)
    frames, stamp = queue.Queue(), time.strftime("%m%d-%H%M%S")

    def read():
        while len(raw := rec.stdout.read(FRAME * 2)) == FRAME * 2:
            frames.put(np.frombuffer(raw, "<i2").astype(np.float32) / 32768)
        frames.put(None)

    threading.Thread(target=read, daemon=True).start()
    right, wrong, seg = 0, 0, Segmenter()
    print("\nSay a word or a phrase, stop, then answer. Ctrl+C when you are done.")
    try:
        while True:
            print("\n\033[1;36mListening...\033[0m", flush=True)
            phrase = None
            seg.reset()
            while not frames.empty():
                if frames.get() is None:
                    raise SystemExit("The microphone stopped.")
            while phrase is None:
                frame = frames.get()
                if frame is None:
                    raise SystemExit("The microphone stopped.")
                phrase = seg.feed(frame)
            heard = speech.text(phrase)
            if not heard:
                print("  (heard a sound, but no words)")
                continue
            hits = matcher.find(heard)
            print(f'  Heard:   "{heard}"')
            for name, said in hits:
                print(f"  Deletes: \033[1;32m{name.upper()}\033[0m" + (f'  (from "{said}")' if said != name else ""))
            if not hits:
                print("  Deletes: \033[1;33mnothing\033[0m")
            a = input("  Right? [Enter = yes, n = no, s = skip] ").strip().lower()
            if a.startswith("s"):
                continue
            entry = {"heard": heard, "hits": hits, "ok": not a.startswith("n")}
            if entry["ok"]:
                right += 1
            else:
                wrong += 1
                entry["said"] = input("  What did you really say? ").strip()
                entry["want"] = input("  What should it delete? [block name, Enter = nothing] ").strip()
            entry["audio"] = f"{stamp}-{right + wrong:03d}.raw"
            (phrase * 32767).astype("<i2").tofile(OUT / entry["audio"])
            with open(OUT / f"{stamp}.jsonl", "a") as f:
                f.write(json.dumps(entry) + "\n")
    except (KeyboardInterrupt, EOFError):
        print(f"\n\nSaved: {right} right, {wrong} wrong. Thank you!")
    finally:
        rec.terminate()


if __name__ == "__main__":
    replay(sys.argv[2]) if sys.argv[1:2] == ["--replay"] else main()
