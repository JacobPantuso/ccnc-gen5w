package dev.ccnc.camera;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.opengl.GLSurfaceView;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.FileReader;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

import dev.ccnc.common.Chrome;
import dev.ccnc.common.DayNight;
import dev.ccnc.common.Fonts;
import dev.ccnc.common.NinePatchArt;
import dev.ccnc.common.Notice;
import dev.ccnc.common.Palette;

/**
 * ccNC Camera: the surround-view picture in ccNC's own camera layout, while parked. Laid out like ccNC's camera
 * screen (its extcamera QML) with ccNC's own camera art: a black 140 px column of 128 px button cells at the left
 * (the rear and front views, each with an arrow that opens the other views beside it, then Settings, and Back at the
 * bottom), the picture beside it, and a 640 px settings panel at the right. The picture itself (its car, its guide
 * lines) comes from the camera module; ccNC only adds layers over it.
 *
 * Reverse is never ours: the stock camera app keeps reverse, its warnings and its timing. So this screen:
 * - opens the camera only when the car says P and not reversing, and checks again right before the picture starts;
 * - checks every 50 ms while open, and on any other gear (or a gear it can't read) lets the camera go and closes,
 *   within 50 ms plus however long a camera call already running takes;
 * - lets the camera go and closes when a stock camera screen shows (com.hkmc.intent.action.CAMERA_APP_START, which
 *   the stock AvmMode and RearMode send each time their screen comes up) or the stock surround view turns on
 *   (com.hkmc.intent.action.AVM_ON), on a camera error, and whenever it leaves the screen; pauses the picture after
 *   3 minutes; never runs in the background.
 * The view picked last time is shown on the buttons but not re-sent on opening: from here that command may wake the
 * stock surround view (car test pending), so it is sent only when a view is tapped.
 * Known gap: for reverse the stock app retries a busy camera every 500 ms, so shifting to R at the very moment this
 * screen holds the camera can bring the stock picture up to about half a second late; the stock surround view
 * started in P (its button, parking assist) retries only in reverse, so if it starts before this screen notices, it
 * can stay blank until the button is pressed again.
 *
 * Off the car (no camera service) it shows {@link DemoFeed} in place of the picture, so it can be judged on the
 * emulator. Art: ./build-assets.sh copies it from a ccNC firmware dump.
 */
public final class CameraActivity extends Activity {
    private static final String TAG = Svm.TAG;
    private static final long WATCH_MS = 50, MAX_ON_MS = 3 * 60 * 1000, SURFACE_WAIT_MS = 3000,
            MENU_MS = 8000;
    // ccNC's camera layout (px; ccNC draws 1:1 on its 1920 x 720 screen, as this one is)
    private static final int RAIL = 140, CELL = 128, GAP = 12, TOP = 12, PANEL = 640;
    private static final int TEXT = 0xFFFFFFFF, LABEL = 0xFFD1D1D1;

    private static final String[] PAINT_LABELS = {"Off", "Black", "Grey", "Silver", "Red", "Blue", "Teal", "Green", "Gold"};
    /** Body colours, the same as the restyled stock car pictures (ccnc-rearcam Skin.PAINTS); index 0 = off. */
    private static final int[] PAINTS = {0, 0xFF15181E, 0xFF4A4F56, 0xFF9DA2A8, 0xFF8E1418, 0xFF1D3866, 0xFF1F6468,
            0xFF2E4A3A, 0xFF8A7650};
    private static final String[] PAINT_IDS = {"stock", "black", "grey", "silver", "red", "blue", "teal", "green", "gold"};
    /** The views, in the stock buttons' order: wide, top view with the camera, corners (Svm.FRONT / Svm.REAR). */
    private static final String[] REAR_ICONS = {"cam_ic_rear_01", "cam_ic_rear_02", "cam_ic_rear_03"},
            FRONT_ICONS = {"cam_ic_front_01", "cam_ic_front_02", "cam_ic_front_03"};

