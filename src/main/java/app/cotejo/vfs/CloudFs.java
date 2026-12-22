package app.cotejo.vfs;

import app.cotejo.core.Json;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Dropbox and OneDrive through their web APIs, using an access token created by the user. */
abstract class CloudFs extends RemoteFs {
    final Profile p;
    final String uri, base;

    CloudFs(Profile p, String uri) throws IOException {
        this.p = p;
        this.uri = uri;
        base = normalize(p.basePath).equals("/") ? "" : normalize(p.basePath);
    }

    @Override public String uri() { return uri; }
    String real(String path) { return path.equals("/") ? base : base + path; }
    HttpRequest.Builder auth(String url) throws IOException { return Http.request(url).header("Authorization", "Bearer " + p.resolvePassword(true).trim()); }

    private static byte[] chunk(RandomAccessFile f, int max) throws IOException {
        byte[] b = new byte[(int) Math.min(max, f.length() - f.getFilePointer())];
        f.readFully(b);
        return b;
    }

    static final class Dropbox extends CloudFs {
        private static final String API = "https://api.dropboxapi.com/2/files/", CONTENT = "https://content.dropboxapi.com/2/files/";
        private static final int CHUNK = 32 << 20;

        Dropbox(Profile p, String uri) throws IOException { super(p, uri); }

        /** Header-safe JSON: the writer escapes everything but its own line breaks. */
        private static String line(Object o) { return Json.write(o).replace("\n", ""); }

        private Map<String, Object> call(String fn, Object arg) throws IOException {
            return Json.parseObject(Http.text(auth(API + fn).header("Content-Type", "application/json").POST(BodyPublishers.ofString(line(arg))).build()));
        }

        @Override public List<Entry> list(String path) throws IOException {
            List<Entry> r = new ArrayList<>();
            Map<String, Object> a = call("list_folder", Map.of("path", real(path)));
            while (true) {
                for (Map<String, Object> e : Json.maps(a, "entries")) {
                    boolean d = "folder".equals(e.get(".tag"));
                    r.add(new Entry(Json.str(e, "name", ""), d, Json.lng(e, "size", 0), d ? 0 : Instant.parse(Json.str(e, "client_modified", "1970-01-01T00:00:00Z")).toEpochMilli()));
                }
                if (!Json.bool(a, "has_more", false)) return r;
                a = call("list_folder/continue", Map.of("cursor", Json.str(a, "cursor", "")));
            }
        }

        @Override public InputStream read(String path) throws IOException {
            return Http.spool(Http.send(auth(CONTENT + "download").header("Dropbox-API-Arg", line(Map.of("path", real(path)))).POST(BodyPublishers.noBody()).build()).body());
        }

        @Override public void write(String path, File c, long modified) throws IOException {
            Map<String, Object> commit = new LinkedHashMap<>();
            commit.put("path", real(path));
            commit.put("mode", "overwrite");
            if (modified > 0) commit.put("client_modified", Instant.ofEpochSecond(modified / 1000).toString());
            try (RandomAccessFile f = new RandomAccessFile(c, "r")) {
                if (f.length() <= CHUNK) { send("upload", commit, chunk(f, CHUNK)); return; }
                String id = Json.str(Json.parseObject(send("upload_session/start", Map.of(), chunk(f, CHUNK))), "session_id", "");
                while (f.length() - f.getFilePointer() > CHUNK) { long at = f.getFilePointer(); send("upload_session/append_v2", Map.of("cursor", Map.of("session_id", id, "offset", at)), chunk(f, CHUNK)); }
                long at = f.getFilePointer();
                send("upload_session/finish", Map.of("cursor", Map.of("session_id", id, "offset", at), "commit", commit), chunk(f, CHUNK));
            }
        }

        private String send(String fn, Object arg, byte[] data) throws IOException {
            return Http.text(auth(CONTENT + fn).header("Dropbox-API-Arg", line(arg)).header("Content-Type", "application/octet-stream").POST(BodyPublishers.ofByteArray(data)).build());
        }

