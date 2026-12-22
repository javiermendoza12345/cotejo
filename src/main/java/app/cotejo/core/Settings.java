package app.cotejo.core;

import app.cotejo.vfs.LocalFile;
import app.cotejo.vfs.Profile;
import app.cotejo.vfs.Vfs;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** User preferences, sessions, workspaces and connection profiles, stored as JSON in the user folder. */
public final class Settings {
    public static final File DIR = new File(System.getProperty("cotejo.home", System.getProperty("user.home") + File.separator + ".cotejo"));
    private static Map<String, Object> data = new LinkedHashMap<>();
    public static final List<Grammar> grammars = new java.util.concurrent.CopyOnWriteArrayList<>();

    private Settings() {}

    public static synchronized void load() {
        File f = new File(DIR, "settings.json");
        if (f.exists()) {
            try { data = Json.parseObject(Files.readString(f.toPath())); }
            catch (IOException | RuntimeException e) {
                // Keep the damaged file so nothing is lost when saving again.
                f.renameTo(new File(DIR, "settings.damaged.json"));
            }
        }
        Vfs.profiles.clear();
        for (Map<String, Object> m : Json.maps(data, "profiles")) Vfs.profiles.add(Profile.fromMap(m));
        grammars.clear();
        for (Map<String, Object> m : Json.maps(data, "grammars")) grammars.add(Grammar.fromMap(m));
        apply();
    }

    public static void apply() {
        LocalFile.followLinks = bool("followLinks", false);
        Vfs.copyAcl = bool("copyAcl", false);
        FileOps.useTrash = bool("useTrash", true);
    }

    public static synchronized void save() {
        List<Object> p = new ArrayList<>(), g = new ArrayList<>();
        for (Profile x : Vfs.profiles) p.add(x.toMap());
        for (Grammar x : grammars) g.add(x.toMap());
        data.put("profiles", p);
        data.put("grammars", g);
        try {
            DIR.mkdirs();
            Path t = new File(DIR, "settings.tmp").toPath();
            Files.writeString(t, Json.write(data));
            Files.move(t, new File(DIR, "settings.json").toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            System.err.println("No se pudieron guardar las opciones: " + e.getMessage());
        }
    }

    public static synchronized String str(String k, String d) { return Json.str(data, k, d); }
    public static synchronized boolean bool(String k, boolean d) { return Json.bool(data, k, d); }
    public static synchronized int num(String k, int d) { return Json.num(data, k, d); }
    public static synchronized Map<String, Object> map(String k) { return Json.map(data, k); }
    public static synchronized List<Map<String, Object>> maps(String k) { return Json.maps(data, k); }
    public static synchronized List<String> strings(String k) { return Json.strings(data, k); }
    public static synchronized void put(String k, Object v) { data.put(k, v); }

    public static TextRules textRules() { return TextRules.fromMap(map("textRules")); }
    public static FolderOptions folderOptions() { return FolderOptions.fromMap(map("folderOptions")); }

    /** Remembers a path in the history offered by the path fields. */
    public static void remember(String path) {
        List<String> h = strings("history");
        h.remove(path);
        h.add(0, path);
        put("history", new ArrayList<>(h.subList(0, Math.min(40, h.size()))));
    }

    /** Copies the current file to the backup location before it is overwritten. */
    public static void backup(app.cotejo.vfs.VFile f) throws IOException {
        if (!bool("backup", true) || f.local() == null || !f.local().isFile()) return;
        String dir = str("backupDir", "");
        File t;
        if (dir.isBlank()) t = new File(f.local().getPath() + ".bak");
        else {
            new File(dir).mkdirs();
            t = new File(dir, new java.text.SimpleDateFormat("yyyyMMdd-HHmmss-").format(new java.util.Date()) + f.name());
        }
        Files.copy(f.local().toPath(), t.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
    }
}
