package app.cotejo.core;

import app.cotejo.vfs.SnapshotFs;
import app.cotejo.vfs.VFile;
import app.cotejo.vfs.Vfs;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Runs automation scripts: one command per line, # for comments, %1..%9 for arguments. */
public final class Script {
    public static final String HELP = """
            log "archivo"                               guarda el registro en un archivo
            criteria [time[:seg]] [size] [attrib] [case] [version] [crc|binary|rules]
            filter "*.java;*.xml"                       archivos incluidos
            exclude "*.bak;*.tmp"                       archivos excluidos
            exclude-folders ".git;target"               carpetas excluidas
            load "izquierda" "derecha"                  compara dos carpetas
            load-session "nombre"                       usa una sesión de carpetas guardada
            select all|left|right|newer.left|newer.right|diff|same ...
            copy left->right | right->left              copia lo seleccionado
            delete left | right                         elimina lo seleccionado (papelera si es posible)
            touch left->right | right->left             copia la fecha de lo seleccionado
            sync update:left->right | update:right->left | update:both | mirror:left->right | mirror:right->left
            folder-report "salida.html|.csv" [only-differences]
            text-report "a" "b" "salida.html" [context:N]
            patch "a" "b" "salida.patch"
            data-report "a" "b" "salida.html" [only-differences]
            hex-report "a" "b" "salida.html"
            merge "izq" "base" "der" "salida"           fusión de tres vías; falla si hay conflictos
            merge-folders "izq" "base" "der" "salida"
            snapshot "carpeta" "salida.cotejosnap" [crc]
            copy-file "origen" "destino"
            echo texto""";

    private final PrintStream out;
    private PrintStream log;
    private FolderOptions opt = Settings.folderOptions();
    private FolderCompare cmp;
    private final Set<FolderNode> selected = new LinkedHashSet<>();
    private int errors;

    public Script(PrintStream out) { this.out = out; }

    private void say(String s) { out.println(s); if (log != null) log.println(s); }

    /** Returns the number of errors; a command that fails stops the script. */
    public int run(File f, List<String> args) throws IOException {
        int n = 0;
        try {
            for (String line : Files.readString(f.toPath()).split("\\r?\\n")) {
                n++;
                line = line.strip();
                if (n == 1 && line.startsWith("\uFEFF")) line = line.substring(1);
                if (line.isEmpty() || line.startsWith("#")) continue;
                List<String> c = Converters.command(line);
                // Substitute after splitting, so arguments cannot add words to a command.
                c.replaceAll(x -> { for (int i = 9; i >= 1; i--) x = x.replace("%" + i, i <= args.size() ? args.get(i - 1) : ""); return x; });
                command(c);
            }
        } catch (IOException | RuntimeException e) {
            say("ERROR en la línea " + n + ": " + FolderCompare.message(e));
            errors++;
        } finally {
            if (log != null) log.close();
        }
        return errors;
    }

    private static String arg(List<String> c, int i) {
        if (i >= c.size()) throw new IllegalArgumentException("Faltan argumentos para " + c.get(0));
        return c.get(i);
    }

    private FolderNode root() { if (cmp == null) throw new IllegalArgumentException("Primero use load"); return cmp.root; }

    private void write(String file, String text) throws IOException { Files.writeString(new File(file).toPath(), text); say("Escrito " + file); }

    private void job(String title, Task.Body b) {
        Task t = new Task(title, b);
        t.run();
        for (String s : t.log) say("  " + s);
        errors += t.errors;
        say(title + ": " + t.items + " elementos, " + t.errors + " errores");
    }

    private void compare(VFile l, VFile r) {
        cmp = new FolderCompare(l, r, opt, Settings.grammars);
        cmp.runAndWait();
        selected.clear();
        if (cmp.root.status == FolderNode.Status.ERROR) throw new IllegalArgumentException(cmp.root.error);
        say("Comparados " + cmp.files.get() + " archivos: " + Report.label(cmp.root));
    }

