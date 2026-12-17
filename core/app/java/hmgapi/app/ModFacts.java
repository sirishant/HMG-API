package hmgapi.app;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * What the last engine plan says about one mod, for its detail on the Mods screen: its lines
 * (Engine names the mods a line is for: "change /path a,b -> md5", "setting k = v [a]"), how
 * many of the hook points its mod.json asks for load here, what it changes in a few words, and a
 * row per point and car command. Plain Java, so core/app/plan-test.sh runs it off-car.
 */
final class ModFacts {
    private ModFacts() {}

    /**
     * the line is for mod id: the id as a whole word among the line's mods (not inside a path):
     * before it the start, a space, "," "[" or "("; after it the end, a space, "," "]" or ")". A
     * plain scan: it runs for every plan line, for every mod, on each plan's arrival
     */
    static boolean mine(String line, String id) {
        if (id.isEmpty()) return false;
        for (int i = line.indexOf(id); i >= 0; i = line.indexOf(id, i + 1)) {
            int e = i + id.length();
            boolean before = i == 0 || " \t\r,[(".indexOf(line.charAt(i - 1)) >= 0;
            boolean after = e == line.length() || " \t\r,])".indexOf(line.charAt(e)) >= 0;
            if (before && after) return true;
        }
        return false;
    }

    private static final Pattern HOOKS = Pattern.compile("^hooks +"), SUFFIX = Pattern.compile("Service$|Manager$"),
            CAMEL = Pattern.compile("([a-z0-9])([A-Z])");
    private static String splitOf;
    private static String[] split = new String[0];

    /**
     * The plan's lines, split once per plan (a new plan is a new String; every mod's rows() and
     * lines() share the split), with "hooks" lines' spacing made one space.
     */
    static synchronized String[] split(String plan) {
        if (plan == null) return new String[0];
        if (plan != splitOf) {
            String[] ls = plan.split("\n");
            for (int i = 0; i < ls.length; i++) if (ls[i].startsWith("hooks ")) ls[i] = HOOKS.matcher(ls[i]).replaceFirst("hooks ");
            split = ls;
            splitOf = plan;
        }
        return split;
    }

    /**
     * The point id HMG-API uses now (PointIds.canonical in the engine): the engine reports with
     * current ids, mods may still name old ones. aliases: old -> new (core/hookpoints-aliases.json,
     * an asset of the app); apps: old app id -> new, from the same pairs.
     */
    static String canonical(String point, Map<String, String> aliases) {
        String now = aliases.get(point);
        if (now != null) return now;
        int dot = point.indexOf('.');
        if (dot < 0) return point;
        for (Map.Entry<String, String> e : aliases.entrySet()) {
            String o = e.getKey(), n = e.getValue();
            int od = o.indexOf('.'), nd = n.indexOf('.');
            String oa = od < 0 ? o : o.substring(0, od), na = nd < 0 ? n : n.substring(0, nd);
            if (oa.equals(point.substring(0, dot))) return na + point.substring(dot);
        }
        return point;
    }

