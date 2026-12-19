#!/usr/bin/env python3
"""Finds ccNC's on-screen text in the Java sources and flags wordy, needless or badly cased text.
   ui_text.py [--changed[=<base>]] [--list] [repo]   exit 0 nothing flagged, 1 findings, 2 error. Reads only.
   --changed: only text on lines changed since <base> (default origin/main; its merge base with HEAD), plus new files.
   allow.txt next to this script (or one folder up): texts that are fine as they are, one per line.
   --ci: GitHub annotations; notes and jargon are warnings only (exit 1 only for the other findings).
   The ccnc-ui-check skill's copy; CI runs this one."""
import glob, os, re, subprocess, sys
HERE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
CALLS = [  # regex of the call, kinds of its string arguments in order (the last repeats)
    (r'(?<!StartupDiary)\.note\(', ['note']),   # not StartupDiary.note: that's a log
    (r'\.heading\(', ['label']), (r'\.(?:toggle|slider|info|value|drill|choice|button|segmented|activity)\(', ['label', 'caption']),
    (r'\.tab\(', ['label']), (r'(?:Toast\.makeText|Notice\.(?:show|warn))\(', ['message']), (r'(?<![\w.])toast\(', ['message']),
    (r'new Popup\(', ['label', 'message']), (r'Ask\.confirm\(', ['label', 'message', 'label']), (r'(?<![\w.])ask\(', ['label', 'message', 'label']),
    (r'new Step\(', ['id', 'label', 'caption', 'caption']), (r'\.setText\(', ['message']), (r'(?<![\w.])tile\(', ['id', 'label', 'caption']),
]
SMALL = set('a an the and or to of in on at by for as from with'.split())
JARGON = re.compile(r"\b(NEMESIS|LivePatch|adb|odex|root|daemon|provider|telematics|DATC|USM|API|read[- ]only|firmware|SystemUI)\b")
FILLER = re.compile(r"\b(please|simply|in order to|note that|this (?:screen|page)|is used to|are used to|cannot be|can only be|not available in|right now)\b", re.I)

def mask(src):
    """Comments blanked, same length, so offsets and line numbers hold."""
    return re.sub(r'"(?:\\.|[^"\\\n])*"|\'(?:\\.|[^\'\\\n])*\'|//[^\n]*|/\*.*?\*/',
                  lambda m: m.group(0) if m.group(0)[0] in '"\'' else re.sub(r'[^\n]', ' ', m.group(0)), src, flags=re.S)

def args(s, i):
    """Top-level arguments of the call whose '(' is at i-1, as (text, offset)."""
    depth, start, out = 0, i, []
    while i < len(s):
        c = s[i]
        if c in '"\'':
            m = re.compile(r'%s(?:\\.|[^%s\\\n])*%s' % (c, c, c)).match(s, i)
            if not m: return out
            i = m.end(); continue
        if c in '([{': depth += 1
        elif c in ')]}':
            if depth == 0: out.append((s[start:i], start)); return out
            depth -= 1
        elif c == ',' and depth == 0: out.append((s[start:i], start)); start = i + 1
        i += 1
    return out

def literal(a):
    """The text of an argument that is strings joined with + (other parts become …); None if it isn't text."""
    if not re.match(r'\s*"', a) or re.search(r'new \w[\w.]*(<[^>]*>)?\(', a): return None
    return re.sub(r'\s+', ' ', re.sub(r'"\s*\+\s*"', '', a.strip()).replace('" + ', '…').replace(' + "', '…').strip('"'))

def label_bad(t):
    words = re.findall(r"[A-Za-z][\w'’.-]*", t)
    for n, w in enumerate(words):
        if n and w in SMALL: continue
        if n and n < len(words) - 1 and w.lower() in SMALL and w[0].isupper(): return w
        if w[0].islower() and not re.match(r'(ccNC|my[A-Z]|[a-z]+[A-Z])', w) and w not in ('km', 'm', 'mi', 's', 'kWh'): return w
    return None

