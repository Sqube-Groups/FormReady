package com.sqube.formready;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * Joins PDFs by copying their pages as they are, so text stays text and nothing gets blurred.
 * Throws an IOException for files it does not understand or that are locked. The caller then has another way.
 */
final class Merge {
    private static final int DEEP = 60, LARGE = 64 << 20;
    private static final String[] PASSED_ON = {"Resources", "MediaBox", "CropBox", "Rotate"};

    private Merge() {}

    /** A link to object number n of the same file. */
    private record Ref(int n) {}

    /** Numbers, names, strings and words, kept as they are written. */
    private record Raw(byte[] text) {
        @Override public String toString() {
            return new String(text, StandardCharsets.ISO_8859_1);
        }
    }

    private static final class Dict extends LinkedHashMap<String, Object> {
        int start = -1, length; // the data that follows, if this is a stream
    }

    // ---- reading

    private static final class In {
        final ByteBuffer b;
        final int base;
        int at;

        /** Where objects are: {1, place} or {2, number of the object that holds it, place in it}. */
        final Map<Integer, int[]> where = new HashMap<>();
        final Map<Integer, Object> read = new HashMap<>();
        final Map<Integer, Map<Integer, Object>> packed = new HashMap<>();
        Dict trailer;

        In(ByteBuffer b) throws IOException {
            this.b = b;
            int head = 0;
            while (!is(head, "%PDF-")) if (++head > 1024 || head + 5 > b.limit()) throw new IOException("no PDF");
            base = head;
            int end = b.limit() - 9;
            while (end >= 0 && !is(end, "startxref")) end--;
            if (end < 0) throw new IOException("no table");
            at = end + 9;
            Set<Integer> seen = new HashSet<>();
            for (int next = integer(value(0)); next >= 0 && seen.add(next); ) next = table(next);
            if (trailer == null || trailer.containsKey("Encrypt")) throw new IOException("locked or damaged");
        }

        int get(int i) {
            return i < 0 || i >= b.limit() ? -1 : b.get(i) & 0xFF;
        }

        boolean is(int i, String s) {
            for (int k = 0; k < s.length(); k++) if (get(i + k) != s.charAt(k)) return false;
            return true;
        }

        static boolean blank(int c) {
            return c == 0 || c == 9 || c == 10 || c == 12 || c == 13 || c == 32;
        }

        static boolean ends(int c) {
            return c < 0 || blank(c) || "()<>[]{}/%".indexOf(c) >= 0;
        }

        void skip() {
            for (int c; (c = get(at)) >= 0; at++) {
                if (c == '%') while (get(at) >= 0 && get(at) != 10 && get(at) != 13) at++;
                else if (!blank(c)) return;
            }
        }

        /** The next value. A closing sign gives null. */
        Object value(int deep) throws IOException {
            if (deep > DEEP) throw new IOException("too deep");
            skip();
            int from = at, c = get(at);
            if (c < 0) throw new IOException("cut off");
            if (c == '<' && get(at + 1) == '<') {
                at += 2;
                Dict d = new Dict();
                for (Object k; (k = value(deep + 1)) != null; ) {
                    if (!(k instanceof Raw) || !k.toString().startsWith("/")) throw new IOException("no name");
                    Object v = value(deep + 1);
                    if (v == null) throw new IOException("no value");
                    d.put(k.toString().substring(1), v);
                }
                return d;
            }
            if (c == '[') {
                at++;
                List<Object> l = new ArrayList<>();
                for (Object v; (v = value(deep + 1)) != null; ) l.add(v);
                return l;
            }
            if (c == '>' && get(at + 1) == '>') {
                at += 2;
                return null;
            }
            if (c == ']') {
                at++;
                return null;
            }
            if (c == '(') {
                int open = 0;
                do {
                    c = get(at++);
                    if (c < 0) throw new IOException("cut off");
                    if (c == '\\') at++;
                    else if (c == '(') open++;
                    else if (c == ')') open--;
                } while (open > 0);
            } else if (c == '<') {
                while (get(at) != '>') if (get(at++) < 0) throw new IOException("cut off");
                at++;
            } else {
                at++;
                while (!ends(get(at))) at++;
                if (c >= '0' && c <= '9') { // perhaps "12 0 R"
                    int after = at;
                    skip();
                    int second = at;
                    while (get(at) >= '0' && get(at) <= '9') at++;
                    if (at > second) {
                        skip();
                        if (get(at) == 'R' && ends(get(at + 1))) {
                            at++;
                            return new Ref(integer(raw(from, after)));
                        }
                    }
                    at = after;
                }
                return raw(from, at);
            }
            return raw(from, at);
        }

