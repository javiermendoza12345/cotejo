package app.cotejo.vfs;

import com.jcraft.jsch.AgentIdentityRepository;
import com.jcraft.jsch.ChannelSftp;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.PageantConnector;
import com.jcraft.jsch.SSHAgentConnector;
import com.jcraft.jsch.Session;
import com.jcraft.jsch.SftpATTRS;
import com.jcraft.jsch.SftpException;
import com.jcraft.jsch.UIKeyboardInteractive;
import com.jcraft.jsch.UserInfo;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Semaphore;

/** SFTP over SSH with password, private key, keyboard-interactive or agent authentication. */
final class SftpFs extends RemoteFs {
    private final Profile p;
    private final String uri, base;
    private Session session;
    private final ArrayDeque<ChannelSftp> idle = new ArrayDeque<>();
    private final Semaphore slots = new Semaphore(4);

    private interface Job<T> { T run(ChannelSftp c) throws SftpException, IOException; }

    SftpFs(Profile p, String uri) throws IOException {
        this.p = p;
        this.uri = uri;
        base = normalize(p.basePath);
    }

    @Override public String uri() { return uri; }

    /** Literal path: the library would otherwise expand wildcards. */
    private String real(String path) {
        String r = base.equals("/") ? path : path.equals("/") ? base : base + path;
        return r.replaceAll("([\\\\*?])", "\\\\$1");
    }

    private synchronized Session session() throws IOException {
        if (session != null && session.isConnected()) return session;
        synchronized (idle) { idle.clear(); }
        try {
            JSch j = new JSch();
            // Tests set the property so they never touch the user's file.
            File known = new File(System.getProperty("cotejo.knownHosts", System.getProperty("user.home") + "/.ssh/known_hosts"));
            if (!known.exists()) { known.getParentFile().mkdirs(); known.createNewFile(); }
            j.setKnownHosts(known.getPath());
            if (p.agent) j.setIdentityRepository(new AgentIdentityRepository(LocalFile.WINDOWS ? new PageantConnector() : new SSHAgentConnector()));
            if (!p.keyFile.isBlank()) j.addIdentity(p.keyFile);
            Session s = j.getSession(p.user.isEmpty() ? System.getProperty("user.name") : p.user, p.host, p.port > 0 ? p.port : 22);
            s.setConfig("StrictHostKeyChecking", "ask");
            s.setConfig("PreferredAuthentications", "publickey,password,keyboard-interactive");
            s.setServerAliveInterval(30_000);
            s.setUserInfo(new Ui());
            s.connect(25_000);
            return session = s;
        } catch (com.jcraft.jsch.AgentProxyException e) {
            throw new IOException("No hay un agente SSH disponible: " + e.getMessage(), e);
        } catch (JSchException e) {
            p.password = null;
            throw new IOException("SFTP " + p.host + ": " + e.getMessage(), e);
        }
    }

    private final class Ui implements UserInfo, UIKeyboardInteractive {
        private String phrase;
        private int tries;
        @Override public String getPassphrase() { return phrase; }
        @Override public boolean promptPassphrase(String m) { phrase = Vfs.prompter.password("Frase de la llave privada (" + p.keyFile + ")"); return phrase != null; }
        @Override public String getPassword() { return p.password; }
        @Override public boolean promptPassword(String m) {
            if (tries++ > 0) { p.password = null; if (!p.secret.isEmpty()) return false; }
            try { p.resolvePassword(true); return true; } catch (IOException e) { return false; }
        }
        @Override public boolean promptYesNo(String m) { return Vfs.prompter.confirm(m); }
        @Override public void showMessage(String m) {}
        @Override public String[] promptKeyboardInteractive(String dest, String name, String ins, String[] prompt, boolean[] echo) {
            String[] r = new String[prompt.length];
            for (int i = 0; i < r.length; i++) {
                r[i] = tries++ == 0 && p.password != null && !echo[i] ? p.password : Vfs.prompter.password(dest + ": " + prompt[i]);
                if (r[i] == null) return null;
            }
            return r;
        }
    }

