package app.cotejo.ui;

import app.cotejo.vfs.Prompter;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Desktop;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.KeyboardFocusManager;
import java.awt.Window;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.Toolkit;
import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.TransferHandler;

/** Shared UI helpers. */
final class Ui {
    private static final ExecutorService BG = Executors.newCachedThreadPool(r -> { Thread t = new Thread(r, "background"); t.setDaemon(true); return t; });

    private Ui() {}

    static Window window() { return KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow(); }

    /** Runs work in the background and delivers the result, or shows the error, in the UI thread. */
    static <T> void bg(Component c, Callable<T> work, Consumer<T> ok) { bg(work, ok, e -> error(c, e)); }

    static <T> void bg(Callable<T> work, Consumer<T> ok, Consumer<Throwable> fail) {
        BG.execute(() -> {
            try {
                T r = work.call();
                SwingUtilities.invokeLater(() -> ok.accept(r));
            } catch (Exception | OutOfMemoryError | LinkageError e) {
                SwingUtilities.invokeLater(() -> fail.accept(e));
            }
        });
    }

    static void execute(Runnable r) { BG.execute(r); }

    static String message(Throwable e) {
        if (e instanceof OutOfMemoryError) return "No hay memoria suficiente para esta operación";
        if (e instanceof java.nio.file.NoSuchFileException) return "No existe: " + e.getMessage();
        if (e instanceof java.nio.file.AccessDeniedException) return "Acceso denegado: " + e.getMessage();
        if (e instanceof java.nio.charset.UnmappableCharacterException) return "El texto tiene caracteres que no existen en la codificación elegida. Cambie la codificación a UTF-8 y guarde de nuevo.";
        return e.getMessage() == null ? e.toString() : e.getMessage();
    }

    static void error(Component c, Throwable e) { error(c, message(e)); }

    static void error(Component c, String m) { JOptionPane.showMessageDialog(c, wrap(m), "Cotejo", JOptionPane.ERROR_MESSAGE); }
    static void info(Component c, String m) { JOptionPane.showMessageDialog(c, wrap(m), "Cotejo", JOptionPane.INFORMATION_MESSAGE); }

    /** Two-button question whose affirmative button names the action. */
    static boolean confirm(Component c, String m, String action) {
        Object[] o = {action, "Cancelar"};
        return JOptionPane.showOptionDialog(c, wrap(m), "Cotejo", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, o, o[1]) == 0;
    }

    private static Object wrap(String m) {
        if (m.length() < 90 && m.indexOf('\n') < 0) return m;
        JTextArea a = new JTextArea(m);
        a.setLineWrap(true);
        a.setWrapStyleWord(true);
        a.setEditable(false);
        a.setOpaque(false);
        a.setColumns(56);
        int rows = 0;
        for (String l : m.split("\n", -1)) rows += 1 + l.length() / 62;
        a.setRows(Math.min(18, rows));
        if (rows <= 18) return a;
        return new JScrollPane(a);
    }

    static String input(Component c, String m, String initial) { return (String) JOptionPane.showInputDialog(c, m, "Cotejo", JOptionPane.PLAIN_MESSAGE, null, null, initial); }

    static boolean dialog(Component c, String title, JComponent body) { return dialog(c, title, body, "Aceptar", "Cancelar"); }

    /** True when the first button was pressed. */
    static boolean dialog(Component c, String title, JComponent body, Object... o) {
        JOptionPane p = new JOptionPane(body, JOptionPane.PLAIN_MESSAGE, JOptionPane.DEFAULT_OPTION, null, o, o[0]);
        var d = p.createDialog(c, title);
        d.setResizable(true);
        d.setVisible(true);
        d.dispose();
        return o[0].equals(p.getValue());
    }

    /** Two-column form; a null label makes the component span both columns. */
    static JPanel form(Object... pairs) {
        JPanel p = new JPanel(new GridBagLayout());
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(4, 4, 4, 4);
        g.anchor = GridBagConstraints.WEST;
        for (int i = 0; i < pairs.length; i += 2) {
            JComponent c = (JComponent) pairs[i + 1];
            g.gridy = i / 2;
            g.gridx = 0;
            g.gridwidth = 1;
            g.weightx = 0;
            g.fill = GridBagConstraints.HORIZONTAL;
            if (pairs[i] != null) {
                JLabel l = new JLabel(pairs[i].toString());
                l.setLabelFor(c);
                p.add(l, g);
                g.gridx = 1;
            } else g.gridwidth = 2;
            g.weightx = 1;
            g.fill = GridBagConstraints.HORIZONTAL;
            p.add(c, g);
        }
        g.gridy = pairs.length / 2;
        g.weighty = 1;
        p.add(new JLabel(), g);
        return p;
    }

