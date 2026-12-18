"""Read-only checks for SU2IEV 260902. Input is baksmali x -a 18 output by ODEX basename."""
import csv
from pathlib import Path
import re
import sys

root, out = map(Path, sys.argv[1:])
climate = root / 'HKMC_Climate/com/hkmc/telematics/service/apps/climate'
vehicle = root / 'HKMC_VehicleSetting/com/android/vehiclesettings'
service = root / 'automotive-service/com/hkmc/micom/DATCService.smali'


def methods(path):
    text = path.read_text()
    if 'AnalysisException' in text:
        raise ValueError('unresolved instructions in ' + str(path))
    return {block.splitlines()[0].split()[-1]: block.split('.end method')[0]
            for block in text.split('.method ')[1:]}


def dispatch(body):
    """Only the first p1 (key) switch, never a later p3 (value) switch."""
    kind, label = re.search(r'(packed|sparse)-switch p1, :(\w+)', body).groups()
    table = body.split('\n    :' + label + '\n')[1].split('.end ' + kind)[0]
    if kind == 'sparse':
        return {int(k, 16): label for k, label in re.findall(r'(0x\w+) -> :(sswitch_\w+)', table)}
    first = int(re.search(r'\.packed-switch (0x\w+)', table)[1], 16)
    return dict(enumerate(re.findall(r':(pswitch_\w+)', table), first))


def branch(body, label):
    start = body.split('\n    :' + label + '\n')[1]
    return re.split(r'\n    :[ps]switch_', start, maxsplit=1)[0]


def require(value, desc):
    if not value:
        raise ValueError(desc)


datc = methods(service)['setFrontClimateControl(II)V']
routes = dispatch(datc)
front = methods(climate / 'activities/InteriorClimateNew.smali')
click = methods(climate / 'activities/cv.smali')['onClick(Landroid/view/View;)V']
require('DATCManager;->setFrontClimateControl(II)V' in methods(climate / 'ClimateManager.smali')
        ['setFrontClimateControl(II)V'], 'manager')
require('IDATCService;->setFrontClimateControl(II)V' in methods(root / 'automotive/com/hkmc/datc/DATCManager.smali')
        ['setFrontClimateControl(II)V'], 'binder')
for flag, signal, method, button in [
    (51, 'MainBlower', 'M(Z)V', 'blower off'), (8, 'AutoSet', 'N(Z)V', 'auto'),
    (48, 'HeatSet', 'ht()V', 'heat'), (7, 'AirCleaningSet', 'O(Z)V', 'air clean'),
    (6, 'FrontModeSet', 'aS(I)V', None), (10, 'FrontDefog', None, None), (11, 'IntakeSet', None, None)]:
    code = branch(datc, routes[flag])
    require('HU_DATC_' + signal + '"' in code and '->sendILPacket' in code, signal)
    if method:
        body = front[method]
        require(re.search(r'const(?:/4|/16) v\d+, ' + hex(flag) + r'\s', body)
                and 'ClimateManager;->setFrontClimateControl(II)V' in body, method)
        if button:
            segment = click.split(' - ' + button + ' button clicked...')[1].split('button clicked...')[0]
            require('InteriorClimateNew;->' + method in segment, button)
        if flag in (8, 51):
            require('const/4 v2, 0x1' in body and '{v0, v1, v2}' in body, button)
    if flag == 51:
        require('const/4 v1, 0x0' in code, 'blower off encoding')
    print(flag, signal, method or 'service path only')
require('->pq:[I' in next(v for k, v in front.items() if k.startswith('Z(') and k.endswith(')[I')), 'airflow')
init = front['<init>()V']
label = re.search(r'fill-array-data v0, :(\w+)\s+iput-object v0, p0, .*;->pq:\[I', init)[1]
modes = re.findall('0x[0-9a-f]+', init.split('\n    :' + label + '\n')[1].split('.end array-data')[0])
require('->aS(I)V' in (climate / 'activities/de.smali').read_text(), 'touch handler')
print('Airflow lookup, availability depends on equipment:', [int(v, 16) for v in modes])

with (out / 'settings.csv').open('w', newline='') as handle:
    writer = csv.writer(handle)
    writer.writerow(['Group', 'Key', 'First case label', 'Direct helper references in case block'])
    for body in methods(vehicle / 'provider/l.smali').values():
        match = re.search('setRESStatusToController_(\\w+) keyID', body)
        if not match:
            continue
        table = dispatch(body)
        count = 0
        for key, label in table.items():
            case = branch(body, label)
            calls = sorted(set(a + '.' + b for a, b in re.findall(r'vehiclesettings/util/(\w+);->(\w+)\(', case)))
            if not calls:
                continue  # includes default slots in packed dispatch tables
            count += 1
            writer.writerow([match[1], key, label, ' / '.join(calls)])
        print(match[1], count, 'keys with direct helper references')
