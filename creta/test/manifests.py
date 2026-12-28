"""Check both manifest variants. Pass 'hmg' or 'standalone' after building to check component classes too."""
import sys
import subprocess
import xml.etree.ElementTree as ET
from pathlib import Path
from tempfile import TemporaryDirectory

root = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(root / 'creta'))
from manifest import generate

android = '{http://schemas.android.com/apk/res/android}'
name = android + 'name'
camera = 'dev.ccnc.permission.CAMERA'
phone = 'dev.ccnc.permission.PHONE_DATA'
voice = 'dev.ccnc.permission.VOICE'


def check(app, source, hmg):
    tree = ET.parse(source)
    package = tree.getroot().attrib['package']
    perms = {p.get(name): p.get(android + 'protectionLevel') for p in tree.findall('permission')}
    uses = {p.get(name) for p in tree.findall('uses-permission')}
    components = {c.get(name): c for c in tree.find('application')
                  if c.tag in ('activity', 'receiver', 'provider', 'service')}
    if app in ('home', 'profile'):
        assert (camera in uses) == (not hmg)
        assert perms.get(camera) == (None if hmg else 'signature')
    if app in ('home', 'settings'):
        assert perms[voice] == 'signature' and voice in uses
        receiver, = [c for n, c in components.items() if n.endswith('.VoiceReceiver')]
        assert receiver.get(android + 'permission') == voice
    if app == 'home':
        assert perms[phone] == 'signature'
        provider = components['.CarPlayProvider']
        assert provider.get(android + 'authorities') == 'dev.ccnc.home.carplay'
        for mode in ('readPermission', 'writePermission'):
            assert provider.get(android + mode) == phone
        for marker in ('.VolumeBarAlive', '.SplitRestoreReceiver'):
            assert (marker in components) == hmg
            if hmg:
                assert components[marker].get(android + 'exported') == 'false'
    elif app == 'settings':
        assert ('.ConditioningService' in components) == (not hmg)
    elif app == 'automation':
        assert components['.Runner$Wake'].get(android + 'exported') == ('false' if hmg else None)
    if sys.argv[1:] == ['hmg' if hmg else 'standalone']:
        build = root / ('ccnc-' + app) / 'build'
        generated = build / 'AndroidManifest.xml'
        assert generated.is_file() == hmg
        if hmg:
            assert generated.read_bytes() == source.read_bytes()
        for component in components:
            path = package + component if component.startswith('.') else component
            assert (build / 'classes' / (path.replace('.', '/') + '.class')).is_file(), path


with TemporaryDirectory() as tmp:
    for app in ('home', 'profile', 'settings', 'automation'):
        source = root / ('ccnc-' + app) / 'src/main/AndroidManifest.xml'
        target = Path(tmp) / (app + '.xml')
        generate(source, target)
        check(app, source, False)
        check(app, target, True)
if sys.argv[1:]:
    if sys.argv[1:] not in (['hmg'], ['standalone']):
        sys.exit('expected hmg or standalone')
    # Check the actual dispatch path. A mock Park reading hid a dead standalone
    # command path in an earlier test of the front panel in isolation.
    classes = root / 'ccnc-climate/build/classes'
    receiver = subprocess.check_output(
        ['javap', '-c', '-p', '-classpath', str(classes), 'dev.ccnc.climate.VoiceReceiver$1'],
        text=True)
    assert 'VoiceVehicle.parked:' not in receiver
    assert ('Creta.is:' in receiver) == (sys.argv[1] == 'standalone')
    assert ('String seat.heat' in receiver) == (sys.argv[1] == 'hmg')
print('Standalone and HMG manifest checks passed')
