package app.cotejo.ui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import javax.swing.Icon;
import javax.swing.UIManager;

/** Line icons on a 16x16 grid, described as compact path strings: M x y, L x y..., Z closes, O x y r circle, F fills the rest. */
final class Icons implements Icon {
    private final String path;
    private final int size;
    private final Color color;

    private Icons(String path, int size, Color color) { this.path = path; this.size = size; this.color = color; }

    static Icon of(String name) { return of(name, 16, null); }
    static Icon of(String name, int size, Color color) { return new Icons(path(name), size, color); }

    private static String path(String n) {
        return switch (n) {
            case "home" -> "M 2 8 L 8 2.5 14 8 M 4 7 L 4 13.5 12 13.5 12 7 M 6.7 13.5 L 6.7 9.5 9.3 9.5 9.3 13.5";
            case "text" -> "M 3 1.5 L 10 1.5 13 4.5 13 14.5 3 14.5 Z M 5.5 6 L 10.5 6 M 5.5 8.5 L 10.5 8.5 M 5.5 11 L 9 11";
            case "merge" -> "M 3 2 L 3 5 8 9 8 14 M 13 2 L 13 5 8 9 M 5.8 11.8 L 8 14 10.2 11.8";
            case "folder" -> "M 1.5 3.5 L 6 3.5 7.5 5 14.5 5 14.5 13 1.5 13 Z";
            case "foldermerge" -> "M 1.5 3.5 L 6 3.5 7.5 5 14.5 5 14.5 13 1.5 13 Z M 5 7 L 8 9.5 11 7 M 8 9.5 L 8 11.8";
            case "sync" -> "M 13.5 6 L 11.5 3.5 8 2.5 4.5 3.7 2.6 6.8 M 13.7 2.5 L 13.5 6 10 5.8 M 2.5 10 L 4.5 12.5 8 13.5 11.5 12.3 13.4 9.2 M 2.3 13.5 L 2.5 10 6 10.2";
            case "table" -> "M 1.5 2.5 L 14.5 2.5 14.5 13.5 1.5 13.5 Z M 1.5 6 L 14.5 6 M 1.5 9.8 L 14.5 9.8 M 6 2.5 L 6 13.5 M 10.3 2.5 L 10.3 13.5";
            case "hex" -> "M 8 1.5 L 13.7 4.7 13.7 11.3 8 14.5 2.3 11.3 2.3 4.7 Z M 6 6 L 6 10 M 10 6 L 10 10 M 6 8 L 10 8";
            case "image" -> "M 1.5 2.5 L 14.5 2.5 14.5 13.5 1.5 13.5 Z O 5 6 1.2 M 2 12.5 L 6.5 8.5 9 11 11.5 8 14 11";
            case "registry" -> "M 2 2 L 7 2 7 7 2 7 Z M 9.5 3 L 14 3 14 7.5 9.5 7.5 Z M 2 9 L 7 9 7 14 2 14 Z M 9 9 L 14 9 14 14 9 14 Z";
            case "media" -> "M 6 12 L 6 3.5 13 2 13 10.5 O 4.3 12 1.7 O 11.3 10.5 1.7";
            case "version" -> "O 8 8 6.3 M 8 7.2 L 8 11.3 M 8 4.6 L 8 5.3";
            case "patch" -> "M 3 1.5 L 13 1.5 13 14.5 3 14.5 Z M 8 3.8 L 8 7.8 M 6 5.8 L 10 5.8 M 6 11 L 10 11";
            case "edit" -> "M 2.5 13.5 L 3.3 10.3 11 2.6 13.4 5 5.7 12.7 Z M 9.4 4.2 L 11.8 6.6";
            case "save" -> "M 2 2 L 11.5 2 14 4.5 14 14 2 14 Z M 4.5 2 L 4.5 6 10.5 6 10.5 2 M 4.5 14 L 4.5 9 11.5 9 11.5 14";
            case "open" -> "M 1.5 12.5 L 1.5 3.5 5.5 3.5 7 5 13 5 13 7 M 1.5 12.5 L 4 7 15 7 12.7 12.5 Z";
            case "reload" -> "M 13.5 8 L 12.4 11.3 9.6 13.3 6.3 13.3 3.5 11.3 2.5 8 3.6 4.7 6.4 2.7 9.7 2.7 12.6 4.8 M 13 1.8 L 12.8 5 9.6 4.8";
            case "swap" -> "M 2 5.5 L 14 5.5 11 2.5 M 14 10.5 L 2 10.5 5 13.5";
            case "next" -> "M 8 2.5 L 8 12.5 M 4 8.7 L 8 12.7 12 8.7";
            case "prev" -> "M 8 13.5 L 8 3.5 M 4 7.3 L 8 3.3 12 7.3";
            case "right" -> "M 2.5 8 L 12.7 8 M 8.7 4 L 12.7 8 8.7 12";
            case "left" -> "M 13.5 8 L 3.3 8 M 7.3 4 L 3.3 8 7.3 12";
            case "all" -> "M 2 4 L 14 4 M 2 8 L 14 8 M 2 12 L 14 12";
            case "diffs" -> "M 3 5.5 L 13 5.5 M 3 10.5 L 13 10.5 M 10.5 2.5 L 5.5 13.5";
            case "same" -> "M 3 5.5 L 13 5.5 M 3 10.5 L 13 10.5";
            case "context" -> "M 2 3 L 14 3 M 4 6.3 L 12 6.3 M 4 9.7 L 12 9.7 M 2 13 L 14 13";
            case "minor" -> "M 2 6.5 L 4.5 4.5 7 5 9 6.5 11.5 6.5 14 4.5 M 2 11.5 L 4.5 9.5 7 10 9 11.5 11.5 11.5 14 9.5";
            case "rules" -> "M 2 4 L 14 4 M 2 8 L 14 8 M 2 12 L 14 12 F O 5 4 1.8 O 11 8 1.8 O 6.5 12 1.8";
            case "find" -> "O 7 7 4.5 M 10.3 10.3 L 14 14";
            case "report" -> "M 3 1.5 L 13 1.5 13 14.5 3 14.5 Z M 5.7 11.5 L 5.7 8 M 8 11.5 L 8 5 M 10.3 11.5 L 10.3 9";
            case "expand" -> "M 8 3 L 8 13 M 3 8 L 13 8";
            case "collapse" -> "M 3 8 L 13 8";
            case "stop" -> "M 4 4 L 12 4 12 12 4 12 Z";
            case "delete" -> "M 3 4.5 L 13 4.5 M 6 4.5 L 6 2.5 10 2.5 10 4.5 M 4.3 4.5 L 5 13.5 11 13.5 11.7 4.5";
            case "filter" -> "M 2 3 L 14 3 9.5 8.5 9.5 13.5 6.5 11.5 6.5 8.5 Z";
            case "settings" -> "O 8 8 2.3 M 8 1.5 L 8 3.7 M 8 12.3 L 8 14.5 M 1.5 8 L 3.7 8 M 12.3 8 L 14.5 8 M 3.4 3.4 L 5 5 M 11 11 L 12.6 12.6 M 3.4 12.6 L 5 11 M 11 5 L 12.6 3.4";
            case "rotate" -> "M 13 9 L 12 12 9 13.7 5.7 13.2 3.3 10.8 3 7.5 4.7 4.6 8 3.5 11 3.5 M 8.7 1 L 11.3 3.5 8.7 6";
            case "fliph" -> "M 8 1.5 L 8 14.5 M 6 4 L 6 12 1.5 12 Z M 10 4 L 10 12 14.5 12 Z";
            case "flipv" -> "M 1.5 8 L 14.5 8 M 4 6 L 12 6 12 1.5 Z M 4 10 L 12 10 12 14.5 Z";
            case "fit" -> "M 2 5.5 L 2 2 5.5 2 M 10.5 2 L 14 2 14 5.5 M 14 10.5 L 14 14 10.5 14 M 5.5 14 L 2 14 2 10.5";
            case "undo" -> "M 5.5 2.5 L 2.5 5.5 5.5 8.5 M 2.5 5.5 L 10 5.5 13 7.5 13 10.5 10.5 13 6 13";
            case "redo" -> "M 10.5 2.5 L 13.5 5.5 10.5 8.5 M 13.5 5.5 L 6 5.5 3 7.5 3 10.5 5.5 13 10 13";
            case "up" -> "M 3 13.5 L 3 7 12 7 M 8.8 3.8 L 12 7 8.8 10.2";
            case "play" -> "F M 4.5 2.5 L 13 8 4.5 13.5 Z";
            case "pause" -> "F M 4 3 L 7 3 7 13 4 13 Z M 9.5 3 L 12.5 3 12.5 13 9.5 13 Z";
            case "star" -> "M 8 1.8 L 9.9 5.9 14.3 6.4 11 9.4 11.9 13.8 8 11.6 4.1 13.8 5 9.4 1.7 6.4 6.1 5.9 Z";
            default -> "O 8 8 3";
        };
    }

