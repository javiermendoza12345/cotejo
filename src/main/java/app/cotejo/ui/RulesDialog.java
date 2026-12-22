package app.cotejo.ui;

import app.cotejo.core.Settings;
import app.cotejo.core.TextRules;
import java.awt.Component;
import java.awt.GridLayout;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.table.DefaultTableModel;

/** Editor of text comparison rules. */
final class RulesDialog {
    private RulesDialog() {}

    static JSpinner spinner(int v, int min, int max) { return new JSpinner(new SpinnerNumberModel(Math.max(min, Math.min(max, v)), min, max, 1)); }

    /** Returns the edited rules, or null when cancelled. */
    static TextRules edit(Component c, TextRules r) {
        JCheckBox lead = Ui.check("Espacios al inicio", r.ignoreLeading), trail = Ui.check("Espacios al final", r.ignoreTrailing), emb = Ui.check("Cantidad de espacios entre palabras", r.ignoreEmbedded);
        JCheckBox cs = Ui.check("Mayúsculas y minúsculas", r.ignoreCase), com = Ui.check("Comentarios", r.ignoreComments), str = Ui.check("Cadenas entre comillas", r.ignoreStrings);
        JCheckBox num = Ui.check("Números", r.ignoreNumbers), eol = Ui.check("Tipo de salto de línea", r.ignoreEol), blank = Ui.check("Líneas en blanco", r.ignoreBlankLines);
        JPanel imp = new JPanel(new GridLayout(0, 1, 0, 2));
        for (JCheckBox b : new JCheckBox[] {lead, trail, emb, cs, com, str, num, eol, blank}) imp.add(b);
        JTextArea re = new JTextArea(String.join("\n", r.regexes), 5, 40);
        JTextField cols = new JTextField(r.columns, 20);
        cols.putClientProperty("JTextField.placeholderText", "Ejemplo: 1-6,73-80");
        JSpinner page = spinner(r.pageLength, 0, 10000), head = spinner(r.headerLines, 0, 1000);
        JPanel more = Ui.form(null, new javax.swing.JLabel("Expresiones regulares cuyo texto no importa (una por línea)"), null, new JScrollPane(re), "Columnas que no importan", cols,
                "Líneas por página (0 = salto de página)", page, "Líneas de encabezado por página", head);
        DefaultTableModel m = new DefaultTableModel(new Object[] {"Izquierda", "Derecha", "Regex", "Mayúsculas", "Palabra"}, 0) {
            @Override public Class<?> getColumnClass(int i) { return i > 1 ? Boolean.class : String.class; }
        };
        for (TextRules.Replacement x : r.replacements) m.addRow(new Object[] {x.from(), x.to(), x.regex(), x.matchCase(), x.wholeWord()});
        for (int i = 0; i < 4; i++) m.addRow(new Object[] {"", "", false, true, false});
        JTable t = new JTable(m);
        t.putClientProperty("terminateEditOnFocusLost", true);
        JScrollPane ts = new JScrollPane(t);
        ts.setPreferredSize(new java.awt.Dimension(520, 200));
        JPanel rep = Ui.form(null, new javax.swing.JLabel("Texto de la izquierda que equivale a otro de la derecha"), null, ts);
        JComboBox<String> al = new JComboBox<>(new String[] {"Estándar (menos cambios)", "Por líneas únicas (código movido o muy cambiado)", "Sin alinear (línea con línea)"});
        al.setSelectedIndex(r.alignMode);
        JCheckBox sim = Ui.check("Emparejar líneas parecidas", r.alignSimilar), never = Ui.check("No alinear nunca líneas diferentes entre sí", r.neverAlignDifferences);
        JCheckBox def = Ui.check("Usar también en comparaciones nuevas", false);
        JPanel ali = Ui.form("Método", al, null, sim, null, never);
        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("No importa", Ui.north(imp));
        tabs.addTab("Más exclusiones", more);
        tabs.addTab("Equivalencias", rep);
        tabs.addTab("Alineación", ali);
        while (Ui.dialog(c, "Reglas de comparación", Ui.form(null, tabs, null, def))) {
            TextRules n = new TextRules();
            n.ignoreLeading = lead.isSelected(); n.ignoreTrailing = trail.isSelected(); n.ignoreEmbedded = emb.isSelected(); n.ignoreCase = cs.isSelected();
            n.ignoreComments = com.isSelected(); n.ignoreStrings = str.isSelected(); n.ignoreNumbers = num.isSelected(); n.ignoreEol = eol.isSelected(); n.ignoreBlankLines = blank.isSelected();
            for (String s : re.getText().split("\\n")) if (!s.isBlank()) n.regexes.add(s);
            n.columns = cols.getText().trim();
            n.pageLength = (int) page.getValue();
            n.headerLines = (int) head.getValue();
            List<TextRules.Replacement> l = new ArrayList<>();
            for (int i = 0; i < m.getRowCount(); i++) if (!String.valueOf(m.getValueAt(i, 0)).isEmpty()) l.add(new TextRules.Replacement((String) m.getValueAt(i, 0), (String) m.getValueAt(i, 1), (boolean) m.getValueAt(i, 2), (boolean) m.getValueAt(i, 3), (boolean) m.getValueAt(i, 4)));
            n.replacements = l;
            n.alignMode = al.getSelectedIndex();
            n.alignSimilar = sim.isSelected();
            n.neverAlignDifferences = never.isSelected();
            String err = n.validate();
            if (err != null) { Ui.error(c, "Hay una regla no válida: " + err); continue; }
            if (def.isSelected()) { Settings.put("textRules", n.toMap()); Settings.save(); }
            return n;
        }
        return null;
    }
}
