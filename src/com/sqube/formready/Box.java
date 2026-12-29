package com.sqube.formready;

import android.content.Context;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * The documents the user keeps inside the app, in order, each with a name and at most one label.
 * The files are called by a number. Names, labels and the order are in one small list next to them.
 */
final class Box {
    record Label(String id, String name) {}

    /** The label is the id of a label, or empty. */
    record Doc(String id, String kind, long added, String label, String name) {
        String title() {
            return kind.isEmpty() ? name : name + "." + kind;
        }
    }

    private static final long MOST_FROM_ZIP = 4L << 30;
    private static Box box;

    private final File dir, list;
    private List<Label> labels = new ArrayList<>();
    private List<Doc> docs = new ArrayList<>();

    static synchronized Box of(Context c) {
        if (box == null) box = new Box(new File(c.getFilesDir(), "box"));
        return box;
    }

    Box(File dir) {
        this.dir = dir;
        list = new File(dir, "list.txt");
        try {
            Files.createDirectories(dir.toPath());
            read();
        } catch (IOException e) {
            throw new UncheckedIOException(e); // better than going on with an empty list and writing over the real one
        }
    }

    private void read() throws IOException {
        List<File> left = new ArrayList<>();
        File[] all = dir.listFiles();
        if (all != null) for (File f : all) {
            if (f.getName().endsWith(".part")) f.delete();
            else if (!f.getName().startsWith("list.")) left.add(f);
        }
        if (list.exists()) for (String line : Files.readAllLines(list.toPath(), StandardCharsets.UTF_8)) {
            String[] p = line.split("\t", -1);
            if (p.length == 3 && p[0].equals("L")) labels.add(new Label(p[1], p[2]));
            if (p.length == 6 && p[0].equals("D")) {
                Doc d = new Doc(p[1], p[2], Long.parseLong(p[3]), p[4], p[5]);
                if (left.remove(file(d))) docs.add(d);
            }
        }
        for (File f : left) { // the phone stopped between writing the file and the list
            int dot = f.getName().indexOf('.');
            docs.add(new Doc(dot < 0 ? f.getName() : f.getName().substring(0, dot), dot < 0 ? "" : f.getName().substring(dot + 1), f.lastModified(), "", "file"));
        }
    }

