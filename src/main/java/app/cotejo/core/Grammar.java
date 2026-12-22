package app.cotejo.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Lexical description of a file format: enough for highlighting and for classifying comments and strings. */
public final class Grammar {
    public static final byte TEXT = 0, KEYWORD = 1, COMMENT = 2, STRING = 3, NUMBER = 4, TAG = 5;

    public interface Sink { void token(int start, int end, byte type); }

    public String name, masks;
    public List<String> lineComments = new ArrayList<>();
    public List<String[]> blockComments = new ArrayList<>();
    /** Each entry is {open, close, multiline?"1":""}. */
    public List<String[]> strings = new ArrayList<>();
    public Set<String> keywords = new HashSet<>();
    public boolean caseSensitive = true, markup;
    /** Optional external converter command; %s is the source file and %t the text output. */
    public String converter = "";
    public boolean custom;

    public Grammar(String name, String masks) { this.name = name; this.masks = masks; }

    @Override public String toString() { return name; }

    private static Grammar g(String name, String masks, String line, String block, String str, String kw) {
        Grammar g = new Grammar(name, masks);
        if (!line.isEmpty()) g.lineComments.addAll(Arrays.asList(line.split(" ")));
        if (!block.isEmpty()) for (String b : block.split(";")) g.blockComments.add(b.split(" "));
        for (String s : str.split(" ")) {
            if (s.isEmpty()) continue;
            boolean multi = s.length() == 3 || s.equals("`");
            g.strings.add(new String[] {s, s, multi ? "1" : ""});
        }
        if (!kw.isEmpty()) g.keywords.addAll(Arrays.asList(kw.trim().split("\\s+")));
        return g;
    }

    public static final Grammar PLAIN = new Grammar("Texto", "*.txt;*.log;*.md");
    public static final List<Grammar> BUILTIN = new ArrayList<>();

