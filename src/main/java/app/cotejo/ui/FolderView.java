package app.cotejo.ui;

import app.cotejo.core.FileOps;
import app.cotejo.core.FolderCompare;
import app.cotejo.core.FolderNode;
import app.cotejo.core.FolderNode.Status;
import app.cotejo.core.FolderOptions;
import app.cotejo.core.Grammar;
import app.cotejo.core.Json;
import app.cotejo.core.Report;
import app.cotejo.core.Settings;
import app.cotejo.core.Task;
import app.cotejo.core.TextIO;
import app.cotejo.core.TextRules;
import app.cotejo.vfs.SnapshotFs;
import app.cotejo.vfs.VFile;
import app.cotejo.vfs.Vfs;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Desktop;
import java.awt.Graphics;
import java.awt.GridLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.Timer;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableCellRenderer;

/** Side-by-side folder comparison and file manager. */
final class FolderView extends View {
    private static final int L_NAME = 0, L_SIZE = 1, L_TIME = 2, STATE = 3, R_NAME = 4, R_SIZE = 5, R_TIME = 6;
    private static final String[] HEAD = {"Nombre", "Tamaño", "Modificado", "", "Nombre", "Tamaño", "Modificado"};

    private final PathBar lbar, rbar;
    private String lpath = "", rpath = "";
    private FolderOptions opt = Settings.folderOptions();
    private FolderCompare cmp;
    private List<FolderNode> rows = List.of();
    private final Model model = new Model();
    private final JTable table = new JTable(model);
    private final Timer refresh = new Timer(300, e -> rebuild());
    private final JLabel info = new JLabel(" ");
    private final JTextField filter = new JTextField(14);
    private Act all, diffs, same, orphans, newerL, newerR;
    private boolean leftSide = true, desc;
    private int sort = L_NAME;
    /** Paths marked as ignored by the user; they survive a new comparison. */
    private final Set<String> ignored = new HashSet<>();
    private Set<String> expanded = new HashSet<>();

    FolderView(MainFrame f) {
        super(f);
        actions();
        lbar = new PathBar("Carpeta izquierda", true, p -> { lpath = p; start(); });
        rbar = new PathBar("Carpeta derecha", true, p -> { rpath = p; start(); });
        JPanel paths = new JPanel(new GridLayout(1, 2, 8, 0));
        paths.setBorder(javax.swing.BorderFactory.createEmptyBorder(4, 6, 4, 6));
        paths.add(lbar);
        paths.add(rbar);
        filter.putClientProperty("JTextField.placeholderText", "Filtro: *.java;*.xml");
        filter.setText(opt.includeFiles.equals("*") ? "" : opt.includeFiles);
        filter.setMaximumSize(filter.getPreferredSize());
        filter.addActionListener(e -> { opt.includeFiles = filter.getText().isBlank() ? "*" : filter.getText().trim(); start(); });
        JPanel north = new JPanel(new BorderLayout());
        north.add(toolbar(acts.get("view.reload"), acts.get("folder.stop"), acts.get("view.swap"), null, acts.get("nav.prev"), acts.get("nav.next"), null, acts.get("copy.left"), acts.get("copy.right"), acts.get("folder.sync"), null, all, diffs, same, orphans, null,
                acts.get("folder.expandAll"), acts.get("folder.collapseAll"), null, acts.get("folder.contents"), acts.get("text.rules"), acts.get("view.report"), null, new JLabel(Icons.of("filter")), filter, "", status), BorderLayout.NORTH);
        north.add(paths, BorderLayout.SOUTH);
        add(north, BorderLayout.NORTH);
        setupTable();
        add(new JScrollPane(table));
        info.setBorder(javax.swing.BorderFactory.createEmptyBorder(4, 8, 4, 8));
        add(info, BorderLayout.SOUTH);
        say("Elija dos carpetas para comparar");
    }

