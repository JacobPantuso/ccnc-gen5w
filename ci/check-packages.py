#!/usr/bin/env python3
"""Checks the NEMESIS package descriptors and their build scripts without building anything.
   ci/check-packages.py [repo]   exit 0 ok, 1 findings. Reads only.
Packages: ccnc.gen5w (livepatch/gen5w/template), ccnc.voice (voice), ccnc.voice.<lang> (voicelang, texts from
mkvoicelang.sh) and the USB stick list (mkgen5w.sh)."""
import os, re, sys

R = os.path.abspath(sys.argv[1] if len(sys.argv) > 1 else os.path.join(os.path.dirname(__file__), '..'))
G = os.path.join(R, 'livepatch', 'gen5w')
errors = []
def err(where, msg): errors.append('%s: %s' % (os.path.relpath(where, R), msg))
def read(p): return open(p, encoding='utf-8').read()
DOTTED = re.compile(r'[0-9]+(\.[0-9]+)*')

def sections(text):
    """[section] -> {key: value}, comments (;) left out. Repeated sections are an error."""
    out, cur = {}, None
    for line in text.splitlines():
        if not line.strip() or line.lstrip().startswith(';'): continue
        m = re.fullmatch(r'\[([^\]]+)\]\s*', line)
        if m:
            cur = m[1]
            if cur in out: raise ValueError('section [%s] twice' % cur)
            out[cur] = {}
            continue
        k, _, v = line.partition('=')
        if cur is None: raise ValueError('key outside a section: ' + line)
        out[cur][k.strip()] = v.strip()
    return out

def unquote(v): return v[1:-1] if len(v) >= 2 and v[0] == v[-1] == '"' else v

def check_texts(where, name, short, detailed):
    if not name: err(where, 'no name')
    if not short: err(where, 'no short-desc')
    elif len(short.encode('utf-8')) > 64: err(where, 'short-desc is %d bytes (max 64): %s' % (len(short.encode('utf-8')), short))
    if detailed is not None:
        if not detailed: err(where, 'no detailed-desc')
        elif len(detailed) > 256: err(where, 'detailed-desc is %d characters (max 256)' % len(detailed))
    for t in (name, short, detailed or ''):
        if re.search(r'DRAFT|UNTESTED', t): err(where, 'DRAFT/UNTESTED text: ' + t)

def check_package(folder, want_id, sub=None, base=None, need_depends=True):
    """One package template folder (under livepatch/gen5w unless base is given): NEMESIS.data.in, scripts/ and bin/."""
    base = base or os.path.join(G, folder)
    p = os.path.join(base, 'NEMESIS.data.in')
    text = read(p)
    for k, v in (sub or {}).items(): text = text.replace('@%s@' % k, v)
    try: s = sections(text)
    except ValueError as e: err(p, str(e)); return None
    n = s.get('nemesis', {})
    if n.get('id') != want_id: err(p, 'id is %r, want %r' % (n.get('id'), want_id))
    elif not re.fullmatch(r'[a-z0-9]+(\.[a-z0-9]+)+', n['id']): err(p, 'id %r: lower-case dotted words only' % n['id'])
    for k in ('version', 'name', 'type', 'package-version', 'short-desc', 'detailed-desc') + (('depends',) if need_depends else ()):
        if k not in n: err(p, '[nemesis] has no ' + k)
    if n.get('package-version') != '@VERSION@': err(p, 'package-version must be @VERSION@ (set by the build), got %r' % n.get('package-version'))
    if n.get('type') != 'application': err(p, 'type is %r' % n.get('type'))
    check_texts(p, n.get('name', ''), unquote(n.get('short-desc', '')), unquote(n.get('detailed-desc', '')))
    # depends: usb-handler@>=<NEMESIS>, ids with an optional @>=<dotted> (a placeholder until the build), or !id
    deps = [d for d in n.get('depends', '').split(',') if d]
    for d in deps:
        if not re.fullmatch(r'!?[a-z0-9-]+(\.[a-z0-9]+(?:-[a-z0-9]+)*)*(@>=(@[A-Z0-9_]+@|[0-9]+(\.[0-9]+)*))?', d): err(p, 'depends entry %r' % d)
    if need_depends and not any(d.startswith('usb-handler@>=') for d in deps): err(p, 'depends has no usb-handler@>= (the NEMESIS minimum)')
    # every script and tool the descriptor names is in the template, and every patch step is complete
    for k in ('preinstall', 'postinstall', 'preuninstall'):
        if k in n and not os.path.isfile(os.path.join(base, n[k])): err(p, '%s %s is not in %s/' % (k, n[k], folder))
    targets = set()
    for sec, kv in s.items():
        if re.fullmatch(r'patch\.[0-9]+', sec):
            if not 1 <= int(sec[6:]) <= 99: err(p, '[%s]: NEMESIS reads patch.1 to patch.99 only' % sec)
            for k in ('target', 'engine', 'tool'):
                if k not in kv: err(p, '[%s] has no %s' % (sec, k))
            if kv.get('engine') != 'exec': err(p, '[%s] engine is %r (ccNC uses exec)' % (sec, kv.get('engine')))
            if 'tool' in kv and not os.path.isfile(os.path.join(base, kv['tool'])): err(p, '[%s] tool %s is not in %s/' % (sec, kv['tool'], folder))
            if not kv.get('target', '').startswith('/system/'): err(p, '[%s] target %r is not under /system/' % (sec, kv.get('target')))
            t = (kv.get('target'), kv.get('args', ''))
            if t in targets: err(p, '[%s] repeats target %s %s' % (sec, *t))
            targets.add(t)
        elif re.fullmatch(r'app\.[0-9]+', sec):
            if not os.path.isfile(os.path.join(base, kv.get('path', ''))): err(p, '[%s] path %r is not in %s/' % (sec, kv.get('path'), folder))
        elif sec != 'nemesis':
            err(p, 'unexpected section [%s]' % sec)
    # no DRAFT/UNTESTED in what ships
    for d in ('scripts', 'bin'):
        for f in sorted(os.listdir(os.path.join(base, d))) if os.path.isdir(os.path.join(base, d)) else []:
            if re.search(r'DRAFT|UNTESTED', read(os.path.join(base, d, f))): err(os.path.join(base, d, f), 'DRAFT/UNTESTED text')
    return n

