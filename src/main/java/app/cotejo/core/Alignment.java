package app.cotejo.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Side-by-side alignment of two documents. Every row pairs a left and a right line, or a line and a gap (-1). */
public final class Alignment {
    public static final byte SAME = 0, MINOR = 1, DIFF = 2, LEFT = 3, RIGHT = 4, MINOR_LEFT = 5, MINOR_RIGHT = 6;

    public int[] left, right;
    public byte[] kind;
    public int rows;

    /** A run of rows that differ. */
    public record Section(int start, int end, boolean important) {}

    private Alignment(int cap) {
        left = new int[cap];
        right = new int[cap];
        kind = new byte[cap];
    }

    private void add(int l, int r, byte k) {
        if (rows == left.length) {
            int c = rows * 2 + 16;
            left = Arrays.copyOf(left, c);
            right = Arrays.copyOf(right, c);
            kind = Arrays.copyOf(kind, c);
        }
        left[rows] = l;
        right[rows] = r;
        kind[rows++] = k;
    }

    public static boolean important(byte k) { return k == DIFF || k == LEFT || k == RIGHT; }

    /**
     * @param manual  forced pairs {leftLine, rightLine}, in increasing order
     * @param ignored left/right line pairs the user marked as ignored; may be null
     */
    public static Alignment of(Analysis a, Analysis b, TextRules rules, List<int[]> manual) {
        Map<Object, Integer> ids = new HashMap<>();
        int[] ib = Diff.ids(b.keys, ids);
        int known = ids.size();
        int[] ia = new int[a.size()];
        for (int i = 0; i < ia.length; i++) {
            Integer id = ids.get(a.keys[i]);
            if (id == null || id >= known && a.replacedKeys != a.keys) {
                Integer rep = ids.get(a.replacedKeys[i]);
                if (rep != null) id = rep;
            }
            if (id == null) ids.put(a.keys[i], id = ids.size());
            ia[i] = id;
        }
        Alignment r = new Alignment(Math.max(a.size(), b.size()) + 16);
        int pl = 0, pr = 0;
        for (int[] m : manual) {
            if (m[0] < pl || m[1] < pr || m[0] >= ia.length || m[1] >= ib.length) continue;
            r.region(a, b, ia, ib, pl, m[0], pr, m[1], rules);
            r.pair(a, b, ia, ib, m[0], m[1]);
            pl = m[0] + 1;
            pr = m[1] + 1;
        }
        r.region(a, b, ia, ib, pl, ia.length, pr, ib.length, rules);
        return r;
    }

    private void pair(Analysis a, Analysis b, int[] ia, int[] ib, int l, int r) {
        add(l, r, ia[l] != ib[r] ? DIFF : a.text(l).equals(b.text(r)) ? SAME : MINOR);
    }

    private void leftOnly(Analysis a, int l) { add(l, -1, a.unimportant(l) ? MINOR_LEFT : LEFT); }
    private void rightOnly(Analysis b, int r) { add(-1, r, b.unimportant(r) ? MINOR_RIGHT : RIGHT); }

    private void region(Analysis a, Analysis b, int[] ia, int[] ib, int al, int ah, int bl, int bh, TextRules rules) {
        if (rules.alignMode == TextRules.ALIGN_NONE) {
            while (al < ah && bl < bh) pair(a, b, ia, ib, al++, bl++);
            while (al < ah) leftOnly(a, al++);
            while (bl < bh) rightOnly(b, bl++);
            return;
        }
        List<Diff.Block> blocks = Diff.diff(Arrays.copyOfRange(ia, al, ah), Arrays.copyOfRange(ib, bl, bh), rules.alignMode == TextRules.ALIGN_PATIENCE);
        int i = al, j = bl;
        for (Diff.Block k : blocks) {
            while (i < al + k.aStart()) pair(a, b, ia, ib, i++, j++);
            block(a, b, ia, ib, i, al + k.aEnd(), j, bl + k.bEnd(), rules);
            i = al + k.aEnd();
            j = bl + k.bEnd();
        }
        while (i < ah) pair(a, b, ia, ib, i++, j++);
    }

