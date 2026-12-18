"""Pass the disassembled 260902 android.policy.odex directory."""
from pathlib import Path
from subprocess import run
from tempfile import TemporaryDirectory
import re
import sys

home = Path(__file__).resolve().parents[2] / 'ccnc-home/src/main/java/dev/ccnc/home'
volume = (home / 'VolumeOsdService.java').read_text()
notice = (home / 'ClimateNotice.java').read_text()
policy = next(Path(sys.argv[1]).rglob('PhoneWindowManager.smali')).read_text()
method = policy.split(' windowTypeToLayerLw(')[1].split('.end method')[0]
table = method.split('.packed-switch 0x7d0')[1].split('.end packed-switch')[0].split()


def layer(window):
    entry = table[window - 2000]
    return int(re.search(r'^    ' + entry + r'\s+const/16 v0, (0x\w+)', method, re.M)[1], 16)


assert layer(2006) == layer(2032) == 19 < layer(2035) == 20 < layer(2010)
assert 'VOL_TYPE = WindowManager.LayoutParams.TYPE_SYSTEM_OVERLAY;' in volume
assert 'new WindowManager.LayoutParams(WIN_W, H,\n                VOL_TYPE,' in volume
assert 'SDK_INT >= 26 ? 2038 : VolumeOsdService.VOL_TYPE;' in notice
assert 'new WindowManager.LayoutParams(WIN_W, H, type,' in notice
assert 'show(int v) {\n        if (!canShowOsd(this)) return;' in volume
assert 'title == null || !canShowOsd(this)) return;' in volume
assert 'showNow(Context c, Match m) {\n        if (!VolumeOsdService.canShowOsd(c)) return;' in notice

guard = volume[volume.index('private static Object modes;'):volume.index('private void show(int v)')]
stub = """
package com.hkmc.mode;
import java.lang.reflect.Method;
public class ModeManager {
    public static class Context { Context getApplicationContext() {return this;} }
    static class android { static class os { static class Build { static class VERSION { static int SDK_INT = 19; }}}}
    static int count;
    static Boolean rear;
    static boolean failed;
    public ModeManager(Context c) { count++; }
    public Boolean isRearViewOn() { if (failed) throw new IllegalStateException(); return rear; }
""" + guard + """
    public static void main(String[] args) {
        Context c = new Context();
        assert !canShowOsd(c);
        rear = false; assert canShowOsd(c);
        rear = true; assert !canShowOsd(c);
        assert count == 1;
        failed = true; assert !canShowOsd(c);
        failed = false; rear = false; assert canShowOsd(c);
        assert count == 2;
    }
}
"""
with TemporaryDirectory() as tmp:
    source = Path(tmp) / 'ModeManager.java'
    source.write_text(stub)
    run(['javac', '--release', '8', '-nowarn', '-d', tmp, str(source)], check=True)
    run(['java', '-ea', '-cp', tmp, 'com.hkmc.mode.ModeManager'], check=True)
print('PASS stock layer order and camera guard, including unknown status and recovery')
