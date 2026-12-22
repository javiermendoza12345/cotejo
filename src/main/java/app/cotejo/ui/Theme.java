package app.cotejo.ui;

import app.cotejo.core.Alignment;
import app.cotejo.core.Grammar;
import app.cotejo.core.Json;
import app.cotejo.core.Settings;
import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.FlatLightLaf;
import java.awt.Color;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.swing.UIManager;

/** Colors and fonts, with separate light and dark palettes that the user can change. */
final class Theme {
    /** Row kinds that only the merge views use, after the ones in {@link Alignment}. */
    static final byte CONFLICT = 7, CHANGE_LEFT = 8, CHANGE_RIGHT = 9, CHANGE_BOTH = 10, RESOLVED = 11;

    static final Map<String, String> LABELS = new LinkedHashMap<>();
    private static final Map<String, int[]> DEFAULTS = new LinkedHashMap<>();
    static boolean dark;

    private Theme() {}

    private static void d(String key, String label, int light, int darkc) { LABELS.put(key, label); DEFAULTS.put(key, new int[] {light, darkc}); }

    static {
        d("editor", "Fondo del editor", 0xffffff, 0x1e1f22);
        d("text", "Texto", 0x1f2328, 0xd4d6da);
        d("diff", "Fila diferente", 0xffecec, 0x43292c);
        d("minor", "Fila con diferencias menores", 0xeaf0ff, 0x27304a);
        d("left", "Solo a la izquierda", 0xfff0db, 0x453621);
        d("right", "Solo a la derecha", 0xe3f6e5, 0x233d2a);
        d("gap", "Hueco", 0xf0f1f3, 0x292b2f);
        d("conflict", "Conflicto", 0xffd3d3, 0x5c2a2e);
        d("resolved", "Resuelto", 0xe9e3fb, 0x352f4c);
        d("inline", "Caracteres diferentes", 0xffb9b9, 0x7d3a40);
        d("inlineMinor", "Caracteres menores", 0xc3d2ff, 0x3a4c80);
        d("selection", "Selección", 0xb5d5ff, 0x2f5587);
        d("current", "Fila actual", 0x3b7dd8, 0x5b9bf0);
        d("gutter", "Margen", 0xf6f7f9, 0x25272a);
        d("gutterText", "Números de línea", 0x8a9099, 0x70757d);
        d("keyword", "Palabra clave", 0x7a2fb5, 0xc792ea);
        d("comment", "Comentario", 0x4f7a45, 0x7ba36f);
        d("string", "Cadena", 0xa3480f, 0xdea26a);
        d("number", "Número", 0x0b6f8c, 0x79c0d0);
        d("tag", "Etiqueta", 0x0a55a8, 0x6cb1f5);
        d("textDiff", "Archivo diferente", 0xc02626, 0xff8080);
        d("textOnly", "Archivo sin pareja", 0x9a5a00, 0xe8b160);
        d("textOld", "Archivo más antiguo", 0x7c828b, 0x868c95);
        d("textMinor", "Archivo similar", 0x3355c0, 0x8fa8ff);
    }

    static void install() {
        String t = Settings.str("theme", "auto");
        dark = t.equals("dark") || t.equals("auto") && systemDark();
        UIManager.put("TabbedPane.tabHeight", 30);
        UIManager.put("Table.showHorizontalLines", false);
        UIManager.put("Table.intercellSpacing", new java.awt.Dimension(0, 0));
        UIManager.put("ScrollBar.width", 12);
        if (dark) FlatDarkLaf.setup(); else FlatLightLaf.setup();
        UIManager.put("Table.background", get("editor"));
        UIManager.put("Tree.background", get("editor"));
        FlatLaf.updateUI();
    }

    private static boolean systemDark() {
        if (!app.cotejo.vfs.LocalFile.WINDOWS) return false;
        try {
            return com.sun.jna.platform.win32.Advapi32Util.registryGetIntValue(com.sun.jna.platform.win32.WinReg.HKEY_CURRENT_USER,
                    "Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize", "AppsUseLightTheme") == 0;
        } catch (Throwable e) {
            return false;
        }
    }

    static Color get(String key) {
        String v = Json.str(Settings.map("colors"), (dark ? "dark." : "light.") + key, null);
        if (v != null) try { return Color.decode(v); } catch (NumberFormatException ignored) { }
        return new Color(DEFAULTS.get(key)[dark ? 1 : 0]);
    }

    static void set(String key, Color c) {
        Map<String, Object> m = Settings.map("colors");
        if (c == null) m.remove((dark ? "dark." : "light.") + key); else m.put((dark ? "dark." : "light.") + key, String.format("#%06x", c.getRGB() & 0xffffff));
        Settings.put("colors", m);
    }

    static Color row(byte kind, boolean gap) {
        if (gap) return get("gap");
        return switch (kind) {
            case Alignment.DIFF, CHANGE_BOTH -> get("diff");
            case Alignment.MINOR, Alignment.MINOR_LEFT, Alignment.MINOR_RIGHT -> get("minor");
            case Alignment.LEFT, CHANGE_LEFT -> get("left");
            case Alignment.RIGHT, CHANGE_RIGHT -> get("right");
            case CONFLICT -> get("conflict");
            case RESOLVED -> get("resolved");
            default -> null;
        };
    }

    /** Strong version of a row color for the overview. */
    static Color mark(byte kind) {
        return switch (kind) {
            case Alignment.DIFF, CHANGE_BOTH, CONFLICT -> new Color(0xe05252);
            case Alignment.MINOR, Alignment.MINOR_LEFT, Alignment.MINOR_RIGHT -> new Color(0x7d9cf0);
            case Alignment.LEFT, CHANGE_LEFT -> new Color(0xe8a33d);
            case Alignment.RIGHT, CHANGE_RIGHT -> new Color(0x4fb565);
            case RESOLVED -> new Color(0x9b80e0);
            default -> null;
        };
    }

    static Color token(byte t) {
        return switch (t) {
            case Grammar.KEYWORD -> get("keyword");
            case Grammar.COMMENT -> get("comment");
            case Grammar.STRING -> get("string");
            case Grammar.NUMBER -> get("number");
            case Grammar.TAG -> get("tag");
            default -> get("text");
        };
    }

    static Font mono() {
        String f = Settings.str("fontName", "");
        if (f.isEmpty()) {
            var all = Arrays.asList(GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames());
            for (String c : new String[] {"JetBrains Mono", "Cascadia Mono", "Consolas", "Menlo", "DejaVu Sans Mono"}) if (all.contains(c)) { f = c; break; }
            if (f.isEmpty()) f = Font.MONOSPACED;
            Settings.put("fontName", f);
        }
        return new Font(f, Font.PLAIN, Settings.num("fontSize", 13));
    }
}
