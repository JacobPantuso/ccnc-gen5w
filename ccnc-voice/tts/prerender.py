#!/usr/bin/env python3
"""
Makes the bank: the replies known ahead of time (tts/phrases.py), said by Kokoro on the computer and stored as AAC,
so the unit plays them at once instead of making them on its slow CPU. Run by build.sh with tts/dl/venv's Python:

    prerender.py <java classes> <lexicon.bin> <model.onnx> <voice.style> <vocab.json> <cache dir> <out dir>

The phonemes of each sentence come from Phonemes.java itself (tts/Ipa.java). Each sound is kept in the cache dir by its
phonemes, so a build only makes the sentences that are new; sentences that sound the same share one. The unit has no
dictionary, so it looks each sound up by its sentence's text (Phonemes.key). Needs macOS's afconvert for AAC.
    prerender.py --lang fr|es <java classes> <venv-<lang> python> <model.onnx> <voice-fr.style> <vocab.json> <cache dir> <out dir>

French (the ccnc.voice.fr pack): the replies are tts/phrases_fr.py, cut into pieces by Phonemes.java (Ipa --pieces) and
written as phonemes by tts/ipa_fr.py with tts/dl/venv-fr's Python (espeak-ng, build-time only); use a cache dir of its
own (sounds no reply uses are removed from it).
Output: bank.<part>.dat (the AAC files one after another, a new part every PART bytes at most) and bank.idx
("key<TAB>part<TAB>offset<TAB>length" per line). Parts, because NEMESIS holds each file of a package in memory while it
installs it, and the ccNC Voice package carries the bank as files.
"""
import hashlib
import json
import multiprocessing
import os
import subprocess
import sys
import tempfile
import wave

import numpy as np

RATE, STYLE, MAX_TOKENS = 24000, 256, 510
TRIM_LEVEL, TRIM_KEEP = 0.003, 1200   # as the app once made them on the unit
AAC_RATE = 40000
_session = _style = _vocab = None


PART = 16 << 20   # bytes per bank part, at most


def init(model, style, vocab):
    global _session, _style, _vocab
    import onnxruntime as ort
    o = ort.SessionOptions()
    o.intra_op_num_threads = 1
    o.inter_op_num_threads = 1
    o.graph_optimization_level = ort.GraphOptimizationLevel.ORT_DISABLE_ALL   # as the app once made them on the unit
    _session = ort.InferenceSession(model, o, providers=["CPUExecutionProvider"])
    _style = np.fromfile(style, dtype="<f4").reshape(-1, STYLE)
    _vocab = json.load(open(vocab, encoding="utf-8"))


def render(job):
    ipa, path = job
    ids = [_vocab[c] for c in ipa if c in _vocab][:MAX_TOKENS]   # as Kokoro.java
    if not ids:
        return ipa, None
    tokens = np.array([[0] + ids + [0]], dtype=np.int64)
    row = min(len(ids), len(_style) - 1)
    audio = _session.run(None, {"tokens": tokens, "style": _style[row:row + 1],
                                "speed": np.ones(1, dtype=np.float32)})[0].reshape(-1)
    loud = np.nonzero(np.abs(audio) >= TRIM_LEVEL)[0]
    if len(loud) == 0:
        return ipa, None
    audio = audio[max(0, loud[0] - TRIM_KEEP):min(len(audio), loud[-1] + 1 + TRIM_KEEP)]
    pcm = np.clip(audio * 32767.0, -32768, 32767).astype("<i2")
    fd, wav = tempfile.mkstemp(suffix=".wav")
    os.close(fd)
    try:
        with wave.open(wav, "wb") as w:
            w.setnchannels(1)
            w.setsampwidth(2)
            w.setframerate(RATE)
            w.writeframes(pcm.tobytes())
        # AAC-LC, mono, 24 kHz, 40 kbit/s: Android 4.4 decodes it, and it keeps Kokoro's clarity
        subprocess.run(["afconvert", "-f", "m4af", "-d", "aac@%d" % RATE, "-b", str(AAC_RATE), wav, path + ".part"], check=True)
        os.replace(path + ".part", path)
    finally:
        os.remove(wav)
    return ipa, path


