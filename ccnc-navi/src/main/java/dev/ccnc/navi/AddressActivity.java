package dev.ccnc.navi;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Bundle;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import java.util.Locale;

import dev.ccnc.common.Bg;
import dev.ccnc.common.Chrome;
import dev.ccnc.common.Drive;
import dev.ccnc.common.Fonts;
import dev.ccnc.common.Palette;

/** Address search: four fields and ccNC's keyboard. The results show in {@link SearchActivity}. */
public final class AddressActivity extends Activity {
    private static final String[] LABELS = {"House Number", "Street", "City", "State or Province"};
    private final String[] v = {"", "", "", ""};
    private int at;
    private Fields fields;

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        dev.ccnc.common.Themes.apply(this);
        if (b != null && b.getStringArray("v") != null) System.arraycopy(b.getStringArray("v"), 0, v, 0, 4);
        FrameLayout root = new FrameLayout(this);
        root.addView(new Bg(this), new FrameLayout.LayoutParams(-1, -1));
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        root.addView(content, new FrameLayout.LayoutParams(-1, -1));
        content.addView(Chrome.topBar(this, "Address"));
        LinearLayout body = new LinearLayout(this);
        int m = Board.px(this, 30), gap = Board.px(this, 30);
        body.setPadding(m, Board.px(this, 12), m, 90 + Board.px(this, 12));
        content.addView(body, new LinearLayout.LayoutParams(-1, 0, 1f));
        fields = new Fields(this);
        Keyboard kb = new Keyboard(this, new Keyboard.Listener() {
            @Override public void onText(String s) {
                if (v[at].length() >= 60 || s.equals(" ") && (v[at].isEmpty() || v[at].endsWith(" "))) return;
                v[at] += v[at].isEmpty() || v[at].endsWith(" ") ? s : s.toLowerCase(Locale.getDefault());
                fields.invalidate();
            }
            @Override public void onDelete(boolean all) {
                if (!v[at].isEmpty()) v[at] = all ? "" : v[at].substring(0, v[at].length() - 1);
                fields.invalidate();
            }
            @Override public void onSearch() { search(); }
        });
        LinearLayout.LayoutParams kp = new LinearLayout.LayoutParams(Board.px(this, 900), -1), fp = new LinearLayout.LayoutParams(0, -1, 1f);
        if (Drive.rhd(this)) { fp.rightMargin = gap; body.addView(fields, fp); body.addView(kb, kp); }
        else { fp.leftMargin = gap; body.addView(kb, kp); body.addView(fields, fp); }
        setContentView(root);
    }

    @Override protected void onSaveInstanceState(Bundle b) { super.onSaveInstanceState(b); b.putStringArray("v", v); }

    /** Search moves to the next empty field the engine needs (street, city), then searches. */
    private void search() {
        for (int i : new int[]{1, 2}) if (v[i].trim().isEmpty()) {
            at = i;
            fields.invalidate();
            dev.ccnc.common.Notice.show(this, "Enter the " + LABELS[i].toLowerCase(Locale.US));
            return;
        }
        startActivity(new Intent(this, SearchActivity.class).putExtra(SearchActivity.EXTRA_ADDRESS, v.clone()));
    }

    private final class Fields extends Board {
        Fields(Context c) { super(c); }
        @Override protected void paint(Canvas c) {
            float gap = 14, h = (H() - gap * 3) / 4f;
            for (int i = 0; i < 4; i++) {
                final int idx = i;
                float t = i * (h + gap);
                int b = box(0, t, W(), h, new Runnable() { @Override public void run() { at = idx; invalidate(); } }, null);
                card(c, 0, t, W(), h, 20, isDown(b), i == at ? Palette.alpha(Palette.ACCENT, 0x44) : Palette.CARD);
                boolean none = v[i].isEmpty();
                if (!none) txtMid(c, LABELS[i], 28, t + h * 0.3f, 20, Palette.SUBTEXT, Fonts.REGULAR, Paint.Align.LEFT, W() - 56);
                txtMid(c, none ? LABELS[i] : v[i], 28, t + h * (none ? 0.5f : 0.66f), 30, none ? Palette.HINT : Palette.TEXT, Fonts.SEMIBOLD, Paint.Align.LEFT, W() - 56);
            }
        }
    }
}
