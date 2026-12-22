package app.cotejo.vfs;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;

/** Path-based storage. Paths start with "/" and use "/" as separator; the root is "/". */
public abstract class RemoteFs {
    public record Entry(String name, boolean dir, long size, long modified, String attrs, long crc) {
        public Entry(String name, boolean dir, long size, long modified) { this(name, dir, size, modified, "", -1); }
    }

    /** Prefix that, followed by a path, identifies a file in {@link Vfs#resolve}. */
    public abstract String uri();
    public abstract List<Entry> list(String path) throws IOException;
    public abstract InputStream read(String path) throws IOException;

    public void write(String path, File content, long modified) throws IOException { throw denied(); }
    public void mkdir(String path) throws IOException { throw denied(); }
    public void delete(String path, boolean dir) throws IOException { throw denied(); }
    public void rename(String from, String to) throws IOException { throw denied(); }
    public void setModified(String path, long time) throws IOException { throw new IOException("Este servidor no permite cambiar la fecha"); }
    public void flush() throws IOException {}
    public void close() {}
    public boolean readOnly() { return false; }
    public boolean hasContent() { return true; }
    /** The parent of the root, when this storage lives inside another one. */
    public VFile container() { return null; }

    private static IOException denied() { return new IOException("Este almacenamiento es de solo lectura"); }

    /** Default lookup through the parent listing; null if missing. */
    public Entry stat(String path) throws IOException {
        if (path.equals("/")) return new Entry("", true, 0, 0);
        String n = path.substring(path.lastIndexOf('/') + 1);
        for (Entry e : list(parentOf(path))) if (e.name.equals(n)) return e;
        return null;
    }

    public final VFile file(String path) throws IOException {
        path = normalize(path);
        Entry e = stat(path);
        return new RemoteFile(this, path, e, e != null);
    }

    public static String parentOf(String p) { int i = p.lastIndexOf('/'); return i <= 0 ? "/" : p.substring(0, i); }
    public static String join(String p, String n) { return p.equals("/") ? "/" + n : p + "/" + n; }

    public static String normalize(String p) throws IOException {
        StringBuilder b = new StringBuilder();
        for (String s : p.split("/")) if (!s.isEmpty()) b.append('/').append(VFile.safe(s));
        return b.length() == 0 ? "/" : b.toString();
    }

    /** Downloads are spooled so slow connections are released quickly; the file disappears when closed. */
    protected static InputStream spooled(File f) throws IOException {
        return new FileInputStream(f) {
            @Override public void close() throws IOException { super.close(); Temp.delete(f); }
        };
    }

    static final class RemoteFile extends VFile {
        private final RemoteFs fs;
        private final String path;
        private final Entry e;
        private final boolean exists;

        RemoteFile(RemoteFs fs, String path, Entry e, boolean exists) { this.fs = fs; this.path = path; this.e = e; this.exists = exists; }

        @Override public String name() {
            if (!path.equals("/")) return path.substring(path.lastIndexOf('/') + 1);
            return fs.container() != null ? fs.container().name() : fs.uri();
        }
        @Override public boolean isDirectory() { return e != null && e.dir; }
        @Override public long size() { return e == null ? 0 : e.size; }
        @Override public long modified() { return e == null ? 0 : e.modified; }
        @Override public boolean exists() { return exists; }
        @Override public String attributes() { return e == null ? "" : e.attrs; }
        @Override public long crc() { return e == null ? -1 : e.crc; }
        @Override public boolean readOnly() { return fs.readOnly(); }
        @Override public boolean hasContent() { return fs.hasContent(); }
        @Override public String path() { return fs.uri() + path; }
        @Override public void flush() throws IOException { fs.flush(); }

        @Override public VFile parent() {
            if (path.equals("/")) return fs.container() == null ? null : fs.container().parent();
            String p = parentOf(path);
            return new RemoteFile(fs, p, new Entry(p, true, 0, 0), true);
        }

        @Override public List<VFile> list() throws IOException {
            List<VFile> r = new java.util.ArrayList<>();
            for (Entry x : fs.list(path)) {
                try { VFile.safe(x.name); } catch (IOException bad) { continue; }
                r.add(new RemoteFile(fs, join(path, x.name), x, true));
            }
            return r;
        }

        @Override public VFile child(String n) throws IOException { return fs.file(join(path, safe(n))); }
        @Override public InputStream read() throws IOException { return fs.read(path); }
        @Override public void write(File c, long m) throws IOException { fs.write(path, c, m); }
        @Override public void delete() throws IOException { fs.delete(path, isDirectory()); }
        @Override public void rename(String n) throws IOException { fs.rename(path, join(parentOf(path), safe(n))); }
        @Override public void setModified(long t) throws IOException { fs.setModified(path, t); }

        @Override public void mkdir() throws IOException {
            if (path.equals("/")) return;
            Entry x = fs.stat(path);
            if (x != null) { if (x.dir) return; throw new IOException("Ya existe un archivo con ese nombre: " + path); }
            parent().mkdir();
            fs.mkdir(path);
        }
    }
}
