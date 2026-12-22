package app.cotejo.ui;

import app.cotejo.core.FolderMerge;
import app.cotejo.core.FolderMerge.Action;
import app.cotejo.core.FolderMerge.Node;
import app.cotejo.core.Json;
import app.cotejo.core.Settings;
import app.cotejo.core.Task;
import app.cotejo.vfs.VFile;
import app.cotejo.vfs.Vfs;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.GridLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;

/** Two- or three-way folder merge into an output folder. */
final class FolderMergeView extends View {
    private final PathBar[] bars = new PathBar[4];
    private Node root;
    private List<Node> rows = new ArrayList<>();
    private final Act changes;
    private final JTable table;
    private final AbstractTableModel model = new AbstractTableModel() {
        private final String[] h = {"Archivo", "Izquierda", "Base", "Derecha", "Acción"};
        @Override public int getRowCount() { return rows.size(); }
        @Override public int getColumnCount() { return h.length; }
        @Override public String getColumnName(int c) { return h[c]; }
        @Override public Object getValueAt(int r, int c) {
            Node n = rows.get(r);
            return switch (c) { case 0 -> n.relative + (n.dir ? "/" : ""); case 1 -> size(n.left); case 2 -> size(n.base); case 3 -> size(n.right); default -> n.dir ? "" : n.action.label + (n.error == null ? "" : ": " + n.error); };
        }
    };

