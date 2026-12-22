package app.cotejo.core;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class TextTest {
    private static int lcs(int[] a, int[] b) {
        int[][] t = new int[a.length + 1][b.length + 1];
        for (int i = a.length - 1; i >= 0; i--) for (int j = b.length - 1; j >= 0; j--) t[i][j] = a[i] == b[j] ? t[i + 1][j + 1] + 1 : Math.max(t[i + 1][j], t[i][j + 1]);
        return t[0][0];
    }

    /** Common elements left by a diff; also checks that blocks are ordered and what is outside them is equal. */
    private static int common(int[] a, int[] b, List<Diff.Block> d) {
        int i = 0, j = 0, n = 0;
        for (Diff.Block x : d) {
            assertEquals(x.aStart() - i, x.bStart() - j);
            while (i < x.aStart()) { assertEquals(a[i++], b[j++]); n++; }
            assertTrue(x.aEnd() >= x.aStart() && x.bEnd() >= x.bStart());
            i = x.aEnd(); j = x.bEnd();
        }
        assertEquals(a.length - i, b.length - j);
        while (i < a.length) { assertEquals(a[i++], b[j++]); n++; }
        return n;
    }

    @Test void diffIsMinimalAndValid() {
        Random r = new Random(7);
        for (int k = 0; k < 3000; k++) {
            int[] a = r.ints(r.nextInt(25), 0, 1 + r.nextInt(6)).toArray(), b = r.ints(r.nextInt(25), 0, 1 + r.nextInt(6)).toArray();
            assertEquals(lcs(a, b), common(a, b, Diff.diff(a, b)));
            common(a, b, Diff.diff(a, b, true));
        }
    }

    @Test void diffHandlesLargeInputs() {
        Random r = new Random(1);
        int[] a = r.ints(200_000, 0, 50_000).toArray(), b = a.clone();
        for (int i = 0; i < 500; i++) b[r.nextInt(b.length)] = -1 - i;
        assertTimeoutPreemptively(java.time.Duration.ofSeconds(10), () -> assertTrue(common(a, b, Diff.diff(a, b)) >= a.length - 500));
        int[] c = r.ints(60_000, 0, 60_000).toArray(), d = r.ints(60_000, 0, 60_000).toArray();
        assertTimeoutPreemptively(java.time.Duration.ofSeconds(20), () -> common(c, d, Diff.diff(c, d)));
    }

    @Test void documentEditsMatchAPlainString() {
        Random r = new Random(3);
        String[] bits = {"a", "bc", "\n", "\r\n", "\r", "xyz\nq", ""};
        for (int k = 0; k < 400; k++) {
            StringBuilder s = new StringBuilder();
            for (int i = r.nextInt(12); i > 0; i--) s.append(bits[r.nextInt(bits.length)]);
            TextDoc d = new TextDoc(s.toString());
            assertEquals(s.toString(), d.text());
            List<String> states = new ArrayList<>(List.of(d.text()));
            for (int i = 0; i < 8; i++) {
                int l1 = r.nextInt(d.size()), l2 = l1 + r.nextInt(d.size() - l1), c1 = r.nextInt(d.line(l1).length() + 1), c2 = r.nextInt(d.line(l2).length() + 1);
                if (l1 == l2 && c2 < c1) { int t = c1; c1 = c2; c2 = t; }
                String before = d.text(0, 0, l1, c1), after = d.text(l2, c2, d.size() - 1, d.line(d.size() - 1).length()), ins = "N" + r.nextInt(9);
                d.beginGroup();
                d.replace(l1, c1, l2, c2, ins);
                d.endGroup();
                assertEquals(before + ins + after, d.text());
                states.add(d.text());
            }
            for (int i = states.size() - 2; i >= 0; i--) { if (states.get(i).equals(states.get(i + 1))) continue; d.undo(); }
            assertEquals(states.get(0), d.text());
            for (int i = 0; i < 20; i++) d.redo();
            assertEquals(states.get(states.size() - 1), d.text());
        }
    }

    @Test void savingMarksCleanAndUndoMarksDirty() {
        TextDoc d = new TextDoc("a\nb");
        assertFalse(d.isDirty());
        d.replace(0, 0, 0, 1, "z");
        assertTrue(d.isDirty());
        d.undo();
        assertFalse(d.isDirty());
        d.redo();
        d.markSaved();
        assertFalse(d.isDirty());
        d.undo();
        assertTrue(d.isDirty());
    }

    @Test void encodingsSurviveARoundTrip() throws Exception {
        String s = "Añó €\r\nü\n";
        for (byte[] b : new byte[][] {s.getBytes(StandardCharsets.UTF_8), ("\uFEFF" + s).getBytes(StandardCharsets.UTF_8), ("\uFEFF" + s).getBytes(StandardCharsets.UTF_16LE), ("\uFEFF" + s).getBytes(StandardCharsets.UTF_16BE), s.getBytes("windows-1252")}) {
            TextDoc d = TextIO.decode(b, null);
            assertEquals(s, d.text());
            assertArrayEquals(b, TextIO.encode(d));
            assertFalse(TextIO.looksBinary(b));
        }
        assertTrue(TextIO.looksBinary(new byte[] {1, 0, 2, 0, 0, 0, 7}));
        TextDoc d = new TextDoc("日本");
        d.charset = java.nio.charset.Charset.forName("windows-1252");
        assertThrows(java.nio.charset.CharacterCodingException.class, () -> TextIO.encode(d));
    }

    private static Alignment align(String a, String b, TextRules r) {
        return align(a, b, r, "x.java");
    }

    private static Alignment align(String a, String b, TextRules r, String file) {
        Grammar g = Grammar.forFile(file, List.of());
        return Alignment.of(new Analysis(new TextDoc(a), g, r, true), new Analysis(new TextDoc(b), g, r, false), r, List.of());
    }

    @Test void alignmentKeepsEveryLineInOrder() {
        Random r = new Random(5);
        String[] w = {"uno", "dos", "tres", "", "  uno", "uno dos tres", "uno dos cuatro", "}"};
        for (int k = 0; k < 1500; k++) {
            TextRules rules = new TextRules();
            rules.alignMode = r.nextInt(3);
            rules.ignoreBlankLines = r.nextBoolean();
            rules.ignoreLeading = r.nextBoolean();
            rules.neverAlignDifferences = r.nextBoolean();
            String[] x = r.ints(r.nextInt(15), 0, w.length).mapToObj(i -> w[i]).toArray(String[]::new), y = r.ints(r.nextInt(15), 0, w.length).mapToObj(i -> w[i]).toArray(String[]::new);
            TextDoc da = new TextDoc(String.join("\n", x)), db = new TextDoc(String.join("\n", y));
            Alignment al = align(da.text(), db.text(), rules);
            int i = 0, j = 0;
            for (int q = 0; q < al.rows; q++) {
                if (al.left[q] >= 0) assertEquals(i++, al.left[q]);
                if (al.right[q] >= 0) assertEquals(j++, al.right[q]);
                if (al.kind[q] == Alignment.SAME) assertEquals(da.line(al.left[q]), db.line(al.right[q]));
                if (al.kind[q] == Alignment.LEFT) assertEquals(-1, al.right[q]);
                if (al.kind[q] == Alignment.RIGHT) assertEquals(-1, al.left[q]);
            }
            assertEquals(da.size(), i);
            assertEquals(db.size(), j);
        }
    }

    @Test void rulesTurnDifferencesIntoMinorOnes() {
        TextRules r = new TextRules();
        assertTrue(align("int a = 1; // uno\nb", "int a = 1; // dos\nb", r).countImportant() > 0);
        r.ignoreComments = true;
        assertEquals(0, align("int a = 1; // uno\nb", "int a = 1; // dos\nb", r).countImportant());
        assertTrue(align("int a = 1; // uno", "int a = 2; // uno", r).countImportant() > 0);
        assertEquals(0, align("/* a\n b */ x();", "/* a\n c */ x();", r).countImportant());
        r = new TextRules();
        r.ignoreCase = true;
        assertEquals(0, align("Hola", "hOLA", r).countImportant());
        r = new TextRules();
        r.ignoreLeading = r.ignoreTrailing = r.ignoreEmbedded = true;
        assertEquals(0, align("  a  b ", "a b", r).countImportant());
        r = new TextRules();
        r.regexes.add("\\d{4}-\\d\\d-\\d\\d");
        assertEquals(0, align("fecha 2026-01-01 x", "fecha 2025-12-31 x", r).countImportant());
        r = new TextRules();
        r.replacements.add(new TextRules.Replacement("viejo", "nuevo", false, true, true));
        assertEquals(0, align("viejo();", "nuevo();", r).countImportant());
        assertTrue(align("viejos();", "nuevos();", r).countImportant() > 0);
    }

    @Test void mergeCombinesIndependentChanges() {
        TextDoc b = new TextDoc("1\n2\n3\n4\n5\n");
        var m = Merge3.auto(b, new TextDoc("1\nX\n3\n4\n5\n"), new TextDoc("1\n2\n3\n4\nY\n"));
        assertEquals(0, m.conflicts());
        assertEquals("1\nX\n3\n4\nY\n", m.output().text());
        m = Merge3.auto(b, new TextDoc("1\n2\n3\n4\n5\n6\n"), new TextDoc("1\n2\n3\n4\n5\n6\n"));
        assertEquals(0, m.conflicts());
        assertEquals("1\n2\n3\n4\n5\n6\n", m.output().text());
        m = Merge3.auto(b, new TextDoc("1\nX\n3\n4\n5\n"), new TextDoc("1\nY\n3\n4\n5\n"));
        assertEquals(1, m.conflicts());
        assertTrue(m.output().text().contains("<<<<<<<") && m.output().text().contains(">>>>>>>"));
    }

    @Test void mergeWithAnUnchangedSideGivesTheOther() {
        Random r = new Random(11);
        for (int k = 0; k < 1500; k++) {
            String[] w = {"a", "b", "c", "d"};
            java.util.function.Supplier<String> t = () -> { StringBuilder s = new StringBuilder(); for (int i = r.nextInt(12); i > 0; i--) s.append(w[r.nextInt(4)]).append('\n'); return s.toString(); };
            String b = t.get(), x = t.get();
            for (var m : List.of(Merge3.auto(new TextDoc(b), new TextDoc(b), new TextDoc(x)), Merge3.auto(new TextDoc(b), new TextDoc(x), new TextDoc(b)), Merge3.auto(new TextDoc(b), new TextDoc(x), new TextDoc(x)))) {
                assertEquals(0, m.conflicts());
                assertEquals(x, m.output().text());
            }
        }
    }

    @Test void unifiedPatchCanBeReadBack() {
        TextDoc a = new TextDoc("1\n2\n3\n4\n5\n6\n7\n8\n9\n"), b = new TextDoc("1\n2\nX\n4\n5\n6\n7\n8\nY");
        String p = Patch.unified("a.txt", "b.txt", a, b, 2);
        assertTrue(p.contains("--- a.txt") && p.contains("-3\n+X\n") && p.contains("\\ No newline"), p);
        List<Patch.FilePatch> l = Patch.parse(p);
        assertEquals(1, l.size());
        assertTrue(l.get(0).left().contains("3\n") && l.get(0).right().contains("X\n") && !l.get(0).right().contains("\n3\n"));
        String two = "diff --git a/x b/x\n--- a/x\n+++ b/x\n@@ -1 +1 @@\n-a\n+b\ndiff --git a/y b/y\nnew file mode 100644\n--- /dev/null\n+++ b/y\n@@ -0,0 +1,2 @@\n+uno\n+dos\n";
        l = Patch.parse(two);
        assertEquals(2, l.size());
        assertEquals("uno\ndos", l.get(1).right().strip());
        assertEquals(1, Patch.parse("2c2\n< dos\n---\n> DOS\n").size());
    }

    @Test void jsonKeepsValues() {
        String s = "{\"a\":[1,2.5,true,null,\"x\\n\\u00e1\\\"\"],\"b\":{\"c\":{}}}";
        Object o = Json.parse(s);
        assertEquals(o, Json.parse(Json.write(o)));
        assertThrows(RuntimeException.class, () -> Json.parse("{\"a\":"));
        TextRules r = new TextRules();
        r.ignoreCase = true;
        r.regexes.add("a|b");
        r.replacements.add(new TextRules.Replacement("x", "y", true, false, false));
        assertEquals(r.toMap(), TextRules.fromMap(Json.parseObject(Json.write(r.toMap()))).toMap());
    }

    @Test void reportsEscapeContent() {
        String h = Report.text("a<b", "c", new TextDoc("<script>alert(1)</script>"), new TextDoc("x"), Grammar.PLAIN, new TextRules(), -1);
        assertFalse(h.contains("<script>alert"));
        assertTrue(h.contains("a&lt;b"));
        assertEquals("uno;\"d;s\";\"c\"\"x\"", TableData.csv(new String[] {"uno", "d;s", "c\"x"}, ';'));
        assertEquals(3, Arrays.asList(TableData.csv(new String[] {"a", "b", "c"}, ',').split(",")).size());
    }
}