    private final Handler main = new Handler(Looper.getMainLooper());
    private Svm svm;
    private boolean car, resumed, paused, failed;
    private volatile boolean alphaReady;
    private long resumedAt;
    private SharedPreferences prefs;

    private GLSurfaceView clear;
    private DemoFeed demo;
    private CarTint tint;
    private CamButton rearBtn, frontBtn, setBtn;
    private ImageView rearArrow, frontArrow;
    private FrameLayout menu;              // the other views, beside the cell
    private CamButton[] menuItems;
    private boolean menuFront;
    private View panel, adjustBar;
    private CamSlider slider;
    private TextView sliderValue, brightTitle;
    private LinearLayout status;
    private ImageView statusIcon;
    private TextView statusText, statusButton;
    private String shown = "";             // the status now on screen ("" = none)

    private boolean front;
    private int layout;                     // 0 wide, 1 top view, 2 corners

    // ------------------------------------------------------------------ lifecycle

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        dev.ccnc.common.Themes.apply(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        prefs = getSharedPreferences("camera", MODE_PRIVATE);
        svm = new Svm(this);
        car = svm.onCar();
        front = prefs.getBoolean("front", false);
        layout = Math.max(0, Math.min(2, prefs.getInt("layout", 1)));
        if (CamButton.art(this, "cam_btn_close_bg_n") == null) Log.w(TAG, "no ccNC camera art: run ./build-assets.sh");
        setContentView(build());
        refresh();
        if (!car && (getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            // emulator check of the status screens (debuggable demo builds only): --es status parked|failed|paused
            String k = getIntent().getStringExtra("status");
            if ("parked".equals(k) || "failed".equals(k) || "paused".equals(k)) show(k);
            if (getIntent().getBooleanExtra("panel", false)) togglePanel();
            if (getIntent().getBooleanExtra("menu", false)) toggleMenu(false);
        }
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        paused = failed = false;
        resumedAt = SystemClock.uptimeMillis();
        if (clear != null) clear.onResume();
        brightTitle.setText(DayNight.night() ? "Brightness: Night" : "Brightness: Daylight");
        IntentFilter f = new IntentFilter("com.hkmc.intent.action.AVM_ON");
        f.addAction("com.hkmc.intent.action.CAMERA_APP_START");
        registerReceiver(avmOn, f);
        main.post(watch);
    }

    @Override protected void onPause() {
        resumed = false;
        main.removeCallbacks(watch);
        main.removeCallbacks(closeMenu);
        stop("left the screen");
        try { unregisterReceiver(avmOn); } catch (IllegalArgumentException ignored) { }
        alphaReady = false;
        if (clear != null) clear.onPause();
        if (tint.adjusting()) adjust(false);
        super.onPause();
    }

    @Override protected void onStop() {
        super.onStop();
        finish();   // never kept in the background
    }

    // ------------------------------------------------------------------ camera

    /** A stock camera screen is coming up: hand the camera over at once. */
    private final BroadcastReceiver avmOn = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { stop("stock screen: " + i.getAction()); finish(); }
    };

    private final Runnable timeout = new Runnable() {
        @Override public void run() { stop("3 min"); paused = true; show("paused"); }
    };

    private final Runnable watch = new Runnable() {
        @Override public void run() {
            if (!resumed || !car) return;   // demo: nothing to watch
            int g = svm.gear();
            if (svm.isOpen()) {
                if (g != Svm.PARKED) { stop(g == Svm.NOT_PARKED ? "gear" : "gear unknown"); finish(); return; }
            } else if (g == Svm.UNKNOWN) {
                show("nogear");
            } else if (g != Svm.PARKED) {
                // out of P: a paused or failed picture starts afresh on the way back
                paused = failed = false;
                resumedAt = SystemClock.uptimeMillis();
                show("parked");
            } else if (paused) {
                show("paused");
            } else if (failed) {
                show("failed");
            } else if (alphaReady) {
                start();
            } else if (SystemClock.uptimeMillis() - resumedAt > SURFACE_WAIT_MS) {
                Log.w(TAG, "picture area never drew");
                failed = true;
                show("failed");
            }
            main.postDelayed(this, WATCH_MS);
        }
    };

