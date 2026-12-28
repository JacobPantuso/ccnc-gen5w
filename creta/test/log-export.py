#!/usr/bin/env python3
"""Exercise the actual collection and USB scripts without a car or root."""
import os
from pathlib import Path
import shutil
import subprocess
import tempfile

root = Path(__file__).resolve().parents[2]
with tempfile.TemporaryDirectory() as tmp:
    work = Path(tmp)
    source = work / 'Test.java'
    source.write_text(r'''
package dev.ccnc.common;

public class Test {
    public static void main(String[] args) {
        String pub = "10 8 8:1 / /storage/usb0 rw,nosuid - vfat disk rw";
        String media = "11 8 8:1 / /mnt/media_rw/usb1 rw - vfat disk rw";
        LogExport usb = LogExport.find(media + "\n" + pub);
        assert usb.path.equals("/storage/usb0") && usb.current(pub);
        assert !usb.current(pub.replace("10 ", "12 "));
        assert !usb.current(pub.replace("8:1", "8:2"));
        assert !usb.current(null) && !usb.current("");
        assert LogExport.find(media).path.equals("/mnt/media_rw/usb1");
        assert LogExport.find(pub.replace("rw,nosuid", "ro,nosuid")) == null;
        assert LogExport.find(pub.replace("usb0", "usb0/../etc")) == null;
        assert LogExport.find(pub.replace("usb0", "usb0-backup")) == null;
        assert LogExport.partial("ok logcat\nfailed (1) ps\n");
        assert LogExport.partial("ok logcat\nempty events\n");
        assert !LogExport.partial("ok logcat\nok events\n");
        assert !LogExport.collect(true, "owner").contains("nemesis livepatch");
        assert !LogExport.collect(false, "owner").contains("/data/hmgapi");
        System.out.print(args.length == 0 ? LogExport.COPY : LogExport.collect(true, "owner"));
    }
}
''')
    subprocess.run(['javac', '--release', '8', '-Xlint:-options', '-d', tmp, source,
                    root / 'ccnc-common/java/dev/ccnc/common/LogExport.java'], check=True)
    cmd = ['java', '-ea', '-cp', tmp, 'dev.ccnc.common.Test']
    copy = subprocess.check_output(cmd, text=True).replace('/proc/self/mountinfo', tmp + '/mountinfo')
    collect = subprocess.check_output(cmd + ['collect'], text=True).replace('/data/', tmp + '/data/')
    tools = work / 'tools'
    tools.mkdir()
    for name in ('chown', 'logcat', 'getenforce', 'getprop', 'dmesg', 'pm', 'df', 'ps', 'sync', 'dumpsys'):
        tool = tools / name
        tool.write_text('#!/bin/sh\n' + ('exit 2' if name == 'dumpsys' else 'echo sample') + '\n')
        tool.chmod(0o755)
    env = dict(os.environ, PATH=str(tools) + os.pathsep + os.environ['PATH'])
    logs = work / 'data/hmgapi/logs/hmgapi'
    logs.mkdir(parents=True)
    (logs / 'log.log').write_text('[other] irrelevant\n[ccnc-creta] ccNC: side popups hook in\n')
    raw, clean = work / 'raw', work / 'clean'
    clean.mkdir()
    (clean / 'summary.txt').write_text('sanitized')
    for sh in ('dash', 'mksh'):
        if not shutil.which(sh):
            continue
        subprocess.run([sh, '-c', collect, 'collect', raw], check=True, env=env)
        assert 'failed (2) activities' in (raw / 'SOURCES.txt').read_text()
        assert not (raw / 'activities.txt').exists()
        assert (raw / 'hmgapi-hooks.txt').read_text() == '[ccnc-creta] ccNC: side popups hook in\n'
        drive = work / sh
        drive.mkdir()
        (work / 'mountinfo').write_text('10 8 8:1 / %s rw,nosuid - vfat disk rw\n' % drive)
        def run(stamp, device='8:1'):
            return subprocess.run([sh, '-c', copy, 'copy', drive, stamp, clean, raw, device],
                                  env=env, capture_output=True).returncode
        assert run('wrong', '8:2') != 0 and not list(drive.iterdir())
        assert run('new') == 0
        dest = drive / 'ccNC logs/new'
        assert list(dest.iterdir()) == [dest / 'summary.txt']
        assert (dest / 'summary.txt').read_text() == 'sanitized'
        assert run('new') != 0
        (work / 'mountinfo').write_text('')
        assert run('unmounted') != 0 and not (drive / 'ccNC logs/unmounted').exists()
        print(sh, 'USB identity, missing and partial sources, hook filtering and clean-only copy passed')

    # Exercise the shipped scrubber with private-looking data in a hook line.
    # Stub device discovery only. No real paired devices or logs are required.
    sdk = Path(os.environ.get("ANDROID_HOME", Path.home() / "Android/Sdk"))
    android = sorted((sdk / "platforms").glob("*/android.jar"))[-1]
    (work / 'Log.java').write_text('''package android.util;
public class Log { public static int w(String t, String s, Throwable e) { return 0; } }
''')
    (work / 'Scrub.java').write_text('''package dev.ccnc.common;
import java.io.File;
class Profiles {
    static final int COUNT = 1;
    static String name(android.content.Context c, int i) { return "TestDriver"; }
}
class DevMenu { static String prop(String key) { return "UnitSerialABC"; } }
public class Scrub {
    public static void main(String[] args) throws Exception {
        LogScrub scrub = new LogScrub(null);
        File in = new File(args[0]);
        scrub.harvest(in);
        scrub.file(in, new File(args[1]));
    }
}
''')
    subprocess.run(['javac', '--release', '8', '-Xlint:-options', '-cp', android, '-d', tmp,
                    work/'Log.java', work/'Scrub.java',
                    root/'ccnc-common/java/dev/ccnc/common/LogScrub.java'], check=True)
    private = ['TestDriver', 'UnitSerialABC', '01:23:45:67:89:AB', 'test@example.org',
               '1HGCM82633A004352', '+919876543210']
    hook = '[ccnc-creta] ccNC: side popups hook in'
    (work/'input').write_text(hook + ' ' + ' '.join(private) + '\n')
    subprocess.run(['java', '-cp', tmp + os.pathsep + str(android), 'dev.ccnc.common.Scrub',
                    work/'input', work/'output'], check=True)
    result = (work/'output').read_text()
    assert hook in result and not any(value in result for value in private), result
    print('Hook evidence retained and sample personal data removed')