    private void command(List<String> c) throws IOException {
        String name = c.get(0).toLowerCase();
        switch (name) {
            case "echo" -> say(String.join(" ", c.subList(1, c.size())));
            case "log" -> log = new PrintStream(arg(c, 1), StandardCharsets.UTF_8);
            case "criteria" -> {
                opt.compareTime = opt.compareSize = opt.compareAttributes = opt.compareCase = opt.compareVersion = false;
                opt.content = FolderOptions.Content.NONE;
                for (String x : c.subList(1, c.size())) {
                    String k = x.toLowerCase();
                    if (k.startsWith("time")) { opt.compareTime = true; if (k.startsWith("time:")) opt.timeTolerance = Integer.parseInt(k.substring(5)); }
                    else if (k.equals("size")) opt.compareSize = true;
                    else if (k.equals("attrib")) opt.compareAttributes = true;
                    else if (k.equals("case")) opt.compareCase = true;
                    else if (k.equals("version")) opt.compareVersion = true;
                    else opt.content = FolderOptions.Content.valueOf(k.toUpperCase());
                }
            }
            case "filter" -> opt.includeFiles = arg(c, 1);
            case "exclude" -> opt.excludeFiles = arg(c, 1);
            case "exclude-folders" -> opt.excludeFolders = arg(c, 1);
            case "load" -> compare(Vfs.resolveFolder(arg(c, 1)), Vfs.resolveFolder(arg(c, 2)));
            case "load-session" -> {
                Map<String, Object> s = null;
                for (Map<String, Object> m : Settings.maps("sessions")) if (Json.str(m, "name", "").equals(arg(c, 1))) s = m;
                if (s == null) throw new IllegalArgumentException("No existe la sesión " + arg(c, 1));
                opt = FolderOptions.fromMap(Json.map(s, "options"));
                compare(Vfs.resolveFolder(Json.str(s, "left", "")), Vfs.resolveFolder(Json.str(s, "right", "")));
            }
            case "select" -> { selected.clear(); for (String x : c.subList(1, c.size())) select(root(), x.toLowerCase()); say("Seleccionados " + selected.size()); }
            case "copy" -> { boolean r = direction(arg(c, 1)); job("Copiar", t -> { for (FolderNode n : selected) FileOps.copy(n, r, t); flush(); }); }
            case "delete" -> {
                String side = arg(c, 1).toLowerCase();
                if (!side.equals("left") && !side.equals("right")) throw new IllegalArgumentException("Use delete left o delete right");
                job("Eliminar", t -> { for (FolderNode n : selected) FileOps.delete(n, side.equals("left"), t); flush(); });
            }
            case "touch" -> { boolean r = direction(arg(c, 1)); job("Cambiar fecha", t -> { for (FolderNode n : selected) if (n.left != null && n.right != null && !n.dir) { n.side(!r).setModified(n.side(r).modified()); t.ok(n.relative()); } flush(); }); }
            case "sync" -> {
                FileOps.Sync m = switch (arg(c, 1).toLowerCase()) {
                    case "update:left->right" -> FileOps.Sync.UPDATE_RIGHT; case "update:right->left" -> FileOps.Sync.UPDATE_LEFT; case "update:both" -> FileOps.Sync.UPDATE_BOTH;
                    case "mirror:left->right" -> FileOps.Sync.MIRROR_RIGHT; case "mirror:right->left" -> FileOps.Sync.MIRROR_LEFT;
                    default -> throw new IllegalArgumentException("Modo de sincronización desconocido: " + c.get(1));
                };
                List<FileOps.Action> plan = FileOps.plan(root(), m);
                job("Sincronizar", t -> FileOps.execute(plan, t));
            }
            case "folder-report" -> {
                boolean only = c.contains("only-differences");
                String f = arg(c, 1);
                write(f, f.toLowerCase().endsWith(".csv") ? "\uFEFF" + Report.folderCsv(root(), only) : Report.folder(root(), root().left.path(), root().right.path(), only, null));
            }
            case "text-report", "patch" -> {
                VFile a = Vfs.resolve(arg(c, 1)), b = Vfs.resolve(arg(c, 2));
                Grammar g = Grammar.forFile(a.name(), Settings.grammars);
                TextDoc x = Converters.toDoc(a.name(), a.readAll(), g, null), y = Converters.toDoc(b.name(), b.readAll(), g, null);
                int ctx = -1;
                for (String s : c) if (s.startsWith("context:")) ctx = Integer.parseInt(s.substring(8));
                write(arg(c, 3), name.equals("patch") ? Patch.unified(a.name(), b.name(), x, y, ctx < 0 ? 3 : ctx) : Report.text(a.path(), b.path(), x, y, g, Settings.textRules(), ctx));
            }
            case "data-report" -> {
                VFile a = Vfs.resolve(arg(c, 1)), b = Vfs.resolve(arg(c, 2));
                TableData.Sheet x = TableData.load(a.name(), a.readAll(), null).sheets.get(0), y = TableData.load(b.name(), b.readAll(), null).sheets.get(0);
                TableDiff.Options o = new TableDiff.Options();
                write(arg(c, 3), Report.table(a.path(), b.path(), x, y, new TableDiff(x, y, o), o, c.contains("only-differences")));
            }
            case "hex-report" -> {
                VFile a = Vfs.resolve(arg(c, 1)), b = Vfs.resolve(arg(c, 2));
                byte[] x = a.readAll(), y = b.readAll();
                write(arg(c, 3), Report.hex(a.path(), b.path(), x, y, new ByteDiff(x, y, true)));
            }
            case "merge" -> {
                TextDoc[] d = new TextDoc[3];
                for (int i = 0; i < 3; i++) d[i] = arg(c, i + 1).isEmpty() ? null : TextIO.decode(Vfs.resolve(c.get(i + 1)).readAll(), null);
                Merge3.Auto a = Merge3.auto(d[1], d[0], d[2]);
                Vfs.writeBytes(Vfs.resolve(arg(c, 4)), TextIO.encode(a.output()));
                say("Fusión con " + a.conflicts() + " conflictos");
                errors += a.conflicts();
            }
            case "merge-folders" -> {
                VFile base = arg(c, 2).isEmpty() ? null : Vfs.resolveFolder(c.get(2)), l = Vfs.resolveFolder(arg(c, 1)), r = Vfs.resolveFolder(arg(c, 3)), o = Vfs.resolveFolder(arg(c, 4));
                job("Fusionar carpetas", t -> FolderMerge.execute(FolderMerge.scan(l, base, r, opt, t), o, t));
            }
            case "snapshot" -> { SnapshotFs.save(Vfs.resolveFolder(arg(c, 1)), new File(arg(c, 2)), c.contains("crc")); say("Instantánea guardada en " + c.get(2)); }
            case "copy-file" -> job("Copiar archivo", t -> { VFile d = Vfs.resolve(arg(c, 2)); Vfs.copyFile(Vfs.resolve(arg(c, 1)), d, t); d.flush(); t.ok(c.get(1)); });
            default -> throw new IllegalArgumentException("Comando desconocido: " + name);
        }
    }

