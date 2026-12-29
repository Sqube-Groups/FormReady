package com.sqube.formready;

import android.annotation.TargetApi;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.List;

/** Puts finished files where the user and the browser find them. */
final class Save {
    /** A file, and what it shall be called. */
    record Item(File file, String name) {}

    private static final String FOLDER = "Form Ready", THEN = " › ";

    private Save() {}

    /** Into Downloads, folder Form Ready. Needs no permission from Android 10 on. Returns the path as the user finds it. */
    @TargetApi(29)
    static String downloads(Context c, List<Item> files) throws IOException {
        ContentResolver r = c.getContentResolver();
        String name = null;
        for (Item f : files) {
            ContentValues v = new ContentValues();
            v.put(MediaStore.Downloads.DISPLAY_NAME, f.name);
            v.put(MediaStore.Downloads.MIME_TYPE, Shared.type(f.name));
            v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + FOLDER);
            v.put(MediaStore.Downloads.IS_PENDING, 1);
            Uri to = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
            try {
                write(r, f.file, to);
            } catch (IOException | RuntimeException e) {
                if (to != null) r.delete(to, null, null);
                throw e;
            }
            v.clear();
            v.put(MediaStore.Downloads.IS_PENDING, 0);
            r.update(to, v, null, null);
            name = name(r, to, MediaStore.Downloads.DISPLAY_NAME, f.name); // Android adds a number if there is one already
        }
        return "Downloads" + THEN + FOLDER + (files.size() == 1 ? THEN + name : "");
    }

    /** Into a folder the user has picked. Returns the path as the user finds it. */
    static String folder(Context c, Uri tree, List<Item> files) throws IOException {
        ContentResolver r = c.getContentResolver();
        Uri dir = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
        String name = null;
        for (Item f : files) {
            Uri to = DocumentsContract.createDocument(r, dir, Shared.type(f.name), f.name);
            write(r, f.file, to);
            name = name(r, to, DocumentsContract.Document.COLUMN_DISPLAY_NAME, f.name);
        }
        String path = path(DocumentsContract.getTreeDocumentId(tree));
        if (!"com.android.externalstorage.documents".equals(tree.getAuthority()) || path.isEmpty()) path = name(r, dir, DocumentsContract.Document.COLUMN_DISPLAY_NAME, "");
        return files.size() > 1 ? path : path.isEmpty() ? name : path + THEN + name;
    }

    /** "primary:Documents/Forms" is how Android calls a folder. */
    static String path(String id) {
        return id.substring(id.indexOf(':') + 1).replaceAll("^/+|/+$", "").replaceAll("/+", THEN);
    }

    private static String name(ContentResolver r, Uri u, String column, String otherwise) {
        try (Cursor c = r.query(u, new String[] {column}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) return c.getString(0);
        } catch (RuntimeException e) {
            // some places don't tell
        }
        return otherwise;
    }

    private static void write(ContentResolver r, File f, Uri to) throws IOException {
        if (to == null) throw new IOException("no new file");
        try (OutputStream out = r.openOutputStream(to)) {
            if (out == null) throw new IOException("no new file");
            Files.copy(f.toPath(), out);
        }
    }
}
