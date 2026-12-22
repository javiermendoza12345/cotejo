package app.cotejo.ui;

import app.cotejo.core.LineDiff;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.nio.charset.StandardCharsets;
import java.util.List;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JScrollPane;

/** The current line of both sides, one above the other, as text, aligned characters or hexadecimal. */
final class LineDetails extends JPanel {
    private String a, b;
    private LineDiff.Result diff;
    private final JComboBox<String> mode = new JComboBox<>(new String[] {"Texto", "Alineado", "Hexadecimal"});
    private final Canvas canvas = new Canvas();

    LineDetails() {
        super(new BorderLayout());
        JScrollPane s = new JScrollPane(canvas);
        s.setBorder(null);
        add(s);
        JPanel p = new JPanel(new BorderLayout());
        p.add(mode, BorderLayout.NORTH);
        add(p, BorderLayout.EAST);
        mode.getAccessibleContext().setAccessibleName("Forma de ver el detalle");
        mode.addActionListener(e -> canvas.refresh());
        updateFont();
    }

    void updateFont() { canvas.setFont(Theme.mono()); setPreferredSize(new Dimension(100, canvas.getFontMetrics(Theme.mono()).getHeight() * 2 + 26)); revalidate(); }

    void show(String l, String r, LineDiff.Result d) { a = l; b = r; diff = d; canvas.refresh(); }

    private final class Canvas extends JComponent {
        private void refresh() {
            int w = getFontMetrics(getFont()).charWidth('m') * (Math.max(a == null ? 0 : a.length(), b == null ? 0 : b.length()) * (mode.getSelectedIndex() == 2 ? 3 : 1) + 6);
            setPreferredSize(new Dimension(Math.min(w, 200_000), 30));
            revalidate();
            repaint();
        }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0;
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB);
            g.setColor(Theme.get("editor"));
            g.fillRect(0, 0, getWidth(), getHeight());
            Font f = getFont();
            g.setFont(f);
            FontMetrics m = g.getFontMetrics();
            if (mode.getSelectedIndex() == 1 && a != null && b != null) { aligned(g, m); return; }
            row(g, m, a, diff == null ? List.of() : diff.left(), 4);
            row(g, m, b, diff == null ? List.of() : diff.right(), 8 + m.getHeight());
        }

        private void row(Graphics2D g, FontMetrics m, String s, List<LineDiff.Seg> segs, int y) {
            if (s == null) { g.setColor(Theme.get("gap")); g.fillRect(0, y, getWidth(), m.getHeight()); return; }
            boolean hex = mode.getSelectedIndex() == 2;
            int x = 6;
            for (int i = 0; i < s.length() && i < 20_000; i++) {
                int cp = s.codePointAt(i);
                String t = hex ? hex(cp) + " " : visible(new String(Character.toChars(cp)));
                Color c = null;
                for (LineDiff.Seg q : segs) if (i >= q.start() && i < q.end()) c = Theme.get(q.minor() ? "inlineMinor" : "inline");
                x = cell(g, m, t, x, y, c);
                if (cp > 0xffff) i++;
            }
        }

        private int cell(Graphics2D g, FontMetrics m, String t, int x, int y, Color back) {
            int w = m.stringWidth(t);
            if (back != null) { g.setColor(back); g.fillRect(x, y, w, m.getHeight()); }
            g.setColor(Theme.get("text"));
            g.drawString(t, x, y + m.getAscent());
            return x + w;
        }

        /** Pads both lines so equal parts share the same column. */
        private void aligned(Graphics2D g, FontMetrics m) {
            int i = 0, j = 0, x = 6, y1 = 4, y2 = 8 + m.getHeight();
            for (app.cotejo.core.Diff.Block k : app.cotejo.core.Diff.diff(a.chars().toArray(), b.chars().toArray())) {
                x = Math.max(cell(g, m, visible(a.substring(i, k.aStart())), x, y1, null), cell(g, m, visible(b.substring(j, k.bStart())), x, y2, null));
                int p = cell(g, m, visible(a.substring(k.aStart(), k.aEnd())), x, y1, Theme.get("inline")), q = cell(g, m, visible(b.substring(k.bStart(), k.bEnd())), x, y2, Theme.get("inline"));
                g.setColor(Theme.get("gap"));
                if (p < q) g.fillRect(p, y1, q - p, m.getHeight()); else if (q < p) g.fillRect(q, y2, p - q, m.getHeight());
                x = Math.max(p, q);
                i = k.aEnd();
                j = k.bEnd();
            }
            cell(g, m, visible(a.substring(i)), x, y1, null);
            cell(g, m, visible(b.substring(j)), x, y2, null);
        }
    }

    private static String visible(String s) { return s.replace('\t', '→'); }

    private static String hex(int cp) {
        StringBuilder r = new StringBuilder();
        for (byte b : new String(Character.toChars(cp)).getBytes(StandardCharsets.UTF_8)) r.append(String.format("%02X", b));
        return r.toString();
    }
}
