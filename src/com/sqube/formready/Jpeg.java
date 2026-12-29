package com.sqube.formready;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Small changes inside a finished JPG that leave the picture as it is. */
final class Jpeg {
    private static final byte[] JFIF = "JFIF\0".getBytes(StandardCharsets.US_ASCII);

    private Jpeg() {}

    /** Notes the resolution (DPI) in the file. Some forms and all printers look at it. */
    static byte[] density(byte[] jpg, int dpi) {
        if (dpi <= 0 || jpg.length < 4) return jpg;
        byte[] b;
        if (jpg.length > 18 && jpg[3] == (byte) 0xE0 && Arrays.equals(Arrays.copyOfRange(jpg, 6, 11), JFIF)) {
            b = jpg.clone();
        } else { // no such note yet, so one is added at the start
            b = new byte[jpg.length + 18];
            byte[] note = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 16, 'J', 'F', 'I', 'F', 0, 1, 1, 0, 0, 0, 0, 0, 0, 0};
            System.arraycopy(note, 0, b, 0, 20);
            System.arraycopy(jpg, 2, b, 20, jpg.length - 2);
        }
        b[13] = 1; // per inch
        b[14] = b[16] = (byte) (dpi >> 8);
        b[15] = b[17] = (byte) dpi;
        return b;
    }

    /** Makes the file at least so large with empty comments, for forms that refuse files that are too small. */
    static byte[] fill(byte[] jpg, int size) {
        int missing = size - jpg.length;
        if (missing <= 0) return jpg;
        missing = Math.max(missing, 4); // the smallest comment
        int at = jpg[3] == (byte) 0xE0 ? 4 + ((jpg[4] & 0xFF) << 8 | jpg[5] & 0xFF) : 2; // the first note has to stay first
        byte[] b = new byte[jpg.length + missing];
        System.arraycopy(jpg, 0, b, 0, at);
        System.arraycopy(jpg, at, b, at + missing, jpg.length - at);
        while (missing > 0) {
            int part = Math.min(missing, 65537);
            if (missing - part > 0 && missing - part < 4) part -= 4;
            b[at] = (byte) 0xFF;
            b[at + 1] = (byte) 0xFE;
            b[at + 2] = (byte) (part - 2 >> 8);
            b[at + 3] = (byte) (part - 2);
            Arrays.fill(b, at + 4, at + part, (byte) ' ');
            at += part;
            missing -= part;
        }
        return b;
    }
}
