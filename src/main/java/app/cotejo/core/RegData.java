package app.cotejo.core;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Registry content from a .reg export or from the live registry (read and written with reg.exe). */
public final class RegData {
    /** Key path to values; the default value uses the empty name. Data is in .reg syntax. */
    public final TreeMap<String, TreeMap<String, String>> keys = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    public String root = "";

    private static final Pattern VALUE = Pattern.compile("^(@|\"((?:[^\"\\\\]|\\\\.)*)\")=(.*)$", Pattern.DOTALL);
    private static final Pattern LIVE = Pattern.compile("^(\\\\\\\\[^\\\\]+\\\\)?(HKEY_[A-Z_]+|HKLM|HKCU|HKCR|HKU|HKCC)(\\\\.*)?$", Pattern.CASE_INSENSITIVE);

    public static boolean isLive(String path) { return LIVE.matcher(path.trim()).matches(); }

    public static RegData parse(String text) {
        RegData d = new RegData();
        TreeMap<String, String> cur = null;
        StringBuilder pend = new StringBuilder();
        for (String raw : text.split("\\r?\\n")) {
            String s = pend.length() > 0 ? pend + raw.trim() : raw;
            if (s.endsWith("\\") && !s.startsWith("[") && s.matches("(?s).*=(hex|HEX).*")) { pend.setLength(0); pend.append(s, 0, s.length() - 1); continue; }
            pend.setLength(0);
            if (s.startsWith("[") && s.trim().endsWith("]")) {
                String k = s.trim();
                k = k.substring(1, k.length() - 1);
                if (k.startsWith("-")) { cur = null; continue; }
                cur = d.keys.computeIfAbsent(k, x -> new TreeMap<>(String.CASE_INSENSITIVE_ORDER));
            } else if (cur != null) {
                Matcher m = VALUE.matcher(s);
                if (m.matches()) cur.put(m.group(2) == null ? "" : unescape(m.group(2)), m.group(3).trim());
            }
        }
        d.root = d.commonRoot();
        return d;
    }

    private String commonRoot() {
        if (keys.isEmpty()) return "";
        String a = keys.firstKey(), z = keys.lastKey();
        int n = 0, cut = 0;
        while (n < a.length() && n < z.length() && Character.toLowerCase(a.charAt(n)) == Character.toLowerCase(z.charAt(n))) { if (a.charAt(n) == '\\') cut = n; n++; }
        if (n == a.length() && (n == z.length() || z.charAt(n) == '\\')) return a;
        return a.substring(0, cut);
    }

    public static String unescape(String s) { return s.replaceAll("\\\\(.)", "$1"); }
    public static String escape(String s) { return s.replace("\\", "\\\\").replace("\"", "\\\""); }

    /** Readable form of the data, such as "text", 0x0000001f (31) or hex bytes. */
    public static String display(String data) {
        if (data == null) return "";
        if (data.startsWith("\"") && data.endsWith("\"") && data.length() >= 2) return unescape(data.substring(1, data.length() - 1));
        if (data.startsWith("dword:")) {
            try { return "0x" + data.substring(6) + " (" + Long.parseLong(data.substring(6).trim(), 16) + ")"; } catch (NumberFormatException e) { return data; }
        }
        if (data.startsWith("hex(2):") || data.startsWith("hex(7):")) {
            String[] h = data.substring(7).split(",");
            byte[] b = new byte[h.length];
            try { for (int i = 0; i < h.length; i++) b[i] = (byte) Integer.parseInt(h[i].trim(), 16); } catch (NumberFormatException e) { return data; }
            String t = new String(b, StandardCharsets.UTF_16LE);
            while (t.endsWith("\0")) t = t.substring(0, t.length() - 1);
            return t.replace("\0", " | ");
        }
        return data;
    }

    public static String type(String data) {
        if (data == null) return "";
        if (data.startsWith("\"")) return "REG_SZ";
        if (data.startsWith("dword:")) return "REG_DWORD";
        if (data.startsWith("hex(2):")) return "REG_EXPAND_SZ";
        if (data.startsWith("hex(7):")) return "REG_MULTI_SZ";
        if (data.startsWith("hex(b):")) return "REG_QWORD";
        return data.startsWith("hex(0)") ? "REG_NONE" : "REG_BINARY";
    }

