package app.cotejo.vfs;

import app.cotejo.core.Masks;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.attribute.AclFileAttributeView;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Entry point to every storage: turns text into files and copies between storages. */
public final class Vfs {
    public static final String ARCHIVES = "*.zip;*.jar;*.war;*.ear;*.aar;*.apk;*.epub;*.tar;*.tgz;*.tar.gz;*.tbz2;*.tar.bz2;*.txz;*.tar.xz;*.7z;*.gz;*.bz2;*.xz";
    public static final String SNAPSHOT_EXT = ".cotejosnap";

    public static volatile Prompter prompter = Prompter.CONSOLE;
    public static final List<Profile> profiles = new java.util.concurrent.CopyOnWriteArrayList<>();
    public static volatile boolean copyAcl;
    private static final Map<String, RemoteFs> OPEN = new ConcurrentHashMap<>();

    /** Receives transferred bytes; may block (pause) or throw (cancel). */
    public interface Progress { void bytes(long n) throws IOException; }

    private Vfs() {}

    public static boolean isArchive(String name) { return Masks.matches(ARCHIVES, name); }

    public static VFile resolve(String spec) throws IOException {
        spec = spec.trim();
        if (spec.length() > 1 && spec.startsWith("\"") && spec.endsWith("\"")) spec = spec.substring(1, spec.length() - 1);
        if (spec.isEmpty()) throw new IOException("Indique una ruta");
        int bang = spec.lastIndexOf("!/");
        if (bang > 0) return container(spec.substring(0, bang)).file(spec.substring(bang + 1));
        int s = spec.indexOf("://");
        if (s > 1) return remote(spec, spec.substring(0, s).toLowerCase(), spec.substring(s + 3));
        if (spec.toLowerCase().endsWith(SNAPSHOT_EXT)) return new SnapshotFs(resolve0(spec)).file("/");
        try {
            return new LocalFile(Path.of(spec).toAbsolutePath().normalize());
        } catch (InvalidPathException e) {
            throw new IOException("Ruta no válida: " + spec);
        }
    }

    /** Storage behind the "!" of a path: an archive, a snapshot or a version control tree. */
    private static RemoteFs container(String base) throws IOException {
        String l = base.toLowerCase();
        if (l.startsWith("git://") || l.startsWith("svn")) return versioned(base);
        if (l.endsWith(SNAPSHOT_EXT)) return new SnapshotFs(resolve0(base));
        return archive(resolve(base));
    }

    private static VFile resolve0(String local) { return new LocalFile(Path.of(local).toAbsolutePath().normalize()); }

    private static RemoteFs versioned(String spec) throws IOException {
        int s = spec.indexOf("://");
        String scheme = spec.substring(0, s).toLowerCase(), rest = spec.substring(s + 3);
        if (scheme.equals("git")) {
            // git://<revision>/<absolute path of the repository folder>
            int slash = rest.indexOf('/');
            if (slash < 0) throw new IOException("Falta la carpeta del repositorio: " + spec);
            String path = rest.substring(slash);
            return open("git:" + spec, () -> new CliFs.Git(path.matches("/[A-Za-z]:.*") ? path.substring(1) : path, rest.substring(0, slash)));
        }
        String url = scheme.startsWith("svn+") && !scheme.equals("svn+ssh") ? scheme.substring(4) + "://" + rest : spec;
        return open("svn:" + url, () -> new CliFs.Svn(url, spec));
    }

    /** Like resolve, but opens archives as folders. */
    public static VFile resolveFolder(String spec) throws IOException {
        VFile f = resolve(spec);
        return f.exists() && !f.isDirectory() && isArchive(f.name()) ? openArchive(f) : f;
    }

    public static VFile openArchive(VFile f) throws IOException { return archive(f).file("/"); }

    private static RemoteFs archive(VFile f) throws IOException {
        if (!f.exists()) throw new IOException("No existe: " + f.path());
        String key = "archive:" + f.path();
        synchronized (OPEN) {
            ArchiveFs a = (ArchiveFs) OPEN.get(key);
            if (a == null || a.stale(f)) OPEN.put(key, a = new ArchiveFs(f));
            return a;
        }
    }

