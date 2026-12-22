package app.cotejo.vfs;

import static org.junit.jupiter.api.Assertions.*;

import app.cotejo.core.FileOps;
import app.cotejo.core.FolderCompare;
import app.cotejo.core.FolderOptions;
import app.cotejo.core.Task;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentSkipListMap;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Runs every remote storage against a server started by the test on this machine. */
class RemoteTest {
    @TempDir File dir;
    File local, served;

    @BeforeEach void setup() throws Exception {
        local = new File(dir, "local");
        served = new File(dir, "served");
        served.mkdirs();
        new File(local, "con espacio").mkdirs();
        Files.writeString(new File(local, "a.txt").toPath(), "hola");
        Files.writeString(new File(local, "con espacio/ñandú +#%.txt").toPath(), "contenido");
        Vfs.prompter = new Prompter() {
            @Override public String password(String m) { return "clave"; }
            @Override public boolean confirm(String m) { return true; }
        };
    }

    @AfterEach void close() { Vfs.closeAll(); Vfs.profiles.clear(); }

    private static Profile profile(String type, String host, int port) {
        Profile p = new Profile();
        p.name = "p";
        p.type = type;
        p.host = host;
        p.port = port;
        p.user = "yo";
        Vfs.profiles.add(p);
        return p;
    }

    /** Copy, compare, read, rename and delete through a connection. */
    private void exercise(String url) throws Exception {
        VFile root = Vfs.resolveFolder(url);
        assertTrue(root.list().isEmpty(), root.list().toString());
        Task t = new Task("c", x -> {});
        FileOps.copyAll(Vfs.resolve(local.getPath()), root, t);
        assertEquals(0, t.errors, t.log.toString());
        root = Vfs.resolveFolder(url);
        FolderOptions o = new FolderOptions();
        o.compareTime = false;
        o.content = FolderOptions.Content.BINARY;
        FolderCompare c = new FolderCompare(Vfs.resolve(local.getPath()), root, o, List.of());
        c.runAndWait();
        assertFalse(c.root.status.different(), () -> c.root.status + " " + c.root.children.stream().map(n -> n.name + "=" + n.status + n.children.stream().map(k -> k.name + "=" + k.status).toList()).toList());
        assertEquals(2, c.root.children.size());
        VFile f = Vfs.resolve(url + "/con espacio").child("ñandú +#%.txt");
        assertTrue(f.exists());
        assertEquals("contenido", new String(f.readAll(), StandardCharsets.UTF_8));
        f.rename("otro.txt");
        assertEquals("contenido", new String(Vfs.resolve(url + "/con espacio/otro.txt").readAll(), StandardCharsets.UTF_8));
        Vfs.writeBytes(Vfs.resolve(url + "/a.txt"), "cambio".getBytes());
        assertEquals("cambio", new String(Vfs.resolve(url + "/a.txt").readAll()));
        FileOps.remove(Vfs.resolve(url + "/con espacio"));
        assertFalse(Vfs.resolve(url + "/con espacio").exists());
        assertEquals(1, Vfs.resolveFolder(url).list().size());
    }

    @Test void sftp() throws Exception {
        var s = org.apache.sshd.server.SshServer.setUpDefaultServer();
        s.setHost("127.0.0.1");
        s.setPort(0);
        s.setKeyPairProvider(new org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider(new File(dir, "key").toPath()));
        s.setPasswordAuthenticator((u, p, x) -> u.equals("yo") && p.equals("clave"));
        s.setSubsystemFactories(List.of(new org.apache.sshd.sftp.server.SftpSubsystemFactory()));
        s.setFileSystemFactory(new org.apache.sshd.common.file.virtualfs.VirtualFileSystemFactory(served.toPath()));
        s.start();
        try { profile("sftp", "127.0.0.1", s.getPort()); exercise("profile://p"); } finally { Vfs.closeAll(); s.stop(true); }
    }

    @Test void ftp() throws Exception {
        var f = new org.apache.ftpserver.FtpServerFactory();
        var l = new org.apache.ftpserver.listener.ListenerFactory();
        l.setServerAddress("127.0.0.1");
        l.setPort(0);
        var listener = l.createListener();
        f.addListener("default", listener);
        var u = new org.apache.ftpserver.usermanager.impl.BaseUser();
        u.setName("yo");
        u.setPassword("clave");
        u.setHomeDirectory(served.getPath());
        u.setAuthorities(List.of(new org.apache.ftpserver.usermanager.impl.WritePermission()));
        f.getUserManager().save(u);
        var s = f.createServer();
        s.start();
        try { profile("ftp", "127.0.0.1", listener.getPort()); exercise("profile://p"); } finally { Vfs.closeAll(); s.stop(); }
    }

