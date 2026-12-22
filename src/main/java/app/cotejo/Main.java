package app.cotejo;

import app.cotejo.core.FolderCompare;
import app.cotejo.core.FolderOptions;
import app.cotejo.core.Merge3;
import app.cotejo.core.Script;
import app.cotejo.core.Settings;
import app.cotejo.core.TextIO;
import app.cotejo.ui.Launcher;
import app.cotejo.ui.Tools;
import app.cotejo.vfs.VFile;
import app.cotejo.vfs.Vfs;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Command line entry point. */
public final class Main {
    private static final String HELP = """
            Cotejo: compara y fusiona archivos y carpetas

              cotejo                                      abre la ventana principal
              cotejo <izquierda> <derecha>                compara archivos o carpetas
              cotejo <izq> <der> <base> <salida>          fusión de tres vías
              cotejo --type=<tipo> <izq> <der>            text, table, hex, picture, registry, media, version, folder
              cotejo --edit <archivo>                     editor de texto
              cotejo --patch <archivo>                    visor de parches
              cotejo --session <nombre>                   abre una sesión guardada
              cotejo --workspace <nombre>                 abre un espacio de trabajo
              cotejo --wait ...                           espera a que se cierre la ventana
              cotejo --automerge <izq> <der> <base> <sal> fusiona sin ventana si no hay conflictos
              cotejo --quick=<crc|binary|rules> <a> <b>   compara sin ventana
              cotejo --script <archivo> [args]            ejecuta un script
              cotejo --version | --help

            Códigos de salida:
              --quick: 0 iguales, 1 diferencias menores, 2 diferentes, 3 error
              fusión:  0 guardada sin conflictos, 1 con conflictos o sin guardar
              --script: 0 correcto, 1 con errores

            Comandos de script:
            """;

    private Main() {}

    public static void main(String[] a) {
        // Excel support warns about a missing logger that this program does not need.
        System.setProperty("log4j2.StatusLogger.level", "OFF");
        String type = null, quick = null, mode = "";
        boolean wait = false;
        List<String> p = new ArrayList<>();
        for (int i = 0; i < a.length; i++) {
            String s = a[i];
            if (!s.startsWith("--")) { p.add(s); continue; }
            if (s.startsWith("--type=")) type = s.substring(7);
            else if (s.startsWith("--quick")) quick = s.contains("=") ? s.substring(s.indexOf('=') + 1) : "crc";
            else if (s.equals("--wait")) wait = true;
            else if (s.equals("--help")) { System.out.println(HELP + Script.HELP); return; }
            else if (s.equals("--version")) { System.out.println("Cotejo " + Tools.version()); return; }
            else if (List.of("--edit", "--patch", "--session", "--workspace", "--automerge", "--script", "--select-left", "--compare-with").contains(s)) {
                mode = s.substring(2);
                // Everything after the script name belongs to the script.
                if (mode.equals("script")) { p.addAll(List.of(a).subList(i + 1, a.length)); break; }
            } else { System.err.println("Opción desconocida: " + s + ". Use --help."); System.exit(3); }
        }
        Settings.load();
        try {
            if (mode.equals("select-left")) { Tools.selectLeft(need(p, 1).get(0)); return; }
            if (mode.equals("compare-with")) {
                String l = Tools.selectedLeft();
                p = new ArrayList<>(l == null ? List.of("", need(p, 1).get(0)) : List.of(l, need(p, 1).get(0)));
                mode = "";
            }
            if (mode.equals("script")) System.exit(new Script(System.out).run(new File(need(p, 1).get(0)), p.subList(1, p.size())) == 0 ? 0 : 1);
            if (quick != null) System.exit(quick(need(p, 2), quick));
            if (mode.equals("automerge")) {
                need(p, 4);
                if (automerge(p)) System.exit(0);
                wait = true;
                mode = "";
            }
        } catch (IOException | RuntimeException e) {
            System.err.println("Error: " + (e.getMessage() == null ? e : e.getMessage()));
            System.exit(3);
        }
        // Other programs run from their own folder, so relative paths must be fixed before handing them over.
        if (!mode.equals("session") && !mode.equals("workspace")) for (int i = 0; i < p.size(); i++) p.set(i, absolute(p.get(i)));
        Launcher.start(mode, type, p, wait || p.size() >= 4);
    }

    private static List<String> need(List<String> p, int n) throws IOException { if (p.size() < n) throw new IOException("Faltan argumentos. Use --help."); return p; }

    private static String absolute(String s) {
        if (s.isBlank() || s.contains("://") || app.cotejo.core.RegData.isLive(s)) return s;
        // Git uses the null device for files that exist on one side only.
        if (s.equals("/dev/null") || s.equalsIgnoreCase("nul")) return "";
        return new File(s).getAbsoluteFile().toPath().normalize().toString();
    }

    private static int quick(List<String> p, String how) throws IOException {
        FolderOptions o = Settings.folderOptions();
        o.content = switch (how) { case "crc" -> FolderOptions.Content.CRC; case "binary" -> FolderOptions.Content.BINARY; case "rules" -> FolderOptions.Content.RULES; default -> throw new IOException("Use --quick=crc, binary o rules"); };
        VFile l = Vfs.resolve(p.get(0)), r = Vfs.resolve(p.get(1));
        for (VFile f : List.of(l, r)) if (!f.exists()) throw new IOException("No existe " + f.path());
        int k;
        if (l.isDirectory() && r.isDirectory()) {
            // Contents decide; dates alone do not make two folders different.
            o.compareTime = false;
            FolderCompare c = new FolderCompare(Vfs.resolveFolder(p.get(0)), Vfs.resolveFolder(p.get(1)), o, Settings.grammars);
            c.runAndWait();
            if (c.root.error != null) throw new IOException(c.root.error);
            k = switch (c.root.status) { case SAME -> 0; case SIMILAR -> 1; case ERROR -> 3; default -> 2; };
        } else k = l.isDirectory() || r.isDirectory() ? 2 : FolderCompare.content(l, r, o, Settings.grammars);
        System.out.println(new String[] {"Iguales", "Diferencias menores", "Diferentes", "Sin determinar"}[k]);
        return k;
    }

    private static boolean automerge(List<String> p) throws IOException {
        byte[] l = Vfs.resolve(p.get(0)).readAll(), r = Vfs.resolve(p.get(1)).readAll(), b = Vfs.resolve(p.get(2)).readAll();
        if (TextIO.looksBinary(l) || TextIO.looksBinary(r) || TextIO.looksBinary(b)) throw new IOException("La fusión automática solo admite texto");
        var a = Merge3.auto(TextIO.decode(b, null), TextIO.decode(l, null), TextIO.decode(r, null));
        if (a.conflicts() > 0) { System.out.println(a.conflicts() + " conflictos; se abre la ventana de fusión"); return false; }
        VFile o = Vfs.resolve(p.get(3));
        Vfs.writeBytes(o, TextIO.encode(a.output()));
        o.flush();
        System.out.println("Fusión guardada en " + o.path());
        return true;
    }
}
