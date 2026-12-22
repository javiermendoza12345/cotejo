package app.cotejo.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Per-document lexical states and normalized comparison keys. */
public final class Analysis {
    public final int[] states;
    /** Line text without its unimportant parts. */
    public final String[] keys;
    /** Same after applying left-side replacements; same array as keys when there are none. */
    public final String[] replacedKeys;
    private final List<String> text;
    private final byte[] eol;
    private final Grammar grammar;
    private final TextRules rules;
    private final List<Pattern> regexes = new ArrayList<>();
    private final List<int[]> ranges;
    private final boolean[] header;
    private final boolean anyMask;

    public Analysis(TextDoc d, Grammar g, TextRules r, boolean left) {
        int n = d.size();
        grammar = g;
        rules = r;
        text = new ArrayList<>(n);
        eol = new byte[n];
        for (int i = 0; i < n; i++) { text.add(d.line(i)); eol[i] = d.eol(i); }
        for (String x : r.regexes) if (!x.isEmpty()) regexes.add(Pattern.compile(x));
        ranges = r.ranges();
        header = headers();
        states = new int[n];
        int st = 0;
        for (int i = 0; i < n; i++) { states[i] = st; st = g.scan(text.get(i), st, (a, b, t) -> {}); }
        anyMask = r.ignoreLeading || r.ignoreTrailing || r.ignoreEmbedded || r.ignoreComments || r.ignoreStrings || r.ignoreNumbers
                || !regexes.isEmpty() || !ranges.isEmpty() || header != null;
        keys = new String[n];
        for (int i = 0; i < n; i++) keys[i] = key(i, text.get(i));
        if (left && !r.replacements.isEmpty()) {
            replacedKeys = new String[n];
            List<Pattern> ps = new ArrayList<>();
            for (TextRules.Replacement x : r.replacements) ps.add(x.pattern());
            for (int i = 0; i < n; i++) {
                String s = text.get(i);
                for (int k = 0; k < ps.size(); k++) if (!r.replacements.get(k).from().isEmpty()) s = ps.get(k).matcher(s).replaceAll(r.replacements.get(k).target());
                replacedKeys[i] = s.equals(text.get(i)) ? keys[i] : key(i, s);
            }
        } else replacedKeys = keys;
    }

    private boolean[] headers() {
        if (rules.headerLines <= 0) return null;
        boolean[] h = new boolean[text.size()];
        int pos = 0;
        for (int i = 0; i < h.length; i++) {
            if (rules.pageLength > 0) pos = i % rules.pageLength;
            else if (text.get(i).indexOf('\f') >= 0) pos = 0;
            h[i] = pos++ < rules.headerLines;
        }
        return h;
    }

    public int size() { return keys.length; }
    public String text(int i) { return text.get(i); }

    /** True for lines without any important content. */
    public boolean unimportant(int i) {
        if (keys[i].isEmpty()) return !text.get(i).isBlank() || rules.ignoreBlankLines || i == keys.length - 1 && text.get(i).isEmpty();
        return false;
    }

    private String key(int i, String s) {
        String k = s;
        if (anyMask) {
            boolean[] m = mask(i, s);
            StringBuilder b = new StringBuilder(s.length());
            boolean gap = false;
            for (int c = 0; c < s.length(); c++) {
                if (m[c]) { gap = Character.isWhitespace(s.charAt(c)); continue; }
                // Collapsed embedded whitespace still separates words.
                if (gap && b.length() > 0 && rules.ignoreEmbedded) b.append(' ');
                gap = false;
                b.append(s.charAt(c));
            }
            k = b.toString();
            if (rules.ignoreTrailing && (rules.ignoreComments || !regexes.isEmpty())) k = k.stripTrailing();
        }
        if (rules.ignoreCase) k = k.toLowerCase();
        if (!rules.ignoreEol && eol[i] != TextDoc.NONE) k += "\u0000" + eol[i];
        return k;
    }

    public boolean[] mask(int i) { return mask(i, text.get(i)); }

    /** Marks the characters of a line that are unimportant under the current rules. */
    private boolean[] mask(int i, String s) {
        int n = s.length();
        boolean[] m = new boolean[n];
        if (!anyMask) return m;
        if (header != null && header[i]) { Arrays.fill(m, true); return m; }
        int a = 0, z = n;
        while (a < n && Character.isWhitespace(s.charAt(a))) a++;
        while (z > a && Character.isWhitespace(s.charAt(z - 1))) z--;
        if (rules.ignoreLeading) Arrays.fill(m, 0, a, true);
        if (rules.ignoreTrailing) Arrays.fill(m, z, n, true);
        if (rules.ignoreEmbedded) for (int c = a; c < z; c++) if (Character.isWhitespace(s.charAt(c))) m[c] = true;
        if (rules.ignoreComments || rules.ignoreStrings || rules.ignoreNumbers) {
            grammar.scan(s, states[i], (b, e, t) -> {
                if (t == Grammar.COMMENT && rules.ignoreComments || t == Grammar.STRING && rules.ignoreStrings || t == Grammar.NUMBER && rules.ignoreNumbers)
                    Arrays.fill(m, b, Math.min(e, n), true);
            });
        }
        for (Pattern p : regexes) {
            Matcher x = p.matcher(s);
            while (x.find()) Arrays.fill(m, x.start(), x.end(), true);
        }
        for (int[] r : ranges) if (r[0] < n) Arrays.fill(m, Math.max(0, r[0]), Math.min(n, r[1]), true);
        return m;
    }
}
