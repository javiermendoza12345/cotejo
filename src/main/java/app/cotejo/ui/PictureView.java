package app.cotejo.ui;

import app.cotejo.core.ImageDiff;
import app.cotejo.core.Json;
import app.cotejo.vfs.VFile;
import app.cotejo.vfs.Vfs;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;

/** Image comparison with a result pane and a pixel magnifier. */
final class PictureView extends View {
    static final String MASKS = "*.png;*.jpg;*.jpeg;*.gif;*.bmp;*.wbmp;*.tif;*.tiff;*.webp;*.psd;*.tga;*.pcx;*.ico;*.cur";

    private final BufferedImage[] img = new BufferedImage[2];
    private final VFile[] file = new VFile[2];
    private final PathBar[] bar = new PathBar[2];
    private ImageDiff diff;
    private final Canvas[] canvas = {new Canvas(0), new Canvas(1), new Canvas(2)};
    private double zoom = 1;
    private final Act fit;
    private int side, dx, dy, px = -1, py = -1, version;
    private final JSpinner tol = RulesDialog.spinner(0, 0, 255), ox = RulesDialog.spinner(0, -9999, 9999), oy = RulesDialog.spinner(0, -9999, 9999);
    private final JComboBox<String> mode = new JComboBox<>(new String[] {"Tolerancia", "Grado de diferencia", "Mezcla", "XOR", "Resta"});
    private final List<int[]> replaced = new ArrayList<>();
    private final Loupe loupe = new Loupe();

