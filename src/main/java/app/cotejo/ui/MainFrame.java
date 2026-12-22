package app.cotejo.ui;

import app.cotejo.core.Json;
import app.cotejo.core.Masks;
import app.cotejo.core.MediaTags;
import app.cotejo.core.Settings;
import app.cotejo.core.TextIO;
import app.cotejo.vfs.VFile;
import app.cotejo.vfs.Vfs;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import javax.swing.AbstractAction;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPopupMenu;
import javax.swing.JTabbedPane;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;

/** Main window: tabs, sessions, workspaces and global commands. */
public final class MainFrame extends JFrame {
    /** Type, label and icon of every kind of comparison offered to the user. */
    static final String[][] TYPES = {
        {"folder", "Carpetas", "folder"}, {"text", "Texto", "text"}, {"textmerge", "Fusión de texto", "merge"}, {"foldermerge", "Fusión de carpetas", "foldermerge"}, {"table", "Tablas", "table"}, {"hex", "Binario", "hex"},
        {"picture", "Imágenes", "image"}, {"registry", "Registro de Windows", "registry"}, {"media", "Multimedia", "media"}, {"version", "Versiones de ejecutables", "version"}, {"edit", "Editor de texto", "edit"}, {"patch", "Archivo de parche", "patch"}};

    final TaskPanel tasks = new TaskPanel();
    private final JTabbedPane tabs = new JTabbedPane();
    private final HomeView home;
    /** A window opened by another program; it leaves the user's tabs alone and ends with an exit code. */
    private final boolean waiting;
    private int exitCode;

