package app.cotejo.vfs;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry;
import org.apache.commons.compress.archivers.sevenz.SevenZFile;
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream;
import org.apache.commons.compress.archivers.zip.ZipFile;
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream;
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream;
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream;
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream;
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream;
import org.apache.commons.compress.compressors.xz.XZCompressorOutputStream;

/** Archives seen as folders. Changes are collected and written in one pass by {@link #flush}. */
final class ArchiveFs extends RemoteFs {
    private enum Format { ZIP, TAR, SEVENZ, SINGLE }

    private static final class Node {
        Entry entry;
        /** New content waiting to be stored, or extracted content of a sequential archive. */
        File content;
        boolean changed;
        String original;
        int mode;
    }

    private final VFile container;
    private final Format format;
    private final String compression;
    private final TreeMap<String, Node> nodes = new TreeMap<>();
    private File file;
    private long stamp, length;
    private boolean dirty, extracted;

    ArchiveFs(VFile f) throws IOException {
        container = f;
        String n = f.name().toLowerCase();
        compression = n.endsWith(".gz") || n.endsWith(".tgz") ? "gz" : n.endsWith(".bz2") || n.endsWith(".tbz2") ? "bz2" : n.endsWith(".xz") || n.endsWith(".txz") ? "xz" : "";
        format = n.endsWith(".7z") ? Format.SEVENZ : n.endsWith(".tar") || n.matches(".*\\.(tgz|tbz2|txz|tar\\.\\w+)") ? Format.TAR : compression.isEmpty() ? Format.ZIP : Format.SINGLE;
        load(f);
    }

    boolean stale(VFile now) { return !dirty && (now.modified() != stamp || now.size() != length); }

    @Override public String uri() { return container.path() + "!"; }
    @Override public VFile container() { return container; }
    @Override public boolean readOnly() { return format == Format.SINGLE || container.readOnly(); }

    private void load(VFile f) throws IOException {
        nodes.clear();
        extracted = false;
        file = Vfs.toLocal(f);
        stamp = f.modified();
        length = f.size();
        put("/", new Entry("", true, 0, stamp), null, 0);
        switch (format) {
            case ZIP -> {
                try (ZipFile z = ZipFile.builder().setFile(file).get()) {
                    for (var e = z.getEntries(); e.hasMoreElements();) {
                        ZipArchiveEntry x = e.nextElement();
                        add(x.getName(), x.isDirectory(), x.getSize(), x.getTime(), x.getCrc(), x.getUnixMode());
                    }
                }
            }
            case TAR -> {
                try (TarArchiveInputStream t = new TarArchiveInputStream(decompress(), "UTF-8")) {
                    for (TarArchiveEntry x; (x = t.getNextEntry()) != null;)
                        if (x.isDirectory() || x.isFile()) add(x.getName(), x.isDirectory(), x.getSize(), x.getLastModifiedTime().toMillis(), -1, x.getMode());
                }
            }
            case SEVENZ -> {
                try (SevenZFile z = SevenZFile.builder().setFile(file).get()) {
                    for (SevenZArchiveEntry x : z.getEntries()) add(x.getName(), x.isDirectory(), x.getSize(), x.getHasLastModifiedDate() ? x.getLastModifiedDate().getTime() : 0, x.getHasCrc() ? x.getCrcValue() & 0xffffffffL : -1, 0);
                }
            }
            case SINGLE -> {
                String n = container.name();
                extract();
                String inner = "/" + n.substring(0, n.lastIndexOf('.'));
                File c = nodes.get(inner).content;
                nodes.get(inner).entry = new Entry(inner.substring(1), false, c.length(), stamp);
            }
        }
    }

    private void add(String name, boolean dir, long size, long time, long crc, int mode) {
        String p;
        // Skip entries that try to leave the archive.
        try { p = normalize(name.replace('\\', '/').replaceFirst("^(\\./)+", "")); } catch (IOException e) { return; }
        if (p.equals("/")) return;
        for (String q = parentOf(p); !nodes.containsKey(q); q = parentOf(q)) put(q, new Entry(q.substring(q.lastIndexOf('/') + 1), true, 0, 0), null, 0);
        put(p, new Entry(p.substring(p.lastIndexOf('/') + 1), dir, Math.max(0, size), Math.max(0, time), "", dir ? -1 : crc), name, mode);
    }

    private Node put(String p, Entry e, String original, int mode) {
        Node n = new Node();
        n.entry = e;
        n.original = original;
        n.mode = mode;
        nodes.put(p, n);
        return n;
    }

