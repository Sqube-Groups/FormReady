package com.sqube.formready;

import android.graphics.Bitmap;
import android.graphics.RectF;
import android.net.Uri;
import java.io.File;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/** What the user is working on. It stays when the phone is turned. */
final class Work {
    enum Page { HOME, EDIT, PAPERS, CUT, SHRINK, JOIN, CONVERT, DONE, BOX, DOC }

    /** One photo of a paper for the PDF. */
    static final class Paper {
        final Uri uri;
        final RectF part = new RectF(0, 0, 1, 1);
        int turns;
        Bitmap small;

        Paper(Uri uri) {
            this.uri = uri;
        }
    }

    /** One PDF to be joined with others. */
    static final class Part {
        final File file;
        final String name;
        final int pages;
        final Bitmap first;

        Part(File file, String name, int pages, Bitmap first) {
            this.file = file;
            this.name = name;
            this.pages = pages;
            this.first = first;
        }
    }

    Page page = Page.HOME, before = Page.HOME;

    /** Photo or signature. */
    boolean sign;
    Bitmap picture;
    final RectF part = new RectF(0, 0, 1, 1);
    /** Width, height, DPI, smallest and largest KB, as typed. */
    final String[] typed = {"", "", "", "", ""};
    int unit, ink;
    boolean named, white = true;
    String name = "";
    LocalDate date = LocalDate.now();

    final List<Paper> papers = new ArrayList<>();
    Paper cutting;
    boolean a4 = true, whitePapers, gray;
    String mostPapers = "";

    File pdf;
    String pdfName = "", mostPdf = "";
    int pdfPages;

    final List<Part> parts = new ArrayList<>();
    String mostJoined = "";

    List<Uri> files = new ArrayList<>();
    boolean filesArePdf;
    int to;

    /** Files another app has handed over, until a tool is chosen. */
    List<Uri> given = new ArrayList<>();
    /** PDFs, and whether they come from My documents. */
    boolean givenPdf, givenOurs;

    final List<File> done = new ArrayList<>();
    /** Lines under the result, each with a smaller line or null. */
    final List<String[]> facts = new ArrayList<>();
    Bitmap preview;
    boolean saved, soft, poor, pictures;
    /** Where the file was saved, as the user finds it. */
    String where;

    /** Files that wait for a name and a label. */
    List<Uri> adding = new ArrayList<>();
    /** The page My documents was opened from. */
    Page boxBefore = Page.HOME;
    boolean arrange;
    final Set<String> closed = new HashSet<>();
    String doc = "";
    int docPage, docPages;
    Bitmap docPicture;

    // ---- the job that is running

    volatile boolean busy, stop;
    MainActivity window;
    Consumer<MainActivity> after;

    void result(List<File> files, Bitmap picture) {
        done.clear();
        done.addAll(files);
        facts.clear();
        preview = picture;
        saved = soft = poor = pictures = false;
        where = null;
        if (page != Page.DONE) before = page;
        page = Page.DONE;
    }
}