        Raw raw(int from, int to) {
            byte[] t = new byte[to - from];
            for (int i = 0; i < t.length; i++) t[i] = b.get(from + i);
            return new Raw(t);
        }

        static int integer(Object o) throws IOException {
            try {
                return (int) Double.parseDouble(String.valueOf(o));
            } catch (NumberFormatException e) {
                throw new IOException("no number");
            }
        }

        int number(Object o) throws IOException {
            return integer(follow(o));
        }

        Object follow(Object o) throws IOException {
            for (int i = 0; o instanceof Ref r; i++) {
                if (i > 20) throw new IOException("goes in circles");
                o = object(r.n);
            }
            return o;
        }

        /** Reads one table of places, and returns where an older one is, or -1. */
        int table(int place) throws IOException {
            at = base + place;
            skip();
            Dict d;
            if (is(at, "xref")) {
                at += 4;
                for (skip(); !is(at, "trailer"); skip()) {
                    int n = integer(value(0)), count = integer(value(0));
                    if (count < 0 || count > 5_000_000) throw new IOException("bad table");
                    for (int i = 0; i < count; i++) {
                        int p = integer(value(0));
                        value(0);
                        if (value(0).toString().equals("n")) where.putIfAbsent(n + i, new int[] {1, p});
                        else where.putIfAbsent(n + i, new int[] {0});
                    }
                }
                at += 7;
                d = dict(value(0));
                if (trailer == null) trailer = d;
                if (d.containsKey("XRefStm")) table(integer(d.get("XRefStm")));
            } else {
                d = dict(indirect(-1));
                if (d.start < 0) throw new IOException("bad table");
                if (trailer == null) trailer = d;
                byte[] t = data(d);
                List<?> w = list(d.get("W")), index = d.containsKey("Index") ? list(d.get("Index")) : List.of(0, d.get("Size"));
                int[] wide = {integer(w.get(0)), integer(w.get(1)), integer(w.get(2))};
                int i = 0;
                for (int s = 0; s + 1 < index.size(); s += 2) {
                    int n = integer(index.get(s)), count = integer(index.get(s + 1));
                    for (int k = 0; k < count && i + wide[0] + wide[1] + wide[2] <= t.length; k++) {
                        int[] v = {wide[0] == 0 ? 1 : 0, 0, 0};
                        for (int f = 0; f < 3; f++) for (int x = 0; x < wide[f]; x++) v[f] = v[f] << 8 | t[i++] & 0xFF;
                        where.putIfAbsent(n + k, v[0] == 0 ? new int[] {0} : v);
                    }
                }
            }
            return d.containsKey("Prev") ? integer(d.get("Prev")) : -1;
        }

        static Dict dict(Object o) throws IOException {
            if (o instanceof Dict d) return d;
            throw new IOException("no dictionary");
        }

        static List<?> list(Object o) throws IOException {
            if (o instanceof List<?> l) return l;
            throw new IOException("no list");
        }

        /** Reads "12 0 obj …" here. The number has to be the one that is looked for. */
        Object indirect(int wanted) throws IOException {
            int n = integer(value(0));
            value(0);
            skip();
            if (!is(at, "obj") || wanted >= 0 && n != wanted) throw new IOException("not where the table says");
            at += 3;
            Object o = value(0);
            skip();
            if (o instanceof Dict d && is(at, "stream")) {
                at += 6;
                if (get(at) == 13) at++;
                if (get(at) == 10) at++;
                int start = at;
                d.length = number(d.get("Length"));
                d.start = start;
                at = start + d.length;
                skip();
                if (d.length < 0 || !is(at, "endstream")) throw new IOException("wrong length");
            }
            return o;
        }

        /** An object by number. Objects that don't exist are null, as the standard says. */
        Object object(int n) throws IOException {
            if (read.containsKey(n)) return read.get(n);
            int[] w = where.get(n);
            Object o = new Raw("null".getBytes(StandardCharsets.US_ASCII));
            if (w != null && w[0] == 1) {
                int back = at;
                at = base + w[1];
                o = indirect(n);
                at = back;
            } else if (w != null && w[0] == 2) {
                Map<Integer, Object> all = packed.get(w[1]);
                if (all == null) packed.put(w[1], all = unpack(w[1]));
                if (all.containsKey(n)) o = all.get(n);
            }
            if (o == null) throw new IOException("empty object");
            read.put(n, o);
            return o;
        }