    private InputStream decompress() throws IOException {
        InputStream in = new BufferedInputStream(new FileInputStream(file));
        return switch (compression) {
            case "gz" -> new GzipCompressorInputStream(in, true);
            case "bz2" -> new BZip2CompressorInputStream(in, true);
            case "xz" -> new XZCompressorInputStream(in, true);
            default -> in;
        };
    }

    /** Sequential formats are unpacked once, on the first read. */
    private void extract() throws IOException {
        if (extracted || format == Format.ZIP) return;
        Map<String, Node> byName = new LinkedHashMap<>();
        for (Node n : nodes.values()) if (n.original != null) byName.put(n.original, n);
        if (format == Format.SINGLE) {
            String n = container.name(), inner = n.substring(0, n.lastIndexOf('.'));
            File t = Temp.file();
            try (InputStream in = decompress()) { Files.copy(in, t.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING); }
            put("/" + inner, new Entry(inner, false, t.length(), stamp), inner, 0).content = t;
        } else if (format == Format.TAR) {
            try (TarArchiveInputStream t = new TarArchiveInputStream(decompress(), "UTF-8")) {
                for (TarArchiveEntry x; (x = t.getNextEntry()) != null;) save(byName.get(x.getName()), t);
            }
        } else {
            try (SevenZFile z = SevenZFile.builder().setFile(file).get()) {
                for (SevenZArchiveEntry x; (x = z.getNextEntry()) != null;) save(byName.get(x.getName()), z.getInputStream(x));
            }
        }
        extracted = true;
    }

    private static void save(Node n, InputStream in) throws IOException {
        if (n == null || n.entry.dir() || n.changed) return;
        n.content = Temp.file();
        try (OutputStream o = new FileOutputStream(n.content)) { in.transferTo(o); }
    }

    @Override public synchronized List<Entry> list(String path) throws IOException {
        List<Entry> r = new ArrayList<>();
        String pre = path.equals("/") ? "/" : path + "/";
        for (Map.Entry<String, Node> e : nodes.tailMap(pre, false).entrySet()) {
            if (!e.getKey().startsWith(pre)) break;
            if (e.getKey().indexOf('/', pre.length()) < 0) r.add(e.getValue().entry);
        }
        return r;
    }

    @Override public synchronized Entry stat(String path) { Node n = nodes.get(path); return n == null ? null : n.entry; }

    @Override public synchronized InputStream read(String path) throws IOException {
        Node n = nodes.get(path);
        if (n == null || n.entry.dir()) throw new IOException("No existe en el archivo comprimido: " + path);
        if (n.content == null) extract();
        if (n.content != null) return new BufferedInputStream(new FileInputStream(n.content));
        ZipFile z = ZipFile.builder().setFile(file).get();
        InputStream in = z.getInputStream(z.getEntry(n.original));
        if (in == null) { z.close(); throw new IOException("No se pudo leer " + path); }
        return new java.io.FilterInputStream(in) {
            @Override public void close() throws IOException { super.close(); z.close(); }
        };
    }

    private void writable() throws IOException { if (readOnly()) throw new IOException("Este archivo comprimido es de solo lectura"); }

