"""Read-only SU2IEV India 260902 proof for the optional timed banner hooks.

Pass the disassembled RightScreenHome.odex directory, RightScreenHome.apk and
the expanded map directory for this firmware. Set AAPT to the SDK binary.
"""
import json
import os
import re
import subprocess
import sys
from pathlib import Path

tree, apk, folder = map(Path, sys.argv[1:])
car = json.loads((folder / 'car.json').read_text())
assert (car['model'], car['region'], car['firmware']) == ('su2iev', 'ind', '260902')
points = json.loads((folder / 'rightscreen.json').read_text())


def source(key):
    return (tree / (points['rightscreen.' + key]['class'].replace('.', '/') + '.smali')).read_text()


def method(body, signature):
    result = re.findall(r'^\.method [^\n]* ' + re.escape(signature) + r'\n(.*?)^\.end method', body, re.M | re.S)
    assert len(result) == 1, signature
    return result[0]


home = source('Home')
page = source('AvOffView')
enable = points['rightscreen.AvOffView.show']['method'] + '(Z)V'
banner = points['rightscreen.AvOffView.refresh']['method'] + '()V'
owner = points['rightscreen.AvOffView']['class'].replace('.', '/') + ';->'
after = home.split('" avOff() AvOff View Osd Show"', 1)[1].split('.end method', 1)[0]
assert after.index(owner + enable) < after.index(owner + banner)
assert 'onSplitScreenViewEnabled' in method(page, enable)
assert home.count(owner + banner) == 1
assert all(ms in method(page, banner) for ms in ('0x1388', '0xbb8'))
print('PASS timed AV-off display is separate from panel enable')
