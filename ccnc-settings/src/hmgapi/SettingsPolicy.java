package dev.ccnc.settings.api;

/** This build uses SCONTROL only for infotainment. Vehicle requests belong to HMG-API. */
final class SettingsPolicy {
    static boolean allowed(String pkg, int type, int key) {
        switch (type) {
            case 2: return "com.android.btsettings".equals(pkg);
            case 7: return "com.daudio.app.phoneprojection".equals(pkg);
            case 14: return "com.hkmc.wifisettings".equals(pkg);
            case 15: // Display theme and screensaver only. Leave instrument cluster settings to the car.
                return "com.android.themesettings".equals(pkg) && (key == 12050 || key == 12052);
            case 10: // Exclude driver assistance, vehicle sounds, cluster and warning levels.
                if (!"com.android.soundsettings".equals(pkg)) return false;
                switch (key) {
                    case 0x27d8: case 0x27e2: case 0x280a: case 0x2814: case 0x281e:
                    case 0x2828: case 0x760c: case 0x7616: case 0x7620: case 0x762f:
                    case 0x7652: case 0x7670: case 0x767a:
                    case 0x2968: case 0x297c: case 0x77d8: case 0x2af8:
                    case 0x4b2: case 0x4b3: case 0x4b4: case 0x4b5: case 0x4b7: case 0x4b9:
                        return true;
                    default: return false;
                }
            default: return false;
        }
    }
}
