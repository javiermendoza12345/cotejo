package app.cotejo.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Minimal JSON reader/writer (maps, lists, strings, numbers, booleans, null). */
public final class Json {
    private final String s;
    private int p;

    private Json(String s) { this.s = s; }

    public static Object parse(String text) {
        Json j = new Json(text);
        Object v = j.value();
        j.ws();
        if (j.p < text.length()) throw j.error("unexpected trailing data");
        return v;
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> parseObject(String text) {
        return parse(text) instanceof Map<?, ?> m ? (Map<String, Object>) m : new LinkedHashMap<>();
    }

    private IllegalArgumentException error(String m) { return new IllegalArgumentException("JSON: " + m + " @" + p); }

    private void ws() { while (p < s.length() && Character.isWhitespace(s.charAt(p))) p++; }

    private Object value() {
        ws();
        if (p >= s.length()) throw error("unexpected end");
        char c = s.charAt(p);
        if (c == '{') {
            Map<String, Object> m = new LinkedHashMap<>();
            p++; ws();
            if (peek('}')) return m;
            do {
                ws();
                String k = string();
                ws(); expect(':');
                m.put(k, value());
                ws();
            } while (peek(','));
            expect('}');
            return m;
        }
        if (c == '[') {
            List<Object> l = new ArrayList<>();
            p++; ws();
            if (peek(']')) return l;
            do { l.add(value()); ws(); } while (peek(','));
            expect(']');
            return l;
        }
        if (c == '"') return string();
        if (s.startsWith("true", p)) { p += 4; return true; }
        if (s.startsWith("false", p)) { p += 5; return false; }
        if (s.startsWith("null", p)) { p += 4; return null; }
        int st = p;
        while (p < s.length() && "+-0123456789.eE".indexOf(s.charAt(p)) >= 0) p++;
        if (st == p) throw error("unexpected character");
        String n = s.substring(st, p);
        if (n.matches("-?\\d{1,18}")) return Long.parseLong(n);
        return Double.parseDouble(n);
    }

    private boolean peek(char c) {
        if (p < s.length() && s.charAt(p) == c) { p++; return true; }
        return false;
    }

    private void expect(char c) { if (!peek(c)) throw error("expected " + c); }

    private String string() {
        expect('"');
        StringBuilder b = new StringBuilder();
        while (true) {
            if (p >= s.length()) throw error("unterminated string");
            char c = s.charAt(p++);
            if (c == '"') return b.toString();
            if (c != '\\') { b.append(c); continue; }
            if (p >= s.length()) throw error("unterminated escape");
            c = s.charAt(p++);
            switch (c) {
                case 'n' -> b.append('\n');
                case 't' -> b.append('\t');
                case 'r' -> b.append('\r');
                case 'b' -> b.append('\b');
                case 'f' -> b.append('\f');
                case 'u' -> {
                    if (p + 4 > s.length()) throw error("bad unicode escape");
                    b.append((char) Integer.parseInt(s.substring(p, p + 4), 16));
                    p += 4;
                }
                default -> b.append(c);
            }
        }
    }

    public static String write(Object o) {
        StringBuilder b = new StringBuilder();
        write(o, b, "");
        return b.toString();
    }

    private static void write(Object o, StringBuilder b, String ind) {
        if (o instanceof Map<?, ?> m) {
            if (m.isEmpty()) { b.append("{}"); return; }
            b.append("{\n");
            int i = 0;
            for (Map.Entry<?, ?> e : m.entrySet()) {
                if (i++ > 0) b.append(",\n");
                b.append(ind).append("  ");
                quote(String.valueOf(e.getKey()), b);
                b.append(": ");
                write(e.getValue(), b, ind + "  ");
            }
            b.append('\n').append(ind).append('}');
        } else if (o instanceof Iterable<?> l) {
            b.append('[');
            int i = 0;
            for (Object e : l) {
                if (i++ > 0) b.append(", ");
                write(e, b, ind + "  ");
            }
            b.append(']');
        } else if (o instanceof Number || o instanceof Boolean || o == null) {
            b.append(o);
        } else {
            quote(o.toString(), b);
        }
    }

    private static void quote(String v, StringBuilder b) {
        b.append('"');
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            switch (c) {
                case '"' -> b.append("\\\"");
                case '\\' -> b.append("\\\\");
                case '\n' -> b.append("\\n");
                case '\r' -> b.append("\\r");
                case '\t' -> b.append("\\t");
                default -> {
                    if (c < 32 || c > 126) b.append(String.format("\\u%04x", (int) c));
                    else b.append(c);
                }
            }
        }
        b.append('"');
    }

    // --- typed accessors used by every options class ---
    public static String str(Map<String, ?> m, String k, String def) { Object v = m.get(k); return v == null ? def : v.toString(); }
    public static boolean bool(Map<String, ?> m, String k, boolean def) { return m.get(k) instanceof Boolean b ? b : def; }
    public static int num(Map<String, ?> m, String k, int def) { return m.get(k) instanceof Number n ? n.intValue() : def; }
    public static long lng(Map<String, ?> m, String k, long def) { return m.get(k) instanceof Number n ? n.longValue() : def; }
    public static double dbl(Map<String, ?> m, String k, double def) { return m.get(k) instanceof Number n ? n.doubleValue() : def; }

    public static List<String> strings(Map<String, ?> m, String k) {
        List<String> r = new ArrayList<>();
        if (m.get(k) instanceof List<?> l) for (Object o : l) r.add(String.valueOf(o));
        return r;
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> map(Map<String, ?> m, String k) {
        return m.get(k) instanceof Map<?, ?> x ? (Map<String, Object>) x : new LinkedHashMap<>();
    }

    @SuppressWarnings("unchecked")
    public static List<Map<String, Object>> maps(Map<String, ?> m, String k) {
        List<Map<String, Object>> r = new ArrayList<>();
        if (m.get(k) instanceof List<?> l) for (Object o : l) if (o instanceof Map<?, ?> x) r.add((Map<String, Object>) x);
        return r;
    }
}
