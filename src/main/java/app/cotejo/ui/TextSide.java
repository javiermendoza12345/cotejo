package app.cotejo.ui;

import app.cotejo.core.Converters;
import app.cotejo.core.Grammar;
import app.cotejo.core.Settings;
import app.cotejo.core.TextDoc;
import app.cotejo.core.TextIO;
import app.cotejo.vfs.VFile;
import app.cotejo.vfs.Vfs;
import java.awt.BorderLayout;
import java.awt.Component;
import java.io.IOException;
import java.nio.charset.Charset;
import java.util.function.Consumer;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.ScrollPaneConstants;

/** One text of a comparison: its document, its file and its widgets. */
final class TextSide {
    final CodePane pane = new CodePane();
    final JScrollPane scroll = new JScrollPane(pane);
    final JLabel info = new JLabel(" ");
    PathBar bar;
    Gutter gutter;
    TextDoc doc = new TextDoc();
    VFile file;
    Grammar grammar = Grammar.PLAIN;
    Grammar forcedGrammar;
    Charset forced;
    /** Name for content that is not a file, such as the clipboard. */
    String label = "";
    private long seenTime, seenSize;

    TextSide() {
        scroll.setBorder(null);
        scroll.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_ALWAYS);
        scroll.getViewport().setScrollMode(javax.swing.JViewport.SIMPLE_SCROLL_MODE);
    }

    String name() { return file != null ? file.name() : label; }
    String path() { return file != null ? file.path() : label; }

    record Loaded(VFile file, TextDoc doc, Grammar grammar) {}

    /** Reads a file; call it outside the UI thread. */
    Loaded read(String spec) throws IOException {
        VFile f = Vfs.resolve(spec);
        if (f.isDirectory()) throw new IOException("Es una carpeta: " + f.path());
        if (!f.exists()) throw new IOException("No existe el archivo " + f.path());
        Grammar g = forcedGrammar != null ? forcedGrammar : Grammar.forFile(f.name(), Settings.grammars);
        return new Loaded(f, Converters.toDoc(f.name(), f.readAll(), g, forced), g);
    }

    void set(Loaded l) {
        file = l.file;
        seenTime = file.modified();
        seenSize = file.size();
        label = "";
        if (bar != null) bar.text(file.path());
        content(l.doc, l.grammar);
    }

    void setText(String name, String text) {
        file = null;
        label = name;
        if (bar != null) bar.text("");
        content(new TextDoc(text), forcedGrammar != null ? forcedGrammar : Grammar.forFile(name, Settings.grammars));
    }

    private void content(TextDoc d, Grammar g) {
        doc = d;
        grammar = g;
        pane.setDocument(d, g);
        pane.editable = !d.converted;
        updateInfo();
    }

    void updateInfo() {
        String e = switch (doc.dominantEol()) { case TextDoc.CRLF -> "CRLF"; case TextDoc.CR -> "CR"; default -> "LF"; };
        info.setText((doc.isDirty() ? "● Sin guardar   " : "") + (doc.converted ? "Convertido a texto, solo lectura" : doc.charset.name() + (doc.bom ? " con BOM" : "") + "   " + e) + "   " + grammar.name + "   Lín " + (pane.caretLine() + 1) + ", Col " + (pane.caretColumn() + 1));
    }

    /** Saves to the current file or asks for a new one. */
    boolean save(Component parent, boolean as) {
        if (doc.converted) { Ui.error(parent, "Este documento se convirtió a texto para compararlo y no se puede guardar en su formato original."); return false; }
        try {
            VFile target = file;
            if (as || target == null) {
                java.io.File f = Ui.chooseSave(parent, name().isEmpty() ? "sin título.txt" : name());
                if (f == null) return false;
                target = Vfs.resolve(f.getPath());
            } else {
                VFile now = Vfs.resolve(target.path());
                if (now.exists() && target.local() != null && (now.modified() != seenTime || now.size() != seenSize)
                        && !Ui.confirm(parent, "Otro programa modificó " + target.name() + " después de abrirlo. Si guarda, se perderán esos cambios.", "Guardar de todos modos")) return false;
            }
            byte[] data = TextIO.encode(doc);
            if (target.exists()) Settings.backup(target);
            Vfs.writeBytes(target, data);
            target.flush();
            file = Vfs.resolve(target.path());
            seenTime = file.modified();
            seenSize = file.size();
            if (bar != null) bar.text(file.path());
            doc.markSaved();
            updateInfo();
            return true;
        } catch (IOException | RuntimeException e) {
            Ui.error(parent, e);
            return false;
        }
    }

    /** Accepts the current state of the file as the known one. */
    void markSeen() { seenTime = file.modified(); seenSize = file.size(); }

    /** True once when the file changed on disk since it was read. */
    boolean changedOutside() {
        if (file == null || file.local() == null) return false;
        VFile now = new app.cotejo.vfs.LocalFile(file.local());
        if (!now.exists() || now.modified() == seenTime && now.size() == seenSize) return false;
        seenTime = now.modified();
        seenSize = now.size();
        return true;
    }

    JPanel panel(Consumer<java.util.List<java.io.File>> drop) {
        JPanel p = new JPanel(new BorderLayout());
        if (bar != null) { bar.setBorder(javax.swing.BorderFactory.createEmptyBorder(4, 4, 4, 4)); p.add(bar, BorderLayout.NORTH); }
        p.add(scroll);
        info.setBorder(javax.swing.BorderFactory.createEmptyBorder(3, 8, 3, 8));
        p.add(info, BorderLayout.SOUTH);
        Ui.drop(pane, drop);
        return p;
    }
}