    @Override public int getIconWidth() { return size; }
    @Override public int getIconHeight() { return size; }

    @Override public void paintIcon(Component c, Graphics g0, int x, int y) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.translate(x, y);
        g.scale(size / 16.0, size / 16.0);
        Color fg = color != null ? color : UIManager.getColor("Label.foreground");
        if (c != null && !c.isEnabled()) fg = UIManager.getColor("Label.disabledForeground");
        g.setColor(fg == null ? Color.GRAY : fg);
        g.setStroke(new BasicStroke(1.3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        paint(g);
        g.dispose();
    }

    private void paint(Graphics2D g) {
        String[] t = path.split(" ");
        Path2D p = new Path2D.Double();
        boolean fill = false;
        int i = 0;
        char op = 'M';
        while (i < t.length) {
            char c = t[i].charAt(0);
            if (Character.isLetter(c)) { op = c; i++; }
            if (op == 'F') { g.draw(p); p.reset(); fill = true; op = 'M'; continue; }
            if (op == 'Z') { p.closePath(); op = 'M'; continue; }
            double a = Double.parseDouble(t[i++]), b = Double.parseDouble(t[i++]);
            if (op == 'O') { double r = Double.parseDouble(t[i++]); p.append(new java.awt.geom.Ellipse2D.Double(a - r, b - r, 2 * r, 2 * r), false); }
            else if (op == 'M') p.moveTo(a, b);
            else p.lineTo(a, b);
        }
        if (fill) g.fill(p); else g.draw(p);
    }

    /** Application icon: two overlapping sheets, one per compared side. */
    static BufferedImage app(int s) {
        BufferedImage im = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = im.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.scale(s / 32.0, s / 32.0);
        g.setColor(new Color(0x1f3a5f));
        g.fillRoundRect(0, 0, 32, 32, 8, 8);
        g.setColor(new Color(0xf2a65a));
        g.fillRoundRect(5, 6, 13, 20, 3, 3);
        g.setColor(new Color(0x1f3a5f));
        g.fillRoundRect(13, 5, 15, 22, 4, 4);
        g.setColor(new Color(0x7fd1ae));
        g.fillRoundRect(14, 6, 13, 20, 3, 3);
        g.setColor(new Color(0x1f3a5f));
        g.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.drawLine(17, 13, 24, 13);
        g.drawLine(17, 19, 24, 19);
        g.drawLine(22, 9, 19, 23);
        g.dispose();
        return im;
    }
}
