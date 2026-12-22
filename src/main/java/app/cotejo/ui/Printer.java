package app.cotejo.ui;

import java.awt.Component;
import java.text.MessageFormat;
import javax.swing.JEditorPane;

/** Prints HTML reports through the system print dialog. */
final class Printer {
    private Printer() {}

    static void print(Component c, String html) {
        JEditorPane p = new JEditorPane();
        p.setContentType("text/html");
        p.getDocument().putProperty("IgnoreCharsetDirective", true);
        p.setText(html.replaceFirst("<!DOCTYPE html>", ""));
        // The offscreen component needs a size before it can lay out its pages.
        p.setSize(900, Integer.MAX_VALUE / 4);
        try { p.print(null, new MessageFormat("Página {0}"), true, null, null, true); } catch (java.awt.print.PrinterException e) { Ui.error(c, e); }
    }
}
