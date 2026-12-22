package app.cotejo.ui;

import app.cotejo.core.Settings;
import java.awt.Dialog;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;

/** Development aid: opens every dialog, paints it to a PNG and closes it. */
public final class DialogShots {
    static MainFrame f;

    public static void main(String[] a) throws Exception {
        String d = a[0] + "/demo/", out = a[0] + "/dialogs/";
        new File(out).mkdirs();
        Settings.load();
        Settings.put("theme", "light");
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> { System.out.println("UNCAUGHT"); e.printStackTrace(System.out); });
        SwingUtilities.invokeAndWait(() -> { Theme.install(); f = new MainFrame(true); f.setFocusableWindowState(false); f.setLocation(-6000, 0); f.setVisible(true); });
        shot(out + "options", () -> OptionsDialog.show(f), 6);
        shot(out + "profiles", () -> ProfilesDialog.show(f), 0);
        shot(out + "script", () -> Tools.script(f), 0);
        shot(out + "git", () -> Tools.git(f), 0);
        shot(out + "help", () -> Tools.help(f), 0);
        SwingUtilities.invokeAndWait(() -> f.pair("folder", d + "izq", d + "der"));
        Thread.sleep(1200);
        for (String s : new String[] {"folder.sync", "text.rules"}) shot(out + s, () -> f.current().acts.get(s).actionPerformed(new java.awt.event.ActionEvent(f, 0, s)), s.equals("text.rules") ? 4 : 0);
        SwingUtilities.invokeAndWait(() -> f.pair("text", d + "izq.java", d + "der.java"));
        Thread.sleep(800);
        shot(out + "textrules", () -> f.current().acts.get("text.rules").actionPerformed(new java.awt.event.ActionEvent(f, 0, "x")), 0);
        SwingUtilities.invokeAndWait(() -> f.pair("table", d + "izq/datos/precios.csv", d + "der/datos/precios.csv"));
        Thread.sleep(800);
        shot(out + "columns", () -> f.current().acts.get("table.columns").actionPerformed(new java.awt.event.ActionEvent(f, 0, "x")), 0);
        System.exit(0);
    }

    private static JTabbedPane tabs(java.awt.Container c) { for (var x : c.getComponents()) { if (x instanceof JTabbedPane t) return t; if (x instanceof java.awt.Container k) { JTabbedPane t = tabs(k); if (t != null) return t; } } return null; }

    private static void shot(String name, Runnable open, int tabs) throws Exception {
        SwingUtilities.invokeLater(open);
        Thread.sleep(900);
        for (int i = 0; i < Math.max(1, tabs); i++) {
            int k = i;
            SwingUtilities.invokeAndWait(() -> { for (Window w : Window.getWindows()) if (w instanceof Dialog && w.isShowing()) { JTabbedPane t = tabs((java.awt.Container) w); if (tabs > 0 && t != null && k < t.getTabCount()) t.setSelectedIndex(k); w.validate(); } });
            Thread.sleep(150);
            SwingUtilities.invokeAndWait(() -> { for (Window w : Window.getWindows()) if (w instanceof Dialog && w.isShowing()) { BufferedImage im = new BufferedImage(w.getWidth(), w.getHeight(), BufferedImage.TYPE_INT_RGB); ((javax.swing.JDialog) w).getRootPane().paint(im.getGraphics()); try { ImageIO.write(im, "png", new File(name + (tabs > 0 ? k : "") + ".png")); } catch (java.io.IOException e) { throw new RuntimeException(e); } } });
        }
        SwingUtilities.invokeAndWait(() -> { for (Window w : Window.getWindows()) if (w instanceof Dialog) w.dispose(); });
        Thread.sleep(150);
    }
}