    static {
        String c = "if else for while do switch case default break continue return goto sizeof typedef struct union enum static extern const volatile void int long short char float double signed unsigned ";
        String oo = "class interface extends implements new this super public private protected abstract final try catch finally throw throws import package instanceof true false null boolean byte ";
        BUILTIN.add(g("Java", "*.java;*.groovy;*.gradle", "//", "/* */", "\"\"\" \" '", c + oo + "synchronized native transient strictfp assert record var sealed permits yield non-sealed"));
        BUILTIN.add(g("Kotlin / Scala", "*.kt;*.kts;*.scala", "//", "/* */", "\"\"\" \" '", oo + "fun val var when is in object companion data open override lateinit by if else for while do return break continue def trait match case lazy implicit with"));
        BUILTIN.add(g("C / C++", "*.c;*.h;*.cpp;*.hpp;*.cc;*.cxx;*.m;*.mm;*.ino", "//", "/* */", "\" '", c + "class namespace template typename using public private protected virtual override new delete this try catch throw bool true false nullptr auto constexpr inline friend operator #include #define #ifdef #ifndef #endif #if #else"));
        BUILTIN.add(g("C#", "*.cs", "//", "/* */", "\"\"\" \" '", c + "class interface namespace using public private protected internal sealed abstract override virtual new this base try catch finally throw bool string object var true false null async await get set partial readonly out ref params is as foreach in lock delegate event where yield record"));
        BUILTIN.add(g("JavaScript / TypeScript", "*.js;*.jsx;*.ts;*.tsx;*.mjs;*.cjs;*.vue", "//", "/* */", "` \" '", "var let const function return if else for while do switch case default break continue new this class extends super import export from as async await try catch finally throw typeof instanceof in of delete void yield true false null undefined interface type enum implements public private protected readonly static declare namespace"));
        BUILTIN.add(g("Python", "*.py;*.pyw", "#", "", "\"\"\" ''' \" '", "def class return if elif else for while in not and or is None True False import from as with try except finally raise pass break continue lambda yield global nonlocal assert del async await match case self"));
        Grammar sql = g("SQL / PL-SQL", "*.sql;*.pks;*.pkb;*.pls;*.plsql;*.prc;*.fnc;*.trg;*.ddl", "--", "/* */", "' \"", "select from where and or not in is null like between exists insert into values update set delete create alter drop table view index sequence package body procedure function trigger begin end declare exception when others then if elsif else loop for while return cursor open fetch close commit rollback join inner left right outer full cross on group by order having union all distinct as asc desc primary key foreign references constraint unique check default number varchar2 varchar char date timestamp clob blob integer grant revoke to merge using matched case replace type rowtype exit out nocopy execute immediate limit offset with");
        sql.caseSensitive = false;
        BUILTIN.add(sql);
        Grammar xml = g("XML / HTML", "*.xml;*.html;*.htm;*.xhtml;*.xsd;*.xsl;*.xslt;*.wsdl;*.svg;*.jsp;*.pom;*.fxml;*.csproj;*.config", "", "<!-- -->", "\" '", "");
        xml.markup = true;
        BUILTIN.add(xml);
        BUILTIN.add(g("JSON", "*.json;*.jsonc;*.ipynb", "//", "/* */", "\"", "true false null"));
        BUILTIN.add(g("YAML", "*.yml;*.yaml", "#", "", "\" '", "true false null yes no on off"));
        BUILTIN.add(g("Properties / INI", "*.properties;*.ini;*.cfg;*.conf;*.toml;*.env;*.editorconfig;.gitignore", "# ;", "", "", "true false"));
        BUILTIN.add(g("CSS", "*.css;*.scss;*.less", "//", "/* */", "\" '", "important media import keyframes font-face"));
        BUILTIN.add(g("Shell", "*.sh;*.bash;*.zsh;*.ksh;Dockerfile;Makefile", "#", "", "\" '", "if then else elif fi for in do done while until case esac function return export local echo exit set unset source FROM RUN COPY CMD ENTRYPOINT ENV WORKDIR EXPOSE"));
        Grammar bat = g("Batch", "*.bat;*.cmd", ":: rem", "", "\"", "if else for in do goto call set echo exit setlocal endlocal exist not errorlevel defined pause");
        bat.caseSensitive = false;
        BUILTIN.add(bat);
        Grammar ps = g("PowerShell", "*.ps1;*.psm1;*.psd1", "#", "<# #>", "\" '", "function param if else elseif foreach for while do switch return try catch finally throw begin process end in filter break continue");
        ps.caseSensitive = false;
        BUILTIN.add(ps);
        BUILTIN.add(g("PHP", "*.php;*.phtml", "// #", "/* */", "\" '", "function class interface extends implements public private protected static const new return if else elseif for foreach while do switch case default break continue try catch finally throw use namespace echo print array true false null var global abstract final"));
        BUILTIN.add(g("Ruby", "*.rb;*.rake;Gemfile", "#", "=begin =end", "\" '", "def class module end if elsif else unless while until for in do return yield begin rescue ensure raise self nil true false and or not require include attr_accessor attr_reader puts"));
        BUILTIN.add(g("Go", "*.go", "//", "/* */", "` \" '", "package import func var const type struct interface map chan go defer return if else for range switch case default break continue fallthrough select nil true false string int int64 error bool byte"));
        BUILTIN.add(g("Rust", "*.rs", "//", "/* */", "\"", "fn let mut pub struct enum impl trait use mod crate self super match if else for while loop in return break continue where as ref move async await dyn unsafe const static true false Some None Ok Err"));
        Grammar pas = g("Pascal / Delphi", "*.pas;*.dpr;*.dfm;*.inc;*.lpr", "//", "{ };(* *)", "'", "unit interface implementation uses type var const procedure function begin end if then else for to downto do while repeat until case of class record object inherited private public protected published property read write try except finally raise nil true false and or not div mod");
        pas.caseSensitive = false;
        BUILTIN.add(pas);
        Grammar vb = g("Visual Basic", "*.vb;*.bas;*.cls;*.frm;*.vbs", "'", "", "\"", "sub function end if then else elseif for each next while wend do loop select case dim as set new class module public private protected return true false nothing and or not imports namespace property get byval byref");
        vb.caseSensitive = false;
        BUILTIN.add(vb);
        BUILTIN.add(PLAIN);
    }

    public static Grammar byName(String n, List<Grammar> custom) {
        for (Grammar g : custom) if (g.name.equals(n)) return g;
        for (Grammar g : BUILTIN) if (g.name.equals(n)) return g;
        return null;
    }

    public static Grammar forFile(String file, List<Grammar> custom) {
        for (Grammar g : custom) if (Masks.matches(g.masks, file)) return g;
        for (Grammar g : BUILTIN) if (Masks.matches(g.masks, file)) return g;
        return PLAIN;
    }

