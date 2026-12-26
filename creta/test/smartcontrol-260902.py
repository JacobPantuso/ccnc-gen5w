#!/usr/bin/env python3
"""Checks ccNC Settings' SmartControl table (the stock-table items ccNC changes) against one car's own files.

  smartcontrol.py <stock smali: deodexed HKMC_VehicleSetting> <framework smali: automotive> <framework smali: automotive-service> <SmartControl.java>

For every row {pkg, keyID, stock helper, USM method}: the stock smart-control receiver acts only on type 678 and the
stock item table's type column is 678; its CLUSTER SET handler sends statusValue 0 -> helper(1) and 1 -> helper(2)
for that keyID; the helper calls util.a.<USM method>, which calls USMManager.<USM method>; IUSMService declares it
with a Stub TRANSACTION_ code; and USMService implements it with sendClusterContent (the message the confirmed
Welcome-sound change used). Must-fail controls: a wrong row is caught, and a driver-assist key isn't in the table.
Firmware code stays local: nothing is written but stdout.
"""
import os, re, sys

fails = 0
def check(ok, what):
    global fails
    print(("ok   " if ok else "FAIL ") + what)
    if not ok: fails += 1

veh, fw, fws, java = sys.argv[1:5]
P = veh + '/com/android/vehiclesettings/'

def method(path, start_re):
    s = open(path).read()
    for m in re.finditer(r'^\.method (.*)$', s, re.M):
        if re.search(start_re, m.group(1)):
            end = s.index('.end method', m.end())
            return s[m.start():end]
    return None

def methods(path):
    s = open(path).read()
    return [s[m.start():s.index('.end method', m.end())] for m in re.finditer(r'^\.method .*$', s, re.M)]

rows = re.findall(r'\{VEHICLE, "(\d+)", "ClusterUtils\.(\w+)", "(\w+)", "([AB])"\}', open(java).read())
check(len(rows) > 0, "SmartControl rows read: %d" % len(rows))

# the receiver and the table's type
rcv = open(P + 'provider/VehicleSettingsSearchReceiver.smali').read()
check('SCONTROL_SET_REQ' in open(P + 'provider/ae.smali').read() and re.search(r'const/16 v\d+, 0x2a6', rcv) is not None,
      "stock receiver handles SCONTROL_SET_REQ for type 678 (0x2a6)")
prov = open(P + 'provider/VehicleSettingsProvider.smali').read()
check(re.search(r'const/16 (v\d+), 0x2a6\s+iput \1, v\d+, Lcom/android/vehiclesettings/provider/m;->cMC:I', prov) is not None
      and re.search(r'\.field public static final cGh:I = 0x2a6', open(P + 'provider/l.smali').read()) is not None,
      "stock item table's type column is l.cGh = 678 (what ccNC sends back as type)")

# the CLUSTER SET handler: key -> case label -> (status 0 -> helper(1), status 1 -> helper(2))
lsm = P + 'provider/l.smali'
clu = None
for m in methods(lsm):
    if '(Landroid/content/Context;III)V' in m.split('\n')[0] and 'setRESStatusToController_CLUSTER keyID' in m:
        clu = m
check(clu is not None, "stock CLUSTER SET handler found (setRESStatusToController_CLUSTER)")
consts = dict((r, int(v, 16)) for r, v in re.findall(r'^\s+const/4 (v\d+), (-?0x[0-9a-f]+)', clu.split('.line')[0], re.M)) if clu else {}
table = dict((int(k, 16), l) for k, l in re.findall(r'^\s+(-?0x[0-9a-f]+) -> :(sswitch_\w+)', clu or '', re.M))

def case(key):
    """helper called for status 0 and status 1 (with the constant passed), or None"""
    lab = table.get(key)
    if lab is None: return None
    body = clu[clu.index('    :%s\n' % lab):]
    ins = [l.strip() for l in body.split('\n') if l.strip() and not l.strip().startswith('.line')][1:9]
    pat = [r'if-nez p3, :(\w+)', r'invoke-static \{(v\d+)\}, Lcom/android/vehiclesettings/util/ClusterUtils;->(\w+)\(I\)V',
           r'goto', r':(\w+)', r'if-ne p3, (v\d+), :\w+',
           r'invoke-static \{(v\d+)\}, Lcom/android/vehiclesettings/util/ClusterUtils;->(\w+)\(I\)V', r'goto']
    got = []
    for p, l in zip(pat, ins):
        m = re.match(p, l)
        if not m: return None
        got.append(m.groups())
    if got[0][0] != got[3][0]: return None
    return (got[1][1], consts.get(got[1][0]), consts.get(got[4][0]), got[5][1], consts.get(got[5][0]))

def chain(helper, usm):
    h = method(P + 'util/ClusterUtils.smali', r'static %s\(I\)V' % helper)
    a = method(P + 'util/a.smali', r' %s\(I\)V' % usm)
    return (h is not None and 'Lcom/android/vehiclesettings/util/a;->%s(I)V' % usm in h
            and a is not None and 'Lcom/hkmc/usm/USMManager;->%s(I)V' % usm in a)

stub = open(fw + '/com/hkmc/usm/IUSMService$Stub.smali').read()
iface = open(fw + '/com/hkmc/usm/IUSMService.smali').read()
svc = fws + '/com/hkmc/micom/USMService.smali'

def family(usm):
    m = method(svc, r'public %s\(I\)V' % usm)
    return m is not None and 'Lcom/hkmc/micom/USMService;->sendClusterContent(II)V' in m

def row_ok(key, helper, usm, quiet=False):
    c = case(key)
    ok = (c is not None and c[0] == helper == c[3] and c[1] == 1 and c[2] == 1 and c[4] == 2
          and chain(helper, usm) and ('.method public abstract %s(I)V' % usm) in iface
          and ('TRANSACTION_%s:I' % usm) in stub and family(usm))
    if not quiet:
        check(c is not None and c[0] == helper == c[3] and c[1] == 1 and c[2] == 1 and c[4] == 2,
              "key %d: status 0 -> ClusterUtils.%s(1) off, status 1 -> %s(2) on (stock receiver)" % (key, helper, helper))
        check(chain(helper, usm), "  ClusterUtils.%s -> util.a.%s -> USMManager.%s" % (helper, usm, usm))
        check(('.method public abstract %s(I)V' % usm) in iface and ('TRANSACTION_%s:I' % usm) in stub,
              "  IUSMService.%s(I)V with a Stub code on this firmware" % usm)
        check(family(usm), "  USMService.%s -> sendClusterContent (the confirmed Welcome-sound message)" % usm)
    return ok

for key, helper, usm, cls in rows:
    row_ok(int(key), helper, usm)

# must-fail controls
check(not row_ok(30533, 'lD', 'setCluster_TrafficInfo', quiet=True), "must-fail control: a wrong row (Welcome sound as Traffic info) is caught")
check(not row_ok(30020, 'lH', 'setCluster_WelcomeSound', quiet=True), "must-fail control: a driver-assist key (30020) has no cluster case")
check('"30020"' not in open(java).read(), "must-fail control: driver-assist key 30020 (leading vehicle departure) isn't writable")
check(all(k.startswith('305') for k, _, _, _ in rows), "only cluster items (keys 305xx) are writable")
print("PASS" if fails == 0 else "%d FAILED" % fails)
sys.exit(0 if fails == 0 else 1)
