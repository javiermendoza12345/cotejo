package app.cotejo.ui;

import app.cotejo.core.Json;
import app.cotejo.core.Settings;
import java.awt.event.ActionEvent;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.KeyStroke;

/** A command with a stable id, so its shortcut can be customized. */
final class Act extends AbstractAction {
    record Info(String label, String defaultKey) {}
    static final Map<String, Info> KNOWN = new LinkedHashMap<>();

    final String id;
    final boolean toggle;
    private final Runnable run;

    Act(String id, String label, String icon, String key, boolean toggle, Runnable run) {
        super(label);
        this.id = id;
        this.toggle = toggle;
        this.run = run;
        KNOWN.putIfAbsent(id, new Info(label, key == null ? "" : key));
        if (icon != null) putValue(SMALL_ICON, Icons.of(icon));
        String k = Json.str(Settings.map("keys"), id, key == null ? "" : key);
        KeyStroke s = k.isEmpty() ? null : KeyStroke.getKeyStroke(k);
        putValue(ACCELERATOR_KEY, s);
        putValue(SHORT_DESCRIPTION, label + (s == null ? "" : " (" + show(s) + ")"));
        if (toggle) putValue(SELECTED_KEY, false);
    }

    static String show(KeyStroke s) {
        String m = java.awt.event.InputEvent.getModifiersExText(s.getModifiers());
        return (m.isEmpty() ? "" : m + "+") + java.awt.event.KeyEvent.getKeyText(s.getKeyCode());
    }

    KeyStroke key() { return (KeyStroke) getValue(ACCELERATOR_KEY); }
    boolean on() { return Boolean.TRUE.equals(getValue(SELECTED_KEY)); }
    Act set(boolean on) { putValue(Action.SELECTED_KEY, on); return this; }

    @Override public void actionPerformed(ActionEvent e) {
        // Keyboard activation does not flip toggles by itself.
        if (toggle && !(e.getSource() instanceof javax.swing.AbstractButton)) set(!on());
        run.run();
    }
}
