package app.cotejo.vfs;

/** Questions a connection may need to ask; the UI and the command line provide their own version. */
public interface Prompter {
    /** Returns null when cancelled. */
    String password(String message);
    boolean confirm(String message);

    Prompter CONSOLE = new Prompter() {
        @Override public String password(String m) {
            if (System.console() == null) return null;
            char[] c = System.console().readPassword("%s: ", m);
            return c == null ? null : new String(c);
        }
        @Override public boolean confirm(String m) {
            if (System.console() == null) return false;
            String r = System.console().readLine("%s (s/n): ", m);
            return r != null && r.trim().toLowerCase().startsWith("s");
        }
    };
}
