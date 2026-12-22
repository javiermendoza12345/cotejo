package app.cotejo.ui;

import app.cotejo.core.Json;
import app.cotejo.core.MediaTags;
import app.cotejo.core.PeVersion;
import app.cotejo.core.Report;
import app.cotejo.vfs.VFile;
import app.cotejo.vfs.Vfs;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.GridLayout;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;

/** Comparison of named properties: executable versions and media tags. */
final class PropsView extends View {
    private final boolean media;
    private final PathBar[] bar = new PathBar[2];
    @SuppressWarnings("unchecked")
    private final Map<String, String>[] data = new Map[] {new LinkedHashMap<>(), new LinkedHashMap<>()};
    private final String[] path = {"", ""};
    private List<String[]> rows = List.of();
    private final Act only;
    private final AbstractTableModel model = new AbstractTableModel() {
        @Override public int getRowCount() { return rows.size(); }
        @Override public int getColumnCount() { return 3; }
        @Override public String getColumnName(int c) { return new String[] {"Propiedad", "Izquierda", "Derecha"}[c]; }
        @Override public Object getValueAt(int r, int c) { return rows.get(r)[c] == null ? "" : rows.get(r)[c]; }
    };

    PropsView(MainFrame f, boolean media) {
        super(f);
        this.media = media;
        only = toggle("show.diffs", "Mostrar solo diferencias", "diffs", null, false, this::fill);
        Act reload = act("view.reload", "Volver a cargar", "reload", "F5", () -> load(path[0], path[1]));
        Act rep = act("view.report", "Informe HTML…", "report", null, () -> { File o = Ui.chooseSave(this, "propiedades.html"); if (o != null) try { Files.writeString(o.toPath(), Report.pairs(title(), path[0], path[1], Report.join(data[0], data[1]), only.on())); Ui.browse(o); } catch (java.io.IOException e) { Ui.error(this, e); } });
        menu("Comparar", reload, only, rep);
        JPanel p = new JPanel(new GridLayout(1, 2, 8, 0));
        p.setBorder(javax.swing.BorderFactory.createEmptyBorder(4, 6, 4, 6));
        for (int i = 0; i < 2; i++) { int k = i; p.add(bar[i] = new PathBar(i == 0 ? "Archivo izquierdo" : "Archivo derecho", false, s -> open(k, s))); }
        JPanel n = new JPanel(new BorderLayout());
        n.add(toolbar(reload, only, rep, "", status), BorderLayout.NORTH);
        n.add(p);
        add(n, BorderLayout.NORTH);
        JTable t = new JTable(model);
        t.setRowHeight(24);
        t.setFillsViewportHeight(true);
        t.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable x, Object v, boolean s, boolean f, int r, int c) {
                super.getTableCellRendererComponent(x, v, s, false, r, c);
                String[] q = rows.get(r);
                if (!s) setBackground(c > 0 && !java.util.Objects.equals(q[1], q[2]) ? Theme.get(q[c] == null ? "gap" : "diff") : x.getBackground());
                return this;
            }
        });
        Ui.drop(t, l -> { if (l.size() > 1) load(l.get(0).getPath(), l.get(1).getPath()); else open(path[0].isEmpty() ? 0 : 1, l.get(0).getPath()); });
        add(new JScrollPane(t));
        say("Elija dos archivos");
    }

    void load(String l, String r) { if (!l.isBlank()) open(0, l); if (!r.isBlank()) open(1, r); }

    private void open(int i, String spec) {
        Ui.bg(this, () -> {
            VFile f = Vfs.resolve(spec);
            if (!f.exists()) throw new java.io.IOException("No existe el archivo " + f.path());
            Map<String, String> m = new LinkedHashMap<>(media ? MediaTags.read(Vfs.toLocal(f)) : PeVersion.read(f.readAll()));
            m.put("Tamaño", String.format("%,d", f.size()));
            m.put("Modificado", Report.date(f.modified()));
            return new Object[] {f.path(), m};
        }, r -> { path[i] = (String) r[0]; @SuppressWarnings("unchecked") Map<String, String> m = (Map<String, String>) r[1]; data[i] = m; bar[i].text(path[i]); fill(); titleChanged(); });
    }

    private void fill() {
        List<String[]> l = new ArrayList<>(Report.join(data[0], data[1]));
        long d = l.stream().filter(r -> !java.util.Objects.equals(r[1], r[2])).count();
        if (only.on()) l.removeIf(r -> java.util.Objects.equals(r[1], r[2]));
        rows = l;
        model.fireTableDataChanged();
        say(d == 0 ? "Sin diferencias" : d + " propiedades diferentes");
    }

    @Override String type() { return media ? "media" : "version"; }
    @Override String icon() { return media ? "media" : "version"; }
    @Override String title() { return path[0].isEmpty() ? media ? "Multimedia" : "Versiones" : FolderView.last(path[0]); }
    @Override Map<String, Object> session() { Map<String, Object> m = base(); m.put("left", path[0]); m.put("right", path[1]); return m; }
    @Override void restore(Map<String, Object> s) { load(Json.str(s, "left", ""), Json.str(s, "right", "")); }
}
