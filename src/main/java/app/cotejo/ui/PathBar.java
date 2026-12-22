package app.cotejo.ui;

import app.cotejo.core.Settings;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.io.File;
import java.util.function.Consumer;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JPanel;
import javax.swing.JTextField;

/** Editable path with history and a browse button. */
final class PathBar extends JPanel {
    private final JComboBox<String> box = new JComboBox<>();
    private final JTextField field;
    private final Consumer<String> open;
    private boolean quiet;

    PathBar(String placeholder, boolean folders, Consumer<String> open, Act... extra) {
        super(new BorderLayout(4, 0));
        this.open = open;
        box.setEditable(true);
        box.setMaximumRowCount(20);
        // Keep the preferred width small so both sides always share the space.
        box.setPrototypeDisplayValue("xxxxxxxxxxxxxxxx");
        field = (JTextField) box.getEditor().getEditorComponent();
        field.putClientProperty("JTextField.placeholderText", placeholder);
        box.getAccessibleContext().setAccessibleName(placeholder);
        field.addActionListener(e -> go());
        box.addPopupMenuListener(new javax.swing.event.PopupMenuListener() {
            private String before;
            @Override public void popupMenuWillBecomeVisible(javax.swing.event.PopupMenuEvent e) {
                before = field.getText();
                quiet = true;
                box.setModel(new DefaultComboBoxModel<>(Settings.strings("history").toArray(new String[0])));
                box.setSelectedItem(before);
                quiet = false;
            }
            @Override public void popupMenuWillBecomeInvisible(javax.swing.event.PopupMenuEvent e) { javax.swing.SwingUtilities.invokeLater(() -> { if (!field.getText().equals(before)) go(); }); }
            @Override public void popupMenuCanceled(javax.swing.event.PopupMenuEvent e) {}
        });
        add(box);
        JPanel b = new JPanel(new FlowLayout(FlowLayout.LEFT, 2, 0));
        JButton br = new JButton(Icons.of("open"));
        br.setToolTipText(folders ? "Elegir carpeta o archivo comprimido" : "Elegir archivo");
        br.getAccessibleContext().setAccessibleName(br.getToolTipText());
        br.putClientProperty("JButton.buttonType", "toolBarButton");
        br.addActionListener(e -> { File f = Ui.chooseOpen(this, folders, text()); if (f != null) { text(f.getPath()); go(); } });
        b.add(br);
        for (Act a : extra) {
            JButton x = new JButton(a);
            x.setHideActionText(true);
            x.putClientProperty("JButton.buttonType", "toolBarButton");
            b.add(x);
        }
        add(b, BorderLayout.EAST);
    }

    private void go() { if (!quiet && !text().isBlank()) { Settings.remember(text()); open.accept(text()); } }
    String text() { return field.getText().trim(); }
    void text(String s) { quiet = true; box.setSelectedItem(s); field.setText(s); field.setCaretPosition(0); field.setToolTipText(s); quiet = false; }
}