def default(script, var):
    """VAR=${VAR:-x} or VAR=${OTHER:-x} default in a build script."""
    m = re.search(r'(?m)^%s=\$\{[A-Z0-9_]+:-([^}]*)\}' % var, read(script))
    return m[1] if m else None

# ccnc.gen5w
gen5w = check_package('template', 'ccnc.gen5w')
if gen5w is not None:
    deps = gen5w.get('depends', '').split(',')
    if any(re.match(r'ccnc\.voice', d) for d in deps):
        err(os.path.join(G, 'template'), 'ccnc.gen5w must not depend on ccnc.voice (NEMESIS would then refuse to uninstall either)')

# ccnc.theme.video: built on the car by ccNC Home (ThemeVideo) from ccnc-welcome/theme; the theme's name and id
# are filled in there, the tool sits next to the descriptor (bin/ on the unit)
tv = os.path.join(R, 'ccnc-welcome', 'theme')
if os.path.isdir(tv):
    import shutil, tempfile
    with tempfile.TemporaryDirectory() as t:
        os.makedirs(os.path.join(t, 'bin'))
        shutil.copy(os.path.join(tv, 'NEMESIS.data.in'), t)
        if os.path.isfile(os.path.join(tv, 'lp-themevideo')): shutil.copy(os.path.join(tv, 'lp-themevideo'), os.path.join(t, 'bin'))
        before = len(errors)
        check_package('theme', 'ccnc.theme.video', {'NAME': 'Sample', 'ID': 'sample'}, base=t, need_depends=False)
        errors[before:] = [e.replace(os.path.relpath(os.path.join(t, 'NEMESIS.data.in'), R), 'ccnc-welcome/theme/NEMESIS.data.in') for e in errors[before:]]

# ccnc.voice
voice = check_package('voice', 'ccnc.voice')
if voice is not None and not re.search(r'(^|,)ccnc\.gen5w@>=@GEN5W_MIN@(,|$)', voice.get('depends', '')):
    err(os.path.join(G, 'voice'), 'ccnc.voice must depend on ccnc.gen5w@>=@GEN5W_MIN@')

# ccnc.voice.<lang>: the texts are in mkvoicelang.sh, one case per language
ml = os.path.join(G, 'mkvoicelang.sh')
langs = re.findall(r'(?ms)^\s*([a-z]{2})\)\s*NAME="([^"]*)"\s*SHORT="([^"]*)"\s*DETAILED="([^"]*)"', read(ml))
if not langs: err(ml, 'no language cases found (NAME / SHORT / DETAILED)')
for lang, name, short, detailed in langs:
    n = check_package('voicelang', 'ccnc.voice.' + lang, {'LANG': lang, 'NAME': name, 'SHORT': short, 'DETAILED': detailed})
    if n is not None and not re.search(r'(^|,)ccnc\.voice@>=@VOICE_MIN@(,|$)', n.get('depends', '')):
        err(ml, 'ccnc.voice.%s must depend on ccnc.voice@>=@VOICE_MIN@' % lang)
    if os.path.isdir(os.path.join(R, 'ccnc-voice', 'lang', lang)) is False:
        err(ml, 'pack %s has no ccnc-voice/lang/%s' % (lang, lang))
# the packages' scripts run on the unit's mksh + toolbox (mkvoicelang.sh refuses these commands in its pack's)
for f in sorted(os.path.join(d, 'scripts', x) for d in ('template', 'voice', 'voicelang') for x in os.listdir(os.path.join(G, d, 'scripts'))):
    p = os.path.join(G, f)
    for i, line in enumerate(read(p).splitlines(), 1):
        if re.search(r'(^|[|;&(] *)(sed|head|cut|du|awk|tail) ', line): err(p, 'line %d: a command the unit\'s toolbox may not have' % i)

# the USB stick's list (mkgen5w.sh heredocs)
mg = os.path.join(G, 'mkgen5w.sh')
for name, short in re.findall(r'(?m)^name=(.*)\nshort-desc=(.*)$', read(mg)):
    check_texts(mg, name, short, None)

# default versions in the build scripts are dotted numbers
for script, var in (('mkgen5w.sh', 'NEMESIS_MIN'), ('mkvoice.sh', 'GEN5W_MIN'), ('mkvoice.sh', 'NEMESIS_MIN'),
                    ('mkvoicelang.sh', 'VOICE_MIN'), ('mkvoicelang.sh', 'NEMESIS_MIN')):
    v = default(os.path.join(G, script), var)
    if v is None or not DOTTED.fullmatch(v): err(os.path.join(G, script), '%s default is %r, not a dotted version' % (var, v))

# CI also passes the name of the long-lived release/hmg-api integration branch.
rv = os.environ.get('RELEASE_VERSION')
if rv not in (None, "hmg-api") and not DOTTED.fullmatch(rv): err(R, 'release branch version %r is not dotted numbers' % rv)

for e in errors: print('::error::' + e)
print('check-packages: %s (%d languages)' % ('%d problems' % len(errors) if errors else 'ok', len(langs)))
sys.exit(1 if errors else 0)
