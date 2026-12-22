package app.cotejo.vfs;

import app.cotejo.core.Json;
import java.util.LinkedHashMap;
import java.util.Map;

/** Named connection settings. */
public final class Profile {
    public static final String[] TYPES = {"sftp", "ftp", "ftps", "webdav", "s3", "dropbox", "onedrive", "svn"};

    public String name = "", type = "sftp", host = "", user = "", keyFile = "", basePath = "/";
    /** S3 only. Host is an optional alternative endpoint. */
    public String bucket = "", region = "us-east-1";
    public int port;
    public boolean implicitTls, agent;
    /** Encrypted with the operating system account; empty means ask every time. */
    public String secret = "";
    /** Clear password for this run only. */
    public transient String password;

    @Override public String toString() { return name; }

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", name); m.put("type", type); m.put("host", host); m.put("port", port); m.put("user", user); m.put("keyFile", keyFile);
        m.put("basePath", basePath); m.put("bucket", bucket); m.put("region", region); m.put("implicitTls", implicitTls); m.put("agent", agent); m.put("secret", secret);
        return m;
    }

    public static Profile fromMap(Map<String, Object> m) {
        Profile p = new Profile();
        p.name = Json.str(m, "name", ""); p.type = Json.str(m, "type", "sftp"); p.host = Json.str(m, "host", ""); p.port = Json.num(m, "port", 0);
        p.user = Json.str(m, "user", ""); p.keyFile = Json.str(m, "keyFile", ""); p.basePath = Json.str(m, "basePath", "/");
        p.bucket = Json.str(m, "bucket", ""); p.region = Json.str(m, "region", "us-east-1"); p.implicitTls = Json.bool(m, "implicitTls", false);
        p.agent = Json.bool(m, "agent", false); p.secret = Json.str(m, "secret", "");
        return p;
    }

    /** Password or token, asking for it if it was not stored. */
    String resolvePassword(boolean required) throws java.io.IOException {
        if (password == null && !secret.isEmpty()) password = Secrets.unprotect(secret);
        if (password == null && required) {
            password = Vfs.prompter.password((type.equals("dropbox") || type.equals("onedrive") ? "Token de acceso para " : type.equals("s3") ? "Clave secreta de " : "Contraseña de ") + (user.isEmpty() ? "" : user + "@") + (host.isEmpty() ? name : host));
            if (password == null) throw new java.io.IOException("Conexión cancelada");
        }
        return password == null ? "" : password;
    }
}
