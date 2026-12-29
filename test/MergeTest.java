package com.sqube.formready;

import static org.junit.Assert.*;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.Test;

public class MergeTest {
    private static ByteBuffer pdf(int pages, int wide) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (PdfOut p = new PdfOut(out)) {
            for (int i = 0; i < pages; i++) p.page(new byte[] {1, 2, 3, (byte) i}, 100, 50, wide, 842, 0);
        }
        return ByteBuffer.wrap(out.toByteArray());
    }

    @Test public void allPagesComeInOrder() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertEquals(5, Merge.join(List.of(pdf(2, 595), pdf(1, 300), pdf(2, 400)), out));
        String s = out.toString(StandardCharsets.ISO_8859_1);
        assertTrue(s.indexOf("595") < s.indexOf("300") && s.indexOf("300") < s.indexOf("400"));
        ByteArrayOutputStream again = new ByteArrayOutputStream();
        assertEquals(6, Merge.join(List.of(ByteBuffer.wrap(out.toByteArray()), pdf(1, 200)), again)); // what it writes, it reads
    }

    @Test public void damagedFilesAreRefused() throws Exception {
        byte[] whole = pdf(2, 595).array();
        for (int n : new int[] {0, 5, 40, whole.length / 2, whole.length - 30}) {
            ByteBuffer part = ByteBuffer.wrap(java.util.Arrays.copyOf(whole, n));
            assertThrows(IOException.class, () -> Merge.join(List.of(part), new ByteArrayOutputStream()));
        }
    }
}