    private interface Handler { void handle(HttpExchange e, String path) throws Exception; }

    private static HttpServer http(Handler h) throws IOException {
        HttpServer s = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
        s.createContext("/", e -> {
            try { h.handle(e, URLDecoder.decode(e.getRequestURI().getRawPath().replace("+", "%2B"), StandardCharsets.UTF_8)); }
            catch (Exception x) { x.printStackTrace(); answer(e, 500, x.toString()); }
        });
        s.setExecutor(java.util.concurrent.Executors.newCachedThreadPool(r -> { Thread t = new Thread(r); t.setDaemon(true); return t; }));
        s.start();
        return s;
    }

    private static void answer(HttpExchange e, int code, String body) throws IOException { answer(e, code, body.getBytes(StandardCharsets.UTF_8)); }
    private static void answer(HttpExchange e, int code, byte[] b) throws IOException { e.getRequestBody().readAllBytes(); e.sendResponseHeaders(code, b.length == 0 ? -1 : b.length); if (b.length > 0) e.getResponseBody().write(b); e.close(); }

    private static String enc(String s) { StringBuilder b = new StringBuilder(); for (String x : s.split("/", -1)) b.append(b.length() > 0 || s.startsWith("/") && b.length() == 0 && x.isEmpty() ? "/" : "").append(java.net.URLEncoder.encode(x, StandardCharsets.UTF_8).replace("+", "%20")); return b.toString().replace("//", "/"); }

    @Test void webdav() throws Exception {
        HttpServer s = http((e, path) -> {
            if (!("Basic " + java.util.Base64.getEncoder().encodeToString("yo:clave".getBytes())).equals(e.getRequestHeaders().getFirst("Authorization"))) { answer(e, 401, ""); return; }
            Path f = served.toPath().resolve(path.substring(1));
            switch (e.getRequestMethod()) {
                case "PROPFIND" -> {
                    if (!Files.exists(f)) { answer(e, 404, ""); return; }
                    List<Path> l = new ArrayList<>(List.of(f));
                    if ("1".equals(e.getRequestHeaders().getFirst("Depth")) && Files.isDirectory(f)) try (var d = Files.list(f)) { d.forEach(l::add); }
                    StringBuilder b = new StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?><D:multistatus xmlns:D=\"DAV:\">");
                    for (Path x : l) {
                        String rel = "/" + served.toPath().relativize(x).toString().replace('\\', '/');
                        b.append("<D:response><D:href>").append(enc(rel)).append(Files.isDirectory(x) && !rel.equals("/") ? "/" : "").append("</D:href><D:propstat><D:prop><D:resourcetype>").append(Files.isDirectory(x) ? "<D:collection/>" : "").append("</D:resourcetype><D:getcontentlength>").append(Files.isDirectory(x) ? "" : Files.size(x))
                                .append("</D:getcontentlength><D:getlastmodified>").append(DateTimeFormatter.RFC_1123_DATE_TIME.format(Files.getLastModifiedTime(x).toInstant().atZone(ZoneOffset.UTC))).append("</D:getlastmodified></D:prop></D:propstat></D:response>");
                    }
                    answer(e, 207, b + "</D:multistatus>");
                }
                case "GET" -> answer(e, 200, Files.readAllBytes(f));
                case "PUT" -> { Files.write(f, e.getRequestBody().readAllBytes()); answer(e, 201, ""); }
                case "MKCOL" -> { Files.createDirectory(f); answer(e, 201, ""); }
                case "MOVE" -> { String d = e.getRequestHeaders().getFirst("Destination"); d = URLDecoder.decode(java.net.URI.create(d).getRawPath().replace("+", "%2B"), StandardCharsets.UTF_8); Files.move(f, served.toPath().resolve(d.substring(1))); answer(e, 201, ""); }
                case "DELETE" -> { try (var w = Files.walk(f)) { for (Path x : w.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(x); } answer(e, 204, ""); }
                default -> answer(e, 405, "");
            }
        });
        try { profile("webdav", "http://127.0.0.1:" + s.getAddress().getPort(), 0); exercise("profile://p"); } finally { s.stop(0); }
    }

