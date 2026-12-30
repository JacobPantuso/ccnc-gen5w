package dev.ccnc.settings.sections;

import java.io.File;
import java.net.URL;
import java.net.URLClassLoader;

/**
 * Off-car: the stock General settings names that move from build to build are found on each build read (US V011, US and
 * Kia V016, Korea V039), and not guessed on one with another shape. Arguments: a folder of stand-in stock classes per build.
 */
public class ClockNamesTest {
    static int bad;
    public static void main(String[] a) throws Exception {
        String[] want = {
                "gps=yd dst=ye lang=wA sysInfo=wC media=com.android.generalsettings.dv/i",
                "gps=yf dst=yg lang=wC sysInfo=wE media=com.android.generalsettings.dx/j",
                "gps=ye dst=yf lang=wB sysInfo=wD media=com.android.generalsettings.dx/j",
                "gps=null dst=null lang=null sysInfo=null media=null/null",   // moved on further
                "gps=null dst=null lang=null sysInfo=null media=null/null" };   // another shape
        for (int i = 0; i < want.length; i++) {
            URLClassLoader l = new URLClassLoader(new URL[] { new File(a[i]).toURI().toURL() }, ClockNamesTest.class.getClassLoader());
            GeneralStock.Names n = GeneralStock.Names.of(l);
            String got = n + "/" + n.mediaSet;
            if (!got.equals(want[i])) { bad++; System.out.println("FAIL " + a[i] + ": " + got + ", want " + want[i]); }
        }
        System.out.println(bad == 0 ? "PASS clock names (" + want.length + " builds)" : bad + " failed");
        System.exit(bad == 0 ? 0 : 1);
    }
}
