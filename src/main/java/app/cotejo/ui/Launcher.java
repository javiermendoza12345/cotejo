package app.cotejo.ui;

import app.cotejo.core.Json;
import app.cotejo.core.Settings;
import app.cotejo.vfs.Vfs;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.SecureRandom;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.SwingUtilities;

/** Starts the window, or hands the request to the one that is already open. */
public final class Launcher {
    private Launcher() {}

    private static File lock() { return new File(Settings.DIR, "instancia.txt"); }

    public static void start(String mode, String type, List<String> paths, boolean wait) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("mode", mode);
        r.put("type", type == null ? "" : type);
        r.put("paths", paths);
        if (!wait && forward(r)) return;
        SwingUtilities.invokeLater(() -> {
            Theme.install();
            Vfs.prompter = Ui.PROMPTER;
            Thread.setDefaultUncaughtExceptionHandler((t, e) -> { e.printStackTrace(); if (e instanceof OutOfMemoryError) SwingUtilities.invokeLater(() -> Ui.error(Ui.window(), e)); });
            MainFrame f = new MainFrame(wait);
            if (wait && paths.size() >= 4) f.exitCode(1);
            f.setVisible(true);
            if (!wait) { listen(f); if (!mode.equals("workspace")) f.reopen(); }
            handle(f, r);
        });
    }

    private static void handle(MainFrame f, Map<String, Object> r) {
        List<String> p = Json.strings(r, "paths");
        String type = Json.str(r, "type", "");
        switch (Json.str(r, "mode", "")) {
            case "edit" -> { if (p.isEmpty()) f.newView("edit"); else for (String s : p) f.pair("edit", s, ""); }
            case "patch" -> { for (String s : p) f.pair("patch", s, ""); }
            case "session" -> { for (String s : p) if (!f.openSession(s)) Ui.error(f, "No existe la sesión " + s); }
            case "workspace" -> { for (String s : p) if (!f.openWorkspace(s)) Ui.error(f, "No existe el espacio de trabajo " + s); }
            default -> {
                if (p.size() >= 3) f.merge(p.get(0), p.get(2), p.get(1), p.size() > 3 ? p.get(3) : "");
                else if (!p.isEmpty()) f.open(p.get(0), p.size() > 1 ? p.get(1) : "", type.isEmpty() ? null : type);
                else if (!type.isEmpty()) f.newView(type);
            }
        }
    }

    /** Only processes able to read the user's settings folder know the key, so other users cannot send requests. */
    private static void listen(MainFrame f) {
        try {
            ServerSocket s = new ServerSocket(0, 8, InetAddress.getLoopbackAddress());
            byte[] k = new byte[16];
            new SecureRandom().nextBytes(k);
            String key = java.util.HexFormat.of().formatHex(k);
            Settings.DIR.mkdirs();
            Files.writeString(lock().toPath(), s.getLocalPort() + "\n" + key);
            lock().deleteOnExit();
            Thread t = new Thread(() -> {
                while (true) {
                    try (Socket c = s.accept()) {
                        c.setSoTimeout(2000);
                        BufferedReader in = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8));
                        if (!key.equals(in.readLine())) continue;
                        Map<String, Object> r = Json.parseObject(in.readLine());
                        c.getOutputStream().write('1');
                        SwingUtilities.invokeLater(() -> { f.front(); handle(f, r); });
                    } catch (IOException | RuntimeException e) { if (s.isClosed()) return; }
                }
            }, "instance");
            t.setDaemon(true);
            t.start();
        } catch (IOException e) { System.err.println("Sin comunicación entre ventanas: " + e.getMessage()); }
    }

    private static boolean forward(Map<String, Object> r) {
        if (!lock().exists()) return false;
        try (Socket c = new Socket()) {
            String[] l = Files.readString(lock().toPath()).split("\n");
            c.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), Integer.parseInt(l[0].trim())), 500);
            c.setSoTimeout(3000);
            c.getOutputStream().write((l[1].trim() + "\n" + Json.write(r).replace("\r", "").replace("\n", " ") + "\n").getBytes(StandardCharsets.UTF_8));
            return c.getInputStream().read() == '1';
        } catch (IOException | RuntimeException e) { return false; }
    }
}
