package app.cotejo.core;

import java.util.ArrayList;
import java.util.List;

/** Differences inside a pair of lines. */
public final class LineDiff {
    public record Seg(int start, int end, boolean minor) {}
    public record Result(List<Seg> left, List<Seg> right) {}

    private LineDiff() {}

    public static Result of(String a, String b, boolean[] ma, boolean[] mb, TextRules rules) {
        List<int[]> ta = words(a), tb = words(b);
        String[] sa = texts(a, ta, rules.ignoreCase), sb = texts(b, tb, rules.ignoreCase);
        List<Seg> l = new ArrayList<>(), r = new ArrayList<>();
        for (Diff.Block k : Diff.diff(sa, sb, false)) {
            int as = k.aStart() < ta.size() ? ta.get(k.aStart())[0] : a.length(), ae = k.aEnd() > k.aStart() ? ta.get(k.aEnd() - 1)[1] : as;
            int bs = k.bStart() < tb.size() ? tb.get(k.bStart())[0] : b.length(), be = k.bEnd() > k.bStart() ? tb.get(k.bEnd() - 1)[1] : bs;
            boolean rep = replaced(a.substring(as, ae), b.substring(bs, be), rules);
            if (k.aEnd() - k.aStart() == 1 && k.bEnd() - k.bStart() == 1) {
                // Single word changed: narrow it to the characters that differ.
                while (as < ae && bs < be && a.charAt(as) == b.charAt(bs)) { as++; bs++; }
                while (as < ae && bs < be && a.charAt(ae - 1) == b.charAt(be - 1)) { ae--; be--; }
            }
            boolean minor = rep || all(ma, as, ae) && all(mb, bs, be);
            if (ae > as) l.add(new Seg(as, ae, minor));
            if (be > bs) r.add(new Seg(bs, be, minor));
        }
        return new Result(l, r);
    }

    private static boolean replaced(String a, String b, TextRules rules) {
        for (TextRules.Replacement r : rules.replacements)
            if (!r.from().isEmpty() && r.pattern().matcher(a).replaceAll(r.target()).equals(b)) return true;
        return false;
    }

    private static boolean all(boolean[] m, int s, int e) {
        for (int i = s; i < e; i++) if (i >= m.length || !m[i]) return false;
        return true;
    }

    private static List<int[]> words(String s) {
        List<int[]> r = new ArrayList<>();
        for (int i = 0; i < s.length();) {
            int e = i + 1;
            char c = s.charAt(i);
            if (Character.isLetterOrDigit(c)) while (e < s.length() && Character.isLetterOrDigit(s.charAt(e))) e++;
            else if (Character.isWhitespace(c)) while (e < s.length() && Character.isWhitespace(s.charAt(e))) e++;
            else if (Character.isHighSurrogate(c) && e < s.length()) e++;
            r.add(new int[] {i, e});
            i = e;
        }
        return r;
    }

    private static String[] texts(String s, List<int[]> t, boolean lower) {
        String[] r = new String[t.size()];
        for (int i = 0; i < r.length; i++) {
            r[i] = s.substring(t.get(i)[0], t.get(i)[1]);
            if (lower) r[i] = r[i].toLowerCase();
        }
        return r;
    }
}
