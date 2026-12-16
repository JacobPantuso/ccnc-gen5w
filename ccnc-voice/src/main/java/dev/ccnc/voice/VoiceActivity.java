package dev.ccnc.voice;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;

/**
 * Opens ccNC Voice's window (VoiceOverlay) and gets out of the way. Voice itself is a window over the current screen,
 * not this activity, so CarPlay or any app underneath keeps running. Kept for starts by hand and for asking for the
 * microphone on Android 6+ (emulator); the wheel button starts KeepWarm directly.
 *   am start -n dev.ccnc.voice/.VoiceActivity --es text "heat my seat"
 */
public final class VoiceActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] { Manifest.permission.RECORD_AUDIO }, 1);
            return;
        }
        handOff();
    }

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) { handOff(); }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); handOff(); }

    private void handOff() {
        try {
            Intent i = new Intent(getIntent()).setClass(this, KeepWarm.class).setAction(KeepWarm.OPEN);
            // Anyone can start this activity, so a typed or recorded request (which acts without listening: windows,
            // battery conditioning) is only taken in debuggable builds, for testing.
            if ((getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) == 0) {
                i.removeExtra("text");
                i.removeExtra("wav");
            }
            startService(i);
        } catch (Throwable t) { android.util.Log.w(Brain.TAG, "voice", t); }
        finish();
    }
}
