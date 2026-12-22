package app.cotejo.ui;

import app.cotejo.core.TextDoc;
import java.awt.FlowLayout;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.KeyStroke;

/** Find and replace over the active text pane. */
final class FindBar extends JPanel {
    private final JTextField find = new JTextField(20), rep = new JTextField(16);
    private final JCheckBox cs = Ui.check("Mayúsculas", false), word = Ui.check("Palabra", false), re = Ui.check("Regex", false);
    private final JLabel info = new JLabel();
    private final Supplier<CodePane> target;

    FindBar(Supplier<CodePane> target) {
        super(new FlowLayout(FlowLayout.LEFT, 6, 4));
        this.target = target;
        setVisible(false);
        find.putClientProperty("JTextField.placeholderText", "Buscar");
        rep.putClientProperty("JTextField.placeholderText", "Reemplazar por");
        add(find);
        button("prev", "Anterior (Mayús+F3)", () -> next(false));
        button("next", "Siguiente (F3)", () -> next(true));
        add(cs);
        add(word);
        add(re);
        add(rep);
        text("Reemplazar", this::replace);
        text("Todo", this::replaceAll);
        add(info);
        text("Cerrar", this::close);
        find.addActionListener(e -> next(true));
        registerKeyboardAction(e -> close(), KeyStroke.getKeyStroke("ESCAPE"), WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
    }

    private void button(String icon, String tip, Runnable r) { JButton b = new JButton(Icons.of(icon)); b.setToolTipText(tip); b.getAccessibleContext().setAccessibleName(tip); b.addActionListener(e -> r.run()); add(b); }
    private void text(String t, Runnable r) { JButton b = new JButton(t); b.addActionListener(e -> r.run()); add(b); }

    void open() {
        CodePane p = target.get();
        if (p.hasSelection() && p.selection()[0] == p.selection()[2]) find.setText(p.selectedText());
        setVisible(true);
        revalidate();
        find.requestFocusInWindow();
        find.selectAll();
    }

    private void close() { target.get().highlight = null; setVisible(false); target.get().repaint(); target.get().requestFocusInWindow(); }

    private Pattern pattern() {
        if (find.getText().isEmpty()) return null;
        String p = re.isSelected() ? find.getText() : Pattern.quote(find.getText());
        if (word.isSelected()) p = "(?<![\\p{L}\\p{N}_])(?:" + p + ")(?![\\p{L}\\p{N}_])";
        try { return Pattern.compile(p, cs.isSelected() ? 0 : Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE); }
        catch (PatternSyntaxException e) { info.setText("Expresión no válida: " + e.getDescription()); return null; }
    }

    void next(boolean forward) {
        Pattern p = pattern();
        if (p == null) { if (!isVisible()) open(); return; }
        CodePane c = target.get();
        TextDoc d = c.document();
        c.highlight = isVisible() ? p : null;
        int[] s = c.selection();
        int n = d.size(), l = forward ? s[2] : s[0], from = forward ? s[3] : s[1];
        for (int k = 0; k <= n; k++) {
            int i = Math.floorMod(forward ? l + k : l - k, n);
            Matcher m = p.matcher(d.line(i));
            int a = -1, b = -1;
            while (m.find()) {
                if (m.end() == m.start()) { if (m.end() >= d.line(i).length() || !m.find(m.end() + 1)) break; }
                if (forward) { if (k > 0 || m.start() >= from) { a = m.start(); b = m.end(); break; } }
                else if (k > 0 || m.end() <= from) { a = m.start(); b = m.end(); }
            }
            if (a >= 0) {
                boolean wrapped = forward ? l + k >= n : l - k < 0;
                info.setText(wrapped ? "La búsqueda continuó desde el otro extremo" : "");
                c.select(i, a, i, b);
                c.reveal(true);
                return;
            }
        }
        info.setText("Sin resultados");
        c.repaint();
    }

    private String replacement(Matcher m) { StringBuilder b = new StringBuilder(); m.appendReplacement(b, re.isSelected() ? rep.getText() : Matcher.quoteReplacement(rep.getText())); return b.toString(); }

    private void replace() {
        CodePane c = target.get();
        Pattern p = pattern();
        if (p == null || !c.editable) return;
        if (c.hasSelection()) {
            Matcher m = p.matcher(c.selectedText());
            if (m.matches() && m.reset().find()) try { c.insert(replacement(m)); } catch (RuntimeException e) { info.setText("Reemplazo no válido"); return; }
        }
        next(true);
    }

    private void replaceAll() {
        CodePane c = target.get();
        Pattern p = pattern();
        if (p == null || !c.editable) return;
        TextDoc d = c.document();
        int count = 0;
        d.beginGroup();
        try {
            for (int i = d.size() - 1; i >= 0; i--) {
                Matcher m = p.matcher(d.line(i));
                int k = 0;
                while (m.find()) k++;
                if (k == 0) continue;
                count += k;
                String now = m.replaceAll(re.isSelected() ? rep.getText() : Matcher.quoteReplacement(rep.getText()));
                d.replace(i, 0, i, d.line(i).length(), now);
            }
        } catch (RuntimeException e) {
            info.setText("Reemplazo no válido");
            return;
        } finally { d.endGroup(); }
        info.setText(count + " reemplazos");
    }
}