    private static VFile remote(String spec, String scheme, String rest) throws IOException {
        int slash = rest.indexOf('/');
        String auth = slash < 0 ? rest : rest.substring(0, slash), path = slash < 0 ? "/" : rest.substring(slash);
        if (scheme.equals("git") || scheme.startsWith("svn")) return versioned(spec).file("/");
        if (scheme.equals("profile")) {
            String name = URLDecoder.decode(auth.replace("+", "%2B"), StandardCharsets.UTF_8);
            for (Profile p : profiles) if (p.name.equals(name)) return connect(p, "profile://" + auth).file(path);
            throw new IOException("No existe el perfil de conexión \"" + name + "\"");
        }
        Profile p = new Profile();
        p.type = switch (scheme) { case "sftp", "ssh" -> "sftp"; case "ftp" -> "ftp"; case "ftps", "ftpes" -> "ftps"; case "webdav", "dav", "webdavs", "davs", "http", "https" -> "webdav"; case "s3" -> "s3"; default -> throw new IOException("Tipo de ubicación desconocido: " + scheme); };
        try {
            URI u = new URI(scheme + "://" + auth);
            if (u.getHost() == null) throw new IOException("Falta el servidor en " + spec);
            p.host = u.getHost();
            p.port = Math.max(0, u.getPort());
            if (u.getUserInfo() != null) {
                if (u.getUserInfo().contains(":")) throw new IOException("No ponga la contraseña en la dirección; se le pedirá al conectar");
                p.user = u.getUserInfo();
            }
        } catch (java.net.URISyntaxException e) {
            throw new IOException("Dirección no válida: " + spec);
        }
        if (p.type.equals("webdav")) p.host = (scheme.endsWith("s") ? "https://" : "http://") + p.host + (p.port > 0 ? ":" + p.port : "");
        if (p.type.equals("s3")) { p.bucket = p.host; p.host = ""; }
        return connect(p, scheme + "://" + auth).file(path);
    }

    private interface Factory { RemoteFs create() throws IOException; }

    private static RemoteFs open(String key, Factory f) throws IOException {
        RemoteFs r = OPEN.get(key);
        if (r == null) OPEN.put(key, r = f.create());
        return r;
    }

    private static RemoteFs connect(Profile p, String uri) throws IOException {
        return open(uri, () -> switch (p.type) {
            case "sftp" -> new SftpFs(p, uri);
            case "ftp", "ftps" -> new FtpFs(p, uri);
            case "webdav" -> new WebDavFs(p, uri);
            case "s3" -> new S3Fs(p, uri);
            case "dropbox" -> new CloudFs.Dropbox(p, uri);
            case "onedrive" -> new CloudFs.OneDrive(p, uri);
            case "svn" -> new CliFs.Svn(p.host, uri);
            default -> throw new IOException("Tipo de perfil desconocido: " + p.type);
        });
    }

    /** Forgets connections so edited profiles take effect. */
    public static void closeAll() {
        for (RemoteFs f : new ArrayList<>(OPEN.values())) f.close();
        OPEN.clear();
    }

    /** Content as a local file: the original when it is local, else a temporary copy with the same extension. */
    public static File toLocal(VFile f) throws IOException {
        if (f.local() != null) return f.local();
        File t = Temp.named(f.name());
        try (InputStream in = f.read()) { Files.copy(in, t.toPath()); }
        return t;
    }

    public static void writeBytes(VFile dst, byte[] data) throws IOException {
        File t = Temp.file();
        try {
            Files.write(t.toPath(), data);
            dst.write(t, 0);
        } finally {
            Temp.delete(t);
        }
    }

    /** Copies one file, replacing the target and keeping the modification time. */
    public static void copyFile(VFile src, VFile dst, Progress p) throws IOException {
        if (!src.hasContent()) throw new IOException("Una instantánea no contiene los archivos: " + src.name());
        if (dst.exists() && dst.isDirectory()) throw new IOException("El destino es una carpeta: " + dst.path());
        File spool = null;
        try {
            File from = src.local();
            if (from == null || dst.local() != null) {
                spool = dst.local() != null ? Files.createTempFile(dst.local().toPath().toAbsolutePath().getParent(), ".cotejo", ".tmp").toFile() : Temp.file();
                try (InputStream in = src.read(); OutputStream out = Files.newOutputStream(spool.toPath())) {
                    byte[] buf = new byte[1 << 16];
                    for (int n; (n = in.read(buf)) > 0;) { out.write(buf, 0, n); p.bytes(n); }
                }
                from = spool;
            }
            if (dst.local() != null) {
                boolean ro = LocalFile.WINDOWS && dst.exists() && dst.attributes().contains("R");
                if (ro) dst.setAttributes(dst.attributes().replace("R", ""));
                LocalFile.replace(spool.toPath(), dst.local().toPath(), src.modified());
                if (src.local() != null) {
                    if (copyAcl) copyAcl(src.local().toPath(), dst.local().toPath());
                    dst.setAttributes(src.attributes());
                }
            } else {
                dst.write(from, src.modified());
                if (spool == null) p.bytes(src.size());
            }
        } finally {
            if (spool != null) Files.deleteIfExists(spool.toPath());
        }
    }

    private static void copyAcl(Path a, Path b) throws IOException {
        AclFileAttributeView x = Files.getFileAttributeView(a, AclFileAttributeView.class), y = Files.getFileAttributeView(b, AclFileAttributeView.class);
        if (x != null && y != null) y.setAcl(x.getAcl());
    }
}