    private void start() {
        long t0 = SystemClock.uptimeMillis();
        String err = svm.open(new Svm.Check() {
            @Override public boolean stillOk() { return resumed && svm.gear() == Svm.PARKED; }
        }, new Runnable() {
            @Override public void run() {
                main.post(new Runnable() { @Override public void run() {
                    stop("camera error");
                    failed = true;
                    show("failed");
                } });
            }
        });
        if (err != null) {
            if (!Svm.GEAR.equals(err)) { failed = true; show("failed"); Log.w(TAG, "open failed: " + err); }
            return;
        }
        show("");
        main.removeCallbacks(timeout);
        main.postDelayed(timeout, MAX_ON_MS);
        refresh();
        int[] at = new int[2];
        clear.getLocationOnScreen(at);
        Log.i(TAG, "camera on in " + (SystemClock.uptimeMillis() - t0) + " ms, video signal " + svm.videoSignal()
                + ", picture area at " + at[0] + "," + at[1] + " (overlay " + Svm.X + "," + Svm.Y + ")");
    }

    private void stop(String why) {
        main.removeCallbacks(timeout);
        if (tint.adjusting()) adjust(false);
        if (svm.isOpen()) {
            svm.close();
            Log.i(TAG, "camera off: " + why);
            refresh();
        }
    }

    // ------------------------------------------------------------------ status

    /** "" none, "parked" (not in P), "nogear" (gear unreadable), "failed", "paused". Only redrawn when it changes. */
    private void show(String what) {
        if (what.equals(shown)) return;
        shown = what;
        if (what.length() == 0) { status.setVisibility(View.GONE); refresh(); return; }
        boolean error = what.equals("failed") || what.equals("nogear");
        String text, button = null;
        if (what.equals("parked")) {
            text = "Shift to P to see the camera here. Reverse always uses the car's camera screen.";
        } else if (what.equals("nogear")) {
            text = "The camera can't open: the gear can't be read.";
        } else if (what.equals("paused")) {
            text = "Camera paused.";
            button = "Show Camera";
        } else {
            text = "The camera didn't open.";
            button = "Try Again";
        }
        statusIcon.setImageBitmap(CamButton.art(this, error ? "cam_ic_error" : "cam_bg_img_setting"));
        statusIcon.setLayoutParams(new LinearLayout.LayoutParams(error ? 105 : 226, error ? 105 : 254));
        statusText.setText(text);
        statusButton.setText(button == null ? "" : button);
        statusButton.setVisibility(button == null ? View.GONE : View.VISIBLE);
        status.setVisibility(View.VISIBLE);
        refresh();
    }

    // ------------------------------------------------------------------ controls

    /** Puts the cells, the open menu, the panel and the colour layer in step with the state. */
    private void refresh() {
        rearBtn.setIcon(REAR_ICONS[front ? 1 : layout]);
        frontBtn.setIcon(FRONT_ICONS[front ? layout : 1]);
        rearBtn.setOn(!front);
        frontBtn.setOn(front);
        setBtn.setOn(panel.getVisibility() == View.VISIBLE);
        boolean open = menu.getVisibility() == View.VISIBLE;
        rearArrow.setImageBitmap(CamButton.art(this, open && !menuFront ? "cam_ic_arrow_02_n" : "cam_ic_arrow_01_n"));
        frontArrow.setImageBitmap(CamButton.art(this, open && menuFront ? "cam_ic_arrow_02_n" : "cam_ic_arrow_01_n"));
        for (int i = 0; i < 3; i++) {
            menuItems[i].setIcon((menuFront ? FRONT_ICONS : REAR_ICONS)[i]);
            menuItems[i].setOn(menuFront == front && i == layout);
        }
        // the colour sits on the top view's car: not in the wide view (no car there), only over a live picture
        boolean picture = car ? svm.isOpen() : shown.length() == 0;
        tint.setVisibility(picture && (layout != 0 || tint.adjusting()) ? View.VISIBLE : View.GONE);
        tint.setLayout((front ? Svm.FRONT : Svm.REAR)[layout]);
        if (demo != null) demo.show(layout);
    }

