package com.sqube.formready;

import static org.junit.Assert.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class BoxTest {
    @Rule public final TemporaryFolder folder = new TemporaryFolder();
    private static final Pdfs.Progress QUIET = (at, all) -> {};

    private Box box() {
        return new Box(new File(folder.getRoot(), "box"));
    }

    private static Box.Doc add(Box b, String what, String name, String label) throws IOException {
        return b.add(new ByteArrayInputStream(what.getBytes()), name, "pdf", label);
    }

    private static String names(Box b, String label) {
        return b.docs(label).stream().map(Box.Doc::name).collect(Collectors.joining(","));
    }

    @Test public void everythingIsThereAfterClosingTheApp() throws Exception {
        Box b = box();
        String id = b.addLabel("ID cards"), school = b.addLabel("ಶಿಕ್ಷಣ");
        add(b, "a", "Aadhaar", id);
        add(b, "b", "Marks", school);
        add(b, "c", "PAN", id);
        b.up(b.docs(id).get(1).id());
        b.upLabel(school);
        b = box();
        assertEquals(List.of("ಶಿಕ್ಷಣ", "ID cards"), b.labels().stream().map(Box.Label::name).collect(Collectors.toList()));
        assertEquals("PAN,Aadhaar", names(b, id));
        assertEquals("a", new String(Files.readAllBytes(b.file(b.docs(id).get(1)).toPath())));
    }

    @Test public void namesStayDifferentAndClean() throws Exception {
        Box b = box();
        String id = b.addLabel("  Bank\t"), again = b.addLabel("bank");
        assertEquals(id, again);
        add(b, "a", "../../Pass\tbook\n", id);
        add(b, "b", "pass BOOK", "");
        Box.Doc third = add(b, "c", "Pass book", id);
        assertEquals("Pass book", Box.clean("../../Pass\tbook\n"));
        assertEquals("Pass book,Pass book 2", names(b, id));
        b.change(third.id(), "Pass book", "");
        assertEquals("pass BOOK,Pass book 2", names(b, ""));
        assertEquals("", Box.clean(" ../ "));
        assertFalse(b.renameLabel(b.addLabel("Work"), "BANK"));
    }

    @Test public void documentsOutliveTheirLabelButNotDeleting() throws Exception {
        Box b = box();
        String id = b.addLabel("Work");
        Box.Doc d = add(b, "a", "Letter", id);
        b.deleteLabel(id);
        assertEquals("Letter", names(b, ""));
        File f = b.file(d);
        b.delete(d.id());
        assertFalse(f.exists());
        assertEquals(0, box().count());
    }

    @Test public void aFileWithoutAnEntryIsFoundAndHalfAFileIsNot() throws Exception {
        Box b = box();
        add(b, "a", "Letter", "");
        File dir = new File(folder.getRoot(), "box");
        Files.write(new File(dir, "123.pdf").toPath(), "lost".getBytes());
        Files.write(new File(dir, "456.part").toPath(), "ha".getBytes());
        Files.write(new File(dir, "list.new").toPath(), "half a li".getBytes());
        b = box();
        assertEquals("Letter,file", names(b, ""));
        assertFalse(new File(dir, "456.part").exists());
    }

    @Test public void aZipBringsEverythingBackOnce() throws Exception {
        Box b = box();
        String id = b.addLabel("ID cards");
        add(b, "a", "Aadhaar", id);
        add(b, "b", "Letter", "");
        ByteArrayOutputStream zip = new ByteArrayOutputStream();
        b.zip(zip, QUIET);
        assertEquals(0, b.unzip(new ByteArrayInputStream(zip.toByteArray()), QUIET));
        Box other = new Box(new File(folder.getRoot(), "other"));
        assertEquals(2, other.unzip(new ByteArrayInputStream(zip.toByteArray()), QUIET));
        assertEquals("Aadhaar", names(other, other.labels().get(0).id()));
        assertEquals("Letter", names(other, ""));
        b.delete(b.docs(id).get(0).id());
        add(b, "changed", "Aadhaar", id);
        assertEquals(1, b.unzip(new ByteArrayInputStream(zip.toByteArray()), QUIET));
        assertEquals("Aadhaar,Aadhaar 2", names(b, id));
    }

    @Test public void aStrangeZipStaysInsideTheBox() throws Exception {
        ByteArrayOutputStream to = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(to)) {
            for (String n : new String[] {"../../out.pdf", "__MACOSX/x.pdf", "a/.hidden", "a/b/c.PDF", "folder/"}) {
                z.putNextEntry(new ZipEntry(n));
                z.closeEntry();
            }
        }
        Box b = box();
        assertEquals(2, b.unzip(new ByteArrayInputStream(to.toByteArray()), QUIET));
        assertEquals("out", names(b, ""));
        assertFalse(new File(folder.getRoot(), "out.pdf").exists());
        assertEquals("b", b.labels().get(0).name());
        assertThrows(IOException.class, () -> b.unzip(new ByteArrayInputStream("no zip".getBytes()), QUIET));
    }
}
