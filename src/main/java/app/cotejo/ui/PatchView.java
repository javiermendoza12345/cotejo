package app.cotejo.ui;

import app.cotejo.core.Json;
import app.cotejo.core.Patch;
import app.cotejo.core.TextIO;
import app.cotejo.vfs.VFile;
import app.cotejo.vfs.Vfs;
import java.awt.BorderLayout;
import java.awt.Component;
import java.util.List;
import java.util.Map;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;

/** Shows the files changed by a patch, one at a time, side by side. */
final class PatchView extends View {
    private final TextCompareView text;
    private final JList<Patch.FilePatch> list = new JList<>();
    private final PathBar bar;
    private String path = "";

    PatchView(MainFrame f) {
        super(f);
        text = new TextCompareView(f);
        menus.addAll(text.menus);
        bar = new PathBar("Archivo .patch o .diff", false, this::load);
        list.setCellRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean s, boolean c) {
                Patch.FilePatch p = (Patch.FilePatch) v;
                super.getListCellRendererComponent(l, p.rightName().equals("/dev/null") ? p.leftName() : p.rightName(), i, s, c);
                setBorder(javax.swing.BorderFactory.createEmptyBorder(3, 8, 3, 8));
                return this;
            }
        });
        list.addListSelectionListener(e -> { Patch.FilePatch p = list.getSelectedValue(); if (p != null && !e.getValueIsAdjusting()) text.setTexts(p.leftName(), p.left(), p.rightName(), p.right(), true); });
        JPanel top = new JPanel(new BorderLayout(8, 0));
        top.setBorder(javax.swing.BorderFactory.createEmptyBorder(4, 6, 4, 6));
        top.add(bar);
        top.add(status, BorderLayout.EAST);
        add(top, BorderLayout.NORTH);
        JSplitPane s = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, new JScrollPane(list), text);
        s.setDividerLocation(220);
        add(s);
        Ui.drop(list, l -> load(l.get(0).getPath()));
    }

    private void load(String spec) {
        Ui.bg(this, () -> { VFile f = Vfs.resolve(spec); return Patch.parse(TextIO.decode(f.readAll(), null).text()); }, (List<Patch.FilePatch> l) -> {
            path = spec;
            bar.text(spec);
            list.setListData(l.toArray(new Patch.FilePatch[0]));
            say(l.isEmpty() ? "El archivo no contiene un parche reconocible" : l.size() + (l.size() == 1 ? " archivo" : " archivos"));
            if (!l.isEmpty()) list.setSelectedIndex(0);
            titleChanged();
        });
    }

    @Override String type() { return "patch"; }
    @Override String icon() { return "patch"; }
    @Override String title() { return path.isEmpty() ? "Parche" : FolderView.last(path); }
    @Override Map<String, Object> session() { Map<String, Object> m = base(); m.put("path", path); return m; }
    @Override void restore(Map<String, Object> s) { if (!Json.str(s, "path", "").isBlank()) load(Json.str(s, "path", "")); }
    @Override void settingsChanged() { text.settingsChanged(); }
}