    /** Tokenizes one line; {@code state} is 0 or the construct left open by the previous line. Returns the new state. */
    public int scan(String s, int state, Sink out) {
        int i = 0, n = s.length();
        if (state != 0) {
            boolean com = state <= blockComments.size();
            String close = com ? blockComments.get(state - 1)[1] : strings.get(state - 1 - blockComments.size())[1];
            int e = s.indexOf(close);
            if (e < 0) { if (n > 0) out.token(0, n, com ? COMMENT : STRING); return state; }
            i = e + close.length();
            out.token(0, i, com ? COMMENT : STRING);
        }
        boolean inTag = false;
        outer:
        while (i < n) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c)) { i++; continue; }
            for (int b = 0; b < blockComments.size(); b++) {
                String[] bc = blockComments.get(b);
                if (s.startsWith(bc[0], i)) {
                    int e = s.indexOf(bc[1], i + bc[0].length());
                    if (e < 0) { out.token(i, n, COMMENT); return b + 1; }
                    out.token(i, e + bc[1].length(), COMMENT);
                    i = e + bc[1].length();
                    continue outer;
                }
            }
            for (String lc : lineComments) {
                if (s.regionMatches(!caseSensitive, i, lc, 0, lc.length())) {
                    boolean word = Character.isLetter(lc.charAt(0));
                    boolean startOnly = word || lc.equals(";") || lc.equals("::");
                    if (startOnly && !s.substring(0, i).isBlank()) continue;
                    if (word && i + lc.length() < n && !Character.isWhitespace(s.charAt(i + lc.length()))) continue;
                    out.token(i, n, COMMENT);
                    return 0;
                }
            }
            if (!markup || inTag) {
                for (int k = 0; k < strings.size(); k++) {
                    String[] st = strings.get(k);
                    if (!s.startsWith(st[0], i)) continue;
                    int e = i + st[0].length();
                    boolean closed = false;
                    while (e < n) {
                        if (s.charAt(e) == '\\' && !markup && !name.startsWith("SQL")) { e += 2; continue; }
                        if (s.startsWith(st[1], e)) { closed = true; e += st[1].length(); break; }
                        e++;
                    }
                    e = Math.min(e, n);
                    out.token(i, e, STRING);
                    if (!closed && !st[2].isEmpty()) return blockComments.size() + k + 1;
                    i = e;
                    continue outer;
                }
            }
            if (markup) {
                if (c == '<') {
                    int e = i + 1;
                    while (e < n && (Character.isLetterOrDigit(s.charAt(e)) || "/?!:-_.".indexOf(s.charAt(e)) >= 0)) e++;
                    out.token(i, e, TAG);
                    i = e;
                    inTag = true;
                    continue;
                }
                if (c == '>') { out.token(i, i + 1, TAG); inTag = false; i++; continue; }
                if ((c == '/' || c == '?') && i + 1 < n && s.charAt(i + 1) == '>') { out.token(i, i + 2, TAG); inTag = false; i += 2; continue; }
            }
            if (Character.isDigit(c)) {
                int e = i + 1;
                while (e < n && (Character.isLetterOrDigit(s.charAt(e)) || s.charAt(e) == '.' || s.charAt(e) == '_')) e++;
                out.token(i, e, NUMBER);
                i = e;
                continue;
            }
            if (Character.isJavaIdentifierStart(c) || c == '#') {
                int e = i + 1;
                while (e < n && Character.isJavaIdentifierPart(s.charAt(e))) e++;
                String w = s.substring(i, e);
                if (keywords.contains(caseSensitive ? w : w.toLowerCase())) out.token(i, e, KEYWORD);
                i = e;
                continue;
            }
            i++;
        }
        return 0;
    }

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", name);
        m.put("masks", masks);
        m.put("line", String.join(" ", lineComments));
        List<String> b = new ArrayList<>();
        for (String[] x : blockComments) b.add(x[0] + " " + x[1]);
        m.put("block", String.join(";", b));
        List<String> q = new ArrayList<>();
        for (String[] x : strings) q.add(x[0]);
        m.put("strings", String.join(" ", q));
        m.put("keywords", String.join(" ", keywords));
        m.put("caseSensitive", caseSensitive);
        m.put("converter", converter);
        return m;
    }

    public static Grammar fromMap(Map<String, Object> m) {
        StringBuilder block = new StringBuilder();
        for (String b : Json.str(m, "block", "").split(";")) if (b.trim().split(" ").length == 2) block.append(block.length() > 0 ? ";" : "").append(b.trim());
        Grammar g = g(Json.str(m, "name", "Formato"), Json.str(m, "masks", ""), Json.str(m, "line", "").trim(), block.toString(),
                Json.str(m, "strings", "").trim(), Json.str(m, "keywords", ""));
        g.caseSensitive = Json.bool(m, "caseSensitive", true);
        if (!g.caseSensitive) { Set<String> lower = new HashSet<>(); for (String k : g.keywords) lower.add(k.toLowerCase()); g.keywords = lower; }
        g.converter = Json.str(m, "converter", "");
        g.custom = true;
        return g;
    }
}
