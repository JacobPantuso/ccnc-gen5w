#!/usr/bin/env python3
"""
Trains ccNC Voice's intent model: which action a sentence asks for. Plain Python (no numpy), runs in about a minute:

    python3 -I model/train.py            writes assets/brain.bin and prints held-out accuracy

The model is a linear classifier (softmax regression) over hashed features: words, word pairs and letter groups of
four, so it copes with new wording and with recogniser misspellings. Weights are stored as 8-bit numbers, one scale per
intent (about 110 KB). Brain.java reads the file and must turn a sentence into features exactly as tokens() and
features() do here: change both together.

File format (big-endian, java.io.DataInputStream): "CCNB", int version (1), int buckets, int intents, then per intent:
writeUTF label, float scale, float bias, byte[buckets] weights.
"""
import math
import os
import random
import re
import struct
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from phrases import I, TEMPS, COLOURS, PLACES, APPS, SEATS, LEVELS, FILLER  # noqa: E402

BUCKETS = 4096
VERSION = 1
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "assets", "brain.bin")

NUMBER_WORDS = set("zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen "
                   "sixteen seventeen eighteen nineteen twenty thirty forty fifty sixty seventy eighty ninety hundred".split())


def tokens(text):
    """Same steps as Brain.tokens: lower case, apostrophes dropped, degrees sign to a word, other symbols to spaces,
    numbers (digits or number words) to '#'."""
    s = text.lower().replace("’", "").replace("'", "").replace("°", " degrees ")
    s = re.sub(r"(?<=\d)\.(?=\d)", "\u0001", s)          # keep a decimal point between digits
    s = re.sub(r"[^a-z0-9\u0001]+", " ", s)
    out = []
    for t in s.split():
        out.append("#" if re.fullmatch(r"[0-9\u0001]+", t) or t in NUMBER_WORDS else t)
    return out


def fnv(s):
    h = 0x811C9DC5
    for b in s.encode("utf-8"):
        h ^= b
        h = (h * 0x01000193) & 0xFFFFFFFF
    return h


def features(text):
    """Bucket -> weight: each word, each pair of neighbouring words (with start and end marks) and each letter group of
    four from words of three letters or more, counted, then scaled to unit length."""
    t = tokens(text)
    f = ["w|" + w for w in t]
    seq = ["<s>"] + t + ["</s>"]
    f += ["b|" + seq[i] + " " + seq[i + 1] for i in range(len(seq) - 1)]
    for w in t:
        if len(w) >= 3 and w != "#":
            p = "<" + w + ">"
            f += ["c|" + p[i:i + 4] for i in range(len(p) - 3)]
    v = {}
    for x in f:
        k = (fnv(x) & 0x7FFFFFFF) % BUCKETS
        v[k] = v.get(k, 0.0) + 1.0
    n = math.sqrt(sum(x * x for x in v.values())) or 1.0
    return {k: x / n for k, x in v.items()}


PREFIX = ["", "", "", "", "please ", "can you ", "could you ", "hey ", "ok ", "um ", "i want to ", "would you "]
SUFFIX = ["", "", "", "", " please", " now", " thanks", " for me", " right now"]


SYLLABLES = "ka ro ber lin ton mar vel dor sha qui en ville ham stead or ax zen pol ric um bel fa gor ny tes wa".split()
PLACE_ENDS = ["street", "road", "centre", "plaza", "park", "tower", "mall", "station", "clinic", "falls", "square", "market"]


def made_up(rnd, place):
    """A name the model has never seen (a place or a person), so it learns that the words around a name decide the
    action, not the name: a place said in the car usually isn't one it was trained on."""
    words = ["".join(rnd.choice(SYLLABLES) for _ in range(rnd.randint(1, 3))) for _ in range(rnd.randint(1, 2))]
    if place and rnd.random() < 0.4:
        words.append(rnd.choice(PLACE_ENDS))
    if place and rnd.random() < 0.3:
        words.insert(0, rnd.choice(["the", "a"]))
    return " ".join(words)


