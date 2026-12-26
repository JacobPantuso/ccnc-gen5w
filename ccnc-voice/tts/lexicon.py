#!/usr/bin/env python3
"""
Packs how English words are said into the lexicon Phonemes.java reads, in the phonemes Kokoro was trained on (misaki's
US English):

    python3 -I tts/lexicon.py tts/dl/us_gold.json tts/dl/us_silver.json tts/dl/cmudict.dict build/assets/tts/lexicon.bin

Words come from misaki's dictionaries (Apache 2.0, hexgrad), the gold one first; words only CMUdict (BSD, Carnegie
Mellon) has are converted from its ARPAbet. Format: "CLX2", the word count (big-endian int), one offset per word, then
each word as lower-case ASCII, a 0, its phonemes in UTF-8 and a 0. Sorted by spelling in byte order, for a binary search.
"""
import json
import re
import struct
import sys

WORD = re.compile(r"^[a-z']+$")

# ARPAbet -> misaki: diphthongs are single letters (A = eɪ, I = aɪ, O = oʊ, W = aʊ, Y = ɔɪ), no length marks
VOWEL = {"AA": "ɑ", "AE": "æ", "AO": "ɔ", "AW": "W", "AY": "I", "EH": "ɛ", "EY": "A", "IH": "ɪ", "IY": "i", "OW": "O",
         "OY": "Y", "UH": "ʊ", "UW": "u"}
CONS = {"B": "b", "CH": "ʧ", "D": "d", "DH": "ð", "F": "f", "G": "ɡ", "HH": "h", "JH": "ʤ", "K": "k", "L": "l", "M": "m",
        "N": "n", "NG": "ŋ", "P": "p", "R": "ɹ", "S": "s", "SH": "ʃ", "T": "t", "TH": "θ", "V": "v", "W": "w", "Y": "j",
        "Z": "z", "ZH": "ʒ"}


def from_arpa(sounds):
    out = []
    for i, s in enumerate(sounds):
        base, stress = s.rstrip("012"), s[-1] if s[-1].isdigit() else None
        if stress is None:
            prev = sounds[i - 1] if i else ""
            nxt = sounds[i + 1] if i + 1 < len(sounds) else ""
            # a flapped t / d between a vowel (or r) and an unstressed vowel: water, city
            if base in ("T", "D") and prev and (prev[-1].isdigit() or prev == "R") and nxt.endswith("0") \
                    and not (nxt.startswith("AH") and i + 2 < len(sounds) and sounds[i + 2] == "N"):
                out.append("ɾ")
            else:
                out.append(CONS[base])
            continue
        mark = "ˈ" if stress == "1" else "ˌ" if stress == "2" else ""
        if base == "AH":
            v = "ə" if stress == "0" else "ʌ"
        elif base == "ER":
            v = "əɹ" if stress == "0" else "ɜɹ"
        else:
            v = VOWEL[base]
        out.append(mark + v)
    return "".join(out)


def misaki(value):
    if isinstance(value, dict):
        value = value.get("DEFAULT") or next(iter(value.values()))
    return value if isinstance(value, str) and value else None


def main(gold, silver, cmudict, dst):
    words = {}
    for path in (gold, silver):   # gold wins; a lower-case spelling wins over a capitalised one
        for k, v in json.load(open(path, encoding="utf-8")).items():
            p = misaki(v)
            low = k.lower()
            if p is None or not WORD.match(low):
                continue
            if low not in words or (k == low and words[low][1] != low and words[low][2] == path):
                words[low] = (p, k, path)
    have = len(words)
    for line in open(cmudict, encoding="utf-8"):
        line = line.split("#", 1)[0].strip()
        if not line:
            continue
        parts = line.split()
        if "(" in parts[0] or not WORD.match(parts[0]) or parts[0] in words:
            continue
        words[parts[0]] = (from_arpa(parts[1:]), parts[0], cmudict)
    keys = sorted(w.encode("ascii") for w in words)
    data = bytearray()
    offsets = []
    base = 8 + 4 * len(keys)
    for k in keys:
        offsets.append(base + len(data))
        data += k + b"\x00" + words[k.decode()][0].encode("utf-8") + b"\x00"
    with open(dst, "wb") as f:
        f.write(b"CLX2" + struct.pack(">I", len(keys)))
        f.write(struct.pack(">%dI" % len(keys), *offsets))
        f.write(data)
    print("lexicon: %d words (%d from misaki), %d KB" % (len(keys), have, (base + len(data)) // 1024))


if __name__ == "__main__":
    main(*sys.argv[1:5])