    private void actions() {
        Act open = act("folder.open", "Abrir comparación", "text", null, this::openSelected), quick = act("folder.quick", "Comparar contenido…", "same", null, this::compareContents);
        act("folder.contents", "Comparar contenido de la selección…", "hex", null, this::compareContents);
        Act reload = act("view.reload", "Actualizar", "reload", "F5", this::start), stop = act("folder.stop", "Detener", "stop", null, () -> { if (cmp != null) cmp.cancel(); });
        Act swap = act("view.swap", "Intercambiar lados", "swap", null, () -> { String t = lpath; load(rpath, t); });
        Act next = act("nav.next", "Diferencia siguiente", "next", "F8", () -> go(1)), prev = act("nav.prev", "Diferencia anterior", "prev", "F7", () -> go(-1));
        Act cr = act("copy.right", "Copiar a la derecha", "right", "ctrl R", () -> copy(true)), cl = act("copy.left", "Copiar a la izquierda", "left", "ctrl L", () -> copy(false));
        Act mr = act("folder.moveRight", "Mover a la derecha", null, null, () -> move(true)), ml = act("folder.moveLeft", "Mover a la izquierda", null, null, () -> move(false));
        Act cto = act("folder.copyTo", "Copiar a otra carpeta…", null, null, this::copyTo);
        Act del = act("folder.delete", "Eliminar…", "delete", "DELETE", this::delete), ren = act("folder.rename", "Renombrar…", null, "F2", this::rename);
        Act nf = act("folder.new", "Nueva carpeta…", null, "F6", this::newFolder), attr = act("folder.attributes", "Atributos…", null, null, this::attributes), touch = act("folder.touch", "Cambiar fecha…", null, null, this::touch);
        Act exc = act("folder.exclude", "Excluir por nombre", null, null, this::exclude), ign = act("folder.ignore", "Ignorar o dejar de ignorar", null, null, this::ignore);
        Act al = act("folder.align", "Alinear los dos archivos seleccionados…", null, null, this::alignSelected);
        Act sync = act("folder.sync", "Sincronizar carpetas…", "sync", null, this::sync), rules = act("text.rules", "Criterios, filtros y alineación…", "rules", null, this::options);
        Act snap = act("folder.snapshot", "Guardar instantánea del lado activo…", null, null, this::snapshot), rep = act("view.report", "Informe…", "report", null, this::report);
        Act print = act("view.print", "Imprimir…", null, "ctrl P", () -> { if (cmp != null) Printer.print(this, Report.folder(cmp.root, lpath, rpath, !all.on(), null)); });
        Act ea = act("folder.expandAll", "Expandir todo", "expand", null, () -> { if (cmp != null) { expand(cmp.root, true); rebuild(); } }), ca = act("folder.collapseAll", "Contraer todo", "collapse", null, () -> { if (cmp != null) { expand(cmp.root, false); cmp.root.expanded = true; rebuild(); } });
        Act up = act("folder.up", "Subir un nivel en ambos lados", "up", "alt UP", this::up), reveal = act("folder.reveal", "Mostrar en el explorador", null, null, this::reveal), base = act("folder.base", "Usar como carpetas de la comparación", null, null, this::setBase);
        Act cp = act("folder.copyPath", "Copiar ruta", null, "ctrl shift C", () -> { StringBuilder b = new StringBuilder(); for (FolderNode n : selected()) if (n.side(leftSide) != null) b.append(b.length() > 0 ? "\n" : "").append(n.side(leftSide).path()); Ui.clipboard(b.toString()); });
        Act selD = act("folder.selectDiffs", "Seleccionar archivos diferentes", null, null, () -> select(n -> !n.dir && n.status.different() && n.left != null && n.right != null)), selNL = act("folder.selectNewerL", "Seleccionar más nuevos a la izquierda", null, null, () -> select(n -> !n.dir && n.status == Status.LEFT_NEWER));
        Act selNR = act("folder.selectNewerR", "Seleccionar más nuevos a la derecha", null, null, () -> select(n -> !n.dir && n.status == Status.RIGHT_NEWER)), selO = act("folder.selectOrphans", "Seleccionar sin pareja", null, null, () -> select(n -> n.left == null || n.right == null));
        all = toggle("show.all", "Mostrar todo", "all", null, true, this::rebuild);
        diffs = toggle("show.diffs", "Mostrar diferencias", "diffs", null, false, this::rebuild);
        same = toggle("show.same", "Mostrar iguales", "same", null, false, this::rebuild);
        orphans = toggle("show.orphans", "Mostrar sin pareja", "context", null, false, this::rebuild);
        newerL = toggle("show.newerL", "Mostrar más nuevos a la izquierda", null, null, false, this::rebuild);
        newerR = toggle("show.newerR", "Mostrar más nuevos a la derecha", null, null, false, this::rebuild);
        exclusive(all, diffs, same, orphans, newerL, newerR);
        Act flat = toggle("folder.flatten", "Ignorar la estructura de carpetas", null, null, opt.flatten, () -> {});
        flat.addPropertyChangeListener(e -> { if (opt.flatten != flat.on()) { opt.flatten = flat.on(); start(); } });
        JMenu as = new JMenu("Abrir como"), with = new JMenu("Abrir con");
        for (String[] t : new String[][] {{"text", "Texto"}, {"table", "Tabla"}, {"hex", "Binario"}, {"picture", "Imagen"}, {"version", "Versión de ejecutable"}, {"media", "Etiquetas multimedia"}, {"registry", "Registro"}}) { JMenuItem i = new JMenuItem(t[1]); i.addActionListener(e -> { for (FolderNode n : files()) frame.openFiles(n.left, n.right, t[0]); }); as.add(i); }
        with.addMenuListener(new javax.swing.event.MenuListener() {
            @Override public void menuSelected(javax.swing.event.MenuEvent e) {
                with.removeAll();
                for (Map<String, Object> t : Settings.maps("tools")) { JMenuItem i = new JMenuItem(Json.str(t, "name", "")); i.addActionListener(x -> { for (FolderNode n : files()) Tools.external(FolderView.this, Json.str(t, "command", ""), n.left, n.right); }); with.add(i); }
                JMenuItem i = new JMenuItem("Programa predeterminado");
                i.addActionListener(x -> { for (FolderNode n : files()) if (n.side(leftSide) != null) Ui.bg(FolderView.this, () -> { Desktop.getDesktop().open(Vfs.toLocal(n.side(leftSide))); return null; }, y -> {}); });
                with.add(i);
            }
            @Override public void menuDeselected(javax.swing.event.MenuEvent e) {}
            @Override public void menuCanceled(javax.swing.event.MenuEvent e) {}
        });
        menu("Archivos", open, quick, null, cr, cl, mr, ml, cto, null, del, ren, nf, attr, touch, null, cp, reveal);
        menu("Comparar", reload, stop, swap, up, base, null, next, prev, null, sync, null, al, ign, exc, null, rules, flat);
        menu("Seleccionar", selD, selNL, selNR, selO);
        menu("Ver", all, diffs, same, orphans, newerL, newerR, null, ea, ca, null, rep, print, snap);
        table.setComponentPopupMenu(null);
        popup = popup(open, as, with, quick, null, cr, cl, mr, ml, cto, null, del, ren, attr, touch, null, base, ign, exc, al, null, cp, reveal);
    }

