package app.cotejo.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Sequence comparison: linear-space Myers with a cost limit, optionally anchored on unique items (patience). */
public final class Diff {
    /** A changed region: a[aStart,aEnd) was replaced by b[bStart,bEnd). */
    public record Block(int aStart, int aEnd, int bStart, int bEnd) {}

    private final int[] a, b;
    private final boolean[] ca, cb;
    private int[] fd, bd;
    private int off;
    private final int limit;

    private Diff(int[] a, int[] b) {
        this.a = a;
        this.b = b;
        ca = new boolean[a.length];
        cb = new boolean[b.length];
        limit = Math.max(512, (int) Math.sqrt(a.length + (double) b.length) * 2);
    }

    public static List<Block> diff(int[] a, int[] b) { return diff(a, b, false); }

    public static List<Block> diff(int[] a, int[] b, boolean patience) {
        Diff d = new Diff(a, b);
        d.run(patience);
        return d.blocks();
    }

    /** Diffs two arrays of objects by equality. */
    public static List<Block> diff(Object[] a, Object[] b, boolean patience) {
        Map<Object, Integer> ids = new HashMap<>();
        return diff(ids(a, ids), ids(b, ids), patience);
    }

    public static int[] ids(Object[] v, Map<Object, Integer> ids) {
        int[] r = new int[v.length];
        for (int i = 0; i < v.length; i++) {
            Integer id = ids.get(v[i]);
            if (id == null) ids.put(v[i], id = ids.size());
            r[i] = id;
        }
        return r;
    }

    private List<Block> blocks() {
        List<Block> r = new ArrayList<>();
        int i = 0, j = 0;
        while (i < a.length || j < b.length) {
            int si = i, sj = j;
            while (i < a.length && ca[i]) i++;
            while (j < b.length && cb[j]) j++;
            if (i > si || j > sj) r.add(new Block(si, i, sj, j));
            else { i++; j++; }
        }
        return r;
    }

    private void run(boolean patience) {
        ArrayDeque<int[]> stack = new ArrayDeque<>();
        stack.push(new int[] {0, a.length, 0, b.length, patience ? 1 : 0});
        while (!stack.isEmpty()) {
            int[] t = stack.pop();
            int al = t[0], ah = t[1], bl = t[2], bh = t[3];
            while (al < ah && bl < bh && a[al] == b[bl]) { al++; bl++; }
            while (al < ah && bl < bh && a[ah - 1] == b[bh - 1]) { ah--; bh--; }
            if (al == ah) { Arrays.fill(cb, bl, bh, true); continue; }
            if (bl == bh) { Arrays.fill(ca, al, ah, true); continue; }
            if (t[4] == 1) {
                List<int[]> anchors = anchors(al, ah, bl, bh);
                if (!anchors.isEmpty()) {
                    int pa = al, pb = bl;
                    for (int[] an : anchors) {
                        stack.push(new int[] {pa, an[0], pb, an[1], 1});
                        pa = an[0] + 1;
                        pb = an[1] + 1;
                    }
                    stack.push(new int[] {pa, ah, pb, bh, 1});
                    continue;
                }
            }
            if (fd == null) {
                fd = new int[a.length + b.length + 5];
                bd = new int[a.length + b.length + 5];
                off = b.length + 2;
            }
            long mid = middle(al, ah, bl, bh);
            int x = (int) (mid >> 32), y = (int) mid;
            stack.push(new int[] {al, x, bl, y, 0});
            stack.push(new int[] {x, ah, y, bh, 0});
        }
    }

