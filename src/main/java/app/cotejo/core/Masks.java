package app.cotejo.core;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Wildcard masks separated by semicolons (* and ?), case-insensitive. */
public final class Masks {
    private static final Map<String, Pattern> CACHE = new ConcurrentHashMap<>();

    private Masks() {}

    public static boolean matches(String masks, String name) {
        if (masks == null || masks.isBlank()) return false;
        for (String m : masks.split("[;\\n]")) {
            m = m.trim();
            if (!m.isEmpty() && one(m).matcher(name).matches()) return true;
        }
        return false;
    }

    private static Pattern one(String mask) {
        return CACHE.computeIfAbsent(mask, m -> {
            if (m.equals("*.*")) m = "*";
            StringBuilder b = new StringBuilder();
            for (char c : m.toCharArray()) {
                if (c == '*') b.append("(.*)");
                else if (c == '?') b.append("(.)");
                else b.append(Pattern.quote(String.valueOf(c)));
            }
            return Pattern.compile(b.toString(), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.DOTALL);
        });
    }

    /** Translates a name with a mask pair, e.g. "a*.gif" to "b*.png". Returns null if it does not match. */
    public static String translate(String from, String to, String name) {
        Matcher m = one(from.trim()).matcher(name);
        if (!m.matches()) return null;
        StringBuilder b = new StringBuilder();
        int g = 1;
        for (char c : to.trim().toCharArray()) {
            if (c == '*' || c == '?') b.append(g <= m.groupCount() ? m.group(g++) : "");
            else b.append(c);
        }
        return b.toString();
    }
}
