#!/usr/bin/env python3
"""
Trains ccNC Voice's intent model: which action a sentence asks for. Plain Python (no numpy), runs in about a minute:

    python3 -I model/train.py            writes assets/brain.bin and prints held-out accuracy
    python3 -I model/train.py --lang fr  French (phrases_fr.py): writes lang/fr/brain.bin, for the ccnc.voice.fr pack
    python3 -I model/train.py --lang es  Spanish (phrases_es.py): writes lang/es/brain.bin, for the ccnc.voice.es pack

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
import unicodedata

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
# the language: English (built into the app) unless --lang fr / es (a pack); grammar.py reads it here too
LANG = sys.argv[sys.argv.index("--lang") + 1] if "--lang" in sys.argv else "en"
assert LANG in ("en", "fr", "es"), "no %s pack" % LANG
# a pack's language (French, Spanish): cleaned as clean_fr() does (BrainFr / BrainEs.clean), its own number words
FRENCH = LANG != "en"
SPANISH = LANG == "es"
if LANG == "fr":
    from phrases_fr import I, TEMPS, COLOURS, PLACES, APPS, SEATS, LEVELS, FILLER  # noqa: E402
elif LANG == "es":
    from phrases_es import I, TEMPS, COLOURS, PLACES, APPS, SEATS, LEVELS, FILLER  # noqa: E402
else:
    from phrases import I, TEMPS, COLOURS, PLACES, APPS, SEATS, LEVELS, FILLER  # noqa: E402

# a level said in a follow-up ("level 2", "put it on 3"): digits, so every language says them its own way (grammar.py)
NUMS = ["1", "2", "3", "4", "5", "6", "7", "8"]

BUCKETS = 4096
VERSION = 1
HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "..", "lang", LANG, "brain.bin") if FRENCH else os.path.join(HERE, "..", "assets", "brain.bin")

# French: number words (not "un" / "une", which are mostly articles), as Brain.FR_NUMBER_WORDS
FR_NUMBER_WORDS = set("zero deux trois quatre cinq six sept huit neuf dix onze douze treize quatorze quinze seize vingt "
                      "vingts trente quarante cinquante soixante septante huitante octante nonante cent cents".split())
# Spanish: as BrainEs.NUMBER_WORDS (not "un" / "una")
ES_NUMBER_WORDS = set("cero uno dos tres cuatro cinco seis siete ocho nueve diez once doce trece catorce quince dieciseis "
                      "diecisiete dieciocho diecinueve veinte veintiuno veintidos veintitres veintiun veintiuna veinticuatro "
                      "veinticinco veintiseis veintisiete veintiocho veintinueve treinta cuarenta cincuenta sesenta setenta "
                      "ochenta noventa cien ciento".split())
if SPANISH:
    FR_NUMBER_WORDS = ES_NUMBER_WORDS


def clean_fr(text):
    """Same steps as Brain.cleanFr: lower case, accents off (é -> e, œ -> oe), apostrophes and hyphens to spaces
    (l'air -> l air, vingt-deux -> vingt deux), the degrees sign as a word, a decimal point or comma between digits kept."""
    s = text.lower().replace("œ", "oe").replace("æ", "ae")
    s = "".join(c for c in unicodedata.normalize("NFD", s) if not unicodedata.combining(c))
    s = s.replace("°", " grados " if SPANISH else " degres ")
    s = re.sub(r"(?<=\d)[.,](?=\d)", "\u0001", s)
    return re.sub(r"[^a-z0-9\u0001]+", " ", s).strip()

NUMBER_WORDS = set("zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen "
                   "sixteen seventeen eighteen nineteen twenty thirty forty fifty sixty seventy eighty ninety hundred".split())


def tokens(text):
    """Same steps as Brain.tokens: lower case, apostrophes dropped, degrees sign to a word, other symbols to spaces,
    numbers (digits or number words) to '#'."""
    if FRENCH:
        return ["#" if re.fullmatch(r"[0-9\u0001]+", t) or t in FR_NUMBER_WORDS else t for t in clean_fr(text).split()]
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
if SPANISH:
    PREFIX = ["", "", "", "", "por favor ", "puedes ", "podrías ", "oye ", "ok ", "eh ", "me puedes ", "vale ", "a ver "]
    SUFFIX = ["", "", "", "", " por favor", " ahora", " gracias", " ya", " ahora mismo"]
    SYLLABLES = "ka ro ber lin ton mar vel dor cha qui en ña lla rre zen pol ric to bel fa gor so tes ga".split()
    PLACE_ENDS = ["calle", "avenida", "centro", "plaza", "parque", "torre", "mercado", "estación", "clínica", "paseo", "camino"]
elif FRENCH:
    PREFIX = ["", "", "", "", "s'il te plaît ", "peux-tu ", "est-ce que tu peux ", "hé ", "ok ", "euh ", "tu peux ",
              "pourrais-tu ", "alors "]
    SUFFIX = ["", "", "", "", " s'il te plaît", " s'il vous plaît", " maintenant", " merci", " tout de suite"]
    SYLLABLES = "ka ro ber lin ton mar vel dor cha qui en ville mont bourg ac zen pol ric eau bel fa gor ny tes oise".split()
    PLACE_ENDS = ["rue", "boulevard", "centre", "place", "parc", "tour", "marché", "gare", "clinique", "avenue", "chemin"]


def made_up(rnd, place):
    """A name the model has never seen (a place or a person), so it learns that the words around a name decide the
    action, not the name: a place said in the car usually isn't one it was trained on."""
    words = ["".join(rnd.choice(SYLLABLES) for _ in range(rnd.randint(1, 3))) for _ in range(rnd.randint(1, 2))]
    if place and rnd.random() < 0.4:
        if FRENCH:
            words.insert(0, rnd.choice(PLACE_ENDS))   # "rue ...", "parc ..."
        else:
            words.append(rnd.choice(PLACE_ENDS))
    if place and rnd.random() < 0.3:
        words.insert(0, rnd.choice(["el", "la", "un", "una"] if SPANISH else ["le", "la", "un", "une"] if FRENCH else ["the", "a"]))
    return " ".join(words)


def expand(template, rnd):
    s = template
    while "{" in s:
        p = rnd.choice(PLACES) if rnd.random() < 0.6 else made_up(rnd, True)
        f = rnd.choice(FILLER) if rnd.random() < 0.5 else made_up(rnd, False)
        s = s.replace("{t}", rnd.choice(TEMPS), 1).replace("{c}", rnd.choice(COLOURS), 1) \
             .replace("{p}", p, 1).replace("{a}", rnd.choice(APPS), 1) \
             .replace("{s}", rnd.choice(SEATS), 1).replace("{l}", rnd.choice(LEVELS), 1).replace("{f}", f, 1) \
             .replace("{n}", rnd.choice(NUMS), 1)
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
    if True:   # sentences written apart from the templates (heldout_<lang>.py): the honest score
        HELD = __import__("heldout_" + LANG).HELD
        tests = [(s, l) for l, ss in HELD for s in ss]
        miss = [(s, l, predict(Wq, b, labels, s)) for s, l in tests]
        miss = [m for m in miss if m[2][0] != m[1]]
        print(f"held-out sentences (heldout_{LANG}.py): {1 - len(miss) / len(tests):.3f} on {len(tests)}")
        for s, l, (p, conf) in miss:
            print(f"  {l:18s} <- '{s}' read as {p} {conf:.2f}")
    examples = ["i'm cold", "set it to 22", "take me to costco", "find a charger", "make the lights purple", "play the next song",
                "what's the weather tomorrow", "tell me a joke", "heat my seat on high", "when do we get there",
                "start battery pre conditioning", "warm up the battery", "stop pre conditioning", "warm up the car",
                "precondition the battery", "turn off the heat"]
    if FRENCH:
        examples = ["j'ai froid", "mets vingt-deux degrés", "emmène-moi à costco", "trouve une borne de recharge",
                    "mets les lumières en violet", "chanson suivante", "quel temps fera-t-il demain",
                    "raconte-moi une blague", "chauffe mon siège au maximum", "quand est-ce qu'on arrive",
                    "préconditionne la batterie", "réchauffe la batterie", "arrête le préconditionnement",
                    "réchauffe la voiture", "éteins le chauffage", "règle la température à soixante-douze",
                    "ouvre la fenêtre du passager", "allume le volant chauffant"]
    if SPANISH:
        examples = ["tengo frío", "pon veintidós grados", "llévame a costco", "busca un cargador", "pon las luces en morado",
                    "siguiente canción", "qué tiempo hará mañana", "cuéntame un chiste", "calienta mi asiento al máximo",
                    "cuándo llegamos", "pre acondicionar la batería", "calienta la batería", "detén el pre acondicionamiento",
                    "calienta el carro", "apaga la calefacción", "pon la temperatura a setenta y dos",
                    "abre la ventana del pasajero", "enciende el volante con calefacción", "tengo mucho calor", "sube la ventilación"]
    for s in examples:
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
