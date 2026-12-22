package app.cotejo.core;

import app.cotejo.vfs.SnapshotFs;
import app.cotejo.vfs.VFile;
import app.cotejo.vfs.Vfs;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/** Multithreaded folder comparison. The tree can be read while it is being built. */
public final class FolderCompare {
    private static final ExecutorService POOL = Executors.newFixedThreadPool(Math.max(4, Math.min(8, Runtime.getRuntime().availableProcessors())), r -> {
        Thread t = new Thread(r, "folder-compare");
        t.setDaemon(true);
        return t;
    });

    public final FolderNode root;
    private final FolderOptions opt;
    private final List<Grammar> grammars;
    private final AtomicInteger pending = new AtomicInteger();
    public final AtomicInteger files = new AtomicInteger();
    private volatile boolean cancelled;
    private Runnable done = () -> {};

    public FolderCompare(VFile left, VFile right, FolderOptions opt, List<Grammar> grammars) {
        root = new FolderNode(null, "", left, right, true);
        root.expanded = true;
        this.opt = opt;
        this.grammars = grammars;
    }

    /** Starts the comparison; {@code done} runs in a worker thread when everything finished. */
    public void start(Runnable done) { this.done = done; submit(() -> scan(root)); }

    public void runAndWait() {
        CountDownLatch l = new CountDownLatch(1);
        start(l::countDown);
        try { l.await(); } catch (InterruptedException e) { cancel(); Thread.currentThread().interrupt(); }
    }

    public void cancel() { cancelled = true; }
    public boolean cancelled() { return cancelled; }

    private void submit(Runnable r) {
        pending.incrementAndGet();
        POOL.execute(() -> {
            try { if (!cancelled) r.run(); }
            finally {
                if (pending.decrementAndGet() == 0) {
                    root.aggregate();
                    done.run();
                }
            }
        });
    }

    private void scan(FolderNode n) {
        try {
            if (opt.flatten && n == root) {
                List<VFile> l = new ArrayList<>(), r = new ArrayList<>();
                collect(n.leftDir, "", l);
                collect(n.rightDir, "", r);
                n.children = pair(n, l, r);
            } else {
                List<VFile> l = list(n.leftDir, n), r = list(n.rightDir, n);
                n.children = pair(n, l, r);
            }
        } catch (IOException | RuntimeException e) {
            n.error = message(e);
            n.status = FolderNode.Status.ERROR;
            return;
        }
        for (FolderNode c : n.children) {
            if (c.dir) submit(() -> scan(c));
            else submit(() -> compare(c));
        }
    }

    static String message(Throwable e) { return e instanceof java.nio.file.AccessDeniedException ? "Acceso denegado: " + e.getMessage() : e.getMessage() == null ? e.toString() : e.getMessage(); }

    private List<VFile> list(VFile d, FolderNode n) throws IOException {
        List<VFile> r = new ArrayList<>();
        if (d == null) return r;
        if (!d.exists()) throw new IOException("No existe la carpeta " + d.path());
        String rel = n.relative();
        for (VFile f : d.list()) if (opt.accepts(f, rel.isEmpty() ? f.name() : rel + "/" + f.name()) && contains(f)) r.add(f);
        return r;
    }

    private void collect(VFile d, String rel, List<VFile> out) throws IOException {
        if (cancelled) return;
        if (!d.exists()) throw new IOException("No existe la carpeta " + d.path());
        for (VFile f : d.list()) {
            String p = rel.isEmpty() ? f.name() : rel + "/" + f.name();
            if (!opt.accepts(f, p)) continue;
            if (f.isDirectory()) collect(f, p, out); else if (contains(f)) out.add(f);
        }
    }

    private boolean contains(VFile f) throws IOException {
        if (opt.containsText.isEmpty() || f.isDirectory()) return true;
        if (!f.hasContent()) return false;
        return TextIO.decode(f.readAll(), null).text().toLowerCase().contains(opt.containsText.toLowerCase());
    }

    private String key(String name) {
        if (opt.normalizeUnicode) name = Normalizer.normalize(name, Normalizer.Form.NFC);
        return opt.compareCase ? name : name.toLowerCase();
    }

