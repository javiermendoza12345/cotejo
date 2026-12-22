package app.cotejo.core;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/** Text decoding with encoding detection, and encoding for saving. */
public final class TextIO {
    private TextIO() {}

    public static final Charset ANSI = Charset.forName("windows-1252");

    public static TextDoc decode(byte[] d, Charset forced) {
        Charset cs = forced;
        int skip = 0;
        if (d.length >= 3 && (d[0] & 255) == 0xEF && (d[1] & 255) == 0xBB && (d[2] & 255) == 0xBF) {
            if (cs == null || cs.equals(StandardCharsets.UTF_8)) { cs = StandardCharsets.UTF_8; skip = 3; }
        } else if (d.length >= 2 && (d[0] & 255) == 0xFF && (d[1] & 255) == 0xFE) {
            if (cs == null || cs.equals(StandardCharsets.UTF_16LE)) { cs = StandardCharsets.UTF_16LE; skip = 2; }
        } else if (d.length >= 2 && (d[0] & 255) == 0xFE && (d[1] & 255) == 0xFF) {
            if (cs == null || cs.equals(StandardCharsets.UTF_16BE)) { cs = StandardCharsets.UTF_16BE; skip = 2; }
        }
        if (cs == null) cs = detect(d);
        TextDoc doc = new TextDoc(cs.decode(ByteBuffer.wrap(d, skip, d.length - skip)).toString());
        doc.charset = cs;
        doc.bom = skip > 0;
        return doc;
    }

    public static Charset detect(byte[] d) {
        int n = Math.min(d.length, 8192), even = 0, odd = 0;
        for (int i = 0; i < n; i++) if (d[i] == 0) { if ((i & 1) == 0) even++; else odd++; }
        if (n >= 4) {
            if (odd > n / 5 && even < n / 50) return StandardCharsets.UTF_16LE;
            if (even > n / 5 && odd < n / 50) return StandardCharsets.UTF_16BE;
        }
        try {
            StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(d));
            return StandardCharsets.UTF_8;
        } catch (CharacterCodingException e) {
            return ANSI;
        }
    }

    /** Encodes the document; fails if some character does not exist in the target encoding. */
    public static byte[] encode(TextDoc doc) throws CharacterCodingException {
        ByteBuffer b = doc.charset.newEncoder().onUnmappableCharacter(CodingErrorAction.REPORT)
                .onMalformedInput(CodingErrorAction.REPORT).encode(CharBuffer.wrap(doc.text()));
        byte[] bom = !doc.bom ? new byte[0] : doc.charset.equals(StandardCharsets.UTF_8) ? new byte[] {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF}
                : doc.charset.equals(StandardCharsets.UTF_16LE) ? new byte[] {(byte) 0xFF, (byte) 0xFE}
                : doc.charset.equals(StandardCharsets.UTF_16BE) ? new byte[] {(byte) 0xFE, (byte) 0xFF} : new byte[0];
        byte[] r = new byte[bom.length + b.remaining()];
        System.arraycopy(bom, 0, r, 0, bom.length);
        b.get(r, bom.length, b.remaining());
        return r;
    }

    /** Heuristic: NUL bytes that do not look like UTF-16 mean binary content. */
    public static boolean looksBinary(byte[] d) {
        int n = Math.min(d.length, 8192), zeros = 0, ctl = 0;
        if (n >= 2 && ((d[0] & 255) == 0xFF && (d[1] & 255) == 0xFE || (d[0] & 255) == 0xFE && (d[1] & 255) == 0xFF)) return false;
        for (int i = 0; i < n; i++) {
            int c = d[i] & 255;
            if (c == 0) zeros++;
            else if (c < 9 || c > 13 && c < 32 && c != 27) ctl++;
        }
        if (zeros > 0) return !detect(d).name().startsWith("UTF-16");
        return ctl > n / 20;
    }
}
