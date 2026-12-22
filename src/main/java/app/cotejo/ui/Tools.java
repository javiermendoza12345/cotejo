package app.cotejo.ui;

import app.cotejo.core.Converters;
import app.cotejo.core.Script;
import app.cotejo.core.Settings;
import app.cotejo.core.Task;
import app.cotejo.vfs.LocalFile;
import app.cotejo.vfs.VFile;
import app.cotejo.vfs.Vfs;
import com.sun.jna.platform.win32.Advapi32Util;
import com.sun.jna.platform.win32.WinReg;
import java.awt.Dimension;
import java.awt.Font;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;

/** Script runner, system integration and help. */
public final class Tools {
    private static final String[] TARGETS = {"*", "Directory"};
    private static final String CLASSES = "Software\\Classes\\";

    private Tools() {}

    /** Command that starts this same installation, ready to be followed by arguments. */
    static List<String> launcher() {
        String exe = System.getProperty("jpackage.app-path");
        if (exe != null) return List.of(exe);
        String java = System.getProperty("java.home") + File.separator + "bin" + File.separator + (LocalFile.WINDOWS ? "javaw.exe" : "java");
        File jar;
        try { jar = new File(Tools.class.getProtectionDomain().getCodeSource().getLocation().toURI()); } catch (java.net.URISyntaxException e) { jar = new File("Cotejo.jar"); }
        return jar.isFile() ? List.of(java, "-jar", jar.getPath()) : List.of(java, "-cp", System.getProperty("java.class.path"), "app.cotejo.Main");
    }

    static String quoted() { StringBuilder b = new StringBuilder(); for (String s : launcher()) b.append(b.length() > 0 ? " " : "").append(s.startsWith("-") ? s : '"' + s + '"'); return b.toString(); }

    static void explorer(MainFrame f) {
        if (!LocalFile.WINDOWS) { Ui.info(f, "En este sistema agregue Cotejo a la lista Abrir con de su administrador de archivos. El comando es:\n" + quoted() + " <izquierda> <derecha>"); return; }
        boolean on = Advapi32Util.registryKeyExists(WinReg.HKEY_CURRENT_USER, CLASSES + "*\\shell\\Cotejo.Left");
        if (on) {
            if (!Ui.confirm(f, "El menú contextual está instalado para su usuario. ¿Quitarlo?", "Quitar del Explorador")) return;
            uninstall(CLASSES);
            Ui.info(f, "Menú contextual quitado.");
            return;
        }
        if (!Ui.confirm(f, "Se agregarán dos entradas al menú contextual de archivos y carpetas, solo para su usuario:\n\nElegir lado izquierdo (Cotejo)\nComparar con el lado izquierdo (Cotejo)\n\nSi mueve el programa a otra carpeta, quítelas y vuelva a agregarlas. En Windows 11 aparecen en Mostrar más opciones.", "Agregar al Explorador")) return;
        install(CLASSES);
        Ui.info(f, "Listo. Pulse con el botón derecho un archivo o carpeta en el Explorador.");
    }

    static void install(String root) { for (String t : TARGETS) { entry(root + t, "Cotejo.Left", "Elegir lado izquierdo (Cotejo)", "--select-left"); entry(root + t, "Cotejo.With", "Comparar con el lado izquierdo (Cotejo)", "--compare-with"); } }

    static void uninstall(String root) {
        for (String t : TARGETS) for (String k : new String[] {"Cotejo.Left", "Cotejo.With"}) {
            String p = root + t + "\\shell\\" + k;
            if (!Advapi32Util.registryKeyExists(WinReg.HKEY_CURRENT_USER, p)) continue;
            Advapi32Util.registryDeleteKey(WinReg.HKEY_CURRENT_USER, p + "\\command");
            Advapi32Util.registryDeleteKey(WinReg.HKEY_CURRENT_USER, p);
        }
    }

    private static void entry(String target, String key, String label, String option) {
        String p = target + "\\shell\\" + key;
        Advapi32Util.registryCreateKey(WinReg.HKEY_CURRENT_USER, p);
        Advapi32Util.registrySetStringValue(WinReg.HKEY_CURRENT_USER, p, "", label);
        if (System.getProperty("jpackage.app-path") != null) Advapi32Util.registrySetStringValue(WinReg.HKEY_CURRENT_USER, p, "Icon", launcher().get(0));
        Advapi32Util.registryCreateKey(WinReg.HKEY_CURRENT_USER, p + "\\command");
        Advapi32Util.registrySetStringValue(WinReg.HKEY_CURRENT_USER, p + "\\command", "", quoted() + " " + option + " \"%1\"");
    }