def main(classes, lexicon, model, style, vocab, cache, out, lang=None):
    here = os.path.dirname(os.path.abspath(__file__))
    phrases = subprocess.run([sys.executable, "-I", os.path.join(here, "phrases_%s.py" % lang if lang else "phrases.py")], check=True,
                             capture_output=True, text=True, encoding="utf-8").stdout
    if lang:   # lexicon: tts/dl/venv-<lang>'s Python, for ipa_<lang>.py
        pieces = subprocess.run(["java", "-cp", classes, "dev.ccnc.voice.Ipa", "--pieces"], input=phrases, check=True,
                                capture_output=True, text=True, encoding="utf-8").stdout
        lines = subprocess.run([lexicon, "-I", os.path.join(here, "ipa_%s.py" % lang)], input=pieces, check=True,
                               capture_output=True, text=True, encoding="utf-8").stdout.splitlines()
    else:
        lines = subprocess.run(["java", "-cp", classes, "dev.ccnc.voice.Ipa", lexicon], input=phrases, check=True,
                               capture_output=True, text=True, encoding="utf-8").stdout.splitlines()
    keys = {}   # Phonemes.key -> phonemes: the app finds a sound by its sentence's text
    for line in lines:
        k, _, p = line.partition("\t")
        if p.strip():
            keys[k] = p
    ipa = sorted(set(keys.values()))
    os.makedirs(cache, exist_ok=True)
    # a sound is made again when the model, the voice, the trimming or the encoding changes
    how = repr((RATE, TRIM_LEVEL, TRIM_KEEP, AAC_RATE, os.path.getsize(model))).encode()
    salt = hashlib.sha1(open(model, "rb").read(1 << 20) + open(style, "rb").read() + how).hexdigest()[:12]
    path = {p: os.path.join(cache, hashlib.sha1((salt + p).encode("utf-8")).hexdigest() + ".m4a") for p in ipa}
    todo = [(p, path[p]) for p in ipa if not os.path.isfile(path[p])]
    if todo:
        print("bank: making %d of %d sentences (this takes a while the first time)" % (len(todo), len(ipa)), flush=True)
        procs = max(1, (os.cpu_count() or 2) - 1)
        with multiprocessing.Pool(procs, init, (model, style, vocab)) as pool:
            for i, _ in enumerate(pool.imap_unordered(render, todo, chunksize=4), 1):
                if i % 200 == 0:
                    print("bank: %d / %d" % (i, len(todo)), flush=True)
    keep = set(os.path.basename(v) for v in path.values())
    for f in os.listdir(cache):   # sounds no reply uses any more
        if f.endswith(".m4a") and f not in keep:
            os.remove(os.path.join(cache, f))
    os.makedirs(out, exist_ok=True)
    for f in os.listdir(out):
        if f.startswith("bank.") and f.endswith(".dat"):
            os.remove(os.path.join(out, f))
    part, offset, total = 0, 0, 0
    at = {}
    dat = open(os.path.join(out, "bank.0.dat"), "wb")
    try:
        for p in ipa:
            if not os.path.isfile(path[p]):
                continue
            b = open(path[p], "rb").read()
            if offset and offset + len(b) > PART:
                dat.close()
                part, offset = part + 1, 0
                dat = open(os.path.join(out, "bank.%d.dat" % part), "wb")
            dat.write(b)
            at[p] = (part, offset, len(b))
            offset += len(b)
            total += len(b)
    finally:
        dat.close()
    with open(os.path.join(out, "bank.idx"), "w", encoding="utf-8") as idx:
        for k in sorted(keys):
            if keys[k] in at:
                idx.write("%s\t%d\t%d\t%d\n" % ((k,) + at[keys[k]]))
    print("bank: %d sentences, %d KB in %d parts" % (len(ipa), total // 1024, part + 1))


if __name__ == "__main__":
    if sys.argv[1] == "--lang":
        assert sys.argv[2] in ("fr", "es"), "no %s pack" % sys.argv[2]
        main(*sys.argv[3:10], lang=sys.argv[2])
    else:
        main(*sys.argv[1:8])