    FolderMergeView(MainFrame f) {
        super(f);
        Act scan = act("view.reload", "Analizar", "reload", "F5", this::scan), run = act("fmerge.run", "Ejecutar fusión…", "play", null, this::run), open = act("fmerge.open", "Abrir fusión de texto", "merge", null, this::open);
        changes = toggle("show.diffs", "Mostrar solo cambios", "diffs", null, true, this::fill);
        List<Act> set = new ArrayList<>();
        for (Action a : new Action[] {Action.LEFT, Action.RIGHT, Action.MERGE, Action.DELETE, Action.SKIP}) set.add(act("fmerge." + a.name().toLowerCase(), a.label, a == Action.LEFT ? "right" : a == Action.RIGHT ? "left" : null, null, () -> set(a)));
        menu("Fusión", scan, run, null, open, null, set.get(0), set.get(1), set.get(2), set.get(3), set.get(4), null, changes);
        JPanel p = new JPanel(new GridLayout(2, 2, 8, 4));
        p.setBorder(javax.swing.BorderFactory.createEmptyBorder(4, 6, 6, 6));
        String[] t = {"Carpeta izquierda", "Carpeta derecha", "Carpeta base u original (opcional)", "Carpeta de salida"};
        for (int i = 0; i < 4; i++) { boolean out = i == 3; p.add(bars[i] = new PathBar(t[i], true, s -> { if (!out) scan(); titleChanged(); })); }
        JPanel north = new JPanel(new BorderLayout());
        north.add(toolbar(scan, run, null, open, set.get(0), set.get(1), null, changes, "", status), BorderLayout.NORTH);
        north.add(p);
        add(north, BorderLayout.NORTH);
        table = new JTable(model);
        table.setRowHeight(24);
        table.setFillsViewportHeight(true);
        int[] w = {420, 90, 90, 90, 220};
        for (int i = 0; i < w.length; i++) table.getColumnModel().getColumn(i).setPreferredWidth(w[i]);
        table.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable x, Object v, boolean s, boolean f, int r, int c) {
                super.getTableCellRendererComponent(x, v, s, false, r, c);
                Node n = rows.get(r);
                Color bg = n.dir ? null : switch (n.action) { case LEFT -> Theme.get("left"); case RIGHT -> Theme.get("right"); case CONFLICT -> Theme.get("conflict"); case MERGE -> Theme.get("resolved"); case DELETE, SKIP -> Theme.get("gap"); default -> null; };
                if (!s) setBackground(bg == null ? x.getBackground() : bg);
                setHorizontalAlignment(c > 0 && c < 4 ? RIGHT : LEFT);
                return this;
            }
        });
        table.addMouseListener(new MouseAdapter() { @Override public void mouseClicked(MouseEvent e) { if (e.getClickCount() == 2) open(); } });
        table.setComponentPopupMenu(popup(open, null, set.get(0), set.get(1), set.get(2), set.get(3), set.get(4)));
        add(new JScrollPane(table));
        say("Elija las carpetas para fusionar");
    }

    private static String size(VFile f) { return f == null ? "–" : f.isDirectory() ? "" : String.format("%,d", f.size()); }

    private void scan() {
        String l = bars[0].text(), r = bars[1].text(), b = bars[2].text();
        if (l.isBlank() || r.isBlank()) return;
        say("Analizando…");
        Task t = new Task("Analizar fusión", x -> {});
        Ui.bg(this, () -> FolderMerge.scan(Vfs.resolveFolder(l), b.isBlank() ? null : Vfs.resolveFolder(b), Vfs.resolveFolder(r), Settings.folderOptions(), t), n -> { root = n; fill(); });
    }

    private void fill() {
        if (root == null) return;
        List<Node> all = new ArrayList<>();
        root.collect(all);
        rows = new ArrayList<>();
        int conf = 0, ch = 0;
        for (Node n : all) {
            if (!n.dir && n.action != Action.SAME) ch++;
            if (!n.dir && n.action == Action.CONFLICT) conf++;
            if (!changes.on() || !n.dir && n.action != Action.SAME) rows.add(n);
        }
        model.fireTableDataChanged();
        say(ch + " cambios, " + conf + (conf == 1 ? " conflicto" : " conflictos"));
        status.setForeground(conf > 0 ? Theme.get("textDiff") : null);
    }

    private void set(Action a) {
        for (int i : table.getSelectedRows()) {
            Node n = rows.get(i);
            if (n.dir) continue;
            if (a == Action.LEFT && n.left == null || a == Action.RIGHT && n.right == null) n.action = Action.DELETE;
            else if (a == Action.MERGE && (n.left == null || n.right == null)) continue;
            else n.action = a;
            n.error = null;
        }
        int[] sel = table.getSelectedRows();
        fill();
        for (int i : sel) if (i < rows.size()) table.addRowSelectionInterval(i, i);
    }

    private void open() {
        for (int i : table.getSelectedRows()) {
            Node n = rows.get(i);
            if (n.dir) continue;
            if (n.left == null || n.right == null) { frame.openFiles(n.left != null ? n.left : n.base, n.right != null ? n.right : n.base, null); continue; }
            if (bars[3].text().isBlank()) { Ui.info(this, "Indique primero la carpeta de salida."); return; }
            String o;
            try { VFile d = Vfs.resolveFolder(bars[3].text()); for (String s : n.relative.split("/")) d = d.child(s); o = d.path(); d.parent().mkdir(); } catch (java.io.IOException e) { Ui.error(this, e); return; }
            TextMergeView v = new TextMergeView(frame);
            v.load(n.left.path(), n.base == null ? "" : n.base.path(), n.right.path(), o);
            // Once merged by hand, the general run must not overwrite it.
            n.action = Action.SKIP;
            frame.addView(v);
        }
        fill();
    }

    private void run() {
        if (root == null) return;
        String o = bars[3].text();
        if (o.isBlank()) { Ui.info(this, "Indique la carpeta de salida."); return; }
        List<Node> all = new ArrayList<>();
        root.collect(all);
        long conf = all.stream().filter(n -> !n.dir && n.action == Action.CONFLICT).count(), del = all.stream().filter(n -> !n.dir && n.action == Action.DELETE).count();
        if (!Ui.confirm(this, "El resultado se escribirá en " + o + " y reemplazará los archivos que ya existan ahí.\n" + del + " archivos se eliminarán de la salida si existen.\n" + (conf > 0 ? conf + " conflictos quedarán sin escribir hasta que elija una versión." : "No hay conflictos."), "Ejecutar fusión")) return;
        Node n = root;
        Task t = new Task("Fusionar carpetas", x -> FolderMerge.execute(n, Vfs.resolveFolder(o), x));
        frame.tasks.add(t);
    }

    @Override String type() { return "foldermerge"; }
    @Override String icon() { return "foldermerge"; }
    @Override String title() { return bars[0] == null || bars[0].text().isBlank() ? "Fusión de carpetas" : "Fusión: " + FolderView.last(bars[0].text()); }
    @Override Map<String, Object> session() { Map<String, Object> m = base(); m.put("left", bars[0].text()); m.put("right", bars[1].text()); m.put("base", bars[2].text()); m.put("output", bars[3].text()); return m; }
    @Override void restore(Map<String, Object> s) { bars[0].text(Json.str(s, "left", "")); bars[1].text(Json.str(s, "right", "")); bars[2].text(Json.str(s, "base", "")); bars[3].text(Json.str(s, "output", "")); scan(); titleChanged(); }
}
