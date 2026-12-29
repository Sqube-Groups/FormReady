package com.sqube.formready;

import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.provider.DocumentsContract.Root;
import android.provider.DocumentsProvider;
import java.io.FileNotFoundException;

/**
 * Shows My documents in Android's own file picker, with the labels as folders, so a website can be given a document directly.
 * Only Android itself may ask, and the website gets just the file the user taps. Nothing can be changed from outside.
 */
public final class Picker extends DocumentsProvider {
    private static final String TOP = "box", LABEL = "label:", DOC = "doc:";
    private static final String[] ROOT = {Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_TITLE, Root.COLUMN_SUMMARY, Root.COLUMN_ICON, Root.COLUMN_FLAGS};
    private static final String[] FILE = {Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS};

    static String authority(Context c) {
        return c.getPackageName() + ".documents";
    }

    /** Tells Android to look again whether the app is in the list. */
    static void changed(Context c) {
        c.getContentResolver().notifyChange(DocumentsContract.buildRootsUri(authority(c)), null);
    }

    @Override public boolean onCreate() {
        return true;
    }

    @Override public Cursor queryRoots(String[] columns) {
        MatrixCursor c = new MatrixCursor(columns == null ? ROOT : columns);
        if (MainActivity.hasLock(getContext()) || Box.of(getContext()).count() == 0) return c;
        c.newRow().add(Root.COLUMN_ROOT_ID, TOP).add(Root.COLUMN_DOCUMENT_ID, TOP).add(Root.COLUMN_TITLE, "Form Ready")
            .add(Root.COLUMN_SUMMARY, MainActivity.local(getContext()).getString(R.string.box))
            .add(Root.COLUMN_ICON, R.mipmap.icon).add(Root.COLUMN_FLAGS, Root.FLAG_LOCAL_ONLY);
        return c;
    }

    @Override public Cursor queryDocument(String id, String[] columns) throws FileNotFoundException {
        MatrixCursor c = new MatrixCursor(columns == null ? FILE : columns);
        if (id.equals(TOP)) {
            folder(c, TOP, "Form Ready");
        } else if (id.startsWith(LABEL)) {
            Box.Label l = Box.of(getContext()).label(id.substring(LABEL.length()));
            if (l == null) throw new FileNotFoundException();
            folder(c, id, l.name());
        } else {
            file(c, doc(id));
        }
        return c;
    }

    @Override public Cursor queryChildDocuments(String id, String[] columns, String order) throws FileNotFoundException {
        if (MainActivity.hasLock(getContext())) throw new FileNotFoundException();
        Box box = Box.of(getContext());
        MatrixCursor c = new MatrixCursor(columns == null ? FILE : columns);
        if (id.equals(TOP)) for (Box.Label l : box.labels()) if (!box.docs(l.id()).isEmpty()) folder(c, LABEL + l.id(), l.name());
        for (Box.Doc d : box.docs(id.equals(TOP) ? "" : id.substring(LABEL.length()))) file(c, d);
        return c;
    }

    @Override public ParcelFileDescriptor openDocument(String id, String mode, CancellationSignal stop) throws FileNotFoundException {
        if (!mode.equals("r")) throw new FileNotFoundException();
        return ParcelFileDescriptor.open(Box.of(getContext()).file(doc(id)), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    private Box.Doc doc(String id) throws FileNotFoundException {
        Box.Doc d = id.startsWith(DOC) ? Box.of(getContext()).doc(id.substring(DOC.length())) : null;
        if (d == null) throw new FileNotFoundException();
        return d;
    }

    private static void folder(MatrixCursor c, String id, String name) {
        c.newRow().add(Document.COLUMN_DOCUMENT_ID, id).add(Document.COLUMN_DISPLAY_NAME, name).add(Document.COLUMN_MIME_TYPE, Document.MIME_TYPE_DIR).add(Document.COLUMN_FLAGS, 0);
    }

    private void file(MatrixCursor c, Box.Doc d) {
        c.newRow().add(Document.COLUMN_DOCUMENT_ID, DOC + d.id()).add(Document.COLUMN_DISPLAY_NAME, d.title()).add(Document.COLUMN_MIME_TYPE, Shared.type(d.title()))
            .add(Document.COLUMN_SIZE, Box.of(getContext()).file(d).length()).add(Document.COLUMN_LAST_MODIFIED, d.added()).add(Document.COLUMN_FLAGS, 0);
    }
}
