package app.cotejo.core;

import app.cotejo.vfs.LocalFile;
import app.cotejo.vfs.VFile;
import app.cotejo.vfs.Vfs;
import java.awt.Desktop;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Operations over the nodes of a folder comparison. Files hidden by filters are never touched. */
public final class FileOps {
    public enum Sync { UPDATE_RIGHT, UPDATE_LEFT, UPDATE_BOTH, MIRROR_RIGHT, MIRROR_LEFT }
    public enum Kind { COPY_RIGHT, COPY_LEFT, DELETE_LEFT, DELETE_RIGHT }
    public record Action(Kind kind, FolderNode node) {}

    public static volatile boolean useTrash = true;

    private FileOps() {}

    private interface Step { void run() throws IOException; }

    /** Runs one step; errors are recorded and the task continues. */
    private static void attempt(Task t, String what, Step s) throws InterruptedIOException {
        try {
            t.step(what);
            s.run();
            t.ok(what);
        } catch (InterruptedIOException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            t.error(what, e);
        }
    }

    /** Folder that corresponds to a node on a side, created if it is missing. */
    public static VFile ensureDir(FolderNode n, boolean left) throws IOException {
        VFile d = n.dirSide(left);
        if (d != null && d.exists() && d.isDirectory()) return d;
        if (n.parent == null) { d.mkdir(); return Vfs.resolveFolder(d.path()); }
        VFile p = ensureDir(n.parent, left), c = p.child(n.name);
        c.mkdir();
        c = p.child(n.name);
        if (left) n.left = n.leftDir = c; else n.right = n.rightDir = c;
        return c;
    }

    public static void copy(FolderNode n, boolean toRight, Task t) throws InterruptedIOException {
        if (n.ignored) return;
        VFile src = n.side(toRight);
        if (src == null) return;
        if (n.dir && !n.archive(toRight)) {
            if (n.side(!toRight) == null || !n.dirSide(!toRight).exists()) attempt(t, "Crear " + n.relative(), () -> ensureDir(n, !toRight));
            for (FolderNode c : n.children) copy(c, toRight, t);
            return;
        }
        attempt(t, "Copiar " + n.relative() + (toRight ? " →" : " ←"), () -> {
            VFile dst = n.side(!toRight);
            // Refresh the target: it may have changed since the comparison.
            VFile dir = dst != null ? dst.parent() : ensureDir(n.parent, !toRight);
            dst = dir.child(dst != null ? dst.name() : n.name);
            Vfs.copyFile(src, dst, t);
            VFile now = dir.child(dst.name());
            if (toRight) n.right = now; else n.left = now;
        });
    }

    public static void delete(FolderNode n, boolean left, Task t) throws InterruptedIOException {
        VFile f = n.side(left);
        if (f == null || n.ignored) return;
        if (n.dir && !n.archive(left) && !f.isLink()) {
            for (FolderNode c : n.children) delete(c, left, t);
            attempt(t, "Eliminar carpeta " + n.relative(), () -> {
                // Filtered content stays, and so does its folder.
                if (f.list().isEmpty()) f.delete();
            });
        } else attempt(t, "Eliminar " + n.relative(), () -> remove(f));
        if (left) n.left = null; else n.right = null;
    }

