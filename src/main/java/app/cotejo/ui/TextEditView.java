package app.cotejo.ui;

import app.cotejo.core.Json;
import java.awt.BorderLayout;
import java.util.Map;

/** Standalone text editor. */
final class TextEditView extends View {
    private final TextSide side = new TextSide();
    private final FindBar find = new FindBar(() -> side.pane);

    TextEditView(MainFrame f) {
        super(f);
        Act save = act("file.save", "Guardar", "save", "ctrl S", () -> { side.save(this, false); titleChanged(); }), saveAs = act("text.saveAs", "Guardar como…", null, "ctrl shift S", () -> { side.save(this, true); titleChanged(); });
        Act reload = act("view.reload", "Volver a cargar", "reload", "F5", () -> { if (side.file != null) load(side.file.path()); });
        Act undo = act("edit.undo", "Deshacer", "undo", null, () -> side.pane.undo()), redo = act("edit.redo", "Rehacer", "redo", null, () -> side.pane.redo());
        Act fi = act("edit.find", "Buscar y reemplazar", "find", "ctrl F", find::open), fn = act("edit.findNext", "Buscar siguiente", null, "F3", () -> find.next(true)), fp = act("edit.findPrev", "Buscar anterior", null, "shift F3", () -> find.next(false));
        menu("Archivo de texto", save, saveAs, reload);
        menu("Edición", undo, redo, null, fi, fn, fp);
        side.bar = new PathBar("Archivo", false, this::load);
        CodePane.Rows r = new CodePane.Rows() {
            @Override public int count() { return side.doc.size(); }
            @Override public int line(int i) { return i < side.doc.size() ? i : -1; }
            @Override public byte kind(int i) { return 0; }
        };
        side.gutter = new Gutter(side.pane, r, true);
        side.scroll.setRowHeaderView(side.gutter);
        side.pane.onCaret = side::updateInfo;
        javax.swing.JPanel top = new javax.swing.JPanel(new BorderLayout());
        top.add(toolbar(save, reload, null, undo, redo, null, fi, "", status), BorderLayout.NORTH);
        top.add(find, BorderLayout.SOUTH);
        add(top, BorderLayout.NORTH);
        add(side.panel(l -> load(l.get(0).getPath())));
        listen();
    }

    void load(String spec) {
        if (side.doc.isDirty() && !Ui.confirm(this, "Hay cambios sin guardar en " + side.name() + ".", "Descartar cambios")) return;
        Ui.bg(this, () -> side.read(spec), d -> { side.set(d); listen(); titleChanged(); });
    }

    private void listen() {
        side.doc.addListener((s, o, n) -> { side.pane.rescan(); side.pane.setLayoutModel(CodePane.Layout.all(side.doc.size())); side.gutter.revalidate(); side.gutter.repaint(); side.updateInfo(); titleChanged(); });
        side.gutter.revalidate();
    }

    @Override String type() { return "edit"; }
    @Override String icon() { return "edit"; }
    @Override String title() { return side.name().isEmpty() ? "Editor de texto" : side.name(); }
    @Override Map<String, Object> session() { Map<String, Object> m = base(); m.put("left", side.path()); return m; }
    @Override void restore(Map<String, Object> s) { if (!Json.str(s, "left", "").isBlank()) load(Json.str(s, "left", "")); }
    @Override boolean dirty() { return side.doc.isDirty(); }
    @Override boolean saveAll() { return side.save(this, false); }
    @Override void settingsChanged() { side.pane.updateFont(); side.pane.rescan(); }

}