    static JCheckBox check(String t, boolean v) { return new JCheckBox(t, v); }

    static JPanel north(JComponent c) { JPanel p = new JPanel(new BorderLayout()); p.add(c, BorderLayout.NORTH); return p; }

    static String count(int n, String one, String many) { return String.format("%,d ", n) + (n == 1 ? one : many); }

    static File chooseSave(Component c, String name) {
        JFileChooser f = new JFileChooser();
        f.setSelectedFile(new File(f.getCurrentDirectory(), name));
        if (f.showSaveDialog(c) != JFileChooser.APPROVE_OPTION) return null;
        File r = f.getSelectedFile();
        return r.exists() && !confirm(c, "Ya existe " + r.getName() + ". ¿Reemplazarlo?", "Reemplazar") ? null : r;
    }

    static File chooseOpen(Component c, boolean folders, String current) {
        JFileChooser f = new JFileChooser(current == null || current.isBlank() || current.contains("://") ? null : new File(current));
        f.setFileSelectionMode(folders ? JFileChooser.FILES_AND_DIRECTORIES : JFileChooser.FILES_ONLY);
        return f.showOpenDialog(c) == JFileChooser.APPROVE_OPTION ? f.getSelectedFile() : null;
    }

    static void clipboard(String s) { Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(s), null); }

    static String clipboard() {
        try { return (String) Toolkit.getDefaultToolkit().getSystemClipboard().getData(DataFlavor.stringFlavor); } catch (Exception e) { return null; }
    }

    static void browse(File f) {
        try { Desktop.getDesktop().browse(f.toURI()); } catch (IOException | UnsupportedOperationException e) { error(null, e); }
    }

    /** Accepts files dropped from the system file manager. */
    static void drop(JComponent c, Consumer<List<File>> to) {
        TransferHandler old = c.getTransferHandler();
        c.setTransferHandler(new TransferHandler() {
            @Override public boolean canImport(TransferSupport s) { return s.isDataFlavorSupported(DataFlavor.javaFileListFlavor) || old != null && old.canImport(s); }
            @SuppressWarnings("unchecked")
            @Override public boolean importData(TransferSupport s) {
                if (!s.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) return old != null && old.importData(s);
                try { to.accept((List<File>) s.getTransferable().getTransferData(DataFlavor.javaFileListFlavor)); return true; } catch (Exception e) { return false; }
            }
            @Override public int getSourceActions(JComponent x) { return old == null ? NONE : old.getSourceActions(x); }
            @Override public void exportToClipboard(JComponent x, java.awt.datatransfer.Clipboard k, int a) { if (old != null) old.exportToClipboard(x, k, a); }
        });
    }

    static final Prompter PROMPTER = new Prompter() {
        private <T> T ask(Callable<T> q) {
            AtomicReference<T> r = new AtomicReference<>();
            Runnable x = () -> { try { r.set(q.call()); } catch (Exception ignored) { } };
            if (SwingUtilities.isEventDispatchThread()) x.run();
            else try { SwingUtilities.invokeAndWait(x); } catch (Exception e) { return null; }
            return r.get();
        }
        @Override public String password(String m) {
            return ask(() -> {
                JPasswordField f = new JPasswordField(24);
                f.addAncestorListener(new javax.swing.event.AncestorListener() {
                    @Override public void ancestorAdded(javax.swing.event.AncestorEvent e) { f.requestFocusInWindow(); }
                    @Override public void ancestorRemoved(javax.swing.event.AncestorEvent e) {}
                    @Override public void ancestorMoved(javax.swing.event.AncestorEvent e) {}
                });
                return dialog(window(), "Conexión", form(m, f)) ? new String(f.getPassword()) : null;
            });
        }
        @Override public boolean confirm(String m) { return Boolean.TRUE.equals(ask(() -> Ui.confirm(window(), m, "Continuar"))); }
    };
}
