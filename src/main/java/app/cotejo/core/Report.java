package app.cotejo.core;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;

/** HTML and CSV reports. Colors are inline attributes so the print preview of Swing also shows them. */
public final class Report {
    private static final String DIFF = "#ffd9d9", MINOR = "#dde6ff", LEFT = "#ffe3c2", RIGHT = "#d5f2d8", GAP = "#eeeeee";

    private Report() {}

    public static String esc(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '<' -> b.append("&lt;");
                case '>' -> b.append("&gt;");
                case '&' -> b.append("&amp;");
                case '"' -> b.append("&quot;");
                default -> { if (c >= 32 || c == '\t') b.append(c); }
            }
        }
        return b.toString();
    }

    private static StringBuilder head(String title, String left, String right) {
        return new StringBuilder("<!DOCTYPE html><html><head><meta http-equiv=\"Content-Type\" content=\"text/html; charset=utf-8\"><title>").append(esc(title))
                .append("</title><style>body{font-family:Segoe UI,Arial,sans-serif;font-size:10pt}td,th{font-size:9pt;text-align:left;vertical-align:top}pre,.m{font-family:Consolas,monospace;margin:0;white-space:pre-wrap;word-wrap:break-word}</style></head><body><h2>")
                .append(esc(title)).append("</h2><p>").append(new SimpleDateFormat("yyyy-MM-dd HH:mm").format(new Date())).append("<br><b>Izquierda:</b> ").append(esc(left)).append("<br><b>Derecha:</b> ").append(esc(right)).append("</p>");
    }

    private static String color(byte k, boolean left) {
        return switch (k) {
            case Alignment.DIFF -> DIFF;
            case Alignment.MINOR -> MINOR;
            case Alignment.LEFT, Alignment.MINOR_LEFT -> left ? LEFT : GAP;
            case Alignment.RIGHT, Alignment.MINOR_RIGHT -> left ? GAP : RIGHT;
            default -> "#ffffff";
        };
    }

    /** @param context lines around differences, or -1 for the whole file */
    public static String text(String nameA, String nameB, TextDoc a, TextDoc b, Grammar g, TextRules rules, int context) {
        Analysis x = new Analysis(a, g, rules, true), y = new Analysis(b, g, rules, false);
        Alignment al = Alignment.of(x, y, rules, List.of());
        boolean[] show = new boolean[al.rows];
        for (int i = 0; i < al.rows; i++) if (context < 0 || al.kind[i] != Alignment.SAME) for (int k = Math.max(0, i - Math.max(0, context)); k <= Math.min(al.rows - 1, i + Math.max(0, context)); k++) show[k] = true;
        StringBuilder o = head("Comparación de texto", nameA, nameB);
        o.append("<p>").append(al.countImportant()).append(" secciones con diferencias importantes</p><table width=\"100%\" cellspacing=\"0\" cellpadding=\"2\">");
        for (int i = 0; i < al.rows; i++) {
            if (!show[i]) { if (i > 0 && show[i - 1]) o.append("<tr><td colspan=\"4\" bgcolor=\"#cccccc\">⋯</td></tr>"); continue; }
            int l = al.left[i], r = al.right[i];
            LineDiff.Result d = l >= 0 && r >= 0 && al.kind[i] != Alignment.SAME ? LineDiff.of(a.line(l), b.line(r), x.mask(l), y.mask(r), rules) : null;
            o.append("<tr>");
            cell(o, l, l < 0 ? null : a.line(l), color(al.kind[i], true), d == null ? null : d.left());
            cell(o, r, r < 0 ? null : b.line(r), color(al.kind[i], false), d == null ? null : d.right());
            o.append("</tr>\n");
        }
        return o.append("</table></body></html>").toString();
    }

    private static void cell(StringBuilder o, int line, String s, String color, List<LineDiff.Seg> segs) {
        o.append("<td width=\"4%\" bgcolor=\"#f4f4f4\">").append(line < 0 ? "" : line + 1).append("</td><td width=\"46%\" bgcolor=\"").append(color).append("\"><pre>");
        if (s != null) {
            int p = 0;
            if (segs != null) for (LineDiff.Seg q : segs) {
                o.append(esc(s.substring(p, q.start()))).append(q.minor() ? "<font color=\"#2040d0\">" : "<font color=\"#c00000\"><b>").append(esc(s.substring(q.start(), q.end()))).append(q.minor() ? "</font>" : "</b></font>");
                p = q.end();
            }
            o.append(esc(s.substring(p)));
        }
        o.append("</pre></td>");
    }

    /** @param link relative address of the report of one file, or null */
    public static String folder(FolderNode root, String nameA, String nameB, boolean onlyDifferences, Function<FolderNode, String> link) {
        StringBuilder o = head("Comparación de carpetas", nameA, nameB);
        o.append("<table width=\"100%\" cellspacing=\"0\" cellpadding=\"3\"><tr bgcolor=\"#dddddd\"><th>Nombre</th><th>Tamaño</th><th>Modificado</th><th>Estado</th><th>Nombre</th><th>Tamaño</th><th>Modificado</th></tr>");
        for (FolderNode c : root.children) row(o, c, onlyDifferences, link);
        return o.append("</table></body></html>").toString();
    }

    private static void row(StringBuilder o, FolderNode n, boolean only, Function<FolderNode, String> link) {
        if (only && !n.status.different()) return;
        byte k = switch (n.status) { case SAME, PENDING -> Alignment.SAME; case SIMILAR -> Alignment.MINOR; case LEFT -> Alignment.LEFT; case RIGHT -> Alignment.RIGHT; default -> Alignment.DIFF; };
        o.append("<tr>");
        half(o, n, true, color(k, true), null);
        String l = link == null || n.dir ? null : link.apply(n);
        o.append("<td>").append(l == null ? label(n) : "<a href=\"" + esc(l) + "\">" + label(n) + "</a>").append("</td>");
        half(o, n, false, color(k, false), null);
        o.append("</tr>\n");
        for (FolderNode c : n.children) row(o, c, only, link);
    }

    private static void half(StringBuilder o, FolderNode n, boolean left, String color, String x) {
        var f = n.side(left);
        o.append("<td bgcolor=\"").append(color).append("\">").append("&nbsp;&nbsp;&nbsp;".repeat(Math.max(0, n.depth()))).append(f == null ? "" : (n.dir ? "<b>" + esc(f.name()) + "</b>" : esc(f.name())))
                .append("</td><td bgcolor=\"").append(color).append("\">").append(f == null || n.dir ? "" : String.format("%,d", f.size())).append("</td><td bgcolor=\"").append(color).append("\">").append(f == null ? "" : date(f.modified())).append("</td>");
    }

    public static String date(long t) { return t <= 0 ? "" : new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date(t)); }

    public static String label(FolderNode n) {
        return switch (n.status) {
            case SAME -> "Igual"; case SIMILAR -> "Similar"; case DIFF -> "Diferente"; case LEFT_NEWER -> "Izquierda más nueva"; case RIGHT_NEWER -> "Derecha más nueva";
            case LEFT -> "Solo izquierda"; case RIGHT -> "Solo derecha"; case ERROR -> "Error"; case PENDING -> "…";
        };
    }

    public static String folderCsv(FolderNode root, boolean onlyDifferences) {
        StringBuilder o = new StringBuilder("Ruta,Tipo,Estado,Tamaño izquierda,Fecha izquierda,Tamaño derecha,Fecha derecha\r\n");
        csv(o, root, onlyDifferences);
        return o.toString();
    }

    private static void csv(StringBuilder o, FolderNode p, boolean only) {
        for (FolderNode n : p.children) {
            if (only && !n.status.different()) continue;
            o.append(TableData.csv(new String[] {n.relative(), n.dir ? "carpeta" : "archivo", label(n), n.left == null || n.dir ? "" : String.valueOf(n.left.size()), n.left == null ? "" : date(n.left.modified()),
                    n.right == null || n.dir ? "" : String.valueOf(n.right.size()), n.right == null ? "" : date(n.right.modified())}, ',')).append("\r\n");
            csv(o, n, only);
        }
    }

    public static String table(String nameA, String nameB, TableData.Sheet a, TableData.Sheet b, TableDiff d, TableDiff.Options opt, boolean onlyDifferences) {
        StringBuilder o = head("Comparación de tablas", nameA, nameB);
        o.append("<table cellspacing=\"0\" cellpadding=\"3\" border=\"1\"><tr bgcolor=\"#dddddd\"><th></th>");
        for (TableDiff.Column c : opt.columns) if (!c.hidden) {
            String[] h = !opt.header ? null : c.left >= 0 && !a.rows.isEmpty() ? a.rows.get(0) : b.rows.isEmpty() ? null : b.rows.get(0);
            o.append("<th>").append(esc(h == null ? "Col " + (Math.max(c.left, c.right) + 1) : TableDiff.cell(h, c.left >= 0 ? c.left : c.right))).append("</th>");
        }
        o.append("</tr>");
        for (TableDiff.Row r : d.rows) {
            if (onlyDifferences && !Alignment.important(r.kind())) continue;
            o.append("<tr><td>").append(r.left() < 0 ? "+" : r.right() < 0 ? "−" : r.kind() == Alignment.DIFF ? "≠" : "=").append("</td>");
            for (int i = 0; i < opt.columns.size(); i++) {
                TableDiff.Column c = opt.columns.get(i);
                if (c.hidden) continue;
                String x = r.left() < 0 ? null : TableDiff.cell(a.rows.get(r.left()), c.left), y = r.right() < 0 ? null : TableDiff.cell(b.rows.get(r.right()), c.right);
                String col = r.left() < 0 ? RIGHT : r.right() < 0 ? LEFT : color(r.cells()[i], true);
                o.append("<td bgcolor=\"").append(col).append("\">").append(x == null ? esc(y) : y == null || x.equals(y) ? esc(x) : esc(x) + " <font color=\"#c00000\">→</font> " + esc(y)).append("</td>");
            }
            o.append("</tr>\n");
        }
        return o.append("</table></body></html>").toString();
    }

    public static String hex(String nameA, String nameB, byte[] a, byte[] b, ByteDiff d) {
        StringBuilder o = head("Comparación binaria", nameA, nameB);
        o.append("<p>").append(d.differences).append(" diferencias. Solo se listan las filas distintas (máximo 5000).</p><table cellspacing=\"0\" cellpadding=\"2\">");
        int shown = 0;
        long last = -1;
        for (ByteDiff.Run r : d.runs) {
            if (r.same()) continue;
            for (long row = Math.max(last + 1, r.at() / 16); row <= (r.at() + r.len() - 1) / 16 && shown < 5000; row++, shown++) {
                o.append("<tr>");
                for (boolean left : new boolean[] {true, false}) o.append("<td class=\"m\" bgcolor=\"").append(left ? LEFT : RIGHT).append("\"><pre>").append(hexRow(d, left ? a : b, left, row)).append("</pre></td>");
                o.append("</tr>\n");
                last = row;
            }
        }
        return o.append("</table></body></html>").toString();
    }

    private static String hexRow(ByteDiff d, byte[] data, boolean left, long row) {
        StringBuilder h = new StringBuilder();
        int first = -1;
        for (int i = 0; i < 16; i++) {
            int k = d.indexAt(row * 16 + i);
            int s = k < 0 ? -1 : left ? d.runs.get(k).left() : d.runs.get(k).right();
            if (s < 0) { h.append("   "); continue; }
            int off = (int) (s + row * 16 + i - d.runs.get(k).at());
            if (first < 0) first = off;
            h.append(d.runs.get(k).same() ? "" : "<b>").append(String.format("%02X", data[off])).append(d.runs.get(k).same() ? " " : "</b> ");
        }
        return (first < 0 ? "        " : String.format("%08X", first)) + "  " + h;
    }

    public static String pairs(String title, String nameA, String nameB, List<String[]> rows, boolean onlyDifferences) {
        StringBuilder o = head(title, nameA, nameB);
        o.append("<table width=\"100%\" cellspacing=\"0\" cellpadding=\"3\">");
        for (String[] r : rows) {
            boolean eq = r[1] != null && r[1].equals(r[2]);
            if (eq && onlyDifferences) continue;
            o.append("<tr><td><b>").append(esc(r[0])).append("</b></td><td bgcolor=\"").append(eq ? "#ffffff" : r[1] == null ? GAP : DIFF).append("\">").append(esc(r[1])).append("</td><td bgcolor=\"").append(eq ? "#ffffff" : r[2] == null ? GAP : DIFF).append("\">").append(esc(r[2])).append("</td></tr>\n");
        }
        return o.append("</table></body></html>").toString();
    }

    /** Joins two property maps into rows {name, left, right}. */
    public static List<String[]> join(Map<String, String> a, Map<String, String> b) {
        java.util.LinkedHashSet<String> k = new java.util.LinkedHashSet<>(a.keySet());
        k.addAll(b.keySet());
        List<String[]> r = new java.util.ArrayList<>();
        for (String s : k) r.add(new String[] {s, a.get(s), b.get(s)});
        return r;
    }

    public static List<String[]> registry(RegData a, RegData b) {
        TreeMap<String, String> x = flat(a), y = flat(b);
        List<String[]> r = join(x, y);
        r.sort(java.util.Comparator.comparing(v -> v[0], String.CASE_INSENSITIVE_ORDER));
        return r;
    }

    private static TreeMap<String, String> flat(RegData d) {
        TreeMap<String, String> m = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        d.keys.forEach((k, v) -> {
            String rel = k.length() >= d.root.length() ? k.substring(d.root.length()) : k;
            m.put(rel + "\\", "");
            v.forEach((n, x) -> m.put(rel + "\\" + (n.isEmpty() ? "(Predeterminado)" : n), RegData.type(x) + " " + RegData.display(x)));
        });
        return m;
    }
}