    private <T> T with(Job<T> job) throws IOException {
        slots.acquireUninterruptibly();
        try {
            ChannelSftp c;
            Session s = session();
            synchronized (idle) { c = idle.poll(); }
            try {
                if (c == null || !c.isConnected()) { c = (ChannelSftp) s.openChannel("sftp"); c.connect(20_000); }
                T r = job.run(c);
                synchronized (idle) { idle.push(c); }
                return r;
            } catch (SftpException e) {
                if (c.isConnected()) synchronized (idle) { idle.push(c); }
                throw new IOException("SFTP: " + e.getMessage(), e);
            } catch (JSchException e) {
                throw new IOException("SFTP: " + e.getMessage(), e);
            }
        } finally {
            slots.release();
        }
    }

    private static Entry entry(String name, SftpATTRS a) {
        String m = a.getPermissionsString();
        return new Entry(name, a.isDir(), a.isDir() ? 0 : a.getSize(), a.getMTime() * 1000L & 0xffffffffffL, m.length() > 1 ? m.substring(1) : "", -1);
    }

    @Override public List<Entry> list(String path) throws IOException {
        return with(c -> {
            List<Entry> r = new ArrayList<>();
            for (ChannelSftp.LsEntry e : c.ls(real(path))) if (!e.getFilename().equals(".") && !e.getFilename().equals("..")) r.add(entry(e.getFilename(), e.getAttrs()));
            return r;
        });
    }

    @Override public Entry stat(String path) throws IOException {
        if (path.equals("/")) return new Entry("", true, 0, 0);
        return with(c -> {
            try { return entry(path.substring(path.lastIndexOf('/') + 1), c.stat(real(path))); }
            catch (SftpException e) { if (e.id == ChannelSftp.SSH_FX_NO_SUCH_FILE) return null; throw e; }
        });
    }

    @Override public InputStream read(String path) throws IOException {
        File t = Temp.file();
        IOException last = null;
        for (int i = 0; i < 3; i++) {
            try {
                boolean again = i > 0;
                with(c -> { c.get(real(path), t.getPath(), null, again ? ChannelSftp.RESUME : ChannelSftp.OVERWRITE); return null; });
                return spooled(t);
            } catch (IOException e) {
                last = e;
                if (session != null && session.isConnected()) break;
            }
        }
        Temp.delete(t);
        throw last;
    }

    @Override public void write(String path, File content, long modified) throws IOException {
        IOException last = null;
        for (int i = 0; i < 3; i++) {
            try {
                boolean again = i > 0;
                with(c -> {
                    c.put(content.getPath(), real(path), null, again ? ChannelSftp.RESUME : ChannelSftp.OVERWRITE);
                    if (modified > 0) c.setMtime(real(path), (int) (modified / 1000));
                    return null;
                });
                return;
            } catch (IOException e) {
                last = e;
                if (session != null && session.isConnected()) break;
            }
        }
        throw last;
    }

    @Override public void setModified(String path, long t) throws IOException { with(c -> { c.setMtime(real(path), (int) (t / 1000)); return null; }); }
    @Override public void mkdir(String path) throws IOException { with(c -> { c.mkdir(real(path)); return null; }); }
    @Override public void rename(String a, String b) throws IOException { with(c -> { c.rename(real(a), real(b)); return null; }); }

    @Override public void delete(String path, boolean dir) throws IOException {
        // A link to a folder is removed as a file, without touching its content.
        boolean realDir = dir && with(c -> !c.lstat(real(path)).isLink());
        if (realDir) for (Entry e : list(path)) delete(join(path, VFile.safe(e.name())), e.dir());
        with(c -> { if (realDir) c.rmdir(real(path)); else c.rm(real(path)); return null; });
    }

    @Override public synchronized void close() { if (session != null) session.disconnect(); }
}