def changed(repo, base):
    lines, cur = {}, None
    git = lambda *a: subprocess.run(['git', '-C', repo] + list(a), capture_output=True, text=True, check=True).stdout
    base = git('merge-base', base, 'HEAD').strip() or base
    for l in git('diff', '-U0', base, '--', '*.java').splitlines():
        if l.startswith('+++ '): cur = l[6:] if l.startswith('+++ b/') else None
        m = re.match(r'@@ -\S+ \+(\d+)(?:,(\d+))? @@', l)
        if m and cur: lines.setdefault(cur, set()).update(range(int(m[1]), int(m[1]) + int(m[2] or 1)))
    for f in git('ls-files', '-o', '--exclude-standard', '--', '*.java').splitlines(): lines[f] = None   # new: every line
    return lines

def main():
    flags = [a for a in sys.argv[1:] if a.startswith('--')]; rest = [a for a in sys.argv[1:] if not a.startswith('--')]
    repo = os.path.abspath(rest[0] if rest else '.')
    files = sorted(f for f in glob.glob(repo + '/ccnc-*/src/main/java/**/*.java', recursive=True) + glob.glob(repo + '/ccnc-common/java/**/*.java', recursive=True)
                   if '/ccnc-template/' not in f)   # the sample for app developers
    if not files: print('no ccNC sources in ' + repo); return 2
    ch = [f for f in flags if f == '--changed' or f.startswith('--changed=')]
    only = changed(repo, ch[0].partition('=')[2] or 'origin/main') if ch else None
    ap = next((p for p in (os.path.join(os.path.dirname(os.path.abspath(__file__)), 'allow.txt'), os.path.join(HERE, 'allow.txt'))
               if os.path.isfile(p)), '')
    allow = {l.rstrip('\n') for l in open(ap, encoding='utf-8')} if os.path.isfile(ap) else set()
    seen = total = 0
    for f in files:
        rel = os.path.relpath(f, repo)
        if only is not None and rel not in only: continue
        s = mask(open(f, encoding='utf-8').read()); done = set()
        for rx, kinds in CALLS:
            for m in re.finditer(rx, s):
                k = 0
                for a, off in args(s, m.end()):
                    t = literal(a)
                    if t is None: continue
                    kind = kinds[min(k, len(kinds) - 1)]; k += 1
                    at = off + len(a) - len(a.lstrip()); first = s.count('\n', 0, at) + 1; last = first + a.strip().count('\n')
                    if at in done or kind == 'id' or not re.search(r'[A-Za-z]{2}', t): continue
                    if only is not None and only[rel] is not None and not only[rel] & set(range(first, last + 1)): continue
                    done.add(at); total += 1; why = []
                    u = re.sub(r'…[^…]*(?:…|$)', ' X ', t)          # code between the text parts
                    if kind == 'label' and u.rstrip().endswith('.'): kind = 'message'   # a sentence used as a title
                    sentences = len(re.findall(r'[.!?](?: |$)', u))
                    if kind == 'note': why.append('note: does it earn its place?')
                    if kind == 'label' and len(u) > 34: why.append('long label (%d)' % len(u))
                    if kind != 'label' and len(u) > 90: why.append('long (%d)' % len(u))
                    if sentences > 2: why.append('%d sentences' % sentences)
                    if kind == 'label' and label_bad(u): why.append('label case: "%s"' % label_bad(u))
                    if JARGON.search(t) and not rel.endswith('DevMenu.java'): why.append('jargon: ' + JARGON.search(t)[0])
                    if FILLER.search(t): why.append('filler: ' + FILLER.search(t)[0])
                    if t in allow: why = []
                    if why or '--list' in flags: print('%s:%d [%s] %s\n    %s' % (rel, first, kind, '; '.join(why) or 'ok', t))
                    if '--ci' in flags and why:
                        hard = [w for w in why if not w.startswith(('note:', 'jargon:'))]
                        print('::%s file=%s,line=%d::%s: %s' % ('error' if hard else 'warning', rel, first, '; '.join(why), t))
                        why = hard
                    seen += bool(why)
    print('%d texts checked, %d flagged' % (total, seen))
    return 1 if seen else 0

if __name__ == '__main__': sys.exit(main())