    private String translated(String name) {
        for (String l : opt.overrides.split("\\n")) {
            int i = l.indexOf("=>");
            if (i <= 0) continue;
            String t = Masks.translate(l.substring(0, i), l.substring(i + 2), name);
            if (t != null) return t;
        }
        return name;
    }

    private List<FolderNode> pair(FolderNode parent, List<VFile> l, List<VFile> r) {
        Map<String, VFile> right = new LinkedHashMap<>();
        List<FolderNode> out = new ArrayList<>();
        for (VFile f : r) {
            // Names that only differ in case can coexist; keep all of them.
            String k = key(f.name());
            while (right.containsKey(k)) k += "\0";
            right.put(k, f);
        }
        List<VFile> alone = new ArrayList<>();
        for (VFile f : l) {
            String k = key(translated(f.name()));
            VFile g = right.get(k);
            for (String q = k + "\0"; g != null && !g.name().equals(f.name()) && right.containsKey(q); q += "\0") if (right.get(q).name().equals(f.name())) { k = q; g = right.get(q); }
            if (g != null && kind(f) == kind(g)) { right.remove(k); out.add(node(parent, f, g)); } else alone.add(f);
        }
        Map<String, String> stems = new HashMap<>();
        if (opt.alignExtensions) for (Map.Entry<String, VFile> e : right.entrySet()) if (!e.getValue().isDirectory()) stems.putIfAbsent(stem(e.getKey()), e.getKey());
        for (VFile f : alone) {
            String k = f.isDirectory() ? null : stems.remove(stem(key(f.name())));
            out.add(node(parent, f, k == null ? null : right.remove(k)));
        }
        for (VFile g : right.values()) out.add(node(parent, null, g));
        out.sort(Comparator.comparing((FolderNode n) -> !n.dir).thenComparing(n -> n.name, String.CASE_INSENSITIVE_ORDER));
        return out;
    }

    private static String stem(String n) { int d = n.lastIndexOf('.'); return d <= 0 ? n : n.substring(0, d); }

    private boolean kind(VFile f) { return f.isDirectory() || opt.archivesAsFolders && archive(f); }

    /** Single compressed files such as x.log.gz are compared as files. */
    private static boolean archive(VFile f) { return Vfs.isArchive(f.name()) && f.size() > 0 && f.hasContent() && !(f.name().matches("(?i).*\\.(gz|bz2|xz)") && !f.name().matches("(?i).*\\.tar\\.\\w+")); }

    private FolderNode node(FolderNode parent, VFile l, VFile r) {
        VFile any = l != null ? l : r;
        boolean dir = any.isDirectory(), arc = !dir && !opt.flatten && kind(any);
        if (arc) {
            try {
                VFile ld = l == null ? null : l.isDirectory() ? l : Vfs.openArchive(l), rd = r == null ? null : r.isDirectory() ? r : Vfs.openArchive(r);
                FolderNode n = new FolderNode(parent, any.name(), l, r, true);
                n.leftDir = ld;
                n.rightDir = rd;
                return n;
            } catch (IOException | RuntimeException damaged) {
                // Not really an archive: compare it as a plain file.
            }
        }
        return new FolderNode(parent, any.name(), l, r, dir);
    }

    private void compare(FolderNode n) {
        files.incrementAndGet();
        try {
            n.status = status(n.left, n.right, n);
        } catch (IOException | RuntimeException e) {
            n.error = message(e);
            n.status = FolderNode.Status.ERROR;
        }
    }

