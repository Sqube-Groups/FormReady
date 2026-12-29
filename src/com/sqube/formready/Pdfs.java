package com.sqube.formready;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** Reads the pages of a PDF, and makes PDFs that keep a limit. */
final class Pdfs implements Closeable {
    static final float A4_WIDE = 595.28f, A4_HIGH = 841.89f;
    private static final long LARGEST = 300L << 20;
    /** From the best to the smallest: dots per inch and quality. */
    private static final int[][] STEPS = {{200, 88}, {200, 78}, {180, 72}, {160, 68}, {140, 62}, {120, 56}, {105, 50}, {92, 45}, {80, 40}, {70, 34}, {60, 28}, {50, 22}};

    final int pages;
    private final PdfRenderer reader;

    /** Throws SecurityException when the file has a password. */
    Pdfs(File f) throws IOException {
        ParcelFileDescriptor fd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
        try {
            reader = new PdfRenderer(fd);
        } catch (IOException | RuntimeException e) {
            fd.close();
            throw e;
        }
        pages = reader.getPageCount();
    }

    @Override public void close() {
        reader.close();
    }

    /** A copy the app can jump around in, as reading a PDF needs. */
    static File copy(Context c, Uri uri, String name) throws IOException {
        File f = new File(Shared.folder(c, "open"), name + ".pdf");
        try (InputStream in = c.getContentResolver().openInputStream(uri); FileOutputStream out = new FileOutputStream(f)) {
            if (in == null) throw new IOException("no file");
            byte[] b = new byte[1 << 16];
            long all = 0;
            for (int n; (n = in.read(b)) > 0; out.write(b, 0, n)) if ((all += n) > LARGEST) throw new OutOfMemoryError("larger than the app reads");
        }
        return f;
    }

    /** Width and height in points. */
    float[] size(int page) {
        try (PdfRenderer.Page p = reader.openPage(page)) {
            return new float[] {p.getWidth(), p.getHeight()};
        }
    }

    Bitmap draw(int page, int dpi) {
        try (PdfRenderer.Page p = reader.openPage(page)) {
            double by = Math.min(dpi / 72.0, Math.sqrt(12e6 / (p.getWidth() * (double) p.getHeight())));
            Bitmap b = Pictures.white(Math.max(1, (int) Math.round(p.getWidth() * by)), Math.max(1, (int) Math.round(p.getHeight() * by)));
            p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT);
            b.setHasAlpha(false);
            return b;
        }
    }

    /** Whether a page looks the same as a page of another file. Small pictures are enough to see a lost font or photo. */
    boolean same(int page, Pdfs other, int otherPage) {
        Bitmap a = draw(page, 30), b = other.draw(otherPage, 30);
        int w = a.getWidth(), h = a.getHeight();
        if (w != b.getWidth() || h != b.getHeight()) return false;
        int[] p = new int[w * h], q = new int[w * h];
        a.getPixels(p, 0, w, 0, 0, w, h);
        b.getPixels(q, 0, w, 0, 0, w, h);
        int wrong = 0;
        for (int i = 0; i < p.length; i++) if (Math.abs((p[i] >> 8 & 255) - (q[i] >> 8 & 255)) + Math.abs((p[i] & 255) - (q[i] & 255)) > 40) wrong++;
        return wrong <= p.length / 2000;
    }

    interface Source {
        /** The picture of a page for so many dots per inch. */
        Bitmap picture(int page, int dpi) throws IOException;

        /** Width, height and white edge of a page in points, for this picture. */
        float[] paper(int page, Bitmap picture);
    }

    interface Progress {
        /** Throws when the user has stopped the work. */
        void at(int done, int all);
    }

    /** Writes the best PDF with at most so many bytes. False when even the smallest is larger. */
    static boolean write(File to, int pages, long most, Source s, Progress progress) throws IOException {
        int step = 0;
        if (most != Long.MAX_VALUE) { // a few pages tell which step will do
            int tries = Math.min(3, pages), low = 0, high = STEPS.length - 1;
            while (low < high) {
                int middle = (low + high) / 2;
                long bytes = 0;
                for (int i = 0; i < tries; i++) {
                    progress.at(0, pages);
                    bytes += Pictures.pack(s.picture(i * (pages - 1) / Math.max(1, tries - 1), STEPS[middle][0]), "jpg", STEPS[middle][1]).length + 400;
                }
                if (bytes / tries * pages + 400 <= most) high = middle;
                else low = middle + 1;
            }
            step = low;
        }
        for (; step < STEPS.length; step++) {
            boolean fits = true;
            try (PdfOut out = new PdfOut(new BufferedOutputStream(new FileOutputStream(to)))) {
                long all = 0;
                for (int i = 0; i < pages && fits; i++) {
                    progress.at(i, pages);
                    Bitmap b = s.picture(i, STEPS[step][0]);
                    float[] p = s.paper(i, b);
                    byte[] jpg = Pictures.pack(b, "jpg", STEPS[step][1]);
                    out.page(jpg, b.getWidth(), b.getHeight(), p[0], p[1], p[2]);
                    fits = (all += jpg.length) <= most;
                }
            }
            if (fits && to.length() <= most) return true;
        }
        return false;
    }
}
