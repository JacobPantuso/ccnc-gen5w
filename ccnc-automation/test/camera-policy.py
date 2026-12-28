"""Compile the real HMG action policy against a controllable named mode-service stub."""
from pathlib import Path
from tempfile import TemporaryDirectory
from subprocess import run

root = Path(__file__).resolve().parents[1]
policy = root/'src/hmgapi/AutomationPolicy.java'
src = root/'src/main/java/dev/ccnc/automation'
runner = (src/'Runner.java').read_text()
assert 'if (r.onlyParked && Signals.parked(c) != 1)' in runner.split('private void execute()')[1].split('Actions.run(c, s)')[0]
assert 'if (!AutomationPolicy.canRun(c))' in (src/'Actions.java').read_text()
files = {
    'Context.java': 'package android.content; public class Context {}',
    'IBinder.java': 'package android.os; public interface IBinder {}',
    'ServiceManager.java': """
package android.os;
public class ServiceManager {
    public static IBinder binder;
    public static IBinder getService(String name) {
        assert "com.hkmc.micom.mode".equals(name);
        return binder;
    }
}""",
    'IModeManager.java': """
package com.hkmc.mode;
import android.os.IBinder;
public interface IModeManager {
    boolean isRearViewOn();
    class Stub {
        public static IModeManager asInterface(IBinder b) {return (IModeManager)b;}
    }
}""",
    'Test.java': """
package dev.ccnc.automation;
import android.content.Context;
import android.os.*;
import com.hkmc.mode.IModeManager;
class Runner {static boolean reversing;}
class Signals {static boolean car; static boolean onCar(Context c){return car;}}
public class Test implements IBinder, IModeManager {
    int mode;
    public boolean isRearViewOn(){
        if (mode<0) throw new IllegalStateException();
        return mode!=0;
    }
    public static void main(String[] argv) {
        Context c = new Context();
        assert !AutomationPolicy.reverseTrigger();
        assert !AutomationPolicy.canRun(c);
        Signals.car = true;
        assert !AutomationPolicy.canRun(c);
        Test svc = new Test();
        ServiceManager.binder = svc;
        assert AutomationPolicy.canRun(c);
        svc.mode=1; assert !AutomationPolicy.canRun(c);
        svc.mode=-1; assert !AutomationPolicy.canRun(c);
        svc.mode=0; Runner.reversing=true; assert !AutomationPolicy.canRun(c);
        Runner.reversing=false; assert AutomationPolicy.canRun(c);
        assert AutomationPolicy.supports("battery");
        assert !AutomationPolicy.supports("window");
    }
}"""
}
with TemporaryDirectory() as d:
    folder = Path(d)
    for name, code in files.items():
        (folder/name).write_text(code)
    run(['javac','-d',d,str(policy),*map(str, folder.glob('*.java'))],check=True)
    run(['java','-ea','-cp',d,'dev.ccnc.automation.Test'],check=True)
print('PASS optional Park recheck, active and unknown camera, service recovery')
