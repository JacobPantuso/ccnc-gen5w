package dev.ccnc.common.menu;

import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

/** Handle on a row a {@link Page} just added: grey it out, or reach its view. */
public final class Row {
    public final View view;
    final TextView title, sub;

    Row(View view, TextView title, TextView sub) { this.view = view; this.title = title; this.sub = sub; }

    /** ccNC's disabled state: not tappable, text at 30 %. */
    public Row enabled(boolean on) {
        setEnabled(view, on);
        if (title != null) title.setTextColor(on ? Look.fg() : Look.fgOff());
        if (sub != null) sub.setTextColor(on ? Look.sub() : Look.subOff());
        return this;
    }

    private static void setEnabled(View v, boolean on) {
        v.setEnabled(on);
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) setEnabled(((ViewGroup) v).getChildAt(i), on);
    }
}
