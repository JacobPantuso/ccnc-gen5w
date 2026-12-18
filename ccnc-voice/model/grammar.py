#!/usr/bin/env python3
"""
Writes the phrases ccNC Voice's speech recogniser listens for (build/grammar.json by default), from the same templates
the intent model learns from (phrases.py):

    python3 -I model/grammar.py [out.json]
    python3 -I model/grammar.py --lang fr [out.json] [--check vocab.txt]    French (phrases_fr.py), for ccnc.voice.fr;
    python3 -I model/grammar.py --lang es [out.json] [--check vocab.txt]    Spanish (phrases_es.py), for ccnc.voice.es;
        --check lists the words the French model doesn't know (vocab.txt: its words, one per line)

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
import train  # noqa: E402  (PREFIX, SUFFIX, and the language: --lang fr / es)
from train import I, TEMPS, COLOURS, PLACES, APPS, SEATS, LEVELS, FILLER  # noqa: E402
FRENCH = train.LANG == "fr"
SPANISH = train.LANG == "es"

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


FR_ONES = ("zéro un deux trois quatre cinq six sept huit neuf dix onze douze treize quatorze quinze seize dix-sept "
           "dix-huit dix-neuf").split()
FR_TENS = "_ _ vingt trente quarante cinquante soixante".split()


def nombre(n):
    """0..999 in French words, written as Vosk's French model has them ("vingt et un", "soixante-douze",
    "quatre-vingt-dix", "cent vingt-trois")."""
    if n < 20:
        return FR_ONES[n]
    if n < 70:
        t, u = divmod(n, 10)
        return FR_TENS[t] + ("" if u == 0 else " et un" if u == 1 else "-" + FR_ONES[u])
    if n < 80:
        return "soixante et onze" if n == 71 else "soixante-" + FR_ONES[n - 60]
    if n < 100:
        return "quatre-vingts" if n == 80 else "quatre-vingt-" + FR_ONES[n - 80]
    h, rest = divmod(n, 100)
    head = "cent" if h == 1 else FR_ONES[h] + (" cents" if rest == 0 else " cent")
    return head + ("" if rest == 0 else " " + nombre(rest))


def spoken_fr(s):
    s = re.sub(r"(\d+)[.,](\d)", lambda m: nombre(int(m.group(1))) + " virgule " + " ".join(FR_ONES[int(d)] for d in m.group(2)), s)
    s = re.sub(r"\d+", lambda m: nombre(int(m.group(0))) if int(m.group(0)) < 1000 else " ".join(FR_ONES[int(d)] for d in m.group(0)), s)
    return " ".join(s.lower().split())


ES_ONES = ("cero uno dos tres cuatro cinco seis siete ocho nueve diez once doce trece catorce quince dieciséis diecisiete "
           "dieciocho diecinueve veinte veintiuno veintidós veintitrés veinticuatro veinticinco veintiséis veintisiete "
           "veintiocho veintinueve").split()
ES_TENS = "_ _ _ treinta cuarenta cincuenta sesenta setenta ochenta noventa".split()
ES_HUNDREDS = "_ ciento doscientos trescientos cuatrocientos quinientos seiscientos setecientos ochocientos novecientos".split()


def numero(n):
    """0..999 in Spanish words, written as Vosk's Spanish model has them ("veintidós", "setenta y dos", "ciento veinte")."""
    if n < 30:
        return ES_ONES[n]
    if n < 100:
        t, u = divmod(n, 10)
        return ES_TENS[t] + ("" if u == 0 else " y " + ES_ONES[u])
    if n == 100:
        return "cien"
    h, rest = divmod(n, 100)
    return ES_HUNDREDS[h] + ("" if rest == 0 else " " + numero(rest))


def spoken_es(s):
    s = re.sub(r"(\d+)[.,](\d)", lambda m: numero(int(m.group(1))) + " coma " + " ".join(ES_ONES[int(d)] for d in m.group(2)), s)
    s = re.sub(r"\d+", lambda m: numero(int(m.group(0))) if int(m.group(0)) < 1000 else " ".join(ES_ONES[int(d)] for d in m.group(0)), s)
    return " ".join(s.lower().split())


def spoken(s):
    if FRENCH:
        return spoken_fr(s)
    if SPANISH:
        return spoken_es(s)
    s = re.sub(r"(\d+)\.(\d)", lambda m: number(int(m.group(1))) + " point " + " ".join(ONES[int(d)] for d in m.group(2)), s)
    s = re.sub(r"\d+", lambda m: number(int(m.group(0))) if int(m.group(0)) < 1000 else " ".join(ONES[int(d)] for d in m.group(0)), s)
    return " ".join(s.lower().split())


