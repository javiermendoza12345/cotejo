package app.cotejo.core;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import javax.swing.text.BadLocationException;
import javax.swing.text.Document;
import javax.swing.text.rtf.RTFEditorKit;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.hwpf.extractor.WordExtractor;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;

/** Turns non-text formats into text so they can be compared. */
public final class Converters {
    public static final String MASKS = "*.docx;*.docm;*.doc;*.pdf;*.rtf;*.xlsx;*.xlsm;*.xls";

    private Converters() {}

    public static TextDoc toDoc(String name, byte[] data, Grammar g, Charset forced) throws IOException {
        String text = null;
        if (g != null && !g.converter.isBlank()) text = external(g.converter, name, data);
        else if (Masks.matches(MASKS, name)) text = builtin(name, data);
        else if (DfmText.isBinary(data)) text = DfmText.convert(data);
        if (text == null) return TextIO.decode(data, forced);
        TextDoc d = new TextDoc(text);
        d.converted = true;
        return d;
    }

    private static String builtin(String name, byte[] data) throws IOException {
        if (data.length == 0) return "";
        String n = name.toLowerCase();
        if (n.endsWith(".docx") || n.endsWith(".docm")) {
            try (XWPFDocument d = new XWPFDocument(new ByteArrayInputStream(data)); XWPFWordExtractor x = new XWPFWordExtractor(d)) { return x.getText(); }
        }
        if (n.endsWith(".doc")) {
            // Word also opens RTF content saved with a .doc extension.
            if (new String(data, 0, Math.min(5, data.length), StandardCharsets.US_ASCII).equals("{\\rtf")) return rtf(data);
            try (WordExtractor x = new WordExtractor(new ByteArrayInputStream(data))) { return x.getText().replace("\r\n", "\n").replace('\r', '\n'); }
        }
        if (n.endsWith(".pdf")) {
            try (PDDocument d = Loader.loadPDF(data)) {
                PDFTextStripper s = new PDFTextStripper();
                s.setSortByPosition(true);
                return s.getText(d);
            }
        }
        if (n.endsWith(".rtf")) return rtf(data);
        StringBuilder b = new StringBuilder();
        for (TableData.Sheet s : TableData.load(name, data, null).sheets) {
            b.append("=== ").append(s.name).append(" ===\n");
            for (String[] r : s.rows) b.append(TableData.csv(r, ',')).append('\n');
        }
        return b.toString();
    }

    private static String rtf(byte[] data) throws IOException {
        RTFEditorKit k = new RTFEditorKit();
        Document d = k.createDefaultDocument();
        try {
            k.read(new ByteArrayInputStream(data), d, 0);
            return d.getText(0, d.getLength());
        } catch (BadLocationException e) {
            throw new IOException(e);
        }
    }

    /** Splits a command line honouring double quotes; no shell is involved. */
    public static List<String> command(String cmd) {
        List<String> r = new ArrayList<>();
        StringBuilder b = new StringBuilder();
        boolean q = false, any = false;
        for (char c : cmd.toCharArray()) {
            if (c == '"') { q = !q; any = true; }
            else if (Character.isWhitespace(c) && !q) { if (any || b.length() > 0) r.add(b.toString()); b.setLength(0); any = false; }
            else b.append(c);
        }
        if (any || b.length() > 0) r.add(b.toString());
        return r;
    }

    private static String external(String cmd, String name, byte[] data) throws IOException {
        int dot = name.lastIndexOf('.');
        File in = File.createTempFile("cotejo", dot < 0 ? ".tmp" : name.substring(dot).replaceAll("[^\\w.]", "")), out = File.createTempFile("cotejo", ".txt");
        try {
            Files.write(in.toPath(), data);
            boolean toFile = cmd.contains("%t");
            List<String> c = command(cmd);
            c.replaceAll(x -> x.replace("%s", in.getPath()).replace("%t", out.getPath()));
            ProcessBuilder p = new ProcessBuilder(c).redirectError(ProcessBuilder.Redirect.DISCARD);
            p.redirectOutput(toFile ? ProcessBuilder.Redirect.DISCARD : ProcessBuilder.Redirect.to(out));
            Process x = p.start();
            x.getOutputStream().close();
            if (!x.waitFor(60, TimeUnit.SECONDS)) { x.destroyForcibly(); throw new IOException("El convertidor tardó demasiado: " + cmd); }
            return TextIO.decode(Files.readAllBytes(out.toPath()), null).text();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException(e);
        } finally {
            Files.deleteIfExists(in.toPath());
            Files.deleteIfExists(out.toPath());
        }
    }
}
