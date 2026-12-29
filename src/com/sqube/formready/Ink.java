package com.sqube.formready;

/** Takes writing off a photo of paper: shadows and yellow light go, the ink stays. */
final class Ink {
    private Ink() {}

    static int light(int c) {
        return ((c >> 16 & 0xFF) * 77 + (c >> 8 & 0xFF) * 151 + (c & 0xFF) * 28) >> 8;
    }

    /** Makes the paper white. The ink gets this colour, or keeps its own with 0. */
    static void clean(int[] px, int w, int h, int ink) {
        int step = Math.max(8, Math.max(w, h) / 48), gw = (w + step - 1) / step, gh = (h + step - 1) / step;
        float[] paper = new float[gw * gh];
        int[] count = new int[256];
        for (int gy = 0; gy < gh; gy++) for (int gx = 0; gx < gw; gx++) { // how light the paper is around here
            java.util.Arrays.fill(count, 0);
            int x1 = Math.min(w, (gx + 1) * step), y1 = Math.min(h, (gy + 1) * step), all = 0;
            for (int y = gy * step; y < y1; y++) for (int x = gx * step; x < x1; x++, all++) count[light(px[y * w + x])]++;
            int at = 255;
            for (int seen = count[255]; seen * 10 < all && at > 0; ) seen += count[--at];
            paper[gy * gw + gx] = at;
        }
        paper = near(near(paper, gw, gh, true), gw, gh, false);
        for (int y = 0; y < h; y++) {
            float fy = Math.max(0, Math.min(gh - 1, (y + 0.5f) / step - 0.5f));
            int y0 = (int) fy, y1 = Math.min(gh - 1, y0 + 1);
            for (int x = 0; x < w; x++) {
                float fx = Math.max(0, Math.min(gw - 1, (x + 0.5f) / step - 0.5f));
                int x0 = (int) fx, x1 = Math.min(gw - 1, x0 + 1);
                float top = paper[y0 * gw + x0] * (1 - fx + x0) + paper[y0 * gw + x1] * (fx - x0);
                float low = paper[y1 * gw + x0] * (1 - fx + x0) + paper[y1 * gw + x1] * (fx - x0);
                float here = Math.max(24, top * (1 - fy + y0) + low * (fy - y0));
                int c = px[y * w + x];
                float a = Math.max(0, Math.min(1, (0.86f - light(c) / here) / 0.28f)); // 0 is paper, 1 is ink
                int r = ink != 0 ? ink >> 16 & 0xFF : lift(c >> 16 & 0xFF, here), g = ink != 0 ? ink >> 8 & 0xFF : lift(c >> 8 & 0xFF, here),
                    b = ink != 0 ? ink & 0xFF : lift(c & 0xFF, here);
                px[y * w + x] = 0xFF000000 | mix(r, a) << 16 | mix(g, a) << 8 | mix(b, a);
            }
        }
    }

    private static int lift(int c, float paper) {
        return Math.min(255, Math.round(c * 255 / paper));
    }

    private static int mix(int c, float a) {
        return Math.round(255 + (c - 255) * a);
    }

    /** The lightest or the average of each place and those around it. */
    private static float[] near(float[] v, int w, int h, boolean lightest) {
        float[] out = new float[v.length];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            float most = 0, sum = 0;
            int n = 0;
            for (int j = Math.max(0, y - 1); j <= Math.min(h - 1, y + 1); j++) for (int i = Math.max(0, x - 1); i <= Math.min(w - 1, x + 1); i++, n++) {
                most = Math.max(most, v[j * w + i]);
                sum += v[j * w + i];
            }
            out[y * w + x] = lightest ? most : sum / n;
        }
        return out;
    }

    /** Where the writing is on clean paper: left, top, right, bottom. Null when it is not one signature on empty paper. */
    static int[] bounds(int[] px, int w, int h) {
        int[] across = new int[w], down = new int[h];
        int all = 0;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) if (light(px[y * w + x]) < 150) {
            across[x]++;
            down[y]++;
            all++;
        }
        if (all < 40 || all > w * (long) h / 4) return null;
        int[] x = middle(across, all), y = middle(down, all);
        int edge = Math.max(4, Math.max(x[1] - x[0], y[1] - y[0]) / 14);
        int[] b = {Math.max(0, x[0] - edge), Math.max(0, y[0] - edge), Math.min(w, x[1] + edge), Math.min(h, y[1] + edge)};
        return (b[2] - b[0]) * (long) (b[3] - b[1]) > w * (long) h * 0.92 ? null : b;
    }

    /** The part with nearly all of the ink, without single dots at the edges. */
    private static int[] middle(int[] ink, int all) {
        int from = 0, to = ink.length - 1, drop = all / 250;
        for (int seen = ink[from]; seen <= drop && from < to; ) seen += ink[++from];
        for (int seen = ink[to]; seen <= drop && to > from; ) seen += ink[--to];
        return new int[] {from, to + 1};
    }
}
