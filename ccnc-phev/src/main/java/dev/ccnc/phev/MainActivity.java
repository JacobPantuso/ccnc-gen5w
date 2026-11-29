package dev.ccnc.phev;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.Toast;

import dev.ccnc.common.Bg;
import dev.ccnc.common.Palette;
import dev.ccnc.common.Popup;

/**
 * ccNC-style Plug-in Hybrid app: the stock PHEV app's Home (widgets + Energy Flow), Energy Information,
 * Charge Management and ECO Driving, read from the unit's HEV service (see PhevData; read-only apart from
 * the stock "Reset" of the fuel economy graph). Changing the schedule or the charging current opens the stock app.
 */
public final class MainActivity extends Activity implements PhevView.Actions {

    /** The stock PHEV app (HKMC_TAppPHEV). */
    private static final String STOCK = "com.hkmc.daudio.app.phev2/.MainActivity";

    private PhevData data;
    private PhevView view;
    private final Handler main = new Handler(Looper.getMainLooper());
    private HandlerThread workerThread;
    private Handler worker;
    private boolean demo, demoCharging, visible;
    private int demoMode;

    /**
     * Reads run on a worker thread (a slow answer from the car must not freeze the screen), every second while
     * the screen is shown (the energy flow and the graph sampler need it), every 5 s in the background so a drive
     * that ends while the app is still running reaches the history.
     */
    private final Runnable poll = new Runnable() {
        @Override public void run() {
            final PhevData.Snapshot snap = demo ? PhevData.demo(demoCharging, demoMode, System.currentTimeMillis()) : data.snapshot();
            main.post(new Runnable() { @Override public void run() { view.setSnapshot(snap); } });
            Handler w = worker;
            if (w != null) w.postDelayed(this, visible ? 1000 : 5000);
        }
    };

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        dev.ccnc.common.Themes.apply(this); // shared ccNC theme
        workerThread = new HandlerThread("ccncPhev");
        workerThread.start();
        worker = new Handler(workerThread.getLooper());
        data = new PhevData(this);
        // Preview without a car (emulator, screenshots): am start ... --ez demo true [--ez charging true] [--ei mode 0..11]
        // [--ei tab 0..3] [--ei page 1]. Never on a car with the HEV service.
        Intent in = getIntent();
        demo = !data.available() && in.getBooleanExtra("demo", false);
        demoCharging = in.getBooleanExtra("charging", false);
        demoMode = in.getIntExtra("mode", -1);

        FrameLayout root = new FrameLayout(this);
        root.addView(new Bg(this), new FrameLayout.LayoutParams(-1, -1));
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        root.addView(content, new FrameLayout.LayoutParams(-1, -1));
        content.addView(topBar());
        view = new PhevView(this, this);
        view.setTab(in.getIntExtra("tab", 0));
        view.setEcoPage(in.getIntExtra("page", 0));
        content.addView(view, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);
        worker.post(poll);
    }

    @Override protected void onNewIntent(Intent in) {
        super.onNewIntent(in);
        if (in.hasExtra("tab")) view.setTab(in.getIntExtra("tab", 0));
        if (in.hasExtra("page")) view.setEcoPage(in.getIntExtra("page", 0));
        if (in.hasExtra("charging")) demoCharging = in.getBooleanExtra("charging", false);
        if (in.hasExtra("mode")) demoMode = in.getIntExtra("mode", -1);
    }

    @Override protected void onResume() {
        super.onResume();
        visible = true;
        worker.removeCallbacks(poll);
        worker.post(poll);
    }

    @Override protected void onPause() { visible = false; super.onPause(); }

    @Override protected void onDestroy() {
        Handler w = worker;
        worker = null;
        if (w != null) w.removeCallbacksAndMessages(null);
        if (workerThread != null) workerThread.quit();
        super.onDestroy();
    }

    @Override public void openStock() {
        try {
            startActivity(new Intent(Intent.ACTION_MAIN).setComponent(ComponentName.unflattenFromString(STOCK))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Throwable t) {
            Toast.makeText(this, "The stock PHEV app isn't available.", Toast.LENGTH_SHORT).show();
        }
    }

    @Override public void askReset() {
        new Popup(this, "Reset the Fuel Economy Graph?", null).options(new String[]{"Yes", "No"}, -1, new Popup.Pick() {
            @Override public void onPick(int i) {
                if (i != 0) return;
                if (demo) { Toast.makeText(MainActivity.this, "Preview: nothing was reset.", Toast.LENGTH_SHORT).show(); return; }
                worker.post(new Runnable() { @Override public void run() {
                    data.resetFuelEconomyGraph();
                    Handler w = worker; // refresh now, keeping a single poll loop
                    if (w != null) { w.removeCallbacks(poll); w.post(poll); }
                } });
            }
        }).show();
    }

    @Override public void askDeleteHistory() {
        new Popup(this, "Delete History?", "Deletes the drives ccNC recorded. The stock app's history is not changed.")
                .options(new String[]{"Delete", "Cancel"}, -1, new Popup.Pick() {
                    @Override public void onPick(int i) {
                        if (i != 0) return;
                        if (demo) { Toast.makeText(MainActivity.this, "Preview: nothing was deleted.", Toast.LENGTH_SHORT).show(); return; }
                        worker.post(new Runnable() { @Override public void run() { data.deleteTrips(); } });
                        Toast.makeText(MainActivity.this, "Deleted.", Toast.LENGTH_SHORT).show();
                    }
                }).show();
    }

    private View topBar() {
        LinearLayout bar = dev.ccnc.common.Chrome.topBar(this, "Plug-in Hybrid");
        bar.setLayoutParams(new LinearLayout.LayoutParams(-1, Palette.px(this, 56)));
        return bar;
    }
}