    static void git(MainFrame f) {
        // Git runs the command through its own shell, which needs forward slashes.
        String c = quoted().replace('\\', '/').replace("\"", "\\\"");
        String q = "\\\"$", e = "\\\"";
        JTextArea a = new JTextArea("[diff]\n    tool = cotejo\n[difftool]\n    prompt = false\n[difftool \"cotejo\"]\n    cmd = " + c + " --wait " + q + "LOCAL" + e + " " + q + "REMOTE" + e
                + "\n[merge]\n    tool = cotejo\n[mergetool \"cotejo\"]\n    cmd = " + c + " --wait " + q + "LOCAL" + e + " " + q + "REMOTE" + e + " " + q + "BASE" + e + " " + q + "MERGED" + e + "\n    trustExitCode = true\n", 14, 80);
        a.setFont(Theme.mono());
        a.setEditable(false);
        Object[] o = {"Copiar", "Cerrar"};
        Object[] body = {new JLabel("Agregue esto a su archivo .gitconfig. Después use git difftool y git mergetool."), new JScrollPane(a), new JLabel("Para comparar con otra revisión sin salir del programa, escriba git://HEAD/C:/ruta/del/repositorio como carpeta."), new JLabel("Otros sistemas (SVN, Mercurial, Perforce): izquierda derecha [base] [salida], con --wait para esperar el cierre.")};
        if (JOptionPane.showOptionDialog(f, body, "Usar con Git", JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, o, o[0]) == 0) Ui.clipboard(a.getText());
    }

    static void script(MainFrame f) {
        PathBar p = new PathBar("Archivo de script", false, s -> {});
        JTextField args = new JTextField();
        JTextArea h = new JTextArea(Script.HELP, 12, 86);
        h.setFont(Theme.mono().deriveFont(12f));
        h.setEditable(false);
        if (!Ui.dialog(f, "Ejecutar script", Ui.form("Script", p, "Argumentos (%1, %2…)", args, null, new JLabel("Comandos disponibles:"), null, new JScrollPane(h))) || p.text().isBlank()) return;
        File s = new File(p.text());
        List<String> l = Converters.command(args.getText());
        f.tasks.add(new Task("Script " + s.getName(), t -> {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            int e = new Script(new PrintStream(b, true, StandardCharsets.UTF_8)).run(s, l);
            for (String x : b.toString(StandardCharsets.UTF_8).split("\\R")) t.ok(x);
            t.errors += e;
        }));
    }

    /** Opens both sides of a pair with an external program. */
    static void external(java.awt.Component c, String command, VFile l, VFile r) {
        Ui.bg(c, () -> {
            String a = l == null ? "" : Vfs.toLocal(l).getPath(), b = r == null ? "" : Vfs.toLocal(r).getPath();
            List<String> cmd = new ArrayList<>();
            boolean used = command.contains("%1") || command.contains("%2");
            for (String s : Converters.command(command)) { String v = s.replace("%1", a).replace("%2", b); if (!v.isEmpty()) cmd.add(v); }
            if (!used) { if (!a.isEmpty()) cmd.add(a); if (!b.isEmpty()) cmd.add(b); }
            return new ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        }, x -> {});
    }

    static void help(MainFrame f) {
        try (InputStream in = Tools.class.getResourceAsStream("/ayuda.html")) {
            if (in == null) throw new IOException("No se encontró la guía");
            JEditorPane p = new JEditorPane("text/html", new String(in.readAllBytes(), StandardCharsets.UTF_8));
            p.setEditable(false);
            p.setCaretPosition(0);
            p.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, true);
            p.setFont(p.getFont().deriveFont(Font.PLAIN, 14f));
            JScrollPane s = new JScrollPane(p);
            s.setPreferredSize(new Dimension(760, 560));
            javax.swing.JDialog d = new javax.swing.JDialog(f, "Guía de uso", false);
            d.add(s);
            d.pack();
            d.setLocationRelativeTo(f);
            d.setVisible(true);
        } catch (IOException e) { Ui.error(f, e); }
    }

    static void about(MainFrame f) {
        JOptionPane.showMessageDialog(f, "<html><b>Cotejo " + version() + "</b><br>Comparación y fusión de archivos y carpetas.<br>Gratuito, sin funciones de pago.<br><br>Java " + System.getProperty("java.version") + "<br>Datos del programa: " + Settings.DIR + "</html>", "Acerca de Cotejo", JOptionPane.PLAIN_MESSAGE, new javax.swing.ImageIcon(Icons.app(64)));
    }

    public static String version() { String v = Tools.class.getPackage().getImplementationVersion(); return v == null ? "1.0" : v; }

    public static void selectLeft(String path) throws IOException { Settings.DIR.mkdirs(); Files.writeString(new File(Settings.DIR, "izquierda.txt").toPath(), new File(path).getAbsolutePath()); }
    public static String selectedLeft() throws IOException { File f = new File(Settings.DIR, "izquierda.txt"); return f.exists() ? Files.readString(f.toPath()) : null; }
}
