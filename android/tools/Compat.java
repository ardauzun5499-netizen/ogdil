import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Makes Ögdil's index.html render on old Android WebViews (Chrome 87 and up),
 * without changing how it looks on new ones. Run: java Compat.java build/assets/index.html
 *
 *  - light-dark() palette: old engines get plain light/dark values from an @supports-not block.
 *  - every palette colour also gets an "--x-rgb: r,g,b" twin (theme aware).
 *  - every declaration using color-mix(), light-dark(), dvh or overflow:clip gets a fallback
 *    declaration in front of it (old engines keep the fallback, new ones override it).
 *  - --c / --fc (colours set per element, also from JS templates) get --c-rgb / --fc-rgb twins.
 *  - aspect-ratio rules get "--ar" for compat.js, which sizes those boxes with a ResizeObserver.
 *  - translate: gets a transform fallback.
 */
public class Compat {
    static final Map<String, String[]> PAL = new LinkedHashMap<>();   // name -> {light, dark}
    static final List<String> WARN = new ArrayList<>();
    static final Set<String> AR_SEL = new LinkedHashSet<>();
    static final StringBuilder EXTRA = new StringBuilder();
    static final String ROOT_MARK = "\u0000OGDIL_ROOT\u0000";
    static int fallbacks, twins, ratios;

    public static void main(String[] args) throws Exception {
        Path p = Paths.get(args[0]);
        String h = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);

        Matcher rm = Pattern.compile(":root\\{color-scheme:[^}]*\\}").matcher(h);
        if (!rm.find()) throw new IllegalStateException(":root palette block not found");
        String root = rm.group();
        parsePalette(root);
        h = h.substring(0, rm.start()) + ROOT_MARK + h.substring(rm.end());

        h = addColourTwins(h);
        h = addFallbacks(h);
        h = addAspectAndTranslate(h);

        h = h.replace(ROOT_MARK, root + paletteCss());
        // Extra fallbacks go last in the stylesheet so they win over the rules (and keyframes) they patch.
        int se = h.lastIndexOf("</style>");
        if (se < 0) throw new IllegalStateException("</style> not found");
        h = h.substring(0, se) + "\n" + EXTRA + h.substring(se);
        StringBuilder js = new StringBuilder("<script>window.__ogAR=[");
        for (String s : AR_SEL) js.append(jsStr(s)).append(',');
        js.append("];</script>\n");
        // Not toLowerCase(): "İ" lowercases to two chars and would shift the index.
        Matcher hm = Pattern.compile("(?i)</head>").matcher(h);
        if (!hm.find()) throw new IllegalStateException("</head> not found");
        h = h.substring(0, hm.start()) + js + h.substring(hm.start());

