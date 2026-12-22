package app.cotejo.core;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;

/** Tabular content: delimited text, HTML tables or Excel worksheets. */
public final class TableData {
    public static final class Sheet {
        public String name;
        public final List<String[]> rows = new ArrayList<>();
        public Sheet(String name) { this.name = name; }
        public int columns() { int m = 0; for (String[] r : rows) m = Math.max(m, r.length); return m; }
    }

    public enum Kind { DELIMITED, HTML, EXCEL }

    public final List<Sheet> sheets = new ArrayList<>();
    public Kind kind = Kind.DELIMITED;
    public char delimiter = ',';
    private Charset charset = StandardCharsets.UTF_8;
    private boolean bom;
    private String eol = "\r\n";
    private byte[] source = new byte[0];

    public static TableData load(String name, byte[] data, String delimiter) throws IOException {
        TableData t = new TableData();
        t.source = data;
        String n = name.toLowerCase();
        if (n.endsWith(".xlsx") || n.endsWith(".xls") || n.endsWith(".xlsm")) t.excel(data);
        else {
            TextDoc d = TextIO.decode(data, null);
            t.charset = d.charset;
            t.bom = d.bom;
            t.eol = TextDoc.eolText(d.dominantEol());
            if (n.endsWith(".html") || n.endsWith(".htm")) t.html(d.text());
            else t.delimited(d.text(), delimiter);
        }
        if (t.sheets.isEmpty()) t.sheets.add(new Sheet("Datos"));
        return t;
    }

    private void delimited(String s, String del) {
        delimiter = del == null || del.isEmpty() || del.equals("auto") ? guess(s) : del.equals("\\t") ? '\t' : del.charAt(0);
        Sheet sh = new Sheet("Datos");
        sh.rows.addAll(parse(s, delimiter));
        sheets.add(sh);
    }

    public static char guess(String s) {
        String[] l = s.split("\\r?\\n", 12);
        char best = ',';
        double score = 0;
        for (char c : new char[] {',', ';', '\t', '|'}) {
            int n = Math.min(l.length, 10), min = Integer.MAX_VALUE, sum = 0;
            for (int i = 0; i < n; i++) {
                if (l[i].isEmpty()) continue;
                int k = (int) l[i].chars().filter(x -> x == c).count();
                min = Math.min(min, k);
                sum += k;
            }
            // A delimiter present on every line beats one that is merely frequent.
            double v = min == Integer.MAX_VALUE ? 0 : min * 1000.0 + sum;
            if (v > score) { score = v; best = c; }
        }
        return best;
    }

