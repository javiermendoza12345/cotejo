package app.cotejo.ui;

import static org.junit.jupiter.api.Assertions.*;

import app.cotejo.core.Settings;
import java.awt.Component;
import java.awt.Container;
import java.io.File;
import java.nio.file.Files;
import java.util.List;
import java.util.function.BooleanSupplier;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledIf;
import org.junit.jupiter.api.io.TempDir;

/** Drives the real views through their commands. The window stays outside the screen. */
@DisabledIf("java.awt.GraphicsEnvironment#isHeadless")
class ViewTest {
    @TempDir File dir;
    MainFrame f;

    @BeforeEach void open() throws Exception {
        Settings.load();
        Settings.put("reopen", false);
        ui(() -> { Theme.install(); f = new MainFrame(true); f.setFocusableWindowState(false); f.setLocation(-6000, 0); f.setVisible(true); });
    }

    @AfterEach void close() throws Exception { ui(() -> f.dispose()); }

    private static void ui(Runnable r) throws Exception { SwingUtilities.invokeAndWait(r); }

    private static void until(BooleanSupplier c) throws Exception {
        boolean[] ok = {false};
        for (long end = System.currentTimeMillis() + 10_000; System.currentTimeMillis() < end; Thread.sleep(30)) { ui(() -> ok[0] = c.getAsBoolean()); if (ok[0]) return; }
        fail("timeout");
    }

    private String file(String n, String s) throws Exception { File x = new File(dir, n); x.getParentFile().mkdirs(); Files.writeString(x.toPath(), s); return x.getPath(); }

    private static JTable table(Container c) { for (Component x : c.getComponents()) { if (x instanceof JTable t) return t; if (x instanceof Container k) { JTable t = table(k); if (t != null) return t; } } return null; }

    private void run(String id) throws Exception { ui(() -> f.current().acts.get(id).actionPerformed(new java.awt.event.ActionEvent(this, 0, id))); }

    @Test void textCopyUndoAndSave() throws Exception {
        String a = file("a.txt", "1\n2\n3\n"), b = file("b.txt", "1\nX\n3\n");
        ui(() -> f.pair("text", a, b));
        until(() -> f.current().status.getText().equals("1 diferencia"));
        run("copy.right");
        until(() -> f.current().status.getText().equals("Sin diferencias"));
        assertTrue(f.current().dirty());
        ui(() -> assertTrue(f.current().saveAll()));
        assertEquals("1\n2\n3\n", Files.readString(new File(b).toPath()));
        assertEquals("1\nX\n3\n", Files.readString(new File(b + ".bak").toPath()));
        assertFalse(f.current().dirty());
    }

    @Test void mergeTakesASideAndSaves() throws Exception {
        String l = file("l.txt", "1\nA\n3\n"), b = file("o.txt", "1\n2\n3\n"), r = file("r.txt", "1\nB\n3\n4\n"), o = new File(dir, "salida.txt").getPath();
        ui(() -> f.merge(l, b, r, o));
        until(() -> f.current() instanceof TextMergeView && f.current().status.getText().contains("1 conflicto"));
        String take = f.current().acts.keySet().stream().filter(k -> f.current().acts.get(k).getValue(javax.swing.Action.NAME).toString().toLowerCase().contains("izquierda")).findFirst().orElseThrow();
        run(take);
        ui(() -> assertTrue(f.current().saveAll()));
        assertEquals("1\nA\n3\n4\n", Files.readString(new File(o).toPath()));
    }

    @Test void folderViewListsAndMarksDifferences() throws Exception {
        file("l/a.txt", "1"); file("r/a.txt", "22"); file("l/s/b.txt", "1"); file("r/c.txt", "1");
        ui(() -> f.pair("folder", new File(dir, "l").getPath(), new File(dir, "r").getPath()));
        until(() -> f.current().status.getText().startsWith("1 diferente, 2 sin pareja"));
        JTable t = table(f.current());
        assertEquals(3, t.getRowCount());
        run("folder.expandAll");
        assertEquals(4, t.getRowCount());
        run("show.orphans");
        assertEquals(3, t.getRowCount());
    }

    @Test void tableEditsAreSaved() throws Exception {
        String a = file("a.csv", "id,n\n1,a\n2,b\n"), b = file("b.csv", "id,n\n1,a\n2,c\n");
        ui(() -> f.pair("table", a, b));
        until(() -> f.current().status.getText().startsWith("1 fila diferente"));
        JTable t = table(f.current());
        ui(() -> t.setValueAt("c", t.getRowCount() - 1, 1));
        until(() -> f.current().status.getText().equals("Tablas iguales"));
        ui(() -> assertTrue(f.current().saveAll()));
        assertEquals("id,n\n1,a\n2,c\n", Files.readString(new File(a).toPath()));
    }

    @Test void sessionsRestoreEveryKindOfView() throws Exception {
        for (String[] t : MainFrame.TYPES) ui(() -> { f.newView(t[0]); var s = f.current().session(); if (s != null) { assertEquals(t[0], s.get("type")); f.openSession(s); } });
        ui(() -> assertEquals(2 * MainFrame.TYPES.length, f.views().size()));
        ui(() -> f.settingsChanged());
    }

    /** Uses a private key instead of the real menu, and removes it afterwards. */
    @Test void explorerEntriesAreInstalledAndRemoved() {
        org.junit.jupiter.api.Assumptions.assumeTrue(app.cotejo.vfs.LocalFile.WINDOWS);
        String root = "Software\\CotejoPrueba\\";
        var h = com.sun.jna.platform.win32.WinReg.HKEY_CURRENT_USER;
        try {
            Tools.install(root);
            String c = com.sun.jna.platform.win32.Advapi32Util.registryGetStringValue(h, root + "*\\shell\\Cotejo.With\\command", "");
            assertTrue(c.endsWith(" --compare-with \"%1\""), c);
            Tools.uninstall(root);
            assertFalse(com.sun.jna.platform.win32.Advapi32Util.registryKeyExists(h, root + "*\\shell\\Cotejo.With"));
        } finally {
            for (String k : new String[] {"*\\shell", "*", "Directory\\shell", "Directory", ""}) { String p = (root + k).replaceAll("\\\\$", ""); if (com.sun.jna.platform.win32.Advapi32Util.registryKeyExists(h, p)) com.sun.jna.platform.win32.Advapi32Util.registryDeleteKey(h, p); }
        }
        assertFalse(com.sun.jna.platform.win32.Advapi32Util.registryKeyExists(h, "Software\\CotejoPrueba"));
    }

    @Test void typesAreDetected() throws Exception {
        for (String[] t : List.of(new String[] {"a.csv", "table"}, new String[] {"a.PNG", "picture"}, new String[] {"a.mp3", "media"}, new String[] {"a.reg", "registry"}, new String[] {"a.java", "text"}, new String[] {"a.docx", "text"}))
            assertEquals(t[1], MainFrame.typeOf(app.cotejo.vfs.Vfs.resolve(file(t[0], "x")), app.cotejo.vfs.Vfs.resolve(file(t[0], "x"))));
        assertEquals("hex", MainFrame.typeOf(app.cotejo.vfs.Vfs.resolve(file("a.zzz", "\0\1\0\0\2\0")), null));
    }
}
