#!/usr/bin/env python3
"""
Writes the phrases ccNC Voice's speech recogniser listens for (build/grammar.json by default), from the same templates
the intent model learns from (phrases.py):

    python3 -I model/grammar.py [out.json]

Vosk builds a small word-pair language model from these phrases, so a driver doesn't have to say one exactly: any
sentence made of these words in a likely order comes through, and other speech mostly comes out as "[unk]". Numbers are
spelt out the way the recogniser writes them. Place names can't all be listed: VoiceActivity hears those again with the
model's whole vocabulary.
"""
import json
import os
import random
import re
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from phrases import I, TEMPS, COLOURS, PLACES, APPS, SEATS, LEVELS, FILLER  # noqa: E402
import train  # noqa: E402  (PREFIX, SUFFIX)

ONES = "zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen " \
       "seventeen eighteen nineteen".split()
TENS = "_ _ twenty thirty forty fifty sixty seventy eighty ninety".split()


def number(n):
    """0..999 as words, the way the recogniser writes them ("one hundred twenty three")."""
    if n < 20:
        return ONES[n]
    if n < 100:
        return TENS[n // 10] + ("" if n % 10 == 0 else " " + ONES[n % 10])
    rest = n % 100
    return ONES[n // 100] + " hundred" + ("" if rest == 0 else " " + number(rest))


def spoken(s):
    s = re.sub(r"(\d+)\.(\d)", lambda m: number(int(m.group(1))) + " point " + " ".join(ONES[int(d)] for d in m.group(2)), s)
    s = re.sub(r"\d+", lambda m: number(int(m.group(0))) if int(m.group(0)) < 1000 else " ".join(ONES[int(d)] for d in m.group(0)), s)
    return " ".join(s.lower().split())


def fill(template, rnd):
    s = template
    while "{" in s:
        s = s.replace("{t}", rnd.choice(TEMPS), 1).replace("{c}", rnd.choice(COLOURS), 1) \
             .replace("{p}", rnd.choice(PLACES), 1).replace("{a}", rnd.choice(APPS), 1) \
             .replace("{s}", rnd.choice(SEATS), 1).replace("{l}", rnd.choice(LEVELS), 1) \
             .replace("{f}", rnd.choice(FILLER), 1)
    return s


def phrases():
    rnd = random.Random(11)
    out = set()
    for templates in I.values():
        for tpl in templates:
            for _ in range(6 if "{" in tpl else 1):
                out.add(spoken(fill(tpl, rnd)))
    # every slot value on its own, so each can follow any lead-in
    for v in TEMPS + COLOURS + PLACES + APPS + SEATS + LEVELS:
        if v:
            out.add(spoken(v))
    for p in train.PREFIX + train.SUFFIX:
        if p.strip():
            out.add(spoken(p))
    out.update(ONES + TENS[2:] + ["hundred", "point", "degrees", "and a half"])
    # every setpoint a driver might say, so "twenty two degrees" outweighs pairs like "twenty blue" in the word-pair model
    for n in list(range(16, 32)) + list(range(60, 86)):
        out.add(number(n) + " degrees")
        out.add("set the temperature to " + number(n))
        out.add("make it " + number(n))
    return sorted(x for x in out if x) + ["[unk]"]


if __name__ == "__main__":
    here = os.path.dirname(os.path.abspath(__file__))
    path = sys.argv[1] if len(sys.argv) > 1 else os.path.join(here, "..", "build", "grammar.json")
    os.makedirs(os.path.dirname(os.path.abspath(path)), exist_ok=True)
    p = phrases()
    with open(path, "w") as f:
        json.dump(p, f, separators=(",", ":"))
    words = {w for x in p for w in x.split()}
    print("%d phrases, %d words -> %s" % (len(p), len(words), path))
