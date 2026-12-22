package app.cotejo.ui;

import app.cotejo.core.Json;
import app.cotejo.core.Settings;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.JTree;
import javax.swing.SwingConstants;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;

/** Start page: new comparisons, saved sessions, workspaces and recent work. */
final class HomeView extends View {
    private record Entry(String label, Map<String, Object> data, String kind) { @Override public String toString() { return label; } }

    private final DefaultMutableTreeNode root = new DefaultMutableTreeNode();
    private final DefaultTreeModel model = new DefaultTreeModel(root);
    private final JTree tree = new JTree(model);
    private final JTextField search = new JTextField();

    HomeView(MainFrame f) {
        super(f);
        JPanel left = new JPanel(new BorderLayout(0, 8));
        left.setBorder(BorderFactory.createEmptyBorder(20, 20, 20, 10));
        left.setPreferredSize(new Dimension(430, 100));
        search.putClientProperty("JTextField.placeholderText", "Buscar sesión");
        search.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { refresh(); }
            @Override public void removeUpdate(DocumentEvent e) { refresh(); }
            @Override public void changedUpdate(DocumentEvent e) {}
        });
        left.add(search, BorderLayout.NORTH);
        tree.setRootVisible(false);
        tree.setShowsRootHandles(true);
        tree.setRowHeight(26);
        tree.setToolTipText("");
        tree.setCellRenderer(new DefaultTreeCellRenderer() {
            @Override public Component getTreeCellRendererComponent(JTree t, Object v, boolean s, boolean x, boolean leaf, int r, boolean h) {
                super.getTreeCellRendererComponent(t, v, s, x, leaf, r, h);
                Object o = ((DefaultMutableTreeNode) v).getUserObject();
                setIcon(o instanceof Entry e ? Icons.of(e.kind.equals("workspace") ? "star" : icon(Json.str(e.data, "type", ""))) : null);
                setToolTipText(o instanceof Entry e ? describe(e.data) : null);
                return this;
            }
        });
        tree.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { if (e.getClickCount() == 2) open(); }
            @Override public void mousePressed(MouseEvent e) { popup(e); }
            @Override public void mouseReleased(MouseEvent e) { popup(e); }
        });
        tree.registerKeyboardAction(e -> open(), javax.swing.KeyStroke.getKeyStroke("ENTER"), WHEN_FOCUSED);
        tree.registerKeyboardAction(e -> delete(), javax.swing.KeyStroke.getKeyStroke("DELETE"), WHEN_FOCUSED);
        left.add(new JScrollPane(tree));
        add(left, BorderLayout.WEST);

        JPanel right = new JPanel(new BorderLayout(0, 12));
        right.setBorder(BorderFactory.createEmptyBorder(20, 10, 20, 20));
        JLabel h = new JLabel("Elija qué comparar, o arrastre aquí dos archivos o carpetas");
        h.setFont(h.getFont().deriveFont(Font.BOLD, h.getFont().getSize2D() + 3));
        right.add(h, BorderLayout.NORTH);
        JPanel grid = new JPanel(new GridLayout(0, 3, 12, 12));
        for (String[] t : MainFrame.TYPES) {
            JButton b = new JButton(t[1], Icons.of(t[2], 32, null));
            b.setVerticalTextPosition(SwingConstants.BOTTOM);
            b.setHorizontalTextPosition(SwingConstants.CENTER);
            b.setIconTextGap(10);
            b.setPreferredSize(new Dimension(190, 104));
            b.addActionListener(e -> frame.newView(t[0]));
            grid.add(b);
        }
        JPanel wrap = new JPanel(new BorderLayout());
        wrap.add(grid, BorderLayout.NORTH);
        JScrollPane sc = new JScrollPane(wrap);
        sc.setBorder(null);
        sc.getVerticalScrollBar().setUnitIncrement(16);
        right.add(sc);
        add(right);
        for (javax.swing.JComponent c : new javax.swing.JComponent[] {this, tree}) Ui.drop(c, l -> frame.open(l.get(0).getPath(), l.size() > 1 ? l.get(1).getPath() : "", null));
        refresh();
    }

    private static String icon(String type) { for (String[] t : MainFrame.TYPES) if (t[0].equals(type)) return t[2]; return "text"; }
    private static String describe(Map<String, Object> m) { String l = Json.str(m, "left", Json.str(m, "path", "")), r = Json.str(m, "right", ""); return l.isEmpty() && r.isEmpty() ? null : "<html>" + app.cotejo.core.Report.esc(l) + "<br>" + app.cotejo.core.Report.esc(r) + "</html>"; }

    void refresh() {
        String q = search.getText().toLowerCase();
        root.removeAllChildren();
        DefaultMutableTreeNode s = new DefaultMutableTreeNode("Sesiones guardadas"), w = new DefaultMutableTreeNode("Espacios de trabajo"), r = new DefaultMutableTreeNode("Recientes");
        Map<String, DefaultMutableTreeNode> dirs = new LinkedHashMap<>();
        dirs.put("", s);
        for (Map<String, Object> m : Settings.maps("sessions")) {
            String n = Json.str(m, "name", "");
            if (!(n + describe(m)).toLowerCase().contains(q)) continue;
            int cut = n.lastIndexOf('/');
            folder(dirs, cut < 0 ? "" : n.substring(0, cut)).add(new DefaultMutableTreeNode(new Entry(n.substring(cut + 1), m, "session")));
        }
        for (Map<String, Object> m : Settings.maps("workspaces")) if (Json.str(m, "name", "").toLowerCase().contains(q)) w.add(new DefaultMutableTreeNode(new Entry(Json.str(m, "name", ""), m, "workspace")));
        for (Map<String, Object> m : Settings.maps("recent")) {
            String a = FolderView.last(Json.str(m, "left", Json.str(m, "path", ""))), b = FolderView.last(Json.str(m, "right", ""));
            String n = b.isEmpty() || a.equals(b) ? a : a.isEmpty() ? b : a + " ↔ " + b;
            if ((n + describe(m)).toLowerCase().contains(q)) r.add(new DefaultMutableTreeNode(new Entry(n, m, "recent")));
        }
        for (DefaultMutableTreeNode n : List.of(s, w, r)) if (n.getChildCount() > 0) root.add(n);
        if (root.getChildCount() == 0) root.add(new DefaultMutableTreeNode(q.isEmpty() ? "Aquí aparecerán sus sesiones y comparaciones recientes" : "Sin resultados"));
        model.reload();
        for (int i = 0; i < tree.getRowCount(); i++) tree.expandRow(i);
    }

    private static DefaultMutableTreeNode folder(Map<String, DefaultMutableTreeNode> dirs, String path) {
        DefaultMutableTreeNode n = dirs.get(path);
        if (n != null) return n;
        int cut = path.lastIndexOf('/');
        n = new DefaultMutableTreeNode(path.substring(cut + 1));
        folder(dirs, cut < 0 ? "" : path.substring(0, cut)).add(n);
        dirs.put(path, n);
        return n;
    }

    private Entry selected() { TreePath p = tree.getSelectionPath(); return p != null && ((DefaultMutableTreeNode) p.getLastPathComponent()).getUserObject() instanceof Entry e ? e : null; }

    private void open() {
        Entry e = selected();
        if (e == null) return;
        if (e.kind.equals("workspace")) frame.openWorkspace(e.label); else frame.openSession(e.data);
    }

    private void popup(MouseEvent e) {
        if (!e.isPopupTrigger()) return;
        TreePath p = tree.getPathForLocation(e.getX(), e.getY());
        if (p == null) return;
        tree.setSelectionPath(p);
        if (selected() == null) return;
        javax.swing.JPopupMenu m = new javax.swing.JPopupMenu();
        m.add("Abrir").addActionListener(x -> open());
        if (selected().kind.equals("session")) m.add("Cambiar nombre…").addActionListener(x -> rename());
        m.add("Quitar de la lista").addActionListener(x -> delete());
        m.show(tree, e.getX(), e.getY());
    }

    private void rename() {
        Entry e = selected();
        String old = Json.str(e.data, "name", ""), n = Ui.input(this, "Nombre de la sesión (use / para agrupar en carpetas)", old);
        if (n == null || n.isBlank() || n.trim().equals(old)) return;
        List<Map<String, Object>> l = new ArrayList<>(Settings.maps("sessions"));
        if (l.stream().anyMatch(x -> n.trim().equals(Json.str(x, "name", "")))) { Ui.error(this, "Ya existe una sesión con ese nombre."); return; }
        for (Map<String, Object> x : l) if (old.equals(Json.str(x, "name", ""))) x.put("name", n.trim());
        store("sessions", l);
    }

    private void delete() {
        Entry e = selected();
        if (e == null) return;
        String key = switch (e.kind) { case "session" -> "sessions"; case "workspace" -> "workspaces"; default -> "recent"; };
        if (!e.kind.equals("recent") && !Ui.confirm(this, "Se quitará " + e.label + ". Los archivos comparados no se tocan.", "Quitar")) return;
        List<Map<String, Object>> l = new ArrayList<>(Settings.maps(key));
        l.removeIf(x -> x.equals(e.data));
        store(key, l);
    }

    private void store(String key, List<Map<String, Object>> l) { Settings.put(key, l); Settings.save(); refresh(); }

    @Override String type() { return "home"; }
    @Override String icon() { return "home"; }
    @Override String title() { return "Inicio"; }
    @Override Map<String, Object> session() { return null; }
    @Override void restore(Map<String, Object> s) {}
}
