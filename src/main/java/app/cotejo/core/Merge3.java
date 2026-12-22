package app.cotejo.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Three-way (or two-way, without an ancestor) merge of line sequences. */
public final class Merge3 {
    public enum Type { SAME, LEFT, RIGHT, BOTH, CONFLICT }

    public static final class Chunk {
        public Type type;
        public int baseStart, baseEnd, leftStart, leftEnd, rightStart, rightEnd;

        Chunk(Type t, int bs, int be, int ls, int le, int rs, int re) {
            type = t;
            baseStart = bs; baseEnd = be; leftStart = ls; leftEnd = le; rightStart = rs; rightEnd = re;
        }
    }

    private Merge3() {}

    public static List<Chunk> merge(String[] base, String[] left, String[] right) {
        Map<Object, Integer> ids = new HashMap<>();
        int[] l = Diff.ids(left, ids), r = Diff.ids(right, ids);
        if (base == null) return two(l, r);
        int[] b = Diff.ids(base, ids);
        List<Diff.Block> dl = Diff.diff(b, l), dr = Diff.diff(b, r);
        List<Chunk> out = new ArrayList<>();
        int i = 0, j = 0, pos = 0, offL = 0, offR = 0;
        while (i < dl.size() || j < dr.size()) {
            Diff.Block x = i < dl.size() ? dl.get(i) : null, y = j < dr.size() ? dr.get(j) : null;
            int s = Math.min(x != null ? x.aStart() : Integer.MAX_VALUE, y != null ? y.aStart() : Integer.MAX_VALUE), e = s;
            int nl = offL, nr = offR;
            boolean hl = false, hr = false, grown = true;
            while (grown) {
                grown = false;
                if (i < dl.size() && dl.get(i).aStart() <= e) {
                    Diff.Block k = dl.get(i++);
                    e = Math.max(e, k.aEnd());
                    nl += (k.bEnd() - k.bStart()) - (k.aEnd() - k.aStart());
                    hl = grown = true;
                }
                if (j < dr.size() && dr.get(j).aStart() <= e) {
                    Diff.Block k = dr.get(j++);
                    e = Math.max(e, k.aEnd());
                    nr += (k.bEnd() - k.bStart()) - (k.aEnd() - k.aStart());
                    hr = grown = true;
                }
            }
            if (s > pos) out.add(new Chunk(Type.SAME, pos, s, pos + offL, s + offL, pos + offR, s + offR));
            Chunk c = new Chunk(hl && hr ? Type.CONFLICT : hl ? Type.LEFT : Type.RIGHT, s, e, s + offL, e + nl, s + offR, e + nr);
            if (c.type == Type.CONFLICT && Arrays.equals(l, c.leftStart, c.leftEnd, r, c.rightStart, c.rightEnd)) c.type = Type.BOTH;
            out.add(c);
            offL = nl;
            offR = nr;
            pos = e;
        }
        if (pos < b.length) out.add(new Chunk(Type.SAME, pos, b.length, pos + offL, l.length, pos + offR, r.length));
        return out;
    }

    private static List<Chunk> two(int[] l, int[] r) {
        List<Chunk> out = new ArrayList<>();
        int i = 0, j = 0;
        for (Diff.Block k : Diff.diff(l, r)) {
            if (k.aStart() > i) out.add(new Chunk(Type.SAME, 0, 0, i, k.aStart(), j, k.bStart()));
            Type t = k.aStart() == k.aEnd() ? Type.RIGHT : k.bStart() == k.bEnd() ? Type.LEFT : Type.CONFLICT;
            out.add(new Chunk(t, 0, 0, k.aStart(), k.aEnd(), k.bStart(), k.bEnd()));
            i = k.aEnd();
            j = k.bEnd();
        }
        if (i < l.length) out.add(new Chunk(Type.SAME, 0, 0, i, l.length, j, r.length));
        return out;
    }

    public record Auto(TextDoc output, int conflicts) {}

    /** Merges whole documents; conflicts are written with standard markers. */
    public static Auto auto(TextDoc base, TextDoc left, TextDoc right) {
        List<TextDoc.Line> out = new ArrayList<>();
        int conflicts = 0;
        for (Chunk c : merge(base == null ? null : lines(base), lines(left), lines(right))) {
            if (c.type == Type.CONFLICT) {
                conflicts++;
                out.addAll(conflict(c, base, left, right));
            } else if (c.type == Type.RIGHT) out.addAll(right.copy(c.rightStart, c.rightEnd));
            else out.addAll(left.copy(c.leftStart, c.leftEnd));
        }
        TextDoc d = new TextDoc();
        d.replaceLines(0, 1, terminated(out, left.dominantEol()));
        d.charset = left.charset;
        d.bom = left.bom;
        return new Auto(d, conflicts);
    }

    /** Only the last line may lack a terminator. */
    static List<TextDoc.Line> terminated(List<TextDoc.Line> l, byte eol) {
        for (int i = 0; i < l.size() - 1; i++) if (l.get(i).eol() == TextDoc.NONE) l.set(i, new TextDoc.Line(l.get(i).text(), eol));
        return l;
    }

    public static List<TextDoc.Line> conflict(Chunk c, TextDoc base, TextDoc left, TextDoc right) {
        byte e = left.dominantEol();
        List<TextDoc.Line> out = new ArrayList<>();
        out.add(new TextDoc.Line("<<<<<<< IZQUIERDA", e));
        out.addAll(left.copy(c.leftStart, c.leftEnd));
        if (base != null) {
            out.add(new TextDoc.Line("||||||| BASE", e));
            out.addAll(base.copy(c.baseStart, c.baseEnd));
        }
        out.add(new TextDoc.Line("=======", e));
        out.addAll(right.copy(c.rightStart, c.rightEnd));
        out.add(new TextDoc.Line(">>>>>>> DERECHA", e));
        out.replaceAll(l -> l.eol() == TextDoc.NONE ? new TextDoc.Line(l.text(), e) : l);
        return out;
    }

    public static String[] lines(TextDoc d) {
        String[] r = new String[d.size()];
        for (int i = 0; i < r.length; i++) r[i] = d.line(i);
        return r;
    }
}
