package dev.ccnc.camera;

import android.app.Activity;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;

/**
 * ccNC Camera's screen ({@link CamScreen}) as an activity: opened from the camview LivePatch step's chain
 * (CAMERA_APP_START: {@link CamView}, ccNC Home's CamLaunch, {@link Warm}) and in P from the camera button. Where
 * the camview step isn't applied, the screen is a window over stock's instead ({@link CamWindow}) and this activity
 * isn't opened for the camera.
 */
public class CameraActivity extends Activity implements CamScreen.Host {
    private CamScreen screen;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        // As the stock camera windows (AvmMode / RearMode: PixelFormat.TRANSLUCENT): the picture is a video layer
        // under the windows and shows only where every window above it is see-through.
        getWindow().setFormat(PixelFormat.TRANSLUCENT);
        screen = new CamScreen(this, this);
        screen.create();
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        screen.newIntent(i);
    }

    @Override protected void onResume() { super.onResume(); screen.resume(); }

    @Override protected void onPause() {
        // the screen's pause runs first: it reads isFinishing and the task state before the activity pauses
        screen.pause();
        super.onPause();
    }

    @Override protected void onStop() { super.onStop(); screen.onStopped(); }

    @Override public void onBackPressed() { screen.back(); }

    @Override protected void onUserLeaveHint() { super.onUserLeaveHint(); screen.userLeaving(); }

    // ------------------------------------------------------------------ CamScreen.Host

    @Override public boolean activity() { return true; }
    @Override public Intent intent() { return getIntent(); }
    @Override public void setContent(View root) { setContentView(root); }

    @Override public void seeThrough(boolean on) {
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.alpha = on ? 0f : 1f;
        if (on) lp.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        else lp.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        getWindow().setAttributes(lp);
    }

    @Override public int format() { return getWindow().getAttributes().format; }
    @Override public boolean finishing() { return isFinishing(); }
    @Override public int taskId() { return getTaskId(); }
    @Override public boolean toBack() { return moveTaskToBack(true); }
    @Override public void dismissed() { }
}
