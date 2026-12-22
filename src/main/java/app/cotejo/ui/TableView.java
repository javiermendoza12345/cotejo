package app.cotejo.ui;

import app.cotejo.core.Alignment;
import app.cotejo.core.Json;
import app.cotejo.core.Report;
import app.cotejo.core.Settings;
import app.cotejo.core.TableData;
import app.cotejo.core.TableDiff;
import app.cotejo.vfs.VFile;
import app.cotejo.vfs.Vfs;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;

/** Grid comparison of delimited text, HTML tables and Excel sheets. */
final class TableView extends View {
    static final String MASKS = "*.csv;*.tsv;*.tab;*.xlsx;*.xlsm;*.xls";

    private final class Side {
        TableData data;
        VFile file;
        PathBar bar;
        JTable table;
        JScrollPane scroll;
        boolean dirty;
        final JComboBox<String> sheet = new JComboBox<>();
        TableData.Sheet sheet() { return data == null ? new TableData.Sheet("") : data.sheets.get(Math.max(0, Math.min(sheet.getSelectedIndex(), data.sheets.size() - 1))); }
        String name() { return file == null ? "" : file.name(); }
    }

    private final Side left = new Side(), right = new Side();
    private TableDiff.Options opt = new TableDiff.Options();
    private TableDiff diff;
    private List<TableDiff.Row> rows = List.of();
    private List<Integer> cols = List.of();
    private Act all, diffs, same;
    private boolean quiet;
    private final JLabel detail = new JLabel(" ");