    private void toggleMenu(boolean forFront) {
        boolean close = menu.getVisibility() == View.VISIBLE && menuFront == forFront;
        menuFront = forFront;
        FrameLayout.LayoutParams l = (FrameLayout.LayoutParams) menu.getLayoutParams();
        l.topMargin = forFront ? TOP + CELL + GAP : TOP;
        menu.setLayoutParams(l);
        menu.setVisibility(close ? View.GONE : View.VISIBLE);
        main.removeCallbacks(closeMenu);
        if (!close) main.postDelayed(closeMenu, MENU_MS);
        refresh();
    }

    private final Runnable closeMenu = new Runnable() {
        @Override public void run() { menu.setVisibility(View.GONE); refresh(); }
    };

    private void chooseView(boolean f, int i) {
        front = f;
        layout = i;
        prefs.edit().putInt("layout", i).putBoolean("front", f).apply();
        menu.setVisibility(View.GONE);
        main.removeCallbacks(closeMenu);
        refresh();
        if (car && svm.isOpen() && svm.gear() == Svm.PARKED) svm.selectView((f ? Svm.FRONT : Svm.REAR)[i]);
    }

    private void togglePanel() {
        boolean open = panel.getVisibility() == View.VISIBLE;
        panel.setVisibility(open ? View.GONE : View.VISIBLE);
        if (!open) { int v = brightness(); slider.set(v); sliderValue.setText(signed(v)); }
        menu.setVisibility(View.GONE);
        refresh();
    }

    private String brightKey() { return DayNight.night() ? Svm.NIGHT : Svm.DAY; }
    private int brightness() { return svm.brightness(brightKey()) - Svm.BRIGHT_MID; }
    private static String signed(int v) { return v > 0 ? "+" + v : String.valueOf(v); }

    private void setBrightness(int v) {
        int want = Math.max(-Svm.BRIGHT_MID, Math.min(Svm.BRIGHT_MAX - Svm.BRIGHT_MID, v));
        svm.setBrightness(brightKey(), want + Svm.BRIGHT_MID);
        int now = brightness();
        slider.set(now);
        sliderValue.setText(signed(now));
        if (now != want) Notice.warn(this, "Brightness didn't change.");
    }

    private void adjust(boolean on) {
        tint.setAdjust(on);
        adjustBar.setVisibility(on ? View.VISIBLE : View.GONE);
        if (on) { panel.setVisibility(View.GONE); if (layout == 0) chooseView(front, 1); }
        refresh();
    }

    /** The chosen colour: this screen's own choice, else the one picked for the stock car pictures. */
    private int paint() {
        if (prefs.contains("paint")) return Math.max(0, Math.min(PAINTS.length - 1, prefs.getInt("paint", 0)));
        String id = readLine("/data/ccnc/rearcam/paint");
        for (int i = 1; i < PAINT_IDS.length; i++) if (PAINT_IDS[i].equals(id)) return i;
        return 0;
    }

    private void openSettings() {
        try {
            startActivity(new Intent().setClassName("dev.ccnc.settings", "dev.ccnc.settings.MainActivity")
                    .putExtra("open", "Display").putExtra("tab_title", "Camera Settings")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Throwable t) {
            Notice.warn(this, "ccNC Settings isn't installed.");
        }
    }

    // ------------------------------------------------------------------ layout

    private View build() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);

