"""Run the production step dispatcher with counted service boundaries."""
from pathlib import Path
from subprocess import run
from tempfile import TemporaryDirectory

app = Path(__file__).resolve().parents[2] / "ccnc-automation"
src = app / "src/main/java/dev/ccnc/automation"
actions = (src / "Actions.java").read_text()
editor = (src / "EditorActivity.java").read_text()
main = (src / "MainActivity.java").read_text()
assert "if (!AutomationPolicy.supports((String) x[0])) continue;" in editor
assert 'if (AutomationPolicy.supports("set")) for (CarSettings.Item' in editor
assert 'if (AutomationPolicy.supports("ext")) for (Extensions.Item' in editor
assert "if (!AutomationPolicy.supports(s.type)) return;" in editor
assert "if (!AutomationPolicy.supports(step.type))" in main
assert "IBCMService" not in (app / "src/hmgapi/Windows.java").read_text()

policy = (app / "src/hmgapi/AutomationPolicy.java").read_text()
code = """
package dev.ccnc.automation;
class Dispatcher {
    static class Context {}
    static class Bundle {}
    static class Model {
        static final int MAX_WAIT = 300;
        static class Step { String type, s = "demo"; int a = 1; Step(String type){this.type=type;} }
    }
    static int sent;
    static class Notice { static void show(Object... a){sent++;} }
    static class Log { static void w(Object... a) {throw new AssertionError();} }
    static class Store { static String TAG = "test"; }
    static class SystemClock { static void sleep(long t) {AutomationPolicy.allowed=false;} }
    static class AutomationPolicy {
        static boolean allowed=true;
""" + policy[policy.index("    static boolean supports("):policy.index("    // Only invoked")] + """
        static boolean canRun(Context c){return allowed;}
    }
    static String side(String s, boolean b){return s;}
    static boolean on(int a){return a != 0;}
    static Result command(Object... a){sent++; return new Result(true,null);}
""" + ''.join('    static Result ' + name + '(Object... a){sent++; return new Result(true,null);}\n'
              for name in ['window','airflow','app','play','volume','source','set','ext']) + actions[
    actions.index('    static final class Result'):actions.index('    /** An "if" step')
] + """
    public static void main(String[] args) {
        Context c = new Context();
        for(String s : new String[]{"window","airflow","app","play","volume","source","set","ext","wheel","unknown","ac","temp","driver_only","sync","fan"})
            assert !run(c,new Model.Step(s)).ok;
        assert sent==0;
        assert run(c,new Model.Step("battery")).ok && sent==1;
        assert run(c,new Model.Step("wait")).ok;
        assert !run(c,new Model.Step("battery")).ok;
        assert !run(c,new Model.Step("notice")).ok && sent==1;
        try {Windows.move(true,true,6); throw new AssertionError();}
        catch (UnsupportedOperationException expected) {}
    }
}
"""
with TemporaryDirectory() as temp:
    path = Path(temp) / "Dispatcher.java"
    path.write_text(code)
    run(["javac", "-d", temp, str(path), str(app / "src/hmgapi/Windows.java")], check=True)
    run(["java", "-ea", "-cp", temp, "dev.ccnc.automation.Dispatcher"], check=True)
print("PASS step filtering, stale window refusal, no dispatch after Park loss")