    public MainFrame(boolean waiting) {
        super("Cotejo");
        this.waiting = waiting;
        setIconImages(List.of(Icons.app(16), Icons.app(32), Icons.app(48), Icons.app(128)));
        tabs.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
        tabs.putClientProperty("JTabbedPane.tabClosable", true);
        tabs.putClientProperty("JTabbedPane.tabCloseToolTipText", "Cerrar pestaña");
        tabs.putClientProperty("JTabbedPane.tabCloseCallback", (BiConsumer<JTabbedPane, Integer>) (t, i) -> close(i));
        tabs.addChangeListener(e -> { menus(); updateTitles(); });
        tabs.addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) { if (e.isPopupTrigger()) menu(e); else if (SwingUtilities.isMiddleMouseButton(e)) { int i = tabs.indexAtLocation(e.getX(), e.getY()); if (i > 0) close(i); } }
            @Override public void mouseReleased(MouseEvent e) { if (e.isPopupTrigger()) menu(e); }
            private void menu(MouseEvent e) { int i = tabs.indexAtLocation(e.getX(), e.getY()); if (i > 0) { tabs.setSelectedIndex(i); tabMenu().show(tabs, e.getX(), e.getY()); } }
        });
        home = new HomeView(this);
        tabs.addTab("Inicio", Icons.of("home"), home);
        home.putClientProperty("JTabbedPane.tabClosable", false);
        JComponent root = (JComponent) getContentPane();
        root.setLayout(new BorderLayout());
        root.add(tabs);
        root.add(tasks, BorderLayout.SOUTH);
        key(KeyStroke.getKeyStroke(KeyEvent.VK_TAB, InputEvent.CTRL_DOWN_MASK), () -> move(1));
        key(KeyStroke.getKeyStroke(KeyEvent.VK_TAB, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK), () -> move(-1));
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) { quit(); }
            @Override public void windowActivated(WindowEvent e) { if (current() != null) SwingUtilities.invokeLater(() -> { if (isActive()) current().activated(); }); }
        });
        int[] b = Settings.strings("window").stream().mapToInt(s -> (int) Double.parseDouble(s)).toArray();
        java.awt.Rectangle screen = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        if (b.length == 5 && b[2] > 300 && b[3] > 200 && java.util.Arrays.stream(java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()).anyMatch(d -> d.getDefaultConfiguration().getBounds().intersects(b[0] + 20, b[1] + 5, 100, 30))) {
            setBounds(b[0], b[1], b[2], b[3]);
            if (b[4] == 1) setExtendedState(MAXIMIZED_BOTH);
        } else { setSize(Math.min(1320, screen.width - 40), Math.min(840, screen.height - 40)); setLocationRelativeTo(null); }
        setMinimumSize(new Dimension(640, 420));
        menus();
    }

    private void key(KeyStroke k, Runnable r) {
        tabs.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(k, k.toString());
        tabs.setFocusTraversalKeys(java.awt.KeyboardFocusManager.FORWARD_TRAVERSAL_KEYS, java.util.Set.of(KeyStroke.getKeyStroke("TAB")));
        tabs.setFocusTraversalKeys(java.awt.KeyboardFocusManager.BACKWARD_TRAVERSAL_KEYS, java.util.Set.of(KeyStroke.getKeyStroke("shift TAB")));
        tabs.getActionMap().put(k.toString(), new AbstractAction() { @Override public void actionPerformed(ActionEvent e) { r.run(); } });
    }

    private void move(int d) { int n = tabs.getTabCount(); tabs.setSelectedIndex((tabs.getSelectedIndex() + d + n) % n); }

    View current() { return (View) tabs.getSelectedComponent(); }
    List<View> views() { List<View> l = new ArrayList<>(); for (int i = 1; i < tabs.getTabCount(); i++) l.add((View) tabs.getComponentAt(i)); return l; }

    // --- opening ---

    void addView(View v) {
        tabs.addTab(v.title(), Icons.of(v.icon()), v);
        tabs.setSelectedComponent(v);
        updateTitles();
    }

    View create(String type) {
        return switch (type) {
            case "folder" -> new FolderView(this);
            case "text" -> new TextCompareView(this);
            case "textmerge" -> new TextMergeView(this);
            case "foldermerge" -> new FolderMergeView(this);
            case "table" -> new TableView(this);
            case "hex" -> new HexView(this);
            case "picture" -> new PictureView(this);
            case "registry" -> new RegistryView(this);
            case "media" -> new PropsView(this, true);
            case "version" -> new PropsView(this, false);
            case "edit" -> new TextEditView(this);
            case "patch" -> new PatchView(this);
            default -> null;
        };
    }

    void newView(String type) { View v = create(type); if (v != null) addView(v); }

    /** Opens a saved state in a new tab. */
    void openSession(Map<String, Object> s) {
        View v = create(Json.str(s, "type", ""));
        if (v == null) return;
        String n = Json.str(s, "name", "");
        if (!n.isEmpty()) v.sessionName = n;
        addView(v);
        v.restore(s);
    }

    static String typeOf(VFile l, VFile r) {
        VFile f = l != null ? l : r;
        String n = f.name();
        if (Masks.matches("*.diff;*.patch", n) && (l == null || r == null)) return "patch";
        if (Masks.matches(TableView.MASKS, n)) return "table";
        if (Masks.matches(PictureView.MASKS, n)) return "picture";
        if (Masks.matches(MediaTags.MASKS, n)) return "media";
        if (Masks.matches("*.exe;*.dll;*.ocx;*.sys;*.scr;*.cpl", n)) return "version";
        if (Masks.matches("*.reg", n)) return "registry";
        if (Masks.matches(app.cotejo.core.Converters.MASKS + ";*.svg", n)) return "text";
        for (var g : Settings.grammars) if (!g.converter.isBlank() && Masks.matches(g.masks, n)) return "text";
        try (var in = f.read()) { return TextIO.looksBinary(in.readNBytes(8192)) ? "hex" : "text"; } catch (IOException e) { return "text"; }
    }

    /** Compares two files with the view that fits their type; either may be missing. */
    void openFiles(VFile l, VFile r, String type) {
        if (l == null && r == null) return;
        Ui.bg(this, () -> type != null ? type : l != null && l.isDirectory() || r != null && r.isDirectory() ? "folder" : typeOf(l, r), t -> pair(t, l == null ? "" : l.path(), r == null ? "" : r.path()));
    }

    void pair(String type, String l, String r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", type);
        m.put("left", l);
        m.put("right", r);
        if (type.equals("patch") || type.equals("edit")) m.put("path", l.isEmpty() ? r : l);
        openSession(m);
    }

    /** Compares any two paths, detecting whether they are folders or files. */
    public void open(String l, String r, String type) {
        for (String p : new String[] {l, r}) if (p != null && !p.isBlank()) Settings.remember(p);
        if (type != null) { pair(type, l, r); return; }
        if (app.cotejo.core.RegData.isLive(l)) { pair("registry", l, r); return; }
        Ui.bg(this, () -> {
            VFile a = l.isBlank() ? null : Vfs.resolve(l), b = r.isBlank() ? null : Vfs.resolve(r);
            // Git hands over a missing side as an empty device.
            if (a != null && !a.exists()) { if (b == null || !b.exists()) throw new IOException("No existe " + a.path()); a = null; }
            if (b != null && !b.exists()) { if (a == null) throw new IOException("No existe " + b.path()); b = null; }
            if (a == null && b == null) throw new IOException("Indique al menos un archivo");
            boolean da = a != null && a.isDirectory(), db = b != null && b.isDirectory();
            if (da && b != null && !db) { if (!Vfs.isArchive(b.name())) a = a.child(b.name()); da = Vfs.isArchive(b.name()); }
            else if (db && a != null && !da) { if (!Vfs.isArchive(a.name())) b = b.child(a.name()); db = Vfs.isArchive(a.name()); }
            else if (!da && !db && (a == null || archive(a)) && (b == null || archive(b))) da = true;
            return new Object[] {a, b, da || db ? "folder" : null};
        }, x -> openFiles((VFile) x[0], (VFile) x[1], (String) x[2]));
    }

    private static boolean archive(VFile f) { return Vfs.isArchive(f.name()) || f.name().endsWith(Vfs.SNAPSHOT_EXT); }

    /** Three-way comparison; folders and files are told apart by the left side. */
    public void merge(String l, String base, String r, String out) {
        Ui.bg(this, () -> Vfs.resolve(l).isDirectory(), dir -> { Map<String, Object> m = new LinkedHashMap<>(); m.put("type", dir ? "foldermerge" : "textmerge"); m.put("left", l); m.put("base", base); m.put("right", r); m.put("output", out); openSession(m); });
    }

    // --- sessions and workspaces ---

    void saveSession(boolean as) {
        View v = current();
        Map<String, Object> s = v == null ? null : v.session();
        if (s == null || v == home) { Ui.info(this, "Abra primero una comparación."); return; }
        String n = v.sessionName;
        if (as || n == null) { n = Ui.input(this, "Nombre de la sesión (use / para agrupar en carpetas)", n == null ? v.title().replace(" ↔ ", " y ") : n); if (n == null || n.isBlank()) return; n = n.trim(); }
        List<Map<String, Object>> l = new ArrayList<>(Settings.maps("sessions"));
        String name = n;
        if (!n.equals(v.sessionName) && l.stream().anyMatch(x -> name.equals(Json.str(x, "name", ""))) && !Ui.confirm(this, "Ya existe la sesión " + n + ".", "Reemplazar")) return;
        l.removeIf(x -> name.equals(Json.str(x, "name", "")));
        v.sessionName = n;
        s.put("name", n);
        l.add(s);
        l.sort(java.util.Comparator.comparing(x -> Json.str(x, "name", ""), String.CASE_INSENSITIVE_ORDER));
        Settings.put("sessions", l);
        Settings.save();
        home.refresh();
        updateTitles();
    }

    private static boolean useful(Map<String, Object> s) { return s != null && java.util.stream.Stream.of("left", "right", "path").anyMatch(k -> !Json.str(s, k, "").isBlank()); }

    /** Every closed comparison is kept in the recent list. */
    private void autosave(View v) {
        Map<String, Object> s = v.session();
        if (!useful(s)) return;
        List<Map<String, Object>> l = new ArrayList<>(Settings.maps("recent"));
        l.removeIf(x -> java.util.stream.Stream.of("type", "left", "right", "base", "path").allMatch(k -> Json.str(x, k, "").equals(Json.str(s, k, ""))));
        l.add(0, s);
        Settings.put("recent", new ArrayList<>(l.subList(0, Math.min(30, l.size()))));
    }

    private List<Map<String, Object>> state() { List<Map<String, Object>> l = new ArrayList<>(); for (View v : views()) { Map<String, Object> s = v.session(); if (useful(s)) l.add(s); } return l; }

    private void saveWorkspace() {
        List<Map<String, Object>> st = state();
        if (st.isEmpty()) { Ui.info(this, "No hay pestañas que guardar."); return; }
        String n = Ui.input(this, "Nombre del espacio de trabajo", "");
        if (n == null || n.isBlank()) return;
        List<Map<String, Object>> l = new ArrayList<>(Settings.maps("workspaces"));
        l.removeIf(x -> n.trim().equals(Json.str(x, "name", "")));
        Map<String, Object> w = new LinkedHashMap<>();
        w.put("name", n.trim());
        w.put("tabs", st);
        l.add(w);
        Settings.put("workspaces", l);
        Settings.save();
        home.refresh();
        menus();
    }

    /** Replaces the open tabs with the ones of a workspace. */
    public boolean openWorkspace(String name) {
        for (Map<String, Object> w : Settings.maps("workspaces")) if (Json.str(w, "name", "").equals(name)) {
            if (!closeAll()) return true;
            for (Map<String, Object> s : Json.maps(w, "tabs")) openSession(s);
            return true;
        }
        return false;
    }

    public boolean openSession(String name) {
        for (Map<String, Object> s : Settings.maps("sessions")) if (Json.str(s, "name", "").equals(name)) { openSession(s); return true; }
        return false;
    }

    public void reopen() { if (Settings.bool("reopen", true)) for (Map<String, Object> s : Settings.maps("lastTabs")) openSession(s); }

    // --- closing ---

    /** Asks about unsaved changes; false means stay. */
    private boolean canClose(View v) {
        if (!v.dirty()) return true;
        tabs.setSelectedComponent(v);
        Object[] o = {"Guardar", "No guardar", "Cancelar"};
        int r = JOptionPane.showOptionDialog(this, "Hay cambios sin guardar en " + v.title() + ".", "Cotejo", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, o, o[0]);
        return r == 1 || r == 0 && v.saveAll();
    }

    boolean close(int i) {
        if (i <= 0) return false;
        View v = (View) tabs.getComponentAt(i);
        if (!canClose(v)) return false;
        if (!waiting) autosave(v);
        v.closed();
        tabs.remove(v);
        home.refresh();
        if (waiting && tabs.getTabCount() == 1) quit();
        return true;
    }

    private boolean closeAll() { while (tabs.getTabCount() > 1) if (!close(tabs.getTabCount() - 1)) return false; return true; }

    private void quit() {
        for (View v : views()) if (!canClose(v)) return;
        if (tasks.running() && !Ui.confirm(this, "Hay operaciones en curso. Si sale ahora quedarán incompletas.", "Salir de todos modos")) return;
        if (!waiting) {
            Settings.put("lastTabs", state());
            for (View v : views()) autosave(v);
            boolean max = (getExtendedState() & MAXIMIZED_BOTH) == MAXIMIZED_BOTH;
            Settings.put("window", List.of(String.valueOf(getX()), String.valueOf(getY()), String.valueOf(getWidth()), String.valueOf(getHeight()), max ? "1" : "0"));
            Settings.save();
        }
        for (View v : views()) v.closed();
        dispose();
        Vfs.closeAll();
        System.exit(exitCode);
    }

    /** The version control system reads the exit code to know whether the merge is finished. */
    void mergeSaved(View v, boolean clean) { exitCode = clean ? 0 : 1; }
    public void exitCode(int c) { exitCode = c; }

    // --- titles and menus ---

    void updateTitles() {
        for (int i = 1; i < tabs.getTabCount(); i++) {
            View v = (View) tabs.getComponentAt(i);
            String t = v.customTitle != null ? v.customTitle : v.sessionName != null ? v.sessionName.substring(v.sessionName.lastIndexOf('/') + 1) : v.title();
            tabs.setTitleAt(i, (v.dirty() ? "● " : "") + (t.length() > 40 ? t.substring(0, 39) + "…" : t));
            Map<String, Object> s = v.session();
            if (s != null) tabs.setToolTipTextAt(i, "<html>" + app.cotejo.core.Report.esc(Json.str(s, "left", Json.str(s, "path", ""))) + "<br>" + app.cotejo.core.Report.esc(Json.str(s, "right", "")) + "</html>");
        }
        View v = current();
        setTitle(v == null || v == home ? "Cotejo" : v.title() + " - Cotejo");
    }

    private Act item(String id, String label, String icon, String key, Runnable r) {
        return new Act(id, label, icon, key, false, r);
    }

    void menus() {
        JMenuBar b = new JMenuBar();
        JMenu s = new JMenu("Sesión"), n = new JMenu("Nueva comparación");
        n.setIcon(Icons.of("expand"));
        for (int i = 0; i < TYPES.length; i++) { String[] t = TYPES[i]; n.add(item("new." + t[0], t[1], t[2], i < 9 ? "ctrl alt " + (i + 1) : null, () -> newView(t[0]))); }
        s.add(n);
        s.add(item("app.open", "Abrir archivos o carpetas…", "open", "ctrl O", this::chooseTwo));
        s.add(item("app.clipboard", "Comparar con el portapapeles", null, null, () -> { newView("text"); String c = Ui.clipboard(); ((TextCompareView) current()).setTexts("Portapapeles", c == null ? "" : c, "", "", false); }));
        s.addSeparator();
        s.add(item("app.saveSession", "Guardar sesión", "star", "ctrl alt S", () -> saveSession(false)));
        s.add(item("app.saveSessionAs", "Guardar sesión como…", null, null, () -> saveSession(true)));
        s.add(item("app.saveWorkspace", "Guardar espacio de trabajo…", null, null, this::saveWorkspace));
        JMenu w = new JMenu("Abrir espacio de trabajo");
        for (Map<String, Object> x : Settings.maps("workspaces")) { JMenuItem i = new JMenuItem(Json.str(x, "name", "")); i.addActionListener(e -> openWorkspace(i.getText())); w.add(i); }
        w.setEnabled(w.getItemCount() > 0);
        s.add(w);
        s.addSeparator();
        s.add(item("app.closeTab", "Cerrar pestaña", null, "ctrl W", () -> close(tabs.getSelectedIndex())));
        s.add(item("app.quit", "Salir", null, "ctrl Q", this::quit));
        b.add(s);
        if (current() != null) for (JMenu m : current().menus) b.add(m);
        JMenu t = new JMenu("Herramientas");
        t.add(item("app.options", "Opciones…", "settings", "ctrl COMMA", () -> { if (OptionsDialog.show(this)) settingsChanged(); }));
        t.add(item("app.profiles", "Conexiones remotas…", null, null, () -> ProfilesDialog.show(this)));
        t.add(item("app.script", "Ejecutar script…", "play", null, () -> Tools.script(this)));
        t.addSeparator();
        t.add(item("app.shell", "Menú contextual del Explorador…", null, null, () -> Tools.explorer(this)));
        t.add(item("app.git", "Usar con Git y otros controles de versiones…", null, null, () -> Tools.git(this)));
        b.add(t);
        JMenu h = new JMenu("Ayuda");
        h.add(item("app.help", "Guía de uso", null, "F1", () -> Tools.help(this)));
        h.add(item("app.about", "Acerca de Cotejo", null, null, () -> Tools.about(this)));
        b.add(h);
        setJMenuBar(b);
        b.revalidate();
        b.repaint();
    }

    private JPopupMenu tabMenu() {
        int i = tabs.getSelectedIndex();
        JPopupMenu m = new JPopupMenu();
        m.add(entry("Cerrar", () -> close(i)));
        m.add(entry("Cerrar las demás", () -> { View keep = current(); for (View v : views()) if (v != keep && !close(tabs.indexOfComponent(v))) return; }));
        m.add(entry("Cambiar título…", () -> { String n = Ui.input(this, "Título de la pestaña", tabs.getTitleAt(i)); if (n != null) { current().customTitle = n.isBlank() ? null : n.trim(); updateTitles(); } }));
        m.add(entry("Duplicar", () -> { Map<String, Object> s = current().session(); if (s != null) openSession(new LinkedHashMap<>(s)); }));
        return m;
    }

    private static JMenuItem entry(String t, Runnable r) { JMenuItem i = new JMenuItem(t); i.addActionListener(e -> r.run()); return i; }

    private void chooseTwo() {
        PathBar[] p = new PathBar[2];
        for (int i = 0; i < 2; i++) { p[i] = new PathBar(i == 0 ? "Izquierda" : "Derecha", true, s -> {}); p[i].setPreferredSize(new Dimension(520, 30)); }
        if (Ui.dialog(this, "Comparar", Ui.form("Izquierda", p[0], "Derecha", p[1])) && !(p[0].text() + p[1].text()).isBlank()) open(p[0].text(), p[1].text(), null);
    }

    void settingsChanged() {
        Settings.apply();
        Theme.install();
        for (int i = 0; i < tabs.getTabCount(); i++) ((View) tabs.getComponentAt(i)).settingsChanged();
        SwingUtilities.updateComponentTreeUI(this);
        menus();
        repaint();
    }

    /** Runs a request that arrived from another launch of the program. */
    public void front() { if ((getExtendedState() & ICONIFIED) != 0) setExtendedState(getExtendedState() & ~ICONIFIED); setAlwaysOnTop(true); toFront(); requestFocus(); setAlwaysOnTop(false); }
}
