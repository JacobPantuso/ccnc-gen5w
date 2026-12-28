#!/usr/bin/env python3
"""Check each EV3 dialog layout, including resource variants, against EvPopupStyle."""
from pathlib import Path
import re
import subprocess
import sys
import zipfile

aapt, apk, smali = sys.argv[1:]
package = 'com.hkmc.daudio.app.ev3'
folder = Path(smali) / package.replace('.', '/') / 'service/popup'


def dump(*args):
    return subprocess.check_output([aapt, 'dump', *args], text=True)


resources = dump('resources', apk)
ids = {name: value for value, name in re.findall(
    r'spec resource (0x\w+) ' + re.escape(package) + r':(?:id|layout)/(\w+):', resources)}
manifest = dump('xmltree', apk, 'AndroidManifest.xml')
files = zipfile.ZipFile(apk).namelist()
common = [('batteryWarn', 'button_ok', 1, 1)]
for activity, layout, panels in [
    ('LowBatteryActivity', 'layout_low_battery', [
        ('low_battery_warning_layout', 'lowbattery_button_ok', 8, 5),
        ('unable_to_start_vehicle_layout', 'unable_to_start_ok', 3, 5)]),
    ('ChargingFaultPopupActivity', 'layout_charging_fault_popup_std', common),
    ('UsingClimateWarningActivity', 'layout_using_electric_warning_popup', common)
]:
    assert package + '.service.popup.' + activity in manifest
    code = (folder / (activity + '.smali')).read_text()
    assert '.field private gl:Landroid/view/View;' in code
    assert ids[layout] in code and ids['popup_empty_layout'] in code
    variants = [f for f in files if f.endswith('/' + layout + '.xml')]
    assert variants, layout
    for path in variants:
        lines = dump('xmltree', apk, path).splitlines()
        for panel, action, buttons, labels in panels:
            start, = [i for i, line in enumerate(lines) if 'android:id(' in line and '@' + ids[panel] in line]
            indent = len(lines[start]) - len(lines[start].lstrip()) - 2
            end = next((i for i in range(start + 1, len(lines))
                        if 'E: ' in lines[i] and lines[i].index('E: ') <= indent), len(lines))
            part = '\n'.join(lines[start:end])
            assert '@' + ids[action] in part, action
            assert part.count('E: Button ') == buttons and part.count('E: TextView ') == labels, panel
            print('ok', path, panel, buttons, 'buttons', labels, 'labels')
