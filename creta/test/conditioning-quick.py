"""Exercise Quick Control's Creta receiver with synthetic vehicle reads and daemon replies."""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess

root = Path(__file__).resolve().parents[2]
s = (root / 'ccnc-settings/src/hmgapi/CretaEv.java').read_text()
assert 'if (!STATE.equals(reading) && !"1".equals(api.vehicle("gear.park").get("gear.park")))' in s
assert s.count('vehicle("gear.park")') == 1
body = s[s.index('    private static final String AC'):s.index('    private static final String EV')]
body += s[s.index('    static void status('):s.index('    static boolean build(')]
receiver = next((root / 'ccnc-settings/src/main').rglob('VoiceReceiver.java')).read_text()
body += receiver[receiver.index('    private static String explanation'):receiver.index('    private static String T(')]
assert 'card.putString("reply", say)' in receiver
test = """
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
class QuickTest {
    static AtomicBoolean writing = new AtomicBoolean();
    static class Bundle {
        int state = -1;
        void putInt(String key, int x){if ("state".equals(key)) state=x;}
        void putBoolean(String key, boolean x){}
    }
    static Map<String,String> values = new HashMap<>();
    static String owner = "ok waiting (egmp-aa-ev-standalone)";
    static String reply;
    static int writes;
    static class HmgApi {
        static HmgApi connect(){return new HmgApi();}
        Map<String,String> vehicle(String... names){return values;}
        String command(String cmd,String action) throws Exception {
            if ("status".equals(action)) return owner;
            writes++;
            if (reply == null) throw new java.io.IOException("refused: waiting for the owner to allow conditioning for ccnc-creta");
            return reply;
        }
    }
""" + body.replace("android.os.Bundle", "Bundle") + """
    static void read(String active, String stage, int expect) throws Exception {
        values.put(ACTIVE, active); values.put(STATE, stage);
        Bundle b = new Bundle();
        status(b,true,false);
        assert b.state == expect : stage;
    }
    static void refuse(boolean start,String expect) {
        String[] reasons = new String[1];
        assert voice(reasons, start ? "ev.condition_on" : "ev.condition_off") == null;
        assert expect.equals(reasons[0]) : reasons[0];
        assert !explanation(expect).isEmpty();
    }
    public static void main(String[] args) throws Exception {
        read(null,null,-1);
        read("0","active",1);
        read("1","active",2);
        read("1","stopping",3);
        read("0","stopping",3);
        read("0","off",0);
        values.put(MODE,"1"); refuse(true,"mode_off");
        values.put(MODE,"2"); values.put(READY,"0"); refuse(true,"not_ready");
        values.put(READY,"1");
        values.put("gear.park","0"); refuse(false,"other_owner");
        assert writes == 0;
        refuse(true,"approval_needed");
        reply = "ok already conditioning (egmp-aa-ev-standalone)";
        refuse(true,"other_owner");
        reply = "refused: the pack is warm (25 C)";
        refuse(true,"warm");
        owner = "ok active (ccnc-creta)";
        reply = "ok conditioning stopped";
        assert voice(null,"ev.condition_off") != null;
        reply = "ok conditioning started";
        assert voice(null,"ev.condition_on") != null;
        assert writes == 5;
    }
}
"""
with TemporaryDirectory() as t:
    path = Path(t) / 'QuickTest.java'
    path.write_text(test)
    subprocess.run(['javac','-d',t,str(path)],check=True)
    subprocess.run(['java','-ea','-cp',t,'QuickTest'],check=True)
print('PASS Quick Battery status, non-P sessions, parked settings, ownership, approval and warm-pack refusals')
