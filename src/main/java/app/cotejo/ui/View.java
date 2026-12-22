package app.cotejo.ui;

import java.awt.BorderLayout;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.Box;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JToggleButton;
import javax.swing.JToolBar;
import javax.swing.KeyStroke;

/** Base of every tab. */
abstract class View extends JPanel {
    final MainFrame frame;
    final Map<String, Act> acts = new LinkedHashMap<>();
    final List<JMenu> menus = new ArrayList<>();
    final JLabel status = new JLabel(" ");
    /** Name of the saved session this tab came from, if any. */
    String sessionName;
    String customTitle;

    View(MainFrame frame) {
        super(new BorderLayout());
        this.frame = frame;
    }

    abstract String type();
    abstract String icon();
    abstract String title();
    /** State needed to open this comparison again. */
    abstract Map<String, Object> session();
    abstract void restore(Map<String, Object> s);

    boolean dirty() { return false; }
    /** Saves pending changes; false if it could not. */
    boolean saveAll() { return true; }
    void closed() {}
    /** Called when the window gets focus, to detect changes made by other programs. */
    void activated() {}
    void settingsChanged() {}

    final Act act(String id, String label, String icon, String key, Runnable r) { return register(new Act(id, label, icon, key, false, r)); }
    final Act toggle(String id, String label, String icon, String key, boolean on, Runnable r) { return register(new Act(id, label, icon, key, true, r)).set(on); }

    private Act register(Act a) {
        acts.put(a.id, a);
        KeyStroke k = a.key();
        if (k != null) { getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(k, a.id); getInputMap(WHEN_IN_FOCUSED_WINDOW).put(k, a.id); }
        getActionMap().put(a.id, a);
        return a;
    }

    /** Null entries are separators. */
    final JMenu menu(String title, Object... items) {
        JMenu m = new JMenu(title);
        for (Object o : items) {
            if (o == null) m.addSeparator();
            else if (o instanceof Act a) m.add(a.toggle ? new JCheckBoxMenuItem(a) : new javax.swing.JMenuItem(a));
            else m.add((JComponent) o);
        }
        menus.add(m);
        return m;
    }

    static JPopupMenu popup(Object... items) {
        JPopupMenu m = new JPopupMenu();
        for (Object o : items) {
            if (o == null) m.addSeparator();
            else if (o instanceof Act a) m.add(a.toggle ? new JCheckBoxMenuItem(a) : new javax.swing.JMenuItem(a));
            else m.add((JComponent) o);
        }
        return m;
    }

    static JToolBar toolbar(Object... items) {
        JToolBar t = new JToolBar();
        t.setFloatable(false);
        for (Object o : items) {
            if (o == null) t.addSeparator();
            else if (o instanceof String) t.add(Box.createHorizontalGlue());
            else if (o instanceof Act a) {
                var b = a.toggle ? new JToggleButton(a) : new JButton(a);
                b.setHideActionText(true);
                b.setFocusable(false);
                b.getAccessibleContext().setAccessibleName((String) a.getValue(javax.swing.Action.NAME));
                t.add(b);
            } else t.add((JComponent) o);
        }
        return t;
    }

    /** Makes a set of toggles mutually exclusive. */
    static void exclusive(Act... acts) {
        for (Act a : acts) a.addPropertyChangeListener(e -> {
            if (javax.swing.Action.SELECTED_KEY.equals(e.getPropertyName()) && Boolean.TRUE.equals(e.getNewValue())) for (Act b : acts) if (b != a) b.set(false);
        });
    }

    final Map<String, Object> base() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", type());
        if (sessionName != null) m.put("name", sessionName);
        return m;
    }

    final void titleChanged() { frame.updateTitles(); }
    final void say(String s) { status.setText(s); status.setForeground(null); }

    static ButtonGroup group(javax.swing.AbstractButton... b) { ButtonGroup g = new ButtonGroup(); for (var x : b) g.add(x); return g; }
}
