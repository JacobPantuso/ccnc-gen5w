"""Host check of the production runner's idle transitions and profile scan."""
from pathlib import Path
import tempfile, subprocess

src = Path(__file__).resolve().parent.parent / 'src/main'
java = src / 'java/dev/ccnc/automation'
runner = (java/'Runner.java').read_text()
store = (java/'Store.java').read_text()
assert 'android:name=".Runner$Wake" android:exported="false"' in (src/'AndroidManifest.xml').read_text()
assert '|| !Store.anyEnabled(c)' in runner
assert 'failed > 0 && AutomationPolicy.canRun(c)' in runner
assert 'running.remove(r.id); stopIfIdle();' in runner
assert 'listen();' not in runner.split('void onCreate()')[1].split('private boolean listening')[0]

fixture = """
import java.util.*;
class Runner {
    static class Context {}
    static class Intent {String a; Intent(String a){this.a=a;} String getAction(){return a;}}
    static class Profiles {static final int COUNT=3;}
    static class Model {static class Routine {boolean on; Routine(boolean on){this.on=on;}}}
    static class Store {
        static int ALL=-1, enabled=-2;
        static List<Model.Routine> load(Object c, int p) {return Arrays.asList(new Model.Routine(enabled==p));}
""" + store[store.index('    static synchronized boolean anyEnabled'):store.index('    static synchronized List<Model.Routine> load')].replace("Context c","Object c") + """
    }
    int starts,stopped,listenCount,events,loads;
    final int START_STICKY=1,START_NOT_STICKY=2,POLL_MS=2000;
    final String RUN="run",RELOAD="reload";
    Set<Integer> running=new HashSet<>();
    List<Model.Routine> routines=new ArrayList<>();
    Map<Long,Runnable> pending=new HashMap<>();
    Runnable poll=()->{};
    class Handler {
        Set<Runnable> queued=new HashSet<>();
        void post(Runnable job){job.run();}
        void postDelayed(Runnable job,int time){queued.add(job);}
        void removeCallbacks(Runnable job){queued.remove(job);}
    }
    Handler h=new Handler();
    void stopSelf(int id){stopped=id;}
    void listen(){listenCount++;}
    void reload(boolean chosen){loads++;}
    void command(String a,Intent i){if(RUN.equals(a))running.add(1); else if(RELOAD.equals(a)) reload(false); else events++;}
""" + runner[runner.index('    private boolean listening;'):runner.index('    @Override public void onDestroy')].replace('@Override ', '') + """
    public static void main(String[] args){
        Runner r=new Runner();
        assert r.onStartCommand(null,0,1)==2;
        assert r.listenCount==0 && r.h.queued.isEmpty() && r.stopped==1 && r.loads==0;
        r.onStartCommand(new Intent("run"),0,2);
        assert r.stopped==1 && r.running.size()==1 && r.h.queued.isEmpty();
        r.running.clear();r.stopIfIdle();assert r.stopped==2;
        for(int profile=-1;profile<3;profile++){
            Store.enabled=profile;
            assert r.onStartCommand(new Intent("reload"),0,3)==1;
            assert r.listenCount==1 && r.h.queued.size()==1;
        }
        r.onStartCommand(new Intent("event"),0,4);assert r.events==1;
        r.pending.put(1L,()->{});
        Store.enabled=-2;
        r.onStartCommand(new Intent("reload"),0,5);
        assert r.pending.isEmpty() && r.h.queued.isEmpty() && r.stopped==5;
    }
}
"""
with tempfile.TemporaryDirectory() as tmp:
    path = Path(tmp)/'Runner.java'
    path.write_text(fixture)
    subprocess.run(['javac', str(path)], check=True)
    subprocess.run(['java', '-ea', '-cp', tmp, 'Runner'], check=True)
print('PASS idle boot, disabled manual run, shared and per-profile enable, reload, pending cancellation')
