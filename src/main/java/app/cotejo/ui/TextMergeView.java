package app.cotejo.ui;

import app.cotejo.core.Json;
import app.cotejo.core.LineDiff;
import app.cotejo.core.Merge3;
import app.cotejo.core.Merge3.Chunk;
import app.cotejo.core.Merge3.Type;
import app.cotejo.core.TextDoc;
import app.cotejo.vfs.Vfs;
import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.swing.JPanel;
import javax.swing.JSplitPane;

/** Two- or three-way text merge with an editable output. */
final class TextMergeView extends View {
    /** A section of the output and where it came from. */
    private static final class Part {
        final Chunk c;
        int start, count;
        boolean resolved;
        Part(Chunk c) { this.c = c; }
    }

    private final TextSide left = new TextSide(), base = new TextSide(), right = new TextSide(), out = new TextSide();
    private final TextSide[] inputs = {left, base, right};
    private final List<Part> parts = new ArrayList<>();
    /** Lines of left, base and right per display row, plus the part of every row. */
    private int[][] lines = {{}, {}, {}};
    private int[] partOf = {};
    private int current = -1, loading;
    private final FindBar find = new FindBar(() -> out.pane);
    private final JPanel top = new JPanel(new GridLayout(1, 0, 4, 0));
    private final JPanel basePanel;
    private String outputPath = "";
    private boolean building, saved;
    private Act onlyConflicts, showBase;

    TextMergeView(MainFrame f) {
        super(f);
        actions();
        String[] names = {"Izquierda", "Base u original (opcional)", "Derecha"};
        JPanel[] p = new JPanel[3];
        for (int i = 0; i < 3; i++) {
            TextSide s = inputs[i];
            int k = i;
            s.bar = new PathBar(names[i], false, x -> open(s, x));
            CodePane.Rows r = rows(k);
            s.pane.setRows(r);
            s.gutter = new Gutter(s.pane, r, k != 2);
            if (k != 1) {
                s.gutter.button = row -> { int q = row < partOf.length ? partOf[row] : -1; return q >= 0 && (row == 0 || partOf[row - 1] != q) && parts.get(q).c.type != Type.SAME ? "Tomar esta versión" : null; };
                s.gutter.onButton = row -> { current = partOf[row]; take(k == 0 ? "L" : "R"); };
            }
            s.scroll.setRowHeaderView(s.gutter);
            p[i] = s.panel(x -> dropped(x, s));
        }
        basePanel = p[1];
        top.add(p[0]);
        top.add(p[1]);
        top.add(p[2]);
        TextCompareView.JScrollPaneSync.link(left.scroll, base.scroll);
        TextCompareView.JScrollPaneSync.link(left.scroll, right.scroll);
        CodePane.Rows r = outRows();
        out.pane.setRows(r);
        out.gutter = new Gutter(out.pane, r, false);
        out.scroll.setRowHeaderView(out.gutter);
        out.bar = new PathBar("Archivo de salida", false, x -> { outputPath = x; titleChanged(); }, act("file.save", "Guardar resultado", "save", "ctrl S", () -> save(false)));
        JPanel o = new JPanel(new BorderLayout());
        o.add(find, BorderLayout.NORTH);
        o.add(out.panel(x -> {}));
        JSplitPane sp = new JSplitPane(JSplitPane.VERTICAL_SPLIT, top, o);
        sp.setResizeWeight(0.5);
        Overview ov = new Overview(left.scroll, () -> partOf.length, this::kind);
        add(ov, BorderLayout.WEST);
        add(sp);
        javax.swing.SwingUtilities.invokeLater(() -> sp.setDividerLocation(0.5));
        out.pane.onCaret = () -> { out.updateInfo(); int l = out.pane.caretLine(); for (int i = 0; i < parts.size(); i++) if (parts.get(i).c.type != Type.SAME && l >= parts.get(i).start && l < parts.get(i).start + Math.max(1, parts.get(i).count)) { mark(i); return; } };
        for (TextSide s : inputs) s.pane.onCaret = () -> { s.updateInfo(); int l = s.pane.caretLine(); int[] a = lines[s == left ? 0 : s == base ? 1 : 2]; for (int i = 0; i < a.length; i++) if (a[i] == l && parts.get(partOf[i]).c.type != Type.SAME) { mark(partOf[i]); return; } };
        say("Elija los archivos para fusionar");
    }

    private CodePane.Rows rows(int k) {
        return new CodePane.Rows() {
            @Override public int count() { return partOf.length; }
            @Override public int line(int r) { return lines[k][r]; }
            @Override public byte kind(int r) { return (byte) TextMergeView.this.kind(r); }
            @Override public List<LineDiff.Seg> segments(int r) { return List.of(); }
        };
    }

