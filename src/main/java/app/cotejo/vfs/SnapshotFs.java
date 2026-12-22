package app.cotejo.vfs;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.CRC32;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/** Saved folder structure: names, sizes, dates and optionally CRCs, without content. */
public final class SnapshotFs extends RemoteFs {
    private static final String HEADER = "COTEJO-SNAPSHOT 1";
    private final VFile source;
    private final Map<String, List<Entry>> dirs = new TreeMap<>();

    SnapshotFs(VFile f) throws IOException {
        source = f;
        dirs.put("/", new ArrayList<>());
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new GZIPInputStream(f.read()), StandardCharsets.UTF_8))) {
            if (!HEADER.equals(r.readLine())) throw new IOException("No es una instantánea de Cotejo: " + f.path());
            for (String s; (s = r.readLine()) != null;) {
                String[] p = s.split("\t");
                if (p.length < 6) continue;
                boolean d = p[1].equals("D");
                if (d) dirs.computeIfAbsent(p[0], k -> new ArrayList<>());
                dirs.computeIfAbsent(parentOf(p[0]), k -> new ArrayList<>()).add(new Entry(p[0].substring(p[0].lastIndexOf('/') + 1), d, Long.parseLong(p[2]), Long.parseLong(p[3]), p[5].equals("-") ? "" : p[5], Long.parseLong(p[4])));
            }
        }
    }

    @Override public String uri() { return source.path() + "!"; }
    @Override public List<Entry> list(String path) { return dirs.getOrDefault(path, List.of()); }
    @Override public InputStream read(String path) throws IOException { throw new IOException("Una instantánea no guarda el contenido de los archivos"); }
    @Override public boolean readOnly() { return true; }
    @Override public boolean hasContent() { return false; }

    public static void save(VFile folder, File target, boolean crc) throws IOException {
        try (Writer w = new OutputStreamWriter(new GZIPOutputStream(Files.newOutputStream(target.toPath())), StandardCharsets.UTF_8)) {
            w.write(HEADER + "\n");
            walk(folder, "/", w, crc);
        }
    }

    private static void walk(VFile f, String path, Writer w, boolean crc) throws IOException {
        for (VFile c : f.list()) {
            String p = join(path, c.name());
            long k = -1;
            if (crc && !c.isDirectory() && !c.isLink()) k = c.crc() >= 0 ? c.crc() : crcOf(c);
            w.write(p + "\t" + (c.isDirectory() ? "D" : "F") + "\t" + c.size() + "\t" + c.modified() + "\t" + k + "\t" + (c.attributes().isEmpty() ? "-" : c.attributes()) + "\n");
            if (c.isDirectory()) walk(c, p, w, crc);
        }
    }

    public static long crcOf(VFile f) throws IOException {
        CRC32 c = new CRC32();
        byte[] b = new byte[1 << 16];
        try (InputStream in = f.read()) { for (int n; (n = in.read(b)) > 0;) c.update(b, 0, n); }
        return c.getValue();
    }
}
