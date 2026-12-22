package app.cotejo.ui;

import app.cotejo.core.ByteDiff;
import app.cotejo.core.Json;
import app.cotejo.core.Report;
import app.cotejo.core.Settings;
import app.cotejo.vfs.VFile;
import app.cotejo.vfs.Vfs;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Map;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.Scrollable;
import javax.swing.Timer;

/** Binary comparison shown as hexadecimal, with editing. */
final class HexView extends View {
    private static final class Side {
        byte[] data = new byte[0];
        VFile file;
        PathBar bar;
        HexPane pane;
        JScrollPane scroll;
        boolean dirty;
        final ArrayDeque<byte[]> undo = new ArrayDeque<>();
        String name() { return file == null ? "" : file.name(); }
    }

    private final Side left = new Side(), right = new Side();
    private Side active = left;
    private ByteDiff diff = new ByteDiff(new byte[0], new byte[0], false);
    private int perRow = 16;
    private long[] rows = {};
    private long caret;
    private int nibble, version;
    private final Act align, only;
    private final Timer later = new Timer(300, e -> compare(false));
    private byte[] needle;

    HexView(MainFrame f) {
        super(f);
        later.setRepeats(false);
        Act save = act("file.save", "Guardar", "save", "ctrl S", () -> save(active)), reload = act("view.reload", "Volver a cargar", "reload", "F5", () -> load(left.file == null ? "" : left.file.path(), right.file == null ? "" : right.file.path()));
        Act next = act("nav.next", "Diferencia siguiente", "next", "F8", () -> go(true)), prev = act("nav.prev", "Diferencia anterior", "prev", "F7", () -> go(false));
        Act cr = act("copy.right", "Copiar diferencia a la derecha", "right", "ctrl R", () -> copy(true)), cl = act("copy.left", "Copiar diferencia a la izquierda", "left", "ctrl L", () -> copy(false));
        only = toggle("show.diffs", "Mostrar solo diferencias", "diffs", null, false, this::layoutRows);
        align = toggle("hex.align", "Alinear bytes insertados o eliminados (hasta 4 MB)", "rules", null, Settings.bool("hexAlign", true), () -> compare(false));
        Act fi = act("edit.find", "Buscar…", "find", "ctrl F", this::find), fn = act("edit.findNext", "Buscar siguiente", null, "F3", this::findNext), re = act("edit.replace", "Reemplazar todo…", null, "ctrl H", this::replaceAll);
        Act gt = act("edit.goto", "Ir a la posición…", null, "ctrl G", this::gotoOffset), un = act("edit.undo", "Deshacer", "undo", "ctrl Z", this::undo);
        Act ins = act("hex.insert", "Insertar bytes…", null, "INSERT", this::insert), del = act("hex.delete", "Eliminar el byte actual", null, "DELETE", this::deleteByte);
        Act w = act("hex.width", "Cambiar bytes por fila", null, null, () -> { perRow = perRow == 16 ? 32 : perRow == 32 ? 8 : 16; layoutRows(); });
        Act rep = act("view.report", "Informe HTML…", "report", null, () -> { File o = Ui.chooseSave(this, "binario.html"); if (o != null) try { Files.writeString(o.toPath(), Report.hex(path(left), path(right), left.data, right.data, diff)); Ui.browse(o); } catch (java.io.IOException e) { Ui.error(this, e); } });
        menu("Archivo binario", save, reload, null, rep);
        menu("Edición", un, null, ins, del, null, fi, fn, re, gt);
        menu("Comparar", next, prev, null, cr, cl, null, align, only, w);
        add(toolbar(save, reload, null, prev, next, null, cl, cr, null, only, align, null, fi, un, rep, "", status), BorderLayout.NORTH);
        JSplitPane sp = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, side(left, true), side(right, false));
        sp.setResizeWeight(0.5);
        TextCompareView.JScrollPaneSync.link(left.scroll, right.scroll);
        add(sp);
        add(new Overview(left.scroll, () -> rows.length, i -> rowSame(rows[i]) ? 0 : 2), BorderLayout.WEST);
        javax.swing.SwingUtilities.invokeLater(() -> sp.setDividerLocation(0.5));
    }

    private static String path(Side s) { return s.file == null ? "" : s.file.path(); }

    private JPanel side(Side s, boolean l) {
        s.bar = new PathBar(l ? "Archivo izquierdo" : "Archivo derecho", false, p -> open(s, p));
        s.bar.setBorder(javax.swing.BorderFactory.createEmptyBorder(4, 4, 4, 4));
        s.pane = new HexPane(s, l);
        s.scroll = new JScrollPane(s.pane);
        JPanel p = new JPanel(new BorderLayout());
        p.add(s.bar, BorderLayout.NORTH);
        p.add(s.scroll);
        Ui.drop(s.pane, f -> { if (f.size() > 1) load(f.get(0).getPath(), f.get(1).getPath()); else open(s, f.get(0).getPath()); });
        return p;
    }

    void load(String l, String r) { if (!l.isBlank()) open(left, l); if (!r.isBlank()) open(right, r); }

    private record Loaded(VFile f, byte[] d) {}

    private void open(Side s, String spec) {
        if (s.dirty && !Ui.confirm(this, "Hay cambios sin guardar en " + s.name() + ".", "Descartar cambios")) return;
        Ui.bg(this, () -> { VFile f = Vfs.resolve(spec); if (!f.exists() || f.isDirectory()) throw new java.io.IOException("No existe el archivo " + f.path()); return new Loaded(f, f.readAll()); }, x -> {
            s.file = x.f;
            s.data = x.d;
            s.dirty = false;
            s.undo.clear();
            s.bar.text(x.f.path());
            compare(true);
            titleChanged();
        });
    }

    private void compare(boolean first) {
        int v = ++version;
        byte[] a = left.data, b = right.data;
        boolean al = align.on();
        say("Comparando…");
        Ui.bg(this, () -> new ByteDiff(a, b, al), d -> {
            if (v != version) return;
            diff = d;
            layoutRows();
            say(d.differences == 0 ? (left.file != null && right.file != null ? "Archivos idénticos" : " ") : Ui.count(d.differences, "diferencia", "diferencias"));
            if (first) { caret = 0; go(true); }
        });
    }

    private void layoutRows() {
        long n = (diff.length + perRow - 1) / perRow;
        if (!only.on()) { rows = new long[(int) n]; for (int i = 0; i < rows.length; i++) rows[i] = i; }
        else {
            java.util.stream.LongStream.Builder b = java.util.stream.LongStream.builder();
            long last = -1;
            for (ByteDiff.Run r : diff.runs) if (!r.same()) for (long k = Math.max(last + 1, r.at() / perRow); k <= (r.at() + r.len() - 1) / perRow; k++) { b.add(k); last = k; }
            rows = b.build().toArray();
        }
        for (Side s : new Side[] {left, right}) { s.pane.revalidate(); s.pane.repaint(); }
    }

    private boolean rowSame(long row) {
        for (long p = row * perRow; p < Math.min(diff.length, (row + 1) * perRow);) { int k = diff.indexAt(p); if (k < 0) return true; ByteDiff.Run r = diff.runs.get(k); if (!r.same()) return false; p = r.at() + r.len(); }
        return true;
    }

    /** Offset in a side for a shared position, or -1 in a gap. */
    private int offset(Side s, long pos) {
        int k = diff.indexAt(pos);
        if (k < 0) return -1;
        ByteDiff.Run r = diff.runs.get(k);
        int st = s == left ? r.left() : r.right();
        return st < 0 ? -1 : (int) (st + pos - r.at());
    }

    private void go(boolean fwd) {
        ByteDiff.Run best = null;
        int k = diff.indexAt(caret);
        long from = caret;
        // Leave the block the caret is in before looking for another one.
        if (k >= 0 && !diff.runs.get(k).same()) { if (fwd) { while (k < diff.runs.size() && !diff.runs.get(k).same()) k++; from = k < diff.runs.size() ? diff.runs.get(k).at() : diff.length; } else { while (k > 0 && !diff.runs.get(k - 1).same()) k--; from = diff.runs.get(k).at(); } }
        boolean prevSame = true;
        for (ByteDiff.Run r : diff.runs) {
            boolean start = !r.same() && prevSame;
            prevSame = r.same();
            if (!start) continue;
            if (fwd && (r.at() > from || r.at() == from && from != caret || r.at() == 0 && caret == 0 && k == 0 && from == 0)) { best = r; break; }
            if (!fwd && r.at() < from) best = r;
        }
        if (best != null) moveTo(best.at());
    }

    private void moveTo(long p) {
        caret = Math.max(0, Math.min(p, Math.max(0, diff.length - 1)));
        nibble = 0;
        int i = Arrays.binarySearch(rows, caret / perRow);
        if (i >= 0) { int lh = left.pane.lh(); Rectangle v = left.scroll.getViewport().getViewRect(); int y = i * lh; if (y < v.y || y + lh > v.y + v.height) left.scroll.getVerticalScrollBar().setValue(Math.max(0, y - v.height / 3)); }
        left.pane.repaint();
        right.pane.repaint();
    }

    private void change(Side s, byte[] now) { s.undo.push(s.data); if (s.undo.size() > 50) s.undo.removeLast(); s.data = now; s.dirty = true; titleChanged(); }
    private void undo() { if (active.undo.isEmpty()) return; active.data = active.undo.pop(); active.dirty = true; compare(false); titleChanged(); }

    private static byte[] splice(byte[] a, int at, int del, byte[] ins) {
        byte[] r = new byte[a.length - del + ins.length];
        System.arraycopy(a, 0, r, 0, at);
        System.arraycopy(ins, 0, r, at, ins.length);
        System.arraycopy(a, at + del, r, at + ins.length, a.length - at - del);
        return r;
    }

    private void copy(boolean toRight) {
        int k = diff.indexAt(caret);
        if (k < 0 || diff.runs.get(k).same()) { say("Coloque el cursor en una diferencia"); return; }
        int a = k, b = k;
        while (a > 0 && !diff.runs.get(a - 1).same()) a--;
        while (b + 1 < diff.runs.size() && !diff.runs.get(b + 1).same()) b++;
        Side s = toRight ? left : right, d = toRight ? right : left;
        int so = -1, sn = 0, at = -1, dn = 0;
        for (int i = a; i <= b; i++) {
            ByteDiff.Run r = diff.runs.get(i);
            int x = toRight ? r.left() : r.right(), y = toRight ? r.right() : r.left();
            if (x >= 0) { if (so < 0) so = x; sn += r.len(); }
            if (y >= 0) { if (at < 0) at = y; dn += r.len(); }
        }
        if (at < 0) {
            // Nothing on the target: insert right after the previous common byte.
            at = 0;
            for (int i = a - 1; i >= 0; i--) { ByteDiff.Run r = diff.runs.get(i); int y = toRight ? r.right() : r.left(); if (y >= 0) { at = y + r.len(); break; } }
        }
        change(d, splice(d.data, at, dn, so < 0 ? new byte[0] : Arrays.copyOfRange(s.data, so, so + sn)));
        compare(false);
    }

    private void deleteByte() { int o = offset(active, caret); if (o >= 0) { change(active, splice(active.data, o, 1, new byte[0])); compare(false); } }

    /** Accepts hexadecimal ("4A 6F") or text in quotes. */
    private static byte[] parse(String s) {
        s = s.trim();
        if (s.startsWith("\"")) return s.substring(1, s.endsWith("\"") && s.length() > 1 ? s.length() - 1 : s.length()).getBytes(StandardCharsets.UTF_8);
        s = s.replaceAll("[\\s,]|0x", "");
        if (s.isEmpty() || s.length() % 2 != 0 || !s.matches("[0-9a-fA-F]+")) return null;
        return java.util.HexFormat.of().parseHex(s);
    }

    private byte[] ask(String m) {
        String s = Ui.input(this, m + "\nHexadecimal (4A 6F) o texto entre comillas (\"Hola\"):", "");
        if (s == null) return null;
        byte[] b = parse(s);
        if (b == null) Ui.error(this, "Escriba pares hexadecimales o texto entre comillas");
        return b;
    }

    private void insert() { byte[] b = ask("Bytes que se insertarán en el cursor."); if (b == null) return; int o = offset(active, caret); change(active, splice(active.data, o < 0 ? active.data.length : o, 0, b)); compare(false); }
    private void find() { byte[] b = ask("Buscar en el lado activo."); if (b != null) { needle = b; findNext(); } }

    private static int indexOf(byte[] d, byte[] n, int from) {
        outer:
        for (int i = from; i <= d.length - n.length; i++) { for (int j = 0; j < n.length; j++) if (d[i + j] != n[j]) continue outer; return i; }
        return -1;
    }

    private void findNext() {
        if (needle == null) { find(); return; }
        int o = offset(active, caret), i = indexOf(active.data, needle, Math.max(0, o + 1));
        if (i < 0) i = indexOf(active.data, needle, 0);
        if (i < 0) say("Sin resultados"); else moveTo(diff.positionOf(active == left, i));
    }

    private void replaceAll() {
        byte[] a = ask("Buscar en el lado activo."), b = a == null ? null : ask("Reemplazar por.");
        if (b == null || a.length == 0) return;
        java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
        int p = 0, n = 0;
        for (int i; (i = indexOf(active.data, a, p)) >= 0; p = i + a.length, n++) { o.write(active.data, p, i - p); o.writeBytes(b); }
        o.write(active.data, p, active.data.length - p);
        if (n > 0) { change(active, o.toByteArray()); compare(false); }
        Ui.info(this, n + " reemplazos");
    }

    private void gotoOffset() {
        String s = Ui.input(this, "Posición (decimal, o hexadecimal con 0x):", "0x0");
        if (s != null) try { int o = Integer.decode(s.trim()); if (o < 0 || o >= active.data.length) throw new NumberFormatException(); moveTo(diff.positionOf(active == left, o)); } catch (NumberFormatException e) { Ui.error(this, "La posición no existe en este archivo"); }
    }

    private boolean save(Side s) {
        if (s.file == null) return true;
        try {
            Settings.backup(s.file);
            Vfs.writeBytes(s.file, s.data);
            s.file.flush();
            s.dirty = false;
            titleChanged();
            say("Guardado " + s.name());
            return true;
        } catch (java.io.IOException e) { Ui.error(this, e); return false; }
    }

    private final class HexPane extends JComponent implements Scrollable {
        private final Side s;
        private final boolean l;

        HexPane(Side s, boolean l) {
            this.s = s;
            this.l = l;
            setFocusable(true);
            setFont(Theme.mono());
            addMouseListener(new MouseAdapter() {
                @Override public void mousePressed(MouseEvent e) {
                    requestFocusInWindow();
                    active = s;
                    int r = e.getY() / lh(), c = (e.getX() / cw() - 10) / 3, t = e.getX() / cw() - 11 - perRow * 3;
                    if (t >= 0) c = t;
                    if (r < rows.length && c >= 0 && c < perRow) moveTo(rows[r] * perRow + c);
                }
            });
            addFocusListener(new java.awt.event.FocusAdapter() { @Override public void focusGained(java.awt.event.FocusEvent e) { active = s; repaint(); } });
        }

        int lh() { return getFontMetrics(getFont()).getHeight() + 2; }
        private int cw() { return getFontMetrics(getFont()).charWidth('0'); }

        @Override public Dimension getPreferredSize() { return new Dimension(cw() * (12 + perRow * 4), (int) Math.min(Integer.MAX_VALUE, (long) rows.length * lh())); }
        @Override public Dimension getPreferredScrollableViewportSize() { return new Dimension(300, 200); }
        @Override public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return lh(); }
        @Override public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return r.height - lh(); }
        @Override public boolean getScrollableTracksViewportWidth() { return getParent().getWidth() > getPreferredSize().width; }
        @Override public boolean getScrollableTracksViewportHeight() { return getParent().getHeight() > getPreferredSize().height; }

        @Override protected void processKeyEvent(KeyEvent e) {
            if (e.getID() == KeyEvent.KEY_PRESSED && e.getModifiersEx() == 0) {
                long d = switch (e.getKeyCode()) { case KeyEvent.VK_LEFT -> -1; case KeyEvent.VK_RIGHT -> 1; case KeyEvent.VK_UP -> -perRow; case KeyEvent.VK_DOWN -> perRow; case KeyEvent.VK_PAGE_UP -> -20L * perRow; case KeyEvent.VK_PAGE_DOWN -> 20L * perRow; default -> 0; };
                if (d != 0) { if (caret + d >= 0 && caret + d < diff.length) moveTo(caret + d); e.consume(); return; }
            }
            if (e.getID() == KeyEvent.KEY_TYPED && !e.isControlDown() && !e.isAltDown()) {
                int v = Character.digit(e.getKeyChar(), 16), o = offset(s, caret);
                if (v >= 0 && o >= 0) {
                    byte[] n = nibble == 0 || s.undo.isEmpty() ? s.data.clone() : s.data;
                    byte old = n[o];
                    if (n != s.data) change(s, n);
                    n[o] = (byte) (nibble == 0 ? v << 4 | old & 15 : old & 0xF0 | v);
                    if (nibble == 0) { nibble = 1; repaint(); } else moveTo(caret + 1);
                    later.restart();
                    e.consume();
                    return;
                }
            }
            super.processKeyEvent(e);
        }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0;
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB);
            Rectangle c = g.getClipBounds();
            g.setColor(Theme.get("editor"));
            g.fillRect(c.x, c.y, c.width, c.height);
            g.setFont(getFont());
            FontMetrics f = g.getFontMetrics();
            int lh = lh(), cw = cw();
            for (int i = Math.max(0, c.y / lh); i < rows.length && i * lh <= c.y + c.height; i++) {
                int y = i * lh, first = -1;
                for (int k = 0; k < perRow; k++) {
                    long p = rows[i] * perRow + k;
                    if (p >= diff.length) break;
                    int run = diff.indexAt(p), o = offset(s, p), x = (10 + k * 3) * cw, tx = (11 + perRow * 3 + k) * cw;
                    boolean same = run < 0 || diff.runs.get(run).same();
                    if (o >= 0 && first < 0) first = o;
                    Color bg = o < 0 ? Theme.get("gap") : same ? null : Theme.get(offset(l ? right : left, p) < 0 ? (l ? "left" : "right") : "inline");
                    if (bg != null) { g.setColor(bg); g.fillRect(x - cw / 2, y, cw * 3, lh); g.fillRect(tx, y, cw, lh); }
                    if (p == caret) { g.setColor(Theme.get("current")); g.drawRect(x - 2, y, cw * 2 + 3, lh - 1); g.drawRect(tx, y, cw - 1, lh - 1); if (isFocusOwner()) g.fillRect(x + nibble * cw, y + lh - 3, cw, 2); }
                    if (o < 0 || o >= s.data.length) continue;
                    int b = s.data[o] & 255;
                    g.setColor(Theme.get("text"));
                    g.drawString(String.format("%02X", b), x, y + f.getAscent() + 1);
                    g.setColor(Theme.get(b >= 32 && b < 127 ? "string" : "gutterText"));
                    g.drawString(b >= 32 && b < 127 ? String.valueOf((char) b) : "·", tx, y + f.getAscent() + 1);
                }
                g.setColor(Theme.get("gutterText"));
                if (first >= 0) g.drawString(String.format("%08X", first), cw / 2, y + f.getAscent() + 1);
            }
        }
    }

    @Override String type() { return "hex"; }
    @Override String icon() { return "hex"; }
    @Override String title() { return left.name().isEmpty() ? "Binario" : left.name().equals(right.name()) || right.name().isEmpty() ? "Hex: " + left.name() : left.name() + " ↔ " + right.name(); }
    @Override Map<String, Object> session() { Map<String, Object> m = base(); m.put("left", path(left)); m.put("right", path(right)); return m; }
    @Override void restore(Map<String, Object> s) { load(Json.str(s, "left", ""), Json.str(s, "right", "")); }
    @Override boolean dirty() { return left.dirty || right.dirty; }
    @Override boolean saveAll() { return (!left.dirty || save(left)) && (!right.dirty || save(right)); }
    @Override void settingsChanged() { left.pane.setFont(Theme.mono()); right.pane.setFont(Theme.mono()); layoutRows(); }
    @Override void closed() { version++; later.stop(); }

}
