#!/usr/bin/env python3
"""
On the computer only, for the French pack's bank (prerender.py --lang fr): each sentence piece on stdin ("key<TAB>piece",
from `java dev.ccnc.voice.Ipa --pieces`) as Kokoro's phonemes on stdout ("key<TAB>phonemes"). Run with tts/dl/venv-fr's
Python, which has espeak-ng (GPL-3, through espeakng-loader) and phonemizer (GPL-3): build-time tools, never shipped.
Kokoro v1.0 reads French as its own pipeline does (misaki's EspeakG2P for "fr-fr", without the 2.0 changes).

Before espeak-ng, what it would read wrongly is written out: times ("17 h 42"), decimals with a comma ("21,5"), degrees,
percent, LO and HI.
"""
import re
import sys

import espeakng_loader
from phonemizer.backend.espeak.wrapper import EspeakWrapper

EspeakWrapper.set_library(espeakng_loader.get_library_path())
EspeakWrapper.set_data_path(espeakng_loader.get_data_path())
from phonemizer.backend import EspeakBackend  # noqa: E402

ONES = ("zéro un deux trois quatre cinq six sept huit neuf dix onze douze treize quatorze quinze seize dix-sept dix-huit "
        "dix-neuf").split()
TENS = "_ _ vingt trente quarante cinquante soixante".split()

# misaki's EspeakG2P (Kokoro 1.0): ties to Kokoro's own letters, then ties and hyphens dropped
E2M = sorted({
    'a^ɪ': 'I', 'a^ʊ': 'W',
    'd^z': 'ʣ', 'd^ʒ': 'ʤ',
    'e^ɪ': 'A',
    'o^ʊ': 'O', 'ə^ʊ': 'Q',
    's^s': 'S',
    't^s': 'ʦ', 't^ʃ': 'ʧ',
    'ɔ^ɪ': 'Y',
}.items())


def nombre(n):
    """A whole number in French words (up to 999 999)."""
    if n < 0:
        return "moins " + nombre(-n)
    if n < 20:
        return ONES[n]
    if n < 70:
        t, u = divmod(n, 10)
        return TENS[t] + ("" if u == 0 else " et un" if u == 1 else "-" + ONES[u])
    if n < 80:
        return "soixante et onze" if n == 71 else "soixante-" + ONES[n - 60]
    if n < 100:
        return "quatre-vingts" if n == 80 else "quatre-vingt-" + ONES[n - 80]
    if n < 1000:
        h, rest = divmod(n, 100)
        head = "cent" if h == 1 else ONES[h] + (" cents" if rest == 0 else " cent")
        return head + ("" if rest == 0 else " " + nombre(rest))
    k, rest = divmod(n, 1000)
    return ("mille" if k == 1 else nombre(k) + " mille") + ("" if rest == 0 else " " + nombre(rest))


def heure(h, m):
    said = "minuit" if h == 0 else "midi" if h == 12 else "une heure" if h == 1 else nombre(h) + " heures"
    return said + ("" if m == 0 else " " + ("une" if m == 1 else nombre(m)))


def words(text):
    t = text.replace("A/C", "A C").replace("ccNC", "C C N C").replace("’", "'")
    t = re.sub(r"\bLO\b", "minimum", t)
    t = re.sub(r"\bHI\b", "maximum", t)
    t = re.sub(r"\b(\d{1,2}) h (\d{2})\b", lambda m: heure(int(m.group(1)), int(m.group(2))), t)
    t = re.sub(r"\b1er\b", "premier", t)

    def num(m):
        whole, frac, unit = m.group(1), m.group(2), m.group(3) or ""
        s = nombre(int(whole))
        if frac:
            s += " virgule " + " ".join(ONES[int(d)] for d in frac)
        if unit == "°":
            s += " degré" if not frac and int(whole) < 2 else " degrés"
        elif unit == "%":
            s += " pour cent"
        return s
    t = re.sub(r"(\d+)(?:,(\d+))?(?:\s*(°|%))?", num, t)
    return t


_backend = None


def phonemes(texts):
    global _backend
    if _backend is None:
        _backend = EspeakBackend(language="fr-fr", preserve_punctuation=True, with_stress=True, tie="^",
                                 language_switch="remove-flags")
    out = []
    for text in texts:
        text = text.replace("«", chr(8220)).replace("»", chr(8221)).replace("(", "«").replace(")", "»")
        ps = _backend.phonemize([text])
        ps = ps[0].strip() if ps else ""
        for old, new in E2M:
            ps = ps.replace(old, new)
        ps = ps.replace("^", "").replace("-", "").replace("«", "(").replace("»", ")")
        out.append(ps)
    return out


def main():
    rows = [l.rstrip("\n").split("\t", 1) for l in sys.stdin if "\t" in l]
    said = phonemes([words(p) for _, p in rows])
    for (k, _), ps in zip(rows, said):
        if ps.strip():
            print(k + "\t" + ps)


if __name__ == "__main__":
    main()
