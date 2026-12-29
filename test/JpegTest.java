package com.sqube.formready;

import static org.junit.Assert.*;

import java.util.Arrays;
import org.junit.Test;

public class JpegTest {
    private static final byte[] WITH = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 16, 'J', 'F', 'I', 'F', 0, 1, 1, 0, 0, 1, 0, 1, 0, 0, (byte) 0xFF, (byte) 0xDB, 9, 9};
    private static final byte[] WITHOUT = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xDB, 9, 9};

    @Test public void notesTheResolution() {
        for (byte[] j : new byte[][] {WITH, WITHOUT}) {
            byte[] b = Jpeg.density(j, 300);
            assertEquals(1, b[13]);
            assertEquals(300, (b[14] & 0xFF) << 8 | b[15] & 0xFF);
            assertEquals(300, (b[16] & 0xFF) << 8 | b[17] & 0xFF);
            assertArrayEquals(new byte[] {(byte) 0xFF, (byte) 0xDB, 9, 9}, Arrays.copyOfRange(b, 20, 24));
            assertEquals(24, b.length);
        }
    }

    @Test public void fillsWithCommentsOfTheRightLength() {
        for (byte[] j : new byte[][] {WITH, WITHOUT}) for (int more : new int[] {4, 5, 100, 65537, 65538, 65540, 65541, 200_000}) {
            byte[] b = Jpeg.fill(j, j.length + more);
            assertEquals(j.length + more, b.length);
            int at = j == WITH ? 20 : 2, comments = 0;
            while (b[at + 1] == (byte) 0xFE) { // walk over the comments as a reader does
                assertEquals((byte) 0xFF, b[at]);
                at += 2 + ((b[at + 2] & 0xFF) << 8 | b[at + 3] & 0xFF);
                comments++;
            }
            assertTrue(comments > 0);
            assertArrayEquals(new byte[] {(byte) 0xFF, (byte) 0xDB, 9, 9}, Arrays.copyOfRange(b, at, b.length));
        }
    }

    @Test public void leavesLargeFilesAlone() {
        assertSame(WITH, Jpeg.fill(WITH, 10));
    }
}
