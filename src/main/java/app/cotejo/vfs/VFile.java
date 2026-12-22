package app.cotejo.vfs;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;

/** A file or folder in any supported storage. Metadata is captured when the object is created. */
public abstract class VFile {
    public abstract String name();
    public abstract boolean isDirectory();
    public abstract long size();
    /** Epoch milliseconds, or 0 when unknown. */
    public abstract long modified();
    public abstract boolean exists();
    public abstract VFile parent();
    public abstract List<VFile> list() throws IOException;
    /** Reference to a child, whether or not it exists. */
    public abstract VFile child(String name) throws IOException;
    public abstract InputStream read() throws IOException;
    /** Creates or replaces the content of this file from a local file. */
    public abstract void write(File content, long modified) throws IOException;
    public abstract void mkdir() throws IOException;
    /** Deletes this file, or this folder with everything inside. */
    public abstract void delete() throws IOException;
    public abstract void rename(String newName) throws IOException;
    public abstract void setModified(long time) throws IOException;
    /** Text that {@link Vfs#resolve} turns back into this file. */
    public abstract String path();

    public String attributes() { return ""; }
    public void setAttributes(String a) throws IOException { throw new IOException("Este almacenamiento no admite atributos"); }
    /** CRC32 when the storage already knows it, else -1. */
    public long crc() { return -1; }
    /** Symbolic link or junction that is not being followed. */
    public boolean isLink() { return false; }
    /** The real file when it is in the local file system. */
    public File local() { return null; }
    public boolean readOnly() { return false; }
    /** Snapshots have metadata but no content. */
    public boolean hasContent() { return true; }
    /** Writes pending changes (archives are rewritten once). */
    public void flush() throws IOException {}

    public byte[] readAll() throws IOException {
        if (size() > 1_500_000_000L) throw new IOException("El archivo es demasiado grande para abrirlo: " + name());
        try (InputStream in = read()) { return in.readAllBytes(); }
    }

    /** Rejects names that could escape the target folder. */
    protected static String safe(String n) throws IOException {
        if (n.isEmpty() || n.equals(".") || n.equals("..") || n.indexOf('/') >= 0 || n.indexOf('\0') >= 0 || n.indexOf('\n') >= 0 || n.indexOf('\r') >= 0)
            throw new IOException("Nombre de archivo no válido: " + n);
        return n;
    }

    @Override public String toString() { return path(); }
}
