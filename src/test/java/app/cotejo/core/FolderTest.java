package app.cotejo.core;

import static org.junit.jupiter.api.Assertions.*;

import app.cotejo.core.FolderNode.Status;
import app.cotejo.vfs.SnapshotFs;
import app.cotejo.vfs.Vfs;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FolderTest {
    @TempDir File dir;
    File l, r;

    @BeforeEach void setup() throws Exception {
        FileOps.useTrash = false;
        l = new File(dir, "l");
        r = new File(dir, "r");
        w(l, "igual.txt", "x", 1000); w(r, "igual.txt", "x", 1000);
        w(l, "sub/nuevo-izq.txt", "izq", 9000); w(r, "sub/nuevo-izq.txt", "der", 5000);
        w(l, "sub/nuevo-der.txt", "a", 5000); w(r, "sub/nuevo-der.txt", "bb", 9000);
        w(l, "solo/l.txt", "l", 1000);
        w(r, "solo-r.txt", "r", 1000);
    }

    static void w(File d, String n, String s, long sec) throws Exception {
        File f = new File(d, n);
        f.getParentFile().mkdirs();
        Files.writeString(f.toPath(), s);
        Files.setLastModifiedTime(f.toPath(), FileTime.fromMillis(1_700_000_000_000L + sec * 1000));
    }

    static Map<String, String> tree(File d) throws Exception {
        Map<String, String> m = new TreeMap<>();
        try (Stream<java.nio.file.Path> s = Files.walk(d.toPath())) { for (var p : (Iterable<java.nio.file.Path>) s::iterator) if (Files.isRegularFile(p)) m.put(d.toPath().relativize(p).toString().replace('\\', '/'), Files.readString(p) + "@" + Files.getLastModifiedTime(p).toMillis() / 1000); }
        return m;
    }

    static FolderNode compare(Object a, Object b, FolderOptions o) throws Exception {
        FolderCompare c = new FolderCompare(Vfs.resolveFolder(a.toString()), Vfs.resolveFolder(b.toString()), o, List.of());
        c.runAndWait();
        assertNull(c.root.error);
        return c.root;
    }

    static FolderNode find(FolderNode n, String rel) { for (FolderNode c : n.children) { if (c.relative().equals(rel)) return c; FolderNode x = find(c, rel); if (x != null) return x; } return null; }

    @Test void statuses() throws Exception {
        FolderNode n = compare(l, r, new FolderOptions());
        assertEquals(Status.SAME, find(n, "igual.txt").status);
        assertEquals(Status.LEFT_NEWER, find(n, "sub/nuevo-izq.txt").status);
        assertEquals(Status.RIGHT_NEWER, find(n, "sub/nuevo-der.txt").status);
        assertEquals(Status.LEFT, find(n, "solo/l.txt").status);
        assertEquals(Status.RIGHT, find(n, "solo-r.txt").status);
        assertTrue(n.status.different());
    }

    @Test void filters() throws Exception {
        FolderOptions o = new FolderOptions();
        o.includeFiles = "*.txt";
        o.excludeFiles = "igual*";
        o.excludeFolders = "solo";
        FolderNode n = compare(l, r, o);
        assertNull(find(n, "igual.txt"));
        assertNull(find(n, "solo"));
        assertNotNull(find(n, "sub/nuevo-izq.txt"));
    }

    private void sync(FileOps.Sync s) throws Exception {
        Task t = new Task("s", x -> {});
        List<FileOps.Action> p = FileOps.plan(compare(l, r, new FolderOptions()), s);
        FileOps.execute(p, t);
        assertEquals(0, t.errors, t.log.toString());
    }

    @Test void mirrorMakesBothSidesEqual() throws Exception {
        Map<String, String> before = tree(l);
        sync(FileOps.Sync.values()[3]);
        assertEquals(before, tree(l));
        assertEquals(before, tree(r));
    }

    @Test void updateNeverDeletesNorOverwritesNewer() throws Exception {
        Map<String, String> before = tree(l);
        sync(FileOps.Sync.values()[0]);
        assertEquals(before, tree(l));
        Map<String, String> t = tree(r);
        assertTrue(t.get("sub/nuevo-izq.txt").startsWith("izq"));
        assertTrue(t.get("sub/nuevo-der.txt").startsWith("bb"));
        assertTrue(t.containsKey("solo-r.txt") && t.containsKey("solo/l.txt"));
    }

    @Test void updateBothConverges() throws Exception {
        sync(FileOps.Sync.values()[2]);
        assertEquals(tree(l), tree(r));
        assertEquals(5, tree(l).size());
    }

    @Test void contentRulesIgnoreMinorChanges() throws Exception {
        w(l, "a.java", "int a; // uno", 1); w(r, "a.java", "int a; // dos", 1);
        FolderOptions o = new FolderOptions();
        o.content = FolderOptions.Content.RULES;
        o.rules.ignoreComments = true;
        assertFalse(find(compare(l, r, o), "a.java").status.different());
        o.content = FolderOptions.Content.CRC;
        assertTrue(find(compare(l, r, o), "a.java").status.different());
    }

    @Test void overridesAlignRenamedFiles() throws Exception {
        w(l, "foto.gif", "1", 1); w(r, "foto.png", "1", 1);
        FolderOptions o = new FolderOptions();
        o.overrides = "*.gif => *.png";
        FolderNode n = compare(l, r, o), f = n.children.stream().filter(x -> x.left != null && x.left.name().equals("foto.gif")).findFirst().orElseThrow();
        assertEquals("foto.png", f.right.name());
    }

    @Test void archivesWorkAsFolders() throws Exception {
        for (String ext : new String[] {"zip", "tar.gz", "7z"}) {
            File z = new File(dir, "z." + ext);
            Script s = new Script(new PrintStream(new ByteArrayOutputStream()));
            assertNotNull(s);
            try (var out = Files.newOutputStream(z.toPath())) { if (ext.equals("zip")) new java.util.zip.ZipOutputStream(out).close(); }
            if (!ext.equals("zip")) { Files.delete(z.toPath()); create(z, ext); }
            FileOps.copyAll(Vfs.resolveFolder(l.getPath()), Vfs.resolveFolder(z.getPath()), new Task("c", x -> {}));
            Vfs.resolveFolder(z.getPath()).flush();
            Vfs.closeAll();
            FolderOptions o = new FolderOptions();
            o.content = FolderOptions.Content.CRC;
            FolderNode n = compare(l, z, o);
            FolderNode sub = n.children.stream().allMatch(c -> !c.status.different()) ? n : null;
            assertNotNull(sub, ext + " " + n.children.stream().map(c -> c.name + "=" + c.status).toList());
            assertEquals("izq", new String(Vfs.resolve(z.getPath() + "!/sub/nuevo-izq.txt").readAll()));
        }
    }

    private static void create(File z, String ext) throws Exception {
        if (ext.equals("7z")) try (var s = new org.apache.commons.compress.archivers.sevenz.SevenZOutputFile(z)) { s.finish(); }
        else try (var s = new org.apache.commons.compress.archivers.tar.TarArchiveOutputStream(new java.util.zip.GZIPOutputStream(Files.newOutputStream(z.toPath())))) { s.finish(); }
    }

    @Test void snapshotDetectsLaterChanges() throws Exception {
        File s = new File(dir, "a" + Vfs.SNAPSHOT_EXT);
        SnapshotFs.save(Vfs.resolveFolder(l.getPath()), s, true);
        FolderOptions o = new FolderOptions();
        assertFalse(compare(l, s, o).status.different());
        w(l, "igual.txt", "y", 1000);
        assertFalse(compare(l, s, o).status.different());
        o.content = FolderOptions.Content.CRC;
        assertTrue(compare(l, s, o).status.different());
    }

    @Test void threeWayFolderMerge() throws Exception {
        File b = new File(dir, "b"), x = new File(dir, "x"), y = new File(dir, "y"), out = new File(dir, "out");
        for (File d : new File[] {b, x, y}) { w(d, "t.txt", "1\n2\n3\n4\n5\n", 1); w(d, "borrado.txt", "z", 1); w(d, "c.txt", "c", 1); }
        w(x, "t.txt", "X\n2\n3\n4\n5\n", 2);
        w(y, "t.txt", "1\n2\n3\n4\nY\n", 2);
        Files.delete(new File(y, "borrado.txt").toPath());
        w(x, "c.txt", "c1", 2); w(y, "c.txt", "c2", 2);
        w(y, "n/nuevo.txt", "n", 2);
        Task t = new Task("m", q -> {});
        FolderMerge.Node n = FolderMerge.scan(Vfs.resolve(x.getPath()), Vfs.resolve(b.getPath()), Vfs.resolve(y.getPath()), new FolderOptions(), t);
        out.mkdirs();
        FolderMerge.execute(n, Vfs.resolve(out.getPath()), t);
        assertEquals("X\n2\n3\n4\nY\n", Files.readString(new File(out, "t.txt").toPath()));
        assertEquals("n", Files.readString(new File(out, "n/nuevo.txt").toPath()));
        assertFalse(new File(out, "borrado.txt").exists());
        assertFalse(new File(out, "c.txt").exists(), "a conflict must not be written");
    }

    @Test void scriptSynchronizesAndReports() throws Exception {
        File s = new File(dir, "s.txt"), h = new File(dir, "h.html");
        Files.writeString(s.toPath(), "# demo\ncriteria time size crc\nload \"%1\" \"%2\"\nsync mirror:left->right\nload \"%1\" \"%2\"\nfolder-report \"" + h + "\"\ntext-report \"%1/igual.txt\" \"%2/igual.txt\" \"" + h + ".t.html\"\n");
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        assertEquals(0, new Script(new PrintStream(o)).run(s, List.of(l.getPath(), r.getPath())), o.toString());
        assertEquals(tree(l), tree(r));
        assertTrue(h.length() > 200 && new File(h + ".t.html").length() > 200);
        Files.writeString(s.toPath(), "no-existe\necho despues\n");
        o.reset();
        assertTrue(new Script(new PrintStream(o)).run(s, List.of()) > 0);
        assertFalse(o.toString().contains("despues"));
    }

    @Test void cancelledCopyLeavesNoPartialFile() throws Exception {
        byte[] big = new byte[8 << 20];
        Files.write(new File(l, "grande.bin").toPath(), big);
        FolderNode n = compare(l, r, new FolderOptions());
        Task[] t = new Task[1];
        t[0] = new Task("c", x -> FileOps.copy(find(n, "grande.bin"), true, x));
        t[0].cancel();
        t[0].run();
        assertEquals(Task.State.CANCELLED, t[0].state);
        assertEquals(tree(r).size(), 4);
    }

    @Test void deletingALinkKeepsItsTarget() throws Exception {
        File target = new File(dir, "destino"), link = new File(l, "enlace");
        w(target, "a.txt", "a", 1);
        if (app.cotejo.vfs.LocalFile.WINDOWS) assertEquals(0, new ProcessBuilder("cmd", "/c", "mklink", "/J", link.getPath(), target.getPath()).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start().waitFor());
        else Files.createSymbolicLink(link.toPath(), target.toPath());
        FileOps.remove(Vfs.resolve(link.getPath()));
        assertFalse(Files.exists(link.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS));
        assertTrue(new File(target, "a.txt").exists());
    }
}
