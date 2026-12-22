package app.cotejo.vfs;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;

/** Small helper over the JDK HTTP client. */
final class Http {
    private static final HttpClient CLIENT = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).followRedirects(HttpClient.Redirect.NEVER).build();
    /** For download links that redirect to another host; never used with credentials. */
    private static final HttpClient REDIRECTING = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).followRedirects(HttpClient.Redirect.NORMAL).build();

    private Http() {}

    static HttpRequest.Builder request(String url) throws IOException {
        try { return HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofMinutes(10)); } catch (IllegalArgumentException e) { throw new IOException("Dirección no válida: " + url); }
    }

    static HttpResponse<InputStream> send(HttpRequest r, int... accepted) throws IOException {
        try {
            HttpResponse<InputStream> a = CLIENT.send(r, HttpResponse.BodyHandlers.ofInputStream());
            int s = a.statusCode();
            if (s >= 200 && s < 300) return a;
            for (int x : accepted) if (x == s) return a;
            String body;
            try (InputStream in = a.body()) { body = new String(in.readNBytes(600), StandardCharsets.UTF_8).replaceAll("<[^>]*>", " ").replaceAll("\\s+", " ").trim(); }
            throw new IOException(s == 401 || s == 403 ? "Acceso denegado (" + s + ") en " + r.uri().getHost() + " " + body : "Error HTTP " + s + " en " + r.uri().getHost() + ": " + body);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new java.io.InterruptedIOException("Cancelado");
        }
    }

    static String text(HttpRequest r, int... accepted) throws IOException { try (InputStream in = send(r, accepted).body()) { return new String(in.readAllBytes(), StandardCharsets.UTF_8); } }

    static InputStream follow(String url) throws IOException {
        try {
            HttpResponse<InputStream> a = REDIRECTING.send(request(url).build(), HttpResponse.BodyHandlers.ofInputStream());
            if (a.statusCode() != 200) { a.body().close(); throw new IOException("Error HTTP " + a.statusCode() + " al descargar"); }
            return a.body();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new java.io.InterruptedIOException("Cancelado");
        }
    }

    static InputStream spool(InputStream in) throws IOException {
        File t = Temp.file();
        try (in) { Files.copy(in, t.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING); } catch (IOException e) { Temp.delete(t); throw e; }
        return RemoteFs.spooled(t);
    }

    /** RFC 3986 encoding of a path, keeping the slashes. */
    static String path(String p) {
        StringBuilder b = new StringBuilder();
        for (String s : p.split("/", -1)) b.append(b.length() == 0 && s.isEmpty() ? "" : enc(s)).append('/');
        b.setLength(b.length() - 1);
        return b.toString();
    }

    static String enc(String s) { return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20").replace("*", "%2A").replace("%7E", "~"); }
}
