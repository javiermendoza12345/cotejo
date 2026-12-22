package app.cotejo.core;

import app.cotejo.vfs.VFile;
import java.util.LinkedHashMap;
import java.util.Map;

/** Criteria, filters and alignment rules of a folder comparison. */
public final class FolderOptions {
    public enum Content { NONE, CRC, BINARY, RULES }

    public boolean compareTime = true, compareSize = true, compareAttributes, compareCase, compareVersion;
    public Content content = Content.NONE;
    public int timeTolerance = 2;
    /** Treat differences of exactly one hour (daylight saving) as equal. */
    public boolean ignoreDst;
    public String includeFiles = "*", excludeFiles = "", includeFolders = "*", excludeFolders = "";
    /** Bytes; 0 means no limit. */
    public long minSize, maxSize;
    /** Epoch milliseconds; 0 means no limit. */
    public long after, before;
    /** Files having any of these attribute letters are excluded (R, H, S, A). */
    public String excludeAttributes = "";
    /** Only files that contain this text. */
    public String containsText = "";
    /** One "leftMask => rightMask" per line. */
    public String overrides = "";
    public boolean alignExtensions, normalizeUnicode = true, archivesAsFolders = true, flatten;
    public TextRules rules = new TextRules();

    public boolean filtering() {
        return !includeFiles.trim().equals("*") && !includeFiles.isBlank() || !excludeFiles.isBlank() || !includeFolders.trim().equals("*") && !includeFolders.isBlank()
                || !excludeFolders.isBlank() || minSize > 0 || maxSize > 0 || after > 0 || before > 0 || !excludeAttributes.isBlank() || !containsText.isEmpty();
    }

    /** Name and metadata filters; the content filter is applied by the comparison itself. */
    public boolean accepts(VFile f, String rel) {
        String inc = f.isDirectory() ? includeFolders : includeFiles, exc = f.isDirectory() ? excludeFolders : excludeFiles;
        String path = rel.replace('\\', '/');
        if (!inc.isBlank() && !matches(inc, f.name(), path)) return false;
        if (matches(exc, f.name(), path)) return false;
        for (char c : excludeAttributes.toUpperCase().toCharArray()) if (Character.isLetter(c) && f.attributes().indexOf(c) >= 0) return false;
        if (f.isDirectory()) return true;
        return f.size() >= minSize && (maxSize <= 0 || f.size() <= maxSize) && (after <= 0 || f.modified() >= after) && (before <= 0 || f.modified() <= before);
    }

    private static boolean matches(String masks, String name, String path) {
        for (String m : masks.replace('\\', '/').split("[;\\n]")) if (!m.isBlank() && Masks.matches(m, m.indexOf('/') >= 0 ? path : name)) return true;
        return false;
    }

    public FolderOptions copy() { return fromMap(toMap()); }

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("compareTime", compareTime); m.put("compareSize", compareSize); m.put("compareAttributes", compareAttributes); m.put("compareCase", compareCase);
        m.put("compareVersion", compareVersion); m.put("content", content.name()); m.put("timeTolerance", timeTolerance); m.put("ignoreDst", ignoreDst);
        m.put("includeFiles", includeFiles); m.put("excludeFiles", excludeFiles); m.put("includeFolders", includeFolders); m.put("excludeFolders", excludeFolders);
        m.put("minSize", minSize); m.put("maxSize", maxSize); m.put("after", after); m.put("before", before); m.put("excludeAttributes", excludeAttributes);
        m.put("containsText", containsText); m.put("overrides", overrides); m.put("alignExtensions", alignExtensions); m.put("normalizeUnicode", normalizeUnicode);
        m.put("archivesAsFolders", archivesAsFolders); m.put("flatten", flatten); m.put("rules", rules.toMap());
        return m;
    }

    public static FolderOptions fromMap(Map<String, Object> m) {
        FolderOptions o = new FolderOptions();
        o.compareTime = Json.bool(m, "compareTime", true); o.compareSize = Json.bool(m, "compareSize", true);
        o.compareAttributes = Json.bool(m, "compareAttributes", false); o.compareCase = Json.bool(m, "compareCase", false); o.compareVersion = Json.bool(m, "compareVersion", false);
        try { o.content = Content.valueOf(Json.str(m, "content", "NONE")); } catch (IllegalArgumentException ignored) { }
        o.timeTolerance = Json.num(m, "timeTolerance", 2); o.ignoreDst = Json.bool(m, "ignoreDst", false);
        o.includeFiles = Json.str(m, "includeFiles", "*"); o.excludeFiles = Json.str(m, "excludeFiles", "");
        o.includeFolders = Json.str(m, "includeFolders", "*"); o.excludeFolders = Json.str(m, "excludeFolders", "");
        o.minSize = Json.lng(m, "minSize", 0); o.maxSize = Json.lng(m, "maxSize", 0); o.after = Json.lng(m, "after", 0); o.before = Json.lng(m, "before", 0);
        o.excludeAttributes = Json.str(m, "excludeAttributes", ""); o.containsText = Json.str(m, "containsText", ""); o.overrides = Json.str(m, "overrides", "");
        o.alignExtensions = Json.bool(m, "alignExtensions", false); o.normalizeUnicode = Json.bool(m, "normalizeUnicode", true);
        o.archivesAsFolders = Json.bool(m, "archivesAsFolders", true); o.flatten = Json.bool(m, "flatten", false);
        o.rules = TextRules.fromMap(Json.map(m, "rules"));
        return o;
    }
}
