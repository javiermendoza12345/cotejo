package app.cotejo.core;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/** Reads the version resource and header facts of Windows executables. */
public final class PeVersion {
    private final ByteBuffer b;
    private final Map<String, String> out = new LinkedHashMap<>();
    private int rva, raw;

    private PeVersion(byte[] d) { b = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN); }

    public static Map<String, String> read(byte[] data) {
        PeVersion p = new PeVersion(data);
        try {
            p.parse();
        } catch (RuntimeException e) {
            p.out.put("Error", "No es un ejecutable de Windows válido");
        }
        return p.out;
    }

    private void parse() {
        if (b.getShort(0) != 0x5A4D) { out.put("Error", "No es un ejecutable de Windows"); return; }
        int pe = b.getInt(0x3C);
        if (b.getInt(pe) != 0x4550) { out.put("Error", "Cabecera PE no encontrada"); return; }
        int machine = b.getShort(pe + 4) & 0xffff, sections = b.getShort(pe + 6) & 0xffff, optSize = b.getShort(pe + 20) & 0xffff, opt = pe + 24;
        boolean plus = (b.getShort(opt) & 0xffff) == 0x20b;
        out.put("Arquitectura", switch (machine) { case 0x14c -> "x86"; case 0x8664 -> "x64"; case 0xaa64 -> "ARM64"; default -> String.format("0x%04x", machine); });
        out.put("Compilado", String.format("0x%08x", b.getInt(pe + 8)));
        out.put("Subsistema", String.valueOf(b.getShort(opt + 68)));
        int dir = b.getInt(opt + (plus ? 112 : 96) + 16);
        if (dir == 0) return;
        for (int i = 0; i < sections; i++) {
            int s = opt + optSize + i * 40, va = b.getInt(s + 12), size = Math.max(b.getInt(s + 8), b.getInt(s + 16));
            if (dir >= va && dir < va + size) { rva = va; raw = b.getInt(s + 20); }
        }
        int base = dir - rva + raw;
        int type = find(base, base, 16);
        if (type < 0) return;
        int name = first(base, type), lang = name < 0 ? -1 : first(base, name);
        if (lang < 0) return;
        int off = b.getInt(lang) - rva + raw, size = b.getInt(lang + 4);
        block(off, off + size);
    }

    private int entries(int d) { return (b.getShort(d + 12) & 0xffff) + (b.getShort(d + 14) & 0xffff); }

    private int find(int base, int d, int id) {
        for (int i = 0; i < entries(d); i++) if (b.getInt(d + 16 + i * 8) == id) return base + (b.getInt(d + 20 + i * 8) & 0x7fffffff);
        return -1;
    }

    private int first(int base, int d) { return entries(d) == 0 ? -1 : base + (b.getInt(d + 20) & 0x7fffffff); }

    /** Walks the nested VS_VERSIONINFO structure. */
    private void block(int p, int end) {
        int len = b.getShort(p) & 0xffff, vlen = b.getShort(p + 2) & 0xffff, type = b.getShort(p + 4);
        if (len == 0) return;
        int stop = Math.min(end, p + len), q = p + 6;
        StringBuilder k = new StringBuilder();
        for (char c; (c = b.getChar(q)) != 0; q += 2) k.append(c);
        q = align(p, q + 2);
        String key = k.toString();
        if (key.equals("VS_VERSION_INFO") && vlen >= 52) {
            out.put("Versión de archivo (binaria)", ver(b.getInt(q + 8), b.getInt(q + 12)));
            out.put("Versión de producto (binaria)", ver(b.getInt(q + 16), b.getInt(q + 20)));
        } else if (vlen > 0 && type == 1) {
            int n = Math.min(vlen * 2, stop - q);
            byte[] v = new byte[Math.max(0, n)];
            for (int i = 0; i < v.length; i++) v[i] = b.get(q + i);
            String s = new String(v, StandardCharsets.UTF_16LE);
            int z = s.indexOf('\0');
            out.put(key, z >= 0 ? s.substring(0, z) : s);
            return;
        }
        q = align(p, q + (type == 1 ? vlen * 2 : vlen));
        while (q + 6 < stop) {
            int l = b.getShort(q) & 0xffff;
            if (l == 0) break;
            if (!key.equals("VarFileInfo")) block(q, stop);
            q = align(p, q + l);
        }
    }

    private static int align(int base, int q) { return base + (q - base + 3 & ~3); }

    private static String ver(int hi, int lo) { return (hi >>> 16) + "." + (hi & 0xffff) + "." + (lo >>> 16) + "." + (lo & 0xffff); }
}
