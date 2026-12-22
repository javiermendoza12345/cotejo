package app.cotejo.vfs;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/** Protects stored passwords with the Windows user account (DPAPI). Other systems never store them. */
public final class Secrets {
    private Secrets() {}

    public static boolean available() { return LocalFile.WINDOWS; }

    public static String protect(String clear) throws IOException {
        return run("$b=[Convert]::FromBase64String([Console]::In.ReadToEnd());Add-Type -AssemblyName System.Security;"
                + "[Convert]::ToBase64String([Security.Cryptography.ProtectedData]::Protect($b,$null,'CurrentUser'))", Base64.getEncoder().encodeToString(clear.getBytes(StandardCharsets.UTF_8)));
    }

    public static String unprotect(String secret) throws IOException {
        String r = run("$b=[Convert]::FromBase64String([Console]::In.ReadToEnd());Add-Type -AssemblyName System.Security;"
                + "[Convert]::ToBase64String([Security.Cryptography.ProtectedData]::Unprotect($b,$null,'CurrentUser'))", secret);
        return new String(Base64.getDecoder().decode(r), StandardCharsets.UTF_8);
    }

    /** The value travels through standard input so it never shows up in the process list. */
    private static String run(String script, String input) throws IOException {
        if (!available()) throw new IOException("Solo Windows puede guardar contraseñas cifradas");
        Process p = new ProcessBuilder("powershell", "-NoProfile", "-NonInteractive", "-Command", script).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        p.getOutputStream().write(input.getBytes(StandardCharsets.US_ASCII));
        p.getOutputStream().close();
        String r = new String(p.getInputStream().readAllBytes(), StandardCharsets.US_ASCII).trim();
        try { if (p.waitFor() != 0 || r.isEmpty()) throw new IOException("No se pudo cifrar o descifrar la contraseña guardada"); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IOException(e); }
        return r;
    }
}
