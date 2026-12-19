#!/usr/bin/env python3
"""
On the computer only, for the Spanish pack's bank (prerender.py --lang es): each sentence piece on stdin ("key<TAB>piece",
from `java dev.ccnc.voice.Ipa --pieces`) as Kokoro's phonemes on stdout ("key<TAB>phonemes"). Run with a venv that has
espeak-ng (GPL-3, through espeakng-loader) and phonemizer (GPL-3), as tts/dl/venv-fr: build-time tools, never shipped.
Kokoro v1.0 reads Spanish through misaki's EspeakG2P as its own pipeline does, but with espeak-ng's Latin American
"es-419" in place of Kokoro's "es" (a choice: seseo, no θ).

Before espeak-ng, what it would read wrongly is written out: times ("5:42 p. m."), decimals ("21.5"), degrees, percent,
LO and HI.
"""
import re
import sys

import espeakng_loader
from phonemizer.backend.espeak.wrapper import EspeakWrapper

EspeakWrapper.set_library(espeakng_loader.get_library_path())
EspeakWrapper.set_data_path(espeakng_loader.get_data_path())
from phonemizer.backend import EspeakBackend  # noqa: E402

ONES = ("cero uno dos tres cuatro cinco seis siete ocho nueve diez once doce trece catorce quince dieciséis diecisiete "
        "dieciocho diecinueve veinte veintiuno veintidós veintitrés veinticuatro veinticinco veintiséis veintisiete "
        "veintiocho veintinueve").split()
TENS = "_ _ _ treinta cuarenta cincuenta sesenta setenta ochenta noventa".split()
HUNDREDS = "_ ciento doscientos trescientos cuatrocientos quinientos seiscientos setecientos ochocientos novecientos".split()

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


def numero(n):
    """A whole number in Spanish words (up to 999 999)."""
    if n < 0:
        return "menos " + numero(-n)
    if n < 30:
        return ONES[n]
    if n < 100:
        t, u = divmod(n, 10)
        return TENS[t] + ("" if u == 0 else " y " + ONES[u])
    if n < 1000:
        h, rest = divmod(n, 100)
        if n == 100:
            return "cien"
        return HUNDREDS[h] + ("" if rest == 0 else " " + numero(rest))
    k, rest = divmod(n, 1000)
    return ("mil" if k == 1 else numero(k) + " mil") + ("" if rest == 0 else " " + numero(rest))


def hora(h, m, ap):
    """"5:42 p. m." as said: "cinco cuarenta y dos de la tarde"; 12 a. m. is midnight, 12 p. m. noon."""
    said = "una" if h == 1 else numero(h)
    if m:
        said += " y un minuto" if m == 1 else " y " + numero(m) if m < 10 else " " + numero(m)
    if ap == "a":
        part = " de la noche" if h == 12 else " de la madrugada" if h < 5 else " de la mañana"
    else:
        part = " del mediodía" if h == 12 else " de la tarde" if h < 7 else " de la noche"
    return said + part


def apocope(said):
    """"uno" before a masculine noun: "un grado", "veintiún grados", "treinta y un kilómetros"."""
    if said.endswith("veintiuno"):
        return said[:-len("veintiuno")] + "veintiún"
    if said == "uno" or said.endswith(" uno"):
        return said[:-1]
    return said


def words(text):
    t = text.replace("A/C", "A C").replace("ccNC", "C C N C").replace("’", "'")
    t = t.replace("Sync", "sinc")
    t = re.sub(r"^1 de ", "primero de ", t)   # "1 de enero": "primero de enero"
    t = re.sub(r"\bLO\b", "mínimo", t)
    t = re.sub(r"\bHI\b", "máximo", t)
    t = re.sub(r"\b(\d{1,2}):(\d{2}) ([ap])\. m\.", lambda m: hora(int(m.group(1)), int(m.group(2)), m.group(3)), t)

    def num(m):
        whole, frac, unit = m.group(1), m.group(2), m.group(3) or ""
        s = numero(int(whole))
        if not frac and unit == "°":
            s = apocope(s)
        if frac:
            s += " punto " + " ".join(ONES[int(d)] for d in frac)
        if unit == "°":
            s += " grado" if not frac and int(whole) == 1 else " grados"
        elif unit == "%":
            s += " por ciento"
        return s
    # a whole number before a masculine unit word; a number alone stays "uno" (it may go before "milla" or "yarda")
    t = re.sub(r"\b(\d+) (grados?|kilómetros?|metros?|pies?)\b", lambda m: apocope(numero(int(m.group(1)))) + " " + m.group(2), t)
    t = re.sub(r"(\d+)(?:\.(\d+))?(?:\s*(°|%))?", num, t)
    return t


_backend = None


def phonemes(texts):
    global _backend
    if _backend is None:
        _backend = EspeakBackend(language="es-419", preserve_punctuation=True, with_stress=True, tie="^",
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
