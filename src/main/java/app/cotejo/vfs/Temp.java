package app.cotejo.vfs;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;

/** Temporary files in a private folder that is removed at exit. */
public final class Temp {
    private static Path dir;

    private Temp() {}

    private static synchronized Path dir() throws IOException {
        if (dir == null) {
            dir = Files.createTempDirectory("cotejo");
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                try (Stream<Path> s = Files.walk(dir)) { s.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete()); } catch (IOException ignored) { }
            }));
        }
        return dir;
    }

    public static File file() throws IOException { return Files.createTempFile(dir(), "f", ".tmp").toFile(); }

    /** Temporary file that keeps a readable name, for tools that depend on the extension. */
    public static File named(String name) throws IOException {
        return Files.createTempDirectory(dir(), "d").resolve(name.replaceAll("[\\\\/:*?\"<>|]", "_")).toFile();
    }

    public static void delete(File f) { if (f != null && !f.delete()) f.deleteOnExit(); }
}
