package app.cotejo.ui;

import app.cotejo.core.Json;
import app.cotejo.core.RegData;
import app.cotejo.core.Report;
import app.cotejo.core.Settings;
import app.cotejo.core.TextDoc;
import app.cotejo.core.TextIO;
import app.cotejo.vfs.VFile;
import app.cotejo.vfs.Vfs;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.GridLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;

/** Registry comparison between live keys (local or remote) and .reg files. */
final class RegistryView extends View {
    /** A key (value null) or a value of a key; the key is relative to the compared root. */
    private record Row(String key, String value, String left, String right, boolean diff) {}

    private final PathBar[] bar = new PathBar[2];
    private final String[] path = {"", ""};
    private final RegData[] data = new RegData[2];
    private final Set<String> open = new HashSet<>();
    private List<Row> rows = List.of();
    private final Act only;
    private final JTable table;
    private final AbstractTableModel model = new AbstractTableModel() {
        @Override public int getRowCount() { return rows.size(); }
        @Override public int getColumnCount() { return 4; }
        @Override public String getColumnName(int c) { return new String[] {"Clave o valor", "Tipo", "Izquierda", "Derecha"}[c]; }
        @Override public Object getValueAt(int r, int c) {
            Row x = rows.get(r);
            if (x.value == null) return c == 0 ? "   ".repeat(depth(x.key)) + (open.contains(x.key) ? "▾ " : "▸ ") + (x.key.isEmpty() ? "(raíz)" : x.key.substring(x.key.lastIndexOf('\\') + 1)) : c == 1 ? "Clave" : (c == 2 ? x.left : x.right) == null ? "" : "presente";
            return switch (c) { case 0 -> "   ".repeat(depth(x.key) + 2) + (x.value.isEmpty() ? "(Predeterminado)" : x.value); case 1 -> RegData.type(x.left != null ? x.left : x.right); case 2 -> RegData.display(x.left); default -> RegData.display(x.right); };
        }
    };