    PictureView(MainFrame f) {
        super(f);
        Act reload = act("view.reload", "Volver a cargar", "reload", "F5", () -> { for (int i = 0; i < 2; i++) if (file[i] != null) open(i, file[i].path()); });
        Act rot = act("pic.rotate", "Girar 90° el lado activo", "rotate", null, () -> transform(ImageDiff::rotate)), fh = act("pic.flipH", "Voltear horizontalmente el lado activo", "fliph", null, () -> transform(x -> ImageDiff.flip(x, true)));
        Act fv = act("pic.flipV", "Voltear verticalmente el lado activo", "flipv", null, () -> transform(x -> ImageDiff.flip(x, false)));
        Act sc = act("pic.scale", "Escalar el lado activo al tamaño del otro", null, null, () -> { BufferedImage o = img[1 - side]; if (o != null) transform(x -> ImageDiff.scale(x, o.getWidth(), o.getHeight())); });
        fit = toggle("pic.fit", "Ajustar a la ventana", "fit", "ctrl 0", true, this::refit);
        Act in = act("pic.zoomIn", "Acercar", "expand", "ctrl PLUS", () -> zoom(1.5)), outA = act("pic.zoomOut", "Alejar", "collapse", "ctrl MINUS", () -> zoom(1 / 1.5)), one = act("pic.one", "Tamaño real", null, "ctrl 1", () -> { fit.set(false); zoom = 1; refresh(); });
        Act rep = act("pic.replace", "Tratar los colores bajo el cursor como equivalentes", null, null, this::addReplacement), clear = act("pic.clearReplace", "Quitar colores equivalentes", null, null, () -> { replaced.clear(); compare(); });
        menu("Imagen", reload, null, rot, fh, fv, sc, null, fit, in, outA, one, null, rep, clear);
        JPanel opts = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 6, 4));
        label(opts, "Resultado", mode);
        label(opts, "Tolerancia", tol);
        label(opts, "Desplazar derecha X", ox);
        label(opts, "Y", oy);
        mode.addActionListener(e -> compare());
        tol.addChangeListener(e -> compare());
        ox.addChangeListener(e -> { dx = (int) ox.getValue(); compare(); });
        oy.addChangeListener(e -> { dy = (int) oy.getValue(); compare(); });
        JPanel north = new JPanel(new BorderLayout());
        north.add(toolbar(reload, null, rot, fh, fv, null, fit, in, outA, "", status), BorderLayout.NORTH);
        north.add(opts, BorderLayout.SOUTH);
        add(north, BorderLayout.NORTH);
        JPanel grid = new JPanel(new GridLayout(1, 3, 4, 0));
        JScrollPane[] sp = new JScrollPane[3];
        for (int i = 0; i < 3; i++) {
            int k = i;
            sp[i] = new JScrollPane(canvas[i]);
            JPanel p = new JPanel(new BorderLayout());
            if (i < 2) { bar[i] = new PathBar(i == 0 ? "Imagen izquierda" : "Imagen derecha", false, s -> open(k, s)); p.add(bar[i], BorderLayout.NORTH); Ui.drop(canvas[i], l -> { if (l.size() > 1) load(l.get(0).getPath(), l.get(1).getPath()); else open(k, l.get(0).getPath()); }); }
            else { JLabel t = new JLabel("Resultado"); t.setBorder(javax.swing.BorderFactory.createEmptyBorder(7, 6, 7, 6)); p.add(t, BorderLayout.NORTH); }
            p.add(sp[i]);
            grid.add(p);
            if (i > 0) { sp[i].getVerticalScrollBar().setModel(sp[0].getVerticalScrollBar().getModel()); sp[i].getHorizontalScrollBar().setModel(sp[0].getHorizontalScrollBar().getModel()); }
        }
        sp[0].addComponentListener(new java.awt.event.ComponentAdapter() { @Override public void componentResized(java.awt.event.ComponentEvent e) { refit(); } });
        add(grid);
        add(loupe, BorderLayout.SOUTH);
        say("Elija dos imágenes");
    }

    private static void label(JPanel p, String t, JComponent c) { JLabel l = new JLabel(t); l.setLabelFor(c); p.add(l); p.add(c); }

    void load(String l, String r) { if (!l.isBlank()) open(0, l); if (!r.isBlank()) open(1, r); }

    private void open(int i, String spec) {
        Ui.bg(this, () -> {
            VFile f = Vfs.resolve(spec);
            BufferedImage b = ImageIO.read(new ByteArrayInputStream(f.readAll()));
            if (b == null) throw new java.io.IOException("Formato de imagen no reconocido: " + f.name());
            return new Object[] {f, ImageDiff.argb(b)};
        }, r -> { file[i] = (VFile) r[0]; img[i] = (BufferedImage) r[1]; bar[i].text(file[i].path()); compare(); titleChanged(); });
    }

    private void transform(java.util.function.UnaryOperator<BufferedImage> op) { if (img[side] == null) return; img[side] = op.apply(img[side]); compare(); }

    private void compare() {
        int v = ++version;
        if (img[0] == null || img[1] == null) { diff = null; refit(); return; }
        BufferedImage a = img[0], b = img[1];
        int t = (int) tol.getValue();
        ImageDiff.Mode m = ImageDiff.Mode.values()[mode.getSelectedIndex()];
        List<int[]> rep = new ArrayList<>(replaced);
        int x = dx, y = dy;
        Ui.bg(this, () -> new ImageDiff(a, b, x, y, t, m, rep), d -> {
            if (v != version) return;
            diff = d;
            long n = Math.max(1, d.same + d.similar + d.different);
            say(String.format("%d×%d y %d×%d   %,d píxeles distintos (%.2f %%), %,d dentro de la tolerancia", a.getWidth(), a.getHeight(), b.getWidth(), b.getHeight(), d.different, 100.0 * d.different / n, d.similar));
            refit();
        });
    }

    private Dimension space() {
        if (diff != null) return new Dimension(diff.image.getWidth(), diff.image.getHeight());
        int w = 1, h = 1;
        for (BufferedImage b : img) if (b != null) { w = Math.max(w, b.getWidth()); h = Math.max(h, b.getHeight()); }
        return new Dimension(w, h);
    }

    private void refit() {
        if (fit.on() && canvas[0].getParent() != null) {
            Dimension d = space(), v = ((javax.swing.JViewport) canvas[0].getParent()).getExtentSize();
            if (v.width > 20) zoom = Math.min(8, Math.min((v.width - 2.0) / d.width, (v.height - 2.0) / d.height));
        }
        refresh();
    }

    private void zoom(double f) { fit.set(false); zoom = Math.max(0.02, Math.min(40, zoom * f)); refresh(); }
    private void refresh() { for (Canvas c : canvas) { c.revalidate(); c.repaint(); } loupe.repaint(); }

    /** Pixel of an input image at a position of the shared space, or null outside it. */
    private Integer pixel(int i, int x, int y) {
        BufferedImage b = img[i];
        if (b == null) return null;
        x += Math.min(0, dx) - (i == 1 ? dx : 0);
        y += Math.min(0, dy) - (i == 1 ? dy : 0);
        return x < 0 || y < 0 || x >= b.getWidth() || y >= b.getHeight() ? null : b.getRGB(x, y);
    }

    private void addReplacement() {
        Integer a = pixel(0, px, py), b = pixel(1, px, py);
        if (a == null || b == null) { say("Ponga el cursor sobre un píxel de ambas imágenes y use el atajo o el menú contextual"); return; }
        replaced.add(new int[] {a, b});
        compare();
    }

    private final class Canvas extends JComponent {
        private final int i;
        Canvas(int i) {
            this.i = i;
            MouseAdapter m = new MouseAdapter() {
                @Override public void mouseMoved(MouseEvent e) { px = (int) (e.getX() / zoom); py = (int) (e.getY() / zoom); loupe.repaint(); }
                @Override public void mousePressed(MouseEvent e) { if (i < 2) { side = i; for (Canvas c : canvas) c.repaint(); } popup(e); }
                @Override public void mouseReleased(MouseEvent e) { popup(e); }
                private void popup(MouseEvent e) { if (e.isPopupTrigger()) View.popup(acts.get("pic.replace"), acts.get("pic.clearReplace"), null, acts.get("pic.rotate"), acts.get("pic.flipH"), acts.get("pic.flipV"), acts.get("pic.scale")).show(Canvas.this, e.getX(), e.getY()); }
                @Override public void mouseWheelMoved(java.awt.event.MouseWheelEvent e) { if (e.isControlDown()) zoom(e.getWheelRotation() < 0 ? 1.25 : 0.8); else getParent().dispatchEvent(javax.swing.SwingUtilities.convertMouseEvent(Canvas.this, e, getParent())); }
            };
            addMouseListener(m);
            addMouseMotionListener(m);
            addMouseWheelListener(m);
        }
        @Override public Dimension getPreferredSize() { Dimension d = space(); return new Dimension((int) (d.width * zoom), (int) (d.height * zoom)); }
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0;
            Rectangle c = g.getClipBounds();
            boolean dark = Theme.dark;
            for (int y = c.y / 10; y <= (c.y + c.height) / 10; y++) for (int x = c.x / 10; x <= (c.x + c.width) / 10; x++) { g.setColor((x + y) % 2 == 0 ? new Color(dark ? 0x2b2d30 : 0xffffff) : new Color(dark ? 0x232528 : 0xececec)); g.fillRect(x * 10, y * 10, 10, 10); }
            BufferedImage b = i == 2 ? diff == null ? null : diff.image : img[i];
            if (b == null) return;
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, zoom < 1 ? RenderingHints.VALUE_INTERPOLATION_BILINEAR : RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            int x = i == 2 ? 0 : -Math.min(0, dx) + (i == 1 ? dx : 0), y = i == 2 ? 0 : -Math.min(0, dy) + (i == 1 ? dy : 0);
            g.drawImage(b, (int) (x * zoom), (int) (y * zoom), (int) Math.max(1, b.getWidth() * zoom), (int) Math.max(1, b.getHeight() * zoom), null);
            if (i == side) { g.setColor(Theme.get("current")); Rectangle r = getVisibleRect(); g.drawRect(r.x, r.y, r.width - 1, r.height - 1); }
        }
    }

    /** Pixels around the mouse on both images. */
    private final class Loupe extends JComponent {
        @Override public Dimension getPreferredSize() { return new Dimension(200, 112); }
        @Override protected void paintComponent(Graphics g) {
            int s = 11, n = 9;
            for (int i = 0; i < 2; i++) {
                int x0 = 10 + i * 330;
                for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) {
                    Integer p = px < 0 ? null : pixel(i, px + x - n / 2, py + y - n / 2);
                    g.setColor(p == null ? Theme.get("gap") : new Color(p));
                    g.fillRect(x0 + x * s, 6 + y * s, s, s);
                }
                g.setColor(Theme.get("current"));
                g.drawRect(x0 + n / 2 * s, 6 + n / 2 * s, s, s);
                Integer p = px < 0 ? null : pixel(i, px, py);
                g.setColor(getForeground());
                g.drawString(i == 0 ? "Izquierda" : "Derecha", x0 + n * s + 12, 24);
                g.drawString(p == null ? "–" : String.format("X %d  Y %d", px, py), x0 + n * s + 12, 44);
                if (p != null) g.drawString(String.format("RGB %d, %d, %d  A %d", p >> 16 & 255, p >> 8 & 255, p & 255, p >>> 24), x0 + n * s + 12, 64);
                if (p != null) g.drawString(String.format("#%06X", p & 0xffffff), x0 + n * s + 12, 84);
            }
        }
    }

    private String path(int i) { return file[i] == null ? "" : file[i].path(); }
    @Override String type() { return "picture"; }
    @Override String icon() { return "image"; }
    @Override String title() { return file[0] == null ? "Imágenes" : file[0].name(); }
    @Override Map<String, Object> session() { Map<String, Object> m = base(); m.put("left", path(0)); m.put("right", path(1)); return m; }
    @Override void restore(Map<String, Object> s) { load(Json.str(s, "left", ""), Json.str(s, "right", "")); }
}
