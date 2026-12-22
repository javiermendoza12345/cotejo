package app.cotejo.core;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads unified, context and normal patches, and writes unified ones. */
public final class Patch {
    /** Both sides of one file in a patch, reduced to the hunks it contains. */
    public record FilePatch(String leftName, String rightName, String left, String right) {}

    private static final Pattern UNI = Pattern.compile("^@@ -(\\d+)(?:,(\\d+))? \\+(\\d+)(?:,(\\d+))? @@.*");
    private static final Pattern NORMAL = Pattern.compile("^(\\d+)(?:,(\\d+))?([acd])(\\d+)(?:,(\\d+))?$");

    private Patch() {}

    public static List<FilePatch> parse(String text) {
        String[] l = text.split("\\r?\\n", -1);
        List<FilePatch> out = new ArrayList<>();
        StringBuilder a = new StringBuilder(), b = new StringBuilder();
        String na = "original", nb = "modificado";
        int i = 0;
        while (i < l.length) {
            String s = l[i];
            boolean uniHead = s.startsWith("--- ") && i + 1 < l.length && l[i + 1].startsWith("+++ ");
            boolean ctxHead = s.startsWith("*** ") && i + 1 < l.length && l[i + 1].startsWith("--- ") && !s.endsWith("****");
            if (uniHead || ctxHead) {
                if (a.length() + b.length() > 0) out.add(new FilePatch(na, nb, a.toString(), b.toString()));
                a.setLength(0);
                b.setLength(0);
                na = name(s);
                nb = name(l[i + 1]);
                i += 2;
                continue;
            }
            Matcher m = UNI.matcher(s);
            if (m.matches()) {
                int x = m.group(2) == null ? 1 : Integer.parseInt(m.group(2)), y = m.group(4) == null ? 1 : Integer.parseInt(m.group(4));
                separator(a, b, m.group(1), m.group(3));
                i++;
                while (i < l.length && (x > 0 || y > 0)) {
                    String t = l[i++];
                    char c = t.isEmpty() ? ' ' : t.charAt(0);
                    String body = t.isEmpty() ? "" : t.substring(1);
                    if (c == '-') { a.append(body).append('\n'); x--; }
                    else if (c == '+') { b.append(body).append('\n'); y--; }
                    else if (c == ' ') { a.append(body).append('\n'); b.append(body).append('\n'); x--; y--; }
                }
                continue;
            }
            if (s.startsWith("***************")) {
                i++;
                StringBuilder ca = new StringBuilder(), cb = new StringBuilder();
                boolean anyA = false, anyB = false;
                String sa = "?", sb = "?";
                if (i < l.length && l[i].startsWith("*** ")) {
                    sa = l[i++].replaceAll("\\D+", " ").trim();
                    while (i < l.length && l[i].length() >= 2 && " -!".indexOf(l[i].charAt(0)) >= 0 && l[i].charAt(1) == ' ') { ca.append(l[i++].substring(2)).append('\n'); anyA = true; }
                }
                if (i < l.length && l[i].startsWith("--- ")) {
                    sb = l[i++].replaceAll("\\D+", " ").trim();
                    while (i < l.length && l[i].length() >= 2 && " +!".indexOf(l[i].charAt(0)) >= 0 && l[i].charAt(1) == ' ') { cb.append(l[i++].substring(2)).append('\n'); anyB = true; }
                }
                separator(a, b, sa, sb);
                // An omitted half means it equals the context of the other one.
                a.append(anyA ? ca : cb);
                b.append(anyB ? cb : ca);
                continue;
            }
            m = NORMAL.matcher(s);
            if (m.matches()) {
                separator(a, b, m.group(1), m.group(4));
                i++;
                while (i < l.length && l[i].startsWith("< ")) a.append(l[i++].substring(2)).append('\n');
                if (i < l.length && l[i].equals("---")) i++;
                while (i < l.length && l[i].startsWith("> ")) b.append(l[i++].substring(2)).append('\n');
                continue;
            }
            i++;
        }
        if (a.length() + b.length() > 0) out.add(new FilePatch(na, nb, a.toString(), b.toString()));
        return out;
    }

    private static void separator(StringBuilder a, StringBuilder b, String la, String lb) {
        // Nothing was skipped before a hunk that starts the file.
        if (a.length() + b.length() == 0 && la.matches("[01]( .*)?") && lb.matches("[01]( .*)?")) return;
        a.append("@@ línea ").append(la).append(" @@\n");
        b.append("@@ línea ").append(lb).append(" @@\n");
    }

    private static String name(String header) {
        String n = header.substring(4);
        int t = n.indexOf('\t');
        return t > 0 ? n.substring(0, t) : n;
    }

    public static String unified(String nameA, String nameB, TextDoc a, TextDoc b, int context) {
        String[] x = withEol(a), y = withEol(b);
        List<Diff.Block> bl = Diff.diff(x, y, false);
        if (bl.isEmpty()) return "";
        StringBuilder o = new StringBuilder("--- " + nameA + "\n+++ " + nameB + "\n");
        for (int i = 0; i < bl.size();) {
            int j = i;
            while (j + 1 < bl.size() && bl.get(j + 1).aStart() - bl.get(j).aEnd() <= 2 * context) j++;
            int as = Math.max(0, bl.get(i).aStart() - context), bs = bl.get(i).bStart() - (bl.get(i).aStart() - as);
            int ae = Math.min(x.length, bl.get(j).aEnd() + context), be = bl.get(j).bEnd() + (ae - bl.get(j).aEnd());
            o.append("@@ -").append(ae == as ? as : as + 1).append(',').append(ae - as).append(" +").append(be == bs ? bs : bs + 1).append(',').append(be - bs).append(" @@\n");
            int p = as;
            for (int k = i; k <= j; k++) {
                Diff.Block q = bl.get(k);
                while (p < q.aStart()) line(o, ' ', x[p++]);
                for (; p < q.aEnd(); p++) line(o, '-', x[p]);
                for (int r = q.bStart(); r < q.bEnd(); r++) line(o, '+', y[r]);
            }
            while (p < ae) line(o, ' ', x[p++]);
            i = j + 1;
        }
        return o.toString();
    }

    private static void line(StringBuilder o, char c, String s) {
        o.append(c).append(s);
        if (!s.endsWith("\n")) o.append("\n\\ No newline at end of file\n");
    }

    private static String[] withEol(TextDoc d) {
        int n = d.size();
        if (n > 0 && d.line(n - 1).isEmpty()) n--;
        String[] r = new String[n];
        for (int i = 0; i < n; i++) r[i] = d.line(i) + (d.eol(i) == TextDoc.NONE ? "" : d.eol(i) == TextDoc.CRLF ? "\r\n" : "\n");
        return r;
    }
}
