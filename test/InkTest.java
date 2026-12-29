package com.sqube.formready;

import static org.junit.Assert.*;

import org.junit.Test;

public class InkTest {
    private static final int W = 600, H = 400;

    /** Yellowish paper that gets darker to one side, with a blue stroke from (200,150) to (400,210). */
    private static int[] paper() {
        int[] px = new int[W * H];
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
            int l = 230 - x / 6 - y / 10;
            boolean ink = x >= 200 && x < 400 && Math.abs(y - (150 + (x - 200) * 0.3)) < 3;
            px[y * W + x] = ink ? 0xFF000000 | l / 6 << 16 | l / 5 << 8 | l / 2 : 0xFF000000 | l << 16 | (l - 8) << 8 | (l - 40);
        }
        return px;
    }

    @Test public void paperTurnsWhiteAndInkStays() {
        int[] px = paper();
        Ink.clean(px, W, H, 0xFF101010);
        assertEquals(0xFFFFFFFF, px[5 * W + 5]);
        assertEquals(0xFFFFFFFF, px[390 * W + 590]); // the dark corner too
        assertTrue(Ink.light(px[180 * W + 300]) < 60);
    }

    @Test public void inkKeepsItsColour() {
        int[] px = paper();
        Ink.clean(px, W, H, 0);
        int c = px[180 * W + 300];
        assertTrue((c & 0xFF) > (c >> 16 & 0xFF) + 40); // still blue
    }

    @Test public void findsTheSignature() {
        int[] px = paper();
        Ink.clean(px, W, H, 0xFF101010);
        int[] b = Ink.bounds(px, W, H);
        assertTrue(b[0] > 170 && b[0] <= 201 && b[2] >= 399 && b[2] < 430);
        assertTrue(b[1] > 115 && b[1] <= 150 && b[3] >= 209 && b[3] < 245);
    }

    @Test public void emptyPaperHasNoSignature() {
        int[] px = new int[W * H];
        java.util.Arrays.fill(px, 0xFFE8E4DA);
        Ink.clean(px, W, H, 0);
        assertNull(Ink.bounds(px, W, H));
    }
}
