#!/usr/bin/env python3
"""Writes LangEs.java and LangFr.java from words.txt ("English|Spanish|French", \\n and \\" as in Java).

  gen.py          write both files
  gen.py --check  fail when they are out of date (used by test/lang-test.sh)
"""
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "..", "java", "dev", "ccnc", "common")


def rows():
    out, seen, bad = [], set(), []
    with open(os.path.join(HERE, "words.txt"), encoding="utf-8") as f:
        for n, line in enumerate(f, 1):
            line = line.rstrip("\n")
            if not line or line.startswith("#"):
                continue
            p = line.split("|")
            if len(p) != 3 or not all(x.strip() for x in p):
                bad.append("%d: needs English|Spanish|French: %s" % (n, line))
                continue
            if p[0] in seen:
                bad.append("%d: twice: %s" % (n, p[0]))
            for mark in ("{}", "%d", "%s", "\\n"):
                if mark != "\\n" and len({x.count(mark) for x in p}) != 1:
                    bad.append("%d: %s differs: %s" % (n, mark, line))
            seen.add(p[0])
            out.append(p)
    # Text can pass through Lang.t twice: a translation must not itself be a word with another translation.
    for col in (1, 2):
        m = {p[0]: p[col] for p in out}
        bad += ["%s is itself translated, to %s" % (v, m[v]) for v in m.values() if m.get(v, v) != v]
    if bad:
        sys.exit("words.txt:\n  " + "\n  ".join(bad))
    return out


def java(name, col, words):
    b = ["package dev.ccnc.common;\n\n/** Written by ccnc-common/lang/gen.py from words.txt; change that file, not this one. */\n",
         "final class %s {\n    private %s() {}\n\n    /** English, then its translation, in turn. */\n    static final String[] WORDS = {\n" % (name, name)]
    for w in words:
        b.append('            "%s", "%s",\n' % (w[0], w[col]))
    b.append("    };\n}\n")
    return "".join(b)


def main():
    words, check, stale = rows(), "--check" in sys.argv[1:], []
    for name, col in (("LangEs", 1), ("LangFr", 2)):
        path, text = os.path.join(OUT, name + ".java"), java(name, col, words)
        old = open(path, encoding="utf-8").read() if os.path.exists(path) else None
        if old == text:
            continue
        if check:
            stale.append(name)
        else:
            with open(path, "w", encoding="utf-8") as f:
                f.write(text)
    if stale:
        sys.exit("out of date, run ccnc-common/lang/gen.py: " + ", ".join(stale))
    print("lang: %d words" % len(words))


main()