    private javax.swing.JPopupMenu popup;

    private void setupTable() {
        table.setAutoResizeMode(JTable.AUTO_RESIZE_ALL_COLUMNS);
        table.setRowHeight(24);
        table.setFillsViewportHeight(true);
        table.setDefaultRenderer(Object.class, new Cell());
        int[] w = {320, 80, 130, 40, 320, 80, 130};
        for (int i = 0; i < w.length; i++) table.getColumnModel().getColumn(i).setPreferredWidth(w[i]);
        table.getColumnModel().getColumn(STATE).setMaxWidth(44);
        table.getTableHeader().setReorderingAllowed(false);
        table.getTableHeader().addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { int c = table.columnAtPoint(e.getPoint()); if (c == STATE) return; if (sort == c) desc = !desc; else { sort = c; desc = false; } rebuild(); }
        });
        table.addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {
                int r = table.rowAtPoint(e.getPoint()), c = table.columnAtPoint(e.getPoint());
                if (c >= 0 && c != STATE) leftSide = c < STATE;
                if (r < 0) return;
                if (e.isPopupTrigger() || javax.swing.SwingUtilities.isRightMouseButton(e)) { if (!table.isRowSelected(r)) table.setRowSelectionInterval(r, r); }
                FolderNode n = rows.get(r);
                if ((c == L_NAME || c == R_NAME) && n.dir && javax.swing.SwingUtilities.isLeftMouseButton(e)) {
                    int x = e.getX() - table.getCellRect(r, c, false).x, at = 4 + n.depth() * 16;
                    if (x >= at && x < at + 16) { n.expanded = !n.expanded; rebuild(); return; }
                }
                if (e.isPopupTrigger()) popup.show(table, e.getX(), e.getY());
                table.repaint();
            }
            @Override public void mouseReleased(MouseEvent e) { if (e.isPopupTrigger()) popup.show(table, e.getX(), e.getY()); }
            @Override public void mouseClicked(MouseEvent e) { if (e.getClickCount() == 2 && javax.swing.SwingUtilities.isLeftMouseButton(e)) openSelected(); }
        });
        key("ENTER", this::openSelected);
        key("RIGHT", () -> toggleSelected(true));
        key("LEFT", () -> toggleSelected(false));
        key("TAB", () -> { leftSide = !leftSide; table.repaint(); });
        table.getSelectionModel().addListSelectionListener(e -> { if (!e.getValueIsAdjusting()) selectionInfo(); });
        Ui.drop(table, f -> {
            if (f.size() >= 2) load(f.get(0).getPath(), f.get(1).getPath());
            else { java.awt.Point p = table.getMousePosition(); boolean l = p == null || p.x < table.getWidth() / 2; if (l) load(f.get(0).getPath(), rpath); else load(lpath, f.get(0).getPath()); }
        });
    }

    private void key(String k, Runnable r) {
        table.getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(k), "cotejo." + k);
        table.getActionMap().put("cotejo." + k, new javax.swing.AbstractAction() { @Override public void actionPerformed(java.awt.event.ActionEvent e) { r.run(); } });
    }

    private void toggleSelected(boolean open) { for (FolderNode n : selected()) if (n.dir) n.expanded = open; rebuild(); }

    // --- comparison ---

    void load(String l, String r) { lpath = l; rpath = r; lbar.text(l); rbar.text(r); start(); }

    private void start() {
        titleChanged();
        if (lpath.isBlank() || rpath.isBlank()) return;
        if (cmp != null) { cmp.cancel(); expanded = new HashSet<>(); remember(cmp.root); }
        String l = lpath, r = rpath;
        FolderOptions o = opt.copy();
        say("Conectando…");
        Ui.bg(this, () -> new FolderCompare(Vfs.resolveFolder(l), Vfs.resolveFolder(r), o, Settings.grammars), c -> {
            if (!l.equals(lpath) || !r.equals(rpath)) return;
            cmp = c;
            refresh.start();
            c.start(() -> javax.swing.SwingUtilities.invokeLater(() -> { if (cmp == c) finished(); }));
        });
    }

    private void remember(FolderNode n) { if (n.expanded && n.parent != null) expanded.add(n.relative()); for (FolderNode c : n.children) remember(c); }

    private void finished() {
        refresh.stop();
        restoreState(cmp.root);
        cmp.root.aggregate();
        rebuild();
        if (cmp.root.error != null) { say("Error"); Ui.error(this, cmp.root.error); return; }
        int[] c = new int[4];
        count(cmp.root, c);
        say(cmp.cancelled() ? "Detenido" : c[1] + c[2] + c[3] == 0 ? "Carpetas iguales" : Ui.count(c[1], "diferente", "diferentes") + ", " + (c[2] + c[3]) + " sin pareja");
        info.setText(Ui.count(c[0], "igual", "iguales") + "   " + Ui.count(c[1], "diferente", "diferentes") + String.format("   %,d solo a la izquierda   %,d solo a la derecha%s", c[2], c[3], opt.filtering() ? "   (hay filtros activos)" : ""));
    }

    private void restoreState(FolderNode n) {
        for (FolderNode c : n.children) {
            String r = c.relative();
            if (expanded.contains(r)) c.expanded = true;
            c.ignored = ignored.contains(r);
            restoreState(c);
        }
    }

    private static void count(FolderNode n, int[] c) {
        for (FolderNode x : n.children) {
            if (x.dir) { count(x, c); continue; }
            switch (x.status) { case SAME, SIMILAR -> c[0]++; case LEFT -> c[2]++; case RIGHT -> c[3]++; case PENDING -> { } default -> c[1]++; }
        }
    }

    private boolean shown(FolderNode n) {
        if (all.on()) return true;
        if (n.dir) {
            for (FolderNode c : n.children) if (shown(c)) return true;
            return n.children.isEmpty() && (same.on() ? n.status == Status.SAME : (diffs.on() || orphans.on()) && (n.left == null || n.right == null));
        }
        Status s = n.status;
        return s == Status.PENDING || diffs.on() && s.different() && !n.ignored || same.on() && !s.different() || orphans.on() && (s == Status.LEFT || s == Status.RIGHT) || newerL.on() && s == Status.LEFT_NEWER || newerR.on() && s == Status.RIGHT_NEWER;
    }

    private void rebuild() {
        if (cmp == null) return;
        Set<FolderNode> sel = new HashSet<>(selected());
        List<FolderNode> l = new ArrayList<>();
        flatten(cmp.root, l);
        rows = l;
        model.fireTableDataChanged();
        table.getSelectionModel().setValueIsAdjusting(true);
        for (int i = 0; i < l.size(); i++) if (sel.contains(l.get(i))) table.addRowSelectionInterval(i, i);
        table.getSelectionModel().setValueIsAdjusting(false);
        if (refresh.isRunning()) say(String.format("Comparando… %,d archivos", cmp.files.get()));
    }

    private void flatten(FolderNode n, List<FolderNode> out) {
        List<FolderNode> c = new ArrayList<>(n.children);
        if (sort != L_NAME || desc) {
            boolean l = sort < STATE;
            Comparator<FolderNode> k = switch (sort) {
                case L_SIZE, R_SIZE -> Comparator.comparingLong(x -> x.side(l) == null ? -1 : x.side(l).size());
                case L_TIME, R_TIME -> Comparator.comparingLong(x -> x.side(l) == null ? -1 : x.side(l).modified());
                default -> Comparator.comparing(x -> x.name, String.CASE_INSENSITIVE_ORDER);
            };
            c.sort(Comparator.comparing((FolderNode x) -> !x.dir).thenComparing(desc ? k.reversed() : k));
        }
        for (FolderNode x : c) { if (!shown(x)) continue; out.add(x); if (x.dir && x.expanded) flatten(x, out); }
    }

    private static void expand(FolderNode n, boolean on) { if (n.dir) n.expanded = on; for (FolderNode c : n.children) expand(c, on); }

    private void go(int d) {
        if (cmp == null) return;
        // Look inside collapsed folders too.
        for (FolderNode n : new ArrayList<>(rows)) if (n.dir && n.status.different() && n.left != null && n.right != null && !n.expanded && rows.indexOf(n) == table.getSelectedRow()) { expandDiffs(n); rebuild(); }
        int i = table.getSelectedRow();
        for (int k = i < 0 ? (d > 0 ? 0 : rows.size() - 1) : i + d; k >= 0 && k < rows.size(); k += d) {
            FolderNode n = rows.get(k);
            if (n.status.different() && !n.ignored && (!n.dir || !n.expanded)) { table.setRowSelectionInterval(k, k); table.scrollRectToVisible(table.getCellRect(k, 0, true)); return; }
        }
        say("No hay más diferencias en esa dirección");
    }

    private static void expandDiffs(FolderNode n) { n.expanded = true; for (FolderNode c : n.children) if (c.dir && c.status.different() && c.left != null && c.right != null) expandDiffs(c); }

    private void select(java.util.function.Predicate<FolderNode> p) {
        if (cmp == null) return;
        expand(cmp.root, true);
        rebuild();
        table.clearSelection();
        for (int i = 0; i < rows.size(); i++) if (p.test(rows.get(i))) table.addRowSelectionInterval(i, i);
        table.requestFocusInWindow();
    }

    private List<FolderNode> selected() { List<FolderNode> r = new ArrayList<>(); for (int i : table.getSelectedRows()) if (i < rows.size()) r.add(rows.get(i)); return r; }

    /** Selection without nodes whose folder is also selected. */
    private List<FolderNode> roots() {
        Set<FolderNode> s = new LinkedHashSet<>(selected());
        List<FolderNode> r = new ArrayList<>();
        outer:
        for (FolderNode n : s) { for (FolderNode p = n.parent; p != null; p = p.parent) if (s.contains(p)) continue outer; r.add(n); }
        return r;
    }

    private List<FolderNode> files() { List<FolderNode> r = selected(); r.removeIf(n -> n.dir); return r.size() > 10 ? r.subList(0, 10) : r; }

    private void selectionInfo() {
        List<FolderNode> s = roots();
        if (s.isEmpty()) return;
        long a = 0, b = 0;
        for (FolderNode n : s) { a += n.totalSize(true); b += n.totalSize(false); }
        FolderNode n = s.get(0);
        info.setText(s.size() == 1 ? n.relative() + "   " + Report.label(n) + (n.error == null ? "" : ": " + n.error) + (n.contentChecked ? "   (contenido comprobado)" : "") + (n.dir ? String.format("   %,d / %,d bytes", a, b) : "")
                : String.format("%d seleccionados   izquierda %,d bytes   derecha %,d bytes", s.size(), a, b));
    }

    // --- operations ---

    private boolean busy() { if (cmp == null || refresh.isRunning()) { say("Espere a que termine la comparación"); return true; } return false; }

    /** Queues an operation and compares again when it finishes. */
    private void run(String title, List<FolderNode> nodes, Task.Body b) {
        FolderCompare c = cmp;
        Task t = new Task(title, x -> { try { b.run(x); } finally { Set<VFile> d = new LinkedHashSet<>(); for (FolderNode n : nodes) d.addAll(FileOps.containers(n)); FileOps.flush(d); } });
        t.finished = () -> javax.swing.SwingUtilities.invokeLater(() -> { if (cmp == c) start(); });
        frame.tasks.add(t);
    }

    private static int count(List<FolderNode> l, boolean left) { int n = 0; for (FolderNode x : l) { if (x.side(left) == null) continue; n += x.dir && !x.archive(left) ? count(x.children, left) : 1; } return n; }

    private int overwrites(List<FolderNode> l, boolean toRight) { int n = 0; for (FolderNode x : l) { if (x.left == null || x.right == null) continue; n += x.dir ? overwrites(x.children, toRight) : 1; } return n; }

    private void copy(boolean toRight) {
        if (busy()) return;
        List<FolderNode> s = roots();
        s.removeIf(n -> n.side(toRight) == null);
        if (s.isEmpty()) { say("No hay nada que copiar desde ese lado"); return; }
        int n = count(s, toRight), o = overwrites(s, toRight);
        if (!Ui.confirm(this, "Copiar " + n + " archivos a la " + (toRight ? "derecha" : "izquierda") + ".\n" + (o > 0 ? o + " ya existen en el destino y se reemplazarán." : "Ninguno existe todavía en el destino."), "Copiar")) return;
        run("Copiar a la " + (toRight ? "derecha" : "izquierda"), s, t -> { for (FolderNode x : s) FileOps.copy(x, toRight, t); });
    }

    private void move(boolean toRight) {
        if (busy()) return;
        List<FolderNode> s = roots();
        s.removeIf(n -> n.side(toRight) == null);
        if (s.isEmpty() || !Ui.confirm(this, "Mover " + count(s, toRight) + " archivos a la " + (toRight ? "derecha" : "izquierda") + ". Se reemplazarán " + overwrites(s, toRight) + " existentes.", "Mover")) return;
        run("Mover", s, t -> { for (FolderNode x : s) { int e = t.errors; FileOps.copy(x, toRight, t); if (t.errors == e) FileOps.delete(x, toRight, t); } });
    }

    private void copyTo() {
        if (busy()) return;
        List<FolderNode> s = roots();
        boolean l = leftSide;
        s.removeIf(n -> n.side(l) == null);
        if (s.isEmpty()) return;
        PathBar p = new PathBar("Carpeta de destino", true, x -> {});
        p.setPreferredSize(new java.awt.Dimension(480, 30));
        JCheckBox keep = Ui.check("Conservar la estructura de carpetas", true);
        if (!Ui.dialog(this, "Copiar " + count(s, l) + " archivos", Ui.form("Destino", p, null, keep)) || p.text().isBlank()) return;
        String to = p.text();
        run("Copiar a " + to, s, t -> { VFile d = Vfs.resolveFolder(to); d.mkdir(); d = Vfs.resolveFolder(to); for (FolderNode x : s) FileOps.copyTo(x, l, d, keep.isSelected(), t); d.flush(); });
    }

    private void delete() {
        if (busy()) return;
        List<FolderNode> s = roots();
        if (s.isEmpty()) return;
        JComboBox<String> side = new JComboBox<>(new String[] {"Izquierda (" + count(s, true) + " archivos)", "Derecha (" + count(s, false) + " archivos)", "Ambos lados"});
        side.setSelectedIndex(leftSide && s.stream().anyMatch(n -> n.left != null) || s.stream().noneMatch(n -> n.right != null) ? 0 : 1);
        boolean trash = Settings.bool("useTrash", true);
        JLabel w = new JLabel(trash ? "Los archivos locales irán a la papelera; los remotos o comprimidos se borran definitivamente." : "Se borrarán definitivamente.");
        if (!Ui.dialog(this, "Eliminar", Ui.form("Eliminar en", side, null, w))) return;
        int k = side.getSelectedIndex();
        run("Eliminar", s, t -> { for (FolderNode x : s) { if (k != 1) FileOps.delete(x, true, t); if (k != 0) FileOps.delete(x, false, t); } });
    }

    private void rename() {
        if (busy() || selected().size() != 1) return;
        FolderNode n = selected().get(0);
        JTextField f = new JTextField(n.side(leftSide) != null ? n.side(leftSide).name() : n.name, 30);
        JCheckBox both = Ui.check("Renombrar en ambos lados", n.left != null && n.right != null);
        both.setEnabled(n.left != null && n.right != null);
        if (!Ui.dialog(this, "Renombrar", Ui.form("Nombre nuevo", f, null, both)) || f.getText().isBlank()) return;
        String to = f.getText().trim();
        boolean l = leftSide;
        run("Renombrar", List.of(n), t -> { for (boolean x : new boolean[] {true, false}) if ((both.isSelected() || x == l) && n.side(x) != null) { n.side(x).rename(to); t.ok(n.relative() + " → " + to); } });
    }

    private void newFolder() {
        if (busy()) return;
        FolderNode at = selected().isEmpty() ? cmp.root : selected().get(0).dir ? selected().get(0) : selected().get(0).parent;
        JTextField f = new JTextField(24);
        JComboBox<String> side = new JComboBox<>(new String[] {"Izquierda", "Derecha", "Ambos lados"});
        side.setSelectedIndex(leftSide ? 0 : 1);
        if (!Ui.dialog(this, "Nueva carpeta en " + (at.parent == null ? "la raíz" : at.relative()), Ui.form("Nombre", f, "Crear en", side)) || f.getText().isBlank()) return;
        int k = side.getSelectedIndex();
        run("Nueva carpeta", List.of(at), t -> { if (k != 1) FileOps.ensureDir(at, true).child(f.getText().trim()).mkdir(); if (k != 0) FileOps.ensureDir(at, false).child(f.getText().trim()).mkdir(); t.ok(f.getText()); });
    }

    private void each(FolderNode n, java.util.function.Consumer<FolderNode> c) { if (!n.dir) c.accept(n); for (FolderNode x : n.children) each(x, c); }

    private void attributes() {
        if (busy()) return;
        List<FolderNode> s = roots();
        boolean l = leftSide;
        if (s.isEmpty()) return;
        String now = s.get(0).side(l) == null ? "" : s.get(0).side(l).attributes();
        List<FolderNode> f = new ArrayList<>();
        for (FolderNode n : s) each(n, f::add);
        JTextField t = new JTextField(now, 12);
        if (!Ui.dialog(this, "Atributos en la " + (l ? "izquierda" : "derecha"), Ui.form(app.cotejo.vfs.LocalFile.WINDOWS ? "Letras: R solo lectura, H oculto, S sistema, A archivo" : "Permisos, por ejemplo rw-r--r--", t))) return;
        String a = t.getText().trim();
        run("Atributos", s, x -> { for (FolderNode n : f) if (n.side(l) != null) { n.side(l).setAttributes(app.cotejo.vfs.LocalFile.WINDOWS ? a.toUpperCase() : a); x.ok(n.relative()); } });
    }

    private void touch() {
        if (busy()) return;
        List<FolderNode> s = roots();
        boolean l = leftSide;
        if (s.isEmpty()) return;
        JComboBox<String> how = new JComboBox<>(new String[] {"Copiar la fecha del otro lado", "Usar esta fecha"});
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
        JTextField d = new JTextField(fmt.format(new Date()), 18);
        if (!Ui.dialog(this, "Cambiar fecha en la " + (l ? "izquierda" : "derecha"), Ui.form("Fecha", how, "Valor", d))) return;
        long time;
        try { time = fmt.parse(d.getText().trim()).getTime(); } catch (java.text.ParseException e) { Ui.error(this, "Escriba la fecha como 2026-01-31 18:30:00"); return; }
        List<FolderNode> f = new ArrayList<>();
        for (FolderNode n : s) each(n, f::add);
        boolean other = how.getSelectedIndex() == 0;
        run("Cambiar fecha", s, t -> { for (FolderNode n : f) { if (n.side(l) == null || other && n.side(!l) == null) continue; n.side(l).setModified(other ? n.side(!l).modified() : time); t.ok(n.relative()); } });
    }

    private void exclude() {
        for (FolderNode n : selected()) {
            if (n.dir) opt.excludeFolders = opt.excludeFolders.isBlank() ? n.name : opt.excludeFolders + ";" + n.name;
            else opt.excludeFiles = opt.excludeFiles.isBlank() ? n.name : opt.excludeFiles + ";" + n.name;
        }
        start();
    }

    private void ignore() {
        for (FolderNode n : selected()) { n.ignored = !n.ignored; if (n.ignored) ignored.add(n.relative()); else ignored.remove(n.relative()); }
        if (cmp != null && !refresh.isRunning()) cmp.root.aggregate();
        rebuild();
    }

    private void alignSelected() {
        List<FolderNode> s = selected();
        FolderNode a = null, b = null;
        for (FolderNode n : s) { if (n.left != null && n.right == null) a = n; if (n.right != null && n.left == null) b = n; }
        if (s.size() != 2 || a == null || b == null) { Ui.info(this, "Seleccione un archivo que solo exista a la izquierda y otro que solo exista a la derecha."); return; }
        JTextField l = new JTextField(a.name, 26), r = new JTextField(b.name, 26);
        if (!Ui.dialog(this, "Alinear nombres distintos", Ui.form("Nombre o máscara izquierda", l, "Nombre o máscara derecha", r))) return;
        opt.overrides = (opt.overrides.isBlank() ? "" : opt.overrides + "\n") + l.getText() + " => " + r.getText();
        start();
    }

    private void compareContents() {
        if (busy()) return;
        List<FolderNode> f = new ArrayList<>();
        for (FolderNode n : selected().isEmpty() ? cmp.root.children : roots()) each(n, x -> { if (x.left != null && x.right != null) f.add(x); });
        if (f.isEmpty()) return;
        JComboBox<String> how = new JComboBox<>(new String[] {"CRC", "Byte a byte", "Reglas de texto (ignora diferencias menores)"});
        if (!Ui.dialog(this, "Comparar contenido de " + f.size() + " archivos", Ui.form("Método", how))) return;
        FolderOptions o = opt.copy();
        o.content = FolderOptions.Content.values()[how.getSelectedIndex() + 1];
        FolderCompare c = cmp;
        Task t = new Task("Comparar contenido", x -> {
            f.parallelStream().forEach(n -> {
                try {
                    synchronized (x) { x.step(n.relative()); }
                    int k = FolderCompare.content(n.left, n.right, o, Settings.grammars);
                    if (k != FolderCompare.UNKNOWN) { n.contentChecked = true; n.status = k == FolderCompare.EQUAL ? Status.SAME : k == FolderCompare.SIMILAR ? Status.SIMILAR : n.status.different() ? n.status : Status.DIFF; }
                    synchronized (x) { x.items++; }
                } catch (IOException e) { synchronized (x) { x.error(n.relative(), e); } }
            });
        });
        t.finished = () -> javax.swing.SwingUtilities.invokeLater(() -> { if (cmp == c) finished(); });
        frame.tasks.add(t);
    }

    private void openSelected() {
        List<FolderNode> s = selected();
        if (s.size() == 1 && s.get(0).dir) { s.get(0).expanded = !s.get(0).expanded; rebuild(); return; }
        // Two orphans, one per side, are compared with each other.
        if (s.size() == 2 && !s.get(0).dir && !s.get(1).dir) {
            FolderNode a = s.get(0).left != null && s.get(0).right == null ? s.get(0) : s.get(1), b = a == s.get(0) ? s.get(1) : s.get(0);
            if (a.left != null && a.right == null && b.right != null && b.left == null) { frame.openFiles(a.left, b.right, null); return; }
        }
        for (FolderNode n : files()) frame.openFiles(n.left, n.right, null);
    }

    private void setBase() {
        FolderNode n = selected().isEmpty() ? null : selected().get(0);
        if (n == null || !n.dir) return;
        load(n.left == null ? lpath : n.leftDir.path(), n.right == null ? rpath : n.rightDir.path());
    }

    private void up() {
        try {
            VFile a = Vfs.resolveFolder(lpath).parent(), b = Vfs.resolveFolder(rpath).parent();
            if (a != null && b != null) load(a.path(), b.path());
        } catch (IOException e) { Ui.error(this, e); }
    }

    private void reveal() {
        if (selected().isEmpty() || selected().get(0).side(leftSide) == null || selected().get(0).side(leftSide).local() == null) { say("Solo disponible para archivos locales"); return; }
        File f = selected().get(0).side(leftSide).local();
        try { if (Desktop.getDesktop().isSupported(Desktop.Action.BROWSE_FILE_DIR)) Desktop.getDesktop().browseFileDirectory(f); else Desktop.getDesktop().open(f.isDirectory() ? f : f.getParentFile()); } catch (IOException | RuntimeException e) { Ui.error(this, e); }
    }

    private void sync() {
        if (busy()) return;
        SyncDialog.show(this, cmp.root, plan -> run("Sincronizar", plan.stream().map(FileOps.Action::node).toList(), t -> FileOps.execute(plan, t)));
    }

    private void snapshot() {
        if (cmp == null) return;
        VFile d = leftSide ? cmp.root.leftDir : cmp.root.rightDir;
        File f = Ui.chooseSave(this, "carpeta" + Vfs.SNAPSHOT_EXT);
        if (f == null) return;
        boolean crc = Ui.confirm(this, "¿Guardar también el CRC de cada archivo? Permite comparar contenido después, pero tarda más.", "Guardar con CRC");
        frame.tasks.add(new Task("Guardar instantánea", t -> { SnapshotFs.save(d, f, crc); t.ok(f.getPath()); }));
    }

    private void report() {
        if (busy()) return;
        JComboBox<String> kind = new JComboBox<>(new String[] {"HTML", "HTML con informe de cada archivo de texto diferente", "CSV"});
        JCheckBox only = Ui.check("Solo diferencias", !all.on());
        if (!Ui.dialog(this, "Informe de carpetas", Ui.form("Formato", kind, null, only))) return;
        int k = kind.getSelectedIndex();
        File f = Ui.chooseSave(this, k == 2 ? "carpetas.csv" : "carpetas.html");
        if (f == null) return;
        FolderNode root = cmp.root;
        TextRules rules = opt.rules;
        Task t = new Task("Informe", x -> {
            if (k == 2) { Files.writeString(f.toPath(), "\uFEFF" + Report.folderCsv(root, only.isSelected())); x.ok(f.getPath()); return; }
            java.util.Map<FolderNode, String> links = new java.util.HashMap<>();
            if (k == 1) {
                File dir = new File(f.getParentFile(), f.getName().replaceFirst("\\.html?$", "") + "_archivos");
                List<FolderNode> l = new ArrayList<>();
                each(root, n -> { if (n.left != null && n.right != null && n.status.different()) l.add(n); });
                if (!l.isEmpty()) Files.createDirectories(dir.toPath());
                int i = 0;
                for (FolderNode n : l) {
                    x.step(n.relative());
                    try {
                        byte[] a = n.left.readAll(), b = n.right.readAll();
                        if (TextIO.looksBinary(a) || TextIO.looksBinary(b)) continue;
                        String name = ++i + ".html";
                        Files.writeString(new File(dir, name).toPath(), Report.text(n.left.path(), n.right.path(), TextIO.decode(a, null), TextIO.decode(b, null), Grammar.forFile(n.name, Settings.grammars), rules, 3));
                        links.put(n, java.net.URLEncoder.encode(dir.getName(), java.nio.charset.StandardCharsets.UTF_8).replace("+", "%20") + "/" + name);
                    } catch (IOException e) { x.error(n.relative(), e); }
                }
            }
            Files.writeString(f.toPath(), Report.folder(root, root.left.path(), root.right.path(), only.isSelected(), links::get));
            x.ok(f.getPath());
        });
        t.finished = () -> javax.swing.SwingUtilities.invokeLater(() -> { if (t.state == Task.State.DONE && k != 2) Ui.browse(f); });
        frame.tasks.add(t);
    }

    private void options() {
        FolderOptions n = FolderOptionsDialog.edit(this, opt);
        if (n == null) return;
        opt = n;
        filter.setText(opt.includeFiles.equals("*") ? "" : opt.includeFiles);
        acts.get("folder.flatten").set(opt.flatten);
        start();
    }

    // --- table ---

    private final class Model extends AbstractTableModel {
        @Override public int getRowCount() { return rows.size(); }
        @Override public int getColumnCount() { return HEAD.length; }
        @Override public String getColumnName(int c) { return HEAD[c]; }
        @Override public Object getValueAt(int r, int c) {
            FolderNode n = rows.get(r);
            if (c == STATE) return Report.label(n);
            VFile f = n.side(c < STATE);
            if (f == null) return "";
            return switch (c) { case L_NAME, R_NAME -> f.name(); case L_SIZE, R_SIZE -> n.dir && !n.archive(c < STATE) ? "" : String.format("%,d", f.size()); default -> Report.date(f.modified()); };
        }
    }

    private static Color color(FolderNode n, boolean left) {
        if (n.ignored) return Theme.get("gutterText");
        return switch (n.status) {
            case SAME, PENDING -> null;
            case SIMILAR -> Theme.get("textMinor");
            case LEFT, RIGHT -> Theme.get("textOnly");
            case LEFT_NEWER -> left ? Theme.get("textDiff") : Theme.get("textOld");
            case RIGHT_NEWER -> left ? Theme.get("textOld") : Theme.get("textDiff");
            default -> Theme.get("textDiff");
        };
    }

    private final class Cell extends JLabel implements TableCellRenderer {
        private FolderNode node;
        private int column;
        private Color fg;

        Cell() { setOpaque(true); }

        @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean focus, int r, int c) {
            node = rows.get(r);
            column = c;
            boolean l = c < STATE, on = sel && (c == STATE || l == leftSide);
            setFont(t.getFont());
            Color row = c != STATE && node.side(l) == null ? Theme.get("gap") : r % 2 == 0 ? t.getBackground() : Theme.get("gutter");
            setBackground(on ? t.getSelectionBackground() : sel ? Theme.get("minor") : row);
            fg = color(node, l);
            if (on) fg = t.getSelectionForeground(); else if (fg == null) fg = t.getForeground();
            setForeground(fg);
            String s = v.toString();
            setText(c == STATE ? "" : s);
            setToolTipText(c == STATE ? s + (node.error == null ? "" : ": " + node.error) : s.isEmpty() ? null : s);
            setHorizontalAlignment(c == L_SIZE || c == R_SIZE ? RIGHT : LEFT);
            boolean name = c == L_NAME || c == R_NAME;
            setBorder(javax.swing.BorderFactory.createEmptyBorder(0, name ? 42 + node.depth() * 16 : 6, 0, 6));
            return this;
        }

        @Override protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            int h = getHeight();
            if (column == STATE) {
                String icon = switch (node.status) { case SAME -> "same"; case SIMILAR -> "minor"; case PENDING -> null; case LEFT -> "right"; case RIGHT -> "left"; case ERROR -> "version"; default -> "diffs"; };
                // An arrow would suggest an action, so orphans only show which side has the file.
                if (node.status == Status.LEFT || node.status == Status.RIGHT) { g.setColor(fg); boolean l = node.status == Status.LEFT; int m = getWidth() / 2; g.fillRoundRect(l ? m - 9 : m + 2, h / 2 - 5, 7, 10, 3, 3); g.drawRoundRect(l ? m + 2 : m - 9, h / 2 - 5, 7, 9, 3, 3); }
                else if (icon != null) Icons.of(icon, 16, fg).paintIcon(null, g, getWidth() / 2 - 8, h / 2 - 8);
                return;
            }
            if (column != L_NAME && column != R_NAME) return;
            int x = 4 + node.depth() * 16;
            if (node.dir) {
                g.setColor(getForeground());
                int y = h / 2;
                if (node.expanded) g.fillPolygon(new int[] {x + 3, x + 12, x + 7}, new int[] {y - 3, y - 3, y + 3}, 3); else g.fillPolygon(new int[] {x + 5, x + 5, x + 11}, new int[] {y - 5, y + 5, y}, 3);
            }
            if (node.side(column < STATE) != null) Icons.of(node.dir ? node.archive(column < STATE) ? "table" : "folder" : "text", 16, fg).paintIcon(null, g, x + 18, h / 2 - 8);
        }
    }

    // --- view contract ---

    @Override String type() { return "folder"; }
    @Override String icon() { return "folder"; }
    @Override String title() { String a = last(lpath), b = last(rpath); return a.isEmpty() && b.isEmpty() ? "Carpetas" : a.equals(b) ? a : a + " ↔ " + b; }
    static String last(String p) { p = p.replace('\\', '/').replaceAll("[/!]+$", ""); return p.substring(p.lastIndexOf('/') + 1); }
    @Override Map<String, Object> session() { Map<String, Object> m = base(); m.put("left", lpath); m.put("right", rpath); m.put("options", opt.toMap()); return m; }
    @Override void restore(Map<String, Object> s) {
        if (s.containsKey("options")) opt = FolderOptions.fromMap(Json.map(s, "options"));
        filter.setText(opt.includeFiles.equals("*") ? "" : opt.includeFiles);
        acts.get("folder.flatten").set(opt.flatten);
        load(Json.str(s, "left", ""), Json.str(s, "right", ""));
    }
    @Override void closed() { if (cmp != null) cmp.cancel(); refresh.stop(); }
}
