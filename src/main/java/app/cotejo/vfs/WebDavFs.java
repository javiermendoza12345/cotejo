package app.cotejo.vfs;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/** WebDAV folders (Nextcloud, SharePoint, Apache, IIS...). */
final class WebDavFs extends RemoteFs {
    private static final String BODY = "<?xml version=\"1.0\"?><d:propfind xmlns:d=\"DAV:\"><d:prop><d:resourcetype/><d:getcontentlength/><d:getlastmodified/></d:prop></d:propfind>";
    private final Profile p;
    private final String uri, base;
    private String auth;

    WebDavFs(Profile p, String uri) throws IOException {
        this.p = p;
        this.uri = uri;
        String h = p.host.contains("://") ? p.host : "https://" + p.host + (p.port > 0 ? ":" + p.port : "");
        String b = normalize(p.basePath);
        base = (h.endsWith("/") ? h.substring(0, h.length() - 1) : h) + (b.equals("/") ? "" : Http.path(b));
        if (h.startsWith("http://") && !p.user.isEmpty() && !Vfs.prompter.confirm("La dirección " + h + " no usa cifrado y la contraseña viajaría en claro. ¿Continuar?")) throw new IOException("Conexión cancelada");
    }

    @Override public String uri() { return uri; }

    private synchronized HttpRequest.Builder req(String path) throws IOException {
        HttpRequest.Builder r = Http.request(base + Http.path(path));
        if (!p.user.isEmpty()) {
            if (auth == null) auth = "Basic " + Base64.getEncoder().encodeToString((p.user + ":" + p.resolvePassword(true)).getBytes(StandardCharsets.UTF_8));
            r.header("Authorization", auth);
        }
        return r;
    }

    private List<Entry> propfind(String path, String depth) throws IOException {
        HttpResponse<InputStream> a = Http.send(req(path).header("Depth", depth).header("Content-Type", "application/xml").method("PROPFIND", BodyPublishers.ofString(BODY)).build(), 404);
        if (a.statusCode() == 404) { a.body().close(); return null; }
        List<Entry> r = new ArrayList<>();
        String self = trim(URLDecoder.decode(URI.create(base + Http.path(path)).getRawPath().replace("+", "%2B"), StandardCharsets.UTF_8));
        NodeList l = CliFs.xml(a.body()).getElementsByTagNameNS("DAV:", "response");
        for (int i = 0; i < l.getLength(); i++) {
            Element e = (Element) l.item(i);
            String href = e.getElementsByTagNameNS("DAV:", "href").item(0).getTextContent().trim();
            if (href.contains("://")) href = href.substring(href.indexOf('/', href.indexOf("://") + 3));
            href = trim(URLDecoder.decode(href.replace("+", "%2B"), StandardCharsets.UTF_8));
            if (depth.equals("1") && href.equals(self)) continue;
            NodeList len = e.getElementsByTagNameNS("DAV:", "getcontentlength"), mod = e.getElementsByTagNameNS("DAV:", "getlastmodified");
            long time = 0;
            if (mod.getLength() > 0) try { time = ZonedDateTime.parse(mod.item(0).getTextContent().trim(), DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli(); } catch (RuntimeException ignored) { }
            String s = len.getLength() > 0 ? len.item(0).getTextContent().trim() : "";
            r.add(new Entry(href.substring(href.lastIndexOf('/') + 1), e.getElementsByTagNameNS("DAV:", "collection").getLength() > 0, s.isEmpty() ? 0 : Long.parseLong(s), time));
        }
        return r;
    }

    private static String trim(String s) { return s.length() > 1 && s.endsWith("/") ? s.substring(0, s.length() - 1) : s; }

    @Override public List<Entry> list(String path) throws IOException {
        List<Entry> r = propfind(path.equals("/") ? "/" : path + "/", "1");
        if (r == null) throw new IOException("No existe la carpeta " + path);
        return r;
    }

    @Override public Entry stat(String path) throws IOException {
        if (path.equals("/")) return new Entry("", true, 0, 0);
        List<Entry> r = propfind(path, "0");
        return r == null || r.isEmpty() ? null : r.get(0);
    }

    @Override public InputStream read(String path) throws IOException { return Http.spool(Http.send(req(path).GET().build()).body()); }

    @Override public void write(String path, File c, long modified) throws IOException {
        HttpRequest.Builder r = req(path).PUT(BodyPublishers.ofFile(c.toPath()));
        // Understood by Nextcloud and ownCloud; others ignore it.
        if (modified > 0) r.header("X-OC-Mtime", String.valueOf(modified / 1000));
        Http.text(r.build());
    }

    @Override public void mkdir(String path) throws IOException { Http.text(req(path + "/").method("MKCOL", BodyPublishers.noBody()).build()); }
    @Override public void delete(String path, boolean dir) throws IOException { Http.text(req(dir ? path + "/" : path).DELETE().build()); }
    @Override public void rename(String a, String b) throws IOException { Http.text(req(a).header("Destination", base + Http.path(b)).header("Overwrite", "F").method("MOVE", BodyPublishers.noBody()).build()); }
}
