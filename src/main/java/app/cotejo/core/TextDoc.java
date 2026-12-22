package app.cotejo.core;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/** Editable text made of lines with their own terminators, with undo/redo. The last line never has a terminator. */
public final class TextDoc {
    public static final byte NONE = 0, LF = 1, CRLF = 2, CR = 3;

    public record Line(String text, byte eol) {}

    public interface Listener { void changed(int start, int oldCount, int newCount); }

    private record Edit(int start, List<Line> before, List<Line> after, int[] caretBefore, int[] caretAfter, int group, long time) {}

    private final ArrayList<Line> lines = new ArrayList<>();
    private final ArrayDeque<Edit> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
    private final List<Listener> listeners = new ArrayList<>();
    private Edit saved;
    private boolean forcedDirty;
    private int group, groupDepth;
    public Charset charset = StandardCharsets.UTF_8;
    public boolean bom;
    /** Set when the text came from a converter and cannot be written back to the source. */
    public boolean converted;

    public TextDoc() { lines.add(new Line("", NONE)); }

    public TextDoc(String text) { lines.addAll(split(text)); }

    public static List<Line> split(String t) {
        List<Line> r = new ArrayList<>();
        int st = 0, n = t.length();
        for (int i = 0; i < n; i++) {
            char c = t.charAt(i);
            if (c == '\n') { r.add(new Line(t.substring(st, i), LF)); st = i + 1; }
            else if (c == '\r') {
                boolean crlf = i + 1 < n && t.charAt(i + 1) == '\n';
                r.add(new Line(t.substring(st, i), crlf ? CRLF : CR));
                if (crlf) i++;
                st = i + 1;
            }
        }
        r.add(new Line(t.substring(st), NONE));
        return r;
    }

    /** Independent copy of the lines, safe to read from another thread. */
    public TextDoc snapshot() {
        TextDoc d = new TextDoc();
        d.lines.clear();
        d.lines.addAll(lines);
        d.charset = charset;
        d.bom = bom;
        d.converted = converted;
        return d;
    }

    public void addListener(Listener l) { listeners.add(l); }
    public int size() { return lines.size(); }
    public String line(int i) { return lines.get(i).text; }
    public byte eol(int i) { return lines.get(i).eol; }
    public List<Line> copy(int from, int to) { return new ArrayList<>(lines.subList(from, to)); }

    public static String eolText(byte e) { return switch (e) { case LF -> "\n"; case CRLF -> "\r\n"; case CR -> "\r"; default -> ""; }; }

    public byte dominantEol() {
        int[] c = new int[4];
        int n = Math.min(lines.size() - 1, 2000);
        for (int i = 0; i < n; i++) c[lines.get(i).eol]++;
        if (c[1] + c[2] + c[3] == 0) return System.lineSeparator().equals("\r\n") ? CRLF : LF;
        return c[CRLF] >= c[LF] && c[CRLF] >= c[CR] ? CRLF : c[LF] >= c[CR] ? LF : CR;
    }

    public String text() {
        StringBuilder b = new StringBuilder();
        for (Line l : lines) b.append(l.text).append(eolText(l.eol));
        return b.toString();
    }

    public String text(int l1, int c1, int l2, int c2) {
        if (l1 == l2) return line(l1).substring(c1, c2);
        StringBuilder b = new StringBuilder(line(l1).substring(c1)).append(eolText(eol(l1)));
        for (int i = l1 + 1; i < l2; i++) b.append(line(i)).append(eolText(eol(i)));
        return b.append(line(l2), 0, c2).toString();
    }

    public void beginGroup() { if (groupDepth++ == 0) group++; }
    public void endGroup() { groupDepth--; }

    /** Replaces whole lines, keeping the terminator invariants at the end of the document. */
    public void replaceLines(int start, int count, List<Line> now) {
        if (count == 0 && now.isEmpty()) return;
        List<Line> after = new ArrayList<>(now);
        byte def = dominantEol();
        boolean tail = start + count == lines.size();
        if (tail && start > 0 && (count > 0 || !after.isEmpty())) {
            Line prev = lines.get(start - 1);
            start--;
            count++;
            after.add(0, new Line(prev.text, after.isEmpty() ? NONE : prev.eol == NONE ? def : prev.eol));
        }
        if (tail) {
            if (after.isEmpty() || after.get(after.size() - 1).eol != NONE) after.add(new Line("", NONE));
        }
        for (int i = 0; i < after.size(); i++) {
            Line l = after.get(i);
            if (l.eol == NONE && !(tail && i == after.size() - 1)) after.set(i, new Line(l.text, def));
        }
        apply(start, count, after, null, new int[] {Math.min(start, lines.size() - count + after.size() - 1), 0});
    }

    /** Replaces a character range and returns the caret position after the inserted text. */
    public int[] replace(int l1, int c1, int l2, int c2, String text) {
        List<Line> ins = split(text);
        byte def = dominantEol();
        String head = line(l1).substring(0, c1), tail = line(l2).substring(c2);
        byte lastEol = eol(l2);
        List<Line> after = new ArrayList<>(ins.size());
        for (int i = 0; i < ins.size(); i++) {
            String t = ins.get(i).text;
            if (i == 0) t = head + t;
            int col = t.length();
            boolean last = i == ins.size() - 1;
            if (last) {
                after.add(new Line(t + tail, lastEol));
                int[] caret = {l1 + i, col};
                apply(l1, l2 - l1 + 1, after, new int[] {l2, c2}, caret);
                return caret;
            }
            after.add(new Line(t, def));
        }
        throw new IllegalStateException();
    }

    private void apply(int start, int count, List<Line> after, int[] cb, int[] ca) {
        List<Line> before = copy(start, start + count);
        if (before.equals(after)) return;
        Edit e = new Edit(start, before, after, cb != null ? cb : new int[] {start, 0}, ca, groupDepth > 0 ? group : ++group, System.currentTimeMillis());
        Edit top = undo.peek();
        // Merge fast consecutive typing on one line into a single undo step.
        if (groupDepth == 0 && top != null && top != saved && redo.isEmpty() && count == 1 && after.size() == 1 && top.start == start
                && top.before.size() == 1 && top.after.size() == 1 && e.time - top.time < 700
                && Math.abs(after.get(0).text.length() - before.get(0).text.length()) == 1) {
            undo.pop();
            e = new Edit(start, top.before, after, top.caretBefore, ca, top.group, e.time);
        }
        undo.push(e);
        redo.clear();
        set(start, count, after);
    }

    private void set(int start, int count, List<Line> now) {
        List<Line> sub = lines.subList(start, start + count);
        sub.clear();
        lines.addAll(start, now);
        for (Listener l : listeners) l.changed(start, count, now.size());
    }

    public int[] undo() {
        if (undo.isEmpty()) return null;
        int g = undo.peek().group;
        int[] caret = null;
        while (!undo.isEmpty() && undo.peek().group == g) {
            Edit e = undo.pop();
            redo.push(e);
            set(e.start, e.after.size(), e.before);
            caret = e.caretBefore;
        }
        return caret;
    }

    public int[] redo() {
        if (redo.isEmpty()) return null;
        int g = redo.peek().group;
        int[] caret = null;
        while (!redo.isEmpty() && redo.peek().group == g) {
            Edit e = redo.pop();
            undo.push(e);
            set(e.start, e.before.size(), e.after);
            caret = e.caretAfter;
        }
        return caret;
    }

    public boolean isDirty() { return forcedDirty || undo.peek() != saved; }
    public void markSaved() { saved = undo.peek(); forcedDirty = false; }
    public void markDirty() { forcedDirty = true; }
}