    private void flush() throws IOException {
        Set<VFile> d = new LinkedHashSet<>();
        for (FolderNode n : selected) d.addAll(FileOps.containers(n));
        FileOps.flush(d);
    }

    private static boolean direction(String s) {
        if (s.equalsIgnoreCase("left->right")) return true;
        if (s.equalsIgnoreCase("right->left")) return false;
        throw new IllegalArgumentException("Use left->right o right->left");
    }

    private void select(FolderNode n, String what) {
        for (FolderNode c : n.children) {
            FolderNode.Status s = c.status;
            boolean ok = switch (what) {
                case "all" -> true;
                case "left" -> s == FolderNode.Status.LEFT;
                case "right" -> s == FolderNode.Status.RIGHT;
                case "newer.left" -> s == FolderNode.Status.LEFT_NEWER;
                case "newer.right" -> s == FolderNode.Status.RIGHT_NEWER;
                case "diff" -> s.different() && s != FolderNode.Status.LEFT && s != FolderNode.Status.RIGHT;
                case "same" -> s == FolderNode.Status.SAME || s == FolderNode.Status.SIMILAR;
                default -> throw new IllegalArgumentException("Selección desconocida: " + what);
            };
            // Orphan folders are handled as a whole; paired ones only through their files.
            boolean orphan = c.left == null || c.right == null;
            if (ok && (!c.dir || orphan)) selected.add(c);
            if (c.dir && !(ok && orphan)) select(c, what);
        }
    }
}
