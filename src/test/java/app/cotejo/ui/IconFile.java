package app.cotejo.ui;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/** Build aid: writes the application icon as a Windows .ico with PNG images. */
public final class IconFile {
    public static void main(String[] a) throws Exception {
        int[] sizes = {16, 24, 32, 48, 64, 256};
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        DataOutputStream d = new DataOutputStream(o);
        d.write(new byte[] {0, 0, 1, 0, (byte) sizes.length, 0});
        byte[][] img = new byte[sizes.length][];
        int at = 6 + 16 * sizes.length;
        for (int i = 0; i < sizes.length; i++) {
            ByteArrayOutputStream p = new ByteArrayOutputStream();
            ImageIO.write(Icons.app(sizes[i]), "png", p);
            img[i] = p.toByteArray();
            d.write(new byte[] {(byte) sizes[i], (byte) sizes[i], 0, 0, 1, 0, 32, 0});
            d.writeInt(Integer.reverseBytes(img[i].length));
            d.writeInt(Integer.reverseBytes(at));
            at += img[i].length;
        }
        for (byte[] b : img) d.write(b);
        Files.write(Path.of(a[0]), o.toByteArray());
    }
}
