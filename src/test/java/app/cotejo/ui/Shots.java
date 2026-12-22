package app.cotejo.ui;

import app.cotejo.core.Settings;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;

/** Development aid: paints every view to PNG files without touching the screen. */
public final class Shots {
    public static void main(String[] a) throws Exception {
        String d = a[0] + "/demo/", out = a[0] + "/shots" + (a.length > 1 ? "-" + a[1] : "") + "/";
        new File(out).mkdirs();
        Settings.load();
        Settings.put("theme", a.length > 1 ? a[1] : "light");
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> { System.out.println("UNCAUGHT"); e.printStackTrace(System.out); });
        MainFrame[] f = new MainFrame[1];
        SwingUtilities.invokeAndWait(() -> {
            Theme.install();
            f[0] = new MainFrame(true);
            f[0].setFocusableWindowState(false);
            f[0].setSize(1280, 800);
            f[0].setLocation(-6000, 0);
            f[0].setVisible(true);
        });
        shot(f[0], out + "home");
        Object[][] s = {{"folder", d + "izq", d + "der"}, {"text", d + "izq/src/Pedido.java", d + "der/src/Pedido.java"}, {"table", d + "izq/datos/precios.csv", d + "der/datos/precios.csv"}, {"hex", d + "izq/bin.dat", d + "der/bin.dat"},
            {"picture", d + "izq/logo.png", d + "der/logo.png"}, {"registry", d + "a.reg", d + "b.reg"}, {"version", "C:/Windows/System32/notepad.exe", "C:/Windows/System32/calc.exe"}, {"edit", d + "base.java", ""}};
        for (Object[] x : s) { SwingUtilities.invokeAndWait(() -> f[0].pair((String) x[0], (String) x[1], (String) x[2])); shot(f[0], out + x[0]); }
        SwingUtilities.invokeAndWait(() -> f[0].merge(d + "izq.java", d + "base.java", d + "der.java", d + "salida.java"));
        shot(f[0], out + "textmerge");
        SwingUtilities.invokeAndWait(() -> f[0].merge(d + "izq", "", d + "der", d + "salida"));
        shot(f[0], out + "foldermerge");
        System.exit(0);
    }

    private static void shot(MainFrame f, String name) throws Exception {
        Thread.sleep(1200);
        SwingUtilities.invokeAndWait(() -> {
            BufferedImage i = new BufferedImage(f.getWidth(), f.getHeight(), BufferedImage.TYPE_INT_RGB);
            f.getRootPane().paint(i.getGraphics());
            try { ImageIO.write(i, "png", new File(name + ".png")); } catch (java.io.IOException e) { throw new RuntimeException(e); }
        });
    }
}
