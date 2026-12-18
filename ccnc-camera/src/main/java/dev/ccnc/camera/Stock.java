package dev.ccnc.camera;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.res.Resources;
import android.util.Log;

import java.io.File;

/**
 * The stock camera app's resources (pictures, text), loaded from its package at run time so they match the car.
 * Emulator test only (a debuggable build, the stock app not installed): from a copy of its APK pushed to
 * /data/local/tmp/HKMC_RearCamera.apk, never shipped.
 */
final class Stock {
    static final String PKG = "com.hkmc.system.app.rearcamera";
    private static final String TEST_APK = "/data/local/tmp/HKMC_RearCamera.apk";

    private Stock() { }

    /** Stock's resources, or null. */
    static Resources resources(Context c) {
        try {
            return c.createPackageContext(PKG, 0).getResources();
        } catch (Throwable t) {
            if ((c.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0 && new File(TEST_APK).canRead()) {
                try {
                    PackageInfo p = c.getPackageManager().getPackageArchiveInfo(TEST_APK, 0);
                    p.applicationInfo.sourceDir = p.applicationInfo.publicSourceDir = TEST_APK;
                    Log.i(Svm.TAG, "stock resources from " + TEST_APK + " (test)");
                    return c.getPackageManager().getResourcesForApplication(p.applicationInfo);
                } catch (Throwable u) {
                    Log.w(Svm.TAG, "test resources: " + u);
                }
            }
            Log.w(Svm.TAG, "no stock camera resources: " + t);
            return null;
        }
    }
}
