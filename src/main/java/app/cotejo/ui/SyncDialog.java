package app.cotejo.ui;

import app.cotejo.core.FileOps;
import app.cotejo.core.FolderNode;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.table.DefaultTableModel;

/** Previews a synchronization and lets the user leave out single actions. */
final class SyncDialog {
    private SyncDialog() {}

    static void show(Component c, FolderNode root, Consumer<List<FileOps.Action>> run) {
        JComboBox<String> mode = new JComboBox<>(new String[] {"Actualizar la derecha (copia lo nuevo y lo más reciente)", "Actualizar la izquierda", "Actualizar ambos lados", "Hacer la derecha idéntica a la izquierda (borra lo que sobra)", "Hacer la izquierda idéntica a la derecha (borra lo que sobra)"});
        DefaultTableModel m = new DefaultTableModel(new Object[] {"", "Acción", "Archivo o carpeta"}, 0) {
            @Override public Class<?> getColumnClass(int i) { return i == 0 ? Boolean.class : String.class; }
            @Override public boolean isCellEditable(int r, int i) { return i == 0; }
        };
        JTable t = new JTable(m);
        t.getColumnModel().getColumn(0).setMaxWidth(36);
        t.getColumnModel().getColumn(1).setMaxWidth(180);
        t.getColumnModel().getColumn(1).setPreferredWidth(170);
        JLabel sum = new JLabel();
        List<FileOps.Action> plan = new ArrayList<>();
        Runnable fill = () -> {
            plan.clear();
            plan.addAll(FileOps.plan(root, FileOps.Sync.values()[mode.getSelectedIndex()]));
            m.setRowCount(0);
            int del = 0;
            for (FileOps.Action a : plan) {
                if (a.kind() == FileOps.Kind.DELETE_LEFT || a.kind() == FileOps.Kind.DELETE_RIGHT) del++;
                m.addRow(new Object[] {true, switch (a.kind()) { case COPY_RIGHT -> "Copiar →"; case COPY_LEFT -> "← Copiar"; case DELETE_LEFT -> "Eliminar a la izquierda"; case DELETE_RIGHT -> "Eliminar a la derecha"; }, a.node().relative() + (a.node().dir ? "/" : "")});
            }
            sum.setText(plan.isEmpty() ? "No hay nada que sincronizar en este modo." : Ui.count(plan.size(), "acción, ", "acciones, ") + del + " de eliminación. Los archivos con diferencias sin fecha más reciente no se tocan al actualizar.");
        };
        mode.addActionListener(e -> fill.run());
        fill.run();
        JPanel p = new JPanel(new BorderLayout(0, 8));
        p.add(mode, BorderLayout.NORTH);
        p.add(new JScrollPane(t));
        p.add(sum, BorderLayout.SOUTH);
        p.setPreferredSize(new Dimension(760, 460));
        if (!Ui.dialog(c, "Sincronizar carpetas", p, "Sincronizar", "Cancelar")) return;
        List<FileOps.Action> chosen = new ArrayList<>();
        for (int i = 0; i < plan.size(); i++) if ((boolean) m.getValueAt(i, 0)) chosen.add(plan.get(i));
        if (!chosen.isEmpty()) run.accept(chosen);
    }
}
