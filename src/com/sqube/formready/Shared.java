package com.sqube.formready;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;
import java.io.File;
import java.io.FileNotFoundException;
import java.util.List;

/** Lets the app the user picked read one finished file, or the camera write one photo. Android gives that app the right for this file only. */
public final class Shared extends ContentProvider {
    static final String DONE = "done", CAMERA = "camera", BOX = "box";

    /** Files that are no longer needed are removed after a day. */
    static File folder(Context c, String name) {
        File dir = new File(c.getCacheDir(), name);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IllegalStateException("no space");
        File[] old = dir.listFiles();
        if (old != null) for (File f : old) if (f.lastModified() < System.currentTimeMillis() - 86_400_000L) f.delete();
        return dir;
    }

    static Uri uri(Context c, File f) {
        return new Uri.Builder().scheme("content").authority(c.getPackageName() + ".shared").appendPath(f.getParentFile().getName()).appendPath(f.getName()).build();
    }

    /** For a document of the user. The name at the end is for apps that take it from there. */
    static Uri uri(Context c, Box.Doc d) {
        return new Uri.Builder().scheme("content").authority(c.getPackageName() + ".shared").appendPath(BOX).appendPath(d.id()).appendPath(d.title()).build();
    }

    private Box.Doc doc(Uri uri) {
        List<String> path = uri.getPathSegments();
        return path.size() == 3 && path.get(0).equals(BOX) ? Box.of(getContext()).doc(path.get(1)) : null;
    }

    private File file(Uri uri) {
        List<String> path = uri.getPathSegments();
        Box.Doc d = doc(uri);
        if (d != null) return Box.of(getContext()).file(d);
        if (path.size() != 2 || !path.get(0).equals(DONE) && !path.get(0).equals(CAMERA)) return null;
        File[] all = new File(getContext().getCacheDir(), path.get(0)).listFiles();
        if (all != null) for (File f : all) if (f.getName().equals(path.get(1))) return f; // only names that exist, so no way out of the folder
        return null;
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        File f = file(uri);
        if (f == null || !mode.equals("r") && !uri.getPathSegments().get(0).equals(CAMERA)) throw new FileNotFoundException();
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.parseMode(mode));
    }

    static String type(String name) {
        String kind = Box.kind(name), known = switch (kind) {
            case "pdf" -> "application/pdf";
            case "jpg", "jpeg" -> "image/jpeg";
            case "png", "webp", "heic" -> "image/" + kind;
            default -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(kind);
        };
        return known == null ? "application/octet-stream" : known;
    }

    @Override public String getType(Uri uri) {
        return type(String.valueOf(uri.getLastPathSegment()));
    }

    @Override public Cursor query(Uri uri, String[] columns, String where, String[] args, String order) {
        MatrixCursor c = new MatrixCursor(new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
        File f = file(uri);
        Box.Doc d = doc(uri);
        if (f != null) c.addRow(new Object[] {d == null ? f.getName() : d.title(), f.length()});
        return c;
    }

    @Override public boolean onCreate() {
        return true;
    }

    @Override public Uri insert(Uri uri, ContentValues v) {
        return null;
    }

    @Override public int delete(Uri uri, String where, String[] args) {
        return 0;
    }

    @Override public int update(Uri uri, ContentValues v, String where, String[] args) {
        return 0;
    }
}