    private CodePane.Rows outRows() {
        return new CodePane.Rows() {
            @Override public int count() { return out.doc.size(); }
            @Override public int line(int r) { return r < out.doc.size() ? r : -1; }
            @Override public byte kind(int r) {
                int lo = 0, hi = parts.size() - 1;
                while (lo <= hi) {
                    int m = (lo + hi) >>> 1;
                    Part p = parts.get(m);
                    if (r < p.start) hi = m - 1; else if (r >= p.start + p.count) lo = m + 1; else return TextMergeView.this.kind(p);
                }
                return 0;
            }
        };
    }

    private int kind(int row) { return row < partOf.length ? kind(parts.get(partOf[row])) : 0; }

    private byte kind(Part p) {
        return switch (p.c.type) {
            case SAME -> 0;
            case LEFT -> Theme.CHANGE_LEFT;
            case RIGHT -> Theme.CHANGE_RIGHT;
            case BOTH -> Theme.CHANGE_BOTH;
            case CONFLICT -> p.resolved ? Theme.RESOLVED : Theme.CONFLICT;
        };
    }

    private void actions() {
        Act saveAs = act("text.saveAs", "Guardar resultado como…", null, "ctrl shift S", () -> save(true));
        Act next = act("nav.next", "Cambio siguiente", "next", "F8", () -> go(1, false)), prev = act("nav.prev", "Cambio anterior", "prev", "F7", () -> go(-1, false));
        Act nc = act("merge.nextConflict", "Conflicto siguiente", null, "ctrl F8", () -> go(1, true)), pc = act("merge.prevConflict", "Conflicto anterior", null, "ctrl F7", () -> go(-1, true));
        Act l = act("merge.left", "Tomar izquierda", "right", "ctrl L", () -> take("L")), r = act("merge.right", "Tomar derecha", "left", "ctrl R", () -> take("R"));
        Act lr = act("merge.leftRight", "Tomar izquierda y luego derecha", null, null, () -> take("LR")), rl = act("merge.rightLeft", "Tomar derecha y luego izquierda", null, null, () -> take("RL"));
        Act b = act("merge.base", "Tomar base", null, null, () -> take("B"));
        Act rebuild = act("view.reload", "Volver a fusionar", "reload", "F5", () -> { if (!dirty() || Ui.confirm(this, "Se perderán los cambios hechos en el resultado.", "Volver a fusionar")) build(); });
        onlyConflicts = toggle("merge.onlyChanges", "Mostrar solo cambios", "diffs", null, false, this::layoutRows);
        showBase = toggle("merge.showBase", "Mostrar la base", null, null, true, this::placeBase);
        Act f = act("edit.find", "Buscar y reemplazar en el resultado", "find", "ctrl F", find::open);
        Act undo = act("edit.undo", "Deshacer", "undo", null, () -> out.pane.undo()), redo = act("edit.redo", "Rehacer", "redo", null, () -> out.pane.redo());
        menu("Fusión", saveAs, rebuild, null, next, prev, nc, pc, null, l, r, lr, rl, b, null, onlyConflicts, showBase);
        menu("Edición", undo, redo, null, f);
        add(toolbar(rebuild, null, prev, next, null, l, r, null, onlyConflicts, f, undo, redo, "", status), BorderLayout.NORTH);
    }

    private void dropped(List<java.io.File> f, TextSide s) {
        if (f.size() == 3) { load(f.get(0).getPath(), f.get(1).getPath(), f.get(2).getPath(), ""); return; }
        open(s, f.get(0).getPath());
    }

    void load(String l, String b, String r, String o) {
        outputPath = o == null ? "" : o;
        out.bar.text(outputPath);
        loading = 1;
        if (!l.isBlank()) { loading++; open(left, l); }
        if (b != null && !b.isBlank()) { loading++; open(base, b); }
        if (!r.isBlank()) { loading++; open(right, r); }
        done();
    }

    private void open(TextSide s, String spec) {
        Ui.bg(() -> s.read(spec), d -> { s.set(d); done(); }, e -> { Ui.error(this, e); done(); });
    }

    private void done() {
        // Merge once, after the last pending file.
        if (loading > 0 && --loading > 0) return;
        if (!left.name().isEmpty() && !right.name().isEmpty()) build();
        titleChanged();
    }

    private boolean three() { return !base.name().isEmpty(); }

