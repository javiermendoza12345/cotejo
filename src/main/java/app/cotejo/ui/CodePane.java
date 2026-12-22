package app.cotejo.ui;

import app.cotejo.core.Grammar;
import app.cotejo.core.LineDiff;
import app.cotejo.core.Settings;
import app.cotejo.core.TextDoc;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import javax.swing.AbstractAction;
import javax.swing.JComponent;
import javax.swing.JViewport;
import javax.swing.KeyStroke;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/** Text editor that shows its document through a row model with gaps, so several panes can stay aligned. */
final class CodePane extends JComponent implements Scrollable {
    /** Maps display rows to document lines. */
    interface Rows {
        int count();
        /** Document line shown in a row, or -1 for a gap. */
        int line(int row);
        byte kind(int row);
        default List<LineDiff.Seg> segments(int row) { return List.of(); }
    }

    /** Visible rows and vertical positions, shared by all aligned panes. */
    static final class Layout {
        /** Visible rows, in order. */
        int[] vis = new int[0];
        /** First visual line of every visible row when wrapping; null for one line per row. */
        int[] top;
        int wrap;

        int visualLines() { return top == null ? vis.length : top[vis.length]; }
        int topOf(int v) { return top == null ? v : top[Math.min(v, vis.length)]; }
        int heightOf(int v) { return top == null ? 1 : top[v + 1] - top[v]; }

        /** Index in {@link #vis} of the row painted at a visual line. */
        int at(int visual) {
            if (top == null) return visual;
            int i = Arrays.binarySearch(top, visual);
            return i >= 0 ? i : -i - 2;
        }

        static Layout all(int rows) {
            Layout l = new Layout();
            l.vis = new int[rows];
            for (int i = 0; i < rows; i++) l.vis[i] = i;
            return l;
        }
    }

    private TextDoc doc = new TextDoc();
    private Grammar grammar = Grammar.PLAIN;
    private int[] states = {0};
    private Rows rows = identity();
    private Layout layout = Layout.all(1);
    /** Visible index of every document line, or -1. */
    private int[] lineToVis = {0};
    private int maxChars;
    private FontMetrics fm;
    private int cw = 8, lh = 16;
    private int line, col, aLine, aCol, wantX = -1;
    boolean editable = true;
    boolean showWhitespace;
    private boolean caretOn = true;
    private final Timer blink = new Timer(530, e -> { caretOn = !caretOn; repaintLine(line); });
    Runnable onCaret = () -> {};
    Runnable onFocus = () -> {};
    Pattern highlight;

