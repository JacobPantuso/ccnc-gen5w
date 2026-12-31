package dev.ccnc.climate;

/** Off-car test of Climate.Hold: a tap stays on screen until the car reports it, or its time is up. */
public class HoldTest {
    static int n;
    static void is(boolean ok, String what) { n++; if (!ok) { System.out.println("FAIL " + what); System.exit(1); } }
    static Climate.State car() { Climate.State s = new Climate.State(); s.celsius = false; s.driverTemp = f(70); return s; }
    static float f(int v) { return (v - 32) * 5f / 9f; }
    static int shown(Climate.State s) { return Math.round(s.driverTemp * 9f / 5f + 32); }
    static void at(long ms) { android.os.SystemClock.now = 100000 + ms; }

    public static void main(String[] a) {
        // the Sonata: five steps up from 70, reported four seconds later
        Climate.Hold h = new Climate.Hold();
        at(0); h.show(car());
        for (int i = 1; i <= 5; i++) { at(i * 150); Climate.State t = h.lastShown(); t.driverTemp = f(70 + i); h.tapped(t); }
        for (int ms = 1000; ms <= 4600; ms += 200) { at(ms); is(shown(h.show(car())) == 75, "75 stays at " + ms + " ms"); }
        Climate.State r = car(); r.driverTemp = f(75);
        at(4700); is(shown(h.show(r)) == 75, "the car's 75");
        r.driverTemp = f(72);
        at(4800); is(shown(h.show(r)) == 72, "then the car's own changes at once");
        // a car that never does it
        h = new Climate.Hold(); at(0); h.show(car());
        Climate.State t = h.lastShown(); t.driverTemp = f(71); t.ccMode = t.mode = 2; t.ac = !t.ac; h.tapped(t);
        boolean was = car().ac;
        at(2600); r = h.show(car());
        is(r.ac == was, "A/C goes back after 2.5 s"); is(shown(r) == 71 && r.mode == 2, "temperature and air flow still wait");
        at(6100); r = h.show(car());
        is(shown(r) == 70 && r.mode == car().mode, "and go back after 6 s");
        System.out.println("PASS " + n + " checks");
    }
}
