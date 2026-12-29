package com.sqube.formready;

import android.content.Context;
import android.graphics.Typeface;
import android.util.SparseArray;

/** The colours by day and by night, and the font. */
final class Look {
    static final Look DAY = new Look(true, 0xFFF2F6F5, 0xFFFFFFFF, 0xFFFFFFFF, 0xFFE4EDEB, 0xFF10201F, 0xFF52625F, 0xFF0A6464, 0xFFFFFFFF, 0xFF1B7F4B, 0xFFB3261E);
    static final Look NIGHT = new Look(false, 0xFF0C1212, 0xFF161E1E, 0xFF1A2323, 0xFF263231, 0xFFEAF3F1, 0xFF9DB0AC, 0xFF7ADAD3, 0xFF04302F, 0xFF4CC38A, 0xFFFF8A80);

    static Look now = DAY;

    final boolean light;
    /** Page, cards, sheets, fields and quiet buttons, text, quiet text, highlight and the text on it, right and wrong. */
    final int back, card, sheet, field, text, soft, accent, onAccent, good, bad;

    private Look(boolean light, int... c) {
        this.light = light;
        back = c[0]; card = c[1]; sheet = c[2]; field = c[3]; text = c[4]; soft = c[5]; accent = c[6]; onAccent = c[7]; good = c[8]; bad = c[9];
    }

    private static final SparseArray<Typeface> FONTS = new SparseArray<>();

    /** The app's own font. Letters of the Indian languages come from the phone. */
    static Typeface font(Context c, int weight) {
        Typeface t = FONTS.get(weight);
        if (t == null) FONTS.put(weight, t = new Typeface.Builder(c.getAssets(), "outfit.ttf").setFontVariationSettings("'wght' " + weight).setWeight(weight).build());
        return t;
    }
}