    CodePane() {
        setFocusable(true);
        setFocusTraversalKeysEnabled(false);
        setAutoscrolls(true);
        setCursor(Cursor.getPredefinedCursor(Cursor.TEXT_CURSOR));
        updateFont();
        MouseAdapter m = new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {
                requestFocusInWindow();
                int[] p = position(e.getPoint());
                if (SwingUtilities.isRightMouseButton(e) && inSelection(p)) { popup(e); return; }
                caret(p[0], p[1], e.isShiftDown());
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)) selectWord();
                if (e.getClickCount() == 3) select(line, 0, Math.min(line + 1, doc.size() - 1), line + 1 < doc.size() ? 0 : doc.line(line).length());
                popup(e);
            }
            @Override public void mouseReleased(MouseEvent e) { popup(e); }
            @Override public void mouseDragged(MouseEvent e) {
                if (!SwingUtilities.isLeftMouseButton(e)) return;
                int[] p = position(e.getPoint());
                caret(p[0], p[1], true);
            }
            private void popup(MouseEvent e) { if (e.isPopupTrigger() && getComponentPopupMenu() != null) getComponentPopupMenu().show(CodePane.this, e.getX(), e.getY()); }
        };
        addMouseListener(m);
        addMouseMotionListener(m);
        addFocusListener(new java.awt.event.FocusAdapter() {
            @Override public void focusGained(java.awt.event.FocusEvent e) { blink.start(); caretOn = true; repaint(); onFocus.run(); }
            @Override public void focusLost(java.awt.event.FocusEvent e) { blink.stop(); caretOn = false; repaint(); }
        });
        keys();
    }

    // --- model ---

    void setDocument(TextDoc d, Grammar g) {
        doc = d;
        grammar = g;
        line = col = aLine = aCol = 0;
        rows = identity();
        rescan();
        setLayoutModel(Layout.all(doc.size()));
        onCaret.run();
    }

    void setGrammar(Grammar g) { grammar = g; rescan(); repaint(); }
    TextDoc document() { return doc; }

    void setRows(Rows r) { rows = r; }

    void setLayoutModel(Layout l) {
        layout = l;
        lineToVis = new int[doc.size()];
        Arrays.fill(lineToVis, -1);
        for (int v = 0; v < l.vis.length; v++) {
            int n = l.vis[v] < rows.count() ? rows.line(l.vis[v]) : -1;
            if (n >= 0 && n < lineToVis.length) lineToVis[n] = v;
        }
        clampCaret();
        revalidate();
        repaint();
    }

    Layout layoutModel() { return layout; }

    private Rows identity() {
        return new Rows() {
            @Override public int count() { return doc.size(); }
            @Override public int line(int r) { return r < doc.size() ? r : -1; }
            @Override public byte kind(int r) { return 0; }
        };
    }

    /** Recomputes lexical states and the widest line. */
    void rescan() {
        int n = doc.size(), st = 0;
        states = new int[n];
        maxChars = 0;
        for (int i = 0; i < n; i++) {
            states[i] = st;
            String s = doc.line(i);
            st = grammar.scan(s, st, (a, b, t) -> {});
            int w = s.length();
            if (s.indexOf('\t') >= 0) w = expanded(s, w);
            maxChars = Math.max(maxChars, w);
        }
    }

    void updateFont() {
        setFont(Theme.mono());
        fm = getFontMetrics(getFont());
        cw = Math.max(1, fm.charWidth('m'));
        lh = fm.getHeight() + 2;
        setBackground(Theme.get("editor"));
        revalidate();
        repaint();
    }

    int lineHeight() { return lh; }
    int charWidth() { return cw; }

    private static int tab() { return Math.max(1, Settings.num("tabSize", 4)); }

    /** Display column of a character offset. */
    private static int expanded(String s, int c) {
        int x = 0, t = tab();
        for (int i = 0; i < c && i < s.length(); i++) x += s.charAt(i) == '\t' ? t - x % t : 1;
        return x;
    }

    private static int collapse(String s, int x) {
        int p = 0, t = tab();
        for (int i = 0; i < s.length(); i++) {
            int w = s.charAt(i) == '\t' ? t - p % t : 1;
            if (p + w / 2.0 > x) return i;
            p += w;
        }
        return s.length();
    }

    private static String expand(String s) {
        if (s.indexOf('\t') < 0) return s;
        StringBuilder b = new StringBuilder();
        int t = tab();
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) == '\t') do b.append(' '); while (b.length() % t != 0); else b.append(s.charAt(i));
        return b.toString();
    }

    /** Visual lines a row needs in this pane. */
    int wrapCount(int row, int wrap) {
        int n = rows.line(row);
        if (n < 0 || wrap <= 0 || n >= doc.size()) return 1;
        String s = doc.line(n);
        return Math.max(1, (expanded(s, s.length()) + wrap - 1) / wrap);
    }

    // --- geometry ---

    private int x(String ex, int from, int to) {
        if (to - from > 4000) return (to - from) * cw;
        return fm.stringWidth(ex.substring(Math.min(from, ex.length()), Math.min(to, ex.length())));
    }

    private Point pointOf(int l, int c) {
        int v = l < lineToVis.length ? lineToVis[l] : -1;
        if (v < 0) return null;
        String s = doc.line(l), ex = expand(s);
        int e = expanded(s, c), sub = 0, from = 0;
        if (layout.wrap > 0) { sub = Math.min(e / layout.wrap, layout.heightOf(v) - 1); from = sub * layout.wrap; }
        return new Point(4 + x(ex, from, e), (layout.topOf(v) + sub) * lh);
    }

    private int[] position(Point p) {
        if (layout.vis.length == 0) return new int[] {0, 0};
        int visual = Math.max(0, Math.min(p.y / lh, layout.visualLines() - 1)), v = layout.at(visual);
        int l = -1;
        // Gaps send the caret to the closest line.
        for (int k = v; k < layout.vis.length && l < 0; k++) l = rows.line(layout.vis[k]);
        boolean exact = l >= 0 && rows.line(layout.vis[v]) == l;
        for (int k = v; k >= 0 && l < 0; k--) l = rows.line(layout.vis[k]);
        if (l < 0 || l >= doc.size()) return new int[] {0, 0};
        if (!exact) return new int[] {l, 0};
        String s = doc.line(l), ex = expand(s);
        int from = layout.wrap > 0 ? Math.min((visual - layout.topOf(v)) * layout.wrap, ex.length()) : 0;
        int px = p.x - 4, e = from + Math.max(0, px / cw);
        // Correct the estimate for characters wider than the font cell.
        e = Math.min(e, ex.length());
        while (e > from && x(ex, from, e) > px + cw / 2) e--;
        while (e < ex.length() && x(ex, from, e + 1) <= px + cw / 2) e++;
        return new int[] {l, collapse(s, e)};
    }

    int caretLine() { return line; }
    int caretColumn() { return col; }
    boolean hasSelection() { return line != aLine || col != aCol; }

    /** Normalized selection {line1, col1, line2, col2}. */
    int[] selection() { return aLine < line || aLine == line && aCol <= col ? new int[] {aLine, aCol, line, col} : new int[] {line, col, aLine, aCol}; }
    String selectedText() { int[] s = selection(); return doc.text(s[0], s[1], s[2], s[3]); }

    /** Selected lines as {first, end}; without a selection, the caret line. */
    int[] selectedLines() { int[] s = selection(); return new int[] {s[0], s[2] > s[0] && s[3] == 0 ? s[2] : s[2] + 1}; }

    private boolean inSelection(int[] p) {
        if (!hasSelection()) return false;
        int[] s = selection();
        return (p[0] > s[0] || p[0] == s[0] && p[1] >= s[1]) && (p[0] < s[2] || p[0] == s[2] && p[1] <= s[3]);
    }

    private void clampCaret() {
        line = Math.max(0, Math.min(line, doc.size() - 1));
        col = Math.min(col, doc.line(line).length());
        aLine = Math.max(0, Math.min(aLine, doc.size() - 1));
        aCol = Math.min(aCol, doc.line(aLine).length());
    }

    void caret(int l, int c, boolean extend) {
        line = l;
        col = c;
        if (!extend) { aLine = l; aCol = c; }
        clampCaret();
        wantX = -1;
        caretOn = true;
        if (blink.isRunning()) blink.restart();
        reveal(false);
        repaint();
        onCaret.run();
    }

    void select(int l1, int c1, int l2, int c2) { aLine = l1; aCol = c1; caret(l2, c2, true); }

    /** Scrolls to the caret; centered leaves it at a third of the height. */
    void reveal(boolean centered) {
        Point p = pointOf(line, col);
        if (p == null || !(getParent() instanceof JViewport vp)) return;
        Rectangle r = vp.getViewRect();
        if (centered && (p.y < r.y + 2 * lh || p.y > r.y + r.height - 5 * lh)) {
            int max = Math.max(0, getPreferredSize().height - r.height);
            vp.setViewPosition(new Point(p.x < r.width ? 0 : r.x, Math.max(0, Math.min(max, p.y - r.height / 3))));
            return;
        }
        scrollRectToVisible(new Rectangle(Math.max(0, p.x - cw * 4), p.y, cw * 8, lh));
    }

    private void repaintLine(int l) {
        Point p = pointOf(Math.min(l, doc.size() - 1), 0);
        if (p != null) { int v = lineToVis[Math.min(l, doc.size() - 1)]; repaint(0, p.y, getWidth(), lh * layout.heightOf(v)); }
    }

    // --- painting ---

    @Override protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0;
        Map<?, ?> hints = (Map<?, ?>) Toolkit.getDefaultToolkit().getDesktopProperty("awt.font.desktophints");
        if (hints != null) g.addRenderingHints(hints);
        Rectangle clip = g.getClipBounds();
        g.setColor(getBackground());
        g.fillRect(clip.x, clip.y, clip.width, clip.height);
        g.setFont(getFont());
        if (layout.vis.length == 0) return;
        int[] sel = hasSelection() ? selection() : null;
        Color gapStripe = Theme.dark ? new Color(255, 255, 255, 10) : new Color(0, 0, 0, 12);
        int first = Math.max(0, clip.y / lh), last = (clip.y + clip.height) / lh;
        if (first >= layout.visualLines()) return;
        for (int v = layout.at(first); v < layout.vis.length && layout.topOf(v) <= last; v++) {
            int row = layout.vis[v], y = layout.topOf(v) * lh, h = layout.heightOf(v) * lh;
            if (row >= rows.count()) break;
            int n = rows.line(row);
            byte kind = rows.kind(row);
            Color bg = Theme.row(kind, n < 0);
            if (bg != null) { g.setColor(bg); g.fillRect(clip.x, y, clip.width, h); }
            if (n < 0) {
                g.setColor(gapStripe);
                for (int x = clip.x - clip.x % 8 - h; x < clip.x + clip.width; x += 8) g.drawLine(x, y + h, x + h, y);
                continue;
            }
            if (n < doc.size()) paintLine(g, n, row, v, y, sel, clip);
            if (v > 0 && layout.vis[v - 1] != row - 1) { g.setColor(Theme.get("gutterText")); g.drawLine(clip.x, y, clip.x + clip.width, y); }
        }
        if (caretOn && isFocusOwner()) {
            Point p = pointOf(line, col);
            if (p != null) { g.setColor(Theme.get("text")); g.fillRect(p.x, p.y + 1, 2, lh - 2); }
        }
    }

    private void paintLine(Graphics2D g, int n, int row, int v, int y, int[] sel, Rectangle clip) {
        String s = doc.line(n), ex = expand(s);
        int len = ex.length(), wrap = layout.wrap > 0 ? layout.wrap : Integer.MAX_VALUE;
        if (n == line && isFocusOwner()) { Color c = Theme.get("current"); g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), 28)); g.fillRect(clip.x, y, clip.width, layout.heightOf(v) * lh); }
        boolean tabs = ex != s;
        byte[] type = new byte[len];
        grammar.scan(s, n < states.length ? states[n] : 0, (a, b, t) -> Arrays.fill(type, tabs ? expanded(s, a) : a, Math.min(len, tabs ? expanded(s, b) : b), t));
        byte[] mark = null;
        for (LineDiff.Seg q : rows.segments(row)) {
            if (mark == null) mark = new byte[len];
            Arrays.fill(mark, Math.min(len, expanded(s, q.start())), Math.min(len, expanded(s, q.end())), (byte) (q.minor() ? 1 : 2));
        }
        if (highlight != null) {
            var m = highlight.matcher(s);
            while (m.find()) {
                if (m.end() == m.start()) break;
                if (mark == null) mark = new byte[len];
                Arrays.fill(mark, expanded(s, m.start()), expanded(s, m.end()), (byte) 3);
            }
        }
        int s1 = -1, s2 = -1;
        boolean eolSel = false;
        if (sel != null && n >= sel[0] && n <= sel[2]) {
            s1 = n == sel[0] ? expanded(s, sel[1]) : 0;
            s2 = n == sel[2] ? expanded(s, sel[3]) : len;
            eolSel = n < sel[2];
        }
        int base = y + fm.getAscent() + 1;
        for (int from = 0, sub = 0; from == 0 || from < len; from += Math.min(wrap, len - from + 1), sub++) {
            int to = Math.min(len, wrap == Integer.MAX_VALUE ? len : from + wrap), yy = y + sub * lh;
            int p = from;
            // Skip the part of very long lines that is off screen.
            if (to - from > 4000) { p = Math.max(from, from + clip.x / cw - 2); to = Math.min(to, p + clip.width / cw + 6); }
            int x = 4 + (p - from) * (p > from ? cw : 0);
            while (p < to) {
                byte t = type[p], k = mark == null ? 0 : mark[p];
                boolean in = p >= s1 && p < s2;
                int e = p + 1;
                while (e < to && type[e] == t && (mark == null || mark[e] == k) && (e >= s1 && e < s2) == in) e++;
                String part = ex.substring(p, e);
                int w = fm.stringWidth(part);
                Color back = in ? Theme.get("selection") : k == 2 ? Theme.get("inline") : k == 1 ? Theme.get("inlineMinor") : k == 3 ? new Color(0xf5, 0xc5, 0x18, 120) : null;
                if (back != null) { g.setColor(back); g.fillRect(x, yy, w, lh); }
                g.setColor(Theme.token(t));
                g.drawString(part, x, base + sub * lh);
                x += w;
                p = e;
            }
            if (to == len && eolSel) { g.setColor(Theme.get("selection")); g.fillRect(x, yy, cw, lh); }
            if (to == len && showWhitespace) {
                g.setColor(Theme.get("gutterText"));
                g.drawString(switch (doc.eol(n)) { case TextDoc.CRLF -> "¤¶"; case TextDoc.LF -> "¶"; case TextDoc.CR -> "¤"; default -> ""; }, x, base + sub * lh);
            }
            if (len == 0) break;
        }
        if (showWhitespace && layout.wrap <= 0 && len < 4000) {
            g.setColor(Theme.get("gutterText"));
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                if (c == ' ') g.fillRect(4 + x(ex, 0, expanded(s, i)) + cw / 2, y + lh / 2, 2, 2);
                else if (c == '\t') { int x1 = 4 + x(ex, 0, expanded(s, i)) + 2, x2 = 4 + x(ex, 0, expanded(s, i + 1)) - 2; g.drawLine(x1, y + lh / 2, x2, y + lh / 2); g.drawLine(x2 - 3, y + lh / 2 - 3, x2, y + lh / 2); }
            }
        }
    }

    @Override public Dimension getPreferredSize() {
        int w = layout.wrap > 0 ? 10 : (maxChars + 4) * cw + 8;
        return new Dimension(w, (layout.visualLines() + 1) * lh);
    }
    @Override public Dimension getPreferredScrollableViewportSize() { return new Dimension(300, 200); }
    @Override public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return o == SwingConstants.VERTICAL ? lh : cw * 4; }
    @Override public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return o == SwingConstants.VERTICAL ? r.height - lh : r.width / 2; }
    @Override public boolean getScrollableTracksViewportWidth() { return getParent() != null && (layout.wrap > 0 || getPreferredSize().width < getParent().getWidth()); }
    @Override public boolean getScrollableTracksViewportHeight() { return getParent() != null && getPreferredSize().height < getParent().getHeight(); }

    // --- editing ---

    /** Replaces the selection, or inserts at the caret. */
    void insert(String t) {
        if (!editable) { Toolkit.getDefaultToolkit().beep(); return; }
        int[] s = selection();
        int[] c = doc.replace(s[0], s[1], s[2], s[3], t);
        caret(c[0], c[1], false);
    }

    void undo() { jump(doc.undo()); }
    void redo() { jump(doc.redo()); }
    private void jump(int[] c) { if (c != null) caret(c[0], c[1], false); else Toolkit.getDefaultToolkit().beep(); }

    void copy() { if (hasSelection()) Ui.clipboard(selectedText()); else Ui.clipboard(doc.line(line) + TextDoc.eolText(doc.eol(line))); }
    void cut() { copy(); if (hasSelection()) insert(""); else if (editable) { doc.replaceLines(line, 1, List.of()); caret(line, 0, false); } }
    void paste() { String t = Ui.clipboard(); if (t != null) insert(t); }
    void selectAll() { select(0, 0, doc.size() - 1, doc.line(doc.size() - 1).length()); }

    private void selectWord() {
        String s = doc.line(line);
        int a = Math.min(col, Math.max(0, s.length() - 1)), b = a;
        if (s.isEmpty()) return;
        boolean w = Character.isJavaIdentifierPart(s.charAt(a));
        while (a > 0 && Character.isJavaIdentifierPart(s.charAt(a - 1)) == w && w) a--;
        while (b < s.length() && Character.isJavaIdentifierPart(s.charAt(b)) == w) { b++; if (!w) break; }
        select(line, a, line, b);
    }

    private int[] word(int dir) {
        int l = line, c = col;
        String s = doc.line(l);
        if (dir < 0) {
            if (c == 0) return l == 0 ? new int[] {0, 0} : new int[] {l - 1, doc.line(l - 1).length()};
            c--;
            while (c > 0 && Character.isWhitespace(s.charAt(c))) c--;
            boolean w = Character.isJavaIdentifierPart(s.charAt(c));
            while (c > 0 && !Character.isWhitespace(s.charAt(c - 1)) && Character.isJavaIdentifierPart(s.charAt(c - 1)) == w) c--;
        } else {
            if (c == s.length()) return l == doc.size() - 1 ? new int[] {l, c} : new int[] {l + 1, 0};
            boolean w = Character.isJavaIdentifierPart(s.charAt(c));
            while (c < s.length() && !Character.isWhitespace(s.charAt(c)) && Character.isJavaIdentifierPart(s.charAt(c)) == w) c++;
            while (c < s.length() && Character.isWhitespace(s.charAt(c))) c++;
        }
        return new int[] {l, c};
    }

    private void vertical(int d, boolean ext) {
        Point p = pointOf(line, col);
        if (p == null) return;
        int x = wantX >= 0 ? wantX : p.x, visual = p.y / lh, target = visual;
        // Move over gaps and hidden rows until another line is reached.
        for (int left = Math.abs(d), v = visual + Integer.signum(d); v >= 0 && v < layout.visualLines() && left > 0; v += Integer.signum(d)) {
            if (rows.line(layout.vis[layout.at(v)]) >= 0) target = v;
            left--;
            if (left == 0 && target == visual) left = 1;
        }
        int[] q = position(new Point(x, target * lh));
        caret(q[0], q[1], ext);
        wantX = x;
    }

    private void indent(boolean in) {
        if (!editable) return;
        int[] r = selectedLines();
        String unit = Settings.bool("tabSpaces", true) ? " ".repeat(tab()) : "\t";
        doc.beginGroup();
        try {
            for (int i = r[0]; i < r[1]; i++) {
                String s = doc.line(i);
                if (in) { if (!s.isEmpty()) doc.replace(i, 0, i, 0, unit); }
                else {
                    int k = 0;
                    if (s.startsWith("\t")) k = 1; else while (k < tab() && k < s.length() && s.charAt(k) == ' ') k++;
                    if (k > 0) doc.replace(i, 0, i, k, "");
                }
            }
        } finally { doc.endGroup(); }
        select(r[0], 0, r[1] - 1, doc.line(r[1] - 1).length());
    }

    private void bind(String key, Runnable r) {
        getInputMap().put(KeyStroke.getKeyStroke(key), key);
        getActionMap().put(key, new AbstractAction() { @Override public void actionPerformed(ActionEvent e) { r.run(); } });
    }

    private void move(String key, java.util.function.Supplier<int[]> to) {
        bind(key, () -> { int[] p = to.get(); caret(p[0], p[1], false); });
        String s = key.startsWith("ctrl ") ? "ctrl shift " + key.substring(5) : "shift " + key;
        bind(s, () -> { int[] p = to.get(); caret(p[0], p[1], true); });
    }

    private void keys() {
        move("LEFT", () -> col > 0 ? new int[] {line, col - 1} : line > 0 ? new int[] {line - 1, doc.line(line - 1).length()} : new int[] {0, 0});
        move("RIGHT", () -> col < doc.line(line).length() ? new int[] {line, col + 1} : line < doc.size() - 1 ? new int[] {line + 1, 0} : new int[] {line, col});
        move("ctrl LEFT", () -> word(-1));
        move("ctrl RIGHT", () -> word(1));
        move("HOME", () -> { String s = doc.line(line); int k = 0; while (k < s.length() && Character.isWhitespace(s.charAt(k))) k++; return new int[] {line, col == k ? 0 : k}; });
        move("END", () -> new int[] {line, doc.line(line).length()});
        move("ctrl HOME", () -> new int[] {0, 0});
        move("ctrl END", () -> new int[] {doc.size() - 1, doc.line(doc.size() - 1).length()});
        for (boolean e : new boolean[] {false, true}) {
            String p = e ? "shift " : "";
            bind(p + "UP", () -> vertical(-1, e));
            bind(p + "DOWN", () -> vertical(1, e));
            bind(p + "PAGE_UP", () -> vertical(-page(), e));
            bind(p + "PAGE_DOWN", () -> vertical(page(), e));
        }
        bind("BACK_SPACE", () -> { if (!hasSelection()) { if (line == 0 && col == 0) return; if (col > 0) aCol = col - 1; else { aLine = line - 1; aCol = doc.line(aLine).length(); } } insert(""); });
        bind("DELETE", () -> { if (!hasSelection()) { if (col < doc.line(line).length()) aCol = col + 1; else if (line < doc.size() - 1) { aLine = line + 1; aCol = 0; } else return; } insert(""); });
        bind("ctrl BACK_SPACE", () -> { if (!hasSelection()) { int[] w = word(-1); aLine = w[0]; aCol = w[1]; } insert(""); });
        bind("ctrl DELETE", () -> { if (!hasSelection()) { int[] w = word(1); aLine = w[0]; aCol = w[1]; } insert(""); });
        bind("ENTER", () -> { String s = doc.line(selection()[0]); int k = 0; while (k < s.length() && k < selection()[1] && (s.charAt(k) == ' ' || s.charAt(k) == '\t')) k++; insert("\n" + s.substring(0, k)); });
        bind("TAB", () -> { if (hasSelection() && selection()[0] != selection()[2]) indent(true); else insert(Settings.bool("tabSpaces", true) ? " ".repeat(tab() - expanded(doc.line(line), col) % tab()) : "\t"); });
        bind("shift TAB", () -> indent(false));
        bind("ctrl A", this::selectAll);
        bind("ctrl C", this::copy);
        bind("ctrl INSERT", this::copy);
        bind("ctrl X", this::cut);
        bind("ctrl V", this::paste);
        bind("shift INSERT", this::paste);
        bind("ctrl Z", this::undo);
        bind("ctrl Y", this::redo);
        bind("ctrl shift Z", this::redo);
    }

    private int page() { return Math.max(1, getVisibleRect().height / lh - 2); }

    @Override protected void processKeyEvent(KeyEvent e) {
        if (e.getID() == KeyEvent.KEY_TYPED) {
            char c = e.getKeyChar();
            // AltGr reports Ctrl+Alt on Windows, so only a lone Ctrl or Alt blocks typing.
            boolean mod = e.isControlDown() != e.isAltDown() || e.isMetaDown();
            if (c >= 32 && c != 127 && c != KeyEvent.CHAR_UNDEFINED && !mod) { insert(String.valueOf(c)); e.consume(); return; }
        }
        super.processKeyEvent(e);
    }
}
