package app.cotejo.ui;

import app.cotejo.core.Grammar;
import app.cotejo.core.Json;
import app.cotejo.core.Settings;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GraphicsEnvironment;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JColorChooser;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;

/** Preferences: behavior, editor, colors, shortcuts, file formats and external programs. */
final class OptionsDialog {
    private OptionsDialog() {}

    static boolean show(MainFrame f) {
        // Views register their commands when created, so every kind must exist once to list its shortcuts.
        for (String[] t : MainFrame.TYPES) f.create(t[0]).closed();
        JComboBox<String> theme = new JComboBox<>(new String[] {"Según el sistema", "Claro", "Oscuro"});
        String t0 = Settings.str("theme", "auto");
        theme.setSelectedIndex(t0.equals("dark") ? 2 : t0.equals("light") ? 1 : 0);
        JCheckBox reopen = Ui.check("Volver a abrir las pestañas al iniciar", Settings.bool("reopen", true)), trash = Ui.check("Enviar a la papelera al eliminar", Settings.bool("useTrash", true)), links = Ui.check("Seguir enlaces simbólicos en las carpetas", Settings.bool("followLinks", false)), acl = Ui.check("Copiar permisos (ACL) junto con los archivos", Settings.bool("copyAcl", false));
        JCheckBox back = Ui.check("Guardar una copia antes de sobrescribir", Settings.bool("backup", true)), auto = Ui.check("Recargar sin preguntar si otro programa cambia el archivo", Settings.bool("autoReload", false));
        JTextField dir = new JTextField(Settings.str("backupDir", ""), 28);
        dir.putClientProperty("JTextField.placeholderText", "Junto al archivo, con extensión .bak");
        JComboBox<String> font = new JComboBox<>(GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames());
        font.setSelectedItem(Theme.mono().getFamily());
        JSpinner size = RulesDialog.spinner(Settings.num("fontSize", 13), 7, 48), tab = RulesDialog.spinner(Settings.num("tabSize", 4), 1, 16), ctx = RulesDialog.spinner(Settings.num("context", 3), 0, 100);
        JCheckBox spaces = Ui.check("Insertar espacios al pulsar Tab", Settings.bool("tabSpaces", true));

        Map<String, Color> colors = new LinkedHashMap<>();
        for (String k : Theme.LABELS.keySet()) colors.put(k, Theme.get(k));
        boolean[] reset = {false};
        DefaultTableModel cm = readOnly("Elemento", "Color");
        for (var e : Theme.LABELS.entrySet()) cm.addRow(new Object[] {e.getValue(), e.getKey()});
        JTable ct = new JTable(cm);
        ct.setRowHeight(24);
        ct.getColumnModel().getColumn(1).setCellRenderer(new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean h, int r, int c) { super.getTableCellRendererComponent(t, "", false, false, r, c); setBackground(colors.get(v)); return this; }
        });
        ct.addMouseListener(new java.awt.event.MouseAdapter() { @Override public void mouseClicked(java.awt.event.MouseEvent e) { int r = ct.getSelectedRow(); if (e.getClickCount() != 2 || r < 0) return; String k = (String) cm.getValueAt(r, 1); Color n = JColorChooser.showDialog(ct, Theme.LABELS.get(k), colors.get(k)); if (n != null) { colors.put(k, n); ct.repaint(); } } });
        JButton def = new JButton("Restablecer colores");
        def.addActionListener(e -> { reset[0] = true; def.setText("Se restablecerán al aceptar"); });
        JPanel cp = panel(ct, "Doble clic para cambiar un color del tema " + (Theme.dark ? "oscuro" : "claro") + ".", def);

        DefaultTableModel km = new DefaultTableModel(new Object[] {"Comando", "Atajo", "id"}, 0) { @Override public boolean isCellEditable(int r, int c) { return false; } };
        Map<String, Object> custom = Settings.map("keys");
        for (var e : Act.KNOWN.entrySet()) km.addRow(new Object[] {e.getValue().label(), Json.str(custom, e.getKey(), e.getValue().defaultKey()), e.getKey()});
        JTable kt = new JTable(km);
        kt.setAutoCreateRowSorter(true);
        kt.removeColumn(kt.getColumnModel().getColumn(2));
        kt.getColumnModel().getColumn(1).setCellRenderer(new DefaultTableCellRenderer() { @Override protected void setValue(Object v) { KeyStroke k = KeyStroke.getKeyStroke(String.valueOf(v)); setText(k == null ? "" : Act.show(k)); } });
        JTextField press = new JTextField(16);
        press.putClientProperty("JTextField.placeholderText", "Pulse el atajo nuevo");
        press.setFocusTraversalKeysEnabled(false);
        press.addKeyListener(new java.awt.event.KeyAdapter() {
            @Override public void keyTyped(java.awt.event.KeyEvent e) { e.consume(); }
            @Override public void keyPressed(java.awt.event.KeyEvent e) {
                e.consume();
                int c = e.getKeyCode(), r = kt.getSelectedRow();
                if (r < 0 || c == java.awt.event.KeyEvent.VK_SHIFT || c == java.awt.event.KeyEvent.VK_CONTROL || c == java.awt.event.KeyEvent.VK_ALT || c == java.awt.event.KeyEvent.VK_META) return;
                KeyStroke k = KeyStroke.getKeyStroke(c, e.getModifiersEx());
                km.setValueAt(k.toString().replace("pressed ", ""), kt.convertRowIndexToModel(r), 1);
                press.setText(Act.show(k));
            }
        });
        JButton none = new JButton("Quitar atajo"), kd = new JButton("Predeterminados");
        none.addActionListener(e -> { if (kt.getSelectedRow() >= 0) km.setValueAt("", kt.convertRowIndexToModel(kt.getSelectedRow()), 1); });
        kd.addActionListener(e -> { for (int i = 0; i < km.getRowCount(); i++) km.setValueAt(Act.KNOWN.get(km.getValueAt(i, 2)).defaultKey(), i, 1); });
        JPanel kp = panel(kt, "Seleccione un comando y pulse el atajo en el campo. Se aplica a las pestañas nuevas.", press, none, kd);

        List<Grammar> gs = new ArrayList<>(Settings.grammars);
        JPanel gp = grammars(gs);

        DefaultTableModel tm = new DefaultTableModel(new Object[] {"Nombre", "Comando (%1 izquierda, %2 derecha)"}, 0);
        for (Map<String, Object> x : Settings.maps("tools")) tm.addRow(new Object[] {Json.str(x, "name", ""), Json.str(x, "command", "")});
        JTable tt = new JTable(tm);
        tt.setRowHeight(24);
        tt.putClientProperty("terminateEditOnFocusLost", true);
        JButton ta = new JButton("Agregar"), td = new JButton("Quitar");
        ta.addActionListener(e -> tm.addRow(new Object[] {"", ""}));
        td.addActionListener(e -> { if (tt.getSelectedRow() >= 0) tm.removeRow(tt.getSelectedRow()); });
        JPanel tp = panel(tt, "Programas disponibles en Abrir con, dentro de la comparación de carpetas.", ta, td);

        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("General", Ui.form("Tema", theme, null, reopen, null, trash, null, links, null, acl, null, back, "Carpeta de copias", dir, null, auto));
        tabs.addTab("Editor", Ui.form("Fuente", font, "Tamaño", size, "Ancho del tabulador", tab, null, spaces, "Líneas de contexto", ctx));
        tabs.addTab("Colores", cp);
        tabs.addTab("Atajos", kp);
        tabs.addTab("Formatos de archivo", gp);
        tabs.addTab("Programas externos", tp);
        tabs.setPreferredSize(new Dimension(660, 460));
        if (!Ui.dialog(f, "Opciones", tabs)) return false;
        Settings.put("theme", new String[] {"auto", "light", "dark"}[theme.getSelectedIndex()]);
        Settings.put("reopen", reopen.isSelected());
        Settings.put("useTrash", trash.isSelected());
        Settings.put("followLinks", links.isSelected());
        Settings.put("copyAcl", acl.isSelected());
        Settings.put("backup", back.isSelected());
        Settings.put("backupDir", dir.getText().trim());
        Settings.put("autoReload", auto.isSelected());
        Settings.put("fontName", font.getSelectedItem());
        Settings.put("fontSize", size.getValue());
        Settings.put("tabSize", tab.getValue());
        Settings.put("tabSpaces", spaces.isSelected());
        Settings.put("context", ctx.getValue());
        if (reset[0]) for (String k : Theme.LABELS.keySet()) Theme.set(k, null);
        else for (var e : colors.entrySet()) if (!e.getValue().equals(Theme.get(e.getKey()))) Theme.set(e.getKey(), e.getValue());
        Map<String, Object> keys = new LinkedHashMap<>();
        for (int i = 0; i < km.getRowCount(); i++) { String id = (String) km.getValueAt(i, 2), k = String.valueOf(km.getValueAt(i, 1)); if (!k.equals(Act.KNOWN.get(id).defaultKey())) keys.put(id, k); }
        Settings.put("keys", keys);
        Settings.grammars.clear();
        Settings.grammars.addAll(gs);
        List<Object> tools = new ArrayList<>();
        for (int i = 0; i < tm.getRowCount(); i++) { String n = String.valueOf(tm.getValueAt(i, 0)).trim(), c = String.valueOf(tm.getValueAt(i, 1)).trim(); if (!n.isEmpty() && !c.isEmpty()) tools.add(new LinkedHashMap<>(Map.of("name", n, "command", c))); }
        Settings.put("tools", tools);
        Settings.save();
        return true;
    }

    private static DefaultTableModel readOnly(String... h) { return new DefaultTableModel(h, 0) { @Override public boolean isCellEditable(int r, int c) { return false; } }; }

    private static JPanel panel(Component body, String hint, Component... south) {
        JPanel p = new JPanel(new BorderLayout(0, 6));
        p.setBorder(javax.swing.BorderFactory.createEmptyBorder(8, 8, 8, 8));
        p.add(new JLabel(hint), BorderLayout.NORTH);
        p.add(new JScrollPane(body));
        JPanel b = new JPanel(new FlowLayout(FlowLayout.LEFT));
        for (Component c : south) b.add(c);
        p.add(b, BorderLayout.SOUTH);
        return p;
    }

    private static JPanel grammars(List<Grammar> gs) {
        DefaultListModel<Grammar> m = new DefaultListModel<>();
        m.addAll(gs);
        JList<Grammar> l = new JList<>(m);
        JComboBox<Grammar> from = new JComboBox<>(Grammar.BUILTIN.toArray(new Grammar[0]));
        JButton add = new JButton("Agregar a partir de"), edit = new JButton("Editar…"), del = new JButton("Quitar");
        add.addActionListener(e -> { Grammar g = edit(l, (Grammar) from.getSelectedItem()); if (g != null) { m.addElement(g); gs.add(g); } });
        edit.addActionListener(e -> { int i = l.getSelectedIndex(); if (i < 0) return; Grammar g = edit(l, m.get(i)); if (g != null) { m.set(i, g); gs.set(i, g); } });
        del.addActionListener(e -> { int i = l.getSelectedIndex(); if (i >= 0) { m.remove(i); gs.remove(i); } });
        return panel(l, "Sus formatos tienen prioridad sobre los " + Grammar.BUILTIN.size() + " incluidos.", add, from, edit, del);
    }

    private static Grammar edit(Component c, Grammar g) {
        Map<String, Object> m = g.toMap();
        JTextField name = new JTextField(Json.str(m, "name", ""), 32), masks = new JTextField(Json.str(m, "masks", "")), line = new JTextField(Json.str(m, "line", "")), block = new JTextField(Json.str(m, "block", "")), str = new JTextField(Json.str(m, "strings", "")), conv = new JTextField(g.converter);
        JTextArea kw = new JTextArea(Json.str(m, "keywords", ""), 5, 32);
        kw.setLineWrap(true);
        kw.setWrapStyleWord(true);
        JCheckBox cs = Ui.check("Distinguir mayúsculas", g.caseSensitive);
        if (!Ui.dialog(c, "Formato de archivo", Ui.form("Nombre", name, "Archivos (*.ext;*.otra)", masks, "Comentario de línea", line, "Comentario de bloque (inicio fin; …)", block, "Delimitadores de cadena", str, "Palabras clave", new JScrollPane(kw), null, cs, "Convertidor externo (%s origen, %t texto)", conv))) return null;
        m.put("name", name.getText().trim()); m.put("masks", masks.getText().trim()); m.put("line", line.getText()); m.put("block", block.getText()); m.put("strings", str.getText()); m.put("keywords", kw.getText()); m.put("caseSensitive", cs.isSelected()); m.put("converter", conv.getText().trim());
        return Grammar.fromMap(m);
    }
}
