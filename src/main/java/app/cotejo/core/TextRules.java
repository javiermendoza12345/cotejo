package app.cotejo.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/** What counts as an important difference in a text comparison, and how lines are aligned. */
public final class TextRules {
    public static final int ALIGN_STANDARD = 0, ALIGN_PATIENCE = 1, ALIGN_NONE = 2;

    /** Text on the left that is considered equivalent to other text on the right. */
    public record Replacement(String from, String to, boolean regex, boolean matchCase, boolean wholeWord) {
        Pattern pattern() {
            String p = regex ? from : Pattern.quote(from);
            if (wholeWord) p = "(?<![\\p{L}\\p{N}_])(?:" + p + ")(?![\\p{L}\\p{N}_])";
            return Pattern.compile(p, matchCase ? 0 : Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        }
        String target() { return regex ? to : java.util.regex.Matcher.quoteReplacement(to); }
    }

    public boolean ignoreCase, ignoreLeading = true, ignoreTrailing = true, ignoreEmbedded, ignoreComments, ignoreStrings, ignoreNumbers;
    public boolean ignoreEol = true, ignoreBlankLines;
    public List<String> regexes = new ArrayList<>();
    public List<Replacement> replacements = new ArrayList<>();
    /** 1-based character columns to ignore, e.g. "1-6,73-80". */
    public String columns = "";
    /** Page headers: with pageLength lines per page, the first headerLines are ignored. pageLength 0 uses form feeds. */
    public int pageLength, headerLines;
    public int alignMode = ALIGN_STANDARD;
    public boolean alignSimilar = true, neverAlignDifferences;

    /** Returns an error message for the first invalid pattern, or null. */
    public String validate() {
        try {
            for (String r : regexes) Pattern.compile(r);
            for (Replacement r : replacements) r.pattern();
            ranges();
            return null;
        } catch (PatternSyntaxException | NumberFormatException e) {
            return e.getMessage();
        }
    }

    List<int[]> ranges() {
        List<int[]> r = new ArrayList<>();
        for (String p : columns.split("[,;]")) {
            p = p.trim();
            if (p.isEmpty()) continue;
            int d = p.indexOf('-');
            if (d < 0) { int c = Integer.parseInt(p); r.add(new int[] {c - 1, c}); }
            else r.add(new int[] {d == 0 ? 0 : Integer.parseInt(p.substring(0, d).trim()) - 1,
                    d == p.length() - 1 ? Integer.MAX_VALUE : Integer.parseInt(p.substring(d + 1).trim())});
        }
        return r;
    }

    public TextRules copy() { return fromMap(toMap()); }

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ignoreCase", ignoreCase); m.put("ignoreLeading", ignoreLeading); m.put("ignoreTrailing", ignoreTrailing);
        m.put("ignoreEmbedded", ignoreEmbedded); m.put("ignoreComments", ignoreComments); m.put("ignoreStrings", ignoreStrings);
        m.put("ignoreNumbers", ignoreNumbers); m.put("ignoreEol", ignoreEol); m.put("ignoreBlankLines", ignoreBlankLines);
        m.put("regexes", new ArrayList<>(regexes));
        List<Object> l = new ArrayList<>();
        for (Replacement r : replacements) {
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("from", r.from); x.put("to", r.to); x.put("regex", r.regex); x.put("matchCase", r.matchCase); x.put("wholeWord", r.wholeWord);
            l.add(x);
        }
        m.put("replacements", l);
        m.put("columns", columns); m.put("pageLength", pageLength); m.put("headerLines", headerLines);
        m.put("alignMode", alignMode); m.put("alignSimilar", alignSimilar); m.put("neverAlignDifferences", neverAlignDifferences);
        return m;
    }

    public static TextRules fromMap(Map<String, Object> m) {
        TextRules r = new TextRules();
        r.ignoreCase = Json.bool(m, "ignoreCase", r.ignoreCase);
        r.ignoreLeading = Json.bool(m, "ignoreLeading", r.ignoreLeading);
        r.ignoreTrailing = Json.bool(m, "ignoreTrailing", r.ignoreTrailing);
        r.ignoreEmbedded = Json.bool(m, "ignoreEmbedded", r.ignoreEmbedded);
        r.ignoreComments = Json.bool(m, "ignoreComments", r.ignoreComments);
        r.ignoreStrings = Json.bool(m, "ignoreStrings", r.ignoreStrings);
        r.ignoreNumbers = Json.bool(m, "ignoreNumbers", r.ignoreNumbers);
        r.ignoreEol = Json.bool(m, "ignoreEol", r.ignoreEol);
        r.ignoreBlankLines = Json.bool(m, "ignoreBlankLines", r.ignoreBlankLines);
        r.regexes = Json.strings(m, "regexes");
        for (Map<String, Object> x : Json.maps(m, "replacements")) r.replacements.add(new Replacement(Json.str(x, "from", ""), Json.str(x, "to", ""),
                Json.bool(x, "regex", false), Json.bool(x, "matchCase", true), Json.bool(x, "wholeWord", false)));
        r.columns = Json.str(m, "columns", "");
        r.pageLength = Json.num(m, "pageLength", 0);
        r.headerLines = Json.num(m, "headerLines", 0);
        r.alignMode = Json.num(m, "alignMode", 0);
        r.alignSimilar = Json.bool(m, "alignSimilar", true);
        r.neverAlignDifferences = Json.bool(m, "neverAlignDifferences", false);
        return r;
    }
}
