"""Check Creta routing against the owner's deodexed HKMC_VehicleSetting directory (argument 1)."""
from pathlib import Path
import re
import sys
import tempfile
import subprocess
root = Path(__file__).resolve().parents[2]
src = root / "ccnc-settings/src/main/java/dev/ccnc/settings/sections"
stock = Path(sys.argv[1]) / 'com/android/vehiclesettings'
ui = (stock/'ui/aw.smali').read_text()
provider = (stock/'provider/l.smali').read_text()
activity = (stock/'VehicleSetting.smali').read_text()
usm = (src/'VehicleSectionUsm.java').read_text()
view = (src/'VehicleSection.java').read_text()
# The upstream CVEV table and 260902 share these checks, including the climate factory.
assert 'if (dev.ccnc.common.Creta.is()) return KIA_V016;' in usm
table = re.search(r'KIA_V016 = new CheckNames\(([^)]+)\)', usm)[1]
assert re.findall(r'"([^"]+)"', table)[1:] == [
    'Pb','PB','qe','tn','B','vh','Pn','tl','Ch','Qe','Qf','to']
for cls, method in [('Utils', i) for i in ('Pb','PB','Pn','tl','Qe','Qf','to')] + [
        ('DoorTrunkUtils','Ch'),('HeadUpUtils','qe'),('ClusterUtils','tn'),('o','vh')]:
    assert f'util/{cls};->{method}()Z' in ui, method
assert 'util/o;->B(Landroid/content/Context;)' in ui
for extra in ['SSEARCH_STATUS', 'SSEARCH_TAB']:
    assert extra in activity and extra in view
assert '->lid:Ljava/lang/String;' in activity and 'putExtra("SSEARCH_TAB", menu.name)' in view
print("PASS 260902 feature checks and stock search tab contract")
for key, setter, getter, which in [(30957, 'pG', 'Vs', 'Front'), (30968, 'pG', 'Vs', 'Front'), (30958, 'pH', 'Vu', 'Rear')]:
    for helper, sig in [(setter,'(I)V'),(getter,'()I')]:
        block, = [b for b in provider.split('.method ') if f'0x{key:x} ->' in b and f'ConvenienceUtils;->{helper}{sig}' in b]
        label = re.search(f'0x{key:x} -> :(\\w+)', block)[1]
        case = block.split('\n    :' + label + '\n')[1].split('\n    :sswitch_')[0]
        if helper == setter:
            assert 'const/4 v2, 0x1' in block and 'const/4 v3, 0x2' in block
            for reg in ('v2', 'v3'):
                assert 'invoke-static {'+reg+'}, Lcom/android/vehiclesettings/util/ConvenienceUtils;->'+helper+sig in case
        else:
            assert '->'+helper+sig in case and '->hB(I)I' in case
    chain = (stock/'util/ConvenienceUtils.smali').read_text().split('.method public static '+setter+'(I)V')[1].split('.end method')[0]
    method = 'setConvenience_WirelessChargingSystem'+which+'(I)V'
    assert 'util/a;->'+method in chain and 'USMManager;->'+method in (stock/'util/a.smali').read_text()
    print("PASS wireless pad GET and SET", key, which)
with tempfile.TemporaryDirectory() as d:
    stub = Path(d)/'Creta.java'
    stub.write_text('package dev.ccnc.common; public class Creta { public static boolean is() { return true; } }')
    test = Path(d)/'Policy.java'
    test.write_text('''package dev.ccnc.settings.sections;
class Policy {
    public static void main(String[] args) {
        for (int i = 0; i < 50000; ++i) {
            boolean allowed = i==30527 || i==30528 || i==30530 || i==30533 || i==30957 || i==30958 || i==30968;
            if (allowed != SmartControl.writable("com.android.vehiclesettings", i)
                || SmartControl.writable("com.hkmc.daudio.app.ev3", i)) throw new AssertionError(i);
        }
    }
}''')
    subprocess.run(['javac','--release','8','-nowarn','-d',d,stub,test,src/'SmartControl.java'],check=True)
    subprocess.run(['java','-cp',d,'dev.ccnc.settings.sections.Policy'],check=True)
print("PASS exactly seven inline switches, no other SET keys through SmartControl")
