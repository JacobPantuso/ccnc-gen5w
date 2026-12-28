"""Compare the style policy with the stock Creta lock variants. Pass APK and deodexed service."""
import os, pathlib, re, subprocess, sys, zipfile
apk, service = sys.argv[1:]
aapt = os.environ.get("AAPT", "aapt")
def dump(*args):
    return subprocess.check_output([aapt, "dump", args[0], apk, *args[1:]], text=True)
pkg = 'com.hkmc.telematics.apps.Vrm.main'
manifest = dump("xmltree", "AndroidManifest.xml")
assert 'package="'+pkg+'"' in manifest and 'ValetModeServiceNew' in manifest
smali = pathlib.Path(service).read_text()
assert '0x7f0' in smali and 'WindowManager$LayoutParams;-><init>(IIIIIII)' in smali
res = dump("resources")
ids = dict(re.findall(r'spec resource (0x[0-9a-f]+) .*?:id/(\w+):',res))
layouts = dict(re.findall(r'spec resource (0x[0-9a-f]+) .*?:layout/(\w+):',res))
files = [f for f in zipfile.ZipFile(apk).namelist() if re.fullmatch(r'res/layout[^/]*/valet_mode_(management_new|screen_lock|digital_key_screen_lock).xml', f)]
assert len(files)==9
for f in files:
    assert next(i for i,n in layouts.items() if n == pathlib.Path(f).stem) in smali
    names, stack = {}, {}
    for line in dump("xmltree", f).splitlines():
        depth = len(line)-len(line.lstrip())
        if 'E: ' in line: stack[depth] = [line.split()[1],None]
        if 'android:id(' in line:
            key = ids[line.split('@')[-1]]
            stack[depth-2][1] = key
            names[key] = [stack[i][:] for i in range(2,depth,2)]
    title = names['textView1']
    assert title[-2]==['RelativeLayout','RelativeLayout_titleBarArea'] and title[-3][0]=='RelativeLayout'
    for k in ['main_msg','textView1']+[v+s for v in ['valet_mode_on','valet_ign_off','valet_driving_distance','valet_driving_time','valet_top_speed'] for s in ['', '_txt']]:
        assert names[k][-1][0]=='TextView', (f,k)
    if 'management_new' in f:
        assert 'ime_bg' in names and 'main_block_msg' not in names
        for b in 'zero one two three four five six seven eight nine clear'.split(): assert names['btn_'+b][-1][0]=='Button'
    else: assert 'ime_bg' not in names and names['main_block_msg'][-1][0]=='TextView'
    print('PASS',f)
hook=(pathlib.Path(__file__).resolve().parents[1]/'mod/src/dev/ccnc/hmgapi/ValetStyle.java').read_text()
for token in ['.getText(','.setText(','.setOn', '.setVisibility(','.addView(','.setResult(','.setThrowable(', '.setEnabled(','.setLayoutParams(','.setFocusable(','.setClickable(','.getTag(','.getContentDescription(']:
    assert token not in hook,token
