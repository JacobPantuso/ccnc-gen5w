package dev.ccnc.common;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Locale;

/**
 * ccNC's own on-screen keyboard, used wherever ccNC asks for text (in place of the unit's keyboard).
 *
 * <p>{@link #ask} is a panel in the middle of the screen, like a {@link Popup}: the title with a close ✕, the line being
 * typed, then the keys as glass pills, with Done. {@link Keys} is the keys alone, for a screen that shows its own line
 * (ccNC Navigation's search).
 *
 * <p>It is a view inside the app's own window, not an input method: nothing is installed or switched on the unit, the stock
 * keyboard stays as it is for the stock apps, and the keys follow the ccNC theme as it changes. Sizes are ccNC's
 * 1920 x 720 pixels, scaled to the screen.
 */
public final class Keyboard extends Dialog {
    public interface Done { void onText(String text); }

    /** A capital letter at the start of each sentence (routine names, notices). */
    public static final int SENTENCES = 0;
    /** No automatic capitals: names and passwords are kept as typed. */
    public static final int PLAIN = 1;

    /**
     * Asks for one line of text. done gets the trimmed text when the driver taps Done; the ✕ and Back close it with no call.
     * Returns the keyboard (showing), or null when the activity is gone.
     */
    public static Keyboard ask(Activity a, String title, String value, int maxLen, int mode, Done done) {
        try {
            Keyboard k = new Keyboard(a, title, value == null ? "" : value, maxLen, mode, done);
            k.show();
            return k;
        } catch (Throwable t) { return null; }
    }

    // The panel, in ccNC pixels.
    private static final float ROW_W = 1268, KEYS_H = 4 * 80 + 3 * 12, PAD = 36, FIELD_H = 84;
    /** The whole panel's height: top padding, title, field, keys and bottom padding with their gaps. */
    private static final float PANEL_H = 28 + 56 + 16 + FIELD_H + 24 + KEYS_H + PAD;
    /** Clear room kept at each screen edge, ccNC pixels. */
    private static final float EDGE = 40;

    private final Done done;
    private final Field field;
    private final Keys keys;
    private final int mode;

    private Keyboard(final Activity a, String title, String value, int maxLen, int mode, Done done) {
        super(a, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen);
        this.done = done;
        this.mode = mode;
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().setBackgroundDrawable(new ColorDrawable(Popup.scrimColor()));
        android.util.DisplayMetrics dm = a.getResources().getDisplayMetrics();
        // The panel's scale: the screen's, raised to the text floor (Screen.textK) so keys and text stay a size a finger
        // and an eye can use on the 8" unit, as far as the bigger panel still fits the screen. 1 on the 10.25" unit.
        final float fit = Math.min(dm.widthPixels / 1920f, dm.heightPixels / 720f);
        final float room = Math.min((dm.widthPixels - 2 * EDGE * fit) / (ROW_W + 2 * PAD), (dm.heightPixels - 2 * EDGE * fit) / PANEL_H);
        final float s = Math.max(fit, Math.min(Screen.textK(fit), room));

        FrameLayout root = new FrameLayout(a);
        root.setClipChildren(false);   // a pressed key's bubble may rise over the line
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setClickable(true);
        box.setClipChildren(false);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Popup.panelColor());
        bg.setCornerRadius(36 * s);
        bg.setStroke(Math.max(1, Math.round(1.5f * s)), Palette.BORDER);
        box.setBackgroundDrawable(bg);
        int pad = Math.round(PAD * s);
        box.setPadding(pad, Math.round(28 * s), pad, pad);

