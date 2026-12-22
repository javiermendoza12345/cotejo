package app.cotejo.vfs;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.channels.Channels;
import java.text.SimpleDateFormat;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.TimeZone;
import java.util.concurrent.Semaphore;
import org.apache.commons.net.ftp.FTP;
import org.apache.commons.net.ftp.FTPClient;
import org.apache.commons.net.ftp.FTPFile;
import org.apache.commons.net.ftp.FTPReply;
import org.apache.commons.net.ftp.FTPSClient;
import org.apache.commons.net.util.TrustManagerUtils;

/** FTP and FTP over TLS with several simultaneous connections and resumed transfers. */
final class FtpFs extends RemoteFs {
    private static final int CONNECTIONS = 4, RETRIES = 3;
    private final Profile p;
    private final String uri, base;
    private final ArrayDeque<FTPClient> idle = new ArrayDeque<>();
    private final Semaphore slots = new Semaphore(CONNECTIONS);

    private interface Job<T> { T run(FTPClient c) throws IOException; }

    FtpFs(Profile p, String uri) throws IOException {
        this.p = p;
        this.uri = uri;
        base = normalize(p.basePath);
    }

    @Override public String uri() { return uri; }
    private String real(String path) { return base.equals("/") ? path : path.equals("/") ? base : base + path; }

    private FTPClient open() throws IOException {
        FTPClient c;
        if (p.type.equals("ftps")) {
            FTPSClient s = new FTPSClient(p.implicitTls);
            try { s.setTrustManager(TrustManagerUtils.getDefaultTrustManager(null)); } catch (java.security.GeneralSecurityException e) { throw new IOException(e); }
            s.setEndpointCheckingEnabled(true);
            c = s;
        } else c = new FTPClient();
        // Must be set before connecting; the automatic detection keeps writing Latin-1.
        c.setControlEncoding("UTF-8");
        c.setConnectTimeout(20_000);
        c.setDefaultTimeout(30_000);
        c.setDataTimeout(Duration.ofSeconds(60));
        try {
            if (p.port > 0) c.connect(p.host, p.port); else c.connect(p.host);
            if (!FTPReply.isPositiveCompletion(c.getReplyCode())) throw new IOException("El servidor rechazó la conexión: " + c.getReplyString().trim());
            boolean anon = p.user.isEmpty();
            if (!c.login(anon ? "anonymous" : p.user, anon ? "anonymous@" : p.resolvePassword(true))) {
                p.password = null;
                throw new IOException("Usuario o contraseña incorrectos en " + p.host);
            }
            if (c instanceof FTPSClient s) { s.execPBSZ(0); s.execPROT("P"); }
            c.enterLocalPassiveMode();
            c.setFileType(FTP.BINARY_FILE_TYPE);
            c.setListHiddenFiles(true);
            return c;
        } catch (IOException e) {
            quit(c);
            throw e;
        }
    }

    private static void quit(FTPClient c) { try { c.disconnect(); } catch (IOException ignored) { } }

    private <T> T with(Job<T> job) throws IOException {
        slots.acquireUninterruptibly();
        try {
            FTPClient c;
            synchronized (idle) { c = idle.poll(); }
            if (c != null) try { if (!c.sendNoOp()) throw new IOException(); } catch (IOException dead) { quit(c); c = null; }
            if (c == null) c = open();
            boolean ok = false;
            try {
                T r = job.run(c);
                ok = true;
                return r;
            } finally {
                if (ok) synchronized (idle) { idle.push(c); } else quit(c);
            }
        } finally {
            slots.release();
        }
    }

    private static void check(boolean ok, FTPClient c) throws IOException { if (!ok) throw new IOException("FTP: " + c.getReplyString().trim()); }

    @Override public List<Entry> list(String path) throws IOException {
        return with(c -> {
            FTPFile[] f = c.hasFeature("MLST") ? c.mlistDir(real(path)) : c.listFiles(real(path));
            check(FTPReply.isPositiveCompletion(c.getReplyCode()), c);
            List<Entry> r = new ArrayList<>();
            for (FTPFile x : f) {
                if (x == null || x.getName() == null || x.getName().equals(".") || x.getName().equals("..") || "cdir".equals(x.getName()) || "pdir".equals(x.getName())) continue;
                String n = x.getName();
                r.add(new Entry(n.substring(n.lastIndexOf('/') + 1), x.isDirectory(), Math.max(0, x.getSize()), x.getTimestamp() == null ? 0 : x.getTimestamp().getTimeInMillis()));
            }
            return r;
        });
    }

    @Override public InputStream read(String path) throws IOException {
        File t = Temp.file();
        IOException last = null;
        for (int i = 0; i < RETRIES; i++) {
            try {
                with(c -> {
                    // Continue where an interrupted transfer stopped.
                    try (OutputStream o = new FileOutputStream(t, true)) {
                        c.setRestartOffset(t.length());
                        check(c.retrieveFile(real(path), o), c);
                    }
                    return null;
                });
                return spooled(t);
            } catch (IOException e) {
                last = e;
                if (String.valueOf(e.getMessage()).startsWith("FTP: 5")) break;
            }
        }
        Temp.delete(t);
        throw last;
    }

    @Override public void write(String path, File content, long modified) throws IOException {
        IOException last = null;
        long[] sent = {0};
        for (int i = 0; i < RETRIES; i++) {
            try {
                boolean retry = i > 0;
                with(c -> {
                    long at = 0;
                    if (retry) {
                        FTPFile f = c.hasFeature("MLST") ? c.mlistFile(real(path)) : null;
                        // Only resume over bytes that this very transfer has sent.
                        if (f != null && f.getSize() <= sent[0]) at = Math.max(0, f.getSize());
                    }
                    try (RandomAccessFile r = new RandomAccessFile(content, "r")) {
                        r.seek(at);
                        c.setRestartOffset(at);
                        InputStream in = new java.io.FilterInputStream(Channels.newInputStream(r.getChannel())) {
                            @Override public int read(byte[] b, int o, int n) throws IOException { int k = super.read(b, o, n); sent[0] = Math.max(sent[0], r.getFilePointer()); return k; }
                        };
                        check(c.storeFile(real(path), in), c);
                    }
                    if (modified > 0) stamp(c, path, modified);
                    return null;
                });
                return;
            } catch (IOException e) {
                last = e;
                if (String.valueOf(e.getMessage()).startsWith("FTP: 5")) break;
            }
        }
        throw last;
    }

    private boolean stamp(FTPClient c, String path, long time) throws IOException {
        SimpleDateFormat f = new SimpleDateFormat("yyyyMMddHHmmss");
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return c.setModificationTime(real(path), f.format(new Date(time)));
    }

    @Override public void setModified(String path, long time) throws IOException { with(c -> { check(stamp(c, path, time), c); return null; }); }
    @Override public void mkdir(String path) throws IOException { with(c -> { check(c.makeDirectory(real(path)), c); return null; }); }
    @Override public void rename(String a, String b) throws IOException { with(c -> { check(c.rename(real(a), real(b)), c); return null; }); }

    @Override public void delete(String path, boolean dir) throws IOException {
        if (dir) for (Entry e : list(path)) delete(join(path, safeName(e.name())), e.dir());
        with(c -> { check(dir ? c.removeDirectory(real(path)) : c.deleteFile(real(path)), c); return null; });
    }

    private static String safeName(String n) throws IOException { return VFile.safe(n); }

    @Override public void close() { synchronized (idle) { while (!idle.isEmpty()) quit(idle.poll()); } }
}
