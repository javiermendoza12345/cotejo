package app.cotejo.core;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/** Converts Delphi binary form files (TPF0 streams) to their text form. */
final class DfmText {
    private final ByteBuffer b;
    private final StringBuilder o = new StringBuilder();

    private DfmText(byte[] d, int at) { b = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN); b.position(at); }

    private static int start(byte[] d) {
        int n = Math.min(d.length - 4, 300);
        if (n < 0 || (d[0] & 255) != 0xFF && d[0] != 'T') return -1;
        for (int i = 0; i <= n; i++) if (d[i] == 'T' && d[i + 1] == 'P' && d[i + 2] == 'F' && d[i + 3] == '0') return i + 4;
        return -1;
    }

    static boolean isBinary(byte[] d) { return start(d) >= 0; }

    static String convert(byte[] d) {
        DfmText t = new DfmText(d, start(d));
        try { t.object(""); } catch (RuntimeException e) { t.o.append("\n(formulario dañado)\n"); }
        return t.o.toString();
    }

    private String shortStr() {
        byte[] s = new byte[b.get() & 255];
        b.get(s);
        return new String(s, StandardCharsets.UTF_8);
    }

    private void object(String in) {
        String kind = "object";
        int p = b.get(b.position()) & 255;
        String pos = "";
        if ((p & 0xF0) == 0xF0) {
            b.get();
            if ((p & 1) != 0) kind = "inherited";
            if ((p & 4) != 0) kind = "inline";
            if ((p & 2) != 0) pos = " [" + value("") + "]";
        }
        String cls = shortStr(), name = shortStr();
        o.append(in).append(kind).append(' ').append(name.isEmpty() ? "" : name + ": ").append(cls).append(pos).append('\n');
        while (b.get(b.position()) != 0) { String n = shortStr(); o.append(in).append("  ").append(n).append(" = ").append(value(in + "  ")).append('\n'); }
        b.get();
        while (b.get(b.position()) != 0) object(in + "  ");
        b.get();
        o.append(in).append("end\n");
    }

    private String quoted(String s) { return "'" + s.replace("'", "''").replace("\r", "'#13'").replace("\n", "'#10'") + "'"; }

    private String value(String in) {
        int t = b.get() & 255;
        switch (t) {
            case 0: return "nil";
            case 1: {
                StringBuilder s = new StringBuilder("(");
                while (b.get(b.position()) != 0) s.append('\n').append(in).append("  ").append(value(in + "  "));
                b.get();
                return s.append(')').toString();
            }
            case 2: return String.valueOf(b.get());
            case 3: return String.valueOf(b.getShort());
            case 4: return String.valueOf(b.getInt());
            case 5: { byte[] x = new byte[10]; b.get(x); return "ext:" + hex(x); }
            case 6: return quoted(shortStr());
            case 7: return shortStr();
            case 8: return "False";
            case 9: return "True";
            case 10: { byte[] x = new byte[b.getInt()]; b.get(x); return "{" + hex(x).replaceAll("(.{64})(?=.)", "$1\n" + in + "  ") + "}"; }
            case 11: {
                StringBuilder s = new StringBuilder("[");
                for (String e; !(e = shortStr()).isEmpty();) s.append(s.length() > 1 ? ", " : "").append(e);
                return s.append(']').toString();
            }
            case 12: case 20: { byte[] x = new byte[b.getInt()]; b.get(x); return quoted(new String(x, t == 20 ? StandardCharsets.UTF_8 : TextIO.ANSI)); }
            case 13: return "Null";
            case 14: {
                StringBuilder s = new StringBuilder("<");
                while (b.get(b.position()) != 0) {
                    if (b.get(b.position()) >= 2 && b.get(b.position()) <= 4) value(in);
                    b.get();
                    s.append('\n').append(in).append("  item");
                    while (b.get(b.position()) != 0) { String n = shortStr(); s.append('\n').append(in).append("    ").append(n).append(" = ").append(value(in + "    ")); }
                    b.get();
                    s.append('\n').append(in).append("  end");
                }
                b.get();
                return s.append('>').toString();
            }
            case 15: return String.valueOf(b.getFloat());
            case 16: case 17: return String.valueOf(b.getLong() / (t == 16 ? 10000.0 : 1));
            case 18: { byte[] x = new byte[b.getInt() * 2]; b.get(x); return quoted(new String(x, StandardCharsets.UTF_16LE)); }
            case 19: return String.valueOf(b.getLong());
            case 21: return String.valueOf(b.getDouble());
            default: throw new IllegalStateException("unknown value type " + t);
        }
    }

    private static String hex(byte[] x) { StringBuilder s = new StringBuilder(); for (byte v : x) s.append(String.format("%02X", v)); return s.toString(); }
}
