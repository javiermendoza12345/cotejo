package app.cotejo.core;

import app.cotejo.vfs.VFile;
import app.cotejo.vfs.Vfs;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

/** Two- and three-way merge of folder trees into an output folder. */
public final class FolderMerge {
    public enum Action {
        SAME("Sin cambios"), LEFT("Tomar izquierda"), RIGHT("Tomar derecha"), MERGE("Fusionar texto"), CONFLICT("Conflicto"), DELETE("Eliminar"), SKIP("Omitir");
        public final String label;
        Action(String l) { label = l; }
    }

    public static final class Node {
        public String name, relative, error;
        public VFile left, base, right;
        public boolean dir;
        public Action action = Action.SAME;
        public final List<Node> children = new ArrayList<>();

        public void collect(List<Node> out) { for (Node c : children) { out.add(c); c.collect(out); } }
    }

    private FolderMerge() {}

    public static Node scan(VFile left, VFile base, VFile right, FolderOptions opt, Task t) throws IOException {
        Node n = new Node();
        n.dir = true;
        n.name = n.relative = "";
        n.left = left;
        n.base = base;
        n.right = right;
        fill(n, base != null, opt, t);
        return n;
    }

    private static void fill(Node n, boolean three, FolderOptions opt, Task t) throws IOException {
        TreeMap<String, Node> m = new TreeMap<>();
        VFile[] s = {n.left, n.base, n.right};
        for (int i = 0; i < 3; i++) {
            if (s[i] == null || !s[i].isDirectory()) continue;
            for (VFile f : s[i].list()) {
                String rel = n.relative.isEmpty() ? f.name() : n.relative + "/" + f.name();
                if (!opt.accepts(f, rel)) continue;
                Node c = m.computeIfAbsent((f.isDirectory() ? "0" : "1") + (opt.compareCase ? f.name() : f.name().toLowerCase()), k -> new Node());
                c.name = f.name();
                c.relative = rel;
                c.dir = f.isDirectory();
                if (i == 0) c.left = f; else if (i == 1) c.base = f; else c.right = f;
            }
        }
        for (Node c : m.values()) {
            t.step(c.relative);
            n.children.add(c);
            if (c.dir) fill(c, three, opt, t);
            else {
                try { c.action = decide(c, three); } catch (IOException e) { c.action = Action.CONFLICT; c.error = e.getMessage(); }
            }
        }
    }

    private static boolean same(VFile a, VFile b) throws IOException {
        if (a == null || b == null) return a == b;
        return a.size() == b.size() && FolderCompare.sameBytes(a, b);
    }

    private static Action decide(Node n, boolean three) throws IOException {
        if (same(n.left, n.right)) return n.left == null ? Action.DELETE : Action.SAME;
        if (!three) return n.left == null ? Action.RIGHT : n.right == null ? Action.LEFT : Action.CONFLICT;
        if (same(n.left, n.base)) return n.right == null ? Action.DELETE : Action.RIGHT;
        if (same(n.right, n.base)) return n.left == null ? Action.DELETE : Action.LEFT;
        if (n.left == null || n.right == null || n.base == null) return Action.CONFLICT;
        TextDoc[] d = docs(n);
        return d != null && Merge3.auto(d[1], d[0], d[2]).conflicts() == 0 ? Action.MERGE : Action.CONFLICT;
    }

    /** Left, base and right as text, or null when some of them is binary. */
    private static TextDoc[] docs(Node n) throws IOException {
        VFile[] s = {n.left, n.base, n.right};
        TextDoc[] r = new TextDoc[3];
        for (int i = 0; i < 3; i++) {
            if (s[i] == null) continue;
            byte[] b = s[i].readAll();
            if (TextIO.looksBinary(b)) return null;
            r[i] = TextIO.decode(b, null);
        }
        return r;
    }

    /** Writes the result. Conflicts are left out and counted as errors. */
    public static void execute(Node root, VFile output, Task t) throws IOException {
        output.mkdir();
        run(root, Vfs.resolveFolder(output.path()), t);
        output.flush();
    }

    private static void run(Node n, VFile out, Task t) throws IOException {
        for (Node c : n.children) {
            t.step(c.relative);
            try {
                VFile o = out.child(c.name);
                if (c.dir) {
                    List<Node> all = new ArrayList<>();
                    c.collect(all);
                    boolean gone = !all.isEmpty() && all.stream().allMatch(x -> x.dir || x.action == Action.DELETE);
                    if (gone && !o.exists()) continue;
                    if (!gone) o.mkdir();
                    o = out.child(c.name);
                    run(c, o, t);
                    if (gone && o.exists() && o.list().isEmpty()) o.delete();
                    continue;
                }
                switch (c.action) {
                    case SAME, LEFT -> put(c.left, o, c, t);
                    case RIGHT -> put(c.right, o, c, t);
                    case DELETE -> { if (o.exists()) { FileOps.remove(o); t.ok("Eliminar " + c.relative); } }
                    case MERGE -> {
                        TextDoc[] d = docs(c);
                        if (d == null) throw new IOException("No es texto");
                        Merge3.Auto a = Merge3.auto(d[1], d[0], d[2]);
                        if (a.conflicts() > 0) throw new IOException("Tiene " + a.conflicts() + " conflictos; ábralo para resolverlos");
                        Vfs.writeBytes(o, TextIO.encode(a.output()));
                        t.ok("Fusionar " + c.relative);
                    }
                    case CONFLICT -> throw new IOException("Conflicto sin resolver");
                    case SKIP -> t.ok("Omitir " + c.relative);
                }
            } catch (java.io.InterruptedIOException e) {
                throw e;
            } catch (IOException | RuntimeException e) {
                t.error(c.relative, e);
            }
        }
    }

    private static void put(VFile src, VFile dst, Node n, Task t) throws IOException {
        if (dst.path().equals(src.path()) || dst.exists() && same(src, dst)) return;
        Vfs.copyFile(src, dst, t);
        t.ok("Copiar " + n.relative);
    }
}
