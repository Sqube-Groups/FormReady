package com.sqube.formready;

import static org.junit.Assert.*;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;

public class PdfOutTest {
    @Test public void everyObjectIsWhereTheTableSays() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (PdfOut p = new PdfOut(out)) {
            p.page(new byte[] {1, 2, 3}, 100, 50, 595, 842, 0);
            p.page(new byte[] {(byte) 0xFF, 10, 13, 0}, 30, 60, 300, 300, 20);
        }
        String s = out.toString(StandardCharsets.ISO_8859_1);
        Matcher start = Pattern.compile("startxref\n(\\d+)\n%%EOF\n$").matcher(s);
        assertTrue(start.find());
        String[] table = s.substring(Integer.parseInt(start.group(1))).split("\n");
        assertEquals("xref", table[0]);
        assertEquals("0 9", table[1]);
        for (int i = 1; i < 9; i++) {
            assertEquals(19, table[2 + i].length()); // and the line end: 20 bytes, as the standard asks
            assertTrue(s.startsWith(i + " 0 obj", Integer.parseInt(table[2 + i].substring(0, 10))));
        }
        assertTrue(s.contains("/Count 2/Kids[3 0 R 6 0 R]"));
        assertTrue(s.contains("q 595.00 0 0 297.50 0.00 272.25 cm /P Do Q"));
    }
}
