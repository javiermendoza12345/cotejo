package app.cotejo.ui;

import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import javax.swing.JComponent;

/** Line numbers, bookmarks and the buttons that copy a section to the other side. */
final class Gutter extends JComponent {
    private final CodePane pane;
    private final CodePane.Rows rows;
    private final boolean pointsRight;
    /** Bookmark number to line. */
    final Map<Integer, Integer> bookmarks = new TreeMap<>();
    /** Tooltip of the button in a row, or null when that row has none. */
    IntFunction<String> button = r -> null;
    IntConsumer onButton = r -> {};
    /** Row range drawn as the current section. */
    int currentStart = -1, currentEnd = -1;

    Gutter(CodePane pane, CodePane.Rows rows, boolean pointsRight) {
        this.pane = pane;
        this.rows = rows;
        this.pointsRight = pointsRight;
        setToolTipText("");
        MouseAdapter m = new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {
                int r = rowAt(e.getY());
                if (r < 0) return;
                if (button.apply(r) != null && inButton(e.getX())) onButton.accept(r);
                else if (rows.line(r) >= 0) {
                    int l = rows.line(r);
                    pane.requestFocusInWindow();
                    if (l + 1 < pane.document().size()) pane.select(l, 0, l + 1, 0); else pane.select(l, 0, l, pane.document().line(l).length());
                }
            }
            @Override public void mouseMoved(MouseEvent e) {
                int r = rowAt(e.getY());
                setCursor(Cursor.getPredefinedCursor(r >= 0 && inButton(e.getX()) && button.apply(r) != null ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
            }
        };
        addMouseListener(m);
        addMouseMotionListener(m);
    }

    private boolean inButton(int x) { return pointsRight ? x >= getWidth() - 20 : x <= 20; }

    private int rowAt(int y) {
        CodePane.Layout l = pane.layoutModel();
        int v = y / pane.lineHeight();
        if (v < 0 || v >= l.visualLines()) return -1;
        int r = l.vis[l.at(v)];
        return r < rows.count() ? r : -1;
    }

    @Override public String getToolTipText(MouseEvent e) { int r = rowAt(e.getY()); return r >= 0 && inButton(e.getX()) ? button.apply(r) : null; }

    @Override public Dimension getPreferredSize() {
        FontMetrics f = getFontMetrics(Theme.mono());
        return new Dimension(f.charWidth('0') * Math.max(4, String.valueOf(pane.document().size()).length()) + 28, pane.getPreferredSize().height);
    }

    @Override protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0;
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        Rectangle c = g.getClipBounds();
        g.setColor(Theme.get("gutter"));
        g.fillRect(c.x, c.y, c.width, c.height);
        g.setFont(Theme.mono().deriveFont(Theme.mono().getSize2D() - 1));
        FontMetrics f = g.getFontMetrics();
        CodePane.Layout l = pane.layoutModel();
        int lh = pane.lineHeight(), first = c.y / lh;
        if (l.vis.length == 0 || first >= l.visualLines()) return;
        Color text = Theme.get("gutterText"), accent = Theme.get("current");
        for (int v = l.at(Math.max(0, first)); v < l.vis.length && l.topOf(v) * lh <= c.y + c.height; v++) {
            int r = l.vis[v], y = l.topOf(v) * lh, h = l.heightOf(v) * lh;
            if (r >= rows.count()) break;
            int n = rows.line(r);
            Color bg = Theme.row(rows.kind(r), n < 0);
            if (bg != null) { g.setColor(bg); g.fillRect(0, y, getWidth(), h); }
            if (n >= 0) {
                String s = String.valueOf(n + 1);
                g.setColor(text);
                int right = pointsRight ? getWidth() - 22 : getWidth() - 4;
                g.drawString(s, right - f.stringWidth(s), y + f.getAscent() + 2);
                for (Map.Entry<Integer, Integer> b : bookmarks.entrySet()) if (b.getValue() == n) {
                    g.setColor(accent);
                    int bx = pointsRight ? 2 : 20;
                    g.fillRoundRect(bx, y + 2, 13, lh - 4, 4, 4);
                    g.setColor(Color.WHITE);
                    g.drawString(String.valueOf(b.getKey()), bx + 3, y + f.getAscent() + 2);
                }
            }
            if (r >= currentStart && r < currentEnd) { g.setColor(accent); g.fillRect(pointsRight ? getWidth() - 3 : 0, y, 3, h); }
            if (button.apply(r) != null) {
                int x = pointsRight ? getWidth() - 18 : 4, my = y + lh / 2, d = pointsRight ? 1 : -1, tip = pointsRight ? x + 12 : x;
                g.setColor(accent);
                g.fillPolygon(new int[] {tip, tip - 7 * d, tip - 7 * d}, new int[] {my, my - 6, my + 6}, 3);
                g.fillRect(pointsRight ? x : x + 7, my - 2, 5, 4);
            }
        }
    }
}
