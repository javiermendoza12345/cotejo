package app.cotejo.core;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Random;
import java.util.TreeMap;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DataTest {
    private static byte[] b(String s) { return s.getBytes(StandardCharsets.UTF_8); }

    @Test void csvRoundTrip() throws Exception {
        String s = "id;texto\n1;\"a;b\"\n2;\"línea\nnueva \"\"x\"\"\"\n";
        TableData t = TableData.load("a.csv", b(s), "auto");
        assertEquals(';', t.delimiter);
        assertEquals("a;b", t.sheets.get(0).rows.get(1)[1]);
        assertEquals("línea\nnueva \"x\"", t.sheets.get(0).rows.get(2)[1]);
        assertEquals(s, new String(t.save(), StandardCharsets.UTF_8));
        TableData h = TableData.load("a.html", b("<table><tr><th>A</th><td>1 &amp; 2</td></tr></table>"), "auto");
        assertEquals("1 & 2", h.sheets.get(0).rows.get(0)[1]);
        assertFalse(h.canSave());
    }

    private static TableDiff diff(String a, String z, TableDiff.Options o) throws Exception {
        var l = TableData.load("a.csv", b(a), ",").sheets.get(0);
        var r = TableData.load("b.csv", b(z), ",").sheets.get(0);
        if (o.columns.isEmpty()) o.columns = TableDiff.defaults(l, r, o.header);
        return new TableDiff(l, r, o);
    }

    private static int count(TableDiff d, byte k) { return (int) d.rows.stream().filter(r -> r.kind() == k).count(); }

    @Test void tablesMatchByKeyAndColumnName() throws Exception {
        TableDiff.Options o = new TableDiff.Options();
        TableDiff d = diff("id,n,p\n1,a,10\n2,b,20\n3,c,30\n", "id,p,n\n3,30,c\n1,10.004,a\n4,1,z\n", withKey(o));
        assertEquals(1, count(d, Alignment.LEFT));
        assertEquals(1, count(d, Alignment.RIGHT));
        assertEquals(1, count(d, Alignment.DIFF));
        for (var c : o.columns) if (c.left == 2) c.tolerance = 0.01;
        d = diff("id,n,p\n1,a,10\n2,b,20\n3,c,30\n", "id,p,n\n3,30,c\n1,10.004,a\n4,1,z\n", o);
        assertEquals(0, count(d, Alignment.DIFF));
    }

    private static TableDiff.Options withKey(TableDiff.Options o) throws Exception {
        o.header = true;
        o.sort = true;
        TableDiff.Column id = new TableDiff.Column(0, 0), n = new TableDiff.Column(1, 2), p = new TableDiff.Column(2, 1);
        id.key = true;
        o.columns.addAll(List.of(id, n, p));
        return o;
    }

    @Test void excelKeepsUntouchedCells() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (XSSFWorkbook w = new XSSFWorkbook()) {
            var s = w.createSheet("Hoja");
            var r = s.createRow(0);
            r.createCell(0).setCellValue(2);
            r.createCell(1).setCellFormula("A1*2");
            r.createCell(2).setCellValue("x");
            w.getCreationHelper().createFormulaEvaluator().evaluateAll();
            w.write(out);
        }
        TableData t = TableData.load("a.xlsx", out.toByteArray(), "auto");
        assertEquals("4", t.sheets.get(0).rows.get(0)[1]);
        t.sheets.get(0).rows.get(0)[2] = "nuevo";
        try (XSSFWorkbook w = new XSSFWorkbook(new ByteArrayInputStream(t.save()))) {
            assertEquals("A1*2", w.getSheetAt(0).getRow(0).getCell(1).getCellFormula());
            assertEquals("nuevo", w.getSheetAt(0).getRow(0).getCell(2).getStringCellValue());
        }
        assertTrue(Converters.toDoc("a.xlsx", out.toByteArray(), null, null).text().contains("Hoja"));
    }

    @Test void byteDiffDescribesBothFiles() {
        Random r = new Random(2);
        for (int k = 0; k < 300; k++) {
            byte[] a = new byte[r.nextInt(3000)];
            r.nextBytes(a);
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            int cut = a.length == 0 ? 0 : r.nextInt(a.length), skip = Math.min(a.length - cut, r.nextInt(20));
            o.write(a, 0, cut);
            for (int i = r.nextInt(20); i > 0; i--) o.write(r.nextInt());
            o.write(a, cut + skip, a.length - cut - skip);
            byte[] z = o.toByteArray();
            for (boolean align : new boolean[] {true, false}) {
                ByteDiff d = new ByteDiff(a, z, align);
                int i = 0, j = 0;
                for (ByteDiff.Run x : d.runs) {
                    if (x.left() >= 0) { assertEquals(i, x.left()); i += x.len(); }
                    if (x.right() >= 0) { assertEquals(j, x.right()); j += x.len(); }
                    if (x.same()) for (int q = 0; q < x.len(); q++) assertEquals(a[x.left() + q], z[x.right() + q]);
                }
                assertEquals(a.length, i);
                assertEquals(z.length, j);
                assertEquals(java.util.Arrays.equals(a, z), d.differences == 0);
            }
        }
    }

    @Test void imagesCountPixels() {
        BufferedImage a = new BufferedImage(10, 10, BufferedImage.TYPE_INT_ARGB), c = new BufferedImage(10, 10, BufferedImage.TYPE_INT_ARGB);
        for (int i = 0; i < 100; i++) { a.setRGB(i % 10, i / 10, 0xff102030); c.setRGB(i % 10, i / 10, i < 5 ? 0xffffffff : i < 9 ? 0xff122030 : 0xff102030); }
        ImageDiff d = new ImageDiff(a, c, 0, 0, 4, ImageDiff.Mode.TOLERANCE, ImageDiff.noReplacements());
        assertEquals(5, d.different);
        assertEquals(4, d.similar);
        assertEquals(91, d.same);
        assertEquals(a.getRGB(3, 3), ImageDiff.rotate(ImageDiff.rotate(ImageDiff.rotate(ImageDiff.rotate(a)))).getRGB(3, 3));
    }

    @Test void registryFilesRoundTrip() {
        String s = "Windows Registry Editor Version 5.00\r\n\r\n[HKEY_CURRENT_USER\\A]\r\n@=\"def\"\r\n\"n\\\\x\"=dword:0000001f\r\n\"b\"=hex:01,02,\\\r\n  03\r\n\"q\"=\"c:\\\\a \\\"b\\\"\"\r\n";
        RegData d = RegData.parse(s);
        TreeMap<String, String> k = d.keys.get("HKEY_CURRENT_USER\\A");
        assertEquals(4, k.size());
        assertEquals("c:\\a \"b\"", RegData.display(k.get("q")));
        assertEquals(d.keys, RegData.parse(d.export()).keys);
        assertTrue(RegData.isLive("HKCU\\Software") && !RegData.isLive("C:\\a.reg"));
    }

    @Test void masks() {
        assertTrue(Masks.matches("*.java;*.xml", "A.JAVA"));
        assertFalse(Masks.matches("*.java", "a.javax"));
        assertTrue(Masks.matches("a?c", "abc"));
        assertEquals("x.png", Masks.translate("*.gif", "*.png", "x.gif"));
    }

    @Test void executableVersion() throws Exception {
        File f = new File("C:/Windows/System32/notepad.exe");
        org.junit.jupiter.api.Assumptions.assumeTrue(f.exists());
        assertEquals("Microsoft Corporation", PeVersion.read(Files.readAllBytes(f.toPath())).get("CompanyName"));
    }

    @Test void mediaTagsAreRead(@TempDir File dir) throws Exception {
        // Minimal ID3v2.3 tag followed by silent MPEG frames.
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] title = "Canción".getBytes(StandardCharsets.ISO_8859_1);
        int n = title.length + 1;
        o.write(new byte[] {'I', 'D', '3', 3, 0, 0, 0, 0, 0, (byte) (n + 10), 'T', 'I', 'T', '2', 0, 0, 0, (byte) n, 0, 0, 0});
        o.write(title);
        for (int i = 0; i < 20; i++) { byte[] fr = new byte[417]; fr[0] = (byte) 0xff; fr[1] = (byte) 0xfb; fr[2] = (byte) 0x90; fr[3] = 0x64; o.write(fr); }
        File f = new File(dir, "a.mp3");
        Files.write(f.toPath(), o.toByteArray());
        assertTrue(MediaTags.read(f).containsValue("Canción"), MediaTags.read(f).toString());
    }

    @Test void documentsBecomeText() throws Exception {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        try (var d = new org.apache.poi.xwpf.usermodel.XWPFDocument()) { d.createParagraph().createRun().setText("Hola Word"); d.write(o); }
        assertTrue(Converters.toDoc("a.docx", o.toByteArray(), null, null).text().contains("Hola Word"));
        o.reset();
        try (var d = new org.apache.pdfbox.pdmodel.PDDocument()) {
            var p = new org.apache.pdfbox.pdmodel.PDPage();
            d.addPage(p);
            try (var c = new org.apache.pdfbox.pdmodel.PDPageContentStream(d, p)) { c.beginText(); c.setFont(new org.apache.pdfbox.pdmodel.font.PDType1Font(org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName.HELVETICA), 12); c.newLineAtOffset(50, 700); c.showText("Hola PDF"); c.endText(); }
            d.save(o);
        }
        assertTrue(Converters.toDoc("a.pdf", o.toByteArray(), null, null).text().contains("Hola PDF"));
        assertTrue(Converters.toDoc("a.rtf", b("{\\rtf1 Hola RTF}"), null, null).text().contains("Hola RTF"));
    }
}
