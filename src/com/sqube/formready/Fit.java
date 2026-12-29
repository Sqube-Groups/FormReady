package com.sqube.formready;

import java.io.IOException;

/** Finds the best JPG that keeps the limits of a form. */
final class Fit {
    static final int WORST = 5, GOOD = 72, BEST = 95;

    private Fit() {}

    interface Maker {
        /** The picture as JPG, with so many pixels and this quality from 1 to 100. */
        byte[] make(int w, int h, int quality) throws IOException;
    }

    /** What a form asks for. 0 where it asks for nothing. Pixels are set for both sides or for none. */
    static final class Limits {
        int w, h, dpi, min, max;

        Limits(int w, int h, int dpi, int min, int max) {
            this.w = w;
            this.h = h;
            this.dpi = dpi;
            this.min = min;
            this.max = max;
        }

        boolean fixed() {
            return w > 0 && h > 0;
        }

        /** Some forms count 1 KB as 1000 bytes and some as 1024. These limits are right for both, whenever that is possible. */
        int most() {
            return max == 0 ? Integer.MAX_VALUE : max * 1000;
        }

        int least() {
            return min * 1024 <= most() ? min * 1024 : min * 1000;
        }
    }

    static final class Made {
        final byte[] bytes;
        final int w, h, quality;

        Made(byte[] bytes, int w, int h, int quality) {
            this.bytes = bytes;
            this.w = w;
            this.h = h;
            this.quality = quality;
        }
    }

    /** The best picture within the limits, or null when there is none. Without fixed pixels it starts at w × h and gets smaller if needed. */
    static Made best(Limits l, int w, int h, Maker maker) throws IOException {
        int most = l.most(), low = l.fixed() ? WORST : GOOD;
        byte[] best = maker.make(w, h, low);
        while (best.length > most) {
            double by = Math.min(0.9, Math.sqrt((double) most / best.length) * 0.97);
            if (l.fixed() || Math.min(w, h) * by < 24) return null;
            w = Math.max(1, (int) Math.round(w * by));
            h = Math.max(1, (int) Math.round(h * by));
            best = maker.make(w, h, low);
        }
        int high = BEST;
        while (low < high) {
            int middle = (low + high + 1) / 2;
            byte[] b = maker.make(w, h, middle);
            if (b.length <= most) {
                low = middle;
                best = b;
            } else {
                high = middle - 1;
            }
        }
        if (best.length < l.least()) {
            byte[] b = maker.make(w, h, 100);
            if (b.length <= most) {
                low = 100;
                best = b;
            }
            best = Jpeg.fill(best, l.least());
        }
        return new Made(best, w, h, low);
    }

    /** Pixels of a length: unit 0 is px, 1 cm, 2 mm, 3 inch. */
    static int pixels(double length, int unit, int dpi) {
        double[] inch = {0, 1 / 2.54, 1 / 25.4, 1};
        return (int) Math.round(unit == 0 ? length : length * inch[unit] * dpi);
    }
}