        @Override public void mkdir(String path) throws IOException { call("create_folder_v2", Map.of("path", real(path))); }
        @Override public void delete(String path, boolean dir) throws IOException { call("delete_v2", Map.of("path", real(path))); }
        @Override public void rename(String a, String b) throws IOException { call("move_v2", Map.of("from_path", real(a), "to_path", real(b))); }
    }

    static final class OneDrive extends CloudFs {
        private static final String API = "https://graph.microsoft.com/v1.0/me/drive/root";
        /** Upload fragments must be a multiple of 320 KiB. */
        private static final int CHUNK = 30 * 320 * 1024;

        OneDrive(Profile p, String uri) throws IOException { super(p, uri); }

        private String url(String path, String action) {
            String r = real(path);
            return r.isEmpty() ? API + action : API + ":" + Http.path(r) + (action.isEmpty() ? "" : ":" + action);
        }

        private static Entry entry(Map<String, Object> e) {
            boolean d = e.containsKey("folder");
            String t = Json.str(Json.map(e, "fileSystemInfo"), "lastModifiedDateTime", Json.str(e, "lastModifiedDateTime", "1970-01-01T00:00:00Z"));
            return new Entry(Json.str(e, "name", ""), d, d ? 0 : Json.lng(e, "size", 0), Instant.parse(t).toEpochMilli());
        }

        @Override public List<Entry> list(String path) throws IOException {
            List<Entry> r = new ArrayList<>();
            String next = url(path, "/children?$top=200");
            while (!next.isEmpty()) {
                if (!next.startsWith("https://graph.microsoft.com/")) throw new IOException("Respuesta inesperada de OneDrive");
                Map<String, Object> a = Json.parseObject(Http.text(auth(next).build()));
                for (Map<String, Object> e : Json.maps(a, "value")) r.add(entry(e));
                next = Json.str(a, "@odata.nextLink", "");
            }
            return r;
        }

        @Override public InputStream read(String path) throws IOException {
            // The content address redirects to a pre-signed link that must not receive the token.
            Map<String, Object> a = Json.parseObject(Http.text(auth(url(path, "")).build()));
            String link = Json.str(a, "@microsoft.graph.downloadUrl", "");
            if (!link.startsWith("https://")) throw new IOException("OneDrive no permite descargar " + path);
            return Http.spool(Http.follow(link));
        }

        @Override public void write(String path, File c, long modified) throws IOException {
            if (c.length() < 4 << 20) Http.text(auth(url(path, "/content")).PUT(BodyPublishers.ofFile(c.toPath())).build());
            else try (RandomAccessFile f = new RandomAccessFile(c, "r")) {
                String s = Http.text(auth(url(path, "/createUploadSession")).header("Content-Type", "application/json").POST(BodyPublishers.ofString("{\"item\":{\"@microsoft.graph.conflictBehavior\":\"replace\"}}")).build());
                String up = Json.str(Json.parseObject(s), "uploadUrl", "");
                while (f.getFilePointer() < f.length()) {
                    long at = f.getFilePointer();
                    byte[] b = chunk(f, CHUNK);
                    Http.text(Http.request(up).header("Content-Range", "bytes " + at + "-" + (at + b.length - 1) + "/" + f.length()).PUT(BodyPublishers.ofByteArray(b)).build());
                }
            }
            if (modified > 0) setModified(path, modified);
        }

        private void patch(String path, Object body) throws IOException { Http.text(auth(url(path, "")).header("Content-Type", "application/json").method("PATCH", BodyPublishers.ofString(Json.write(body))).build()); }

        @Override public void setModified(String path, long t) throws IOException { patch(path, Map.of("fileSystemInfo", Map.of("lastModifiedDateTime", Instant.ofEpochSecond(t / 1000).toString()))); }
        @Override public void rename(String a, String b) throws IOException { patch(a, Map.of("name", b.substring(b.lastIndexOf('/') + 1))); }
        @Override public void delete(String path, boolean dir) throws IOException { Http.text(auth(url(path, "")).DELETE().build()); }
        @Override public void mkdir(String path) throws IOException {
            Http.text(auth(url(parentOf(path), "/children")).header("Content-Type", "application/json").POST(BodyPublishers.ofString(Json.write(Map.of("name", path.substring(path.lastIndexOf('/') + 1), "folder", Map.of())))).build());
        }
    }
}
