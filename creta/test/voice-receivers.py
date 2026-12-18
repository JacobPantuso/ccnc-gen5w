"""Run after the Creta build. Exercise the receiver with synthetic readbacks and the production panel."""
from pathlib import Path
from tempfile import TemporaryDirectory
import xml.etree.ElementTree as ET
import subprocess

root = Path(__file__).resolve().parents[2]
android = '{http://schemas.android.com/apk/res/android}'
for app in ('home','navi','climate','settings'):
    project = root / ('ccnc-' + app)
    manifest = ET.parse(project/'src/main/AndroidManifest.xml')
    perm = 'dev.ccnc.permission.VOICE'
    declared = [p for p in manifest.findall('permission') if p.get(android+'name')==perm]
    assert len(declared)==1 and declared[0].get(android+'protectionLevel')=='signature'
    assert any(p.get(android+'name')==perm for p in manifest.findall('uses-permission'))
    receiver, = [r for r in manifest.findall('application/receiver') if r.get(android+'name').endswith('.VoiceReceiver')]
    assert receiver.get(android+'permission')==perm and receiver.get(android+'exported')=='true'
    assert receiver.find('intent-filter/action').get(android+'name')=='dev.ccnc.action.VOICE_COMMAND'
    name = manifest.getroot().get('package') + receiver.get(android+'name')
    assert (project/'build/classes'/(name.replace('.','/')+'.class')).is_file(), name
    print('Signature receiver OK', name)

ambient = list((root/'ccnc-home/build/classes/dev/ccnc/home').glob('QuickAmbient*.class'))
assert ambient and not any(b'SCONTROL_SET_REQ' in c.read_bytes() for c in ambient)
print('Quick Ambient uses no direct vehicle setter')

climate = root/'ccnc-climate'
subprocess.run(['python3', str(climate/'test/hmg-commands.py')], check=True)
# These relative-control tests cover the standalone implementation only.
source = next((climate/'src/main/java').rglob('VoiceReceiver.java')).read_text()
body = source[source.index('    private static synchronized Reply creta('):source.index('    private static Reply handle(')]
body = body.replace('android.os.SystemClock.uptimeMillis()', 'ticks()').replace('Thread.sleep(80);','').replace('dev.ccnc.common.VoiceVehicle.parked()', 'parked')
harness = '''
package dev.ccnc.climate;
import dev.ccnc.common.TempRange;
class TestVoice {
  static final int UNAVAILABLE=2, DONE=1, FAILED=0;
  static int ts, taps;
  static Float number;
  static boolean losePark, wrongDirection;
  static boolean parked=true, enabled=true, allowed=true, echo=true;
  static long ticks(){return ts+=75;}
  static Climate.State state = new Climate.State();
  static class Context {
    static final int MODE_PRIVATE=0;
    Context getSharedPreferences(String n,int mode){return this;}
    boolean getBoolean(String k,boolean d){return enabled;}
  }
  static class Intent {
    String cmd;
    String getStringExtra(String key){return cmd;}
    boolean getBooleanExtra(String key,boolean d){return true;}
    boolean hasExtra(String key){return number!=null;}
    float getFloatExtra(String key,float d){return number==null ? 23f:number;}
  }
  static class QuickCar {static boolean onCar(Context c){return true;}}
  static class Front {static Front connect(Context c){return new Front();}}
  static class Reply {
    int code;
    Reply(int c,String s){code=c;}
    Reply card(String a,String b,String c){return this;}
  }
  static Reply failed(){return new Reply(FAILED,"");}
  static String tempSide(Intent i){return "driver";}
  static Climate.State live(Front f){return state.copy();}
  static TestVoice liveSource=new TestVoice();
  boolean running(){return true;}
  boolean frontAllowed(){return allowed;}
  Climate.State snapshot(){return state.copy();}
  boolean press(int cmd,int val) {
    if (!Thread.holdsLock(liveSource)) throw new AssertionError("source not held");
    taps++;
    if (losePark) parked=false;
    if (echo) switch(cmd) {
      case 9: state.ac=val==1; break;
      case 4: state.blower+=((val==1) != wrongDirection) ? 1:-1; break;
      case 0x32: state.driverTemp+=val==1 ? .5f:-.5f; break;
      default: throw new AssertionError(cmd);
    }
    return true;
  }
  static void check(String action,int expected,int count) throws Exception {
    taps=0;
    Intent i=new Intent(); i.cmd=action;
    Reply r=creta(new Context(),i);
    if (r.code!=expected || taps!=count) throw new AssertionError(action+" code="+r.code+" taps="+taps);
  }
  public static void main(String[] args)throws Exception{
    state.celsius=true; state.fromVehicle=true; state.ac=false;
    check("climate.ac",2,0);
    state.frontReady=true; allowed=false;
    check("climate.ac",2,0);
    allowed=true; enabled=false;
    check("climate.ac",2,0);
    enabled=true; parked=false;
    check("climate.ac",2,0);
    parked=true;
    check("climate.ac",1,1);
    check("climate.fan_up",1,1);
    state.blower=4; number=1f;
    check("climate.fan_up",1,3);
    if(state.blower!=1) throw new AssertionError("absolute fan");
    check("climate.fan_up",1,0);
    parked=false;
    check("climate.fan_up",2,0);
    parked=true;
    number=8f;
    check("climate.fan_up",1,7);
    for(float n:new float[]{Float.NaN,0f,1.5f,9f}){
      number=n;
      check("climate.fan_up",2,0);
    }
    number=1f; losePark=true;
    check("climate.fan_up",2,1);
    losePark=false; parked=true; wrongDirection=true;
    check("climate.fan_up",0,1);
    wrongDirection=false; echo=false;
    check("climate.fan_up",0,1);
    echo=true; number=null;
    check("climate.temp_set",1,3);
    check("seat.heat",2,0);
    check("climate.defrost",2,0);
    echo=false;
    check("climate.cooler",0,1);
    System.out.println("Park, capability, preference, AC, relative and absolute fan, temperature and failed readback checks passed");
  }
''' + body + '}'
with TemporaryDirectory() as t:
    src = Path(t)/'TestVoice.java'
    src.write_text(harness)
    cp = str(climate/'build/classes')
    subprocess.run(['javac','-cp',cp,'-d',t,str(src)],check=True)
    subprocess.run(['java','-cp',t+':'+cp,'dev.ccnc.climate.TestVoice'],check=True)

