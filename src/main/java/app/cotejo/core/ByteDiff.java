package app.cotejo.core;

import java.util.ArrayList;
import java.util.List;

/** Aligned comparison of byte arrays, expressed as runs in a shared address space. */
public final class ByteDiff {
    /** Run of {@code len} positions; a side start of -1 is a gap. */
    public record Run(long at, int left, int right, int len, boolean same) {}

    public final List<Run> runs = new ArrayList<>();
    public long length;
    public int differences;

    private static final int ALIGN_LIMIT = 4 << 20;

    public ByteDiff(byte[] a, byte[] b, boolean align) {
        if (!align || (long) a.length + b.length > ALIGN_LIMIT) {
            int n = Math.min(a.length, b.length);
            plain(a, b, 0, 0, n);
            tail(a.length, b.length, n, n);
        } else {
            int[] x = new int[a.length], y = new int[b.length];
            for (int i = 0; i < x.length; i++) x[i] = a[i];
            for (int i = 0; i < y.length; i++) y[i] = b[i];
            int i = 0, j = 0;
            for (Diff.Block k : coalesce(Diff.diff(x, y))) {
                add(i, j, k.aStart() - i, true);
                int c = Math.min(k.aEnd() - k.aStart(), k.bEnd() - k.bStart());
                plain(a, b, k.aStart(), k.bStart(), c);
                tail(k.aEnd(), k.bEnd(), k.aStart() + c, k.bStart() + c);
                i = k.aEnd();
                j = k.bEnd();
            }
            add(i, j, a.length - i, true);
        }
        boolean prev = true;
        for (Run r : runs) { if (!r.same && prev) differences++; prev = r.same; }
    }

    /** Joins blocks separated by tiny coincidences, which are noise in binary data. */
    private static List<Diff.Block> coalesce(List<Diff.Block> in) {
        List<Diff.Block> r = new ArrayList<>();
        for (Diff.Block k : in) {
            Diff.Block p = r.isEmpty() ? null : r.get(r.size() - 1);
            if (p != null && k.aStart() - p.aEnd() < 4) r.set(r.size() - 1, new Diff.Block(p.aStart(), k.aEnd(), p.bStart(), k.bEnd()));
            else r.add(k);
        }
        return r;
    }

    private void plain(byte[] a, byte[] b, int i, int j, int n) {
        int s = 0;
        while (s < n) {
            boolean same = a[i + s] == b[j + s];
            int e = s + 1;
            while (e < n && (a[i + e] == b[j + e]) == same) e++;
            add(i + s, j + s, e - s, same);
            s = e;
        }
    }

    private void tail(int ae, int be, int i, int j) {
        if (ae > i) add(i, -1, ae - i, false);
        if (be > j) add(-1, j, be - j, false);
    }

    private void add(int l, int r, int len, boolean same) {
        if (len <= 0) return;
        runs.add(new Run(length, l, r, len, same));
        length += len;
    }

    public int indexAt(long pos) {
        int lo = 0, hi = runs.size() - 1;
        while (lo <= hi) {
            int m = (lo + hi) >>> 1;
            Run r = runs.get(m);
            if (pos < r.at) hi = m - 1;
            else if (pos >= r.at + r.len) lo = m + 1;
            else return m;
        }
        return -1;
    }

    /** Shared position of a byte of one side. */
    public long positionOf(boolean left, int offset) {
        for (Run r : runs) {
            int s = left ? r.left : r.right;
            if (s >= 0 && offset >= s && offset < s + r.len) return r.at + offset - s;
        }
        return length;
    }
}
