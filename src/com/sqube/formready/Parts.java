package com.sqube.formready;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.text.InputFilter;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** Fills a column with labels, fields, rows, switches and buttons. */
final class Parts {
    final LinearLayout list;
    private final Activity a;

    Parts(Activity a, LinearLayout list) {
        this.a = a;
        this.list = list;
    }

    private int dp(float v) {
        return Ui.dp(a, v);
    }

    void add(View v, float top) {
        list.addView(v, Ui.below(a, top));
    }

    TextView note(CharSequence s) {
        TextView t = Ui.text(a, s, 15, Look.now.soft, 400);
        t.setLineSpacing(0, 1.15f);
        add(t, 4);
        return t;
    }

    TextView label(CharSequence name) {
        TextView t = Ui.text(a, name, 14, Look.now.soft, 500);
        add(t, 14);
        return t;
    }

    /** One line with a smaller line under it. */
    LinearLayout row(CharSequence name, CharSequence more, Runnable tap) {
        LinearLayout box = Ui.line(a), words = Ui.column(a);
        box.setMinimumHeight(dp(56));
        words.setPadding(0, dp(8), dp(12), dp(8));
        words.addView(Ui.text(a, name, 17, Look.now.text, 500));
        if (more != null) words.addView(Ui.text(a, more, 14, Look.now.soft, 400));
        box.addView(words, Ui.share());
        if (tap != null) {
            box.setBackground(Ui.press(null));
            Ui.role(box);
            box.setOnClickListener(v -> tap.run());
        }
        list.addView(box, new LinearLayout.LayoutParams(Ui.FILL, Ui.WRAP));
        return box;
    }

    void toggle(CharSequence name, CharSequence more, boolean on, Consumer<Boolean> changed) {
        Switch s = new Switch(a);
        LinearLayout box = row(name, more, s::toggle);
        s.setChecked(on);
        int[][] states = {{android.R.attr.state_checked}, {}};
        s.setThumbTintList(new ColorStateList(states, new int[] {Look.now.accent, Look.now.light ? 0xFFFFFFFF : 0xFFC9C9CE}));
        s.setTrackTintList(new ColorStateList(states, new int[] {Look.now.accent & 0x80FFFFFF, Look.now.soft & 0x80FFFFFF}));
        s.setContentDescription(name);
        s.setOnCheckedChangeListener((v, now) -> changed.accept(now));
        box.addView(s);
    }

    TextView button(CharSequence name, boolean strong, Runnable tap) {
        TextView t = Ui.button(a, name, strong, tap);
        add(t, 12);
        return t;
    }

    /** Shows what is wrong under a field, and goes there. */
    static void wrong(EditText e, int message) {
        e.requestFocus();
        e.setError(e.getContext().getString(message));
    }

    /** A few choices next to each other, with so many in a line. */
    void segments(int inLine, String[] names, int chosen, IntConsumer pick) {
        LinearLayout box = Ui.column(a), line = null;
        box.setBackground(Ui.shape(Look.now.field, dp(14)));
        box.setPadding(dp(4), dp(4), dp(4), dp(4));
        TextView[] all = new TextView[names.length];
        IntConsumer show = at -> {
            for (int i = 0; i < all.length; i++) {
                all[i].setSelected(i == at);
                all[i].setTextColor(i == at ? Look.now.onAccent : Look.now.text);
                all[i].setBackground(Ui.press(Ui.shape(i == at ? Look.now.accent : 0, dp(11))));
            }
        };
        for (int i = 0; i < names.length; i++) {
            int at = i;
            if (i % inLine == 0) box.addView(line = Ui.line(a));
            all[i] = Ui.text(a, names[i], 15, 0, 600);
            all[i].setGravity(Gravity.CENTER);
            all[i].setMinHeight(dp(48));
            all[i].setPadding(dp(4), dp(4), dp(4), dp(4));
            Ui.role(all[i]);
            all[i].setOnClickListener(v -> {
                show.accept(at);
                pick.accept(at);
            });
            line.addView(all[i], new LinearLayout.LayoutParams(0, Ui.FILL, 1));
        }
        show.accept(chosen);
        add(box, 6);
    }

    EditText field(CharSequence label, String value, int type, int longest) {
        TextView name = label(label);
        EditText e = new EditText(a);
        e.setId(View.generateViewId());
        name.setLabelFor(e.getId());
        e.setInputType(type);
        e.setSingleLine(true);
        e.setFilters(new InputFilter[] {new InputFilter.LengthFilter(longest)});
        e.setText(value);
        e.setSelection(e.length());
        e.setTextSize(18);
        e.setTextColor(Look.now.text);
        e.setTypeface(Look.font(a, 500));
        e.setBackground(Ui.shape(Look.now.field, dp(12)));
        e.setPadding(dp(14), dp(12), dp(14), dp(12));
        e.setMinHeight(dp(50));
        e.setSaveEnabled(false); // the page itself remembers what was typed
        add(e, 6);
        return e;
    }

    /** Columns next to each other, for short fields. */
    Parts[] columns(int n) {
        LinearLayout line = new LinearLayout(a);
        line.setGravity(Gravity.BOTTOM);
        Parts[] p = new Parts[n];
        for (int i = 0; i < n; i++) {
            p[i] = new Parts(a, Ui.column(a));
            LinearLayout.LayoutParams place = Ui.share();
            place.leftMargin = i == 0 ? 0 : dp(10);
            line.addView(p[i].list, place);
        }
        add(line, 0);
        return p;
    }
}
