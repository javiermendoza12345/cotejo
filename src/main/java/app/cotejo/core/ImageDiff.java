package app.cotejo.core;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

/** Pixel comparison and image transformations. */
public final class ImageDiff {
    public enum Mode { TOLERANCE, RANGE, BLEND, XOR, SUBTRACT }

    public final BufferedImage image;
    public long same, similar, different;

    /** @param replaced pairs {leftRgb, rightRgb} considered equivalent */
    public ImageDiff(BufferedImage a, BufferedImage b, int dx, int dy, int tolerance, Mode mode, List<int[]> replaced) {
        int x0 = Math.min(0, dx), y0 = Math.min(0, dy);
        int w = Math.max(a.getWidth(), b.getWidth() + dx) - x0, h = Math.max(a.getHeight(), b.getHeight() + dy) - y0;
        image = new BufferedImage(Math.max(1, w), Math.max(1, h), BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int ax = x + x0, ay = y + y0, bx = ax - dx, by = ay - dy;
            boolean ia = ax >= 0 && ay >= 0 && ax < a.getWidth() && ay < a.getHeight(), ib = bx >= 0 && by >= 0 && bx < b.getWidth() && by < b.getHeight();
            if (!ia && !ib) { image.setRGB(x, y, 0x808080); continue; }
            int p = ia ? a.getRGB(ax, ay) : 0, q = ib ? b.getRGB(bx, by) : 0;
            int d = ia && ib ? distance(p, q) : 256;
            if (d > 0 && ia && ib) for (int[] r : replaced) if ((p & 0xffffff) == (r[0] & 0xffffff) && (q & 0xffffff) == (r[1] & 0xffffff)) { d = Math.min(d, tolerance); break; }
            if (d == 0) same++; else if (d <= tolerance) similar++; else different++;
            int g = gray(ia ? p : q);
            int out = switch (mode) {
                case TOLERANCE -> d == 0 ? g << 16 | g << 8 | g : d <= tolerance ? 0x3050ff : 0xff2020;
                case RANGE -> d == 0 ? 0 : d > 255 ? 0xffffff : java.awt.Color.HSBtoRGB(0.66f - 0.66f * d / 255f, 1f, 0.45f + 0.55f * d / 255f) & 0xffffff;
                case BLEND -> mix(p, q);
                case XOR -> (p ^ q) & 0xffffff;
                case SUBTRACT -> Math.abs((p >> 16 & 255) - (q >> 16 & 255)) << 16 | Math.abs((p >> 8 & 255) - (q >> 8 & 255)) << 8 | Math.abs((p & 255) - (q & 255));
            };
            image.setRGB(x, y, out);
        }
    }

    static int distance(int p, int q) {
        int m = 0;
        for (int s = 0; s < 32; s += 8) m = Math.max(m, Math.abs((p >> s & 255) - (q >> s & 255)));
        return m;
    }

    private static int gray(int p) { return 128 + ((p >> 16 & 255) * 30 + (p >> 8 & 255) * 59 + (p & 255) * 11) / 200; }

    private static int mix(int p, int q) {
        return ((p >> 16 & 255) + (q >> 16 & 255)) / 2 << 16 | ((p >> 8 & 255) + (q >> 8 & 255)) / 2 << 8 | ((p & 255) + (q & 255)) / 2;
    }

    public static BufferedImage argb(BufferedImage s) {
        BufferedImage r = new BufferedImage(s.getWidth(), s.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = r.createGraphics();
        g.drawImage(s, 0, 0, null);
        g.dispose();
        return r;
    }

    public static BufferedImage rotate(BufferedImage s) {
        int w = s.getWidth(), h = s.getHeight();
        BufferedImage r = new BufferedImage(h, w, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) r.setRGB(h - 1 - y, x, s.getRGB(x, y));
        return r;
    }

    public static BufferedImage flip(BufferedImage s, boolean horizontal) {
        int w = s.getWidth(), h = s.getHeight();
        BufferedImage r = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) r.setRGB(horizontal ? w - 1 - x : x, horizontal ? y : h - 1 - y, s.getRGB(x, y));
        return r;
    }

    public static BufferedImage scale(BufferedImage s, int w, int h) {
        BufferedImage r = new BufferedImage(Math.max(1, w), Math.max(1, h), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = r.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.drawImage(s, 0, 0, r.getWidth(), r.getHeight(), null);
        g.dispose();
        return r;
    }

    public static List<int[]> noReplacements() { return new ArrayList<>(); }
}