        private Map<Integer, Object> unpack(int n) throws IOException {
            int[] w = where.get(n);
            if (w == null || w[0] != 1) throw new IOException("no place for packed objects");
            Dict d = dict(object(n));
            In in = new In(ByteBuffer.wrap(data(d)), this);
            int count = number(d.get("N")), first = number(d.get("First"));
            int[][] places = new int[count][];
            for (int i = 0; i < count; i++) places[i] = new int[] {integer(in.value(0)), integer(in.value(0))};
            Map<Integer, Object> all = new HashMap<>();
            for (int[] p : places) {
                in.at = first + p[1];
                all.put(p[0], in.value(0));
            }
            return all;
        }

        /** Only for reading values out of unpacked data. */
        private In(ByteBuffer b, In from) {
            this.b = b;
            base = 0;
            trailer = from.trailer;
        }

        /** The unpacked data of a stream. Pictures and texts are never unpacked, only the tables of the file. */
        byte[] data(Dict d) throws IOException {
            byte[] t = new byte[d.length];
            for (int i = 0; i < t.length; i++) t[i] = b.get(d.start + i);
            Object filter = follow(d.get("Filter")), extra = follow(d.get("DecodeParms"));
            if (filter instanceof List<?> l) filter = l.isEmpty() ? null : l.size() == 1 ? l.get(0) : "?";
            if (extra instanceof List<?> l) extra = l.isEmpty() ? null : follow(l.get(0));
            if (filter == null) return t;
            if (!filter.toString().equals("/FlateDecode")) throw new IOException("packed in another way");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            Inflater z = new Inflater();
            try {
                z.setInput(t);
                byte[] part = new byte[1 << 14];
                for (int n; !z.finished() && out.size() < LARGE && ((n = z.inflate(part)) > 0 || !z.needsInput() && !z.needsDictionary()); ) out.write(part, 0, n);
            } catch (DataFormatException e) {
                throw new IOException(e);
            } finally {
                z.end();
            }
            t = out.toByteArray();
            int kind = extra instanceof Dict e && e.containsKey("Predictor") ? number(e.get("Predictor")) : 1;
            if (kind == 1) return t;
            if (kind < 10) throw new IOException("packed in another way");
            Dict e = (Dict) extra;
            int wide = e.containsKey("Columns") ? number(e.get("Columns")) : 1;
            if (e.containsKey("Colors") && number(e.get("Colors")) != 1 || e.containsKey("BitsPerComponent") && number(e.get("BitsPerComponent")) != 8 || wide < 1) throw new IOException("packed in another way");
            byte[] r = new byte[t.length / (wide + 1) * wide];
            for (int y = 0; y < r.length / wide; y++) {
                int how = t[y * (wide + 1)];
                for (int x = 0; x < wide; x++) {
                    int i = y * wide + x, left = x > 0 ? r[i - 1] & 0xFF : 0, up = y > 0 ? r[i - wide] & 0xFF : 0, corner = x > 0 && y > 0 ? r[i - wide - 1] & 0xFF : 0, add;
                    if (how == 0) add = 0;
                    else if (how == 1) add = left;
                    else if (how == 2) add = up;
                    else if (how == 3) add = (left + up) / 2;
                    else {
                        int p = left + up - corner, a = Math.abs(p - left), u = Math.abs(p - up), c = Math.abs(p - corner);
                        add = a <= u && a <= c ? left : u <= c ? up : corner;
                    }
                    r[i] = (byte) (t[y * (wide + 1) + 1 + x] + add);
                }
            }
            return r;
        }

        /** All pages in order, by number, with what they get from the groups above them. */
        Map<Integer, Dict> pages() throws IOException {
            Map<Integer, Dict> found = new LinkedHashMap<>();
            Dict root = dict(follow(trailer.get("Root")));
            walk(root.get("Pages"), new Dict(), found, new HashSet<>(), 0);
            if (found.isEmpty()) throw new IOException("no pages");
            return found;
        }

        private void walk(Object o, Dict above, Map<Integer, Dict> found, Set<Integer> seen, int deep) throws IOException {
            if (!(o instanceof Ref r) || !seen.add(r.n) || deep > DEEP) throw new IOException("bad list of pages");
            Dict d = dict(object(r.n)), here = new Dict();
            here.putAll(above);
            for (String k : PASSED_ON) if (d.containsKey(k)) here.put(k, d.get(k));
            if (d.containsKey("Kids")) {
                for (Object kid : list(follow(d.get("Kids")))) walk(kid, here, found, seen, deep + 1);
            } else {
                Dict page = new Dict();
                page.putAll(d);
                page.putAll(here);
                found.put(r.n, page);
            }
        }
    }

    // ---- writing

    private static final class Out {
        final OutputStream out;
        final List<Long> places = new ArrayList<>();
        long at;

        Out(OutputStream out) {
            this.out = out;
        }

        int next() {
            places.add(0L);
            return places.size();
        }

