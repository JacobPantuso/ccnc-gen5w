"""Checks a ccNC theme pack folder. Usage: python3 validate.py <pack-folder>  (prints problems; exit 1 on any error)"""
import json, os, re, struct, sys

ROOT = os.path.dirname(os.path.abspath(__file__))
ICONS = set(open(os.path.join(ROOT, 'icon-names.txt')).read().split())
COLOR = re.compile(r'^#([0-9a-fA-F]{6}|[0-9a-fA-F]{8})$')
COLOR_KEYS = {'background', 'glow1', 'glow2', 'shade', 'card', 'subtext', 'accent',
              'popup', 'popup_text', 'alert', 'alert_button', 'slider', 'slider_track', 'slider_knob'}
errors, warnings = [], []

def err(m): errors.append(m)
def warn(m): warnings.append(m)

def jpeg_size(p):
    with open(p, 'rb') as f:
        if f.read(2) != b'\xff\xd8': return None
        while True:
            b = f.read(1)
            while b and b != b'\xff': b = f.read(1)
            while b == b'\xff': b = f.read(1)
            if not b: return None
            m = b[0]
            if m in (0xd8, 0x01) or 0xd0 <= m <= 0xd7: continue
            n = struct.unpack('>H', f.read(2))[0]
            if m in (0xc0, 0xc1, 0xc2, 0xc3):
                f.read(1); h, w = struct.unpack('>HH', f.read(4)); return w, h
            f.seek(n - 2, 1)

def png_size(p):
    with open(p, 'rb') as f:
        h = f.read(24)
    if h[:8] != b'\x89PNG\r\n\x1a\n': return None
    return struct.unpack('>II', h[16:24])

def main(d):
    j = os.path.join(d, 'theme.json')
    if not os.path.isfile(j): err('theme.json missing'); return
    try: t = json.load(open(j, encoding='utf-8'))
    except Exception as e: err('theme.json is not valid JSON: %s' % e); return
    pid = t.get('id', '')
    if not re.match(r'^[a-z0-9][a-z0-9_-]{1,31}$', pid): err('id must be 2-32 chars of a-z 0-9 _ - (got %r)' % pid)
    for k in ('name', 'author', 'version'):
        if not isinstance(t.get(k), str) or not t[k].strip(): err('%s is required' % k)
    if t.get('version') and not re.match(r'^\d+(\.\d+)*$', t['version']): err('version must be dotted numbers, e.g. 1.0')
    if len(t.get('name', '')) > 32: err('name is longer than 32 characters')
    if len(t.get('author', '')) > 32: err('author is longer than 32 characters')
    gh = t.get('github')
    if gh is not None and not re.match(r'^[A-Za-z0-9-]{1,39}$', str(gh)): err('github must be your GitHub username (letters, numbers, -)')
    if len(t.get('description', '') or '') > 80: err('description is longer than 80 characters')
    brands = t.get('brands', [])
    if not isinstance(brands, list) or not set(brands) <= {'hyundai', 'kia'}: err('brands must be a list of "hyundai" / "kia"')
    c = t.get('colors', {})
    bg = c.get('background')
    if not (isinstance(bg, list) and len(bg) == 4): err('colors.background must be 4 colours')
    for k, v in c.items():
        for x in (v if isinstance(v, list) and k == 'background' else [v]):
            if not isinstance(x, str) or not COLOR.match(x): err('colors.%s: %r is not #rrggbb / #aarrggbb' % (k, x))
    # Optional colours (ccNC 2.1.2): the same brightness checks as ThemePacks.java, which drops unreadable ones.
    for k in c:
        if k not in COLOR_KEYS: warn('colors.%s: not a ccNC colour, ignored' % k)
    def lum(k):
        v = c.get(k)
        if not isinstance(v, str) or not COLOR.match(v): return None
        r, g, b = (int(v[-6:][i:i + 2], 16) for i in (0, 2, 4))
        return (0.299 * r + 0.587 * g + 0.114 * b) / 255
    popup, text, alert = lum('popup'), lum('popup_text'), lum('alert')
    if text is not None and popup is None: warn('colors.popup_text does nothing without colors.popup')
    if text is not None and popup is not None and abs(text - popup) < 0.4: err('colors.popup_text is too close to colors.popup to read')
    if alert is not None and abs((0.1205 if t.get('light') else 1.0) - alert) < 0.4:
        err('colors.alert is too %s: the theme\'s %s text could not be read on it' % (('dark', 'dark') if t.get('light') else ('light', 'white')))
    sub = lum('subtext')
    if alert is not None and sub is not None and abs(sub - alert) < 0.25: err('colors.alert is too close to colors.subtext, which is also drawn on it')
    total = 0
    w = t.get('wallpaper')
    if w:
        p = os.path.join(d, w)
        if not os.path.isfile(p): err('wallpaper %s missing' % w)
        else:
            s = jpeg_size(p)
            if s != (1920, 720): err('wallpaper must be a 1920x720 JPEG (got %s)' % (s,))
            if os.path.getsize(p) > 2 * 1024 * 1024: err('wallpaper is over 2 MB')
            total += os.path.getsize(p)
    else:
        warn('no wallpaper: ccNC draws the colour gradient')
    ic = t.get('icons')
    if ic:
        p = os.path.join(d, ic)
        if not os.path.isdir(p): err('icons folder %s missing' % ic)
        else:
            for f in sorted(os.listdir(p)):
                fp = os.path.join(p, f)
                if f.startswith('.'): continue
                n = f[:-4] if f.endswith('.png') else None
                if n not in ICONS: err('icons/%s: not a ccNC icon name (see icon-names.txt)' % f); continue
                if png_size(fp) != (90, 90): err('icons/%s must be a 90x90 PNG' % f)
                if os.path.getsize(fp) > 200 * 1024: err('icons/%s is over 200 KB' % f)
                total += os.path.getsize(fp)
    cd = t.get('cards')
    if cd:
        p = os.path.join(d, cd)
        if not os.path.isdir(p): err('cards folder %s missing' % cd)
        else:
            n = 0
            for f in sorted(os.listdir(p)):
                fp = os.path.join(p, f)
                if f.startswith('.'): continue
                if not re.match(r'^card_\d\d\.png$', f): err('cards/%s: name cards card_01.png, card_02.png ...' % f); continue
                sz = png_size(fp)
                if not sz or sz[0] < 150 or sz[1] < 150 or sz[0] > 1024 or sz[1] > 1024: err('cards/%s must be a PNG between 150 and 1024 px a side' % f)
                if os.path.getsize(fp) > 1024 * 1024: err('cards/%s is over 1 MB' % f)
                total += os.path.getsize(fp); n += 1
            if n == 0: err('cards folder %s has no card_NN.png' % cd)
    for k in ('boot_video', 'shutdown_video'):
        v = t.get(k)
        if v:
            p = os.path.join(d, v)
            if not os.path.isfile(p) or not v.lower().endswith('.mp4'): err('%s %s missing or not .mp4' % (k, v))
            elif os.path.getsize(p) > 30 * 1024 * 1024: err('%s is over 30 MB' % k)
            else: total += os.path.getsize(p)
    if total > 60 * 1024 * 1024: err('pack is over 60 MB')

if __name__ == '__main__':
    main(sys.argv[1])
    for w in warnings: print('warning:', w)
    for e in errors: print('ERROR:', e)
    print('OK' if not errors else '%d error(s)' % len(errors))
    sys.exit(1 if errors else 0)
