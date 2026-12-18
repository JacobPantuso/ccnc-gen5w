#!/usr/bin/env python3
"""
Scores a trained model file on the hand-written held-out sentences (heldout_<lang>.py), e.g. to compare a new
brain.bin with the one released before:

    python3 -I model/score.py assets/brain.bin            English
    python3 -I model/score.py lang/fr/brain.bin --lang fr

Sentences of intents the file doesn't have (an older model) are left out, and said so.
"""
import math
import os
import struct
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import train  # noqa: E402  (features(), and the language: --lang fr / es)


def load(path):
    d = open(path, "rb").read()
    assert d[:4] == b"CCNB"
    version, buckets, k = struct.unpack(">iii", d[4:16])
    assert version == 1 and buckets == train.BUCKETS
    p, labels, rows = 16, [], []
    for _ in range(k):
        n = struct.unpack(">H", d[p:p + 2])[0]
        labels.append(d[p + 2:p + 2 + n].decode("utf-8"))
        p += 2 + n
        scale, bias = struct.unpack(">ff", d[p:p + 8])
        p += 8
        w = [(x if x < 128 else x - 256) * scale for x in d[p:p + buckets]]
        p += buckets
        rows.append((bias, w))
    return labels, rows


def predict(labels, rows, text):
    f = train.features(text)
    z = [b + sum(w[j] * x for j, x in f.items()) for b, w in rows]
    m = max(z)
    s = sum(math.exp(v - m) for v in z)
    best = max(range(len(z)), key=lambda c: z[c])
    return labels[best], 1 / s


def main():
    path = [a for i, a in enumerate(sys.argv[1:], 1) if not a.startswith("--") and sys.argv[i - 1] != "--lang"][0]
    labels, rows = load(path)
    held = __import__("heldout_" + train.LANG).HELD
    tests = [(s, l) for l, ss in held for s in ss if l in labels]
    skipped = sum(len(ss) for l, ss in held if l not in labels)
    miss = [(s, l) + predict(labels, rows, s) for s, l in tests]
    miss = [m for m in miss if m[2] != m[1]]
    print("%s: %.3f on %d held-out sentences%s" % (path, 1 - len(miss) / len(tests), len(tests),
                                                    " (%d of intents it doesn't know left out)" % skipped if skipped else ""))
    for s, l, p, conf in miss:
        print("  %-18s <- '%s' read as %s %.2f" % (l, s, p, conf))


if __name__ == "__main__":
    main()