    private FolderNode.Status status(VFile a, VFile b, FolderNode n) throws IOException {
        if (a == null) return FolderNode.Status.RIGHT;
        if (b == null) return FolderNode.Status.LEFT;
        boolean time = opt.compareTime && !sameTime(a.modified(), b.modified());
        FolderNode.Status newer = !time ? FolderNode.Status.DIFF : a.modified() > b.modified() ? FolderNode.Status.LEFT_NEWER : FolderNode.Status.RIGHT_NEWER;
        if (opt.compareCase && !a.name().equals(b.name()) && a.name().equalsIgnoreCase(b.name())) return newer;
        if (opt.compareAttributes && !a.attributes().equals(b.attributes())) return newer;
        if (opt.compareVersion && a.name().matches("(?i).*\\.(exe|dll|ocx|sys)") && a.hasContent() && b.hasContent())
            return PeVersion.read(a.readAll()).equals(PeVersion.read(b.readAll())) ? FolderNode.Status.SAME : newer;
        if (opt.content != FolderOptions.Content.NONE) {
            int c = content(a, b, opt, grammars);
            n.contentChecked = c != UNKNOWN;
            if (c != UNKNOWN) return c == EQUAL ? FolderNode.Status.SAME : c == SIMILAR ? FolderNode.Status.SIMILAR : newer;
        }
        return time || opt.compareSize && a.size() != b.size() ? newer : FolderNode.Status.SAME;
    }

    private boolean sameTime(long a, long b) {
        if (a == 0 || b == 0) return true;
        long d = Math.abs(a - b), tol = opt.timeTolerance * 1000L;
        return d <= tol || opt.ignoreDst && Math.abs(d - 3_600_000) <= tol;
    }

    public static final int EQUAL = 0, SIMILAR = 1, DIFFERENT = 2, UNKNOWN = 3;

    /** Compares content with the method chosen in the options. */
    public static int content(VFile a, VFile b, FolderOptions opt, List<Grammar> grammars) throws IOException {
        if (!a.hasContent() || !b.hasContent()) {
            // Snapshots can still be compared when they stored checksums.
            long x = a.hasContent() ? -1 : a.crc(), y = b.hasContent() ? -1 : b.crc();
            if (x < 0 && !a.hasContent() || y < 0 && !b.hasContent()) return UNKNOWN;
            return (a.hasContent() ? SnapshotFs.crcOf(a) : x) == (b.hasContent() ? SnapshotFs.crcOf(b) : y) ? EQUAL : DIFFERENT;
        }
        if (opt.content == FolderOptions.Content.RULES) return byRules(a, b, opt.rules, grammars);
        if (a.size() != b.size()) return DIFFERENT;
        if (opt.content == FolderOptions.Content.CRC) {
            long x = a.crc() >= 0 ? a.crc() : SnapshotFs.crcOf(a), y = b.crc() >= 0 ? b.crc() : SnapshotFs.crcOf(b);
            return x == y ? EQUAL : DIFFERENT;
        }
        return sameBytes(a, b) ? EQUAL : DIFFERENT;
    }

    public static boolean sameBytes(VFile a, VFile b) throws IOException {
        try (InputStream x = new BufferedInputStream(a.read()); InputStream y = new BufferedInputStream(b.read())) {
            byte[] p = new byte[1 << 16], q = new byte[1 << 16];
            while (true) {
                int n = x.readNBytes(p, 0, p.length), m = y.readNBytes(q, 0, q.length);
                if (n != m || !Arrays.equals(p, 0, n, q, 0, m)) return false;
                if (n < p.length) return true;
            }
        }
    }

    private static int byRules(VFile a, VFile b, TextRules rules, List<Grammar> grammars) throws IOException {
        byte[] x = a.readAll(), y = b.readAll();
        if (Arrays.equals(x, y)) return EQUAL;
        Grammar g = Grammar.forFile(a.name(), grammars), h = Grammar.forFile(b.name(), grammars);
        boolean conv = Masks.matches(Converters.MASKS, a.name()) || !g.converter.isBlank();
        if (!conv && (TextIO.looksBinary(x) || TextIO.looksBinary(y))) return DIFFERENT;
        Analysis l = new Analysis(Converters.toDoc(a.name(), x, g, null), g, rules, true), r = new Analysis(Converters.toDoc(b.name(), y, h, null), h, rules, false);
        Alignment al = Alignment.of(l, r, rules, List.of());
        for (int i = 0; i < al.rows; i++) if (Alignment.important(al.kind[i])) return DIFFERENT;
        return SIMILAR;
    }
}
