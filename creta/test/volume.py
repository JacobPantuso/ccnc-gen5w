"""Exercise production volume checks, handlers and policy with a simulated audio manager."""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess
ccnc=Path(__file__).resolve().parents[2]
home=ccnc/'ccnc-home/src/main/java/dev/ccnc/home'
src=(home/'VolumeOsdService.java').read_text()
def extract(first,last):
    start=src.index(first)
    return src[start:src.index(last,start)]
assert all(word in src for word in ['TRANSACTION_onVolume', 'type = data.readInt()', 'ph.post(new Check(type))', 'ph.postDelayed(lateCheck, AFTER_MS)', 'dev.ccnc.permission.VOICE', 'isRearViewOn', 'ph.removeCallbacks(lateCheck)'])
java='''package dev.ccnc.home;
import java.lang.reflect.Method;

public class Replay {
    static int checks;
    static void ok(boolean b){ ++checks; if(!b)throw new AssertionError("check "+checks); }
    static class Log {static void w(Object... o){} static void i(Object... o){}}
    static class SystemClock {static long now=1000; static long uptimeMillis(){return now;}}
    static class StartupDiary {static void track(Object... o){}}
    static class Settings {static boolean off; static boolean volumeBarOff(Object o){return off;}}
    static class IBinder {boolean live=true; boolean isBinderAlive(){return live;}}
    static class Handler {
        Runnable pending; long delay;
        void postDelayed(Runnable r,long wait){pending=r;delay=wait;}
        void post(Runnable r){postDelayed(r,0);}
        void fire(){Runnable r=pending; pending=null; SystemClock.now+=delay;r.run();}
    }
    static class View {boolean muted; String label;}
    public static class Audio {
        int st=14,level=8;boolean muted;
        public int stream(){return st;} public boolean muted(){return muted;}
        public int get(int s){if(s!=st)throw new AssertionError("stale channel"); return level;}
    }
    final Handler h=new Handler(),pollH=new Handler();
    final View view=new View();
    Audio mgr=new Audio(); Method mCur,mGet,mMute;
    final String TAG="volume";
    int last=-1, lastStream=-1,stream=14,logged,pollFails,shown=-1;
    long slowAt=-1000;
    boolean barOff,destroyed,alive,lastMute;
    void alive(boolean on){alive=on;} void show(int v){shown=v;}
    String label(int st){return voiceOn(st)?"Voice":"normal";}
    Replay()throws Exception{
        mCur=Audio.class.getMethod("stream");mGet=Audio.class.getMethod("get",int.class);
        mMute=Audio.class.getMethod("muted");svcBinder=new IBinder();
    }
''' + extract('static final int W = 910',';') + ';\n'+extract('private void check(int stepType)','// ---- top OSD') +extract('private void poll(int stepType)',"/** The system's own name").replace('dev.ccnc.common.SystemChanges','Settings')+'''
    void quiet(){ok(h.pending==null);}
    void display(int v,String name,boolean muted){ok(h.pending!=null);h.fire();ok(shown==v && name.equals(view.label) && muted==view.muted);}
    void prompt(int st){
        check(-1);quiet();ok(alive);
        mgr.st=st;mgr.level=6;check(-1);quiet();ok(pollH.pending==null);
        mgr.level=9;check(st);quiet();ok(pollH.delay==100);
        voiceChannel=st;voiceUntil=SystemClock.now+120000;pollH.fire();quiet();
        mgr.level=10;check(st);display(10,"Voice",false);
        voiceChannel=-1;mgr.level=11;check(st);quiet();pollH.fire();display(11,"normal",false);
        mgr.level=12;check(st);mgr.st=14;check(-1);pollH.fire();quiet();
        mgr.st=st;check(st);ok(pollH.delay==100);pollH.fire();
        voiceChannel=st;shown=-1;h.fire();ok(shown==-1);
        voiceChannel=-1;mgr.st=14;mgr.muted=true;check(-1);display(12,"normal",true);
        mgr.muted=false;check(-1);display(12,"normal",false);
        mgr.level=13;check(14);display(13,"normal",false);
        check(-1);quiet();
        mgr.st=st;mgr.level=7;check(st);pollH.fire();display(7,"normal",false);
        mgr.st=14;mgr.level=8;check(st);quiet();
        mgr.st=st;mgr.level=9;check(st);voiceChannel=st;pollH.fire();quiet();
        mgr.level=10;check(st);display(10,"Voice",false);
    }
    void health(){
        listening=true;tick.run();ok(alive && pollH.delay==1000);
        mgr.level=-1;
        for(int i=0;i<4;i++){tick.run();ok(alive && pollH.delay==80);}
        tick.run();ok(!alive);quiet();
        mgr.level=8;tick.run();ok(alive && pollH.delay==1000);
        svcBinder.live=false;mgr.level=-1;tick.run();ok(!alive && !listening && pollH.delay==80);
        mgr.level=8;tick.run();ok(alive && pollH.delay==80);quiet();
        Settings.off=true;SystemClock.now+=1000;mgr.level++;tick.run();quiet();
        Settings.off=false;SystemClock.now+=1000;mgr.level++;tick.run();destroyed=true;h.fire();ok(shown==-1);
    }
    public static void main(String[] args)throws Exception{
        new Replay().prompt(13);new Replay().prompt(18);new Replay().health();
        System.out.println("PASS "+checks+" checks for CarPlay, Android Auto, Voice timing, stock fallback and mute");
    }
}
'''
with TemporaryDirectory() as tmp:
    f=Path(tmp)/'Replay.java'
    f.write_text(java)
    subprocess.run(['javac','--release','8','-Xlint:-options','-d',tmp,f,home/'VolumeStep.java'],check=True)
    subprocess.run(['java','-cp',tmp,'dev.ccnc.home.Replay'],check=True)