    private void build() {
        List<Chunk> chunks = Merge3.merge(three() ? Merge3.lines(base.doc) : null, Merge3.lines(left.doc), Merge3.lines(right.doc));
        parts.clear();
        List<TextDoc.Line> text = new ArrayList<>();
        int rows = 0;
        for (Chunk c : chunks) rows += Math.max(c.leftEnd - c.leftStart, Math.max(c.rightEnd - c.rightStart, c.baseEnd - c.baseStart));
        lines = new int[3][rows];
        partOf = new int[rows];
        int q = 0;
        for (Chunk c : chunks) {
            Part p = new Part(c);
            List<TextDoc.Line> t = content(c, switch (c.type) { case RIGHT -> "R"; case CONFLICT -> "C"; default -> "L"; });
            p.start = text.size();
            p.count = t.size();
            text.addAll(t);
            int n = Math.max(c.leftEnd - c.leftStart, Math.max(c.rightEnd - c.rightStart, c.baseEnd - c.baseStart));
            for (int i = 0; i < n; i++, q++) {
                partOf[q] = parts.size();
                lines[0][q] = c.leftStart + i < c.leftEnd ? c.leftStart + i : -1;
                lines[1][q] = c.baseStart + i < c.baseEnd ? c.baseStart + i : -1;
                lines[2][q] = c.rightStart + i < c.rightEnd ? c.rightStart + i : -1;
            }
            parts.add(p);
        }
        TextDoc d = new TextDoc();
        building = true;
        byte eol = left.doc.dominantEol();
        for (int i = 0; i < text.size() - 1; i++) if (text.get(i).eol() == TextDoc.NONE) text.set(i, new TextDoc.Line(text.get(i).text(), eol));
        d.replaceLines(0, 1, text);
        d.charset = left.doc.charset;
        d.bom = left.doc.bom;
        d.markDirty();
        out.doc = d;
        out.grammar = left.grammar;
        out.label = "Resultado";
        out.pane.setDocument(d, left.grammar);
        out.pane.setRows(outRows());
        d.addListener((s, o, n) -> { if (out.doc == d) edited(s, o, n); });
        building = false;
        saved = false;
        showBase.set(three());
        placeBase();
        layoutRows();
        layoutOut();
        current = -1;
        summary();
        if (parts.stream().anyMatch(p -> p.c.type == Type.CONFLICT)) go(1, true); else go(1, false);
        titleChanged();
    }

    private List<TextDoc.Line> content(Chunk c, String what) {
        List<TextDoc.Line> r = new ArrayList<>();
        if (what.equals("C")) return Merge3.conflict(c, three() ? base.doc : null, left.doc, right.doc);
        for (char k : what.toCharArray()) r.addAll(k == 'L' ? left.doc.copy(c.leftStart, c.leftEnd) : k == 'R' ? right.doc.copy(c.rightStart, c.rightEnd) : base.doc.copy(c.baseStart, c.baseEnd));
        return r;
    }

    private void edited(int start, int old, int now) {
        int delta = now - old, end = start + old;
        if (!building && delta != 0) {
            boolean placed = false;
            for (Part p : parts) {
                int e = p.start + p.count;
                if (p.start >= end && !(p.start == end && old == 0 && !placed)) p.start += delta;
                else if (e > start || p.start == start) {
                    // The edit touches this part: it absorbs the change, and later parts follow it.
                    if (!placed) { p.count = Math.max(0, p.count + delta); placed = true; if (p.start > start) p.start = start; }
                    else { int cut = Math.min(p.count, Math.max(0, end - p.start)); p.start = end + delta; p.count -= cut; }
                }
            }
        }
        if (!building) for (Part p : parts) if (p.c.type == Type.CONFLICT) p.resolved = !hasMarkers(p);
        out.pane.rescan();
        layoutOut();
        out.updateInfo();
        summary();
        titleChanged();
    }

    private boolean hasMarkers(Part p) {
        for (int i = p.start; i < Math.min(out.doc.size(), p.start + p.count); i++) { String s = out.doc.line(i); if (s.startsWith("<<<<<<< ") || s.startsWith(">>>>>>> ")) return true; }
        return false;
    }

    private void placeBase() {
        if (showBase.on() == (basePanel.getParent() != null)) return;
        if (showBase.on()) top.add(basePanel, 1); else top.remove(basePanel);
        top.revalidate();
        top.repaint();
    }

    private void layoutRows() {
        CodePane.Layout l = new CodePane.Layout();
        l.vis = java.util.stream.IntStream.range(0, partOf.length).filter(i -> !onlyConflicts.on() || parts.get(partOf[i]).c.type != Type.SAME).toArray();
        for (int i = 0; i < 3; i++) { inputs[i].pane.setRows(rows(i)); inputs[i].pane.setLayoutModel(l); inputs[i].gutter.revalidate(); inputs[i].gutter.repaint(); }
    }

