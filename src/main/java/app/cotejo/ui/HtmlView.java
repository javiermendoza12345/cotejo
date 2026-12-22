package app.cotejo.ui;

import java.util.Map;
import javax.swing.JEditorPane;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;

/** Rendered HTML of both sides. Scripts never run and remote images are not requested. */
final class HtmlView extends View {
    private final String name;

    HtmlView(MainFrame f, String ln, String l, String rn, String r) {
        super(f);
        name = ln.isEmpty() ? rn : ln;
        JScrollPane a = pane(l), b = pane(r);
        TextCompareView.JScrollPaneSync.link(a, b);
        JSplitPane s = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, a, b);
        s.setResizeWeight(0.5);
        add(s);
        javax.swing.SwingUtilities.invokeLater(() -> s.setDividerLocation(0.5));
    }

    private static JScrollPane pane(String html) {
        JEditorPane p = new JEditorPane();
        p.setEditable(false);
        p.setContentType("text/html");
        p.getDocument().putProperty("IgnoreCharsetDirective", true);
        try { p.setText(html.replaceAll("(?is)<script\\b.*?</script>", "").replaceAll("(?is)<(img|link|iframe|object|embed|frame|base)\\b[^>]*>", "")); } catch (RuntimeException e) { p.setContentType("text/plain"); p.setText(html); }
        p.setCaretPosition(0);
        return new JScrollPane(p);
    }

    @Override String type() { return "html"; }
    @Override String icon() { return "text"; }
    @Override String title() { return "HTML: " + name; }
    @Override Map<String, Object> session() { return null; }
    @Override void restore(Map<String, Object> s) {}
}