        Files.write(p, h.getBytes(StandardCharsets.UTF_8));
        System.out.println("compat: palette=" + PAL.size() + " fallbacks=" + fallbacks + " colour-twins=" + twins
                + " aspect-ratio=" + ratios + " selectors=" + AR_SEL);
        for (String w : WARN) System.out.println("compat WARNING: " + w);
    }

    // ------------------------------------------------------------------ palette

    static void parsePalette(String root) {
        for (String decl : root.substring(6, root.length() - 1).split(";")) {
            int c = decl.indexOf(':');
            if (c < 0) continue;
            String n = decl.substring(0, c).trim(), v = decl.substring(c + 1).trim();
            if (!n.startsWith("--")) continue;
            String l = v, d = v;
            if (v.startsWith("light-dark(") && v.endsWith(")")) {
                List<String> a = splitTop(v.substring(11, v.length() - 1));
                l = a.get(0).trim();
                d = a.get(1).trim();
            }
            PAL.put(n.substring(2), new String[]{l, d});
        }
    }

    static String paletteCss() {
        StringBuilder lr = new StringBuilder(), dr = new StringBuilder(), lv = new StringBuilder(), dv = new StringBuilder();
        for (Map.Entry<String, String[]> e : PAL.entrySet()) {
            String n = e.getKey(), l = e.getValue()[0], d = e.getValue()[1];
            int[] a = hex(l), b = hex(d);
            if (a != null) lr.append("--").append(n).append("-rgb:").append(trip(a)).append(';');
            if (b != null) dr.append("--").append(n).append("-rgb:").append(trip(b)).append(';');
            if (!l.equals(d)) {
                lv.append("--").append(n).append(':').append(l).append(';');
                dv.append("--").append(n).append(':').append(d).append(';');
            }
        }
        String dark = ":root[data-theme=dark]{%s}@media (prefers-color-scheme:dark){:root:not([data-theme=light]){%s}}";
        return "\n:root{" + lr + "}" + String.format(dark, dr, dr)
                + "\n@supports not (color:light-dark(#000,#fff)){:root{" + lv + "}" + String.format(dark, dv, dv) + "}\n";
    }

    // ------------------------------------------------------------------ --c / --fc twins

    static String addColourTwins(String h) {
        Matcher m = Pattern.compile("--(c|fc):\\s*").matcher(h);
        List<int[]> at = new ArrayList<>();   // {insertPos, start, kind}
        List<String> ins = new ArrayList<>();
        while (m.find()) {
            String name = m.group(1);
            int v = m.end();
            if (h.startsWith("${", v)) {
                int end = matchBrace(h, v + 1);
                if (end < 0) { WARN.add("unbalanced ${ at " + v); continue; }
                String expr = h.substring(v + 2, end);
                at.add(new int[]{end + 1});
                ins.add(";--" + name + "-rgb:${__ogRgb(" + expr + ")}");
            } else {
                Matcher lit = Pattern.compile("var\\(--[\\w-]+\\)|#[0-9a-fA-F]{3,8}\\b|inherit").matcher(h).region(v, Math.min(h.length(), v + 40));
                if (!lit.lookingAt()) { WARN.add("unknown --" + name + " value: " + h.substring(v, Math.min(h.length(), v + 30))); continue; }
                String val = lit.group(), rgb;
                if (val.startsWith("var(")) rgb = "var(" + val.substring(4, val.length() - 1) + "-rgb)";
                else if (val.equals("inherit")) rgb = "inherit";
                else rgb = trip(hex(val));
                at.add(new int[]{lit.end()});
                ins.add(";--" + name + "-rgb:" + rgb);
            }
        }
        StringBuilder b = new StringBuilder(h);
        for (int i = at.size() - 1; i >= 0; i--) b.insert(at.get(i)[0], ins.get(i));
        twins = at.size();
        if (h.contains("setProperty('--c'") || h.contains("setProperty(\"--c\"")) WARN.add("--c is also set with setProperty; not twinned");
        return b.toString();
    }

    static int matchBrace(String s, int open) {
        int d = 0;
        for (int i = open; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '{') d++;
            else if (c == '}' && --d == 0) return i;
        }
        return -1;
    }

    // ------------------------------------------------------------------ declaration fallbacks

    static final String START_DELIMS = ";{}\"'`";
    static final String END_DELIMS = ";}\"'`";

    static String addFallbacks(String h) {
        Matcher m = Pattern.compile("color-mix\\(|light-dark\\(|\\d(?:\\.\\d+)?dvh\\b|overflow(?:-[xy])?:\\s*clip").matcher(h);
        TreeMap<Integer, Integer> decls = new TreeMap<>();
        while (m.find()) {
            int st = m.start();
            while (st > 0 && START_DELIMS.indexOf(h.charAt(st - 1)) < 0) st--;
            int en = m.start(), depth = 0;
            for (; en < h.length(); en++) {
                char c = h.charAt(en);
                if (c == '(') depth++;
                else if (c == ')') depth--;
                else if (depth <= 0 && END_DELIMS.indexOf(c) >= 0) break;
            }
            decls.merge(st, en, Math::max);
        }
        StringBuilder b = new StringBuilder(h);
        Pattern dp = Pattern.compile("(?s)^(\\s*)(-?-?[A-Za-z][\\w-]*)\\s*:(.*)$");
        for (Map.Entry<Integer, Integer> e : decls.descendingMap().entrySet()) {
            String decl = h.substring(e.getKey(), e.getValue());
            Matcher d = dp.matcher(decl);
            if (!d.matches()) { WARN.add("not a declaration: " + clip(decl)); continue; }
            String prop = d.group(2), val = d.group(3);
            if (prop.startsWith("--")) { WARN.add("custom property not given a fallback: " + clip(decl)); continue; }
            String compat = compatValue(prop, val);
            if (compat.equals(val)) continue;
            b.insert(e.getKey() + d.group(1).length(), prop + ":" + compat.trim() + ";");
            fallbacks++;
        }
        return b.toString();
    }

    static String compatValue(String prop, String v) {
        v = replaceFunc(v, "light-dark(", a -> a.get(0).trim());
        v = replaceFunc(v, "color-mix(", Compat::mix);
        v = v.replaceAll("(\\d(?:\\.\\d+)?)dvh\\b", "$1vh");
        if (prop.startsWith("overflow")) v = v.replaceAll("\\bclip\\b", "hidden");
        return v;
    }

    interface Fn { String apply(List<String> args); }

    static String replaceFunc(String v, String name, Fn fn) {
        int i;
        while ((i = v.indexOf(name)) >= 0) {
            int open = i + name.length() - 1, depth = 0, close = -1;
            for (int k = open; k < v.length(); k++) {
                char c = v.charAt(k);
                if (c == '(') depth++;
                else if (c == ')' && --depth == 0) { close = k; break; }
            }
            if (close < 0) { WARN.add("unbalanced " + name + " in " + clip(v)); return v; }
            List<String> args = new ArrayList<>();
            for (String a : splitTop(v.substring(open + 1, close))) args.add(replaceFunc(a, name, fn));
            v = v.substring(0, i) + fn.apply(args) + v.substring(close + 1);
        }
        return v;
    }

    /** A colour argument: P = palette var, H = literal colour, D = per-element var, T = transparent, U = unknown. */
    static final class Col {
        char kind; String name, fb; int[] rgb; String raw;
    }

    static Col col(String s) {
        Col c = new Col();
        c.raw = s = s.trim();
        Matcher vm = Pattern.compile("^var\\(\\s*--([\\w-]+)\\s*(?:,(.*))?\\)$").matcher(s);
        if (s.equals("transparent")) c.kind = 'T';
        else if (vm.matches()) {
            c.name = vm.group(1);
            c.fb = vm.group(2) == null ? null : vm.group(2).trim();
            String[] p = PAL.get(c.name);
            if (p != null && hex(p[0]) != null) { c.kind = 'P'; c.rgb = hex(p[0]); }
            else c.kind = 'D';
        } else if (hex(s) != null) { c.kind = 'H'; c.rgb = hex(s); }
        else if (s.equals("white")) { c.kind = 'H'; c.rgb = new int[]{255, 255, 255}; }
        else if (s.equals("black")) { c.kind = 'H'; c.rgb = new int[]{0, 0, 0}; }
        else c.kind = 'U';
        return c;
    }

    /** "r,g,b" for a colour, as a var() for palette/per-element colours so it follows the theme. */
    static String rgbOf(Col c) {
        switch (c.kind) {
            case 'P': return "var(--" + c.name + "-rgb)";
            case 'H': return trip(c.rgb);
            case 'D': {
                String fb = c.fb == null ? "" : rgbOfRaw(c.fb);
                return "var(--" + c.name + "-rgb" + (fb.isEmpty() ? "" : "," + fb) + ")";
            }
            default: return null;
        }
    }

    static String rgbOfRaw(String s) {
        String r = rgbOf(col(s));
        return r == null ? "" : r;
    }

    static String mix(List<String> a) {
        if (a.size() != 3 || !a.get(0).trim().equals("in srgb")) { WARN.add("unsupported color-mix(" + String.join(",", a) + ")"); return a.get(a.size() - 1).trim(); }
        Matcher pm = Pattern.compile("(?s)^(.*?)\\s+(\\d+(?:\\.\\d+)?)%$").matcher(a.get(1).trim());
        if (!pm.matches()) { WARN.add("color-mix without %: " + a.get(1)); return a.get(1).trim(); }
        Col x = col(pm.group(1));
        double p = Double.parseDouble(pm.group(2)) / 100.0;
        String yRaw = a.get(2).trim().replaceAll("\\s+\\d+(?:\\.\\d+)?%$", "");
        Col y = col(yRaw);
        boolean overBg = y.kind == 'T' || (y.kind == 'P' && y.name.equals("bg"))
                || (y.kind == 'H' && y.rgb[0] == 255 && y.rgb[1] == 255 && y.rgb[2] == 255);
        String xr = rgbOf(x);
        if (xr == null) { WARN.add("unknown colour in color-mix: " + x.raw); return x.raw; }
        if (overBg) return "rgba(" + xr + "," + num(p) + ")";
        if ((x.kind == 'P' || x.kind == 'H') && (y.kind == 'P' || y.kind == 'H')) {
            int[] r = new int[3];
            for (int i = 0; i < 3; i++) r[i] = (int) Math.round(x.rgb[i] * p + y.rgb[i] * (1 - p));
            return "rgb(" + trip(r) + ")";
        }
        if (x.kind == 'D') return "rgb(" + xr + ")";
        return "rgba(" + xr + "," + num(p) + ")";
    }

    // ------------------------------------------------------------------ aspect-ratio and translate

    static String addAspectAndTranslate(String h) {
        Matcher m = Pattern.compile("aspect-ratio:\\s*([0-9.]+(?:\\s*/\\s*[0-9.]+)?)").matcher(h);
        StringBuilder b = new StringBuilder();
        int last = 0;
        while (m.find()) {
            b.append(h, last, m.end()).append(";--ar:").append(m.group(1).replaceAll("\\s", ""));
            last = m.end();
            String sel = selectorBefore(h, m.start());
            if (sel != null) AR_SEL.add(sel);
            ratios++;
        }
        b.append(h.substring(last));
        h = b.toString();

        Matcher t = Pattern.compile("(?<![\\w-])translate:\\s*([^;}\"]+)").matcher(h);
        while (t.find()) {
            String sel = selectorBefore(h, t.start());
            if (sel == null) { WARN.add("translate without selector"); continue; }
            String[] v = t.group(1).trim().split("\\s+");
            String tr = "translate(" + v[0] + "," + (v.length > 1 ? v[1] : "0") + ")";
            EXTRA.append("@supports not (translate:0){").append(sel).append("{transform:").append(tr).append('}');
            // An animation that sets transform would wipe out the fallback: redefine its keyframes
            // (later @keyframes with the same name win) with the translate in front of every transform.
            int open = h.lastIndexOf('{', t.start()), close = h.indexOf('}', t.start());
            Matcher an = Pattern.compile("animation(?:-name)?:\\s*([A-Za-z_][\\w-]*)").matcher(h.substring(open, close));
            if (an.find() && !an.group(1).equals("none")) {
                String kf = keyframes(h, an.group(1));
                if (kf != null) EXTRA.append(withTranslate(kf, tr));
                else WARN.add("keyframes " + an.group(1) + " not found");
            }
            EXTRA.append("}\n");
        }
        return h;
    }

    static String keyframes(String h, String name) {
        Matcher m = Pattern.compile("@keyframes\\s+" + Pattern.quote(name) + "\\s*\\{").matcher(h);
        if (!m.find()) return null;
        int end = matchBrace(h, m.end() - 1);
        return end < 0 ? null : h.substring(m.start(), end + 1);
    }

    static String withTranslate(String kf, String tr) {
        StringBuilder out = new StringBuilder();
        Matcher step = Pattern.compile("([^{}]+)\\{([^{}]*)\\}").matcher(kf);
        int head = kf.indexOf('{') + 1;
        out.append(kf, 0, head);
        while (step.find()) {
            if (step.start() < head) continue;
            String body = step.group(2);
            if (body.contains("transform:")) body = body.replaceAll("transform:\\s*", "transform:" + tr + " ");
            else body = "transform:" + tr + (body.trim().isEmpty() ? "" : ";" + body);
            out.append(step.group(1)).append('{').append(body).append('}');
        }
        return out.append('}').toString();
    }

    static String selectorBefore(String h, int i) {
        int open = h.lastIndexOf('{', i);
        if (open < 0) return null;
        int s = open;
        while (s > 0 && "{};".indexOf(h.charAt(s - 1)) < 0) s--;
        String sel = h.substring(s, open).replaceAll("(?s)/\\*.*?\\*/", "");
        int st = sel.lastIndexOf("<style");
        if (st >= 0) sel = sel.substring(sel.indexOf('>', st) + 1);
        sel = sel.trim();
        return sel.isEmpty() || sel.contains("$") ? null : sel;
    }

    // ------------------------------------------------------------------ helpers

    static List<String> splitTop(String s) {
        List<String> out = new ArrayList<>();
        int d = 0, st = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '(') d++;
            else if (c == ')') d--;
            else if (c == ',' && d == 0) { out.add(s.substring(st, i)); st = i + 1; }
        }
        out.add(s.substring(st));
        return out;
    }

    static int[] hex(String s) {
        if (s == null) return null;
        s = s.trim();
        if (!s.matches("#[0-9a-fA-F]{3,8}")) return null;
        String x = s.substring(1);
        if (x.length() == 3 || x.length() == 4) x = "" + x.charAt(0) + x.charAt(0) + x.charAt(1) + x.charAt(1) + x.charAt(2) + x.charAt(2);
        if (x.length() < 6) return null;
        return new int[]{Integer.parseInt(x.substring(0, 2), 16), Integer.parseInt(x.substring(2, 4), 16), Integer.parseInt(x.substring(4, 6), 16)};
    }

    static String trip(int[] c) { return c[0] + "," + c[1] + "," + c[2]; }

    static String num(double d) {
        String s = String.format(Locale.ROOT, "%.3f", d).replaceAll("0+$", "").replaceAll("\\.$", "");
        return s.startsWith("0.") ? s.substring(1) : s;
    }

    static String clip(String s) { s = s.replaceAll("\\s+", " "); return s.length() > 90 ? s.substring(0, 90) + "…" : s; }

    static String jsStr(String s) { return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""; }
}