    private void layoutOut() { out.pane.setLayoutModel(CodePane.Layout.all(out.doc.size())); out.gutter.revalidate(); out.gutter.repaint(); for (TextSide s : inputs) { s.pane.repaint(); s.gutter.repaint(); } }

    private int pending() { int n = 0; for (Part p : parts) if (p.c.type == Type.CONFLICT && !p.resolved) n++; return n; }

    private void summary() {
        int ch = 0;
        for (Part p : parts) if (p.c.type != Type.SAME) ch++;
        int c = pending();
        say(ch + " cambios, " + (c == 0 ? "sin conflictos pendientes" : c + (c == 1 ? " conflicto pendiente" : " conflictos pendientes")));
        status.setForeground(c > 0 ? Theme.get("textDiff") : null);
    }

    private void mark(int i) {
        current = i;
        int a = -1, b = -1;
        for (int r = 0; r < partOf.length; r++) if (partOf[r] == i) { if (a < 0) a = r; b = r + 1; }
        for (TextSide s : inputs) { s.gutter.currentStart = a; s.gutter.currentEnd = b; s.gutter.repaint(); }
        out.gutter.currentStart = parts.get(i).start;
        out.gutter.currentEnd = parts.get(i).start + parts.get(i).count;
        out.gutter.repaint();
    }

    private void go(int dir, boolean conflicts) {
        for (int i = current < 0 ? (dir > 0 ? 0 : parts.size() - 1) : current + dir; i >= 0 && i < parts.size(); i += dir) {
            Part p = parts.get(i);
            if (p.c.type == Type.SAME || conflicts && (p.c.type != Type.CONFLICT || p.resolved)) continue;
            show(i);
            return;
        }
        if (current >= 0) say(conflicts ? "No hay más conflictos en esa dirección" : "No hay más cambios en esa dirección");
    }

    private void show(int i) {
        Part p = parts.get(i);
        out.pane.caret(Math.min(p.start, out.doc.size() - 1), 0, false);
        out.pane.reveal(true);
        mark(i);
        int[] vis = left.pane.layoutModel().vis;
        for (int v = 0; v < vis.length; v++) if (partOf[vis[v]] == i) {
            int y = v * left.pane.lineHeight(), h = left.scroll.getViewport().getHeight();
            left.scroll.getVerticalScrollBar().setValue(Math.max(0, y - h / 3));
            break;
        }
        if (isShowing()) out.pane.requestFocusInWindow();
    }

    private void take(String what) {
        if (current < 0 || current >= parts.size()) { say("Coloque el cursor en un cambio"); return; }
        if (what.equals("B") && !three()) { say("Esta fusión no tiene base"); return; }
        Part p = parts.get(current);
        int i = current;
        out.doc.replaceLines(p.start, p.count, content(p.c, what));
        p.resolved = true;
        summary();
        mark(i);
        layoutOut();
    }

    private void save(boolean as) {
        int n = pending();
        if (n > 0 && !Ui.confirm(this, "Quedan " + n + " conflictos sin resolver. Se guardarán con marcas <<<<<<< en el texto.", "Guardar con marcas")) return;
        try { out.file = outputPath.isBlank() ? null : Vfs.resolve(outputPath); } catch (java.io.IOException e) { Ui.error(this, e); return; }
        if (out.file != null && out.file.exists() && !saved && out.file.modified() != 0) out.markSeen();
        if (out.save(this, as)) { saved = true; outputPath = out.file.path(); frame.mergeSaved(this, n == 0); }
        titleChanged();
    }

    @Override String type() { return "textmerge"; }
    @Override String icon() { return "merge"; }
    @Override String title() { return left.name().isEmpty() ? "Fusión de texto" : "Fusión: " + left.name(); }
    @Override Map<String, Object> session() {
        Map<String, Object> m = base();
        m.put("left", left.path());
        m.put("base", base.path());
        m.put("right", right.path());
        m.put("output", outputPath);
        return m;
    }
    @Override void restore(Map<String, Object> s) { load(Json.str(s, "left", ""), Json.str(s, "base", ""), Json.str(s, "right", ""), Json.str(s, "output", "")); }
    @Override boolean dirty() { return !parts.isEmpty() && out.doc.isDirty(); }
    @Override boolean saveAll() { save(false); return !out.doc.isDirty(); }
    @Override void settingsChanged() { for (TextSide s : new TextSide[] {left, base, right, out}) { s.pane.updateFont(); s.pane.rescan(); } if (partOf.length > 0) { layoutRows(); layoutOut(); } }
}
