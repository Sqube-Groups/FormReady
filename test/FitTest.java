package com.sqube.formready;

import static org.junit.Assert.*;

import org.junit.Test;

public class FitTest {
    /** Grows with pixels and quality, like a real JPG. */
    private static final Fit.Maker LIKE_JPG = (w, h, q) -> {
        byte[] b = new byte[600 + (int) (w * (long) h * q * q / 40000)];
        System.arraycopy(new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 16, 'J', 'F', 'I', 'F', 0, 1, 1, 0, 0, 1, 0, 1, 0, 0}, 0, b, 0, 20);
        return b;
    };

    @Test public void keepsPixelsAndBothKindsOfKilobyte() throws Exception {
        for (int max : new int[] {12, 20, 50, 100}) for (int min : new int[] {0, 5, 10}) {
            Fit.Limits l = new Fit.Limits(200, 230, 200, min, max);
            Fit.Made m = Fit.best(l, 200, 230, LIKE_JPG);
            assertTrue(m.w == 200 && m.h == 230);
            assertTrue(m.bytes.length <= max * 1000 && m.bytes.length >= min * 1024);
        }
    }

    @Test public void takesTheBestQualityThatFits() throws Exception {
        Fit.Made m = Fit.best(new Fit.Limits(400, 400, 0, 0, 20), 400, 400, LIKE_JPG);
        assertTrue(LIKE_JPG.make(400, 400, m.quality).length <= 20_000);
        assertTrue(LIKE_JPG.make(400, 400, m.quality + 1).length > 20_000);
    }

    @Test public void fillsSmallFiles() throws Exception {
        Fit.Made m = Fit.best(new Fit.Limits(60, 60, 0, 100, 300), 60, 60, LIKE_JPG);
        assertEquals(100 * 1024, m.bytes.length);
    }

    @Test public void saysWhenItCanNotFit() throws Exception {
        assertNull(Fit.best(new Fit.Limits(4000, 4000, 0, 0, 5), 4000, 4000, LIKE_JPG));
    }

    @Test public void makesFreePixelsSmallerAndKeepsTheShape() throws Exception {
        Fit.Made m = Fit.best(new Fit.Limits(0, 0, 0, 0, 50), 4000, 3000, LIKE_JPG);
        assertTrue(m.bytes.length <= 50_000 && m.w < 4000 && m.quality >= Fit.GOOD);
        assertEquals(4 / 3.0, m.w / (double) m.h, 0.02);
    }

    @Test public void closeLimitsStillWork() {
        Fit.Limits l = new Fit.Limits(1, 1, 0, 50, 50);
        assertTrue(l.least() <= l.most());
    }

    @Test public void lengths() {
        assertEquals(413, Fit.pixels(3.5, 1, 300));
        assertEquals(531, Fit.pixels(45, 2, 300));
        assertEquals(600, Fit.pixels(2, 3, 300));
        assertEquals(200, Fit.pixels(200, 0, 300));
    }
}