    private void block(Analysis a, Analysis b, int[] ia, int[] ib, int al, int ah, int bl, int bh, TextRules rules) {
        int n = ah - al, m = bh - bl;
        if (n == 0 || m == 0 || rules.neverAlignDifferences) {
            while (al < ah) leftOnly(a, al++);
            while (bl < bh) rightOnly(b, bl++);
            return;
        }
        if (!rules.alignSimilar || (long) n * m > 60_000) {
            while (al < ah && bl < bh) pair(a, b, ia, ib, al++, bl++);
            while (al < ah) leftOnly(a, al++);
            while (bl < bh) rightOnly(b, bl++);
            return;
        }
        // Maximize total similarity of the paired lines.
        float[][] best = new float[n + 1][m + 1];
        float[][] sim = new float[n][m];
        int[][] ga = new int[n][], gb = new int[m][];
        for (int i = 0; i < n; i++) ga[i] = grams(a.keys[al + i]);
        for (int j = 0; j < m; j++) gb[j] = grams(b.keys[bl + j]);
        for (int i = n - 1; i >= 0; i--) for (int j = m - 1; j >= 0; j--) {
            float s = similarity(ga[i], gb[j]);
            sim[i][j] = s;
            float v = Math.max(best[i + 1][j], best[i][j + 1]);
            if (s >= 0.4f) v = Math.max(v, best[i + 1][j + 1] + s);
            best[i][j] = v;
        }
        int i = 0, j = 0;
        while (i < n && j < m) {
            if (sim[i][j] >= 0.4f && best[i][j] == best[i + 1][j + 1] + sim[i][j]) { pair(a, b, ia, ib, al + i++, bl + j++); }
            else if (best[i][j] == best[i + 1][j]) leftOnly(a, al + i++);
            else rightOnly(b, bl + j++);
        }
        while (i < n) leftOnly(a, al + i++);
        while (j < m) rightOnly(b, bl + j++);
    }

    private static int[] grams(String s) {
        s = s.strip();
        if (s.length() > 400) s = s.substring(0, 400);
        if (s.length() < 2) return s.isEmpty() ? new int[0] : new int[] {s.charAt(0)};
        int[] g = new int[s.length() - 1];
        for (int i = 0; i < g.length; i++) g[i] = s.charAt(i) << 16 | s.charAt(i + 1);
        Arrays.sort(g);
        return g;
    }

    private static float similarity(int[] a, int[] b) {
        if (a.length == 0 || b.length == 0) return 0;
        int i = 0, j = 0, c = 0;
        while (i < a.length && j < b.length) {
            if (a[i] == b[j]) { c++; i++; j++; }
            else if (a[i] < b[j]) i++;
            else j++;
        }
        return 2f * c / (a.length + b.length);
    }

    /** Patches the rows after an edit so the view stays consistent until the next full comparison. */
    public void shift(boolean leftSide, int start, int oldCount, int newCount) {
        int[] s = leftSide ? left : right, o = leftSide ? right : left;
        int same = Math.min(oldCount, newCount), first = -1, insertAt = rows;
        for (int r = 0; r < rows; r++) if (s[r] >= start + same) { insertAt = r; break; }
        for (int r = 0; r < rows; r++) if (s[r] >= 0 && s[r] < start + same) first = r;
        if (newCount > oldCount) {
            insertAt = Math.min(insertAt, first + 1);
            int k = newCount - oldCount;
            for (int r = 0; r < rows; r++) if (s[r] >= start + same) s[r] += k;
            int[] nl = new int[rows + k], nr = new int[rows + k];
            byte[] nk = new byte[rows + k];
            for (int r = 0, w = 0; r <= rows; r++) {
                if (r == insertAt) for (int q = 0; q < k; q++, w++) {
                    int line = start + same + q;
                    nl[w] = leftSide ? line : -1;
                    nr[w] = leftSide ? -1 : line;
                    nk[w] = leftSide ? LEFT : RIGHT;
                }
                if (r < rows) { nl[w] = left[r]; nr[w] = right[r]; nk[w++] = kind[r]; }
            }
            left = nl;
            right = nr;
            kind = nk;
            rows += k;
        } else if (newCount < oldCount) {
            int k = oldCount - newCount, w = 0;
            for (int r = 0; r < rows; r++) {
                byte kd = kind[r];
                if (s[r] >= start + same && s[r] < start + oldCount) { s[r] = -1; kd = leftSide ? RIGHT : LEFT; }
                else if (s[r] >= start + oldCount) s[r] -= k;
                if (s[r] < 0 && o[r] < 0) continue;
                left[w] = left[r];
                right[w] = right[r];
                kind[w++] = kd;
            }
            rows = w;
        }
    }

    public List<Section> sections() {
        List<Section> r = new ArrayList<>();
        for (int i = 0; i < rows;) {
            if (kind[i] == SAME) { i++; continue; }
            int s = i;
            boolean imp = important(kind[i]);
            // A section never mixes important and unimportant rows.
            while (i < rows && kind[i] != SAME && important(kind[i]) == imp) i++;
            r.add(new Section(s, i, imp));
        }
        return r;
    }

    public int countImportant() {
        int c = 0;
        for (Section s : sections()) if (s.important) c++;
        return c;
    }

    /** First line of a side at or after the row (size of the doc if none). */
    public int lineAt(boolean leftSide, int row, int docSize) {
        int[] s = leftSide ? left : right;
        for (int r = row; r < rows; r++) if (s[r] >= 0) return s[r];
        return docSize;
    }
}