    /** Writes the new list completely before the old one goes. */
    private void write(List<Label> newLabels, List<Doc> newDocs) throws IOException {
        StringBuilder s = new StringBuilder();
        for (Label l : newLabels) s.append("L\t").append(l.id).append('\t').append(l.name).append('\n');
        for (Doc d : newDocs) s.append("D\t").append(d.id).append('\t').append(d.kind).append('\t').append(d.added).append('\t').append(d.label).append('\t').append(d.name).append('\n');
        File next = new File(dir, "list.new");
        try (FileOutputStream out = new FileOutputStream(next)) {
            out.write(s.toString().getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        }
        Files.move(next.toPath(), list.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        labels = newLabels;
        docs = newDocs;
    }

    // ---- looking

    synchronized List<Label> labels() {
        return new ArrayList<>(labels);
    }

    /** The documents under a label, or those without one. */
    synchronized List<Doc> docs(String label) {
        List<Doc> some = new ArrayList<>();
        for (Doc d : docs) if (home(d).equals(label)) some.add(d);
        return some;
    }

    synchronized int count() {
        return docs.size();
    }

    synchronized Doc doc(String id) {
        for (Doc d : docs) if (d.id.equals(id)) return d;
        return null;
    }

    synchronized Label label(String id) {
        for (Label l : labels) if (l.id.equals(id)) return l;
        return null;
    }

    private String home(Doc d) {
        return label(d.label) == null ? "" : d.label;
    }

    File file(Doc d) {
        return new File(dir, d.kind.isEmpty() ? d.id : d.id + "." + d.kind);
    }

    // ---- names

    /** A name every phone, computer and form takes. */
    static String clean(String name) {
        String s = name.replaceAll("[\\p{Cntrl}\\\\/:*?\"<>|\\s]+", " ").replaceAll("^[ .]+|[ .]+$", "");
        if (s.length() > 80) s = s.substring(0, Character.isHighSurrogate(s.charAt(79)) ? 79 : 80).trim();
        return s;
    }

    static String kind(String fileName) {
        int dot = fileName.lastIndexOf('.');
        String s = dot <= 0 ? "" : fileName.substring(dot + 1).toLowerCase(java.util.Locale.ROOT);
        return s.matches("[a-z0-9]{1,8}") && !s.equals("part") ? s : "";
    }

    /** The name, with a number if this label already has a document called so. */
    private String free(String name, String kind, String label, String but) {
        String base = clean(name), s = base = base.isEmpty() ? "file" : base;
        for (int n = 2; taken(s, kind, label, but); n++) s = base + " " + n;
        return s;
    }

    private boolean taken(String name, String kind, String label, String but) {
        for (Doc d : docs) if (!d.id.equals(but) && home(d).equals(label) && d.kind.equals(kind) && d.name.equalsIgnoreCase(name)) return true;
        return false;
    }

    // ---- changing

    /** Copies a file into the box, at the end of its label. */
    Doc add(InputStream in, String name, String kind, String label) throws IOException {
        String id = UUID.randomUUID().toString();
        File part = new File(dir, id + ".part");
        try {
            copy(in, part, Long.MAX_VALUE);
            return keep(part, id, name, kind, label);
        } finally {
            part.delete(); // still there only if something went wrong
        }
    }

    private synchronized Doc keep(File part, String id, String name, String kind, String label) throws IOException {
        Doc d = new Doc(id, kind, System.currentTimeMillis(), label, free(name, kind, label, id));
        Files.move(part.toPath(), file(d).toPath(), StandardCopyOption.ATOMIC_MOVE);
        List<Doc> all = new ArrayList<>(docs);
        all.add(d);
        try {
            write(labels, all);
        } catch (IOException e) {
            file(d).delete();
            throw e;
        }
        return d;
    }

    private static long copy(InputStream in, File to, long most) throws IOException {
        try (FileOutputStream out = new FileOutputStream(to)) {
            byte[] b = new byte[1 << 16];
            long all = 0;
            for (int n; (n = in.read(b)) > 0; out.write(b, 0, n)) if ((all += n) > most) throw new IOException("too large");
            out.getFD().sync();
            return all;
        }
    }

    /** Gives a document another name and label. Under a new label it goes to the end. */
    synchronized void change(String id, String name, String label) throws IOException {
        Doc old = doc(id);
        if (old == null) return;
        Doc now = new Doc(id, old.kind, old.added, label, free(name, old.kind, label, id));
        List<Doc> all = new ArrayList<>(docs);
        if (home(old).equals(label)) {
            all.set(all.indexOf(old), now);
        } else {
            all.remove(old);
            all.add(now);
        }
        write(labels, all);
    }

    synchronized void delete(String id) throws IOException {
        Doc d = doc(id);
        if (d == null) return;
        Files.deleteIfExists(file(d).toPath()); // first the file: a deleted document must not come back
        List<Doc> all = new ArrayList<>(docs);
        all.remove(d);
        write(labels, all);
    }

    /** Changes places with the document above it under the same label. */
    synchronized void up(String id) throws IOException {
        Doc d = doc(id);
        List<Doc> near = d == null ? List.of() : docs(home(d));
        int at = near.indexOf(d);
        if (at < 1) return;
        List<Doc> all = new ArrayList<>(docs);
        int here = all.indexOf(d), there = all.indexOf(near.get(at - 1));
        all.set(here, near.get(at - 1));
        all.set(there, d);
        write(labels, all);
    }

    /** A label with this name: a new one, or the one that is there. Returns its id. */
    synchronized String addLabel(String name) throws IOException {
        String s = clean(name);
        if (s.isEmpty()) return "";
        for (Label l : labels) if (l.name.equalsIgnoreCase(s)) return l.id;
        List<Label> all = new ArrayList<>(labels);
        all.add(new Label(UUID.randomUUID().toString(), s));
        write(all, docs);
        return all.get(all.size() - 1).id;
    }

    /** False if another label is called so. */
    synchronized boolean renameLabel(String id, String name) throws IOException {
        String s = clean(name);
        for (Label l : labels) if (!l.id.equals(id) && l.name.equalsIgnoreCase(s)) return false;
        List<Label> all = new ArrayList<>(labels);
        all.replaceAll(l -> l.id.equals(id) && !s.isEmpty() ? new Label(id, s) : l);
        write(all, docs);
        return true;
    }

    /** The documents stay, without a label. */
    synchronized void deleteLabel(String id) throws IOException {
        for (Doc d : docs(id)) change(d.id, d.name, "");
        List<Label> all = new ArrayList<>(labels);
        all.removeIf(l -> l.id.equals(id));
        write(all, docs);
    }

    synchronized void upLabel(String id) throws IOException {
        List<Label> all = new ArrayList<>(labels);
        int at = all.indexOf(label(id));
        if (at < 1) return;
        all.add(at - 1, all.remove(at));
        write(all, docs);
    }

    // ---- a copy of everything

    /** One folder for each label. */
    void zip(OutputStream to, Pdfs.Progress progress) throws IOException {
        List<Doc> all = new ArrayList<>();
        List<String> names = new ArrayList<>();
        synchronized (this) {
            List<Label> some = labels();
            some.add(new Label("", ""));
            for (Label l : some) for (Doc d : docs(l.id)) {
                all.add(d);
                names.add(l.name.isEmpty() ? d.title() : l.name + "/" + d.title());
            }
        }
        try (ZipOutputStream out = new ZipOutputStream(new BufferedOutputStream(to))) {
            for (int i = 0; i < all.size(); i++) {
                progress.at(i, all.size());
                ZipEntry e = new ZipEntry(names.get(i));
                e.setTime(all.get(i).added);
                out.putNextEntry(e);
                Files.copy(file(all.get(i)).toPath(), out);
                out.closeEntry();
            }
        }
    }

    /** Adds the files of a ZIP, the last folder as the label. Leaves out what is already here. Returns how many were added. */
    int unzip(InputStream from, Pdfs.Progress progress) throws IOException {
        int added = 0, seen = 0;
        long left = MOST_FROM_ZIP;
        try (ZipInputStream in = new ZipInputStream(new BufferedInputStream(from))) {
            for (ZipEntry e; (e = in.getNextEntry()) != null; ) {
                String[] path = e.getName().split("/");
                String title = path.length == 0 ? "" : path[path.length - 1];
                if (e.isDirectory() || title.isEmpty() || title.startsWith(".") || path[0].equals("__MACOSX")) continue;
                progress.at(seen++, 0);
                String kind = kind(title), name = kind.isEmpty() ? title : title.substring(0, title.length() - kind.length() - 1);
                String id = UUID.randomUUID().toString();
                File part = new File(dir, id + ".part");
                try {
                    left -= copy(in, part, left);
                    String label = path.length < 2 ? "" : addLabel(path[path.length - 2]);
                    if (has(part, name, kind, label)) continue;
                    keep(part, id, name, kind, label);
                    added++;
                } finally {
                    part.delete();
                }
            }
        }
        if (seen == 0) throw new IOException("no files in it");
        return added;
    }

    private boolean has(File f, String name, String kind, String label) throws IOException {
        for (Doc d : docs(label)) if (d.kind.equals(kind) && d.name.equalsIgnoreCase(clean(name)) && same(f, file(d))) return true;
        return false;
    }

    private static boolean same(File a, File b) throws IOException {
        if (a.length() != b.length()) return false;
        try (InputStream x = Files.newInputStream(a.toPath()); InputStream y = new BufferedInputStream(Files.newInputStream(b.toPath()))) {
            byte[] p = new byte[1 << 16], q = new byte[1 << 16];
            for (int n; (n = x.read(p)) > 0; ) {
                for (int at = 0, m; at < n; at += m) if ((m = y.read(q, at, n - at)) < 0) return false;
                if (!ByteBuffer.wrap(p, 0, n).equals(ByteBuffer.wrap(q, 0, n))) return false;
            }
        }
        return true;
    }
}