    RegistryView(MainFrame f) {
        super(f);
        Act reload = act("view.reload", "Volver a leer", "reload", "F5", () -> load(path[0], path[1]));
        only = toggle("show.diffs", "Mostrar solo diferencias", "diffs", null, false, this::fill);
        Act ex = act("reg.expand", "Expandir todo", "expand", null, () -> { if (data[0] != null || data[1] != null) { open.addAll(keys()); fill(); } }), co = act("reg.collapse", "Contraer todo", "collapse", null, () -> { open.clear(); fill(); });
        Act edit = act("reg.edit", "Editar valor…", "edit", "F2", this::edit), cr = act("copy.right", "Copiar valor a la derecha", "right", "ctrl R", () -> copy(true)), cl = act("copy.left", "Copiar valor a la izquierda", "left", "ctrl L", () -> copy(false));
        Act exp = act("reg.export", "Exportar el lado izquierdo a .reg…", "save", null, () -> export(0)), exr = act("reg.exportR", "Exportar el lado derecho a .reg…", null, null, () -> export(1));
        Act rep = act("view.report", "Informe HTML…", "report", null, () -> { if (data[0] == null || data[1] == null) return; File o = Ui.chooseSave(this, "registro.html"); if (o != null) try { Files.writeString(o.toPath(), Report.pairs("Comparación de registro", path[0], path[1], Report.registry(data[0], data[1]), only.on())); Ui.browse(o); } catch (IOException e) { Ui.error(this, e); } });
        menu("Registro", reload, only, ex, co, null, edit, cr, cl, null, exp, exr, rep);
        JPanel p = new JPanel(new GridLayout(1, 2, 8, 0));
        p.setBorder(javax.swing.BorderFactory.createEmptyBorder(4, 6, 4, 6));
        for (int i = 0; i < 2; i++) { int k = i; p.add(bar[i] = new PathBar("Archivo .reg, HKCU\\Software\\… o \\\\equipo\\HKLM\\…", false, s -> read(k, s))); }
        JPanel n = new JPanel(new BorderLayout());
        n.add(toolbar(reload, null, only, ex, co, null, edit, cl, cr, null, rep, "", status), BorderLayout.NORTH);
        n.add(p);
        add(n, BorderLayout.NORTH);
        table = new JTable(model);
        table.setRowHeight(22);
        table.setFillsViewportHeight(true);
        int[] w = {360, 110, 320, 320};
        for (int i = 0; i < 4; i++) table.getColumnModel().getColumn(i).setPreferredWidth(w[i]);
        table.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int r, int c) {
                super.getTableCellRendererComponent(t, v, s, false, r, c);
                Row x = rows.get(r);
                if (!s) { setBackground(x.diff && c > 1 ? Theme.get((c == 2 ? x.left : x.right) == null ? "gap" : x.left == null ? "right" : x.right == null ? "left" : "diff") : t.getBackground()); setForeground(x.diff && c == 0 ? Theme.get("textDiff") : t.getForeground()); }
                return this;
            }
        });
        table.addMouseListener(new MouseAdapter() { @Override public void mouseClicked(MouseEvent e) { int r = table.getSelectedRow(); if (e.getClickCount() != 2 || r < 0) return; Row x = rows.get(r); if (x.value != null) { edit(); return; } if (!open.remove(x.key)) open.add(x.key); fill(); } });
        add(new JScrollPane(table));
        say("Elija dos claves o archivos .reg");
    }

    private static int depth(String k) { return k.isEmpty() ? 0 : (int) k.chars().filter(c -> c == '\\').count() + 1; }

    void load(String l, String r) { if (!l.isBlank()) read(0, l); if (!r.isBlank()) read(1, r); }

    private void read(int i, String spec) {
        say("Leyendo…");
        Ui.bg(this, () -> {
            if (RegData.isLive(spec)) return RegData.live(spec);
            VFile f = Vfs.resolve(spec);
            if (!f.exists()) throw new IOException("No existe " + f.path());
            return RegData.parse(TextIO.decode(f.readAll(), null).text());
        }, d -> { data[i] = d; path[i] = spec; bar[i].text(spec); open.add(""); fill(); titleChanged(); });
    }

    private static String rel(RegData d, String k) { String r = k.length() > d.root.length() ? k.substring(d.root.length()) : ""; return r.startsWith("\\") ? r.substring(1) : r; }
    private static String abs(RegData d, String rel) { return rel.isEmpty() ? d.root : d.root.isEmpty() ? rel : d.root + "\\" + rel; }

    /** Every key of both sides, including intermediate ones. */
    private TreeSet<String> keys() {
        TreeSet<String> s = new TreeSet<>((a, b) -> a.replace('\\', '\0').compareToIgnoreCase(b.replace('\\', '\0')));
        for (RegData d : data) if (d != null) for (String k : d.keys.keySet()) for (String r = rel(d, k); s.add(r) && !r.isEmpty();) r = r.contains("\\") ? r.substring(0, r.lastIndexOf('\\')) : "";
        return s;
    }

    private void fill() {
        List<Row> out = new ArrayList<>();
        Set<String> changed = new HashSet<>();
        Map<String, List<Row>> values = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        TreeSet<String> keys = keys();
        int diffs = 0;
        for (String k : keys) {
            TreeMap<String, String> a = data[0] == null ? null : data[0].keys.get(abs(data[0], k)), b = data[1] == null ? null : data[1].keys.get(abs(data[1], k));
            TreeSet<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
            if (a != null) names.addAll(a.keySet());
            if (b != null) names.addAll(b.keySet());
            List<Row> l = new ArrayList<>();
            boolean any = (a == null) != (b == null);
            for (String n : names) { String x = a == null ? null : a.get(n), y = b == null ? null : b.get(n); boolean d = !Objects.equals(x, y); if (d) { any = true; diffs++; } if (d || !only.on()) l.add(new Row(k, n, x, y, d)); }
            values.put(k, l);
            // A change marks all the keys above it.
            if (any) for (String r = k; changed.add(r.toLowerCase()) && !r.isEmpty();) r = r.contains("\\") ? r.substring(0, r.lastIndexOf('\\')) : "";
        }
        for (String k : keys) {
            boolean visible = true;
            for (String r = k; !r.isEmpty() && visible;) { r = r.contains("\\") ? r.substring(0, r.lastIndexOf('\\')) : ""; visible = open.contains(r); }
            boolean ch = changed.contains(k.toLowerCase());
            if (!visible || only.on() && !ch) continue;
            out.add(new Row(k, null, has(0, k), has(1, k), ch));
            if (open.contains(k)) out.addAll(values.get(k));
        }
        rows = out;
        model.fireTableDataChanged();
        say(data[0] == null || data[1] == null ? " " : diffs == 0 ? "Sin diferencias" : diffs + " valores diferentes");
    }

    private String has(int i, String k) {
        if (data[i] == null) return null;
        String a = abs(data[i], k);
        if (data[i].keys.containsKey(a)) return a;
        String c = data[i].keys.ceilingKey(a + "\\");
        return c != null && c.toLowerCase().startsWith(a.toLowerCase() + "\\") ? a : null;
    }

    private void copy(boolean toRight) {
        for (int i : table.getSelectedRows()) { Row x = rows.get(i); if (x.value == null) continue; if (!write(toRight ? 1 : 0, x.key, x.value, toRight ? x.left : x.right)) return; }
        load(path[0], path[1]);
    }

    private void edit() {
        int r = table.getSelectedRow();
        if (r < 0 || rows.get(r).value == null) return;
        Row x = rows.get(r);
        JTextField l = new JTextField(x.left == null ? "" : x.left, 40), q = new JTextField(x.right == null ? "" : x.right, 40);
        if (!Ui.dialog(this, x.value.isEmpty() ? "(Predeterminado)" : x.value, Ui.form("Izquierda", l, "Derecha", q, null, new javax.swing.JLabel("Formato .reg: \"texto\", dword:0000001f, hex:01,02. Vacío elimina el valor.")))) return;
        String[] now = {l.getText().trim(), q.getText().trim()}, old = {x.left == null ? "" : x.left, x.right == null ? "" : x.right};
        for (int i = 0; i < 2; i++) if (!now[i].equals(old[i])) {
            if (!now[i].isEmpty() && !now[i].matches("(?s)\".*\"|dword:[0-9a-fA-F]{1,8}|hex(\\([0-9a-fA-F]+\\))?:[0-9a-fA-F, ]*")) { Ui.error(this, "El dato no tiene formato .reg: " + now[i]); return; }
            if (!write(i, x.key, x.value, now[i].isEmpty() ? null : now[i])) return;
        }
        load(path[0], path[1]);
    }

    /** Writes one value; null removes it. The live registry always asks first. */
    private boolean write(int side, String rel, String name, String value) {
        RegData d = data[side];
        if (d == null) return false;
        String key = abs(d, rel);
        try {
            if (RegData.isLive(path[side])) {
                if (key.startsWith("\\\\")) { Ui.error(this, "El registro de otro equipo solo se puede leer."); return false; }
                if (!Ui.confirm(this, (value == null ? "Se eliminará del" : "Se escribirá en el") + " registro de Windows:\n" + key + "\n" + (name.isEmpty() ? "(Predeterminado)" : name) + (value == null ? "" : " = " + RegData.display(value)), value == null ? "Eliminar valor" : "Escribir valor")) return false;
                File t = app.cotejo.vfs.Temp.named("valor.reg");
                Files.write(t.toPath(), ("\uFEFFWindows Registry Editor Version 5.00\r\n\r\n[" + key + "]\r\n" + RegData.assign(name, value == null ? "-" : value) + "\r\n").getBytes(StandardCharsets.UTF_16LE));
                Process p = new ProcessBuilder("reg", "import", t.getPath()).redirectErrorStream(true).start();
                p.getOutputStream().close();
                p.getInputStream().readAllBytes();
                if (p.waitFor() != 0) throw new IOException("Windows no permitió el cambio. Puede requerir permisos de administrador.");
                return true;
            }
            TreeMap<String, String> v = d.keys.computeIfAbsent(key, k -> new TreeMap<>(String.CASE_INSENSITIVE_ORDER));
            if (value == null) v.remove(name); else v.put(name, value);
            VFile f = Vfs.resolve(path[side]);
            TextDoc old = TextIO.decode(f.readAll(), null), t = new TextDoc(d.export());
            t.charset = old.charset;
            t.bom = old.bom;
            Settings.backup(f);
            Vfs.writeBytes(f, TextIO.encode(t));
            f.flush();
            return true;
        } catch (IOException e) { Ui.error(this, e); return false; }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); return false; }
    }

    private void export(int i) {
        if (data[i] == null) return;
        File f = Ui.chooseSave(this, "registro.reg");
        if (f != null) try { Files.write(f.toPath(), ("\uFEFF" + data[i].export()).getBytes(StandardCharsets.UTF_16LE)); } catch (IOException e) { Ui.error(this, e); }
    }

    @Override String type() { return "registry"; }
    @Override String icon() { return "registry"; }
    @Override String title() { return path[0].isEmpty() ? "Registro" : "Reg: " + FolderView.last(path[0]); }
    @Override Map<String, Object> session() { Map<String, Object> m = base(); m.put("left", path[0]); m.put("right", path[1]); return m; }
    @Override void restore(Map<String, Object> s) { load(Json.str(s, "left", ""), Json.str(s, "right", "")); }
}