    @Test void s3() throws Exception {
        Map<String, byte[]> store = new ConcurrentSkipListMap<>();
        HttpServer s = http((e, path) -> {
            String a = e.getRequestHeaders().getFirst("Authorization"), q = e.getRequestURI().getRawQuery() == null ? "" : e.getRequestURI().getRawQuery();
            // The server signs the request again from what it received, as the real service does.
            Map<String, String> h = new TreeMap<>();
            for (String n : a.replaceAll(".*SignedHeaders=([^,]+),.*", "$1").split(";")) h.put(n, e.getRequestHeaders().getFirst(n));
            if (!a.equals(S3Fs.sign(e.getRequestMethod(), e.getRequestURI().getRawPath(), q, h, h.get("x-amz-content-sha256"), h.get("x-amz-date"), "us-east-1", "yo", "clave"))) { answer(e, 403, "<Error><Code>SignatureDoesNotMatch</Code></Error>"); return; }
            String k = path.substring("/cubo/".length());
            switch (e.getRequestMethod()) {
                case "GET" -> {
                    if (!k.isEmpty()) { byte[] b = store.get(k); answer(e, b == null ? 404 : 200, b == null ? new byte[0] : b); return; }
                    Map<String, String> m = new TreeMap<>();
                    for (String x : q.split("&")) m.put(x.substring(0, x.indexOf('=')), URLDecoder.decode(x.substring(x.indexOf('=') + 1), StandardCharsets.UTF_8));
                    String pre = m.getOrDefault("prefix", "");
                    TreeSet<String> dirs = new TreeSet<>();
                    StringBuilder b = new StringBuilder("<ListBucketResult xmlns=\"http://s3.amazonaws.com/doc/2006-03-01/\">");
                    for (var x : store.entrySet()) {
                        if (!x.getKey().startsWith(pre)) continue;
                        int cut = x.getKey().indexOf('/', pre.length());
                        if (m.containsKey("delimiter") && cut >= 0) { dirs.add(x.getKey().substring(0, cut + 1)); continue; }
                        b.append("<Contents><Key>").append(x.getKey()).append("</Key><LastModified>").append(Instant.now()).append("</LastModified><Size>").append(x.getValue().length).append("</Size></Contents>");
                    }
                    for (String d : dirs) b.append("<CommonPrefixes><Prefix>").append(d).append("</Prefix></CommonPrefixes>");
                    answer(e, 200, b + "</ListBucketResult>");
                }
                case "PUT" -> {
                    String from = e.getRequestHeaders().getFirst("x-amz-copy-source");
                    store.put(k, from != null ? store.get(URLDecoder.decode(from, StandardCharsets.UTF_8).substring("/cubo/".length())) : e.getRequestBody().readAllBytes());
                    answer(e, 200, "<ok/>");
                }
                case "DELETE" -> { store.remove(k); answer(e, 204, ""); }
                default -> answer(e, 405, "");
            }
        });
        try { profile("s3", "http://127.0.0.1:" + s.getAddress().getPort(), 0).bucket = "cubo"; exercise("profile://p"); } finally { s.stop(0); }
    }

    /** Published example of the AWS documentation: GET Object with a range. */
    @Test void s3SignatureMatchesTheAwsExample() throws Exception {
        String empty = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";
        String s = S3Fs.sign("GET", "/test.txt", "", new TreeMap<>(Map.of("host", "examplebucket.s3.amazonaws.com", "range", "bytes=0-9", "x-amz-content-sha256", empty, "x-amz-date", "20130524T000000Z")), empty, "20130524T000000Z", "us-east-1", "AKIAIOSFODNN7EXAMPLE", "wJalrXUtnFEMI/K7MDENG/bPxRfiCYEXAMPLEKEY");
        assertTrue(s.endsWith("Signature=f0e8bdb87c964420e857bd35b5d6ed310bd44f0170aba48dd91039c6036bdb41"), s);
    }

    @Test void git() throws Exception {
        File g = new File(dir, "repo");
        g.mkdirs();
        try { run(g, "git", "init", "-q"); } catch (IOException e) { org.junit.jupiter.api.Assumptions.abort("git no está instalado"); }
        Files.createDirectories(new File(g, "sub").toPath());
        Files.writeString(new File(g, "sub/año.txt").toPath(), "uno\n");
        run(g, "git", "add", ".");
        run(g, "git", "-c", "user.name=t", "-c", "user.email=t@example.com", "-c", "commit.gpgsign=false", "commit", "-q", "-m", "x");
        Files.writeString(new File(g, "sub/año.txt").toPath(), "dos\n");
        VFile old = Vfs.resolveFolder("git://HEAD/" + g.getPath().replace('\\', '/'));
        assertEquals("uno\n", new String(old.list().get(0).list().get(0).readAll(), StandardCharsets.UTF_8));
        assertEquals("sub/año.txt".substring(4), old.list().get(0).list().get(0).name());
    }

    private static void run(File d, String... c) throws Exception { Process p = new ProcessBuilder(c).directory(d).redirectErrorStream(true).start(); String o = new String(p.getInputStream().readAllBytes()); assertEquals(0, p.waitFor(), o); }

    @Test void passwordsAreEncrypted() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(Secrets.available());
        String s = Secrets.protect("clave ñ");
        assertFalse(s.contains("clave"));
        assertEquals("clave ñ", Secrets.unprotect(s));
    }
}
