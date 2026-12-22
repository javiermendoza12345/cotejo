package app.cotejo.core;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/** Row and cell comparison of two sheets. */
public final class TableDiff {
    /** A displayed column pairs a left and a right column; -1 when missing. */
    public static final class Column {
        public int left, right;
        public boolean key, ignored, hidden;
        public double tolerance;
        /** Tolerance in seconds when both cells are dates. */
        public long dateTolerance;
        public Column(int l, int r) { left = l; right = r; }
    }

    public static final class Options {
        public String delimiter = "auto";
        public boolean header = true, ignoreCase, trim = true, sort;
        public List<Column> columns = new ArrayList<>();

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("delimiter", delimiter); m.put("header", header); m.put("ignoreCase", ignoreCase); m.put("trim", trim); m.put("sort", sort);
            List<Object> l = new ArrayList<>();
            for (Column c : columns) {
                Map<String, Object> x = new LinkedHashMap<>();
                x.put("left", c.left); x.put("right", c.right); x.put("key", c.key); x.put("ignored", c.ignored); x.put("hidden", c.hidden);
                x.put("tolerance", c.tolerance); x.put("dateTolerance", c.dateTolerance);
                l.add(x);
            }
            m.put("columns", l);
            return m;
        }

        public static Options fromMap(Map<String, Object> m) {
            Options o = new Options();
            o.delimiter = Json.str(m, "delimiter", "auto");
            o.header = Json.bool(m, "header", true);
            o.ignoreCase = Json.bool(m, "ignoreCase", false);
            o.trim = Json.bool(m, "trim", true);
            o.sort = Json.bool(m, "sort", false);
            for (Map<String, Object> x : Json.maps(m, "columns")) {
                Column c = new Column(Json.num(x, "left", -1), Json.num(x, "right", -1));
                c.key = Json.bool(x, "key", false);
                c.ignored = Json.bool(x, "ignored", false);
                c.hidden = Json.bool(x, "hidden", false);
                c.tolerance = Json.dbl(x, "tolerance", 0);
                c.dateTolerance = Json.lng(x, "dateTolerance", 0);
                o.columns.add(c);
            }
            return o;
        }
    }

    /** Paired rows; cells holds the state of every column (SAME, MINOR or DIFF). */
    public record Row(int left, int right, byte kind, byte[] cells) {}

    public final List<Row> rows = new ArrayList<>();
    private final TableData.Sheet a, b;
    private final Options opt;

    public TableDiff(TableData.Sheet a, TableData.Sheet b, Options opt) {
        this.a = a;
        this.b = b;
        this.opt = opt;
        if (!valid()) opt.columns = defaults(a, b, opt.header);
        compare();
    }

    private boolean valid() {
        if (opt.columns.isEmpty()) return false;
        TreeSet<Integer> l = new TreeSet<>(), r = new TreeSet<>();
        for (Column c : opt.columns) {
            if (c.left >= a.columns() || c.right >= b.columns()) return false;
            if (c.left >= 0) l.add(c.left);
            if (c.right >= 0) r.add(c.right);
        }
        return l.size() == a.columns() && r.size() == b.columns();
    }

    /** Pairs columns by header name, then by position. */
    public static List<Column> defaults(TableData.Sheet a, TableData.Sheet b, boolean header) {
        List<Column> r = new ArrayList<>();
        int na = a.columns(), nb = b.columns();
        boolean[] used = new boolean[nb];
        int[] map = new int[na];
        for (int i = 0; i < na; i++) {
            map[i] = -1;
            if (!header || a.rows.isEmpty() || b.rows.isEmpty()) continue;
            String h = cell(a.rows.get(0), i).trim();
            if (h.isEmpty()) continue;
            for (int j = 0; j < nb; j++) if (!used[j] && h.equalsIgnoreCase(cell(b.rows.get(0), j).trim())) { map[i] = j; used[j] = true; break; }
        }
        for (int i = 0; i < na; i++) {
            if (map[i] < 0 && i < nb && !used[i]) { map[i] = i; used[i] = true; }
            r.add(new Column(i, map[i]));
        }
        for (int j = 0; j < nb; j++) if (!used[j]) r.add(new Column(-1, j));
        if (!r.isEmpty() && r.get(0).left >= 0 && r.get(0).right >= 0 && uniqueKey(a, r.get(0).left, header) && uniqueKey(b, r.get(0).right, header)) r.get(0).key = true;
        return r;
    }

    private static boolean uniqueKey(TableData.Sheet s, int col, boolean header) {
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (int i = header ? 1 : 0; i < s.rows.size(); i++) if (!seen.add(cell(s.rows.get(i), col))) return false;
        return true;
    }

    public static String cell(String[] r, int c) { return c < 0 || c >= r.length || r[c] == null ? "" : r[c]; }

    private String norm(String s) {
        if (opt.trim) s = s.trim();
        return opt.ignoreCase ? s.toLowerCase() : s;
    }

    private String joined(String[] r, boolean left, boolean keysOnly) {
        StringBuilder k = new StringBuilder();
        for (Column c : opt.columns) {
            if (keysOnly ? !c.key : c.ignored || c.left < 0 || c.right < 0) continue;
            k.append(norm(cell(r, left ? c.left : c.right))).append('\u0001');
        }
        return k.toString();
    }

    private void compare() {
        int first = opt.header && !a.rows.isEmpty() && !b.rows.isEmpty() ? 1 : 0;
        List<Integer> l = new ArrayList<>(), r = new ArrayList<>();
        for (int i = first; i < a.rows.size(); i++) l.add(i);
        for (int i = first; i < b.rows.size(); i++) r.add(i);
        boolean keys = opt.columns.stream().anyMatch(c -> c.key);
        String[] ka = new String[a.rows.size()], kb = new String[b.rows.size()];
        for (int i : l) ka[i] = joined(a.rows.get(i), true, keys);
        for (int i : r) kb[i] = joined(b.rows.get(i), false, keys);
        if (opt.sort) {
            l.sort(Comparator.comparing(i -> ka[i], TableDiff::natural));
            r.sort(Comparator.comparing(i -> kb[i], TableDiff::natural));
        }
        if (keys) byKey(l, r, ka, kb); else byContent(l, r, ka, kb);
    }

    private static int natural(String x, String y) {
        String[] p = x.split("\u0001"), q = y.split("\u0001");
        for (int i = 0; i < Math.min(p.length, q.length); i++) {
            Double u = number(p[i]), v = number(q[i]);
            int c = u != null && v != null ? Double.compare(u, v) : u != null ? -1 : v != null ? 1 : p[i].compareTo(q[i]);
            if (c != 0) return c;
        }
        return p.length - q.length;
    }

    private void byKey(List<Integer> l, List<Integer> r, String[] ka, String[] kb) {
        Map<String, ArrayDeque<Integer>> idx = new HashMap<>();
        for (int k = 0; k < r.size(); k++) idx.computeIfAbsent(kb[r.get(k)], x -> new ArrayDeque<>()).add(k);
        int[] match = new int[l.size()];
        boolean[] used = new boolean[r.size()];
        for (int i = 0; i < match.length; i++) {
            ArrayDeque<Integer> q = idx.get(ka[l.get(i)]);
            Integer k = q == null ? null : q.poll();
            match[i] = k == null ? -1 : k;
            if (k != null) used[k] = true;
        }
        int p = orphans(r, used, 0);
        for (int i = 0; i < match.length; i++) {
            pair(l.get(i), match[i] < 0 ? -1 : r.get(match[i]));
            if (match[i] >= 0) p = orphans(r, used, match[i] + 1);
        }
        for (int k = 0; k < used.length; k++) if (!used[k]) pair(-1, r.get(k));
    }

    /** Emits the unmatched right rows that follow a matched one. */
    private int orphans(List<Integer> r, boolean[] used, int from) {
        while (from < used.length && !used[from]) { pair(-1, r.get(from)); used[from++] = true; }
        return from;
    }

    private void byContent(List<Integer> l, List<Integer> r, String[] ka, String[] kb) {
        Object[] x = l.stream().map(i -> ka[i]).toArray(), y = r.stream().map(i -> kb[i]).toArray();
        int i = 0, j = 0;
        for (Diff.Block k : Diff.diff(x, y, false)) {
            while (i < k.aStart()) pair(l.get(i++), r.get(j++));
            while (i < k.aEnd() && j < k.bEnd()) {
                if (alike(a.rows.get(l.get(i)), b.rows.get(r.get(j)))) pair(l.get(i++), r.get(j++));
                else if (k.aEnd() - i > k.bEnd() - j) pair(l.get(i++), -1);
                else if (k.aEnd() - i < k.bEnd() - j) pair(-1, r.get(j++));
                else { pair(l.get(i++), -1); pair(-1, r.get(j++)); }
            }
            while (i < k.aEnd()) pair(l.get(i++), -1);
            while (j < k.bEnd()) pair(-1, r.get(j++));
        }
        while (i < l.size()) pair(l.get(i++), r.get(j++));
    }

    private boolean alike(String[] x, String[] y) {
        int eq = 0, n = 0;
        for (Column c : opt.columns) if (c.left >= 0 && c.right >= 0 && !c.ignored) { n++; if (state(cell(x, c.left), cell(y, c.right), c) != Alignment.DIFF) eq++; }
        return n == 0 || eq * 3 >= n;
    }

    private void pair(int l, int r) {
        byte[] cells = new byte[opt.columns.size()];
        byte kind = Alignment.SAME;
        if (l < 0) kind = Alignment.RIGHT;
        else if (r < 0) kind = Alignment.LEFT;
        else for (int i = 0; i < cells.length; i++) {
            Column c = opt.columns.get(i);
            cells[i] = state(cell(a.rows.get(l), c.left), cell(b.rows.get(r), c.right), c);
            if (cells[i] == Alignment.DIFF || cells[i] == Alignment.MINOR && kind == Alignment.SAME) kind = cells[i];
        }
        rows.add(new Row(l, r, kind, cells));
    }

    private byte state(String x, String y, Column c) {
        if (x.equals(y)) return Alignment.SAME;
        if (c.ignored || norm(x).equals(norm(y))) return Alignment.MINOR;
        if (c.tolerance > 0) {
            Double u = number(x), v = number(y);
            if (u != null && v != null && Math.abs(u - v) <= c.tolerance * (1 + 1e-9)) return Alignment.MINOR;
        }
        if (c.dateTolerance > 0) {
            Long u = date(x), v = date(y);
            if (u != null && v != null && Math.abs(u - v) <= c.dateTolerance) return Alignment.MINOR;
        }
        return Alignment.DIFF;
    }

    static Double number(String s) {
        s = s.trim().replace(" ", "");
        if (s.isEmpty()) return null;
        try {
            if (s.matches("[-+$€]*\\d{1,3}(,\\d{3})+(\\.\\d+)?")) s = s.replace(",", "");
            else if (s.matches("[-+]?\\d+,\\d+")) s = s.replace(',', '.');
            return Double.valueOf(s.replaceAll("[$€%]", ""));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static final String[] DATES = {"yyyy-M-d", "d/M/yyyy", "M/d/yyyy", "yyyy/M/d", "d-M-yyyy", "yyyyMMdd"};

    static Long date(String s) {
        s = s.trim().replace('T', ' ');
        if (s.endsWith("Z")) s = s.substring(0, s.length() - 1);
        for (String p : DATES) {
            try {
                return LocalDate.parse(s, DateTimeFormatter.ofPattern(p)).atStartOfDay().toEpochSecond(ZoneOffset.UTC);
            } catch (DateTimeParseException ignored) { }
            try {
                return LocalDateTime.parse(s, DateTimeFormatter.ofPattern(p + " H:mm[:ss][.SSS]")).toEpochSecond(ZoneOffset.UTC);
            } catch (DateTimeParseException ignored) { }
        }
        return null;
    }
}
