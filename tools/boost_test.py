"""boost_test.py SCORE THREADS: score the recordings from record.py with block names boosted by SCORE (0 = as shipped).

Run it with ~/.cache/voice-block-deleter-test/venv/bin/python.
"""
import glob
import importlib.util
import json
import pathlib
import re
import sys
import time

import numpy as np
import sherpa_onnx

score, threads = float(sys.argv[1]), int(sys.argv[2])
spec = importlib.util.spec_from_file_location("trytool", pathlib.Path(__file__).with_name("try.py"))
T = importlib.util.module_from_spec(spec)
spec.loader.exec_module(T)
m = glob.glob(str(T.CACHE / "sherpa-onnx-nemo-parakeet*"))[0] + "/"
here = T.ROOT / "voice"
words = json.loads((T.ROOT / "src/main/resources/voice-block-deleter-default.json").read_text())["words"]
kw = dict(encoder=m + "encoder.int8.onnx", decoder=m + "decoder.int8.onnx", joiner=m + "joiner.int8.onnx",
          tokens=m + "tokens.txt", num_threads=threads, model_type="nemo_transducer")
if score > 0:
    vocab = here / "bpe.vocab"
    toks = [l.rsplit(" ", 1) for l in open(m + "tokens.txt", encoding="utf-8").read().splitlines()]
    vocab.write_text("".join(f"{t}\t{-float(i)}\n" for t, i in toks if not t.startswith("<")), encoding="utf-8")
    names = sorted({s for w in words for s in w.get("say", []) if len(s) > 2} | {"ore"})
    hot = here / f"hot{score}.txt"
    hot.write_text("".join(f"{n}\n{n[0].upper() + n[1:]}\n" for n in names))
    kw.update(decoding_method="modified_beam_search", hotwords_file=str(hot), hotwords_score=score,
              modeling_unit="bpe", bpe_vocab=str(vocab), max_active_paths=4)
r = sherpa_onnx.OfflineRecognizer.from_transducer(**kw)
times = []


def text(x):
    x = x * min(20, 0.7 / max(float(np.abs(x).max()), 1e-3))
    t = time.time()
    s = r.create_stream()
    s.accept_waveform(16000, np.concatenate([x, np.zeros(4800, np.float32)]).astype(np.float32))
    r.decode_stream(s)
    times.append(time.time() - t)
    return s.result.text.strip()


def load(f):
    return np.fromfile(f, "<i2").astype(np.float32) / 32768


matcher = T.Matcher()
sentences = {"there is an enderman": "end stone", "we need more iron ore": "iron", "look at this andesite": "andesite",
             "dig through the tuff": "tuff", "I found some diorite here": "diorite"}
recording = sorted(here.glob("*.json"))[-1]
meta = json.load(open(recording))["marks"]
x, seg = load(recording.with_suffix(".raw")), T.Segmenter()
heard = [[] for _ in meta]
for i in range(0, len(x) - 320, 320):
    p = seg.feed(x[i:i + 320])
    if p is not None:
        a, b = (i - len(p)) / 16000 + 0.3, i / 16000 - 0.4
        first = max([0] + [k for k, w in enumerate(meta) if w["at"] <= a])
        t = text(p)
        for k in {first} | {k for k, w in enumerate(meta) if a <= w["at"] + 0.2 < b}:
            heard[k].append(t)
exact = right = false = 0
miss = []
for w, h in zip(meta, heard):
    want = sentences.get(w["text"], "none") if w["sentence"] else w["text"]
    got = {n for t in h for n, _ in matcher.find(t)}
    said = " ".join(re.sub("[^a-z ]", "", t.lower()) for t in h)
    if want == "none":
        false += bool(got)
        if got:
            miss.append(f"FALSE {w['text']}: {h}")
    else:
        right += want in got
        exact += w["text"].split()[-1].lower() in said if w["sentence"] else w["text"] in said
        if want not in got:
            miss.append(f"{want}: {' / '.join(h)}")
noise = [(pathlib.Path(f).name, t) for f in glob.glob(str(here / "noise/*.raw"))[:8] for t in [text(load(f)[:96000])] if matcher.find(t)]
print(f"boost {score}: {right} right, {exact} heard word for word, false on {false} plain sentences, noise hits {noise}, "
      f"median {np.median(times) * 1000:.0f} ms, worst {max(times) * 1000:.0f} ms")
for f in sorted(glob.glob(str(T.OUT / "*.jsonl"))):
    print("  tester:", " | ".join(f"{(e.get('want') or e['heard'])}={text(load(T.OUT / e['audio']))}" for e in map(json.loads, open(f))))
print("  missed:", " | ".join(miss))