    TableView(MainFrame f) {
        super(f);
        Act save = act("file.save", "Guardar cambios", "save", "ctrl S", this::saveAll), reload = act("view.reload", "Volver a cargar", "reload", "F5", () -> load(path(left), path(right)));
        Act next = act("nav.next", "Diferencia siguiente", "next", "F8", () -> go(1)), prev = act("nav.prev", "Diferencia anterior", "prev", "F7", () -> go(-1));
        Act cr = act("copy.right", "Copiar filas a la derecha", "right", "ctrl R", () -> copy(true)), cl = act("copy.left", "Copiar filas a la izquierda", "left", "ctrl L", () -> copy(false));
        Act co = act("table.columns", "Columnas, claves y tolerancias…", "rules", null, this::columns), rep = act("view.report", "Informe HTML…", "report", null, this::report);
        Act print = act("view.print", "Imprimir…", null, "ctrl P", () -> { if (diff != null) Printer.print(this, html()); });
        all = toggle("show.all", "Mostrar todo", "all", null, true, this::layoutRows);
        diffs = toggle("show.diffs", "Mostrar diferencias", "diffs", null, false, this::layoutRows);
        same = toggle("show.same", "Mostrar iguales", "same", null, false, this::layoutRows);
        exclusive(all, diffs, same);
        menu("Tabla", save, reload, null, next, prev, null, cr, cl, null, co, null, all, diffs, same, null, rep, print);
        add(toolbar(save, reload, null, prev, next, null, cl, cr, null, all, diffs, same, null, co, rep, "", status), BorderLayout.NORTH);
        JSplitPane sp = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, side(left, true), side(right, false));
        sp.setResizeWeight(0.5);
        TextCompareView.JScrollPaneSync.link(left.scroll, right.scroll);
        right.table.setSelectionModel(left.table.getSelectionModel());
        add(sp);
        detail.setBorder(javax.swing.BorderFactory.createEmptyBorder(6, 10, 6, 10));
        add(detail, BorderLayout.SOUTH);
        javax.swing.SwingUtilities.invokeLater(() -> sp.setDividerLocation(0.5));
        say("Elija dos tablas");
    }

    private static String path(Side s) { return s.file == null ? "" : s.file.path(); }

    private JPanel side(Side s, boolean l) {
        s.bar = new PathBar(l ? "Tabla izquierda" : "Tabla derecha", false, p -> open(s, p));
        s.table = new JTable(new Model(s, l));
        s.table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        s.table.setRowHeight(22);
        s.table.setFillsViewportHeight(true);
        s.table.setCellSelectionEnabled(true);
        s.table.getTableHeader().setReorderingAllowed(false);
        s.table.setDefaultRenderer(Object.class, new Cell(l));
        s.table.putClientProperty("terminateEditOnFocusLost", true);
        s.table.getSelectionModel().addListSelectionListener(e -> details(s));
        s.table.getColumnModel().getSelectionModel().addListSelectionListener(e -> details(s));
        s.scroll = new JScrollPane(s.table);
        s.sheet.addActionListener(e -> { if (!quiet) { opt.columns = new ArrayList<>(); compare(); } });
        JPanel top = new JPanel(new BorderLayout(6, 0));
        top.setBorder(javax.swing.BorderFactory.createEmptyBorder(4, 4, 4, 4));
        top.add(s.bar);
        top.add(s.sheet, BorderLayout.EAST);
        s.sheet.setVisible(false);
        JPanel p = new JPanel(new BorderLayout());
        p.add(top, BorderLayout.NORTH);
        p.add(s.scroll);
        Ui.drop(s.table, f -> { if (f.size() > 1) load(f.get(0).getPath(), f.get(1).getPath()); else open(s, f.get(0).getPath()); });
        return p;
    }

    void load(String l, String r) { if (!l.isBlank()) open(left, l); if (!r.isBlank()) open(right, r); }

    private void open(Side s, String spec) {
        if (s.dirty && !Ui.confirm(this, "Hay cambios sin guardar en " + s.name() + ".", "Descartar cambios")) return;
        String d = opt.delimiter;
        Ui.bg(this, () -> { VFile f = Vfs.resolve(spec); if (!f.exists() || f.isDirectory()) throw new java.io.IOException("No existe el archivo " + f.path()); return new Object[] {f, TableData.load(f.name(), f.readAll(), d)}; }, r -> {
            s.file = (VFile) r[0];
            s.data = (TableData) r[1];
            s.dirty = false;
            s.bar.text(s.file.path());
            quiet = true;
            s.sheet.removeAllItems();
            for (TableData.Sheet x : s.data.sheets) s.sheet.addItem(x.name);
            s.sheet.setVisible(s.data.sheets.size() > 1);
            quiet = false;
            compare();
            titleChanged();
        });
    }

    private void compare() {
        if (left.data == null && right.data == null) return;
        diff = new TableDiff(left.sheet(), right.sheet(), opt);
        cols = new ArrayList<>();
        for (int i = 0; i < opt.columns.size(); i++) if (!opt.columns.get(i).hidden) cols.add(i);
        layoutRows();
        for (Side s : new Side[] {left, right}) {
            ((AbstractTableModel) s.table.getModel()).fireTableStructureChanged();
            fit(s.table);
        }
        int d = 0, l = 0, r = 0;
        for (TableDiff.Row x : diff.rows) { if (x.kind() == Alignment.DIFF) d++; else if (x.kind() == Alignment.LEFT) l++; else if (x.kind() == Alignment.RIGHT) r++; }
        say(d + l + r == 0 ? "Tablas iguales" : Ui.count(d, "fila diferente, ", "filas diferentes, ") + l + " solo a la izquierda, " + r + " solo a la derecha");
    }

    private static void fit(JTable t) {
        var fm = t.getFontMetrics(t.getFont());
        for (int c = 0; c < t.getColumnCount(); c++) {
            int w = fm.stringWidth(t.getColumnName(c)) + 24;
            for (int r = 0; r < Math.min(100, t.getRowCount()); r++) w = Math.max(w, fm.stringWidth(String.valueOf(t.getValueAt(r, c))) + 18);
            t.getColumnModel().getColumn(c).setPreferredWidth(Math.min(360, Math.max(50, w)));
        }
    }

    private void layoutRows() {
        if (diff == null) return;
        List<TableDiff.Row> r = new ArrayList<>();
        for (TableDiff.Row x : diff.rows) if (all.on() || Alignment.important(x.kind()) == diffs.on()) r.add(x);
        rows = r;
        for (Side s : new Side[] {left, right}) ((AbstractTableModel) s.table.getModel()).fireTableDataChanged();
    }

    private void go(int d) {
        int r = left.table.getSelectedRow();
        for (int i = r < 0 ? (d > 0 ? 0 : rows.size() - 1) : r + d; i >= 0 && i < rows.size(); i += d) if (Alignment.important(rows.get(i).kind())) {
            TableDiff.Row x = rows.get(i);
            int c = 0;
            for (int k = 0; k < cols.size(); k++) if (x.cells()[cols.get(k)] == Alignment.DIFF) { c = k; break; }
            for (Side s : new Side[] {left, right}) { s.table.changeSelection(i, c, false, false); }
            return;
        }
        say("No hay más diferencias en esa dirección");
    }

    private void details(Side s) {
        int r = s.table.getSelectedRow(), c = s.table.getSelectedColumn();
        if (r < 0 || c < 0 || r >= rows.size() || c >= cols.size()) return;
        detail.setText("<html><b>" + Report.esc(s.table.getColumnName(c)) + "</b> &nbsp; Izquierda: " + Report.esc(clip(value(left, true, r, c))) + " &nbsp;&nbsp; Derecha: " + Report.esc(clip(value(right, false, r, c))) + "</html>");
    }

    private static String clip(String s) { return s.length() > 160 ? s.substring(0, 160) + "…" : s; }

    private String value(Side s, boolean l, int r, int c) {
        TableDiff.Row x = rows.get(r);
        TableDiff.Column k = opt.columns.get(cols.get(c));
        int i = l ? x.left() : x.right();
        return i < 0 ? "" : TableDiff.cell(s.sheet().rows.get(i), l ? k.left : k.right);
    }

    private void set(Side s, int row, int col, String v) {
        String[] r = s.sheet().rows.get(row);
        if (col >= r.length) { r = java.util.Arrays.copyOf(r, col + 1); for (int i = 0; i < r.length; i++) if (r[i] == null) r[i] = ""; s.sheet().rows.set(row, r); }
        r[col] = v;
        s.dirty = true;
    }

    private void copy(boolean toRight) {
        Side a = toRight ? left : right, b = toRight ? right : left;
        if (diff == null || b.data == null || !b.data.canSave()) { say("El otro lado es de solo lectura"); return; }
        List<Integer> remove = new ArrayList<>();
        for (int i : left.table.getSelectedRows()) {
            TableDiff.Row x = rows.get(i);
            int from = toRight ? x.left() : x.right(), to = toRight ? x.right() : x.left();
            if (from < 0) { remove.add(to); continue; }
            if (to < 0) { to = b.sheet().rows.size(); b.sheet().rows.add(new String[0]); }
            for (TableDiff.Column c : opt.columns) if (c.left >= 0 && c.right >= 0) set(b, to, toRight ? c.right : c.left, TableDiff.cell(a.sheet().rows.get(from), toRight ? c.left : c.right));
        }
        remove.sort(java.util.Comparator.reverseOrder());
        for (int i : remove) { b.sheet().rows.remove(i); b.dirty = true; }
        compare();
        titleChanged();
    }

    private void columns() {
        if (diff == null) return;
        DefaultTableModel m = new DefaultTableModel(new Object[] {"Izquierda", "Derecha", "Clave", "Ignorar", "Ocultar", "Tolerancia numérica", "Tolerancia fecha (s)"}, 0) {
            @Override public Class<?> getColumnClass(int i) { return i >= 2 && i <= 4 ? Boolean.class : String.class; }
        };
        for (TableDiff.Column c : opt.columns) m.addRow(new Object[] {label(left, c.left), label(right, c.right), c.key, c.ignored, c.hidden, String.valueOf(c.tolerance), String.valueOf(c.dateTolerance)});
        JTable t = new JTable(m);
        t.putClientProperty("terminateEditOnFocusLost", true);
        JComboBox<String> rightCols = new JComboBox<>();
        rightCols.addItem("–");
        for (int i = 0; i < right.sheet().columns(); i++) rightCols.addItem(label(right, i));
        t.getColumnModel().getColumn(1).setCellEditor(new javax.swing.DefaultCellEditor(rightCols));
        JScrollPane s = new JScrollPane(t);
        s.setPreferredSize(new Dimension(760, 320));
        JCheckBox head = Ui.check("La primera fila es encabezado", opt.header), cs = Ui.check("Ignorar mayúsculas", opt.ignoreCase), trim = Ui.check("Ignorar espacios al inicio y al final", opt.trim), sort = Ui.check("Ordenar por la clave antes de comparar", opt.sort);
        JComboBox<String> del = new JComboBox<>(new String[] {"auto", ",", ";", "\\t", "|"});
        del.setEditable(true);
        del.setSelectedItem(opt.delimiter);
        if (!Ui.dialog(this, "Columnas y reglas de la tabla", Ui.form(null, s, null, new JLabel("Para comparar columnas en otro orden, elija la columna derecha que corresponde. Sin clave, las filas se alinean por su contenido."), null, head, null, cs, null, trim, null, sort, "Separador (se aplica al volver a cargar)", del))) return;
        List<TableDiff.Column> now = new ArrayList<>();
        java.util.Set<Integer> used = new java.util.HashSet<>();
        try {
            for (int i = 0; i < m.getRowCount(); i++) {
                int l = index(m.getValueAt(i, 0)), r = index(m.getValueAt(i, 1));
                if (r >= 0 && !used.add(r)) r = -1;
                if (l < 0 && r < 0) continue;
                TableDiff.Column c = new TableDiff.Column(l, r);
                c.key = (boolean) m.getValueAt(i, 2) && l >= 0 && r >= 0;
                c.ignored = (boolean) m.getValueAt(i, 3);
                c.hidden = (boolean) m.getValueAt(i, 4);
                c.tolerance = Double.parseDouble(String.valueOf(m.getValueAt(i, 5)).replace(',', '.'));
                c.dateTolerance = Long.parseLong(String.valueOf(m.getValueAt(i, 6)).trim());
                now.add(c);
            }
        } catch (NumberFormatException e) { Ui.error(this, "Las tolerancias deben ser números"); return; }
        for (int i = 0; i < right.sheet().columns(); i++) if (used.add(i)) now.add(new TableDiff.Column(-1, i));
        boolean again = !opt.delimiter.equals(String.valueOf(del.getSelectedItem()));
        opt.columns = opt.header == head.isSelected() ? now : new ArrayList<>();
        opt.header = head.isSelected();
        opt.ignoreCase = cs.isSelected();
        opt.trim = trim.isSelected();
        opt.sort = sort.isSelected();
        opt.delimiter = String.valueOf(del.getSelectedItem());
        if (again) { opt.columns = new ArrayList<>(); load(path(left), path(right)); } else compare();
    }

    private static int index(Object label) { String s = String.valueOf(label); return s.startsWith("–") ? -1 : Integer.parseInt(s.substring(0, s.indexOf(':'))) - 1; }

    private String label(Side s, int c) { return c < 0 ? "–" : (c + 1) + ": " + (opt.header && !s.sheet().rows.isEmpty() ? TableDiff.cell(s.sheet().rows.get(0), c) : ""); }

    private String html() { return Report.table(path(left), path(right), left.sheet(), right.sheet(), diff, opt, diffs.on()); }

    private void report() {
        if (diff == null) return;
        File f = Ui.chooseSave(this, "tabla.html");
        if (f != null) try { Files.writeString(f.toPath(), html()); Ui.browse(f); } catch (java.io.IOException e) { Ui.error(this, e); }
    }

    private final class Model extends AbstractTableModel {
        private final Side s;
        private final boolean l;
        Model(Side s, boolean l) { this.s = s; this.l = l; }
        @Override public int getRowCount() { return rows.size(); }
        @Override public int getColumnCount() { return cols.size(); }
        @Override public String getColumnName(int c) {
            TableDiff.Column k = opt.columns.get(cols.get(c));
            int i = l ? k.left : k.right;
            String n = i < 0 ? "–" : opt.header && !s.sheet().rows.isEmpty() ? TableDiff.cell(s.sheet().rows.get(0), i) : "Col " + (i + 1);
            return (k.key ? "◆ " : "") + (n.isBlank() ? "Col " + (i + 1) : n);
        }
        @Override public Object getValueAt(int r, int c) { return value(s, l, r, c); }
        @Override public boolean isCellEditable(int r, int c) { TableDiff.Row x = rows.get(r); TableDiff.Column k = opt.columns.get(cols.get(c)); return (l ? x.left() : x.right()) >= 0 && (l ? k.left : k.right) >= 0 && s.data != null && s.data.canSave(); }
        @Override public void setValueAt(Object v, int r, int c) {
            if (value(s, l, r, c).equals(v)) return;
            TableDiff.Row x = rows.get(r);
            TableDiff.Column k = opt.columns.get(cols.get(c));
            set(s, l ? x.left() : x.right(), l ? k.left : k.right, String.valueOf(v));
            javax.swing.SwingUtilities.invokeLater(() -> { compare(); titleChanged(); });
        }
    }

    private final class Cell extends DefaultTableCellRenderer {
        private final boolean l;
        Cell(boolean l) { this.l = l; }
        @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean focus, int r, int c) {
            super.getTableCellRendererComponent(t, v, sel, false, r, c);
            TableDiff.Row x = rows.get(r);
            boolean gap = (l ? x.left() : x.right()) < 0;
            byte k = x.kind() == Alignment.LEFT || x.kind() == Alignment.RIGHT ? x.kind() : x.cells()[cols.get(c)];
            Color bg = Theme.row(k, gap);
            if (!sel) { setBackground(bg != null ? bg : x.kind() == Alignment.DIFF ? Theme.get("gutter") : t.getBackground()); setForeground(k == Alignment.DIFF ? Theme.get("textDiff") : t.getForeground()); }
            return this;
        }
    }

    @Override String type() { return "table"; }
    @Override String icon() { return "table"; }
    @Override String title() { String a = left.name(), b = right.name(); return a.isEmpty() && b.isEmpty() ? "Tablas" : a.equals(b) || b.isEmpty() ? a : a + " ↔ " + b; }
    @Override Map<String, Object> session() { Map<String, Object> m = base(); m.put("left", path(left)); m.put("right", path(right)); m.put("options", opt.toMap()); return m; }
    @Override void restore(Map<String, Object> s) { if (s.containsKey("options")) opt = TableDiff.Options.fromMap(Json.map(s, "options")); load(Json.str(s, "left", ""), Json.str(s, "right", "")); }
    @Override boolean dirty() { return left.dirty || right.dirty; }
    @Override boolean saveAll() {
        for (Side s : new Side[] {left, right}) if (s.dirty) try {
            byte[] d = s.data.save();
            Settings.backup(s.file);
            Vfs.writeBytes(s.file, d);
            s.file.flush();
            s.dirty = false;
            say("Guardado " + s.name());
        } catch (java.io.IOException | RuntimeException e) { Ui.error(this, e); return false; }
        titleChanged();
        return true;
    }
}