    public static RegData live(String path) throws IOException {
        path = path.trim();
        if (!isLive(path)) throw new IOException("Ruta de registro no válida: " + path);
        if (path.endsWith("\\")) path = path.substring(0, path.length() - 1);
        // "query" also works against remote computers, unlike "export".
        Process p = new ProcessBuilder("reg", "query", path, "/s").redirectErrorStream(true).start();
        p.getOutputStream().close();
        byte[] o = p.getInputStream().readAllBytes();
        String t = new String(o, consoleCharset());
        try { if (p.waitFor() != 0 && !t.contains("HKEY_")) throw new IOException(t.trim()); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        RegData d = new RegData();
        TreeMap<String, String> cur = null;
        for (String s : t.split("\\r?\\n")) {
            if (s.startsWith("HKEY_") || s.startsWith("\\\\")) cur = d.keys.computeIfAbsent(s.trim(), x -> new TreeMap<>(String.CASE_INSENSITIVE_ORDER));
            else if (cur != null && s.startsWith("    ")) {
                Matcher m = Pattern.compile("^ {4}(.*?) {4}(REG_\\w+)(?: {4}(.*))?$").matcher(s);
                if (m.matches()) {
                    String n = m.group(1);
                    if (n.startsWith("(") && n.endsWith(")") && !cur.containsKey("")) n = "";
                    cur.put(n, fromQuery(m.group(2), m.group(3) == null ? "" : m.group(3)));
                }
            }
        }
        d.root = full(path);
        return d;
    }

    static Charset consoleCharset() {
        String n = System.getProperty("stdout.encoding", System.getProperty("sun.stdout.encoding", "Cp850"));
        try { return n == null || n.equalsIgnoreCase("UTF-8") ? Charset.forName("Cp850") : Charset.forName(n); } catch (RuntimeException e) { return Charset.defaultCharset(); }
    }

    public static String full(String p) {
        String[][] m = {{"HKLM", "HKEY_LOCAL_MACHINE"}, {"HKCU", "HKEY_CURRENT_USER"}, {"HKCR", "HKEY_CLASSES_ROOT"}, {"HKU", "HKEY_USERS"}, {"HKCC", "HKEY_CURRENT_CONFIG"}};
        for (String[] x : m) {
            Matcher k = Pattern.compile("^(\\\\\\\\[^\\\\]+\\\\)?" + x[0] + "(?=\\\\|$)", Pattern.CASE_INSENSITIVE).matcher(p);
            if (k.find()) return (k.group(1) == null ? "" : k.group(1)) + x[1] + p.substring(k.end());
        }
        return p;
    }

    private static String fromQuery(String type, String v) {
        return switch (type) {
            case "REG_SZ" -> "\"" + escape(v) + "\"";
            case "REG_DWORD" -> String.format("dword:%08x", Long.parseLong(v.replace("0x", ""), 16));
            case "REG_EXPAND_SZ" -> "hex(2):" + hex((v + "\0").getBytes(StandardCharsets.UTF_16LE));
            case "REG_MULTI_SZ" -> "hex(7):" + hex((v.replace("\\0", "\0") + "\0\0").getBytes(StandardCharsets.UTF_16LE));
            case "REG_QWORD" -> {
                long q = Long.parseUnsignedLong(v.replace("0x", ""), 16);
                byte[] b = new byte[8];
                for (int i = 0; i < 8; i++) b[i] = (byte) (q >>> 8 * i);
                yield "hex(b):" + hex(b);
            }
            default -> "hex:" + v.toLowerCase().replaceAll("(..)(?=.)", "$1,");
        };
    }

    private static String hex(byte[] b) {
        StringBuilder r = new StringBuilder();
        for (byte x : b) r.append(r.length() > 0 ? "," : "").append(String.format("%02x", x & 255));
        return r.toString();
    }

    public String export() {
        StringBuilder b = new StringBuilder("Windows Registry Editor Version 5.00\r\n");
        for (Map.Entry<String, TreeMap<String, String>> k : keys.entrySet()) {
            b.append("\r\n[").append(k.getKey()).append("]\r\n");
            for (Map.Entry<String, String> v : k.getValue().entrySet()) b.append(assign(v.getKey(), v.getValue())).append("\r\n");
        }
        return b.toString();
    }

    public static String assign(String name, String data) { return (name.isEmpty() ? "@" : "\"" + escape(name) + "\"") + "=" + data; }
}