    public static List<String[]> parse(String s, char d) {
        List<String[]> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder b = new StringBuilder();
        int n = s.length();
        boolean q = false, any = false;
        for (int i = 0; i < n; i++) {
            char c = s.charAt(i);
            if (q) {
                if (c == '"') { if (i + 1 < n && s.charAt(i + 1) == '"') { b.append('"'); i++; } else q = false; }
                else b.append(c);
            } else if (c == '"' && b.length() == 0) { q = true; any = true; }
            else if (c == d) { row.add(b.toString()); b.setLength(0); any = true; }
            else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < n && s.charAt(i + 1) == '\n') i++;
                if (any || b.length() > 0) { row.add(b.toString()); rows.add(row.toArray(new String[0])); }
                row = new ArrayList<>();
                b.setLength(0);
                any = false;
            } else b.append(c);
        }
        if (any || b.length() > 0) { row.add(b.toString()); rows.add(row.toArray(new String[0])); }
        return rows;
    }

    private static final Pattern TABLE = Pattern.compile("<table\\b[^>]*>(.*?)</table>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern TR = Pattern.compile("<tr\\b[^>]*>(.*?)(?=<tr\\b|</tr>|$)", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern TD = Pattern.compile("<t[dh]\\b[^>]*>(.*?)(?=<t[dh]\\b|</t[dh]>|$)", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    private void html(String s) {
        kind = Kind.HTML;
        Matcher t = TABLE.matcher(s);
        while (t.find()) {
            Sheet sh = new Sheet("Tabla " + (sheets.size() + 1));
            Matcher r = TR.matcher(t.group(1));
            while (r.find()) {
                List<String> cells = new ArrayList<>();
                Matcher c = TD.matcher(r.group(1));
                while (c.find()) cells.add(plain(c.group(1)));
                if (!cells.isEmpty()) sh.rows.add(cells.toArray(new String[0]));
            }
            sheets.add(sh);
        }
    }

    private static String plain(String h) {
        return h.replaceAll("(?s)<[^>]*>", "").replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
                .replace("&#39;", "'").replace("&amp;", "&").replaceAll("\\s+", " ").trim();
    }

    private static DataFormatter formatter() {
        DataFormatter f = new DataFormatter();
        f.setUseCachedValuesForFormulaCells(true);
        return f;
    }

    private void excel(byte[] data) throws IOException {
        kind = Kind.EXCEL;
        DataFormatter f = formatter();
        try (Workbook w = WorkbookFactory.create(new ByteArrayInputStream(data))) {
            for (org.apache.poi.ss.usermodel.Sheet s : w) {
                Sheet sh = new Sheet(s.getSheetName());
                for (int i = 0; i <= s.getLastRowNum(); i++) {
                    Row r = s.getRow(i);
                    String[] c = new String[r == null ? 0 : Math.max(0, r.getLastCellNum())];
                    for (int j = 0; j < c.length; j++) c[j] = f.formatCellValue(r.getCell(j));
                    sh.rows.add(c);
                }
                sheets.add(sh);
            }
        }
    }

    public boolean canSave() { return kind != Kind.HTML; }

    public byte[] save() throws IOException {
        if (kind == Kind.EXCEL) {
            DataFormatter f = formatter();
            try (Workbook w = WorkbookFactory.create(new ByteArrayInputStream(source)); ByteArrayOutputStream o = new ByteArrayOutputStream()) {
                for (int k = 0; k < sheets.size(); k++) {
                    org.apache.poi.ss.usermodel.Sheet s = w.getSheetAt(k);
                    List<String[]> rows = sheets.get(k).rows;
                    for (int i = 0; i < rows.size(); i++) {
                        Row r = s.getRow(i);
                        String[] v = rows.get(i);
                        int cols = Math.max(v.length, r == null ? 0 : r.getLastCellNum());
                        for (int j = 0; j < cols; j++) {
                            String x = j < v.length && v[j] != null ? v[j] : "";
                            Cell c = r == null ? null : r.getCell(j);
                            // Untouched cells keep their formula, type and format.
                            if (x.equals(f.formatCellValue(c))) continue;
                            if (r == null) r = s.createRow(i);
                            var style = c == null ? null : c.getCellStyle();
                            if (c != null) r.removeCell(c);
                            Cell now = r.createCell(j);
                            if (style != null) now.setCellStyle(style);
                            if (x.matches("-?(0|[1-9]\\d{0,14})(\\.\\d+)?")) now.setCellValue(Double.parseDouble(x)); else now.setCellValue(x);
                        }
                    }
                    for (int i = s.getLastRowNum(); i >= rows.size(); i--) if (s.getRow(i) != null) s.removeRow(s.getRow(i));
                }
                w.write(o);
                return o.toByteArray();
            }
        }
        StringBuilder b = new StringBuilder();
        for (String[] r : sheets.get(0).rows) b.append(csv(r, delimiter)).append(eol);
        TextDoc d = new TextDoc(b.toString());
        d.charset = charset;
        d.bom = bom;
        return TextIO.encode(d);
    }

    public static String csv(String[] r, char d) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < r.length; i++) {
            if (i > 0) b.append(d);
            String v = r[i] == null ? "" : r[i];
            if (v.indexOf(d) >= 0 || v.indexOf('"') >= 0 || v.indexOf('\n') >= 0 || v.indexOf('\r') >= 0) b.append('"').append(v.replace("\"", "\"\"")).append('"');
            else b.append(v);
        }
        return b.toString();
    }
}
