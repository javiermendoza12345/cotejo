package app.cotejo.ui;

import app.cotejo.core.Alignment;
import app.cotejo.core.Analysis;
import app.cotejo.core.Grammar;
import app.cotejo.core.Json;
import app.cotejo.core.LineDiff;
import app.cotejo.core.Patch;
import app.cotejo.core.Report;
import app.cotejo.core.Settings;
import app.cotejo.core.TextDoc;
import app.cotejo.core.TextRules;
import java.awt.BorderLayout;
import java.io.File;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.swing.BorderFactory;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JSplitPane;
import javax.swing.JTextField;
import javax.swing.Timer;

/** Side-by-side text comparison with editing. */
final class TextCompareView extends View {
    private static final int ALL = 0, DIFFS = 1, CONTEXT = 2, SAME = 3;

    private final TextSide left = new TextSide(), right = new TextSide();
    private TextSide active = left;
    private TextRules rules = Settings.textRules();
    private Analysis la, ra;
    private Alignment al;
    private List<Alignment.Section> sections = List.of();
    private final List<int[]> manual = new ArrayList<>();
    private final Set<String> ignored = new HashSet<>();
    private final Map<Integer, LineDiff.Result> inline = new HashMap<>();
    private final JPanel body = new JPanel(new BorderLayout());
    private final JSplitPane split;
    private final LineDetails details = new LineDetails();
    private final FindBar find = new FindBar(() -> active.pane);
    private final Overview overview;
    private final Timer recompare = new Timer(250, e -> compare(false));
    private int version, mode;
    private Act copyR, copyL, hideMinor, wrap, showAll, showDiffs, showContext, showSame;
    private boolean readOnly;

