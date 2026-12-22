package app.cotejo.ui;

import app.cotejo.core.FolderOptions;
import app.cotejo.core.Settings;
import app.cotejo.core.TextRules;
import java.awt.Component;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Date;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;

/** Editor of folder comparison criteria, filters and alignment. */
final class FolderOptionsDialog {
    private FolderOptionsDialog() {}

    private static String date(long t) { return t <= 0 ? "" : new SimpleDateFormat("yyyy-MM-dd").format(new Date(t)); }
    private static long date(String s) throws ParseException { return s.isBlank() ? 0 : new SimpleDateFormat("yyyy-MM-dd").parse(s.trim()).getTime(); }

    static FolderOptions edit(Component c, FolderOptions o) {
        JCheckBox time = Ui.check("Fecha de modificación", o.compareTime), size = Ui.check("Tamaño", o.compareSize), attr = Ui.check("Atributos", o.compareAttributes), cs = Ui.check("Mayúsculas en los nombres", o.compareCase), ver = Ui.check("Versión de ejecutables (.exe, .dll)", o.compareVersion), dst = Ui.check("Ignorar diferencias de una hora (horario de verano)", o.ignoreDst);
        JSpinner tol = RulesDialog.spinner(o.timeTolerance, 0, 86400);
        JComboBox<String> content = new JComboBox<>(new String[] {"No comparar contenido", "CRC", "Byte a byte", "Reglas de texto"});
        content.setSelectedIndex(o.content.ordinal());
        TextRules[] rules = {o.rules};
        JButton rb = new JButton("Reglas de texto…");
        rb.addActionListener(e -> { TextRules n = RulesDialog.edit(rb, rules[0]); if (n != null) rules[0] = n; });
        JTextArea inc = area(o.includeFiles), exc = area(o.excludeFiles), incD = area(o.includeFolders), excD = area(o.excludeFolders), over = new JTextArea(o.overrides, 5, 36);
        JTextField min = new JTextField(o.minSize > 0 ? String.valueOf(o.minSize) : "", 10), max = new JTextField(o.maxSize > 0 ? String.valueOf(o.maxSize) : "", 10), after = new JTextField(date(o.after), 10), before = new JTextField(date(o.before), 10), text = new JTextField(o.containsText, 20), at = new JTextField(o.excludeAttributes, 6);
        for (JTextField f : new JTextField[] {after, before}) f.putClientProperty("JTextField.placeholderText", "aaaa-mm-dd");
        JCheckBox ext = Ui.check("Emparejar archivos con distinta extensión", o.alignExtensions), uni = Ui.check("Igualar nombres con distinta forma Unicode (macOS y Windows)", o.normalizeUnicode), arc = Ui.check("Tratar archivos comprimidos como carpetas", o.archivesAsFolders), flat = Ui.check("Ignorar la estructura de carpetas", o.flatten);
        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Comparación", Ui.form(null, time, "Tolerancia en segundos", tol, null, dst, null, size, null, attr, null, cs, null, ver, "Contenido", content, null, rb));
        tabs.addTab("Nombres", Ui.form("Incluir archivos", new JScrollPane(inc), "Excluir archivos", new JScrollPane(exc), "Incluir carpetas", new JScrollPane(incD), "Excluir carpetas", new JScrollPane(excD), null, new JLabel("Separe con ; o saltos de línea. Con / se compara la ruta relativa: src/*.java")));
        tabs.addTab("Otros filtros", Ui.form("Tamaño mínimo (bytes)", min, "Tamaño máximo (bytes)", max, "Modificados desde", after, "Modificados antes de", before, "Excluir atributos (R, H, S, A)", at, "Solo archivos que contengan", text));
        tabs.addTab("Alineación", Ui.form(null, ext, null, uni, null, arc, null, flat, null, new JLabel("Nombres equivalentes, uno por línea: *.gif => *.png"), null, new JScrollPane(over)));
        JCheckBox def = Ui.check("Usar también en comparaciones nuevas", false);
        while (Ui.dialog(c, "Opciones de la comparación de carpetas", Ui.form(null, tabs, null, def))) {
            FolderOptions n = new FolderOptions();
            try {
                n.minSize = min.getText().isBlank() ? 0 : Long.parseLong(min.getText().trim());
                n.maxSize = max.getText().isBlank() ? 0 : Long.parseLong(max.getText().trim());
                n.after = date(after.getText());
                n.before = date(before.getText());
            } catch (NumberFormatException | ParseException e) { Ui.error(c, "Revise los tamaños (números) y las fechas (aaaa-mm-dd)"); continue; }
            n.compareTime = time.isSelected(); n.compareSize = size.isSelected(); n.compareAttributes = attr.isSelected(); n.compareCase = cs.isSelected(); n.compareVersion = ver.isSelected(); n.ignoreDst = dst.isSelected();
            n.timeTolerance = (int) tol.getValue();
            n.content = FolderOptions.Content.values()[content.getSelectedIndex()];
            n.rules = rules[0];
            n.includeFiles = inc.getText().isBlank() ? "*" : inc.getText().trim(); n.excludeFiles = exc.getText().trim(); n.includeFolders = incD.getText().isBlank() ? "*" : incD.getText().trim(); n.excludeFolders = excD.getText().trim();
            n.excludeAttributes = at.getText().trim(); n.containsText = text.getText(); n.overrides = over.getText().trim();
            n.alignExtensions = ext.isSelected(); n.normalizeUnicode = uni.isSelected(); n.archivesAsFolders = arc.isSelected(); n.flatten = flat.isSelected();
            if (def.isSelected()) { Settings.put("folderOptions", n.toMap()); Settings.save(); }
            return n;
        }
        return null;
    }

    private static JTextArea area(String s) { JTextArea a = new JTextArea(s, 2, 32); a.setLineWrap(true); return a; }
}
