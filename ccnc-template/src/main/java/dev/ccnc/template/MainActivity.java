package dev.ccnc.template;

import android.content.Intent;
import android.content.SharedPreferences;

import dev.ccnc.common.Fonts;
import dev.ccnc.common.Popup;
import dev.ccnc.common.menu.Fn;
import dev.ccnc.common.menu.MenuActivity;
import dev.ccnc.common.menu.Page;

/**
 * Starter ccNC app: a Setup-style menu screen built with dev.ccnc.common.menu. Every row type is shown once.
 * Copy the ccnc-template folder to start your own app (see docs/DEVELOPING-APPS.md).
 *
 * Callbacks are anonymous classes: the build compiles against the SDK's android.jar, which has no
 * LambdaMetafactory, so lambdas and method references don't compile.
 */
public final class MainActivity extends MenuActivity {
    private static final String[] UNITS = {"Kilometres", "Miles"};
    private static final String[] SIZES = {"Small", "Medium", "Large"};

    private SharedPreferences prefs() { return getSharedPreferences("settings", MODE_PRIVATE); }

    // Small helpers so each row is one line: a boolean / int preference as a getter and a setter.
    private Fn.Bool bool(final String key, final boolean def) {
        return new Fn.Bool() { @Override public boolean get() { return prefs().getBoolean(key, def); } };
    }
    private Fn.SetBool setBool(final String key) {
        return new Fn.SetBool() { @Override public void set(boolean v) { prefs().edit().putBoolean(key, v).apply(); } };
    }
    private Fn.Int integer(final String key, final int def) {
        return new Fn.Int() { @Override public int get() { return prefs().getInt(key, def); } };
    }
    private Fn.SetInt setInt(final String key) {
        return new Fn.SetInt() { @Override public void set(int v) { prefs().edit().putInt(key, v).apply(); } };
    }

    // Labels (titles, menus, rows, buttons) are Title Case with small words lowercase; notes are sentences.
    @Override protected String title() { return "Template"; }

    @Override protected void menus(Menus m) {
        m.add("General", new Fn.Build() { @Override public void build(Page p) { general(p); } });
        m.add("Display", new Fn.Build() { @Override public void build(Page p) { display(p); } });
        m.add("About", new Fn.Build() { @Override public void build(Page p) { about(p); } });
        m.add("Card Screen", new Intent(this, CardsActivity.class));   // a menu can open another screen
    }

    private void general(Page p) {
        p.heading("Driving");
        p.toggle("Show Speed", "Shows the current speed in the top corner.", bool("speed", true), setBool("speed"));
        p.choice("Distance Unit", UNITS, integer("unit", 0), setInt("unit"));
        p.heading("Sound");
        p.slider("Chime Volume", 0, 10, integer("chime", 5), setInt("chime"));
    }

    private void display(Page p) {
        p.segmented("Text Size", SIZES, integer("size", 1), setInt("size"));
        p.drill("Advanced", new Fn.Str() {
            @Override public String get() { return prefs().getBoolean("debug", false) ? "Debug On" : null; }
        }, new Fn.Build() {
            @Override public void build(Page sub) {
                sub.toggle("Debug Overlay", bool("debug", false), setBool("debug"));
                sub.note("Only for testing. Turn it off before driving.");
            }
        });
        p.button("Reset to Defaults", new Fn.Act() {
            @Override public void run(final MenuActivity menu) {
                // Confirm first: the popup's options, nothing selected (-1); tapping one closes it.
                new Popup(menu, "Reset to Defaults", "All of this app's settings go back to their defaults.")
                        .options(new String[]{"Reset", "Cancel"}, -1, new Popup.Pick() {
                            @Override public void onPick(int i) {
                                if (i == 0) { prefs().edit().clear().apply(); menu.refresh(); }
                            }
                        }).show();
            }
        });
    }

    private void about(Page p) {
        p.info("Version", "1.0");
        p.info("Brand", Fonts.brand(this));
        p.note("This screen follows the theme, accent colour and font chosen in ccNC Setup.");
    }
}
