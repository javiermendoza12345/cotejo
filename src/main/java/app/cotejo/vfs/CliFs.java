package app.cotejo.vfs;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/** Read-only views of version control history through the installed command line clients. */
abstract class CliFs extends RemoteFs {
    @Override public boolean readOnly() { return true; }

    static InputStream run(File dir, String... cmd) throws IOException {
        File out = Temp.file(), err = Temp.file();
        try {
            Process p;
            try { p = new ProcessBuilder(cmd).directory(dir).redirectOutput(out).redirectError(err).start(); }
            catch (IOException e) { throw new IOException("No se encontró el programa \"" + cmd[0] + "\"; instálelo y agréguelo al PATH"); }
            p.getOutputStream().close();
            if (p.waitFor() != 0) throw new IOException(cmd[0] + ": " + Files8.text(err).trim());
            return spooled(out);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException(e);
        } finally {
            Temp.delete(err);
        }
    }

    private static final class Files8 {
        static String text(File f) throws IOException { return new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8); }
    }

    static Document xml(InputStream in) throws IOException {
        try (in) {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            // Remote answers are untrusted: no DTDs, no external entities.
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            f.setNamespaceAware(true);
            return f.newDocumentBuilder().parse(in);
        } catch (javax.xml.parsers.ParserConfigurationException | org.xml.sax.SAXException e) {
            throw new IOException("Respuesta XML no válida: " + e.getMessage());
        }
    }

    static final class Svn extends CliFs {
        private final String url, uri;
        Svn(String url, String uri) throws IOException {
            if (url.startsWith("-")) throw new IOException("Dirección no válida");
            this.url = url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
            this.uri = uri.endsWith("/") ? uri.substring(0, uri.length() - 1) : uri;
        }
        @Override public String uri() { return uri + "!"; }

        private String at(String path) {
            StringBuilder b = new StringBuilder(url);
            for (String s : path.split("/")) if (!s.isEmpty()) b.append('/').append(java.net.URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20"));
            // The trailing @ stops "@" in names from being read as a revision.
            return b.append('@').toString();
        }

        @Override public List<Entry> list(String path) throws IOException {
            List<Entry> r = new ArrayList<>();
            NodeList l = xml(run(null, "svn", "list", "--xml", "--non-interactive", at(path))).getElementsByTagName("entry");
            for (int i = 0; i < l.getLength(); i++) {
                Element e = (Element) l.item(i);
                boolean d = e.getAttribute("kind").equals("dir");
                NodeList s = e.getElementsByTagName("size"), t = e.getElementsByTagName("date");
                r.add(new Entry(e.getElementsByTagName("name").item(0).getTextContent(), d, s.getLength() > 0 ? Long.parseLong(s.item(0).getTextContent()) : 0,
                        t.getLength() > 0 ? Instant.parse(t.item(0).getTextContent()).toEpochMilli() : 0));
            }
            return r;
        }

        @Override public InputStream read(String path) throws IOException { return run(null, "svn", "cat", "--non-interactive", at(path)); }
    }

    /** Files of a Git revision below a folder of a working copy. */
    static final class Git extends CliFs {
        private final File dir;
        private final String rev;
        private final Map<String, List<Entry>> tree = new HashMap<>();
        private final Map<String, String> blobs = new LinkedHashMap<>();

        Git(String folder, String rev) throws IOException {
            dir = new File(folder);
            this.rev = java.net.URLDecoder.decode(rev, StandardCharsets.UTF_8);
            if (this.rev.startsWith("-") || !dir.isDirectory()) throw new IOException("Revisión o carpeta de Git no válida");
            String commit = new String(run(dir, "git", "rev-parse", "--verify", this.rev + "^{commit}").readAllBytes(), StandardCharsets.US_ASCII).trim();
            long time = Long.parseLong(new String(run(dir, "git", "show", "-s", "--format=%ct", commit).readAllBytes(), StandardCharsets.US_ASCII).trim()) * 1000;
            String out = new String(run(dir, "git", "ls-tree", "-r", "-l", "-z", commit).readAllBytes(), StandardCharsets.UTF_8);
            tree.put("/", new ArrayList<>());
            for (String s : out.split("\0")) {
                int t = s.indexOf('\t');
                if (t < 0) continue;
                String[] m = s.substring(0, t).trim().split("\\s+");
                if (!m[1].equals("blob")) continue;
                String p = "/" + s.substring(t + 1);
                for (String q = p; !q.equals("/"); q = parentOf(q)) {
                    boolean file = q.equals(p);
                    String par = parentOf(q);
                    boolean known = tree.containsKey(par);
                    if (!file && tree.containsKey(q + "\0")) break;
                    if (!file) tree.put(q + "\0", List.of());
                    if (!known) tree.put(par, new ArrayList<>());
                    tree.get(par).add(new Entry(q.substring(q.lastIndexOf('/') + 1), !file, file ? Long.parseLong(m[3]) : 0, time));
                }
                blobs.put(p, m[2]);
            }
        }

        @Override public String uri() { return "git://" + java.net.URLEncoder.encode(rev, StandardCharsets.UTF_8) + "/" + dir.getPath().replace('\\', '/').replaceFirst("^/", "") + "!"; }
        @Override public List<Entry> list(String path) { return tree.getOrDefault(path, List.of()); }
        @Override public InputStream read(String path) throws IOException {
            String b = blobs.get(path);
            if (b == null) throw new IOException("No existe en la revisión " + rev + ": " + path);
            return run(dir, "git", "cat-file", "blob", b);
        }
    }
}