    /** the points with every key's current id (a key given both ways keeps the new one's mode) */
    static Map<String, String> canonicalKeys(Map<String, String> points, Map<String, String> aliases) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        for (Map.Entry<String, String> e : points.entrySet()) {
            String k = canonical(e.getKey(), aliases);
            if (!out.containsKey(k) || k.equals(e.getKey())) out.put(k, e.getValue());
        }
        return out;
    }

    static List<String> lines(String plan, String id) {
        List<String> out = new ArrayList<String>();
        if (plan == null) return out;
        for (String l : split(plan)) if (mine(l, id)) out.add(l);
        return out;
    }

    /** the files the mod changes (planned or already done) */
    static List<String> files(String plan, String id) {
        List<String> out = new ArrayList<String>();
        for (String l : lines(plan, id)) {
            String[] w = l.trim().split(" +");
            if (w.length > 1 && w[1].startsWith("/") && (w[0].equals("change") || w[0].equals("update") || w[0].equals("same"))) {
                out.add(w[1] + (w[0].equals("same") ? "" : "  (with the next apply)"));
            }
        }
        return out;
    }

    /** what it changes, in a few words: "5 files, 1 setting, hotspot" (enabled: the mod is on) */
    static String summary(String plan, String id, boolean hotspot, boolean network, boolean enabled) {
        if (!enabled) return "Shown once it's on";   // an off mod has no lines in the plan
        if (plan == null) return "Checking…";
        int files = files(plan, id).size(), settings = 0;
        for (String l : lines(plan, id)) if (l.startsWith("setting ") || l.matches("same +setting .*")) settings++;
        List<String> p = new ArrayList<String>();
        if (files > 0) p.add(files + (files == 1 ? " file" : " files"));
        if (settings > 0) p.add(settings + (settings == 1 ? " setting" : " settings"));
        if (hotspot) p.add("hotspot");
        if (network) p.add("network rules");
        if (p.isEmpty()) return "No system files";
        StringBuilder b = new StringBuilder();
        for (String s : p) b.append(b.length() > 0 ? ", " : "").append(s);
        return b.toString();
    }

    /** a point or command's row: name, its id, the kind (Watch, Change, Replace, Command), its state here, a tag, the state's kind */
    static final class Row {
        String name, id, kind, state, tag;
        int level;   // 0 loaded (allowed), 1 limited (not allowed), 2 never runs here, 3 off / not loaded, 4 checking, 5 asks once

        @Override
        public String toString() {
            return name + " | " + id + " | " + kind + " | " + state + (tag == null ? "" : " | " + tag);
        }
    }

    /**
     * A point's name for people, from its id: the last part in words; a generic last word (state,
     * show…) gives the part before it; a single other word gets the part before it too, the same
     * word once ("framework.HevService.batteryConditioningSetting": "Battery conditioning setting",
     * "framework.Gear.state": "Gear", "androidauto.Receiver.destroy": "Receiver destroy",
     * "androidauto.NavigationStatus.status": "Navigation status").
     */
    static String friendly(String point) {
        String[] parts = point.split("[.]");
        String last = words(parts[parts.length - 1]), prev = parts.length > 2 ? words(parts[parts.length - 2]) : "";
        String s;
        if (prev.length() > 0 && last.matches("state|value|get|set|on|changed|run|start|show|update")) s = prev;
        else if (prev.length() > 0 && !last.contains(" ")) s = prev.equals(last) || prev.endsWith(" " + last) ? prev : prev + " " + last;
        else s = last;
        return s.isEmpty() ? point : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    /** "batteryConditioningSetting", "navigation_status", "HevService": lower-case words ("hev") */
    private static String words(String w) {
        w = SUFFIX.matcher(w).replaceAll("").replace('_', ' ');
        return CAMEL.matcher(w).replaceAll("$1 $2").toLowerCase(Locale.ROOT).trim();
    }

    static String kind(String mode) {
        return "observe".equals(mode) ? "Watch" : "change".equals(mode) ? "Change" : "replace".equals(mode) ? "Replace" : mode;
    }

    /**
     * A row per hook point the mod asks for (points: id -> observe|change|replace), then per car
     * command, with its state from the plan's hooks lines (HookPlan.report: every why starts
     * "hook point <id> ...", or "optional hook point <id> ..." for one #566 left out). enabled: the
     * mod is on. plan null: not checked yet ("Checking…"). answers: command -> the owner's answer
     * (allowed, not allowed; none: it asks once).
     */
    static List<Row> rows(String plan, String id, Map<String, String> points, List<String> commands, boolean enabled) {
        return rows(plan, id, points, commands, enabled, null);
    }

    static List<Row> rows(String plan, String id, Map<String, String> points, List<String> commands, boolean enabled,
            Map<String, String> answers) {
        String refused = null;
        Map<String, String> why = new LinkedHashMap<String, String>();
        List<String> shared = new ArrayList<String>();
        for (String l : split(plan)) {
            if (l.startsWith("hooks " + id + " won't load: ")) refused = l.substring(("hooks " + id + " won't load: ").length());
            else if (l.startsWith("hooks " + id + ": hook point ") || l.startsWith("hooks " + id + ": optional hook point ")) {
                boolean opt = l.startsWith("hooks " + id + ": optional ");
                String rest = l.substring(("hooks " + id + (opt ? ": optional hook point " : ": hook point ")).length());
                int sp = rest.indexOf(' ');
                if (sp > 0) why.put(rest.substring(0, sp), (opt ? "optional " : "") + rest.substring(sp + 1));
            } else if (l.startsWith("hooks ") && l.endsWith(" share it") && mine(l.substring(l.indexOf(':') + 1), id)) {
                shared.add(l.substring(6, l.indexOf(':')));
            }
        }
        List<Row> out = new ArrayList<Row>();
        for (Map.Entry<String, String> p : points.entrySet()) {
            Row r = new Row();
            r.id = p.getKey();
            r.name = friendly(p.getKey());
            r.kind = kind(p.getValue());
            String w = why.get(p.getKey());
            if (!enabled) {
                r.state = "Off";
                r.level = 3;
            } else if (plan == null) {
                r.state = "Checking…";
                r.level = 4;
            } else if (refused != null) {
                r.state = "Not loaded";
                r.level = 3;
            } else if (w != null && w.startsWith("allows observe hooks only")) {
                r.state = "Off here (watch only)";   // HookPlan.capWhy: this hook is off, not turned into a watch
                r.level = 1;
            } else if (w != null && w.startsWith("allows observe and change")) {
                r.state = "Off here (no replace)";
                r.level = 1;
            } else if (w != null && w.startsWith("optional ")) {
                r.state = "Never runs here (optional)";   // #566: left out, the mod loads without it
                r.level = 2;
            } else if (w != null && w.startsWith("never runs here")) {
                r.state = "Never runs here";
                r.level = 2;
            } else {
                r.state = "Loaded";
                r.level = 0;
            }
            if (shared.contains(p.getKey())) r.tag = "Shared";
            out.add(r);
        }
        for (String c : commands) {
            Row r = new Row();
            r.id = "command " + c;
            r.name = friendly(c);
            r.kind = "Command";
            String ans = answers == null ? null : answers.get(c);
            if (!enabled) {
                r.state = "Off";
                r.level = 3;
            } else if ("allowed".equals(ans)) {
                r.state = "Allowed";
                r.level = 0;
            } else if ("not allowed".equals(ans)) {
                r.state = "Not allowed";
                r.level = 1;
            } else {
                r.state = "Asks once";
                r.level = 5;
            }
            out.add(r);
        }
        return out;
    }

    /** "12 of 14 here" (hook points that load), "Checking…" before the first plan, or null when the mod asks for none */
    static String hookCount(List<Row> rows) {
        int all = 0, on = 0;
        boolean checking = false;
        for (Row r : rows) {
            if (r.kind.equals("Command")) continue;
            all++;
            if (r.level == 0) on++;
            if (r.level == 4) checking = true;
        }
        return all == 0 ? null : checking ? "Checking…" : on + " of " + all + " here";
    }

    /** test: plan on stdin; args: id, then point=mode... and command:<name>... */
    public static void main(String[] a) throws Exception {
        if (a.length > 0 && a[0].equals("--mine")) {   // test: "<id>|<line>" per line in, "yes" or "no" per line out
            java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(System.in, "UTF-8"));
            for (String l; (l = r.readLine()) != null; ) {
                int bar = l.indexOf('|');
                System.out.println(mine(l.substring(bar + 1), l.substring(0, bar)) ? "yes" : "no");
            }
            return;
        }
        StringBuilder b = new StringBuilder();
        java.io.BufferedReader in = new java.io.BufferedReader(new java.io.InputStreamReader(System.in, "UTF-8"));
        for (String l; (l = in.readLine()) != null; ) b.append(l).append('\n');
        Map<String, String> pts = new LinkedHashMap<String, String>(), answers = new LinkedHashMap<String, String>();
        List<String> cmds = new ArrayList<String>();
        for (int i = 1; i < a.length; i++) {
            if (a[i].startsWith("command:")) {
                String[] c = a[i].substring(8).split("=");
                cmds.add(c[0]);
                if (c.length > 1) answers.put(c[0], c[1]);
            } else pts.put(a[i].split("=")[0], a[i].split("=")[1]);
        }
        // the app's asset: old point ids -> new ("old": "new" pairs, one per line)
        Map<String, String> aliases = new LinkedHashMap<String, String>();
        String af = System.getenv("ALIASES");
        if (af != null) {
            java.io.FileInputStream fin = new java.io.FileInputStream(af);
            java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int k; (k = fin.read(buf)) > 0; ) o.write(buf, 0, k);
            fin.close();
            java.util.regex.Matcher m = Pattern.compile("\"([^\"]+)\": \"([^\"]+)\"").matcher(new String(o.toByteArray(), "UTF-8"));
            while (m.find()) aliases.put(m.group(1), m.group(2));
        }
        pts = canonicalKeys(pts, aliases);
        String plan = b.toString();
        if (plan.trim().equals("none")) {   // no plan yet
            List<Row> rows = rows(null, a[0], pts, cmds, true, answers);
            System.out.println("hooks: " + hookCount(rows));
            System.out.println("changes: " + summary(null, a[0], false, false, true));
            System.out.println("row: " + rows.get(0));
            return;
        }
        List<Row> rows = rows(plan, a[0], pts, cmds, true, answers);
        System.out.println("hooks: " + hookCount(rows));
        System.out.println("changes: " + summary(plan, a[0], true, false, true));
        for (String f : files(plan, a[0])) System.out.println("file: " + f);
        for (Row r : rows) System.out.println("row: " + r);
    }
}
