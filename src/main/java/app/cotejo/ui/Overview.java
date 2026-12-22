package app.cotejo.ui;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Rectangle;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.function.IntUnaryOperator;
import java.util.function.Supplier;
import javax.swing.JComponent;
import javax.swing.JScrollPane;

/** Thumbnail of the whole comparison; click or drag to move. */
final class Overview extends JComponent {
    private final JScrollPane scroll;
    private final Supplier<Integer> count;
    private final IntUnaryOperator kind;

    /** @param kind row kind of a visible index */
    Overview(JScrollPane scroll, Supplier<Integer> count, IntUnaryOperator kind) {
        this.scroll = scroll;
        this.count = count;
        this.kind = kind;
        setToolTipText("Vista general: haga clic para ir a esa parte");
        setPreferredSize(new Dimension(18, 10));
        scroll.getViewport().addChangeListener(e -> repaint());
        MouseAdapter m = new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) { go(e.getY()); }
            @Override public void mouseDragged(MouseEvent e) { go(e.getY()); }
        };
        addMouseListener(m);
        addMouseMotionListener(m);
    }

    private void go(int y) {
        var b = scroll.getVerticalScrollBar();
        b.setValue((int) ((double) y / Math.max(1, getHeight()) * b.getMaximum()) - b.getVisibleAmount() / 2);
    }

    @Override protected void paintComponent(Graphics g) {
        g.setColor(Theme.get("gutter"));
        g.fillRect(0, 0, getWidth(), getHeight());
        int n = count.get(), h = getHeight();
        if (n > 0) {
            // Short content only uses the part of the bar that matches its real height.
            java.awt.Component v = scroll.getViewport().getView();
            double used = Math.min(1, (double) v.getPreferredSize().height / Math.max(1, Math.max(v.getHeight(), scroll.getViewport().getHeight()))), ph = h * used / n;
            if (n <= h) {
                for (int i = 0; i < n; i++) { Color c = Theme.mark((byte) kind.applyAsInt(i)); if (c != null) { g.setColor(c); g.fillRect(3, (int) (i * ph), getWidth() - 6, Math.max(1, (int) Math.ceil(ph))); } }
            } else {
                for (int y = 0; y < h; y++) {
                    Color best = null;
                    for (int i = (int) ((long) y * n / h), e = (int) ((long) (y + 1) * n / h); i < e; i++) { Color c = Theme.mark((byte) kind.applyAsInt(i)); if (c != null) { best = c; break; } }
                    if (best != null) { g.setColor(best); g.fillRect(3, y, getWidth() - 6, 1); }
                }
            }
        }
        Rectangle r = scroll.getViewport().getViewRect();
        int total = Math.max(1, Math.max(scroll.getVerticalScrollBar().getMaximum(), r.height));
        g.setColor(Theme.get("current"));
        int y = (int) ((long) r.y * h / total), hh = Math.max(8, (int) ((long) r.height * h / total));
        g.drawRect(0, y, getWidth() - 1, Math.min(hh, h - y) - 1);
    }
}
