import android.os.IBinder;
import android.os.IInterface;
import android.os.SystemClock;
import com.hkmc.pgs.PgsManager;
import java.lang.reflect.*;

/** Off-car: the start-up profile screen sees reverse also when it opens before the car's parking service is up. */
public class RearViewTest {
    static int bad;
    static Object chooser; static Method read;
    static void is(String what, boolean want) throws Exception {
        boolean got = (Boolean) read.invoke(chooser);
        if (got != want) { bad++; System.out.println("FAIL " + what + ": " + got); }
    }
    public static void main(String[] a) throws Exception {
        Class<?> k = Class.forName("dev.ccnc.common.StartupChooser");
        Field f = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe"); f.setAccessible(true);
        chooser = f.getType().getMethod("allocateInstance", Class.class).invoke(f.get(null), k);
        Field t = k.getDeclaredField("rearTriedAt"); t.setAccessible(true); t.setLong(chooser, -1);
        Field c = k.getDeclaredField("ctx"); c.setAccessible(true); c.set(chooser, new android.content.ContextWrapper(null));
        read = k.getDeclaredMethod("rearViewOn"); read.setAccessible(true);
        PgsManager.reverse = true;
        SystemClock.now = 5000; is("service not up", false);
        PgsManager.up = true;
        SystemClock.now += 100; is("up, before the next try", false);
        SystemClock.now += 1000; is("up, in reverse", true);
        PgsManager.reverse = false; SystemClock.now += 100; is("out of reverse", false);
        PgsManager.reverse = true; SystemClock.now += 100; is("reverse again", true);
        PgsManager.up = false; SystemClock.now += 100; is("service gone", false);
        PgsManager.up = true; SystemClock.now += 1100; is("service back", true);
        System.out.println(bad == 0 ? "PASS rear view at start-up" : bad + " failed");
        System.exit(bad == 0 ? 0 : 1);
    }
}