    @Override public synchronized void write(String path, File content, long modified) throws IOException {
        writable();
        File t = Temp.file();
        Files.copy(content.toPath(), t.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        Node old = nodes.get(path);
        Node n = put(path, new Entry(path.substring(path.lastIndexOf('/') + 1), false, t.length(), modified > 0 ? modified : System.currentTimeMillis()), null, old == null ? 0 : old.mode);
        n.content = t;
        n.changed = true;
        dirty = true;
    }

    @Override public synchronized void mkdir(String path) throws IOException {
        writable();
        put(path, new Entry(path.substring(path.lastIndexOf('/') + 1), true, 0, System.currentTimeMillis()), null, 0).changed = true;
        dirty = true;
    }

    @Override public synchronized void delete(String path, boolean dir) throws IOException {
        writable();
        nodes.remove(path);
        nodes.keySet().removeIf(k -> k.startsWith(path + "/"));
        dirty = true;
    }

    @Override public synchronized void rename(String from, String to) throws IOException {
        writable();
        if (nodes.containsKey(to)) throw new IOException("Ya existe: " + to);
        extract();
        for (String k : new ArrayList<>(nodes.keySet())) {
            if (!k.equals(from) && !k.startsWith(from + "/")) continue;
            Node n = nodes.get(k);
            if (!n.entry.dir() && n.content == null) { File t = Temp.file(); try (InputStream in = read(k); OutputStream o = new FileOutputStream(t)) { in.transferTo(o); } n.content = t; }
            nodes.remove(k);
            String p = to + k.substring(from.length());
            Entry e = n.entry;
            n.entry = new Entry(p.substring(p.lastIndexOf('/') + 1), e.dir(), e.size(), e.modified(), e.attrs(), e.crc());
            n.changed = true;
            nodes.put(p, n);
        }
        dirty = true;
    }

    @Override public synchronized void setModified(String path, long time) throws IOException {
        writable();
        Node n = nodes.get(path);
        if (n == null) return;
        if (!n.entry.dir() && n.content == null) { File t = Temp.file(); try (InputStream in = read(path); OutputStream o = new FileOutputStream(t)) { in.transferTo(o); } n.content = t; }
        Entry e = n.entry;
        n.entry = new Entry(e.name(), e.dir(), e.size(), time, e.attrs(), e.crc());
        n.changed = true;
        dirty = true;
    }

    @Override public synchronized void flush() throws IOException {
        if (!dirty) return;
        extract();
        File t = Temp.file();
        switch (format) {
            case ZIP -> zip(t);
            case TAR -> tar(t);
            case SEVENZ -> sevenZ(t);
            default -> throw new IOException("Formato de solo lectura");
        }
        container.write(t, 0);
        container.flush();
        Temp.delete(t);
        dirty = false;
        load(Vfs.resolve(container.path()));
    }

    private void zip(File t) throws IOException {
        try (ZipFile z = ZipFile.builder().setFile(file).get(); ZipArchiveOutputStream o = new ZipArchiveOutputStream(t)) {
            for (Map.Entry<String, Node> e : nodes.entrySet()) {
                Node n = e.getValue();
                if (e.getKey().equals("/") || n.original == null && !n.changed) continue;
                if (!n.changed) {
                    // Unchanged entries are copied verbatim, without recompressing.
                    ZipArchiveEntry x = z.getEntry(n.original);
                    o.addRawArchiveEntry(x, z.getRawInputStream(x));
                    continue;
                }
                ZipArchiveEntry x = new ZipArchiveEntry(e.getKey().substring(1) + (n.entry.dir() ? "/" : ""));
                x.setTime(n.entry.modified());
                if (n.mode != 0) x.setUnixMode(n.mode);
                o.putArchiveEntry(x);
                if (n.content != null) Files.copy(n.content.toPath(), o);
                o.closeArchiveEntry();
            }
        }
    }

    private void tar(File t) throws IOException {
        OutputStream raw = new BufferedOutputStream(new FileOutputStream(t));
        OutputStream c = switch (compression) {
            case "gz" -> new GzipCompressorOutputStream(raw);
            case "bz2" -> new BZip2CompressorOutputStream(raw);
            case "xz" -> new XZCompressorOutputStream(raw);
            default -> raw;
        };
        try (TarArchiveOutputStream o = new TarArchiveOutputStream(c, "UTF-8")) {
            o.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX);
            o.setBigNumberMode(TarArchiveOutputStream.BIGNUMBER_POSIX);
            o.setAddPaxHeadersForNonAsciiNames(true);
            for (Map.Entry<String, Node> e : nodes.entrySet()) {
                Node n = e.getValue();
                if (e.getKey().equals("/")) continue;
                TarArchiveEntry x = new TarArchiveEntry(e.getKey().substring(1) + (n.entry.dir() ? "/" : ""));
                x.setModTime(FileTime.fromMillis(n.entry.modified()));
                if (n.mode != 0) x.setMode(n.mode);
                if (n.content != null) x.setSize(n.content.length());
                o.putArchiveEntry(x);
                if (n.content != null) Files.copy(n.content.toPath(), o);
                o.closeArchiveEntry();
            }
        }
    }

    private void sevenZ(File t) throws IOException {
        try (SevenZOutputFile o = new SevenZOutputFile(t)) {
            for (Map.Entry<String, Node> e : nodes.entrySet()) {
                Node n = e.getValue();
                if (e.getKey().equals("/")) continue;
                SevenZArchiveEntry x = new SevenZArchiveEntry();
                x.setName(e.getKey().substring(1));
                x.setDirectory(n.entry.dir());
                x.setLastModifiedDate(new Date(n.entry.modified()));
                o.putArchiveEntry(x);
                if (n.content != null) try (InputStream in = new FileInputStream(n.content)) { o.write(in); }
                o.closeArchiveEntry();
            }
        }
    }
}
