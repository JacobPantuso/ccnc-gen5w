"""Check both reboot callers and host selection before the setup marker exists."""
from pathlib import Path
import os
import subprocess
from tempfile import TemporaryDirectory

root = Path(__file__).resolve().parents[2]
common = root / 'ccnc-common/java/dev/ccnc/common'
menu = (common / 'DevMenu.java').read_text()
a = menu.index('private static String root(String cmd, long timeoutMs, boolean once)')
method = menu[a:menu.index('\n    }', a) + 6]
with TemporaryDirectory() as tmp:
    work = Path(tmp)
    (work / 'DevMenu.java').write_text('''
package dev.ccnc.common;
import java.io.*;
class Log { static void i(String t, String m) {} }
class RootServer {
    static final String RESTART = "ccnc:restart", NAME = "mock";
    static String sent;
    static int result;
    static Object[] run(String cmd, long ms) {
        sent = cmd;
        return new Object[]{result, "mock"};
    }
}
class DevMenu {
    static final String TAG = "test";
    static final String[] NEMESIS = {"./unused", "./mock-cli"};
    static String read(String file) { return System.getProperty("marker"); }
''' + method + '''
    public static void main(String[] args) {
        boolean hmg = Boolean.parseBoolean(args[0]);
        assert Backend.hmgapi() == hmg;
        for (String cmd : new String[]{"setprop sys.powerctl reboot", "sync; setprop sys.powerctl reboot"}) {
            for (int code : new int[]{-1, -2, 13, 0}) {
                RootServer.result = code;
                RootServer.sent = null;
                String msg = root(cmd, 15000, false);
                assert hmg ? RootServer.RESTART.equals(RootServer.sent) : RootServer.sent == null;
                assert msg.startsWith("Ran through") == (!hmg || code == 0);
                assert new File("cli-called").exists() != hmg;
            }
        }
    }
}
''')
    (work / 'SystemClock.java').write_text('''package android.os;
public class SystemClock { public static long uptimeMillis() { return System.currentTimeMillis(); } }
''')
    cli = work / 'mock-cli'
    cli.write_text('#!/bin/sh\ntouch cli-called\n')
    cli.chmod(0o700)

    def run(*args):
        subprocess.run(args, cwd=work, check=True)

    run('javac', '--release', '8', '-Xlint:-options', '-d', '.', common/'Backend.java',
        'DevMenu.java', 'SystemClock.java')
    run('java', '-ea', 'dev.ccnc.common.DevMenu', 'false')
    (work / 'cli-called').unlink()
    run('java', '-ea', '-Dmarker=hmgapi', 'dev.ccnc.common.DevMenu', 'true')
    (work / 'HmgMod.java').write_text('package dev.ccnc.common; final class HmgMod {}')
    run('javac', '--release', '8', '-Xlint:-options', '-d', '.', 'HmgMod.java')
    run('java', '-ea', 'dev.ccnc.common.DevMenu', 'true')

    for stock in (work / 'missing', work):
        env = dict(os.environ, HMGAPI_SDK=tmp, MOD_KEY='dummy', MOD_UUID='dummy', SIGN_KS='dummy',
                   SIGN_PASS_FILE='dummy', STOCK=str(stock))
        r = subprocess.run(['bash', root / 'creta/build.sh'], env=env, capture_output=True, text=True)
        assert r.returncode and 'STOCK must' in r.stdout, r
print('Host selection, restart routing, missing service and stock checks passed')