# Compile the actual HMG-API code against synthetic telemetry. Exercise loss of Park,
# ownership checks, consent rejection and explicit control of which command goes out.
ev = (root/'ccnc-settings/src/hmgapi/CretaEv.java').read_text()
ev = ev[ev.index('    private static final String AC'):ev.index('    private final HmgApi')] + ev[ev.index('    static String voice('):ev.index('    static boolean build(')]
ev = ev.replace('    private static final String EV = VehicleSectionUsm.EV_PKG;', '')
stub = '''
package hmgapi.client;
import java.util.*;
public class HmgApi {
    public static String park="1", active="0", owner="ccnc-creta";
    public static boolean allow=true, losePark;
    public static int sent;
    public static HmgApi connect(){return new HmgApi();}
    public Map<String,String> vehicle(String... names) {
        Map<String,String> m=new HashMap<>();
        m.put("gear.park",park); m.put("hv.conditioning","2"); m.put("hv.ready","1");
        m.put("hv.conditioning_active",active);
        return m;
    }
    public static String colorReply;
    public String command(String key,String... args) {
        if ("status".equals(args[0])) return "ok ("+owner+")";
        if ("owner_change".equals(args[0])) {
            if(losePark) park="0";
            return allow ? "ok owner_change release":"refused";
        }
        if (!"conditioning".equals(key) && !"1".equals(park)) throw new AssertionError("not parked");
        sent++;
        if ("color".equals(args[0]) && !"ffaa00".equals(args[1])) throw new AssertionError("hex");
        if ("color".equals(args[0]) && colorReply!=null) return colorReply;
        if ("conditioning".equals(key) && allow) return "start".equals(args[0]) ? "ok conditioning started" : "ok conditioning stopped";
        return allow ? "ok "+String.join(" ",args):"refused";
    }
}
'''
commands = '''
import hmgapi.client.HmgApi;
import dev.ccnc.common.VoiceVehicle;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
class Commands {
''' + ev + '''
    public static void main(String[] args)throws Exception {
        HmgApi.park="0";
        assert voice(null, "ev.condition_on")!=null;
        HmgApi.sent=0;
        assert !VoiceVehicle.ambient(0xffffaa00);
        HmgApi.park="1";
        HmgApi.owner="other-mod";
        assert voice(null, "ev.condition_off")==null;
        HmgApi.active="1";
        assert voice(null, "ev.condition_on")==null;
        HmgApi.active="0";
        assert voice(null, "ev.unknown")==null;
        HmgApi.allow=false;
        assert !VoiceVehicle.ambient(0xffffaa00);
        HmgApi.allow=true;
        HmgApi.losePark=true;
        assert !VoiceVehicle.ambient(0xffffaa00);
        assert HmgApi.sent==0;
        HmgApi.losePark=false;
        HmgApi.park="1";
        HmgApi.owner="ccnc-creta";
        assert VoiceVehicle.ambient(0xffffaa00);
        assert voice(null, "ev.condition_on")!=null;
        HmgApi.park="0";
        assert voice(null, "ev.condition_off")!=null;
        HmgApi.park="1";
        assert HmgApi.sent==3;
        HmgApi.colorReply="ok color ff6930 (the car's nearest to ffaa00)";
        assert VoiceVehicle.ambient(0xffffaa00);
        for (String bad : new String[]{"ok color ffaa00junk","ok color ff6930 (the car's nearest to ffaa01)",
                "ok color zzzzzz (the car's nearest to ffaa00)", "refused: no ambient light status to restore"}) {
            HmgApi.colorReply=bad;
            assert !VoiceVehicle.ambient(0xffffaa00);
        }
        HmgApi.allow=false;
        assert voice(null, "ev.condition_on")==null;
        System.out.println("Ambient, conditioning, ownership, consent and lost Park checks passed");
    }
}
'''
with TemporaryDirectory() as t:
    client = Path(t)/'HmgApi.java'
    client.write_text(stub)
    src = Path(t)/'Commands.java'
    src.write_text(commands)
    subprocess.run(['javac','-d',t,str(src),str(client),str(root/'ccnc-common/voice/hmgapi/VoiceVehicle.java')],check=True)
    subprocess.run(['java','-ea','-cp',t,'Commands'],check=True)
