package app.cotejo.vfs;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.DosFileAttributeView;
import java.nio.file.attribute.DosFileAttributes;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;

/** Local and network (UNC) files. */
public final class LocalFile extends VFile {
    public static final boolean WINDOWS = File.separatorChar == '\\';
    /** Follow symbolic links and junctions when listing folders. */
    public static volatile boolean followLinks;

    private static final Class<? extends BasicFileAttributes> TYPE = WINDOWS ? DosFileAttributes.class : PosixFileAttributes.class;

    private final Path p;
    private final boolean dir, link, exists;
    private final long size, modified;
    private final String attrs;

    public LocalFile(Path path) {
        p = path;
        boolean d = false, l = false, e = false;
        long s = 0, m = 0;
        String at = "";
        try {
            BasicFileAttributes a = Files.readAttributes(p, TYPE, LinkOption.NOFOLLOW_LINKS);
            e = true;
            // Cloud placeholders are also "other"; only real junctions resolve to a different path.
            boolean isLink = a.isSymbolicLink() || a.isOther() && a.isDirectory() && !p.toRealPath().equals(p.toRealPath(LinkOption.NOFOLLOW_LINKS));
            if (isLink && followLinks) {
                try { a = Files.readAttributes(p, TYPE); } catch (IOException broken) { l = true; }
            } else l = isLink;
            d = a.isDirectory() && !l;
            s = d || l ? 0 : a.size();
            m = a.lastModifiedTime().toMillis();
            if (a instanceof DosFileAttributes x) at = (x.isReadOnly() ? "R" : "") + (x.isHidden() ? "H" : "") + (x.isSystem() ? "S" : "") + (x.isArchive() ? "A" : "");
            else if (a instanceof PosixFileAttributes x) at = PosixFilePermissions.toString(x.permissions());
        } catch (IOException | SecurityException ignored) { }
        dir = d; link = l; exists = e; size = s; modified = m; attrs = at;
    }

    public LocalFile(File f) { this(f.toPath()); }

    @Override public String name() { return p.getFileName() == null ? p.toString() : p.getFileName().toString(); }
    @Override public boolean isDirectory() { return dir; }
    @Override public long size() { return size; }
    @Override public long modified() { return modified; }
    @Override public boolean exists() { return exists; }
    @Override public boolean isLink() { return link; }
    @Override public String attributes() { return attrs; }
    @Override public File local() { return p.toFile(); }
    @Override public String path() { return p.toString(); }
    @Override public VFile parent() { return p.getParent() == null ? null : new LocalFile(p.getParent()); }

    @Override public List<VFile> list() throws IOException {
        List<VFile> r = new ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(p)) {
            for (Path x : ds) r.add(new LocalFile(x));
        } catch (java.nio.file.DirectoryIteratorException e) {
            throw e.getCause();
        }
        return r;
    }

    @Override public VFile child(String name) throws IOException {
        safe(name);
        if (WINDOWS && (name.indexOf('\\') >= 0 || name.indexOf(':') >= 0)) throw new IOException("Nombre de archivo no válido: " + name);
        try { return new LocalFile(p.resolve(name)); } catch (InvalidPathException e) { throw new IOException("Nombre de archivo no válido: " + name); }
    }

    @Override public InputStream read() throws IOException { return Files.newInputStream(p); }

    @Override public void write(File content, long time) throws IOException {
        // Write next to the target and swap, so a failure never leaves a truncated file.
        Path target = Files.exists(p) ? p.toRealPath() : p;
        if (Files.isDirectory(target)) throw new IOException("Ya existe una carpeta con ese nombre: " + p);
        Path tmp = Files.createTempFile(target.toAbsolutePath().getParent(), ".cotejo", ".tmp");
        try {
            Files.copy(content.toPath(), tmp, StandardCopyOption.REPLACE_EXISTING);
            replace(tmp, target, time);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    static void replace(Path tmp, Path target, long time) throws IOException {
        if (time > 0) Files.setLastModifiedTime(tmp, FileTime.fromMillis(time));
        if (!WINDOWS && Files.exists(target)) Files.setPosixFilePermissions(tmp, Files.getPosixFilePermissions(target));
        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
    }

    @Override public void mkdir() throws IOException { Files.createDirectories(p); }
    @Override public void delete() throws IOException { delete(p); }

    private static void delete(Path x) throws IOException {
        LocalFile f = new LocalFile(x);
        BasicFileAttributes a = Files.readAttributes(x, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        boolean realDir = a.isDirectory() && !(a.isOther() && !x.toRealPath().equals(x.toRealPath(LinkOption.NOFOLLOW_LINKS)));
        // Links are removed themselves; their target is never touched.
        if (realDir) try (DirectoryStream<Path> ds = Files.newDirectoryStream(x)) { for (Path c : ds) delete(c); }
        if (WINDOWS && f.attrs.contains("R")) Files.getFileAttributeView(x, DosFileAttributeView.class, LinkOption.NOFOLLOW_LINKS).setReadOnly(false);
        Files.delete(x);
    }

    @Override public void rename(String n) throws IOException {
        Path t = ((LocalFile) parent().child(n)).p;
        if (Files.exists(t) && !Files.isSameFile(p, t)) throw new IOException("Ya existe: " + t);
        Files.move(p, t);
    }

    @Override public void setModified(long t) throws IOException { Files.setLastModifiedTime(p, FileTime.fromMillis(t)); }

    @Override public void setAttributes(String a) throws IOException {
        if (WINDOWS) {
            DosFileAttributeView v = Files.getFileAttributeView(p, DosFileAttributeView.class);
            v.setReadOnly(a.contains("R"));
            v.setHidden(a.contains("H"));
            v.setSystem(a.contains("S"));
            v.setArchive(a.contains("A"));
        } else {
            try { Files.setPosixFilePermissions(p, PosixFilePermissions.fromString(a)); } catch (IllegalArgumentException e) { throw new IOException("Permisos no válidos: " + a); }
        }
    }
}