    /** Items that appear exactly once on both sides, reduced to the longest increasing run. */
    private List<int[]> anchors(int al, int ah, int bl, int bh) {
        Map<Integer, int[]> m = new HashMap<>();
        for (int i = al; i < ah; i++) {
            int[] e = m.computeIfAbsent(a[i], k -> new int[4]);
            e[0]++;
            e[1] = i;
        }
        for (int i = bl; i < bh; i++) {
            int[] e = m.get(b[i]);
            if (e != null) { e[2]++; e[3] = i; }
        }
        List<int[]> c = new ArrayList<>();
        for (int i = al; i < ah; i++) {
            int[] e = m.get(a[i]);
            if (e[0] == 1 && e[2] == 1) c.add(new int[] {i, e[3]});
        }
        int n = c.size();
        int[] tails = new int[n], prev = new int[n];
        int len = 0;
        for (int i = 0; i < n; i++) {
            int lo = 0, hi = len;
            while (lo < hi) {
                int md = (lo + hi) >>> 1;
                if (c.get(tails[md])[1] < c.get(i)[1]) lo = md + 1; else hi = md;
            }
            prev[i] = lo > 0 ? tails[lo - 1] : -1;
            tails[lo] = i;
            if (lo == len) len++;
        }
        int[][] r = new int[len][];
        for (int k = len > 0 ? tails[len - 1] : -1, i = len - 1; k >= 0; k = prev[k]) r[i--] = c.get(k);
        return Arrays.asList(r);
    }

    private long middle(int xoff, int xlim, int yoff, int ylim) {
        final int[] f = fd, g = bd;
        final int o = off;
        int dmin = xoff - ylim, dmax = xlim - yoff;
        int fmid = xoff - yoff, bmid = xlim - ylim;
        int fmin = fmid, fmax = fmid, bmin = bmid, bmax = bmid;
        boolean odd = ((fmid - bmid) & 1) != 0;
        f[o + fmid] = xoff;
        g[o + bmid] = xlim;
        for (int c = 1;; c++) {
            if (fmin > dmin) f[o + --fmin - 1] = -1; else ++fmin;
            if (fmax < dmax) f[o + ++fmax + 1] = -1; else --fmax;
            for (int d = fmax; d >= fmin; d -= 2) {
                int lo = f[o + d - 1], hi = f[o + d + 1];
                int x = lo < hi ? hi : lo + 1, y = x - d;
                while (x < xlim && y < ylim && a[x] == b[y]) { x++; y++; }
                f[o + d] = x;
                if (odd && bmin <= d && d <= bmax && g[o + d] <= x) return pack(x, y);
            }
            if (bmin > dmin) g[o + --bmin - 1] = Integer.MAX_VALUE; else ++bmin;
            if (bmax < dmax) g[o + ++bmax + 1] = Integer.MAX_VALUE; else --bmax;
            for (int d = bmax; d >= bmin; d -= 2) {
                int lo = g[o + d - 1], hi = g[o + d + 1];
                int x = lo < hi ? lo : hi - 1, y = x - d;
                while (xoff < x && yoff < y && a[x - 1] == b[y - 1]) { x--; y--; }
                g[o + d] = x;
                if (!odd && fmin <= d && d <= fmax && x <= f[o + d]) return pack(x, y);
            }
            if (c >= limit) {
                // Too expensive: split at the furthest reaching point found so far.
                int fbest = -1, fx = 0, bbest = Integer.MAX_VALUE, bx = 0;
                for (int d = fmax; d >= fmin; d -= 2) {
                    int x = Math.min(f[o + d], xlim), y = x - d;
                    if (ylim < y) { x = ylim + d; y = ylim; }
                    if (fbest < x + y) { fbest = x + y; fx = x; }
                }
                for (int d = bmax; d >= bmin; d -= 2) {
                    int x = Math.max(xoff, g[o + d]), y = x - d;
                    if (y < yoff) { x = yoff + d; y = yoff; }
                    if (x + y < bbest) { bbest = x + y; bx = x; }
                }
                return (xlim + ylim) - bbest < fbest - (xoff + yoff) ? pack(fx, fbest - fx) : pack(bx, bbest - bx);
            }
        }
    }

    private static long pack(int x, int y) { return ((long) x << 32) | (y & 0xffffffffL); }
}