    TextCompareView(MainFrame f) {
        super(f);
        recompare.setRepeats(false);
        actions();
        side(left, true);
        side(right, false);
        JScrollPaneSync.link(left.scroll, right.scroll);
        overview = new Overview(left.scroll, () -> left.pane.layoutModel().vis.length, i -> kind(left.pane.layoutModel().vis[i]));
        split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left.panel(x -> dropped(x, true)), right.panel(x -> dropped(x, false)));
        split.setResizeWeight(0.5);
        split.setBorder(null);
        body.add(find, BorderLayout.NORTH);
        body.add(overview, BorderLayout.WEST);
        body.add(split);
        body.add(details, BorderLayout.SOUTH);
        details.setVisible(Settings.bool("lineDetails", true));
        add(body);
        left.scroll.getViewport().addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override public void componentResized(java.awt.event.ComponentEvent e) { if (wrap.on()) relayout(); }
        });
        javax.swing.SwingUtilities.invokeLater(() -> split.setDividerLocation(0.5));
        al = Alignment.of(la = analysis(left, true), ra = analysis(right, false), rules, manual);
    }

    /** Two scroll panes that move together. */
    static final class JScrollPaneSync {
        static void link(javax.swing.JScrollPane a, javax.swing.JScrollPane b) {
            b.getVerticalScrollBar().setModel(a.getVerticalScrollBar().getModel());
            boolean[] busy = {false};
            for (var p : new javax.swing.JScrollPane[][] {{a, b}, {b, a}}) p[0].getHorizontalScrollBar().addAdjustmentListener(e -> {
                if (busy[0]) return;
                busy[0] = true;
                p[1].getHorizontalScrollBar().setValue(e.getValue());
                busy[0] = false;
            });
        }
    }

    private Analysis analysis(TextSide s, boolean l) { return new Analysis(s.doc, s.grammar, rules, l); }

    private void side(TextSide s, boolean l) {
        s.bar = new PathBar(l ? "Archivo izquierdo" : "Archivo derecho", false, p -> open(p, l), act(l ? "text.saveLeft" : "text.saveRight", l ? "Guardar izquierda" : "Guardar derecha", "save", null, () -> { s.save(this, false); titleChanged(); }));
        CodePane.Rows rows = rowsOf(l);
        s.pane.setRows(rows);
        s.gutter = new Gutter(s.pane, rows, l);
        s.gutter.button = r -> { Alignment.Section x = startingAt(r); return x == null || readOnly || target(!l).doc.converted ? null : l ? "Copiar sección a la derecha" : "Copiar sección a la izquierda"; };
        s.gutter.onButton = r -> copyRows(startingAt(r).start(), startingAt(r).end(), l);
        s.scroll.setRowHeaderView(s.gutter);
        s.pane.onFocus = () -> { active = s; caretMoved(); };
        s.pane.onCaret = this::caretMoved;
        s.pane.setComponentPopupMenu(null);
        s.pane.setComponentPopupMenu(contextMenu());
    }

    private TextSide target(boolean l) { return l ? left : right; }

    private Alignment.Section startingAt(int row) {
        for (Alignment.Section s : sections) { if (s.start() == row) return visible(s) ? s : null; if (s.start() > row) return null; }
        return null;
    }

    private boolean visible(Alignment.Section s) { return s.important() || !hideMinor.on(); }

    /** Row state after applying the user's ignored rows and the "hide unimportant" switch. */
    private byte kind(int r) {
        if (r >= al.rows) return Alignment.SAME;
        byte k = al.kind[r];
        return !Alignment.important(k) && hideMinor.on() ? Alignment.SAME : k;
    }

    private LineDiff.Result inline(int r) {
        byte k = kind(r);
        if (k == Alignment.SAME || al.left[r] < 0 || al.right[r] < 0) return null;
        int l = al.left[r], q = al.right[r];
        if (l >= left.doc.size() || q >= right.doc.size() || left.doc.line(l).length() + right.doc.line(q).length() > 20_000) return null;
        return inline.computeIfAbsent(r, x -> {
            // Lines being edited may be newer than the analysis; their masks are not reliable then.
            boolean fresh = l < la.size() && q < ra.size() && la.text(l).equals(left.doc.line(l)) && ra.text(q).equals(right.doc.line(q));
            return LineDiff.of(left.doc.line(l), right.doc.line(q), fresh ? la.mask(l) : new boolean[0], fresh ? ra.mask(q) : new boolean[0], rules);
        });
    }

    // --- commands ---

    private void actions() {
        Act save = act("file.save", "Guardar", "save", "ctrl S", () -> { active.save(this, false); titleChanged(); });
        Act saveAs = act("text.saveAs", "Guardar como…", null, "ctrl shift S", () -> { active.save(this, true); titleChanged(); });
        Act reload = act("view.reload", "Volver a cargar", "reload", "F5", this::reload);
        Act swap = act("view.swap", "Intercambiar lados", "swap", null, this::swap);
        Act next = act("nav.next", "Diferencia siguiente", "next", "F8", () -> go(true));
        Act prev = act("nav.prev", "Diferencia anterior", "prev", "F7", () -> go(false));
        copyR = act("copy.right", "Copiar sección a la derecha", "right", "ctrl R", () -> copyCurrent(true));
        copyL = act("copy.left", "Copiar sección a la izquierda", "left", "ctrl L", () -> copyCurrent(false));
        Act allR = act("copy.allRight", "Copiar todo a la derecha", null, null, () -> copyRows(0, al.rows, true));
        Act allL = act("copy.allLeft", "Copiar todo a la izquierda", null, null, () -> copyRows(0, al.rows, false));
        Act lineR = act("copy.lineRight", "Copiar líneas seleccionadas a la derecha", null, "ctrl shift R", () -> copyLines(true));
        Act lineL = act("copy.lineLeft", "Copiar líneas seleccionadas a la izquierda", null, "ctrl shift L", () -> copyLines(false));
        showAll = toggle("show.all", "Mostrar todo", "all", null, true, () -> mode(ALL));
        showDiffs = toggle("show.diffs", "Mostrar diferencias", "diffs", null, false, () -> mode(DIFFS));
        showContext = toggle("show.context", "Mostrar diferencias con contexto", "context", null, false, () -> mode(CONTEXT));
        showSame = toggle("show.same", "Mostrar iguales", "same", null, false, () -> mode(SAME));
        exclusive(showAll, showDiffs, showContext, showSame);
        hideMinor = toggle("text.ignoreMinor", "Ignorar diferencias menores", "minor", null, false, () -> { relayout(); caretMoved(); summary(); });
        wrap = toggle("text.wrap", "Ajustar líneas largas", null, "alt W", Settings.bool("wrap", false), () -> { Settings.put("wrap", wrap.on()); relayout(); });
        Act ws = toggle("text.whitespace", "Mostrar espacios y saltos", null, null, false, () -> {});
        ws.addPropertyChangeListener(e -> { left.pane.showWhitespace = right.pane.showWhitespace = ws.on(); left.pane.repaint(); right.pane.repaint(); });
        Act det = toggle("text.details", "Detalle de la línea", null, null, Settings.bool("lineDetails", true), () -> {});
        det.addPropertyChangeListener(e -> { Settings.put("lineDetails", det.on()); details.setVisible(det.on()); });
        Act rl = act("text.rules", "Reglas de comparación…", "rules", null, this::editRules);
        Act f = act("edit.find", "Buscar y reemplazar", "find", "ctrl F", find::open);
        Act fn = act("edit.findNext", "Buscar siguiente", null, "F3", () -> find.next(true));
        Act fp = act("edit.findPrev", "Buscar anterior", null, "shift F3", () -> find.next(false));
        Act gt = act("edit.goto", "Ir a la línea…", null, "ctrl G", this::gotoLine);
        Act align = act("text.align", "Alinear con la línea del otro lado", null, "ctrl M", this::alignManually);
        Act sep = act("text.unalign", "Quitar alineación manual", null, null, () -> { manual.clear(); compare(false); });
        Act ign = act("text.ignore", "Ignorar estas diferencias", null, null, this::ignoreSelection);
        Act unign = act("text.unignore", "Dejar de ignorar", null, null, () -> { ignored.clear(); compare(false); });
        Act rep = act("text.replacement", "Tratar este cambio como equivalente…", null, null, this::addReplacement);
        Act report = act("view.report", "Informe HTML…", "report", null, this::report);
        Act print = act("view.print", "Imprimir…", null, "ctrl P", () -> Printer.print(this, Report.text(left.path(), right.path(), left.doc, right.doc, left.grammar, rules, mode == ALL ? -1 : 3)));
        Act patch = act("text.patch", "Exportar parche…", "patch", null, this::exportPatch);
        Act html = act("text.html", "Vista HTML con formato", null, null, () -> frame.addView(new HtmlView(frame, left.name(), left.doc.text(), right.name(), right.doc.text())));
        Act undo = act("edit.undo", "Deshacer", "undo", null, () -> active.pane.undo());
        Act redo = act("edit.redo", "Rehacer", "redo", null, () -> active.pane.redo());
        Act clipL = act("text.clipLeft", "Pegar portapapeles a la izquierda", null, null, () -> clipboard(left));
        Act clipR = act("text.clipRight", "Pegar portapapeles a la derecha", null, null, () -> clipboard(right));
        JMenu marks = new JMenu("Marcadores");
        for (int i = 1; i <= 9; i++) {
            int n = i;
            marks.add(new JMenuItem(act("mark.set" + i, "Poner marcador " + i, null, "ctrl shift " + i, () -> { active.gutter.bookmarks.put(n, active.pane.caretLine()); active.gutter.repaint(); })));
        }
        JMenu goMarks = new JMenu("Ir al marcador");
        for (int i = 1; i <= 9; i++) {
            int n = i;
            goMarks.add(new JMenuItem(act("mark.go" + i, "Marcador " + i, null, "ctrl " + i, () -> { Integer l = active.gutter.bookmarks.get(n); if (l != null && l < active.doc.size()) { active.pane.caret(l, 0, false); active.pane.reveal(true); } })));
        }
        JMenu enc = new JMenu("Codificación del lado activo"), gram = new JMenu("Formato del lado activo");
        for (String e : new String[] {"Automática", "UTF-8", "UTF-8 con BOM", "windows-1252", "ISO-8859-1", "ISO-8859-15", "UTF-16LE", "UTF-16BE", "IBM850", "Shift_JIS", "GB18030", "Big5", "EUC-KR", "windows-1251"}) {
            JMenuItem it = new JMenuItem(e);
            it.addActionListener(x -> encoding(e));
            enc.add(it);
        }
        List<Grammar> gs = new ArrayList<>(Settings.grammars);
        gs.addAll(Grammar.BUILTIN);
        for (Grammar g : gs) { JMenuItem it = new JMenuItem(g.name); it.addActionListener(x -> { active.forcedGrammar = active.grammar = g; active.pane.setGrammar(g); active.updateInfo(); compare(false); }); gram.add(it); }
        menu("Archivo de texto", save, saveAs, reload, null, clipL, clipR, null, report, print, patch, html);
        menu("Edición", undo, redo, null, f, fn, fp, gt, null, marks, goMarks, null, enc, gram);
        menu("Comparar", next, prev, null, copyR, copyL, lineR, lineL, allR, allL, null, align, sep, ign, unign, rep, null, swap, rl);
        menu("Ver", showAll, showDiffs, showContext, showSame, null, hideMinor, wrap, ws, det);
        body.setBorder(null);
        add(toolbar(reload, swap, null, prev, next, null, copyL, copyR, null, showAll, showDiffs, showContext, showSame, hideMinor, null, rl, f, undo, redo, null, report, patch, "", status), BorderLayout.NORTH);
        status.setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 12));
    }

    private javax.swing.JPopupMenu contextMenu() {
        JMenuItem cut = new JMenuItem("Cortar"), copy = new JMenuItem("Copiar"), paste = new JMenuItem("Pegar");
        cut.addActionListener(e -> active.pane.cut());
        copy.addActionListener(e -> active.pane.copy());
        paste.addActionListener(e -> active.pane.paste());
        return popup(cut, copy, paste, null, acts.get("copy.right"), acts.get("copy.left"), acts.get("copy.lineRight"), acts.get("copy.lineLeft"), null, acts.get("text.align"), acts.get("text.ignore"), acts.get("text.replacement"));
    }

    // --- loading ---

    void load(String l, String r) {
        if (l != null && !l.isBlank()) open(l, true);
        if (r != null && !r.isBlank()) open(r, false);
    }

    private boolean discard(TextSide s) { return !s.doc.isDirty() || Ui.confirm(this, "Hay cambios sin guardar en " + (s.name().isEmpty() ? "este lado" : s.name()) + ".", "Descartar cambios"); }

    private void open(String spec, boolean l) {
        TextSide s = target(l);
        if (!discard(s)) return;
        say("Cargando…");
        Ui.bg(this, () -> s.read(spec), d -> { s.set(d); loaded(s); });
    }

    void setTexts(String ln, String l, String rn, String r, boolean ro) {
        readOnly = ro;
        left.setText(ln, l);
        right.setText(rn, r);
        listen(left);
        listen(right);
        left.pane.editable = right.pane.editable = !ro;
        compare(true);
        titleChanged();
    }

    private void loaded(TextSide s) {
        manual.clear();
        s.gutter.bookmarks.clear();
        listen(s);
        compare(true);
        titleChanged();
    }

    private void listen(TextSide s) {
        boolean l = s == left;
        TextDoc d = s.doc;
        d.addListener((start, old, now) -> {
            if (s.doc != d) return;
            al.shift(l, start, old, now);
            int delta = now - old;
            if (delta != 0) {
                for (int[] m : manual) if (m[l ? 0 : 1] >= start + old) m[l ? 0 : 1] += delta;
                s.gutter.bookmarks.replaceAll((k, v) -> v >= start + old ? v + delta : v);
            }
            inline.clear();
            s.pane.rescan();
            sections = al.sections();
            relayout();
            s.updateInfo();
            titleChanged();
            recompare.restart();
        });
        // Rows belong to the new document from now on.
        Alignment a = al = Alignment.of(la = analysis(left, true), ra = analysis(right, false), quick(), List.of());
        sections = a.sections();
        for (TextSide x : new TextSide[] {left, right}) x.pane.setRows(rowsOf(x == left));
        inline.clear();
        relayout();
    }

    /** Placeholder alignment used only until the real comparison finishes. */
    private TextRules quick() { TextRules r = rules.copy(); r.alignMode = TextRules.ALIGN_NONE; return r; }

    private CodePane.Rows rowsOf(boolean l) {
        return new CodePane.Rows() {
            @Override public int count() { return al.rows; }
            @Override public int line(int r) { return (l ? al.left : al.right)[r]; }
            @Override public byte kind(int r) { return TextCompareView.this.kind(r); }
            @Override public List<LineDiff.Seg> segments(int r) { LineDiff.Result d = inline(r); return d == null ? List.of() : l ? d.left() : d.right(); }
        };
    }

    private record Result(Analysis la, Analysis ra, Alignment al) {}

    private void compare(boolean first) {
        int v = ++version;
        TextDoc l = left.doc.snapshot(), r = right.doc.snapshot();
        Grammar gl = left.grammar, gr = right.grammar;
        TextRules ru = rules;
        List<int[]> man = new ArrayList<>();
        for (int[] m : manual) man.add(m.clone());
        man.sort(java.util.Comparator.comparingInt(m -> m[0]));
        Set<String> ign = new HashSet<>(ignored);
        Ui.bg(this, () -> {
            Analysis a = new Analysis(l, gl, ru, true), b = new Analysis(r, gr, ru, false);
            Alignment x = Alignment.of(a, b, ru, man);
            if (!ign.isEmpty()) for (int i = 0; i < x.rows; i++) if (x.kind[i] != Alignment.SAME && ign.contains(rowKey(x.left[i] < 0 ? null : l.line(x.left[i]), x.right[i] < 0 ? null : r.line(x.right[i]))))
                x.kind[i] = x.left[i] < 0 ? Alignment.MINOR_RIGHT : x.right[i] < 0 ? Alignment.MINOR_LEFT : Alignment.MINOR;
            return new Result(a, b, x);
        }, x -> {
            // A newer edit already asked for another comparison.
            if (v != version || recompare.isRunning()) return;
            la = x.la;
            ra = x.ra;
            al = x.al;
            sections = al.sections();
            inline.clear();
            relayout();
            left.updateInfo();
            right.updateInfo();
            summary();
            if (first) go(true, true); else caretMoved();
        });
    }

    private static String rowKey(String a, String b) { return (a == null ? "\1" : a) + "\0" + (b == null ? "\1" : b); }

    private void summary() {
        if (left.path().isEmpty() && right.path().isEmpty()) { say("Elija dos archivos para comparar"); return; }
        int imp = 0, min = 0;
        for (Alignment.Section s : sections) if (s.important()) imp++; else min++;
        say(imp + min == 0 ? "Sin diferencias" : imp + (imp == 1 ? " diferencia" : " diferencias") + (min > 0 ? ", " + min + (min == 1 ? " menor" : " menores") : ""));
        status.setForeground(imp > 0 ? Theme.get("textDiff") : null);
    }

    private void mode(int m) { mode = m; relayout(); }

    private void relayout() {
        CodePane.Layout l = new CodePane.Layout();
        boolean[] show = new boolean[al.rows];
        int ctx = Settings.num("context", 3);
        for (int i = 0; i < al.rows; i++) {
            boolean same = kind(i) == Alignment.SAME;
            if (mode == ALL || mode == DIFFS && !same || mode == SAME && same) show[i] = true;
            else if (mode == CONTEXT && !same) for (int k = Math.max(0, i - ctx); k <= Math.min(al.rows - 1, i + ctx); k++) show[k] = true;
        }
        int n = 0;
        for (boolean b : show) if (b) n++;
        l.vis = new int[n];
        for (int i = 0, k = 0; i < show.length; i++) if (show[i]) l.vis[k++] = i;
        if (wrap.on()) {
            int w = Math.min(left.scroll.getViewport().getWidth(), right.scroll.getViewport().getWidth()) / left.pane.charWidth() - 1;
            if (w > 10) {
                l.wrap = w;
                l.top = new int[n + 1];
                for (int i = 0; i < n; i++) l.top[i + 1] = l.top[i] + Math.max(left.pane.wrapCount(l.vis[i], w), right.pane.wrapCount(l.vis[i], w));
            }
        }
        for (TextSide s : new TextSide[] {left, right}) { s.pane.setLayoutModel(l); s.gutter.revalidate(); s.gutter.repaint(); }
        overview.repaint();
    }

    // --- navigation ---

    private int currentRow() {
        int[] s = active == left ? al.left : al.right;
        int l = active.pane.caretLine();
        for (int i = 0; i < al.rows; i++) if (s[i] == l) return i;
        return 0;
    }

    private int sectionRow = -1;

    private Alignment.Section current() {
        int r = sectionRow >= 0 ? sectionRow : currentRow();
        for (Alignment.Section s : sections) if (visible(s) && r >= s.start() && r < s.end()) return s;
        return null;
    }

    private void caretMoved() {
        if (al == null || left.gutter == null || right.gutter == null) return;
        if (!moving) sectionRow = -1;
        Alignment.Section s = current();
        for (TextSide x : new TextSide[] {left, right}) { x.gutter.currentStart = s == null ? -1 : s.start(); x.gutter.currentEnd = s == null ? -1 : s.end(); x.gutter.repaint(); }
        active.updateInfo();
        int r = sectionRow >= 0 ? sectionRow : currentRow();
        if (r < al.rows && details.isVisible()) {
            int l = al.left[r], q = al.right[r];
            details.show(l < 0 || l >= left.doc.size() ? null : left.doc.line(l), q < 0 || q >= right.doc.size() ? null : right.doc.line(q), inline(r));
        }
    }

    private boolean moving;

    private void go(boolean forward) { go(forward, false); }

    private void go(boolean forward, boolean first) {
        Alignment.Section best = null, cur = current();
        int r = cur != null ? cur.start() : currentRow();
        for (Alignment.Section s : sections) {
            if (!visible(s) || first && !s.important()) continue;
            if (forward) { if (first || s.start() > r || cur == null && s.start() >= r) { best = s; break; } }
            else if (s.start() < r) best = s;
        }
        if (best == null) { if (!first) say(forward ? "No hay más diferencias hacia abajo" : "No hay más diferencias hacia arriba"); return; }
        // Move to whichever side has text in that row.
        boolean l = al.left[best.start()] >= 0 && (active == left || al.right[best.start()] < 0);
        TextSide s = target(l);
        moving = true;
        sectionRow = best.start();
        active = s;
        if (!first || isShowing()) s.pane.requestFocusInWindow();
        s.pane.caret((l ? al.left : al.right)[best.start()], 0, false);
        s.pane.reveal(true);
        moving = false;
        summary();
    }

    private void gotoLine() {
        String s = Ui.input(this, "Número de línea (1 a " + active.doc.size() + "):", String.valueOf(active.pane.caretLine() + 1));
        try { if (s != null) { active.pane.caret(Integer.parseInt(s.trim()) - 1, 0, false); active.pane.reveal(true); active.pane.requestFocusInWindow(); } } catch (NumberFormatException e) { Ui.error(this, "Escriba un número de línea"); }
    }

    // --- changes ---

    private void copyCurrent(boolean toRight) {
        Alignment.Section s = current();
        if (s == null) { say("Coloque el cursor en una diferencia"); return; }
        copyRows(s.start(), s.end(), toRight);
    }

    private void copyLines(boolean toRight) {
        int[] l = active.pane.selectedLines(), rows = active == left ? al.left : al.right;
        int a = -1, b = -1;
        for (int i = 0; i < al.rows; i++) if (rows[i] >= l[0] && rows[i] < l[1]) { if (a < 0) a = i; b = i + 1; }
        if (a >= 0) copyRows(a, b, toRight);
    }

    private void copyRows(int start, int end, boolean toRight) {
        TextSide src = target(toRight), dst = target(!toRight);
        if (readOnly || dst.doc.converted) { say("El otro lado es de solo lectura"); return; }
        int[] s = toRight ? al.left : al.right, d = toRight ? al.right : al.left;
        List<TextDoc.Line> lines = new ArrayList<>();
        int at = al.lineAt(!toRight, start, dst.doc.size()), n = 0;
        for (int i = start; i < end; i++) { if (s[i] >= 0) lines.add(src.doc.copy(s[i], s[i] + 1).get(0)); if (d[i] >= 0) n++; }
        // Copied lines adopt the terminator style of the target.
        byte eol = dst.doc.dominantEol();
        lines.replaceAll(x -> x.eol() == TextDoc.NONE ? x : new TextDoc.Line(x.text(), eol));
        dst.doc.replaceLines(at, n, lines);
        recompare.stop();
        compare(false);
    }

    private void alignManually() {
        TextSide other = active == left ? right : left;
        int a = active.pane.caretLine(), b = other.pane.caretLine();
        int l = active == left ? a : b, r = active == left ? b : a;
        if (!Ui.confirm(this, "Se alineará la línea " + (l + 1) + " de la izquierda con la línea " + (r + 1) + " de la derecha (la posición del cursor en cada lado).", "Alinear")) return;
        manual.removeIf(m -> m[0] == l || m[1] == r || (m[0] < l) != (m[1] < r));
        manual.add(new int[] {l, r});
        compare(false);
    }

    private void ignoreSelection() {
        int[] l = active.pane.selectedLines(), rows = active == left ? al.left : al.right;
        int a = -1, b = -1;
        if (active.pane.hasSelection()) { for (int i = 0; i < al.rows; i++) if (rows[i] >= l[0] && rows[i] < l[1]) { if (a < 0) a = i; b = i + 1; } }
        else { Alignment.Section s = current(); if (s != null) { a = s.start(); b = s.end(); } }
        if (a < 0) { say("Seleccione una diferencia"); return; }
        for (int i = a; i < b; i++) if (al.kind[i] != Alignment.SAME) ignored.add(rowKey(al.left[i] < 0 ? null : left.doc.line(al.left[i]), al.right[i] < 0 ? null : right.doc.line(al.right[i])));
        compare(false);
    }

    private void addReplacement() {
        int r = currentRow();
        String a = "", b = "";
        LineDiff.Result d = al.left[r] >= 0 && al.right[r] >= 0 ? LineDiff.of(left.doc.line(al.left[r]), right.doc.line(al.right[r]), new boolean[0], new boolean[0], rules) : null;
        if (d != null && !d.left().isEmpty() && !d.right().isEmpty()) {
            a = grow(left.doc.line(al.left[r]), d.left().get(0));
            b = grow(right.doc.line(al.right[r]), d.right().get(0));
        }
        JTextField f = new JTextField(a, 24), t = new JTextField(b, 24);
        JCheckBox w = Ui.check("Solo palabras completas", true), c = Ui.check("Distinguir mayúsculas", true), x = Ui.check("Expresión regular", false);
        if (!Ui.dialog(this, "Cambio equivalente", Ui.form("A la izquierda", f, "A la derecha", t, null, w, null, c, null, x)) || f.getText().isEmpty()) return;
        TextRules n = rules.copy();
        n.replacements.add(new TextRules.Replacement(f.getText(), t.getText(), x.isSelected(), c.isSelected(), w.isSelected()));
        String err = n.validate();
        if (err != null) { Ui.error(this, "Expresión no válida: " + err); return; }
        rules = n;
        compare(false);
    }

    /** Extends a changed fragment to the whole identifier around it. */
    private static String grow(String s, LineDiff.Seg q) {
        int a = q.start(), b = q.end();
        while (a > 0 && Character.isJavaIdentifierPart(s.charAt(a - 1))) a--;
        while (b < s.length() && Character.isJavaIdentifierPart(s.charAt(b))) b++;
        return s.substring(a, b);
    }

    private void editRules() {
        TextRules n = RulesDialog.edit(this, rules);
        if (n != null) { rules = n; compare(false); }
    }

    private void encoding(String e) {
        TextSide s = active;
        boolean bom = e.endsWith("BOM");
        Charset c = e.startsWith("Auto") ? null : bom ? StandardCharsets.UTF_8 : Charset.forName(e);
        JComboBox<String> how = new JComboBox<>(new String[] {"Volver a leer el archivo con esta codificación", "Guardar con esta codificación la próxima vez"});
        if (c == null || s.file == null) how.setSelectedIndex(c == null ? 0 : 1);
        if (!Ui.dialog(this, "Codificación " + e, Ui.form(null, how))) return;
        if (how.getSelectedIndex() == 0) { s.forced = c; if (s.file != null) open(s.file.path(), s == left); }
        else if (c != null) { s.doc.charset = c; s.doc.bom = bom; s.doc.markDirty(); s.updateInfo(); titleChanged(); }
    }

    private void clipboard(TextSide s) {
        String t = Ui.clipboard();
        if (t == null) { Ui.error(this, "El portapapeles no tiene texto"); return; }
        if (!discard(s)) return;
        s.setText("Portapapeles", t);
        loaded(s);
    }

    private void swap() {
        if (left.doc.isDirty() || right.doc.isDirty()) { Ui.info(this, "Guarde los cambios antes de intercambiar los lados."); return; }
        String ln = left.path(), rn = right.path();
        boolean files = left.file != null && right.file != null;
        if (files) { load(rn, ln); return; }
        String lt = left.doc.text(), rt = right.doc.text();
        setTexts(rn, rt, ln, lt, readOnly);
    }

    private void reload() {
        if (left.file != null) open(left.file.path(), true);
        if (right.file != null) open(right.file.path(), false);
    }

    private void report() {
        File f = Ui.chooseSave(this, "comparacion.html");
        if (f == null) return;
        String h = Report.text(left.path(), right.path(), left.doc, right.doc, left.grammar, rules, mode == ALL ? -1 : Settings.num("context", 3));
        try { java.nio.file.Files.writeString(f.toPath(), h); Ui.browse(f); } catch (java.io.IOException e) { Ui.error(this, e); }
    }

    private void exportPatch() {
        String p = Patch.unified("a/" + left.name(), "b/" + right.name(), left.doc, right.doc, 3);
        if (p.isEmpty()) { Ui.info(this, "Los dos textos son iguales, no hay nada que exportar."); return; }
        File f = Ui.chooseSave(this, "cambios.patch");
        if (f != null) try { java.nio.file.Files.write(f.toPath(), p.getBytes(StandardCharsets.UTF_8)); } catch (java.io.IOException e) { Ui.error(this, e); }
    }

    private void dropped(List<File> f, boolean l) { if (f.size() >= 2) load(f.get(0).getPath(), f.get(1).getPath()); else open(f.get(0).getPath(), l); }

    // --- view contract ---

    @Override String type() { return "text"; }
    @Override String icon() { return "text"; }
    @Override String title() {
        String a = left.name(), b = right.name();
        return a.isEmpty() && b.isEmpty() ? "Texto" : a.equals(b) || b.isEmpty() ? a : a.isEmpty() ? b : a + " ↔ " + b;
    }
    @Override Map<String, Object> session() {
        Map<String, Object> m = base();
        m.put("left", left.file == null ? "" : left.file.path());
        m.put("right", right.file == null ? "" : right.file.path());
        m.put("options", rules.toMap());
        return m;
    }
    @Override void restore(Map<String, Object> s) {
        if (s.containsKey("options")) rules = TextRules.fromMap(Json.map(s, "options"));
        load(Json.str(s, "left", ""), Json.str(s, "right", ""));
    }
    @Override boolean dirty() { return left.doc.isDirty() || right.doc.isDirty(); }
    @Override boolean saveAll() { return (!left.doc.isDirty() || left.save(this, false)) && (!right.doc.isDirty() || right.save(this, false)); }
    @Override void closed() { recompare.stop(); version++; }
    @Override void settingsChanged() { for (TextSide s : new TextSide[] {left, right}) { s.pane.updateFont(); s.pane.rescan(); } relayout(); details.updateFont(); }
    @Override void activated() {
        for (TextSide s : new TextSide[] {left, right}) if (s.changedOutside()) {
            if (!s.doc.isDirty() && Settings.bool("autoReload", true) || Ui.confirm(this, "Otro programa cambió " + s.name() + "." + (s.doc.isDirty() ? " Volver a cargarlo descarta sus cambios sin guardar." : ""), "Volver a cargar"))
                Ui.bg(this, () -> s.read(s.file.path()), d -> { s.set(d); loaded(s); });
        }
    }
}