        void write(byte[] b) throws IOException {
            out.write(b);
            at += b.length;
        }

        void write(String s) throws IOException {
            write(s.getBytes(StandardCharsets.ISO_8859_1));
        }

        void object(int n) throws IOException {
            places.set(n - 1, at);
            write(n + " 0 obj\n");
        }
    }

    /** Writes one PDF with all pages of all files, in this order, and returns how many pages it has. */
    static int join(List<ByteBuffer> files, OutputStream to) throws IOException {
        Out out = new Out(to);
        out.write("%PDF-1.7\n%\u00e2\u00e3\u00cf\u00d3\n");
        int root = out.next(), tree = out.next(), count = 0;
        StringBuilder kids = new StringBuilder();
        try {
            for (ByteBuffer b : files) {
                In in = new In(b);
                Map<Integer, Dict> pages = in.pages();
                Map<Integer, Integer> numbers = new HashMap<>();
                for (int n : pages.keySet()) {
                    numbers.put(n, out.next());
                    kids.append(numbers.get(n)).append(" 0 R ");
                }
                count += pages.size();
                Deque<Integer> open = new ArrayDeque<>();
                for (Map.Entry<Integer, Dict> p : pages.entrySet()) {
                    Dict d = p.getValue();
                    d.remove("Parent");
                    d.remove("StructParents"); // points into a list that isn't copied
                    out.object(numbers.get(p.getKey()));
                    value(out, in, d, numbers, open, 0, "/Parent " + tree + " 0 R");
                    out.write("\nendobj\n");
                    while (!open.isEmpty()) {
                        int n = open.poll();
                        Object o = in.object(n);
                        out.object(numbers.get(n));
                        if (o instanceof Dict s && s.start >= 0) {
                            s.put("Length", s.length);
                            value(out, in, s, numbers, open, 0, "");
                            out.write("\nstream\n");
                            byte[] part = new byte[1 << 16];
                            ByteBuffer from = in.b.duplicate();
                            from.position(s.start);
                            for (int left = s.length; left > 0; ) {
                                int k = Math.min(left, part.length);
                                from.get(part, 0, k);
                                out.out.write(part, 0, k);
                                out.at += k;
                                left -= k;
                            }
                            out.write("\nendstream");
                        } else {
                            value(out, in, o, numbers, open, 0, "");
                        }
                        out.write("\nendobj\n");
                        in.read.remove(n); // written, and not needed any more
                    }
                }
            }
        } catch (RuntimeException e) {
            throw new IOException("not understood", e);
        }
        out.object(root);
        out.write("<</Type/Catalog/Pages " + tree + " 0 R>>\nendobj\n");
        out.object(tree);
        out.write("<</Type/Pages/Count " + count + "/Kids[" + kids.toString().trim() + "]>>\nendobj\n");
        long table = out.at;
        out.write("xref\n0 " + (out.places.size() + 1) + "\n0000000000 65535 f \n");
        for (long p : out.places) out.write(String.format(Locale.ROOT, "%010d 00000 n \n", p));
        out.write("trailer\n<</Size " + (out.places.size() + 1) + "/Root " + root + " 0 R>>\nstartxref\n" + table + "\n%%EOF\n");
        return count;
    }

    /** Writes a value with the new numbers, and notes the objects that it needs. */
    private static void value(Out out, In in, Object o, Map<Integer, Integer> numbers, Deque<Integer> open, int deep, String more) throws IOException {
        if (deep > DEEP) throw new IOException("too deep");
        if (o instanceof Ref r) {
            Integer n = numbers.get(r.n);
            if (n == null) {
                if (tree(in, r.n)) { // the old list of pages stays behind
                    out.write("null");
                    return;
                }
                numbers.put(r.n, n = out.next());
                open.add(r.n);
            }
            out.write(n + " 0 R");
        } else if (o instanceof Dict d) {
            out.write("<<" + more);
            for (Map.Entry<String, Object> e : d.entrySet()) {
                out.write("/" + e.getKey() + " ");
                value(out, in, e.getValue(), numbers, open, deep + 1, "");
            }
            out.write(">>");
        } else if (o instanceof List<?> l) {
            out.write("[");
            for (Object v : l) {
                value(out, in, v, numbers, open, deep + 1, "");
                out.write(" ");
            }
            out.write("]");
        } else if (o instanceof Raw r) {
            out.write(r.text);
        } else {
            out.write(String.valueOf(o));
        }
    }

    private static boolean tree(In in, int n) throws IOException {
        return in.object(n) instanceof Dict d && d.start < 0 && d.containsKey("Kids") && String.valueOf(d.get("Type")).equals("/Pages");
    }
}