def expand(template, rnd):
    s = template
    while "{" in s:
        p = rnd.choice(PLACES) if rnd.random() < 0.6 else made_up(rnd, True)
        f = rnd.choice(FILLER) if rnd.random() < 0.5 else made_up(rnd, False)
        s = s.replace("{t}", rnd.choice(TEMPS), 1).replace("{c}", rnd.choice(COLOURS), 1) \
             .replace("{p}", p, 1).replace("{a}", rnd.choice(APPS), 1) \
             .replace("{s}", rnd.choice(SEATS), 1).replace("{l}", rnd.choice(LEVELS), 1).replace("{f}", f, 1)
    s = rnd.choice(PREFIX) + s + rnd.choice(SUFFIX)
    w = s.split()
    if len(w) > 3 and rnd.random() < 0.15:               # a word the recogniser missed
        del w[rnd.randrange(len(w))]
    return " ".join(w)


def dataset(seed, per_template):
    rnd = random.Random(seed)
    data = []
    for label, templates in I.items():
        for tpl in templates:
            n = per_template if "{" in tpl else max(2, per_template // 2)
            for _ in range(n):
                data.append((expand(tpl, rnd), label))
    rnd.shuffle(data)
    return data


def train(data, labels, epochs=18, lr=0.6, l2=1e-5):
    k = len(labels)
    idx = {l: i for i, l in enumerate(labels)}
    W = [[0.0] * k for _ in range(BUCKETS)]
    b = [0.0] * k
    feats = [(features(s), idx[l]) for s, l in data]
    rnd = random.Random(7)
    for ep in range(epochs):
        rnd.shuffle(feats)
        rate = lr / (1 + ep * 0.35)
        for f, y in feats:
            z = b[:]
            for j, x in f.items():
                row = W[j]
                for c in range(k):
                    z[c] += row[c] * x
            m = max(z)
            e = [math.exp(v - m) for v in z]
            s = sum(e)
            g = [v / s for v in e]
            g[y] -= 1.0
            for c in range(k):
                b[c] -= rate * g[c]
            for j, x in f.items():
                row = W[j]
                for c in range(k):
                    row[c] -= rate * (g[c] * x + l2 * row[c])
    return W, b


def predict(W, b, labels, text):
    z = b[:]
    for j, x in features(text).items():
        for c in range(len(labels)):
            z[c] += W[j][c] * x
    m = max(z)
    e = [math.exp(v - m) for v in z]
    s = sum(e)
    best = max(range(len(labels)), key=lambda c: z[c])
    return labels[best], e[best] / s


def quantize(W, b, labels):
    out = []
    for c, label in enumerate(labels):
        col = [W[j][c] for j in range(BUCKETS)]
        scale = max(abs(x) for x in col) / 127.0 or 1.0
        q = bytes((max(-127, min(127, round(x / scale))) & 0xFF) for x in col)
        out.append((label, scale, b[c], q, [((v if v < 128 else v - 256) * scale) for v in q]))
    return out


def main():
    labels = sorted(I.keys())
    data = dataset(1, 14)
    held = dataset(99, 3)
    print(f"{len(labels)} intents, {len(data)} training sentences, {BUCKETS} buckets", flush=True)
    W, b = train(data, labels)
    q = quantize(W, b, labels)
    Wq = [[q[c][4][j] for c in range(len(labels))] for j in range(BUCKETS)]   # check with the stored 8-bit weights
    ok = 0
    wrong = {}
    for s, l in held:
        p, _ = predict(Wq, b, labels, s)
        if p == l:
            ok += 1
        else:
            wrong.setdefault(l, []).append((s, p))
    print(f"held-out accuracy (8-bit weights): {ok / len(held):.3f} on {len(held)}")
    for l, ws in sorted(wrong.items()):
        for s, p in ws[:2]:
            print(f"  {l:18s} <- '{s}' read as {p}")
    for s in ["i'm cold", "set it to 22", "take me to costco", "find a charger", "make the lights purple", "play the next song",
              "what's the weather tomorrow", "tell me a joke", "heat my seat on high", "when do we get there",
              "start battery pre conditioning", "warm up the battery", "stop pre conditioning", "warm up the car",
              "precondition the battery", "turn off the heat"]:
        p, conf = predict(Wq, b, labels, s)
        print(f"  '{s}' -> {p} {conf:.2f}")
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    with open(OUT, "wb") as f:
        f.write(b"CCNB")
        f.write(struct.pack(">iii", VERSION, BUCKETS, len(labels)))
        for label, scale, bias, qb, _ in q:
            enc = label.encode("utf-8")
            f.write(struct.pack(">H", len(enc)) + enc)
            f.write(struct.pack(">ff", scale, bias))
            f.write(qb)
    print(f"wrote {os.path.normpath(OUT)} ({os.path.getsize(OUT)} bytes)")


if __name__ == "__main__":
    main()