        LinearLayout head = new LinearLayout(a);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = new TextView(a);
        t.setText(title == null ? "" : title);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, 34 * s);
        t.setTextColor(Palette.TEXT);
        t.setTypeface(Fonts.get(a, Fonts.SEMIBOLD));
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        head.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView close = new TextView(a);
        close.setText("✕");
        close.setTextSize(TypedValue.COMPLEX_UNIT_PX, 34 * s);
        close.setTextColor(Palette.TEXT);
        close.setTypeface(Fonts.get(a, Fonts.REGULAR));
        close.setGravity(Gravity.CENTER);
        close.setPadding(Math.round(40 * s), 0, Math.round(8 * s), 0);   // a large target at the corner
        close.setSoundEffectsEnabled(false);
        close.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { Chrome.beep(a); dismiss(); } });
        head.addView(close, new LinearLayout.LayoutParams(-2, -1));
        box.addView(head, new LinearLayout.LayoutParams(-1, Math.round(56 * s)));

        field = new Field(a, value, maxLen, s);
        LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(-1, Math.round(FIELD_H * s));
        fl.topMargin = Math.round(16 * s);
        box.addView(field, fl);

        keys = new Keys(a, "Done", false, new Keys.Listener() {
            @Override public void onText(String x) { field.insert(x); }
            @Override public void onDelete() { field.delete(); }
            @Override public void onAction() { finishWith(); }
        });
        LinearLayout.LayoutParams kl = new LinearLayout.LayoutParams(-1, Math.round(KEYS_H * s));
        kl.topMargin = Math.round(24 * s);
        box.addView(keys, kl);
        field.changed = new Runnable() { @Override public void run() { autoCaps(); } };
        autoCaps();

        root.addView(box, new FrameLayout.LayoutParams(Math.round((ROW_W + 2 * PAD) * s), -2, Gravity.CENTER));
        setContentView(root);
    }

    /** Sentences: a capital at the start and after ". ", "! " or "? ". */
    private void autoCaps() {
        if (mode != SENTENCES) return;
        CharSequence x = field.text;
        int c = field.caret, i = c;
        while (i > 0 && x.charAt(i - 1) == ' ') i--;
        keys.capital(i == 0 || (i < c && ".!?".indexOf(x.charAt(i - 1)) >= 0));
    }

    private void finishWith() {
        String s = field.text.toString().trim();
        dismiss();
        if (done != null) try { done.onText(s); } catch (Throwable ignored) { }
    }

    /** A hardware keyboard (the emulator's, `adb shell input`) types into it too. */
    @Override public boolean onKeyDown(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_DEL) { field.delete(); return true; }
        if (code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER) { finishWith(); return true; }
        if (code == KeyEvent.KEYCODE_DPAD_LEFT) { field.move(-1); return true; }
        if (code == KeyEvent.KEYCODE_DPAD_RIGHT) { field.move(1); return true; }
        int ch = e.getUnicodeChar();
        if (ch >= 0x20 && (ch & KeyCharacterMap.COMBINING_ACCENT) == 0) { field.insert(String.valueOf((char) ch)); return true; }
        return super.onKeyDown(code, e);
    }

    // ---------------------------------------------------------------------------------------------------------------

    /** The line being typed: a caret that blinks, a tap or drag moves it, and a ✕ at the end clears the line. */
    private static final class Field extends View {
        final StringBuilder text;
        int caret;
        final int maxLen;
        final float s;
        Runnable changed;
        private float scroll;
        private boolean caretOn = true, clearDown, onClear;
        private final RectF r = new RectF(), clearR = new RectF();
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG);

        private final Runnable blink = new Runnable() { @Override public void run() { caretOn = !caretOn; invalidate(); postDelayed(this, 530); } };

        Field(Context c, String value, int maxLen, float s) {
            super(c);
            this.maxLen = maxLen > 0 ? maxLen : Integer.MAX_VALUE;
            this.s = s;
            text = new StringBuilder(value.length() > this.maxLen ? value.substring(0, this.maxLen) : value);
            caret = text.length();
            setSoundEffectsEnabled(false);
            p.setTypeface(Fonts.get(c, Fonts.REGULAR));
            p.setTextSize(36 * s);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeCap(Paint.Cap.ROUND);
        }

        @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); removeCallbacks(blink); postDelayed(blink, 530); }
        @Override protected void onDetachedFromWindow() { removeCallbacks(blink); super.onDetachedFromWindow(); }

        void insert(String x) {
            if (text.length() + x.length() > maxLen) return;
            text.insert(caret, x);
            caret += x.length();
            edited();
        }

        void delete() {
            if (caret == 0) return;
            text.deleteCharAt(caret - 1);
            caret--;
            edited();
        }

        void move(int d) { caret = Math.max(0, Math.min(text.length(), caret + d)); edited(); }

        private void edited() {
            caretOn = true;
            removeCallbacks(blink);
            postDelayed(blink, 530);
            invalidate();
            if (changed != null) changed.run();
        }

        private float left() { return 26 * s; }
        private float right() { return getWidth() - (text.length() > 0 ? 80 : 26) * s; }

        @Override public boolean onTouchEvent(MotionEvent e) {
            float x = e.getX(), y = e.getY();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    onClear = text.length() > 0 && x >= clearR.left - 16 * s;
                    clearDown = onClear;
                    Chrome.beep(getContext());
                    if (!onClear) place(x);
                    invalidate();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (onClear) {
                        boolean in = x >= clearR.left - 16 * s && y >= -16 * s && y <= getHeight() + 16 * s;
                        if (in != clearDown) { clearDown = in; invalidate(); }
                    } else place(x);
                    return true;
                case MotionEvent.ACTION_UP:
                    if (onClear && clearDown) { text.setLength(0); caret = 0; edited(); }
                    onClear = clearDown = false;
                    invalidate();
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    onClear = clearDown = false;
                    invalidate();
                    return true;
                default: return true;
            }
        }

        /** The caret goes to the gap between characters nearest x. */
        private void place(float x) {
            float tx = left() - scroll;
            int best = 0;
            float bestD = Float.MAX_VALUE;
            for (int i = 0; i <= text.length(); i++) {
                float d = Math.abs(tx + p.measureText(text, 0, i) - x);
                if (d < bestD) { bestD = d; best = i; }
            }
            if (best != caret) { caret = best; edited(); }
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), rad = 22 * s;
            r.set(s, s, w - s, h - s);
            fill.setColor(Palette.LIGHT ? 0x0F000000 : 0x33000000);
            c.drawRoundRect(r, rad, rad, fill);
            line.setStrokeWidth(2 * s);
            line.setColor(Popup.mainColor());
            c.drawRoundRect(r, rad, rad, line);

            float left = left(), right = right(), inner = right - left;
            float caretX = p.measureText(text, 0, caret), full = p.measureText(text, 0, text.length());
            if (caretX - scroll > inner) scroll = caretX - inner;
            if (caretX - scroll < 0) scroll = caretX;
            scroll = Math.max(0, Math.min(scroll, Math.max(0, full - inner)));

            Paint.FontMetrics fm = p.getFontMetrics();
            float base = h / 2f - (fm.ascent + fm.descent) / 2f;
            c.save();
            c.clipRect(left - 4 * s, 4 * s, right + 4 * s, h - 4 * s);
            p.setColor(Palette.TEXT);
            c.drawText(text, 0, text.length(), left - scroll, base, p);
            if (caretOn) {
                fill.setColor(Popup.mainColor());
                float x = left - scroll + caretX;
                c.drawRect(x - 1.5f * s, h / 2f - 26 * s, x + 1.5f * s, h / 2f + 26 * s, fill);
            }
            c.restore();

            if (text.length() > 0) {   // ✕ in a small circle: clears the line
                float cx = w - 44 * s, cy = h / 2f, k = 7 * s;
                clearR.set(cx - 24 * s, 0, w, h);
                fill.setColor(Palette.alpha(Palette.TEXT, clearDown ? 0x55 : Palette.LIGHT ? 0x2A : 0x33));
                c.drawCircle(cx, cy, 20 * s, fill);
                line.setStrokeWidth(3 * s);
                line.setColor(Palette.TEXT);
                c.drawLine(cx - k, cy - k, cx + k, cy + k, line);
                c.drawLine(cx - k, cy + k, cx + k, cy - k, line);
            } else clearR.set(w, 0, w, h);
        }
    }

    // ---------------------------------------------------------------------------------------------------------------

    /**
     * The keys alone, filling whatever space they get: letters (shift: one capital; two quick taps: capitals stay on),
     * two pages of digits and symbols, comma, Space, full stop, and the action key (accent) at the bottom right. Delete
     * repeats while held. A pressed character shows larger in a bubble above its key, so the parent should not clip it.
     */
    public static final class Keys extends View {
        public interface Listener {
            void onText(String s);
            void onDelete();
            void onAction();
        }

        private static final int CHAR = 0, SHIFT = 1, DEL = 2, MODE = 3, SPACE = 4, ACTION = 5;
        private static final int LETTERS = 0, SYMBOLS = 1, MORE = 2, HANGUL = 3;

        private static final class Key {
            final int kind;
            final String label, out;   // out: what a character types; a mode key: the page it opens, as a digit
            final RectF r = new RectF();
            Key(int kind, String label, String out) { this.kind = kind; this.label = label; this.out = out; }
        }

        private final Listener listener;
        private final String action;
        private final boolean digits;
        private int page = LETTERS;
        /** {@link #hangul} was called: there is a 한/영 key. */
        private boolean korean;
        /** The page the symbols go back to: LETTERS or HANGUL. */
        private int letters = LETTERS;
        /** 0 off, 1 the next letter, 2 on until tapped again. */
        private int shift;
        private long shiftAt;
        /** The driver set shift since the last letter: automatic capitals leave it alone. */
        private boolean byHand;
        private final ArrayList<Key> keys = new ArrayList<Key>();
        private Key down;
        private boolean inside;
        private float gap, kh, kw;
        private int builtW, builtH, builtPage = -1;

        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint big = new Paint(Paint.ANTI_ALIAS_FLAG), small = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF tmp = new RectF();

        private final Runnable repeat = new Runnable() { @Override public void run() {
            if (down == null || down.kind != DEL || !inside) return;
            listener.onDelete();
            postDelayed(this, 70);
        } };

        /**
         * @param action the bottom-right key's label ("Done", "Search")
         * @param digits a row of digits above the letters on every page (addresses, house numbers)
         */
        public Keys(Context c, String action, boolean digits, Listener l) {
            super(c);
            this.action = action;
            this.digits = digits;
            listener = l;
            setSoundEffectsEnabled(false);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeJoin(Paint.Join.ROUND);
            line.setStrokeCap(Paint.Cap.ROUND);
            big.setTypeface(Fonts.get(c, Fonts.REGULAR));
            big.setTextAlign(Paint.Align.CENTER);
            small.setTypeface(Fonts.get(c, Fonts.SEMIBOLD));
            small.setTextAlign(Paint.Align.CENTER);
        }

        /**
         * Adds the Korean (dubeolsik) letters, shown first, and a 한/영 key to switch to English. They come one jamo at a
         * time: the listener puts the syllables together.
         */
        public void hangul() { korean = true; page = letters = HANGUL; invalidate(); }

        /** Automatic capitals: the next letter is a capital (on) or not, unless the driver set shift themselves. */
        public void capital(boolean on) {
            if (shift == 2 || byHand || letters == HANGUL) return;
            int was = shift;
            shift = on ? 1 : 0;
            if (was != shift) invalidate();
        }

        // ---- layout ----

        private void layout() {
            int w = getWidth(), h = getHeight();
            if (w == builtW && h == builtH && page == builtPage) return;
            builtW = w; builtH = h; builtPage = page;
            int rows = digits ? 5 : 4;
            gap = Math.max(4f, w * 12f / 1268f);
            kh = (h - gap * (rows - 1)) / rows;
            kw = (w - gap * 9) / 10f;
            big.setTextSize(Math.min(kh * 0.475f, kw * 0.36f));
            small.setTextSize(Math.min(kh * 0.34f, kw * 0.24f));
            keys.clear();
            int n = 0;
            if (digits) row(n++, chars(page == SYMBOLS ? "°#%*+=<>[]" : "1234567890"), kw);
            boolean text = page == LETTERS || page == HANGUL;
            if (text) {
                row(n++, chars(page == HANGUL ? "ㅂㅈㄷㄱㅅㅛㅕㅑㅐㅔ" : "qwertyuiop"), kw);
                row(n++, chars(page == HANGUL ? "ㅁㄴㅇㄹㅎㅗㅓㅏㅣ" : "asdfghjkl"), kw);
                ArrayList<Key> r = new ArrayList<Key>();
                r.add(new Key(SHIFT, "", null));
                r.addAll(chars(page == HANGUL ? "ㅋㅌㅊㅍㅠㅜㅡ" : "zxcvbnm"));
                r.add(new Key(DEL, "", null));
                row(n++, r, kw);
            } else {
                row(n++, chars(page == SYMBOLS ? (digits ? "&/():;@\"-'" : "1234567890") : "[]{}#%^*+="), kw);
                row(n++, chars(page == SYMBOLS ? (digits ? "$_~|\\{}^`€" : "-/:;()$&@\"") : "_\\|~<>€£¥•"), kw);
                ArrayList<Key> r = new ArrayList<Key>();
                r.add(new Key(MODE, page == SYMBOLS ? "#+=" : "123", String.valueOf(page == SYMBOLS ? MORE : SYMBOLS)));
                r.addAll(chars(page == SYMBOLS ? "?!'%*" : "?!'`°"));   // comma and full stop are on the bottom row
                r.add(new Key(DEL, "", null));
                row(n++, r, (w - 2 * side() - 6 * gap) / 5f);
            }
            ArrayList<Key> r = new ArrayList<Key>();
            r.add(new Key(MODE, text ? "123" : letters == HANGUL ? "한글" : "ABC", String.valueOf(text ? SYMBOLS : letters)));
            if (korean && text) r.add(new Key(MODE, "한/영", String.valueOf(page == HANGUL ? LETTERS : HANGUL)));
            r.add(new Key(CHAR, ",", ","));
            r.add(new Key(SPACE, korean ? "띄어쓰기" : "Space", " "));
            r.add(new Key(CHAR, ".", "."));
            r.add(new Key(ACTION, action, null));
            row(n, r, kw);
        }

        /** Shift, Delete, the page keys and the action key. */
        private float side() { return kw * 1.55f; }

        private static ArrayList<Key> chars(String s) {
            ArrayList<Key> l = new ArrayList<Key>();
            for (int i = 0; i < s.length(); i++) { String c = s.substring(i, i + 1); l.add(new Key(CHAR, c, c)); }
            return l;
        }

        /** One row, centred: characters charW wide, the others side(), Space takes what is left of the width. */
        private void row(int n, ArrayList<Key> r, float charW) {
            float y = n * (kh + gap), fixed = gap * (r.size() - 1);
            int spaces = 0;
            for (Key k : r) {
                if (k.kind == SPACE) spaces++;
                else fixed += k.kind == CHAR ? charW : side();
            }
            float spaceW = spaces > 0 ? (getWidth() - fixed) / spaces : 0;
            float x = (getWidth() - fixed - spaceW * spaces) / 2f;
            for (Key k : r) {
                float w = k.kind == SPACE ? spaceW : k.kind == CHAR ? charW : side();
                k.r.set(x, y, x + w, y + kh);
                x += w + gap;
                keys.add(k);
            }
        }

        // ---- touch ----

        private Key at(float x, float y) {
            for (Key k : keys) {   // a gap counts for the key beside it
                tmp.set(k.r);
                tmp.inset(-gap / 2f, -gap / 2f);
                if (tmp.contains(x, y)) return k;
            }
            return null;
        }

        /** The finger on {@link #down}. A second finger commits the first one's key and takes over (fast typing). */
        private int pointer = -1;

        private void start(float x, float y) {
            down = at(x, y);
            inside = down != null;
            if (down != null) {
                Chrome.beep(getContext());
                if (down.kind == DEL) { listener.onDelete(); postDelayed(repeat, 450); }
            }
        }

        private void finish(boolean commit) {
            Key k = down;
            boolean in = inside;
            down = null;
            pointer = -1;
            removeCallbacks(repeat);
            if (commit && k != null && in && k.kind != DEL) press(k);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            layout();
            int i = e.getActionIndex();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                case MotionEvent.ACTION_POINTER_DOWN:
                    if (pointer != -1) finish(true);
                    pointer = e.getPointerId(i);
                    start(e.getX(i), e.getY(i));
                    redraw();
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    int j = e.findPointerIndex(pointer);
                    if (down != null && j >= 0) {
                        boolean in = at(e.getX(j), e.getY(j)) == down;
                        if (in != inside) {
                            inside = in;
                            if (down.kind == DEL) { removeCallbacks(repeat); if (in) postDelayed(repeat, 450); }
                            redraw();
                        }
                    }
                    return true;
                }
                case MotionEvent.ACTION_POINTER_UP:
                    if (e.getPointerId(i) != pointer) return true;   // a finger whose key was already typed
                    // fall through
                case MotionEvent.ACTION_UP:
                    finish(true);
                    redraw();
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    finish(false);
                    redraw();
                    return true;
                default: return true;
            }
        }

        /** The bubble reaches above the keys: the parent repaints that part too. */
        private void redraw() {
            invalidate();
            if (getParent() instanceof View) ((View) getParent()).invalidate();
        }

        @Override protected void onDetachedFromWindow() { removeCallbacks(repeat); super.onDetachedFromWindow(); }

        /** A character as shift makes it: a capital, or a Korean double consonant, ㅒ or ㅖ. */
        private String shifted(String s) {
            if (shift == 0) return s;
            if (page == LETTERS) return s.toUpperCase(Locale.ROOT);
            int i = page == HANGUL ? "ㅂㅈㄷㄱㅅㅐㅔ".indexOf(s) : -1;
            return i < 0 ? s : "ㅃㅉㄸㄲㅆㅒㅖ".substring(i, i + 1);
        }

        private void press(Key k) {
            switch (k.kind) {
                case CHAR: {
                    boolean letter = Character.isLetter(k.out.charAt(0));
                    String s = letter ? shifted(k.out) : k.out;
                    if (letter && shift == 1) shift = 0;
                    byHand = false;   // automatic capitals carry on after any character
                    listener.onText(s);
                    break;
                }
                case SPACE: byHand = false; listener.onText(" "); break;
                case SHIFT: {
                    long now = SystemClock.uptimeMillis();
                    if (shift == 2) shift = 0;
                    else if (page != HANGUL && now - shiftAt < 400) shift = 2;   // two quick taps: capitals stay on
                    else shift = shift == 0 ? 1 : 0;
                    shiftAt = now;
                    byHand = true;
                    break;
                }
                case MODE:
                    page = Integer.parseInt(k.out);
                    if (korean && (page == LETTERS || page == HANGUL)) { letters = page; shift = 0; byHand = false; }
                    layout();
                    break;
                case ACTION: listener.onAction(); break;
                default: break;
            }
            redraw();
        }

        // ---- drawing ----

        @Override protected void onDraw(Canvas c) {
            layout();
            for (Key k : keys) draw(c, k);
            if (down != null && inside && down.kind == CHAR) bubble(c, down);
        }

        private int onAccent() { return Palette.on(Popup.mainColor()); }

        private void draw(Canvas c, Key k) {
            boolean pressed = k == down && inside, light = Palette.LIGHT;
            float rad = kh * 0.275f;
            int bg;
            if (k.kind == ACTION) bg = pressed ? Palette.alpha(Popup.mainColor(), 0xB0) : Popup.mainColor();
            else if (k.kind == SHIFT && shift > 0) bg = Palette.alpha(Popup.mainColor(), pressed ? 0x80 : 0x59);
            else if (pressed) bg = Palette.alpha(Popup.mainColor(), 0x66);
            else if (k.kind != CHAR && k.kind != SPACE) bg = light ? 0x0F16212A : 0x14FFFFFF;
            else bg = Popup.softFill();
            fill.setColor(bg);
            c.drawRoundRect(k.r, rad, rad, fill);
            if (k.kind != ACTION) {   // the glass edge
                line.setStrokeWidth(Math.max(1f, kh / 53f));
                line.setColor(Palette.BORDER);
                c.drawRoundRect(k.r, rad, rad, line);
            }
            float cx = k.r.centerX(), cy = k.r.centerY();
            int ink = k.kind == ACTION ? onAccent() : Palette.TEXT;
            switch (k.kind) {
                case SHIFT: shiftIcon(c, cx, cy, ink); break;
                case DEL: deleteIcon(c, cx, cy, ink); break;
                case CHAR:
                    big.setColor(ink);
                    centred(c, shifted(k.label), cx, cy, big);
                    break;
                case SPACE:
                    small.setColor(Palette.SUBTEXT);
                    centred(c, k.label, cx, cy, small);
                    break;
                default:
                    small.setColor(ink);
                    centred(c, k.label, cx, cy, small);
                    break;
            }
        }

        private static void centred(Canvas c, String s, float cx, float cy, Paint p) {
            Paint.FontMetrics fm = p.getFontMetrics();
            c.drawText(s, cx, cy - (fm.ascent + fm.descent) / 2f, p);
        }

        /** The pressed character, larger, above its key, so the finger doesn't hide it. */
        private void bubble(Canvas c, Key k) {
            float w = Math.max(k.r.width(), kw) + kw * 0.14f, h = kh * 1.25f;
            float l = Math.max(-gap, Math.min(getWidth() + gap - w, k.r.centerX() - w / 2f)), b = k.r.top - gap * 0.7f;
            tmp.set(l, b - h, l + w, b);
            fill.setColor(Palette.LIGHT ? 0xFFFFFFFF : Palette.ALERT != 0 ? Palette.lift(Palette.ALERT) : 0xFF2A3846);
            c.drawRoundRect(tmp, kh * 0.3f, kh * 0.3f, fill);
            line.setStrokeWidth(Math.max(1.5f, kh / 40f));
            line.setColor(Popup.mainColor());
            c.drawRoundRect(tmp, kh * 0.3f, kh * 0.3f, line);
            float was = big.getTextSize();
            big.setTextSize(was * 1.37f);
            big.setColor(Palette.TEXT);
            centred(c, shifted(k.label), tmp.centerX(), tmp.centerY(), big);
            big.setTextSize(was);
        }

        private void shiftIcon(Canvas c, float cx, float cy, int ink) {
            float s = kh * 0.25f;
            path.reset();
            path.moveTo(cx, cy - s * 1.05f);
            path.lineTo(cx + s, cy);
            path.lineTo(cx + s * 0.45f, cy);
            path.lineTo(cx + s * 0.45f, cy + s * 0.75f);
            path.lineTo(cx - s * 0.45f, cy + s * 0.75f);
            path.lineTo(cx - s * 0.45f, cy);
            path.lineTo(cx - s, cy);
            path.close();
            if (shift > 0) { fill.setColor(ink); c.drawPath(path, fill); }
            else { line.setColor(ink); line.setStrokeWidth(kh / 26f); c.drawPath(path, line); }
            if (shift == 2) { fill.setColor(ink); c.drawRect(cx - s * 0.6f, cy + s, cx + s * 0.6f, cy + s + kh / 20f, fill); }
        }

        private void deleteIcon(Canvas c, float cx, float cy, int ink) {
            float s = kh * 0.25f;
            path.reset();
            path.moveTo(cx - s * 1.25f, cy);
            path.lineTo(cx - s * 0.55f, cy - s * 0.75f);
            path.lineTo(cx + s * 1.1f, cy - s * 0.75f);
            path.lineTo(cx + s * 1.1f, cy + s * 0.75f);
            path.lineTo(cx - s * 0.55f, cy + s * 0.75f);
            path.close();
            line.setColor(ink);
            line.setStrokeWidth(kh / 26f);
            c.drawPath(path, line);
            float x = cx + s * 0.3f, r = s * 0.3f;
            c.drawLine(x - r, cy - r, x + r, cy + r, line);
            c.drawLine(x - r, cy + r, x + r, cy - r, line);
        }
    }
}
