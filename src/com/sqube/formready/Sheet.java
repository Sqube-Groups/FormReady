package com.sqube.formready;

import android.app.Activity;
import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.function.IntConsumer;

/** A page that slides up from the bottom. */
final class Sheet extends Dialog {
    final Parts parts;
    private final Activity a;

    Sheet(Activity a, CharSequence title) {
        super(a, R.style.Sheet);
        this.a = a;
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout list = Ui.column(a);
        parts = new Parts(a, list);
        ScrollView scroll = new ScrollView(a);
        scroll.addView(list);
        GradientDrawable back = Ui.shape(Look.now.sheet, 0);
        float c = dp(24);
        back.setCornerRadii(new float[] {c, c, c, c, 0, 0, 0, 0});
        scroll.setBackground(back);
        scroll.setClipToOutline(true);
        list.setPadding(dp(20), dp(14), dp(20), dp(20));
        scroll.setOnApplyWindowInsetsListener((v, in) -> {
            if (Build.VERSION.SDK_INT >= 30) list.setPadding(dp(20), dp(14), dp(20), dp(20) + in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime()).bottom);
            return in;
        });
        LinearLayout head = Ui.line(a);
        TextView name = Ui.heading(a, title, 21);
        head.addView(name, Ui.share());
        head.addView(Ui.icon(a, R.drawable.ic_close, a.getString(R.string.close), Look.now.soft, this::dismiss));
        list.addView(head);
        FrameLayout.LayoutParams place = new FrameLayout.LayoutParams(Ui.FILL, Ui.WRAP);
        // Known before the page opens: Android keeps the first height of the window, also when the page becomes lower.
        if (Build.VERSION.SDK_INT >= 30) place.topMargin = dp(8) + a.getWindowManager().getCurrentWindowMetrics().getWindowInsets()
            .getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout()).top;
        setContentView(scroll, place);
        Window w = getWindow();
        w.setBackgroundDrawable(new ColorDrawable(0));
        w.setGravity(Gravity.BOTTOM);
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        if (Build.VERSION.SDK_INT >= 30) { // down to the edge of the screen
            w.setDecorFitsSystemWindows(false);
            WindowManager.LayoutParams p = w.getAttributes();
            p.setFitInsetsTypes(0);
            w.setAttributes(p);
        }
        w.setLayout(Math.min(a.getResources().getDisplayMetrics().widthPixels, dp(560)), Ui.WRAP);
    }

    int dp(float v) {
        return Ui.dp(a, v);
    }

    /** A list to pick one from. Picking closes it. */
    static Sheet choose(Activity a, CharSequence title, String[] names, int chosen, IntConsumer pick) {
        Sheet s = new Sheet(a, title);
        for (int i = 0; i < names.length; i++) {
            int at = i;
            LinearLayout row = s.parts.row(names[i], null, () -> {
                s.dismiss();
                pick.accept(at);
            });
            if (i == chosen) {
                android.widget.ImageView tick = new android.widget.ImageView(a);
                tick.setImageResource(R.drawable.ic_tick);
                tick.setImageTintList(ColorStateList.valueOf(Look.now.accent));
                row.addView(tick);
                row.setSelected(true);
            }
        }
        return s;
    }
}
