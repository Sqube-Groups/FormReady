package com.sqube.formready;

import java.io.Closeable;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Writes a PDF with one JPG on each page. The JPG goes in as it is, so the file is hardly larger than its pictures. */
final class PdfOut implements Closeable {
    private final OutputStream out;
    private final List<Long> places = new ArrayList<>(); // where each object starts
    private int pages;
    private long at;

    PdfOut(OutputStream out) throws IOException {
        this.out = out;
        write("%PDF-1.4\n%\u00e2\u00e3\u00cf\u00d3\n");
        places.add(0L); // 1: the file, 2: the list of pages. Both are written at the end.
        places.add(0L);
    }

    /** A page of this size in points (1/72 inch), with the picture as large as fits inside the edge. */
    void page(byte[] jpg, int w, int h, float wide, float high, float edge) throws IOException {
        float by = Math.min((wide - 2 * edge) / w, (high - 2 * edge) / h), pw = w * by, ph = h * by;
        String place = String.format(Locale.ROOT, "q %.2f 0 0 %.2f %.2f %.2f cm /P Do Q", pw, ph, (wide - pw) / 2, (high - ph) / 2);
        int n = 3 + pages++ * 3;
        object(String.format(Locale.ROOT, "<</Type/Page/Parent 2 0 R/MediaBox[0 0 %.2f %.2f]/Resources<</XObject<</P %d 0 R>>>>/Contents %d 0 R>>", wide, high, n + 2, n + 1), null);
        object("<</Length " + place.length() + ">>", place.getBytes(StandardCharsets.US_ASCII));
        object("<</Type/XObject/Subtype/Image/Width " + w + "/Height " + h + "/ColorSpace/DeviceRGB/BitsPerComponent 8/Filter/DCTDecode/Length " + jpg.length + ">>", jpg);
    }

    private void object(String head, byte[] data) throws IOException {
        places.add(at);
        write(places.size() + " 0 obj\n" + head + "\n");
        if (data != null) {
            write("stream\n");
            out.write(data);
            at += data.length;
            write("\nendstream\n");
        }
        write("endobj\n");
    }

    private void write(String s) throws IOException {
        byte[] b = s.getBytes(StandardCharsets.ISO_8859_1);
        out.write(b);
        at += b.length;
    }

    @Override public void close() throws IOException {
        places.set(0, at);
        write("1 0 obj\n<</Type/Catalog/Pages 2 0 R>>\nendobj\n");
        places.set(1, at);
        StringBuilder kids = new StringBuilder();
        for (int i = 0; i < pages; i++) kids.append(3 + i * 3).append(" 0 R ");
        write("2 0 obj\n<</Type/Pages/Count " + pages + "/Kids[" + kids.toString().trim() + "]>>\nendobj\n");
        long table = at;
        StringBuilder x = new StringBuilder("xref\n0 " + (places.size() + 1) + "\n0000000000 65535 f \n");
        for (long p : places) x.append(String.format(Locale.ROOT, "%010d 00000 n \n", p));
        write(x + "trailer\n<</Size " + (places.size() + 1) + "/Root 1 0 R>>\nstartxref\n" + table + "\n%%EOF\n");
        out.close();
    }
}