def fill(template, rnd):
    s = template
    while "{" in s:
        s = s.replace("{t}", rnd.choice(TEMPS), 1).replace("{c}", rnd.choice(COLOURS), 1) \
             .replace("{p}", rnd.choice(PLACES), 1).replace("{a}", rnd.choice(APPS), 1) \
             .replace("{s}", rnd.choice(SEATS), 1).replace("{l}", rnd.choice(LEVELS), 1) \
             .replace("{f}", rnd.choice(FILLER), 1).replace("{n}", rnd.choice(train.NUMS), 1)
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
    if SPANISH:
        out.update(numero(n) for n in range(0, 100))
        out.update(["cien", "ciento", "coma", "punto", "grados", "y medio", "nivel", "velocidad", "veintiún"])
        # every setpoint, said whole or with a half ("veintidós coma cinco", "veintidós y medio")
        for n in list(range(16, 32)) + list(range(60, 86)):
            out.add(numero(n) + " grados")
            out.add("pon la temperatura a " + numero(n))
            out.add("pon " + numero(n))
            if n < 32:
                out.add(numero(n) + " coma cinco")
                out.add(numero(n) + " y medio")
        return sorted(x for x in out if x) + ["[unk]"]
    if FRENCH:
        out.update(nombre(n) for n in range(0, 100))
        out.update(["cent", "virgule", "degrés", "et demi", "et demie", "niveau", "vitesse"])
        # every setpoint, said whole or with a half ("vingt-deux virgule cinq", "vingt-deux et demi")
        for n in list(range(16, 32)) + list(range(60, 86)):
            out.add(nombre(n) + " degrés")
            out.add("règle la température à " + nombre(n))
            out.add("mets " + nombre(n))
            if n < 32:
                out.add(nombre(n) + " virgule cinq")
                out.add(nombre(n) + " et demi")
        return sorted(x for x in out if x) + ["[unk]"]
    out.update(ONES + TENS[2:] + ["hundred", "point", "degrees", "and a half"])
    # every setpoint a driver might say, so "twenty two degrees" outweighs pairs like "twenty blue" in the word-pair model
    for n in list(range(16, 32)) + list(range(60, 86)):
        out.add(number(n) + " degrees")
        out.add("set the temperature to " + number(n))
        out.add("make it " + number(n))
    return sorted(x for x in out if x) + ["[unk]"]


def vocabulary(path):
    """The words a Vosk model knows: a model directory (graph/words.txt, or the word table inside graph/Gr.fst, as
    the small models have it), or a text file of words."""
    import struct
    if not os.path.isdir(path):
        return set(open(path, encoding="utf-8").read().split())
    words = os.path.join(path, "graph", "words.txt")
    if os.path.isfile(words):
        return {l.split()[0] for l in open(words, encoding="utf-8") if l.strip()}
    d = open(os.path.join(path, "graph", "Gr.fst"), "rb").read()
    i = d.find(struct.pack("<i", 2125658996))   # OpenFst's symbol table mark
    assert i >= 0, "no word table in Gr.fst"
    p = i + 4
    n = struct.unpack_from("<i", d, p)[0]
    p += 4 + n                                   # its name
    p += 8                                       # available key
    count = struct.unpack_from("<q", d, p)[0]
    p += 8
    out = set()
    for _ in range(count):
        n = struct.unpack_from("<i", d, p)[0]
        out.add(d[p + 4:p + 4 + n].decode("utf-8"))
        p += 4 + n + 8
    return out


if __name__ == "__main__":
    here = os.path.dirname(os.path.abspath(__file__))
    args = [a for i, a in enumerate(sys.argv[1:], 1) if not a.startswith("--") and sys.argv[i - 1] not in ("--lang", "--check")]
    path = args[0] if args else os.path.join(here, "..", "build", "grammar-%s.json" % train.LANG if train.LANG != "en" else "grammar.json")
    os.makedirs(os.path.dirname(os.path.abspath(path)), exist_ok=True)
    p = phrases()
    # plain UTF-8, not \u escapes: Vosk reads the words as they are and skips "\u00e9teins" as an unknown word
    with open(path, "w", encoding="utf-8") as f:
        json.dump(p, f, separators=(",", ":"), ensure_ascii=False)
    words = {w for x in p for w in x.split()}
    print("%d phrases, %d words -> %s" % (len(p), len(words), path))
    if "--check" in sys.argv:   # words the recogniser would drop (Vosk skips a phrase word it doesn't know)
        known = vocabulary(sys.argv[sys.argv.index("--check") + 1])
        missing = sorted(w for w in words if w not in known and w != "[unk]")
        print("unknown to the model: %d %s" % (len(missing), " ".join(missing)))
        sys.exit(1 if missing else 0)