    /** Deletes to the recycle bin when possible. */
    public static void remove(VFile f) throws IOException {
        if (useTrash && f.local() != null && !f.isLink() && Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.MOVE_TO_TRASH)) {
            if (Desktop.getDesktop().moveToTrash(f.local())) return;
            throw new IOException("No se pudo enviar a la papelera " + f.path());
        }
        f.delete();
    }

    /** Copies nodes to any other folder, keeping their relative path if requested. */
    public static void copyTo(FolderNode n, boolean left, VFile target, boolean keepPath, Task t) throws IOException {
        VFile src = n.side(left);
        if (src == null || n.ignored) return;
        VFile dir = target;
        if (keepPath && n.parent != null && n.parent.parent != null) {
            for (String s : n.parent.relative().split("/")) dir = dir.child(s);
            dir.mkdir();
            dir = Vfs.resolve(dir.path());
        }
        tree(n, left, dir, t);
    }

    private static void tree(FolderNode n, boolean left, VFile dir, Task t) throws IOException {
        VFile src = n.side(left);
        if (src == null || n.ignored) return;
        VFile dst = dir.child(src.name());
        if (n.dir && !n.archive(left)) {
            dst.mkdir();
            VFile d = dir.child(src.name());
            for (FolderNode c : n.children) tree(c, left, d, t);
        } else attempt(t, "Copiar " + n.relative(), () -> Vfs.copyFile(src, dst, t));
    }

    /** Copies a whole tree of any storage. */
    public static void copyAll(VFile src, VFile dst, Task t) throws IOException {
        if (src.isDirectory()) {
            dst.mkdir();
            for (VFile c : src.list()) copyAll(c, dst.child(c.name()), t);
        } else attempt(t, "Copiar " + src.name(), () -> Vfs.copyFile(src, dst, t));
    }

    public static List<Action> plan(FolderNode root, Sync mode) {
        List<Action> r = new ArrayList<>();
        for (FolderNode c : root.children) plan(c, mode, r);
        return r;
    }

    private static void plan(FolderNode n, Sync m, List<Action> out) {
        if (n.ignored || n.status == FolderNode.Status.ERROR || n.status == FolderNode.Status.PENDING) return;
        boolean toRight = m == Sync.UPDATE_RIGHT || m == Sync.UPDATE_BOTH || m == Sync.MIRROR_RIGHT, toLeft = m == Sync.UPDATE_LEFT || m == Sync.UPDATE_BOTH || m == Sync.MIRROR_LEFT;
        boolean mirror = m == Sync.MIRROR_LEFT || m == Sync.MIRROR_RIGHT;
        if (n.right == null) {
            if (toRight) out.add(new Action(Kind.COPY_RIGHT, n));
            else if (mirror) out.add(new Action(Kind.DELETE_LEFT, n));
            return;
        }
        if (n.left == null) {
            if (toLeft) out.add(new Action(Kind.COPY_LEFT, n));
            else if (mirror) out.add(new Action(Kind.DELETE_RIGHT, n));
            return;
        }
        if (n.dir) { for (FolderNode c : n.children) plan(c, m, out); return; }
        if (!n.status.different()) return;
        if (mirror) out.add(new Action(toRight ? Kind.COPY_RIGHT : Kind.COPY_LEFT, n));
        else if (n.status == FolderNode.Status.LEFT_NEWER && toRight) out.add(new Action(Kind.COPY_RIGHT, n));
        else if (n.status == FolderNode.Status.RIGHT_NEWER && toLeft) out.add(new Action(Kind.COPY_LEFT, n));
    }

    public static void execute(List<Action> plan, Task t) throws IOException {
        Set<VFile> roots = new LinkedHashSet<>();
        for (Action a : plan) {
            switch (a.kind) {
                case COPY_RIGHT -> copy(a.node, true, t);
                case COPY_LEFT -> copy(a.node, false, t);
                case DELETE_LEFT -> delete(a.node, true, t);
                case DELETE_RIGHT -> delete(a.node, false, t);
            }
            roots.addAll(containers(a.node));
        }
        flush(roots);
    }

    /** Folders whose storage may need to save pending changes, innermost first. */
    public static List<VFile> containers(FolderNode n) {
        List<VFile> r = new ArrayList<>();
        for (FolderNode p = n; p != null; p = p.parent) for (boolean l : new boolean[] {true, false}) {
            VFile d = p.dirSide(l);
            if (d != null && !(d instanceof LocalFile)) r.add(d);
        }
        return r;
    }

    public static void flush(Iterable<VFile> dirs) throws IOException { for (VFile f : dirs) f.flush(); }
}