        // the picture
        FrameLayout pic = new FrameLayout(this);
        root.addView(pic, at(Svm.X, Svm.Y, Svm.W, Svm.H));
        if (car) {
            clear = clearSurface();
            pic.addView(clear, new FrameLayout.LayoutParams(-1, -1));
        } else {
            demo = new DemoFeed(this);
            pic.addView(demo, new FrameLayout.LayoutParams(-1, -1));
            TextView chip = text("Demo", 22, TEXT);
            chip.setPadding(18, 6, 18, 6);
            chip.setBackgroundDrawable(round(0x99000000, 18, 0));
            FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.RIGHT);
            cl.topMargin = 20; cl.rightMargin = 24;
            pic.addView(chip, cl);
        }
        tint = new CarTint(this);
        tint.setColour(PAINTS[paint()]);
        if (car) tint.fallback(new RectF(Svm.W * 0.13f, Svm.H * 0.30f, Svm.W * 0.21f, Svm.H * 0.70f));
        pic.addView(tint, new FrameLayout.LayoutParams(-1, -1));
        pic.addView(buildStatus(), new FrameLayout.LayoutParams(-1, -1));
        FrameLayout.LayoutParams al = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        al.bottomMargin = 40;
        pic.addView(buildAdjustBar(), al);

        root.addView(buildRail(), at(0, 0, RAIL, 720));
        root.addView(buildMenu(), at(RAIL, TOP, 25 + 3 * 100 + 2 * 28 + 25, CELL));
        root.addView(buildPanel(), at(1920 - PANEL, 0, PANEL, 720));
        return root;
    }

    private static FrameLayout.LayoutParams at(int x, int y, int w, int h) {
        FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(w, h);
        l.leftMargin = x; l.topMargin = y;
        return l;
    }

    private GLSurfaceView clearSurface() {
        // As the stock camera screens: a GL surface cleared to transparent black; the picture shows through it.
        GLSurfaceView v = new GLSurfaceView(this);
        v.setEGLConfigChooser(8, 8, 8, 8, 0, 0);
        v.setRenderer(new GLSurfaceView.Renderer() {
            @Override public void onSurfaceCreated(GL10 gl, EGLConfig cfg) { alphaReady = false; }
            @Override public void onSurfaceChanged(GL10 gl, int w, int h) {
                gl.glViewport(0, 0, w, h);
                gl.glClearColor(0f, 0f, 0f, 0f);
                gl.glClear(GL10.GL_COLOR_BUFFER_BIT);
            }
            @Override public void onDrawFrame(GL10 gl) {
                gl.glClearColor(0f, 0f, 0f, 0f);
                gl.glClear(GL10.GL_COLOR_BUFFER_BIT);
                alphaReady = true;
            }
        });
        v.setRenderMode(GLSurfaceView.RENDERMODE_WHEN_DIRTY);
        v.getHolder().setFixedSize(1280, 720);
        v.getHolder().setFormat(2);   // PixelFormat.RGBX_8888, as stock
        v.getHolder().setType(3);     // SURFACE_TYPE_PUSH_BUFFERS, as stock
        return v;
    }

    /** ccNC's camera column: black, 128 px cells from y 12 with 12 px between, Back at the bottom. */
    private View buildRail() {
        FrameLayout rail = new FrameLayout(this);
        rail.setBackgroundColor(0xFF000000);
        rearBtn = cell(rail, 0, REAR_ICONS[1], new View.OnClickListener() {
            @Override public void onClick(View v) { beep(); toggleMenu(false); }
        });
        rearArrow = arrow(rail, 0);
        frontBtn = cell(rail, 1, FRONT_ICONS[1], new View.OnClickListener() {
            @Override public void onClick(View v) { beep(); toggleMenu(true); }
        });
        frontArrow = arrow(rail, 1);
        setBtn = cell(rail, 2, "cam_ic_setting", new View.OnClickListener() {
            @Override public void onClick(View v) { beep(); togglePanel(); }
        });
        CamButton back = new CamButton(this, null, "cam_ic_back", true, 40);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { beep(); stop("back"); finish(); }
        });
        rail.addView(back, at(0, 720 - 20 - 68, RAIL, 68));
        return rail;
    }

    private CamButton cell(FrameLayout rail, int row, String icon, View.OnClickListener click) {
        CamButton b = new CamButton(this, "cam_btn_close_bg", icon, true, 100);
        b.setOnClickListener(click);
        rail.addView(b, at(0, TOP + row * (CELL + GAP), RAIL, CELL));
        return b;
    }

    /** ccNC's side arrow (CamSideIcon): at x 124, beside the button. */
    private ImageView arrow(FrameLayout rail, int row) {
        ImageView a = new ImageView(this);
        a.setScaleType(ImageView.ScaleType.CENTER);
        rail.addView(a, at(124, TOP + row * (CELL + GAP) + 14, 15, 100));
        return a;
    }

    /** The other views: ccNC's open-menu pill beside the cell, 100 px buttons 28 px apart. */
    private View buildMenu() {
        menu = new FrameLayout(this);
        Drawable pill = NinePatchArt.patch(this, "cam/cam_bg_open_btn.9");
        menu.setBackgroundDrawable(pill != null ? pill : round(0xFF000000, 24, 0));
        menu.setClickable(true);
        menuItems = new CamButton[3];
        for (int i = 0; i < 3; i++) {
            final int k = i;
            menuItems[i] = new CamButton(this, "cam_btn_open_bg", REAR_ICONS[i], true, 100);
            menuItems[i].setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { beep(); chooseView(menuFront, k); }
            });
            menu.addView(menuItems[i], at(25 + i * 128, 0, 100, CELL));
        }
        menu.setVisibility(View.GONE);
        return menu;
    }

    /** The settings panel at the right, where ccNC puts its camera settings. */
    private View buildPanel() {
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setPadding(44, 40, 44, 40);
        p.setBackgroundColor(0xFF000000);
        p.setClickable(true);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        brightTitle = text("Brightness", 32, LABEL);
        head.addView(brightTitle, new LinearLayout.LayoutParams(0, -2, 1f));
        sliderValue = text("0", 32, TEXT);
        head.addView(sliderValue);
        p.addView(head);

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(step("cam_btn_minus", -1), new LinearLayout.LayoutParams(60, 60));
        slider = new CamSlider(this, -Svm.BRIGHT_MID, Svm.BRIGHT_MAX - Svm.BRIGHT_MID, 0, new CamSlider.Change() {
            @Override public void onChange(int v) { setBrightness(v); }
        });
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(0, 60, 1f);
        sl.leftMargin = 10; sl.rightMargin = 10;
        row.addView(slider, sl);
        row.addView(step("cam_btn_plus", 1), new LinearLayout.LayoutParams(60, 60));
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2);
        rl.topMargin = 16;
        p.addView(row, rl);

        p.addView(divider(), divLp());

        p.addView(text("Car Colour", 32, LABEL));
        Swatches sw = new Swatches(this, PAINTS, PAINT_LABELS, paint(), new Swatches.Pick() {
            @Override public void onPick(int i) {
                prefs.edit().putInt("paint", i).apply();
                tint.setColour(PAINTS[i]);
            }
        });
        LinearLayout.LayoutParams swl = new LinearLayout.LayoutParams(-1, -2);
        swl.topMargin = 14;
        p.addView(sw, swl);
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(-1, 76);
        al.topMargin = 10;
        p.addView(textButton("Adjust Position", new View.OnClickListener() {
            @Override public void onClick(View v) { adjust(true); }
        }), al);

        p.addView(divider(), divLp());

        p.addView(textButton("Camera Settings", new View.OnClickListener() {
            @Override public void onClick(View v) { openSettings(); }
        }), new LinearLayout.LayoutParams(-1, 76));

        p.setVisibility(View.GONE);
        panel = p;
        return p;
    }

    /** ccNC's round -/+ buttons (60 px, _n / _p art). */
    private View step(final String art, final int delta) {
        View b = new View(this) {
            @Override protected void onDraw(Canvas c) {
                Bitmap i = CamButton.art(getContext(), art + (isPressed() ? "_p" : "_n"));
                if (i != null) c.drawBitmap(i, (getWidth() - i.getWidth()) / 2f, (getHeight() - i.getHeight()) / 2f, null);
            }
            @Override public void setPressed(boolean p) { super.setPressed(p); invalidate(); }
        };
        b.setSoundEffectsEnabled(false);
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { beep(); setBrightness(brightness() + delta); }
        });
        return b;
    }

    private View divider() {
        View d = new View(this);
        d.setBackgroundColor(0x33FFFFFF);
        return d;
    }

    private LinearLayout.LayoutParams divLp() {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-1, 1);
        l.topMargin = 30; l.bottomMargin = 26;
        return l;
    }

    /** ccNC's camera notice area: an icon over a line of text, centred in the picture. */
    private View buildStatus() {
        status = new LinearLayout(this);
        status.setOrientation(LinearLayout.VERTICAL);
        status.setGravity(Gravity.CENTER);
        status.setBackgroundColor(0xFF000000);
        status.setClickable(true);
        statusIcon = new ImageView(this);
        statusIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        status.addView(statusIcon);
        statusText = text("", 32, TEXT);
        statusText.setGravity(Gravity.CENTER);
        statusText.setMaxWidth(900);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-2, -2);
        tl.topMargin = 20;
        status.addView(statusText, tl);
        statusButton = textButton("", new View.OnClickListener() {
            @Override public void onClick(View v) {
                paused = failed = false;
                resumedAt = SystemClock.uptimeMillis();
                show("");
            }
        });
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(320, 76);
        bl.topMargin = 36;
        status.addView(statusButton, bl);
        status.setVisibility(View.GONE);
        return status;
    }

    private View buildAdjustBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(36, 14, 14, 14);
        bar.setBackgroundDrawable(round(0xE6000000, 46, 0x40FFFFFF));
        bar.addView(text("Drag the colour over the car. Drag the dot to resize.", 26, TEXT));
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(180, 64);
        dl.leftMargin = 28;
        bar.addView(textButton("Done", new View.OnClickListener() {
            @Override public void onClick(View v) { adjust(false); }
        }), dl);
        bar.setVisibility(View.GONE);
        adjustBar = bar;
        return bar;
    }

    // ------------------------------------------------------------------ helpers

    private void beep() { Chrome.beep(this); }

    private TextView text(String s, int px, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, px);
        t.setTextColor(color);
        t.setTypeface(Fonts.get(this, Fonts.REGULAR));
        t.setIncludeFontPadding(false);
        return t;
    }

    /** A text button in the camera buttons' look: a dark outlined box, ccNC's accent while pressed. */
    private TextView textButton(String s, final View.OnClickListener click) {
        final TextView b = text(s, 28, TEXT);
        b.setGravity(Gravity.CENTER);
        final GradientDrawable n = round(0x14FFFFFF, 16, 0x4DFFFFFF), p = round(Palette.ACCENT, 16, 0);
        b.setBackgroundDrawable(n);
        b.setSoundEffectsEnabled(false);
        b.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent e) {
                int a = e.getActionMasked();
                if (a == MotionEvent.ACTION_DOWN) b.setBackgroundDrawable(p);
                else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) b.setBackgroundDrawable(n);
                return false;
            }
        });
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { beep(); click.onClick(v); }
        });
        return b;
    }

    private static GradientDrawable round(int fill, int radius, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(radius);
        if (stroke != 0) g.setStroke(2, stroke);
        return g;
    }

    private static String readLine(String path) {
        BufferedReader r = null;
        try {
            r = new BufferedReader(new FileReader(path));
            String s = r.readLine();
            return s == null ? "" : s.trim();
        } catch (Throwable t) {
            return "";
        } finally {
            if (r != null) try { r.close(); } catch (Throwable ignored) { }
        }
    }
}
