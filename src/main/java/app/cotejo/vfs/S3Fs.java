package app.cotejo.vfs;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublisher;
import java.net.http.HttpRequest.BodyPublishers;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/** Amazon S3 and compatible services, signed with AWS Signature Version 4. */
final class S3Fs extends RemoteFs {
    private static final String EMPTY = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";
    private final Profile p;
    private final String uri, base, prefix;

    S3Fs(Profile p, String uri) throws IOException {
        this.p = p;
        this.uri = uri;
        if (p.bucket.isBlank()) throw new IOException("Falta el nombre del bucket");
        // Path-style addressing also works for compatible servers and names with dots.
        String host = p.host.isBlank() ? "https://s3." + p.region + ".amazonaws.com" : p.host.contains("://") ? p.host : "https://" + p.host + (p.port > 0 ? ":" + p.port : "");
        base = host + "/" + Http.enc(p.bucket);
        prefix = normalize(p.basePath).equals("/") ? "" : normalize(p.basePath);
        if (p.user.isBlank()) throw new IOException("Para S3 cree un perfil de conexión con la clave de acceso (Herramientas > Perfiles)");
    }

    @Override public String uri() { return uri; }

    /** Pure function so the signature can be checked against the published AWS examples. */
    static String sign(String method, String path, String query, Map<String, String> headers, String payload, String date, String region, String access, String secret) throws IOException {
        try {
            StringBuilder c = new StringBuilder(method + "\n" + path + "\n" + query + "\n"), names = new StringBuilder();
            for (Map.Entry<String, String> h : new TreeMap<>(headers).entrySet()) {
                c.append(h.getKey()).append(':').append(h.getValue().trim()).append('\n');
                names.append(names.length() > 0 ? ";" : "").append(h.getKey());
            }
            c.append('\n').append(names).append('\n').append(payload);
            String scope = date.substring(0, 8) + "/" + region + "/s3/aws4_request";
            String s = "AWS4-HMAC-SHA256\n" + date + "\n" + scope + "\n" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(c.toString().getBytes(StandardCharsets.UTF_8)));
            byte[] k = ("AWS4" + secret).getBytes(StandardCharsets.UTF_8);
            for (String x : new String[] {date.substring(0, 8), region, "s3", "aws4_request", s}) {
                Mac m = Mac.getInstance("HmacSHA256");
                m.init(new SecretKeySpec(k, "HmacSHA256"));
                k = m.doFinal(x.getBytes(StandardCharsets.UTF_8));
            }
            return "AWS4-HMAC-SHA256 Credential=" + access + "/" + scope + ",SignedHeaders=" + names + ",Signature=" + HexFormat.of().formatHex(k);
        } catch (GeneralSecurityException e) {
            throw new IOException(e);
        }
    }

    private HttpRequest req(String method, String key, TreeMap<String, String> query, BodyPublisher body, String hash, Map<String, String> extra) throws IOException {
        StringBuilder q = new StringBuilder();
        for (Map.Entry<String, String> e : query.entrySet()) q.append(q.length() > 0 ? "&" : "").append(Http.enc(e.getKey())).append('=').append(Http.enc(e.getValue()));
        String url = base + Http.path(key);
        URI u = URI.create(url);
        String date = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC).format(Instant.now());
        Map<String, String> h = new TreeMap<>(extra);
        h.put("host", u.getPort() > 0 ? u.getHost() + ":" + u.getPort() : u.getHost());
        h.put("x-amz-date", date);
        h.put("x-amz-content-sha256", hash);
        String sig = sign(method, u.getRawPath(), q.toString(), h, hash, date, p.region, p.user, p.resolvePassword(true));
        HttpRequest.Builder r = Http.request(q.length() > 0 ? url + "?" + q : url).method(method, body).header("Authorization", sig);
        h.forEach((k, v) -> { if (!k.equals("host")) r.header(k, v); });
        return r.build();
    }

    private HttpRequest simple(String method, String key) throws IOException { return req(method, key, new TreeMap<>(), BodyPublishers.noBody(), EMPTY, Map.of()); }

    private List<Entry> query(String pre, boolean deep) throws IOException {
        List<Entry> r = new ArrayList<>();
        String token = null;
        do {
            TreeMap<String, String> q = new TreeMap<>();
            q.put("list-type", "2");
            q.put("prefix", pre);
            if (!deep) q.put("delimiter", "/");
            if (token != null) q.put("continuation-token", token);
            Document d = CliFs.xml(Http.send(req("GET", "/", q, BodyPublishers.noBody(), EMPTY, Map.of())).body());
            NodeList c = d.getElementsByTagNameNS("*", "Contents");
            for (int i = 0; i < c.getLength(); i++) {
                Element e = (Element) c.item(i);
                String k = tag(e, "Key");
                if (!deep && k.equals(pre)) continue;
                r.add(new Entry(deep ? k : k.substring(pre.length()), false, Long.parseLong(tag(e, "Size")), Instant.parse(tag(e, "LastModified")).toEpochMilli()));
            }
            NodeList f = d.getElementsByTagNameNS("*", "CommonPrefixes");
            for (int i = 0; i < f.getLength(); i++) { String k = tag((Element) f.item(i), "Prefix"); r.add(new Entry(k.substring(pre.length(), k.length() - 1), true, 0, 0)); }
            NodeList t = d.getElementsByTagNameNS("*", "NextContinuationToken");
            token = t.getLength() > 0 ? t.item(0).getTextContent() : null;
        } while (token != null);
        return r;
    }

    private static String tag(Element e, String n) { return e.getElementsByTagNameNS("*", n).item(0).getTextContent(); }

    /** Object key without the leading slash. */
    private String key(String path) { return (prefix + path).substring(1); }

    @Override public List<Entry> list(String path) throws IOException { String k = path.equals("/") ? (prefix.isEmpty() ? "" : key("/")) : key(path) + "/"; return query(k, false); }
    @Override public InputStream read(String path) throws IOException { return Http.spool(Http.send(simple("GET", "/" + key(path))).body()); }

    @Override public void write(String path, File c, long modified) throws IOException {
        if (c.length() > 5L << 30) throw new IOException("S3 no admite más de 5 GB en una sola carga");
        MessageDigest md;
        try { md = MessageDigest.getInstance("SHA-256"); } catch (GeneralSecurityException e) { throw new IOException(e); }
        try (InputStream in = Files.newInputStream(c.toPath())) { byte[] b = new byte[1 << 16]; for (int n; (n = in.read(b)) > 0;) md.update(b, 0, n); }
        Http.text(req("PUT", "/" + key(path), new TreeMap<>(), BodyPublishers.ofFile(c.toPath()), HexFormat.of().formatHex(md.digest()), Map.of()));
    }

    @Override public void mkdir(String path) throws IOException { Http.text(req("PUT", "/" + key(path) + "/", new TreeMap<>(), BodyPublishers.noBody(), EMPTY, Map.of())); }

    @Override public void delete(String path, boolean dir) throws IOException {
        if (!dir) { Http.text(simple("DELETE", "/" + key(path))); return; }
        for (Entry e : query(key(path) + "/", true)) Http.text(simple("DELETE", "/" + e.name()));
    }

    @Override public void rename(String a, String b) throws IOException {
        Entry s = stat(a);
        if (s == null) throw new IOException("No existe: " + a);
        if (stat(b) != null) throw new IOException("Ya existe: " + b);
        if (!s.dir()) { copy(key(a), key(b)); Http.text(simple("DELETE", "/" + key(a))); return; }
        List<Entry> all = query(key(a) + "/", true);
        for (Entry e : all) copy(e.name(), key(b) + e.name().substring(key(a).length()));
        for (Entry e : all) Http.text(simple("DELETE", "/" + e.name()));
    }

    private void copy(String from, String to) throws IOException {
        String r = Http.text(req("PUT", "/" + to, new TreeMap<>(), BodyPublishers.noBody(), EMPTY, Map.of("x-amz-copy-source", "/" + Http.enc(p.bucket) + Http.path("/" + from))));
        // S3 can report a failed copy inside a 200 answer.
        if (r.contains("<Error>")) throw new IOException("S3 no pudo copiar " + from);
    }
}
